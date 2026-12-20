package com.teleflix.app.data.sync

import com.teleflix.app.data.local.CatalogDao
import com.teleflix.app.data.local.CatalogTitleEntity
import com.teleflix.app.data.local.ChannelDao
import com.teleflix.app.data.local.MediaSourceEntity
import com.teleflix.app.data.prefs.UserSettingsRepository
import com.teleflix.app.data.telegram.TelegramClientManager
import com.teleflix.app.data.tmdb.TmdbEnricher
import com.teleflix.core.domain.model.MediaType
import com.teleflix.core.domain.model.RawTelegramMessage
import com.teleflix.core.domain.parser.ChannelMessageGrouper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale

data class SyncStatus(
    val isSyncing: Boolean = false,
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
    private val settingsRepository: UserSettingsRepository,
) {
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _syncStatus = MutableStateFlow(SyncStatus())
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    fun startSyncEnabledChannels(maxMessagesPerChannel: Int = 1500) {
        if (_syncStatus.value.isSyncing) return
        syncScope.launch {
            syncEnabledChannels(maxMessagesPerChannel)
        }
    }

    suspend fun refreshChannelList(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val remoteChannels = telegramClient.loadChannelChats()
            val entities = remoteChannels.map { info ->
                val existing = channelDao.getById(info.chatId)
                com.teleflix.app.data.local.ChannelEntity(
                    chatId = info.chatId,
                    title = info.title,
                    isSupergroup = info.isSupergroup,
                    isForum = info.isForum,
                    enabled = existing?.enabled ?: false,
                    lastSyncedMessageId = existing?.lastSyncedMessageId ?: 0L,
                    lastSyncedAt = existing?.lastSyncedAt ?: 0L,
                    videoCount = existing?.videoCount ?: 0,
                    photoLocalPath = existing?.photoLocalPath,
                )
            }
            channelDao.upsertAll(entities)
            entities.size
        }
    }

    suspend fun syncEnabledChannels(maxMessagesPerChannel: Int = 1500) = withContext(Dispatchers.IO) {
        if (_syncStatus.value.isSyncing) return@withContext
        val enabledChannels = channelDao.getEnabled()
        if (enabledChannels.isEmpty()) {
            _syncStatus.value = SyncStatus(errorMessage = "Selecione ao menos um canal para sincronizar.")
            return@withContext
        }

        val settings = settingsRepository.getSettings()
        tmdbEnricher.clearSessionCache()

        _syncStatus.value = SyncStatus(
            isSyncing = true,
            totalChannels = enabledChannels.size,
        )

        var totalVideosIndexed = 0
        val channelErrors = mutableListOf<String>()

        try {
            enabledChannels.forEachIndexed { index, channel ->
                _syncStatus.value = _syncStatus.value.copy(
                    currentChannelTitle = channel.title,
                    processedChannels = index,
                )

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
                    val maxPages = 40
                    var pageError: String? = null

                    while (fetchedRawCount < maxMessagesPerChannel && pagesFetched < maxPages) {
                        var page = telegramClient.fetchChannelHistory(
                            chatId = channel.chatId,
                            fromMessageId = fromMessageId,
                            limit = pageSize,
                            topicTitles = topicTitles,
                        )
                        // TDLib sometimes returns an empty first page on a cold chat before fetching from server
                        if (page.errorMessage == null && page.rawCount == 0 && fromMessageId == 0L) {
                            delay(500)
                            page = telegramClient.fetchChannelHistory(
                                chatId = channel.chatId,
                                fromMessageId = 0L,
                                limit = pageSize,
                                topicTitles = topicTitles,
                            )
                        }
                        if (page.errorMessage != null) {
                            pageError = page.errorMessage
                            break
                        }
                        if (page.rawCount == 0 || page.oldestMessageId == 0L || page.oldestMessageId == fromMessageId) {
                            break
                        }
                        collectedMessages.addAll(page.mappedMessages)
                        fetchedRawCount += page.rawCount
                        pagesFetched++
                        fromMessageId = page.oldestMessageId
                    }

                    if (pageError != null && collectedMessages.isEmpty()) {
                        channelErrors.add("${channel.title}: $pageError")
                        _syncStatus.value = _syncStatus.value.copy(processedChannels = index + 1)
                        return@forEachIndexed
                    }

                    val groupedEntries = ChannelMessageGrouper.group(collectedMessages)
                    var highestMessageId = channel.lastSyncedMessageId

                    for (entry in groupedEntries) {
                        val videoMsg = entry.videoMessage
                        val fileId = videoMsg.fileId ?: continue
                        val remoteFileId = videoMsg.remoteFileId.orEmpty()
                        if (videoMsg.messageId > highestMessageId) {
                            highestMessageId = videoMsg.messageId
                        }

                        val enriched = if (settings.hasTmdbKey) {
                            tmdbEnricher.enrichTitle(entry.parsed, settings.tmdbApiKey, settings.tmdbLanguage)
                        } else {
                            null
                        }

                        val titleId = if (enriched != null) {
                            "${entry.parsed.mediaType.name.lowercase(Locale.ROOT)}_tmdb_${enriched.tmdbId}"
                        } else {
                            "${entry.parsed.mediaType.name.lowercase(Locale.ROOT)}_${slugify(entry.parsed.cleanTitle)}_${entry.parsed.year ?: 0}"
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
                            mediaType = entry.parsed.mediaType.name,
                            title = enriched?.title?.ifBlank { entry.parsed.cleanTitle } ?: entry.parsed.cleanTitle,
                            originalTitle = enriched?.originalTitle ?: existingTitle?.originalTitle,
                            synopsis = enriched?.synopsis ?: entry.synopsisFromTelegram ?: existingTitle?.synopsis,
                            year = enriched?.year ?: entry.parsed.year ?: existingTitle?.year,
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
                            entry.parsed.mediaType == MediaType.SERIES &&
                            enriched != null &&
                            entry.parsed.seasonNumber != null &&
                            entry.parsed.episodeNumber != null &&
                            settings.hasTmdbKey
                        ) {
                            tmdbEnricher.enrichEpisode(
                                tmdbTvId = enriched.tmdbId,
                                seasonNumber = entry.parsed.seasonNumber!!,
                                episodeNumber = entry.parsed.episodeNumber!!,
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
                            seasonNumber = entry.parsed.seasonNumber,
                            episodeNumber = entry.parsed.episodeNumber,
                            episodeName = episodeMeta?.episodeName,
                            episodeOverview = episodeMeta?.episodeOverview,
                            episodeStillUrl = episodeMeta?.episodeStillUrl,
                            telegramFileId = fileId,
                            telegramRemoteFileId = remoteFileId,
                            fileName = videoMsg.fileName ?: "video_${videoMsg.messageId}.mp4",
                            mimeType = videoMsg.mimeType ?: "video/mp4",
                            fileSize = videoMsg.fileSize,
                            durationSec = videoMsg.durationSec,
                            quality = entry.parsed.quality,
                            audioTagsCsv = entry.parsed.audioTags.joinToString(","),
                            messageDate = videoMsg.dateEpochSec,
                        )
                        catalogDao.upsertSource(sourceEntity)
                        totalVideosIndexed++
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
                        videosIndexed = totalVideosIndexed,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    channelErrors.add("${channel.title}: $detail")
                    _syncStatus.value = _syncStatus.value.copy(processedChannels = index + 1)
                }
            }

            catalogDao.pruneOrphanTitles()

            _syncStatus.value = SyncStatus(
                isSyncing = false,
                processedChannels = enabledChannels.size,
                totalChannels = enabledChannels.size,
                videosIndexed = totalVideosIndexed,
                errorMessage = if (channelErrors.isNotEmpty()) {
                    "Avisos na sincronização: ${channelErrors.joinToString(" | ")}"
                } else {
                    null
                },
            )
        } catch (ce: CancellationException) {
            _syncStatus.value = _syncStatus.value.copy(isSyncing = false)
            throw ce
        } catch (e: Exception) {
            val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            _syncStatus.value = _syncStatus.value.copy(
                isSyncing = false,
                errorMessage = "Erro ao sincronizar canais ($detail).",
            )
        }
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
