package com.teleflix.core.domain.parser

import com.teleflix.core.domain.model.GroupedMediaEntry
import com.teleflix.core.domain.model.RawMessageKind
import com.teleflix.core.domain.model.RawTelegramMessage

/**
 * Groups mixed Telegram channel messages into structured media entries:
 * 1. Video with its own caption or descriptive filename.
 * 2. Photo (or Text) header message with title/synopsis followed by one or more videos
 *    (within [maxContextWindowSec] in the same topic, or linked by [RawTelegramMessage.mediaAlbumId]).
 * 3. Forum Topic context ([RawTelegramMessage.topicTitle]) for episode-only video filenames.
 */
object ChannelMessageGrouper {

    private const val DEFAULT_MAX_CONTEXT_WINDOW_SEC = 10 * 60 // 10 minutes

    fun group(
        messages: List<RawTelegramMessage>,
        maxContextWindowSec: Int = DEFAULT_MAX_CONTEXT_WINDOW_SEC,
    ): List<GroupedMediaEntry> {
        if (messages.isEmpty()) return emptyList()

        val sorted = messages.sortedWith(compareBy({ it.dateEpochSec }, { it.messageId }))
        val albumContext = mutableMapOf<Long, RawTelegramMessage>()
        val topicContext = mutableMapOf<Int?, RawTelegramMessage>()
        val results = mutableListOf<GroupedMediaEntry>()

        for (msg in sorted) {
            when (msg.kind) {
                RawMessageKind.PHOTO, RawMessageKind.TEXT -> {
                    val hasUsefulInfo = msg.caption.isNotBlank() || msg.kind == RawMessageKind.PHOTO
                    if (hasUsefulInfo) {
                        if (msg.mediaAlbumId != 0L) {
                            albumContext[msg.mediaAlbumId] = msg
                        }
                        // Prefer messages that have text or a photo poster
                        val existing = topicContext[msg.topicId]
                        val shouldReplace = existing == null ||
                            msg.caption.isNotBlank() ||
                            (msg.kind == RawMessageKind.PHOTO && msg.dateEpochSec - existing.dateEpochSec > maxContextWindowSec)
                        if (shouldReplace) {
                            topicContext[msg.topicId] = msg
                        }
                    }
                }

                RawMessageKind.VIDEO -> {
                    val contextMsg = resolveContextMessage(msg, albumContext, topicContext, maxContextWindowSec)
                    val videoCaption = msg.caption.trim()
                    val contextCaption = contextMsg?.caption?.trim().orEmpty()

                    val videoParsed = MediaFilenameParser.parse(
                        fileName = msg.fileName,
                        caption = videoCaption,
                        topicTitle = msg.topicTitle,
                    )

                    val contextParsed = if (contextCaption.isNotBlank()) {
                        MediaFilenameParser.parse(
                            fileName = null,
                            caption = contextCaption,
                            topicTitle = msg.topicTitle,
                        )
                    } else {
                        null
                    }

                    val fileIsGeneric = MediaFilenameParser.isGenericFilename(
                        stripCommonVideoExt(msg.fileName.orEmpty()),
                    )
                    val captionHasNoTitle = MediaFilenameParser.extractTitleCandidateFromCaption(videoCaption).let { cand ->
                        cand.isBlank() || MediaFilenameParser.parse(fileName = null, caption = cand).cleanTitle.let {
                            it.isBlank() || it == "Sem título"
                        }
                    }

                    val useContextTitle = contextParsed != null &&
                        contextParsed.cleanTitle.isNotBlank() &&
                        contextParsed.cleanTitle != "Sem título" &&
                        (
                            videoParsed.cleanTitle == "Sem título" ||
                                (fileIsGeneric && captionHasNoTitle) ||
                                (
                                    videoParsed.episodeNumber != null &&
                                        videoParsed.cleanTitle.equals(msg.topicTitle, ignoreCase = true)
                                    )
                            )

                    val mergedTitle = if (useContextTitle) {
                        contextParsed.cleanTitle
                    } else {
                        videoParsed.cleanTitle
                    }

                    val mergedYear = videoParsed.year ?: contextParsed?.year
                    val mergedSeason = videoParsed.seasonNumber ?: contextParsed?.seasonNumber
                    val mergedEpisode = videoParsed.episodeNumber
                    val mergedType = if (mergedEpisode != null) {
                        com.teleflix.core.domain.model.MediaType.SERIES
                    } else {
                        videoParsed.mediaType
                    }

                    val mergedAudioTags = (videoParsed.audioTags + (contextParsed?.audioTags.orEmpty())).distinct()
                    val mergedQuality = videoParsed.quality ?: contextParsed?.quality

                    val synopsis = MediaFilenameParser.extractSynopsisFromCaption(videoCaption)
                        ?: MediaFilenameParser.extractSynopsisFromCaption(contextCaption)

                    val posterFileId = if (contextMsg?.kind == RawMessageKind.PHOTO) {
                        contextMsg.fileId
                    } else {
                        null
                    } ?: msg.thumbnailFileId

                    val posterRemoteId = if (contextMsg?.kind == RawMessageKind.PHOTO) {
                        contextMsg.remoteFileId
                    } else {
                        null
                    }

                    results.add(
                        GroupedMediaEntry(
                            videoMessage = msg,
                            parsed = videoParsed.copy(
                                cleanTitle = mergedTitle,
                                mediaType = mergedType,
                                year = mergedYear,
                                seasonNumber = if (mergedType == com.teleflix.core.domain.model.MediaType.SERIES) (mergedSeason ?: 1) else null,
                                episodeNumber = mergedEpisode,
                                quality = mergedQuality,
                                audioTags = mergedAudioTags,
                            ),
                            synopsisFromTelegram = synopsis,
                            posterPhotoFileId = posterFileId,
                            posterPhotoRemoteId = posterRemoteId,
                        ),
                    )
                }

                RawMessageKind.DOCUMENT, RawMessageKind.OTHER -> Unit
            }
        }

        return results
    }

