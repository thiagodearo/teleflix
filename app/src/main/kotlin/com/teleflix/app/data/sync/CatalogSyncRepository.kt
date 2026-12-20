package com.teleflix.app.data.sync

import com.teleflix.app.data.ai.GeminiTitleResolver
import com.teleflix.app.data.local.CatalogDao
import com.teleflix.app.data.local.CatalogTitleEntity
import com.teleflix.app.data.local.ChannelDao
import com.teleflix.app.data.local.ChannelEntity
import com.teleflix.app.data.local.MediaSourceEntity
import com.teleflix.app.data.prefs.UserSettings
import com.teleflix.app.data.prefs.UserSettingsRepository
import com.teleflix.app.data.telegram.TelegramClientManager
import com.teleflix.app.data.tmdb.TmdbEnricher
import com.teleflix.core.domain.model.ChannelCategory
import com.teleflix.core.domain.model.MediaType
import com.teleflix.core.domain.model.RawMessageKind
import com.teleflix.core.domain.model.RawTelegramMessage
import com.teleflix.core.domain.parser.ChannelMessageGrouper
import com.teleflix.core.domain.parser.MediaFilenameParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class SyncStatus(
    val isSyncing: Boolean = false,
    val syncingChatId: Long? = null,
    val currentChannelTitle: String = "",
    val processedChannels: Int = 0,
    val totalChannels: Int = 0,
    val videosIndexed: Int = 0,
    val errorMessage: String? = null,
)

