package com.teleflix.core.domain

import com.teleflix.core.domain.model.MediaType
import com.teleflix.core.domain.model.RawMessageKind
import com.teleflix.core.domain.model.RawTelegramMessage
import com.teleflix.core.domain.parser.ChannelMessageGrouper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelMessageGrouperTest {

    @Test
    fun groupsPhotoAndSynopsisWithFollowingDualVersionVideos() {
        val baseTime = 1_700_000_000
        val messages = listOf(
            RawTelegramMessage(
                messageId = 1,
                chatId = -1001,
                dateEpochSec = baseTime,
                kind = RawMessageKind.PHOTO,
                fileId = 500,
                remoteFileId = "photo_remote_500",
                caption = "🎬 Interestelar (2014)\nSinopse: Um grupo de exploradores viaja através de um buraco de minhoca para garantir o futuro da humanidade.\n@CanalFilmes",
            ),
            RawTelegramMessage(
                messageId = 2,
                chatId = -1001,
                dateEpochSec = baseTime + 30,
                kind = RawMessageKind.VIDEO,
                fileId = 501,
                remoteFileId = "vid_remote_501",
                fileName = "VID_20250101.mp4",
                caption = "1080p Dublado",
            ),
            RawTelegramMessage(
                messageId = 3,
                chatId = -1001,
                dateEpochSec = baseTime + 60,
                kind = RawMessageKind.VIDEO,
                fileId = 502,
                remoteFileId = "vid_remote_502",
                fileName = "Interestelar.2014.4K.Legendado.mkv",
                caption = "",
            ),
        )

        val grouped = ChannelMessageGrouper.group(messages)
        assertEquals(2, grouped.size)

        val dub = grouped[0]
        assertEquals("Interestelar", dub.parsed.cleanTitle)
        assertEquals(2014, dub.parsed.year)
        assertEquals("1080P", dub.parsed.quality)
        assertTrue(dub.parsed.audioTags.contains("Dublado"))
        assertEquals(500, dub.posterPhotoFileId)
        assertNotNull(dub.synopsisFromTelegram)
        assertTrue(dub.synopsisFromTelegram!!.contains("buraco de minhoca"))

        val leg = grouped[1]
        assertEquals("Interestelar", leg.parsed.cleanTitle)
        assertEquals(2014, leg.parsed.year)
        assertEquals("4K", leg.parsed.quality)
        assertTrue(leg.parsed.audioTags.contains("Legendado"))
        assertEquals(500, leg.posterPhotoFileId)
    }

    @Test
    fun groupsVideoWithItsOwnCaption() {
        val messages = listOf(
            RawTelegramMessage(
                messageId = 10,
                chatId = -1002,
                dateEpochSec = 1_700_005_000,
                kind = RawMessageKind.VIDEO,
                fileId = 701,
                fileName = "Matrix.1999.1080p.Dublado.mp4",
                caption = "Sinopse: Um programador descobre que a realidade é uma simulação controlada por máquinas.",
            ),
        )

        val grouped = ChannelMessageGrouper.group(messages)
        assertEquals(1, grouped.size)
        assertEquals("Matrix", grouped[0].parsed.cleanTitle)
        assertEquals(1999, grouped[0].parsed.year)
        assertEquals(MediaType.MOVIE, grouped[0].parsed.mediaType)
        assertTrue(grouped[0].synopsisFromTelegram!!.contains("simulação"))
    }

    @Test
    fun groupsForumTopicSeriesEpisodes() {
        val baseTime = 1_700_010_000
        val messages = listOf(
            RawTelegramMessage(
                messageId = 20,
                chatId = -1003,
                dateEpochSec = baseTime,
                topicId = 77,
                topicTitle = "The Bear - Temporada 3",
                kind = RawMessageKind.VIDEO,
                fileId = 801,
                fileName = "Ep 01.mkv",
            ),
            RawTelegramMessage(
                messageId = 21,
                chatId = -1003,
                dateEpochSec = baseTime + 120,
                topicId = 77,
                topicTitle = "The Bear - Temporada 3",
                kind = RawMessageKind.VIDEO,
                fileId = 802,
                fileName = "Ep 02.mkv",
            ),
        )

        val grouped = ChannelMessageGrouper.group(messages)
        assertEquals(2, grouped.size)
        assertEquals("The Bear", grouped[0].parsed.cleanTitle)
        assertEquals(3, grouped[0].parsed.seasonNumber)
        assertEquals(1, grouped[0].parsed.episodeNumber)
        assertEquals(2, grouped[1].parsed.episodeNumber)
        assertEquals(MediaType.SERIES, grouped[0].parsed.mediaType)
    }
}