    fun groupLibraryDocuments(
        messages: List<RawTelegramMessage>,
        maxContextWindowSec: Int = DEFAULT_MAX_CONTEXT_WINDOW_SEC,
    ): List<GroupedMediaEntry> {
        if (messages.isEmpty()) return emptyList()

        val sorted = messages.sortedWith(compareBy({ it.dateEpochSec }, { it.messageId }))
        val albumContext = mutableMapOf<Long, RawTelegramMessage>()
        val topicContext = mutableMapOf<Int?, RawTelegramMessage>()
        val results = mutableListOf<GroupedMediaEntry>()

        for (msg in sorted) {
            when (msg.kind) {
                RawMessageKind.PHOTO, RawMessageKind.TEXT -> {
                    val hasUsefulInfo = msg.caption.isNotBlank() || msg.kind == RawMessageKind.PHOTO
                    if (hasUsefulInfo) {
                        if (msg.mediaAlbumId != 0L) {
                            albumContext[msg.mediaAlbumId] = msg
                        }
                        topicContext[msg.topicId] = msg
                    }
                }

                RawMessageKind.DOCUMENT -> {
                    val contextMsg = resolveContextMessage(msg, albumContext, topicContext, maxContextWindowSec)
                    val docCaption = msg.caption.trim()
                    val contextCaption = contextMsg?.caption?.trim().orEmpty()
                    val bestCaption = docCaption.ifBlank { contextCaption }
                    val cleanTitle = MediaFilenameParser.cleanDocumentTitle(msg.fileName, bestCaption)
                    val format = MediaFilenameParser.extractDocumentFormat(msg.fileName, msg.mimeType)
                    val synopsis = docCaption.takeIf { it.length > 20 }
                        ?: contextCaption.takeIf { it.length > 20 }
                    val posterFileId = if (contextMsg?.kind == RawMessageKind.PHOTO) {
                        contextMsg.fileId
                    } else {
                        null
                    } ?: msg.thumbnailFileId
                    val posterRemoteId = if (contextMsg?.kind == RawMessageKind.PHOTO) {
                        contextMsg.remoteFileId
                    } else {
                        null
                    }

                    results.add(
                        GroupedMediaEntry(
                            videoMessage = msg,
                            parsed = com.teleflix.core.domain.model.ParsedMediaInfo(
                                cleanTitle = cleanTitle,
                                mediaType = com.teleflix.core.domain.model.MediaType.BOOK,
                                quality = format,
                                rawFileName = msg.fileName.orEmpty(),
                            ),
                            synopsisFromTelegram = synopsis,
                            posterPhotoFileId = posterFileId,
                            posterPhotoRemoteId = posterRemoteId,
                        ),
                    )
                }

                RawMessageKind.VIDEO, RawMessageKind.OTHER -> Unit
            }
        }

        return results
    }

    private fun resolveContextMessage(
        videoMsg: RawTelegramMessage,
        albumContext: Map<Long, RawTelegramMessage>,
        topicContext: Map<Int?, RawTelegramMessage>,
        maxContextWindowSec: Int,
    ): RawTelegramMessage? {
        if (videoMsg.mediaAlbumId != 0L) {
            albumContext[videoMsg.mediaAlbumId]?.let { return it }
        }
        val recent = topicContext[videoMsg.topicId] ?: return null
        val ageSec = videoMsg.dateEpochSec - recent.dateEpochSec
        return if (ageSec in 0..maxContextWindowSec) recent else null
    }

    private fun stripCommonVideoExt(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) fileName.substring(0, dot) else fileName
    }
}
