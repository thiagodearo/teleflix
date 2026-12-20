package com.teleflix.core.domain

import com.teleflix.core.domain.parser.M3uPlaylistParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class M3uPlaylistParserTest {

    @Test
    fun parsesM3uChannelsWithLogosGroupsAndVlcOptsAndDeduplicates() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 tvg-id="CanalUOL.br@SD" tvg-logo="https://example.com/uol.png" group-title="News;General",Canal UOL (1080p)
            #EXTVLCOPT:http-user-agent=CustomAgent/1.0
            https://video24.mais.uol.com.br/live/6146.m3u8
            #EXTINF:-1 tvg-logo="https://example.com/uol2.png" group-title="News",Canal UOL Duplicado
            https://video24.mais.uol.com.br/live/6146.m3u8
            #EXTINF:-1 group-title="Education",TV Cultura
            https://stream.example.com/cultura.m3u8
        """.trimIndent()

        val list = M3uPlaylistParser.parse(sample)
        assertEquals(2, list.size)
        assertEquals("Canal UOL (1080p)", list[0].name)
        assertEquals("Notícias", list[0].group)
        assertEquals("https://example.com/uol.png", list[0].logoUrl)
        assertEquals("CustomAgent/1.0", list[0].userAgent)

        assertEquals("TV Cultura", list[1].name)
        assertEquals("Educação", list[1].group)
        assertNull(list[1].logoUrl)
    }
}