class CatalogSyncRepository(
    private val channelDao: ChannelDao,
    private val catalogDao: CatalogDao,
    private val telegramClient: TelegramClientManager,
    private val tmdbEnricher: TmdbEnricher,
    private val geminiTitleResolver: GeminiTitleResolver,
    private val settingsRepository: UserSettingsRepository,
) {
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeSyncJob: Job? = null

    private val _syncStatus = MutableStateFlow(SyncStatus())
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    fun startSyncEnabledChannels(maxMessagesPerChannel: Int = 1500) {
        if (_syncStatus.value.isSyncing) return
        activeSyncJob = syncScope.launch {
            val enabledChannels = channelDao.getEnabled()
            syncChannelList(enabledChannels, maxMessagesPerChannel)
        }
    }

    fun startSyncSingleChannel(chatId: Long, maxMessages: Int = 2000) {
        if (_syncStatus.value.isSyncing) return
        activeSyncJob = syncScope.launch {
            val channel = channelDao.getById(chatId) ?: return@launch
            if (channel.blocked) {
                channelDao.setBlocked(chatId, false)
            }
            if (!channel.enabled) {
                channelDao.setEnabled(chatId, true)
            }
            val fresh = channelDao.getById(chatId) ?: channel.copy(enabled = true, blocked = false)
            syncChannelList(listOf(fresh), maxMessages)
        }
    }

    fun startRebuildCatalog(maxMessagesPerChannel: Int = 1500) {
        if (_syncStatus.value.isSyncing) return
        activeSyncJob = syncScope.launch {
            catalogDao.deleteAllSources()
            catalogDao.deleteAllTitles()
            val enabledChannels = channelDao.getEnabled()
            syncChannelList(enabledChannels, maxMessagesPerChannel)
        }
    }

    fun cancelSync() {
        activeSyncJob?.cancel()
        activeSyncJob = null
        _syncStatus.value = _syncStatus.value.copy(
            isSyncing = false,
            syncingChatId = null,
            errorMessage = "Sincronização cancelada.",
        )
    }

    suspend fun blockAndPurgeChannel(chatId: Long) = withContext(Dispatchers.IO) {
        channelDao.setBlocked(chatId, true)
        catalogDao.deleteSourcesForChannel(chatId)
        catalogDao.pruneOrphanTitles()
    }

    suspend fun unblockChannel(chatId: Long) = withContext(Dispatchers.IO) {
        channelDao.setBlocked(chatId, false)
    }

    suspend fun refreshChannelList(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val remoteChannels = telegramClient.loadChannelChats()
            val entities = remoteChannels.map { info ->
                val existing = channelDao.getById(info.chatId)
                ChannelEntity(
                    chatId = info.chatId,
                    title = info.title,
                    isSupergroup = info.isSupergroup,
                    isForum = info.isForum,
                    enabled = existing?.enabled ?: false,
                    lastSyncedMessageId = existing?.lastSyncedMessageId ?: 0L,
                    lastSyncedAt = existing?.lastSyncedAt ?: 0L,
                    videoCount = existing?.videoCount ?: 0,
                    photoLocalPath = existing?.photoLocalPath,
                    category = existing?.category ?: MediaFilenameParser.guessChannelCategory(info.title).name,
                    blocked = existing?.blocked ?: false,
                )
            }
            channelDao.upsertAll(entities)
            entities.size
        }
    }

    suspend fun syncEnabledChannels(maxMessagesPerChannel: Int = 1500) = withContext(Dispatchers.IO) {
        val enabledChannels = channelDao.getEnabled()
        syncChannelList(enabledChannels, maxMessagesPerChannel)
    }

    private suspend fun syncChannelList(
        channelsToSync: List<ChannelEntity>,
        maxMessagesPerChannel: Int,
    ) = withContext(Dispatchers.IO) {
        if (_syncStatus.value.isSyncing) return@withContext
        if (channelsToSync.isEmpty()) {
            _syncStatus.value = SyncStatus(errorMessage = "Selecione ao menos um canal para sincronizar.")
            return@withContext
        }

        val settings = settingsRepository.getSettings()
        tmdbEnricher.clearSessionCache()
        geminiTitleResolver.clearCache()
        val minMovieDurationSec = settings.minMovieDurationMinutes * 60

        _syncStatus.value = SyncStatus(
            isSyncing = true,
            totalChannels = channelsToSync.size,
        )

        val totalVideosIndexed = AtomicInteger(0)
        val channelErrors = mutableListOf<String>()

        try {
            channelsToSync.forEachIndexed { index, channel ->
                _syncStatus.value = _syncStatus.value.copy(
                    syncingChatId = channel.chatId,
                    currentChannelTitle = channel.title,
                    processedChannels = index,
                )

                try {
                    val (collectedMessages, pageError) = fetchFullChannelMessages(
                        channel = channel,
                        maxMessages = maxMessagesPerChannel,
                    )

                    if (pageError != null && collectedMessages.isEmpty()) {
                        channelErrors.add("${channel.title}: $pageError")
                        _syncStatus.value = _syncStatus.value.copy(processedChannels = index + 1)
                        return@forEachIndexed
                    }

                    var highestMessageId = channel.lastSyncedMessageId
                    val category = runCatching { ChannelCategory.valueOf(channel.category) }
                        .getOrDefault(ChannelCategory.MOVIES_SERIES)

                    when (category) {
                        ChannelCategory.COURSES -> {
                            val indexed = syncCourseChannel(channel, collectedMessages)
                            totalVideosIndexed.addAndGet(indexed.first)
                            if (indexed.second > highestMessageId) highestMessageId = indexed.second
                        }

                        ChannelCategory.LIBRARY -> {
                            val indexed = syncLibraryChannel(channel, collectedMessages)
                            totalVideosIndexed.addAndGet(indexed.first)
                            if (indexed.second > highestMessageId) highestMessageId = indexed.second
                        }

                        ChannelCategory.MOVIES_SERIES -> {
                            val indexed = syncMoviesSeriesChannel(
                                channel = channel,
                                messages = collectedMessages,
                                settings = settings,
                                minMovieDurationSec = minMovieDurationSec,
                                totalCounter = totalVideosIndexed,
                            )
                            if (indexed > highestMessageId) highestMessageId = indexed
                        }
                    }

                    val channelVideoCount = catalogDao.countSourcesInChannel(channel.chatId)
                    channelDao.updateSyncMeta(
                        chatId = channel.chatId,
                        lastMsgId = highestMessageId,
                        syncedAt = System.currentTimeMillis(),
                        videoCount = channelVideoCount,
                    )

                    _syncStatus.value = _syncStatus.value.copy(
                        processedChannels = index + 1,
                        videosIndexed = totalVideosIndexed.get(),
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    val frame = e.stackTrace.firstOrNull()?.let { "${it.fileName}:${it.lineNumber}" }.orEmpty()
                    val detail = e.message?.takeIf { it.isNotBlank() }
                        ?: "${e.javaClass.simpleName}${if (frame.isNotBlank()) " ($frame)" else ""}"
                    channelErrors.add("${channel.title}: $detail")
                    _syncStatus.value = _syncStatus.value.copy(processedChannels = index + 1)
                }
            }

            catalogDao.pruneOrphanTitles()

            _syncStatus.value = SyncStatus(
                isSyncing = false,
                syncingChatId = null,
                processedChannels = channelsToSync.size,
                totalChannels = channelsToSync.size,
                videosIndexed = totalVideosIndexed.get(),
                errorMessage = if (channelErrors.isNotEmpty()) {
                    "Avisos na sincronização: ${channelErrors.joinToString(" | ")}"
                } else {
                    null
                },
            )
        } catch (ce: CancellationException) {
            _syncStatus.value = _syncStatus.value.copy(isSyncing = false, syncingChatId = null)
            throw ce
        } catch (e: Exception) {
            val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            _syncStatus.value = _syncStatus.value.copy(
                isSyncing = false,
                syncingChatId = null,
                errorMessage = "Erro ao sincronizar canais ($detail).",
            )
        }
    }

    private suspend fun fetchFullChannelMessages(
        channel: ChannelEntity,
        maxMessages: Int,
    ): Pair<List<RawTelegramMessage>, String?> {
        telegramClient.openChat(channel.chatId)
        try {
            val topicTitles = if (channel.isForum) {
                runCatching { telegramClient.fetchForumTopics(channel.chatId) }.getOrDefault(emptyMap())
            } else {
                emptyMap()
            }

            val collectedMessages = mutableListOf<RawTelegramMessage>()
            var fromMessageId = 0L
            val pageSize = 100
            var fetchedRawCount = 0
            var pagesFetched = 0
            val maxPages = 50
            var pageError: String? = null
            var emptyRetries = 0

            while (fetchedRawCount < maxMessages && pagesFetched < maxPages) {
                val page = telegramClient.fetchChannelHistory(
                    chatId = channel.chatId,
                    fromMessageId = fromMessageId,
                    limit = pageSize,
                    topicTitles = topicTitles,
                )
                if (page.errorMessage != null) {
                    pageError = page.errorMessage
                    break
                }
                if (page.rawCount == 0 || page.oldestMessageId == 0L || page.oldestMessageId == fromMessageId) {
                    // Cold TDLib chats often return 1 cached message on page 0 and need a brief server warm-up
                    if (pagesFetched <= 2 && emptyRetries < 2) {
                        emptyRetries++
                        delay(650)
                        continue
                    }
                    break
                }
                emptyRetries = 0
                collectedMessages.addAll(page.mappedMessages)
                fetchedRawCount += page.rawCount
                pagesFetched++
                fromMessageId = page.oldestMessageId
            }

            return collectedMessages to pageError
        } finally {
            telegramClient.closeChat(channel.chatId)
        }
    }

    private suspend fun syncMoviesSeriesChannel(
        channel: ChannelEntity,
        messages: List<RawTelegramMessage>,
        settings: UserSettings,
        minMovieDurationSec: Int,
        totalCounter: AtomicInteger,
    ): Long = coroutineScope {
        if (minMovieDurationSec > 0) {
            catalogDao.deleteShortVideosForChannel(channel.chatId, minMovieDurationSec)
        }

        val groupedEntries = ChannelMessageGrouper.group(messages)
        val highestMessageId = AtomicLong(channel.lastSyncedMessageId)
        val semaphore = Semaphore(6)

        val jobs = groupedEntries.map { entry ->
            launch {
                semaphore.withPermit {
                    val videoMsg = entry.videoMessage
                    val fileId = videoMsg.fileId ?: return@withPermit
                    val remoteFileId = videoMsg.remoteFileId.orEmpty()
                    highestMessageId.accumulateAndGet(videoMsg.messageId) { cur, cand -> maxOf(cur, cand) }

                    // Skip short clips / TikToks / trailers / ads in Movies/Series channels
                    if (minMovieDurationSec > 0) {
                        val tooShort = videoMsg.durationSec in 1 until minMovieDurationSec
                        val tinyUnknownDuration = videoMsg.durationSec <= 0 && videoMsg.fileSize in 1 until 50_000_000L
                        if (tooShort || tinyUnknownDuration) return@withPermit
                    }

                    // Incremental fast-path: skip re-querying TMDB if already indexed with TMDB metadata
                    val existingSource = catalogDao.getSourceByMessage(channel.chatId, videoMsg.messageId)
                    if (existingSource != null) {
                        val existingTitle = catalogDao.getTitleById(existingSource.titleId)
                        if (existingTitle != null && (existingTitle.tmdbId != null || !settings.hasTmdbKey)) {
                            val count = totalCounter.incrementAndGet()
                            if (count % 10 == 0) {
                                _syncStatus.value = _syncStatus.value.copy(videosIndexed = count)
                            }
                            return@withPermit
                        }
                    }

                    var effectiveParsed = entry.parsed
                    var enriched = if (settings.hasTmdbKey) {
                        tmdbEnricher.enrichTitle(
                            parsed = effectiveParsed,
                            apiKey = settings.tmdbApiKey,
                            language = settings.tmdbLanguage,
                            videoDurationSec = videoMsg.durationSec,
                        )
                    } else {
                        null
                    }

                    // Optional free Gemini AI fallback when regex + TMDB had no confident match
                    if (enriched == null && settings.hasTmdbKey && settings.hasGeminiKey) {
                        val aiGuess = geminiTitleResolver.resolveTitle(
                            apiKey = settings.geminiApiKey,
                            fileName = videoMsg.fileName.orEmpty(),
                            caption = videoMsg.caption.ifBlank { entry.synopsisFromTelegram.orEmpty() },
                            topicTitle = videoMsg.topicTitle,
                            durationSec = videoMsg.durationSec,
                        )
                        if (aiGuess != null) {
                            val aiParsed = effectiveParsed.copy(
                                cleanTitle = aiGuess.title.trim(),
                                mediaType = aiGuess.toMediaType(),
                                year = aiGuess.year ?: effectiveParsed.year,
                                seasonNumber = aiGuess.season ?: effectiveParsed.seasonNumber,
                                episodeNumber = aiGuess.episode ?: effectiveParsed.episodeNumber,
                            )
                            val aiEnriched = tmdbEnricher.enrichTitle(
                                parsed = aiParsed,
                                apiKey = settings.tmdbApiKey,
                                language = settings.tmdbLanguage,
                                videoDurationSec = videoMsg.durationSec,
                            )
                            if (aiEnriched != null) {
                                effectiveParsed = aiParsed
                                enriched = aiEnriched
                            }
                        }
                    }

                    val titleId = if (enriched != null) {
                        "${effectiveParsed.mediaType.name.lowercase(Locale.ROOT)}_tmdb_${enriched.tmdbId}"
                    } else {
                        "${effectiveParsed.mediaType.name.lowercase(Locale.ROOT)}_${slugify(effectiveParsed.cleanTitle)}_${effectiveParsed.year ?: 0}"
                    }

                    val existingTitle = catalogDao.getTitleById(titleId)
                    var fallbackPosterPath = existingTitle?.telegramPosterPath
                    val posterPhotoFileId = entry.posterPhotoFileId
                    if (enriched?.posterUrl == null && fallbackPosterPath == null && posterPhotoFileId != null) {
                        fallbackPosterPath = telegramClient.downloadThumbnail(posterPhotoFileId)
                    }

                    val now = System.currentTimeMillis()
                    val titleEntity = CatalogTitleEntity(
                        id = titleId,
                        mediaType = effectiveParsed.mediaType.name,
                        title = enriched?.title?.ifBlank { effectiveParsed.cleanTitle } ?: effectiveParsed.cleanTitle,
                        originalTitle = enriched?.originalTitle ?: existingTitle?.originalTitle,
                        synopsis = enriched?.synopsis ?: entry.synopsisFromTelegram ?: existingTitle?.synopsis,
                        year = enriched?.year ?: effectiveParsed.year ?: existingTitle?.year,
                        tmdbId = enriched?.tmdbId ?: existingTitle?.tmdbId,
                        rating = enriched?.rating ?: existingTitle?.rating,
                        genresCsv = if (!enriched?.genres.isNullOrEmpty()) {
                            enriched.genres.joinToString(",")
                        } else {
                            existingTitle?.genresCsv.orEmpty()
                        },
                        posterUrl = enriched?.posterUrl ?: existingTitle?.posterUrl,
                        backdropUrl = enriched?.backdropUrl ?: existingTitle?.backdropUrl,
                        telegramPosterFileId = entry.posterPhotoFileId ?: existingTitle?.telegramPosterFileId,
                        telegramPosterPath = fallbackPosterPath,
                        isFavorite = existingTitle?.isFavorite ?: false,
                        addedAt = existingTitle?.addedAt ?: now,
                        updatedAt = now,
                    )
                    catalogDao.upsertTitle(titleEntity)

                    val episodeMeta = if (
                        effectiveParsed.mediaType == MediaType.SERIES &&
                        enriched != null &&
                        effectiveParsed.seasonNumber != null &&
                        effectiveParsed.episodeNumber != null &&
                        settings.hasTmdbKey
                    ) {
                        tmdbEnricher.enrichEpisode(
                            tmdbTvId = enriched.tmdbId,
                            seasonNumber = effectiveParsed.seasonNumber!!,
                            episodeNumber = effectiveParsed.episodeNumber!!,
                            apiKey = settings.tmdbApiKey,
                            language = settings.tmdbLanguage,
                        )
                    } else {
                        null
                    }

                    val sourceId = "${channel.chatId}_${videoMsg.messageId}"
                    val sourceEntity = MediaSourceEntity(
                        id = sourceId,
                        titleId = titleId,
                        chatId = channel.chatId,
                        messageId = videoMsg.messageId,
                        topicId = videoMsg.topicId,
                        seasonNumber = effectiveParsed.seasonNumber,
                        episodeNumber = effectiveParsed.episodeNumber,
                        episodeName = episodeMeta?.episodeName,
                        episodeOverview = episodeMeta?.episodeOverview,
                        episodeStillUrl = episodeMeta?.episodeStillUrl,
                        telegramFileId = fileId,
                        telegramRemoteFileId = remoteFileId,
                        fileName = videoMsg.fileName ?: "video_${videoMsg.messageId}.mp4",
                        mimeType = videoMsg.mimeType ?: "video/mp4",
                        fileSize = videoMsg.fileSize,
                        durationSec = videoMsg.durationSec,
                        quality = effectiveParsed.quality,
                        audioTagsCsv = effectiveParsed.audioTags.joinToString(","),
                        messageDate = videoMsg.dateEpochSec,
                        contentKind = "VIDEO",
                    )
                    catalogDao.upsertSource(sourceEntity)
                    val count = totalCounter.incrementAndGet()
                    if (count % 10 == 0) {
                        _syncStatus.value = _syncStatus.value.copy(videosIndexed = count)
                    }
                }
            }
        }
        jobs.joinAll()
        highestMessageId.get()
    }

    private suspend fun syncCourseChannel(
        channel: ChannelEntity,
        messages: List<RawTelegramMessage>,
    ): Pair<Int, Long> {
        val sorted = messages.sortedWith(compareBy({ it.dateEpochSec }, { it.messageId }))
        val mediaItems = sorted.filter { it.kind == RawMessageKind.VIDEO || it.kind == RawMessageKind.DOCUMENT }
        if (mediaItems.isEmpty()) return 0 to channel.lastSyncedMessageId

        val titleId = "course_${channel.chatId}"
        val existing = catalogDao.getTitleById(titleId)
        val firstPhotoId = sorted.firstOrNull { it.kind == RawMessageKind.PHOTO }?.fileId
            ?: mediaItems.firstNotNullOfOrNull { it.thumbnailFileId }
        var posterPath = existing?.telegramPosterPath
        if (posterPath == null && firstPhotoId != null) {
            posterPath = telegramClient.downloadThumbnail(firstPhotoId)
        }

        val now = System.currentTimeMillis()
        val videoCount = mediaItems.count { it.kind == RawMessageKind.VIDEO }
        val docCount = mediaItems.count { it.kind == RawMessageKind.DOCUMENT }
        val summary = buildList {
            if (videoCount > 0) add("$videoCount aulas em vídeo")
            if (docCount > 0) add("$docCount materiais/PDFs")
        }.joinToString(" • ")

        catalogDao.upsertTitle(
            CatalogTitleEntity(
                id = titleId,
                mediaType = MediaType.COURSE.name,
                title = channel.title,
                synopsis = existing?.synopsis ?: summary.ifBlank { "Curso sincronizado do Telegram" },
                genresCsv = "Curso",
                telegramPosterFileId = firstPhotoId ?: existing?.telegramPosterFileId,
                telegramPosterPath = posterPath,
                isFavorite = existing?.isFavorite ?: false,
                addedAt = existing?.addedAt ?: now,
                updatedAt = now,
            ),
        )

        var highestId = channel.lastSyncedMessageId
        val moduleCounters = mutableMapOf<String, Int>()
        var indexedCount = 0

        for (msg in mediaItems) {
            val fileId = msg.fileId ?: continue
            if (msg.messageId > highestId) highestId = msg.messageId

            val isDoc = msg.kind == RawMessageKind.DOCUMENT
            val moduleName = msg.topicTitle?.takeIf { it.isNotBlank() } ?: "Aulas"
            val orderNum = (moduleCounters[moduleName] ?: 0) + 1
            moduleCounters[moduleName] = orderNum

            val displayName = MediaFilenameParser.cleanDocumentTitle(msg.fileName, msg.caption)
            val formatBadge = if (isDoc) {
                MediaFilenameParser.extractDocumentFormat(msg.fileName, msg.mimeType)
            } else {
                null
            }

            catalogDao.upsertSource(
                MediaSourceEntity(
                    id = "${channel.chatId}_${msg.messageId}",
                    titleId = titleId,
                    chatId = channel.chatId,
                    messageId = msg.messageId,
                    topicId = msg.topicId,
                    seasonNumber = 1,
                    episodeNumber = orderNum,
                    episodeName = displayName,
                    episodeOverview = msg.caption.takeIf { it.isNotBlank() && it != displayName }?.take(240),
                    telegramFileId = fileId,
                    telegramRemoteFileId = msg.remoteFileId.orEmpty(),
                    fileName = msg.fileName ?: if (isDoc) "material_${msg.messageId}.pdf" else "aula_${msg.messageId}.mp4",
                    mimeType = msg.mimeType ?: if (isDoc) "application/pdf" else "video/mp4",
                    fileSize = msg.fileSize,
                    durationSec = msg.durationSec,
                    quality = formatBadge,
                    messageDate = msg.dateEpochSec,
                    contentKind = if (isDoc) "DOCUMENT" else "VIDEO",
                    moduleName = moduleName,
                ),
            )
            indexedCount++
        }

        return indexedCount to highestId
    }

    private suspend fun syncLibraryChannel(
        channel: ChannelEntity,
        messages: List<RawTelegramMessage>,
    ): Pair<Int, Long> {
        val groupedDocs = ChannelMessageGrouper.groupLibraryDocuments(messages)
        var highestId = channel.lastSyncedMessageId
        var indexedCount = 0

        for (entry in groupedDocs) {
            val docMsg = entry.videoMessage
            val fileId = docMsg.fileId ?: continue
            if (docMsg.messageId > highestId) highestId = docMsg.messageId

            val titleId = "book_${channel.chatId}_${docMsg.messageId}"
            val existing = catalogDao.getTitleById(titleId)
            var posterPath = existing?.telegramPosterPath
            val posterPhotoFileId = entry.posterPhotoFileId
            if (posterPath == null && posterPhotoFileId != null) {
                posterPath = telegramClient.downloadThumbnail(posterPhotoFileId)
            }

            val format = entry.parsed.quality ?: MediaFilenameParser.extractDocumentFormat(docMsg.fileName, docMsg.mimeType)
            val now = System.currentTimeMillis()
            catalogDao.upsertTitle(
                CatalogTitleEntity(
                    id = titleId,
                    mediaType = MediaType.BOOK.name,
                    title = entry.parsed.cleanTitle,
                    synopsis = entry.synopsisFromTelegram ?: existing?.synopsis,
                    genresCsv = listOfNotNull(format, docMsg.topicTitle?.takeIf { it.isNotBlank() }).joinToString(","),
                    telegramPosterFileId = posterPhotoFileId ?: existing?.telegramPosterFileId,
                    telegramPosterPath = posterPath,
                    isFavorite = existing?.isFavorite ?: false,
                    addedAt = existing?.addedAt ?: now,
                    updatedAt = now,
                ),
            )

            catalogDao.upsertSource(
                MediaSourceEntity(
                    id = "${channel.chatId}_${docMsg.messageId}",
                    titleId = titleId,
                    chatId = channel.chatId,
                    messageId = docMsg.messageId,
                    topicId = docMsg.topicId,
                    episodeName = entry.parsed.cleanTitle,
                    telegramFileId = fileId,
                    telegramRemoteFileId = docMsg.remoteFileId.orEmpty(),
                    fileName = docMsg.fileName ?: "documento_${docMsg.messageId}.pdf",
                    mimeType = docMsg.mimeType ?: "application/pdf",
                    fileSize = docMsg.fileSize,
                    durationSec = 0,
                    quality = format,
                    messageDate = docMsg.dateEpochSec,
                    contentKind = "DOCUMENT",
                    moduleName = docMsg.topicTitle,
                ),
            )
            indexedCount++
        }

        return indexedCount to highestId
    }

    private fun slugify(input: String): String {
        val normalized = Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        return normalized.ifBlank { "item_${input.hashCode()}" }
    }
}
