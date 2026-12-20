package com.teleflix.core.domain

import com.teleflix.core.domain.parser.TmdbCandidateInfo
import com.teleflix.core.domain.parser.TmdbMatchScorer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbMatchScorerTest {

    @Test
    fun rejectsUnrelatedTmdbCandidate() {
        val candidates = listOf(
            TmdbCandidateInfo(id = 1, title = "Oeste Sem Lei", originalTitle = "Slow West", year = 2015, popularity = 18.0),
        )
        val picked = TmdbMatchScorer.pickBestCandidate(
            queryTitle = "curious reactions tiktok",
            queryYear = null,
            candidates = candidates,
        )
        assertNull(picked)
    }

    @Test
    fun picksExactMatchOverPopularWrongYear() {
        val candidates = listOf(
            TmdbCandidateInfo(id = 10, title = "Duna", originalTitle = "Dune", year = 1984, popularity = 40.0),
            TmdbCandidateInfo(id = 20, title = "Duna", originalTitle = "Dune", year = 2021, popularity = 90.0),
        )
        val picked = TmdbMatchScorer.pickBestCandidate(
            queryTitle = "Duna",
            queryYear = 2021,
            candidates = candidates,
        )
        assertNotNull(picked)
        assertEquals(20, picked!!.id)
    }

    @Test
    fun rejectsShortClipAgainstFullMovieRuntime() {
        assertFalse(TmdbMatchScorer.isMovieRuntimeCompatible(videoDurationSec = 68, tmdbRuntimeMinutes = 84))
        assertFalse(TmdbMatchScorer.isMovieRuntimeCompatible(videoDurationSec = 58, tmdbRuntimeMinutes = 105))
        assertFalse(TmdbMatchScorer.isMovieRuntimeCompatible(videoDurationSec = 15 * 60, tmdbRuntimeMinutes = 120))
        assertTrue(TmdbMatchScorer.isMovieRuntimeCompatible(videoDurationSec = 115 * 60, tmdbRuntimeMinutes = 120))
        assertTrue(TmdbMatchScorer.isMovieRuntimeCompatible(videoDurationSec = 0, tmdbRuntimeMinutes = 120))
    }
}
