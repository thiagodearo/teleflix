package com.teleflix.core.domain

import com.teleflix.core.domain.model.ChannelCategory
import com.teleflix.core.domain.model.MediaType
import com.teleflix.core.domain.model.RawMessageKind
import com.teleflix.core.domain.model.RawTelegramMessage
import com.teleflix.core.domain.parser.ChannelMessageGrouper
import com.teleflix.core.domain.parser.MediaFilenameParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFilenameParserTest {

    @Test
    fun parsesPortugueseMovieWithYearQualityAndDualAudio() {
        val result = MediaFilenameParser.parse(
            fileName = "Oppenheimer.2023.1080p.WEB-DL.Dual.Audio.mkv",
        )
        assertEquals("Oppenheimer", result.cleanTitle)
        assertEquals(MediaType.MOVIE, result.mediaType)
        assertEquals(2023, result.year)
        assertEquals("1080P WEB-DL", result.quality)
        assertTrue(result.audioTags.contains("Dual Áudio"))
        assertNull(result.seasonNumber)
        assertNull(result.episodeNumber)
    }

    @Test
    fun parses4kDubladoMovieWithChannelHandle() {
        val result = MediaFilenameParser.parse(
            fileName = "Duna.Parte.2.(2024).2160p.Dublado.@MeuCanalFilmes.mp4",
        )
        assertEquals("Duna Parte 2", result.cleanTitle)
        assertEquals(MediaType.MOVIE, result.mediaType)
        assertEquals(2024, result.year)
        assertEquals("4K", result.quality)
        assertEquals(listOf("Dublado"), result.audioTags)
    }

    @Test
    fun parsesSeriesSxxExxFormat() {
        val result = MediaFilenameParser.parse(
            fileName = "Breaking.Bad.S02E09.1080p.BluRay.x264.mkv",
        )
        assertEquals("Breaking Bad", result.cleanTitle)
        assertEquals(MediaType.SERIES, result.mediaType)
        assertEquals(2, result.seasonNumber)
        assertEquals(9, result.episodeNumber)
        assertEquals("1080P BLURAY", result.quality)
    }

    @Test
    fun parsesBrazilianTxxExxFormat() {
        val result = MediaFilenameParser.parse(
            fileName = "The_Last_of_Us_T01E03_Legendado_720p.mp4",
        )
        assertEquals("The Last of Us", result.cleanTitle)
        assertEquals(MediaType.SERIES, result.mediaType)
        assertEquals(1, result.seasonNumber)
        assertEquals(3, result.episodeNumber)
        assertEquals("720P", result.quality)
        assertEquals(listOf("Legendado"), result.audioTags)
    }

    @Test
    fun parses1x08Format() {
        val result = MediaFilenameParser.parse(
            fileName = "Dark 1x08 1080p Dual.mkv",
        )
        assertEquals("Dark", result.cleanTitle)
        assertEquals(MediaType.SERIES, result.mediaType)
        assertEquals(1, result.seasonNumber)
        assertEquals(8, result.episodeNumber)
    }

    @Test
    fun parsesVerbosePortugueseSeasonEpisode() {
        val result = MediaFilenameParser.parse(
            fileName = "VID_20250301.mp4",
            caption = "📺 Stranger Things - Temporada 4 Episódio 7\nSinopse: Eleven enfrenta seu passado.",
        )
        assertEquals("Stranger Things", result.cleanTitle)
        assertEquals(MediaType.SERIES, result.mediaType)
        assertEquals(4, result.seasonNumber)
        assertEquals(7, result.episodeNumber)
    }

    @Test
    fun parsesAnimeFansubNaming() {
        val result = MediaFilenameParser.parse(
            fileName = "[Erai-raws] Jujutsu Kaisen - 12 [1080p][HEVC].mkv",
        )
        assertEquals("Jujutsu Kaisen", result.cleanTitle)
        assertEquals(MediaType.SERIES, result.mediaType)
        assertEquals(1, result.seasonNumber)
        assertEquals(12, result.episodeNumber)
        assertEquals("1080P", result.quality)
    }

    @Test
    fun fallsBackToTopicTitleForEpisodeOnlyFilename() {
        val result = MediaFilenameParser.parse(
            fileName = "Ep 04.mkv",
            topicTitle = "Severance - Temporada 2",
        )
        assertEquals("Severance", result.cleanTitle)
        assertEquals(MediaType.SERIES, result.mediaType)
        assertEquals(2, result.seasonNumber)
        assertEquals(4, result.episodeNumber)
    }

    @Test
    fun detectsVideoDocuments() {
        assertTrue(MediaFilenameParser.isVideoDocument("video/x-matroska", "file.bin"))
        assertTrue(MediaFilenameParser.isVideoDocument("application/octet-stream", "movie.mkv"))
        assertTrue(MediaFilenameParser.isVideoDocument(null, "clip.mp4"))
        assertFalse(MediaFilenameParser.isVideoDocument("application/pdf", "book.pdf"))
        assertFalse(MediaFilenameParser.isVideoDocument("image/jpeg", "cover.jpg"))
    }

    @Test
    fun detectsLibraryDocumentsAndFormats() {
        assertTrue(MediaFilenameParser.isLibraryDocument("application/pdf", "guia.pdf"))
        assertTrue(MediaFilenameParser.isLibraryDocument("application/octet-stream", "Duna.epub"))
        assertTrue(MediaFilenameParser.isLibraryDocument(null, "One_Piece_01.cbz"))
        assertFalse(MediaFilenameParser.isLibraryDocument("video/mp4", "filme.mp4"))
        assertEquals("PDF", MediaFilenameParser.extractDocumentFormat("Manual.pdf", "application/pdf"))
        assertEquals("EPUB", MediaFilenameParser.extractDocumentFormat("Livro.epub", null))
    }

    @Test
    fun guessesChannelCategoryFromTitle() {
        assertEquals(ChannelCategory.COURSES, MediaFilenameParser.guessChannelCategory("MÉTODOS AVANÇADO PLUS"))
        assertEquals(ChannelCategory.COURSES, MediaFilenameParser.guessChannelCategory("Método Vídeos Ilustrados - Alunos"))
        assertEquals(ChannelCategory.LIBRARY, MediaFilenameParser.guessChannelCategory("Biblioteca PDF & eBooks"))
        assertEquals(ChannelCategory.MOVIES_SERIES, MediaFilenameParser.guessChannelCategory("RedCine Vip"))
    }

    @Test
    fun groupsLibraryDocumentsWithPhotoCoverAndSynopsis() {
        val messages = listOf(
            RawTelegramMessage(
                messageId = 10L,
                chatId = -100L,
                dateEpochSec = 1000,
                kind = RawMessageKind.PHOTO,
                fileId = 55,
                caption = "Hábitos Atômicos\nUm guia prático sobre como criar bons hábitos todos os dias.",
            ),
            RawTelegramMessage(
                messageId = 11L,
                chatId = -100L,
                dateEpochSec = 1005,
                kind = RawMessageKind.DOCUMENT,
                fileId = 56,
                fileName = "Habitos_Atomicos.pdf",
                mimeType = "application/pdf",
                fileSize = 5_000_000L,
            ),
        )
        val grouped = ChannelMessageGrouper.groupLibraryDocuments(messages)
        assertEquals(1, grouped.size)
        assertEquals("Habitos Atomicos", grouped[0].parsed.cleanTitle)
        assertEquals(MediaType.BOOK, grouped[0].parsed.mediaType)
        assertEquals("PDF", grouped[0].parsed.quality)
        assertEquals(55, grouped[0].posterPhotoFileId)
    }
}
