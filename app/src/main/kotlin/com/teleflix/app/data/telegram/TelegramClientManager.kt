package com.teleflix.app.data.telegram

import android.content.Context
import android.os.Build
import com.teleflix.app.BuildConfig
import com.teleflix.core.domain.model.RawMessageKind
import com.teleflix.core.domain.model.RawTelegramMessage
import com.teleflix.core.domain.parser.MediaFilenameParser
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.AuthorizationState
import dev.g000sha256.tdl.dto.AuthorizationStateClosed
import dev.g000sha256.tdl.dto.AuthorizationStateClosing
import dev.g000sha256.tdl.dto.AuthorizationStateLoggingOut
import dev.g000sha256.tdl.dto.AuthorizationStateReady
import dev.g000sha256.tdl.dto.AuthorizationStateWaitCode
import dev.g000sha256.tdl.dto.AuthorizationStateWaitPassword
import dev.g000sha256.tdl.dto.AuthorizationStateWaitPhoneNumber
import dev.g000sha256.tdl.dto.AuthorizationStateWaitTdlibParameters
import dev.g000sha256.tdl.dto.ChatListArchive
import dev.g000sha256.tdl.dto.ChatListMain
import dev.g000sha256.tdl.dto.ChatTypeBasicGroup
import dev.g000sha256.tdl.dto.ChatTypeSupergroup
import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessagePhoto
import dev.g000sha256.tdl.dto.MessageText
import dev.g000sha256.tdl.dto.MessageTopicForum
import dev.g000sha256.tdl.dto.MessageVideo
import dev.g000sha256.tdl.toResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File as JavaFile
import java.util.concurrent.ConcurrentHashMap

sealed interface TelegramAuthUiState {
    data object Uninitialized : TelegramAuthUiState
    data object NeedsCredentials : TelegramAuthUiState
    data object Initializing : TelegramAuthUiState
    data object WaitPhoneNumber : TelegramAuthUiState
    data object WaitCode : TelegramAuthUiState
    data class WaitPassword(val hint: String) : TelegramAuthUiState
    data object Ready : TelegramAuthUiState
    data class Error(val message: String, val previousState: TelegramAuthUiState? = null) : TelegramAuthUiState
}

data class TelegramChannelInfo(
    val chatId: Long,
    val title: String,
    val isSupergroup: Boolean,
    val isForum: Boolean,
)

data class HistoryPageResult(
    val mappedMessages: List<RawTelegramMessage>,
    val rawCount: Int,
    val oldestMessageId: Long,
    val errorMessage: String? = null,
)

