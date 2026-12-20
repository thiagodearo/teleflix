package com.teleflix.core.domain.model

enum class ChannelCategory {
    MOVIES_SERIES,
    COURSES,
    LIBRARY,
}

enum class MediaType {
    MOVIE,
    SERIES,
    COURSE,
    BOOK,
}

enum class RawMessageKind {
    VIDEO,
    DOCUMENT,
    PHOTO,
    TEXT,
    OTHER,
}

data class ParsedMediaInfo(
    val cleanTitle: String,
    val mediaType: MediaType,
    val year: Int? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val quality: String? = null,
    val audioTags: List<String> = emptyList(),
    val rawFileName: String = "",
)

data class RawTelegramMessage(
    val messageId: Long,
    val chatId: Long,
    val dateEpochSec: Int,
    val topicId: Int? = null,
    val topicTitle: String? = null,
    val mediaAlbumId: Long = 0L,
    val kind: RawMessageKind,
    val fileId: Int? = null,
    val remoteFileId: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val fileSize: Long = 0L,
    val durationSec: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val thumbnailFileId: Int? = null,
    val caption: String = "",
)

data class GroupedMediaEntry(
    val videoMessage: RawTelegramMessage,
    val parsed: ParsedMediaInfo,
    val synopsisFromTelegram: String? = null,
    val posterPhotoFileId: Int? = null,
    val posterPhotoRemoteId: String? = null,
)
