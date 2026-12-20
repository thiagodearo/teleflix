package com.teleflix.core.domain.parser

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class TmdbCandidateInfo(
    val id: Int,
    val title: String,
    val originalTitle: String? = null,
    val year: Int? = null,
    val popularity: Double = 0.0,
)

/**
 * Scores and validates TMDB search candidates so short clips, ads, or unrelated titles
 * never get assigned a wrong movie/series cover.
 */
object TmdbMatchScorer {

    private val stopWords = setOf(
        "o", "a", "os", "as", "de", "da", "do", "das", "dos", "e", "em", "no", "na", "um", "uma",
        "the", "of", "and", "in", "to", "a", "an",
    )

    fun pickBestCandidate(
        queryTitle: String,
        queryYear: Int?,
        candidates: List<TmdbCandidateInfo>,
        minScore: Double = 0.58,
    ): TmdbCandidateInfo? {
        if (queryTitle.isBlank() || candidates.isEmpty()) return null
        val normQuery = normalize(queryTitle)
        if (normQuery.length < 2) return null

        var best: TmdbCandidateInfo? = null
        var bestScore = -1.0

        for (candidate in candidates.take(10)) {
            val titleScore = max(
                titleSimilarity(normQuery, normalize(candidate.title)),
                candidate.originalTitle?.let { titleSimilarity(normQuery, normalize(it)) } ?: 0.0,
            )
            if (titleScore < 0.45) continue

            var total = titleScore
            if (queryYear != null && candidate.year != null) {
                val diff = abs(queryYear - candidate.year)
                total += when {
                    diff == 0 -> 0.18
                    diff == 1 -> 0.08
                    diff <= 2 -> 0.0
                    else -> -0.30
                }
            }
            // Small popularity tie-breaker (capped at +0.05)
            total += (min(candidate.popularity, 100.0) / 100.0) * 0.05

            if (total > bestScore) {
                bestScore = total
                best = candidate
            }
        }

        return if (best != null && bestScore >= minScore) best else null
    }

    /**
     * Validates that a video's duration is compatible with TMDB's official movie runtime.
     * Prevents 1-minute clips/trailers/ads from being labeled as 2-hour movies.
     */
    fun isMovieRuntimeCompatible(videoDurationSec: Int, tmdbRuntimeMinutes: Int?): Boolean {
        if (videoDurationSec <= 0 || tmdbRuntimeMinutes == null || tmdbRuntimeMinutes <= 0) {
            return true
        }
        val videoMinutes = videoDurationSec / 60.0
        // Hard guard: a video under 25 min cannot be a feature film >= 60 min
        if (videoMinutes < 25.0 && tmdbRuntimeMinutes >= 60) {
            return false
        }
        val ratio = videoMinutes / tmdbRuntimeMinutes.toDouble()
        return ratio in 0.45..1.85
    }

    internal fun titleSimilarity(a: String, b: String): Double {
        if (a.isBlank() || b.isBlank()) return 0.0
        if (a == b) return 1.0

        val tokensA = tokenize(a)
        val tokensB = tokenize(b)
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0

        val intersection = tokensA.intersect(tokensB).size
        val union = tokensA.union(tokensB).size
        val jaccard = intersection.toDouble() / union.toDouble()

        val minSize = min(tokensA.size, tokensB.size)
        val maxSize = max(tokensA.size, tokensB.size)
        val containment = intersection.toDouble() / minSize.toDouble()

        // Penalize when a tiny 1-word query matches a long 5-word movie title
        val lengthRatio = minSize.toDouble() / maxSize.toDouble()
        val tokenScore = if (containment >= 0.99 && lengthRatio >= 0.5) {
            0.70 + (0.28 * lengthRatio)
        } else {
            (jaccard * 0.65) + (containment * lengthRatio * 0.35)
        }

        val lev = levenshteinSimilarity(a, b)
        return max(tokenScore, lev)
    }

    internal fun normalize(input: String): String {
        val noAccents = Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return noAccents
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun tokenize(normalized: String): Set<String> {
        val raw = normalized.split(' ').filter { it.isNotBlank() }
        val filtered = raw.filter { it !in stopWords }
        return (if (filtered.isNotEmpty()) filtered else raw).toSet()
    }

    private fun levenshteinSimilarity(a: String, b: String): Double {
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1.0
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost,
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return 1.0 - (prev[b.length].toDouble() / maxLen.toDouble())
    }
}