class TelegramClientManager(
    private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var client: TdlClient? = null
    private var updatesJobs: List<Job> = emptyList()
    private var currentApiId: Int = 0
    private var currentApiHash: String = ""

    private val _authState = MutableStateFlow<TelegramAuthUiState>(TelegramAuthUiState.Uninitialized)
    val authState: StateFlow<TelegramAuthUiState> = _authState.asStateFlow()

    private val fileUpdateEvents = MutableSharedFlow<File>(extraBufferCapacity = 256)
    private val latestFiles = ConcurrentHashMap<Int, File>()

    private val tdlibDbDir: JavaFile
        get() = JavaFile(context.filesDir, "tdlib_db").apply { mkdirs() }

    private val tdlibFilesDir: JavaFile
        get() = JavaFile(context.filesDir, "tdlib_files").apply { mkdirs() }

    fun initialize(apiId: Int, apiHash: String) {
        if (apiId <= 0 || apiHash.isBlank()) {
            _authState.value = TelegramAuthUiState.NeedsCredentials
            return
        }
        if (client != null && currentApiId == apiId && currentApiHash == apiHash &&
            _authState.value !is TelegramAuthUiState.Uninitialized &&
            _authState.value !is TelegramAuthUiState.NeedsCredentials &&
            _authState.value !is TelegramAuthUiState.Error
        ) {
            return
        }

        currentApiId = apiId
        currentApiHash = apiHash.trim()
        _authState.value = TelegramAuthUiState.Initializing

        tearDownClient()

        val newClient = TdlClient.create()
        client = newClient

        // Subscribe BEFORE issuing any requests (tdl-coroutines update flows have no replay)
        val authJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            newClient.authorizationStateUpdates.collect { update ->
                handleAuthorizationState(update.authorizationState)
            }
        }
        val fileJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            newClient.fileUpdates.collect { update ->
                latestFiles[update.file.id] = update.file
                fileUpdateEvents.tryEmit(update.file)
            }
        }
        updatesJobs = listOf(authJob, fileJob)

        scope.launch {
            val stateResult = newClient.getAuthorizationState()
            if (stateResult is TdlResult.Success) {
                handleAuthorizationState(stateResult.result)
            } else if (stateResult is TdlResult.Failure) {
                _authState.value = TelegramAuthUiState.Error(stateResult.message)
            }
        }
    }

    private suspend fun handleAuthorizationState(state: AuthorizationState) {
        val activeClient = client ?: return
        when (state) {
            is AuthorizationStateWaitTdlibParameters -> {
                val res = activeClient.setTdlibParameters(
                    useTestDc = false,
                    databaseDirectory = tdlibDbDir.absolutePath,
                    filesDirectory = tdlibFilesDir.absolutePath,
                    databaseEncryptionKey = ByteArray(0),
                    useFileDatabase = true,
                    useChatInfoDatabase = true,
                    useMessageDatabase = true,
                    useSecretChats = false,
                    apiId = currentApiId,
                    apiHash = currentApiHash,
                    systemLanguageCode = "pt",
                    deviceModel = Build.MODEL.ifBlank { "Android" },
                    systemVersion = Build.VERSION.RELEASE.ifBlank { "14" },
                    applicationVersion = BuildConfig.VERSION_NAME,
                )
                if (res is TdlResult.Failure) {
                    _authState.value = TelegramAuthUiState.Error("Erro ao configurar TDLib: ${res.message}")
                }
            }

            is AuthorizationStateWaitPhoneNumber -> {
                _authState.value = TelegramAuthUiState.WaitPhoneNumber
            }

            is AuthorizationStateWaitCode -> {
                _authState.value = TelegramAuthUiState.WaitCode
            }

            is AuthorizationStateWaitPassword -> {
                _authState.value = TelegramAuthUiState.WaitPassword(state.passwordHint)
            }

            is AuthorizationStateReady -> {
                _authState.value = TelegramAuthUiState.Ready
            }

            is AuthorizationStateLoggingOut,
            is AuthorizationStateClosing,
            -> {
                _authState.value = TelegramAuthUiState.Initializing
            }

            is AuthorizationStateClosed -> {
                if (currentApiId > 0 && currentApiHash.isNotBlank()) {
                    _authState.value = TelegramAuthUiState.Uninitialized
                    initialize(currentApiId, currentApiHash)
                } else {
                    _authState.value = TelegramAuthUiState.NeedsCredentials
                }
            }

            else -> Unit
        }
    }

    suspend fun sendPhoneNumber(phone: String): Result<Unit> {
        val activeClient = client ?: return Result.failure(IllegalStateException("Cliente TDLib não inicializado."))
        return activeClient.setAuthenticationPhoneNumber(
            phoneNumber = phone.trim(),
            settings = null,
        ).toResult().map { }
    }

    suspend fun sendAuthCode(code: String): Result<Unit> {
        val activeClient = client ?: return Result.failure(IllegalStateException("Cliente TDLib não inicializado."))
        return activeClient.checkAuthenticationCode(code.trim()).toResult().map { }
    }

    suspend fun sendPassword(password: String): Result<Unit> {
        val activeClient = client ?: return Result.failure(IllegalStateException("Cliente TDLib não inicializado."))
        return activeClient.checkAuthenticationPassword(password).toResult().map { }
    }

    suspend fun logOut(): Result<Unit> {
        val activeClient = client ?: return Result.success(Unit)
        return activeClient.logOut().toResult().map { }
    }

    suspend fun loadChannelChats(): List<TelegramChannelInfo> = withContext(Dispatchers.IO) {
        val activeClient = client ?: return@withContext emptyList()
        // Preload both Main and Archive chat lists so muted/archived movie channels appear
        runCatching { activeClient.loadChats(chatList = ChatListMain(), limit = 150) }
        runCatching { activeClient.loadChats(chatList = ChatListArchive(), limit = 150) }

        val mainIds = (activeClient.getChats(chatList = ChatListMain(), limit = 200) as? TdlResult.Success)?.result?.chatIds ?: LongArray(0)
        val archIds = (activeClient.getChats(chatList = ChatListArchive(), limit = 200) as? TdlResult.Success)?.result?.chatIds ?: LongArray(0)
        val allIds = (mainIds.asList() + archIds.asList()).distinct()

        val channels = mutableListOf<TelegramChannelInfo>()
        for (chatId in allIds) {
            val chatRes = activeClient.getChat(chatId)
            val chat = (chatRes as? TdlResult.Success)?.result ?: continue
            when (val type = chat.type) {
                is ChatTypeSupergroup -> {
                    val supergroup = (activeClient.getSupergroup(type.supergroupId) as? TdlResult.Success)?.result
                    channels.add(
                        TelegramChannelInfo(
                            chatId = chat.id,
                            title = chat.title,
                            isSupergroup = true,
                            isForum = supergroup?.isForum == true,
                        ),
                    )
                }

                is ChatTypeBasicGroup -> {
                    channels.add(
                        TelegramChannelInfo(
                            chatId = chat.id,
                            title = chat.title,
                            isSupergroup = false,
                            isForum = false,
                        ),
                    )
                }

                else -> Unit
            }
        }
        channels.sortedBy { it.title.lowercase() }
    }

    suspend fun fetchForumTopics(chatId: Long): Map<Int, String> = withContext(Dispatchers.IO) {
        val activeClient = client ?: return@withContext emptyMap()
        val resultMap = mutableMapOf<Int, String>()
        var offsetDate = 0
        var offsetMessageId = 0L
        var offsetForumTopicId = 0

        repeat(5) {
            val res = activeClient.getForumTopics(
                chatId = chatId,
                query = "",
                iconCustomEmojiId = 0L,
                excludeOpen = false,
                excludeClosed = false,
                offsetDate = offsetDate,
                offsetMessageId = offsetMessageId,
                offsetForumTopicId = offsetForumTopicId,
                limit = 100,
            )
            val topics = (res as? TdlResult.Success)?.result ?: return@withContext resultMap
            if (topics.topics.isEmpty()) return@withContext resultMap
            for (topic in topics.topics) {
                resultMap[topic.info.forumTopicId] = topic.info.name
            }
            if (topics.nextOffsetForumTopicId == 0 && topics.nextOffsetMessageId == 0L) {
                return@withContext resultMap
            }
            offsetDate = topics.nextOffsetDate
            offsetMessageId = topics.nextOffsetMessageId
            offsetForumTopicId = topics.nextOffsetForumTopicId
        }
        resultMap
    }

    suspend fun openChat(chatId: Long) = withContext(Dispatchers.IO) {
        val activeClient = client ?: return@withContext
        runCatching { activeClient.openChat(chatId) }
    }

    suspend fun closeChat(chatId: Long) = withContext(Dispatchers.IO) {
        val activeClient = client ?: return@withContext
        runCatching { activeClient.closeChat(chatId) }
    }

    suspend fun fetchChannelHistory(
        chatId: Long,
        fromMessageId: Long = 0L,
        limit: Int = 100,
        topicTitles: Map<Int, String> = emptyMap(),
    ): HistoryPageResult = withContext(Dispatchers.IO) {
        val activeClient = client ?: return@withContext HistoryPageResult(
            mappedMessages = emptyList(),
            rawCount = 0,
            oldestMessageId = 0L,
            errorMessage = "Cliente Telegram desconectado.",
        )
        val res = activeClient.getChatHistory(
            chatId = chatId,
            fromMessageId = fromMessageId,
            offset = 0,
            limit = limit,
            onlyLocal = false,
        )
        when (res) {
            is TdlResult.Success -> {
                val rawMessages = res.result.messages.filterNotNull()
                val mapped = rawMessages.mapNotNull { msg ->
                    runCatching { mapMessage(msg, topicTitles) }.getOrNull()
                }
                val oldestId = rawMessages.lastOrNull()?.id ?: 0L
                HistoryPageResult(
                    mappedMessages = mapped,
                    rawCount = rawMessages.size,
                    oldestMessageId = oldestId,
                )
            }

            is TdlResult.Failure -> {
                HistoryPageResult(
                    mappedMessages = emptyList(),
                    rawCount = 0,
                    oldestMessageId = 0L,
                    errorMessage = res.message.ifBlank { "TDLib erro ${res.code}" },
                )
            }
        }
    }

    private fun mapMessage(
        message: Message,
        topicTitles: Map<Int, String>,
    ): RawTelegramMessage? {
        val topicId = (message.topicId as? MessageTopicForum)?.forumTopicId
        val topicTitle = topicId?.let { topicTitles[it] }

        return when (val content = message.content) {
            is MessageVideo -> {
                val vid = content.video
                val coverFile = content.cover?.sizes?.lastOrNull()?.photo ?: vid.thumbnail?.file
                RawTelegramMessage(
                    messageId = message.id,
                    chatId = message.chatId,
                    dateEpochSec = message.date,
                    topicId = topicId,
                    topicTitle = topicTitle,
                    mediaAlbumId = message.mediaAlbumId,
                    kind = RawMessageKind.VIDEO,
                    fileId = vid.video.id,
                    remoteFileId = vid.video.remote.id,
                    fileName = vid.fileName.ifBlank { "video_${message.id}.mp4" },
                    mimeType = vid.mimeType.ifBlank { "video/mp4" },
                    fileSize = vid.video.size.takeIf { it > 0 } ?: vid.video.expectedSize,
                    durationSec = vid.duration,
                    width = vid.width,
                    height = vid.height,
                    thumbnailFileId = coverFile?.id,
                    caption = content.caption.text,
                )
            }

            is MessageDocument -> {
                val doc = content.document
                if (MediaFilenameParser.isVideoDocument(doc.mimeType, doc.fileName)) {
                    RawTelegramMessage(
                        messageId = message.id,
                        chatId = message.chatId,
                        dateEpochSec = message.date,
                        topicId = topicId,
                        topicTitle = topicTitle,
                        mediaAlbumId = message.mediaAlbumId,
                        kind = RawMessageKind.VIDEO,
                        fileId = doc.document.id,
                        remoteFileId = doc.document.remote.id,
                        fileName = doc.fileName.ifBlank { "video_${message.id}.mkv" },
                        mimeType = doc.mimeType.ifBlank { guessVideoMime(doc.fileName) },
                        fileSize = doc.document.size.takeIf { it > 0 } ?: doc.document.expectedSize,
                        thumbnailFileId = doc.thumbnail?.file?.id,
                        caption = content.caption.text,
                    )
                } else if (MediaFilenameParser.isLibraryDocument(doc.mimeType, doc.fileName)) {
                    RawTelegramMessage(
                        messageId = message.id,
                        chatId = message.chatId,
                        dateEpochSec = message.date,
                        topicId = topicId,
                        topicTitle = topicTitle,
                        mediaAlbumId = message.mediaAlbumId,
                        kind = RawMessageKind.DOCUMENT,
                        fileId = doc.document.id,
                        remoteFileId = doc.document.remote.id,
                        fileName = doc.fileName.ifBlank { "documento_${message.id}.pdf" },
                        mimeType = doc.mimeType.ifBlank { guessDocumentMime(doc.fileName) },
                        fileSize = doc.document.size.takeIf { it > 0 } ?: doc.document.expectedSize,
                        thumbnailFileId = doc.thumbnail?.file?.id,
                        caption = content.caption.text,
                    )
                } else {
                    null
                }
            }

            is MessagePhoto -> {
                val bestPhoto = content.photo.sizes.maxByOrNull { it.width * it.height }?.photo
                RawTelegramMessage(
                    messageId = message.id,
                    chatId = message.chatId,
                    dateEpochSec = message.date,
                    topicId = topicId,
                    topicTitle = topicTitle,
                    mediaAlbumId = message.mediaAlbumId,
                    kind = RawMessageKind.PHOTO,
                    fileId = bestPhoto?.id,
                    remoteFileId = bestPhoto?.remote?.id,
                    caption = content.caption.text,
                )
            }

            is MessageText -> {
                if (content.text.text.isBlank()) return null
                RawTelegramMessage(
                    messageId = message.id,
                    chatId = message.chatId,
                    dateEpochSec = message.date,
                    topicId = topicId,
                    topicTitle = topicTitle,
                    mediaAlbumId = message.mediaAlbumId,
                    kind = RawMessageKind.TEXT,
                    caption = content.text.text,
                )
            }

            else -> null
        }
    }

    suspend fun resolveFile(fileId: Int, remoteFileId: String): File? = withContext(Dispatchers.IO) {
        val activeClient = client ?: return@withContext null
        if (fileId > 0) {
            val res = activeClient.getFile(fileId)
            if (res is TdlResult.Success) {
                latestFiles[res.result.id] = res.result
                return@withContext res.result
            }
        }
        if (remoteFileId.isNotBlank()) {
            val res = activeClient.getRemoteFile(remoteFileId = remoteFileId, fileType = null)
            if (res is TdlResult.Success) {
                latestFiles[res.result.id] = res.result
                return@withContext res.result
            }
        }
        null
    }

    /**
     * Ensures at least [minBytes] starting at [offset] are downloaded on local disk via TDLib
     * and returns the local file path (progressive streaming without waiting for the whole file).
     */
    suspend fun ensureFileRangeDownloaded(
        fileId: Int,
        offset: Long,
        requestLength: Long,
        minBytes: Long,
        priority: Int = 32,
        timeoutMs: Long = 35_000L,
    ): String? = withContext(Dispatchers.IO) {
        val activeClient = client ?: return@withContext null
        val safeOffset = offset.coerceAtLeast(0L)
        val safeLimit = requestLength.coerceAtLeast(minBytes)

        // Check existing state first
        val current = (activeClient.getFile(fileId) as? TdlResult.Success)?.result
            ?: latestFiles[fileId]
        val totalSize = current?.size?.takeIf { it > 0 } ?: current?.expectedSize ?: 0L
        val targetBytes = if (totalSize > 0 && safeOffset + minBytes > totalSize) {
            (totalSize - safeOffset).coerceAtLeast(1L)
        } else {
            minBytes
        }

        if (current != null && current.local.path.isNotBlank()) {
            if (current.local.isDownloadingCompleted) return@withContext current.local.path
            val prefix = (activeClient.getFileDownloadedPrefixSize(fileId, safeOffset) as? TdlResult.Success)?.result?.size ?: 0L
            if (prefix >= targetBytes) return@withContext current.local.path
        }

        val dlResult = activeClient.downloadFile(
            fileId = fileId,
            priority = priority,
            offset = safeOffset,
            limit = safeLimit,
            synchronous = false,
        )
        if (dlResult is TdlResult.Success) {
            val file = dlResult.result
            latestFiles[file.id] = file
            if (file.local.isDownloadingCompleted && file.local.path.isNotBlank()) {
                return@withContext file.local.path
            }
        }

        // Wait until TDLib reports enough contiguous bytes starting from safeOffset
        val ready = withTimeoutOrNull(timeoutMs) {
            fileUpdateEvents.first { updated ->
                if (updated.id != fileId) return@first false
                if (updated.local.path.isBlank()) return@first false
                if (updated.local.isDownloadingCompleted) return@first true
                val prefix = (activeClient.getFileDownloadedPrefixSize(fileId, safeOffset) as? TdlResult.Success)?.result?.size ?: 0L
                prefix >= targetBytes
            }
        }

        val finalFile = ready ?: (activeClient.getFile(fileId) as? TdlResult.Success)?.result ?: latestFiles[fileId]
        finalFile?.local?.path?.takeIf { it.isNotBlank() && JavaFile(it).exists() }
    }

    suspend fun downloadThumbnail(fileId: Int): String? = withContext(Dispatchers.IO) {
        val activeClient = client ?: return@withContext null
        withTimeoutOrNull(8_000L) {
            val res = activeClient.downloadFile(
                fileId = fileId,
                priority = 16,
                offset = 0L,
                limit = 0L,
                synchronous = true,
            )
            val file = (res as? TdlResult.Success)?.result ?: return@withTimeoutOrNull null
            file.local.path.takeIf { it.isNotBlank() && JavaFile(it).exists() }
        }
    }

    /**
     * Downloads a full document (PDF, EPUB, DOCX, etc.) from Telegram with progress updates.
     */
    suspend fun downloadDocumentFile(
        fileId: Int,
        remoteFileId: String,
        onProgress: (Float) -> Unit = {},
    ): Result<JavaFile> = withContext(Dispatchers.IO) {
        runCatching {
            val activeClient = client ?: throw IllegalStateException("Telegram não conectado.")
            val resolved = resolveFile(fileId, remoteFileId)
                ?: throw IllegalStateException("Arquivo não encontrado no Telegram.")
            val resolvedId = resolved.id

            if (resolved.local.isDownloadingCompleted && resolved.local.path.isNotBlank()) {
                val existing = JavaFile(resolved.local.path)
                if (existing.exists() && existing.length() > 0L) {
                    onProgress(1f)
                    return@runCatching existing
                }
            }

            val dlRes = activeClient.downloadFile(
                fileId = resolvedId,
                priority = 32,
                offset = 0L,
                limit = 0L,
                synchronous = false,
            )
            if (dlRes is TdlResult.Failure) {
                throw IllegalStateException("Erro ao baixar do Telegram: ${dlRes.message}")
            }

            val completedFile = withTimeoutOrNull(180_000L) {
                fileUpdateEvents.first { updated ->
                    if (updated.id != resolvedId) return@first false
                    val total = updated.size.takeIf { it > 0 } ?: updated.expectedSize
                    if (total > 0L) {
                        val pct = (updated.local.downloadedSize.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        onProgress(pct)
                    }
                    updated.local.isDownloadingCompleted && updated.local.path.isNotBlank()
                }
            } ?: (activeClient.getFile(resolvedId) as? TdlResult.Success)?.result

            val path = completedFile?.local?.path.orEmpty()
            val outFile = JavaFile(path)
            if (path.isBlank() || !outFile.exists() || outFile.length() <= 0L) {
                throw IllegalStateException("Download incompleto ou expirado. Tente novamente.")
            }
            onProgress(1f)
            outFile
        }
    }

    fun getVideoCacheSizeMb(): Long {
        val dirs = listOf(JavaFile(tdlibFilesDir, "videos"), JavaFile(tdlibFilesDir, "documents"))
        val totalBytes = dirs.filter { it.exists() }.sumOf { dir ->
            dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }
        return totalBytes / (1024L * 1024L)
    }

    suspend fun clearVideoCache(keepMaxMb: Int = 0) = withContext(Dispatchers.IO) {
        val dirs = listOf(JavaFile(tdlibFilesDir, "videos"), JavaFile(tdlibFilesDir, "documents"))
        val files = dirs.filter { it.exists() }
            .flatMap { dir -> dir.walkTopDown().filter { it.isFile }.toList() }
            .sortedBy { it.lastModified() }

        var totalBytes = files.sumOf { it.length() }
        val limitBytes = keepMaxMb.coerceAtLeast(0).toLong() * 1024L * 1024L
        for (file in files) {
            if (totalBytes <= limitBytes) break
            val size = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) {
                totalBytes -= size
            }
        }
    }

    private fun guessVideoMime(fileName: String): String {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".mkv") -> "video/x-matroska"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".avi") -> "video/x-msvideo"
            lower.endsWith(".mov") -> "video/quicktime"
            lower.endsWith(".ts") -> "video/mp2t"
            else -> "video/mp4"
        }
    }

    private fun guessDocumentMime(fileName: String): String {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".epub") -> "application/epub+zip"
            lower.endsWith(".mobi") || lower.endsWith(".azw") || lower.endsWith(".azw3") -> "application/x-mobipocket-ebook"
            lower.endsWith(".cbz") -> "application/vnd.comicbook+zip"
            lower.endsWith(".cbr") -> "application/vnd.comicbook-rar"
            lower.endsWith(".docx") -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            lower.endsWith(".doc") -> "application/msword"
            lower.endsWith(".pptx") -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            lower.endsWith(".txt") -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    private fun tearDownClient() {
        updatesJobs.forEach { it.cancel() }
        updatesJobs = emptyList()
        client = null
    }
}
