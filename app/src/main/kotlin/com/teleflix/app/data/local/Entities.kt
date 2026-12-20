package com.teleflix.app.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey val chatId: Long,
    val title: String,
    val isSupergroup: Boolean,
    val isForum: Boolean,
    val enabled: Boolean = false,
    val lastSyncedMessageId: Long = 0L,
    val lastSyncedAt: Long = 0L,
    val videoCount: Int = 0,
    val photoLocalPath: String? = null,
    val category: String = "MOVIES_SERIES", // "MOVIES_SERIES", "COURSES", "LIBRARY"
    val blocked: Boolean = false,
)

@Entity(
    tableName = "catalog_titles",
    indices = [
        Index(value = ["mediaType"]),
        Index(value = ["tmdbId"]),
        Index(value = ["isFavorite"]),
        Index(value = ["updatedAt"]),
    ],
)
data class CatalogTitleEntity(
    @PrimaryKey val id: String,
    val mediaType: String, // "MOVIE" or "SERIES"
    val title: String,
    val originalTitle: String? = null,
    val synopsis: String? = null,
    val year: Int? = null,
    val tmdbId: Int? = null,
    val rating: Double? = null,
    val genresCsv: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val telegramPosterFileId: Int? = null,
    val telegramPosterPath: String? = null,
    val isFavorite: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val displayPoster: String?
        get() = posterUrl?.takeIf { it.isNotBlank() } ?: telegramPosterPath?.takeIf { it.isNotBlank() }

    val displayBackdrop: String?
        get() = backdropUrl?.takeIf { it.isNotBlank() } ?: displayPoster

    val genres: List<String>
        get() = genresCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
}

@Entity(
    tableName = "media_sources",
    foreignKeys = [
        ForeignKey(
            entity = CatalogTitleEntity::class,
            parentColumns = ["id"],
            childColumns = ["titleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["titleId"]),
        Index(value = ["chatId", "messageId"], unique = true),
    ],
)
data class MediaSourceEntity(
    @PrimaryKey val id: String,
    val titleId: String,
    val chatId: Long,
    val messageId: Long,
    val topicId: Int? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeName: String? = null,
    val episodeOverview: String? = null,
    val episodeStillUrl: String? = null,
    val telegramFileId: Int,
    val telegramRemoteFileId: String,
    val fileName: String,
    val mimeType: String,
    val fileSize: Long,
    val durationSec: Int,
    val quality: String? = null,
    val audioTagsCsv: String = "",
    val messageDate: Int = 0,
    val contentKind: String = "VIDEO", // "VIDEO" or "DOCUMENT"
    val moduleName: String? = null,
) {
    val isDocument: Boolean
        get() = contentKind == "DOCUMENT"

    val audioTags: List<String>
        get() = audioTagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }

    val label: String
        get() {
            val parts = mutableListOf<String>()
            if (!quality.isNullOrBlank()) parts.add(quality)
            if (audioTags.isNotEmpty()) parts.add(audioTags.joinToString(" / "))
            return parts.joinToString(" • ").ifBlank { fileName }
        }
}

@Entity(
    tableName = "watch_progress",
    indices = [Index(value = ["titleId"]), Index(value = ["updatedAt"])],
)
data class WatchProgressEntity(
    @PrimaryKey val sourceId: String,
    val titleId: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val completed: Boolean,
)

data class ContinueWatchingItem(
    @Embedded(prefix = "p_") val progress: WatchProgressEntity,
    @Embedded(prefix = "t_") val title: CatalogTitleEntity,
    @Embedded(prefix = "s_") val source: MediaSourceEntity,
) {
    val progressFraction: Float
        get() = if (progress.durationMs > 0L) {
            (progress.positionMs.toFloat() / progress.durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

data class MediaSourceWithProgress(
    @Embedded val source: MediaSourceEntity,
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    val completed: Boolean? = null,
)
