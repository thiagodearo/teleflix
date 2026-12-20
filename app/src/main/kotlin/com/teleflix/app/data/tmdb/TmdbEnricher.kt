package com.teleflix.app.data.tmdb

import com.teleflix.core.domain.model.MediaType
import com.teleflix.core.domain.model.ParsedMediaInfo
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class EnrichedTitleMetadata(
    val tmdbId: Int,
    val title: String,
    val originalTitle: String?,
    val synopsis: String?,
    val year: Int?,
    val rating: Double?,
    val genres: List<String>,
    val posterUrl: String?,
    val backdropUrl: String?,
)

data class EnrichedEpisodeMetadata(
    val episodeName: String?,
    val episodeOverview: String?,
    val episodeStillUrl: String?,
)

class TmdbEnricher(okHttpClient: OkHttpClient) {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val api: TmdbApi = Retrofit.Builder()
        .baseUrl("https://api.themoviedb.org/3/")
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(TmdbApi::class.java)

    private class CachedTitle(val value: EnrichedTitleMetadata?)

    private val titleCache = ConcurrentHashMap<String, CachedTitle>()
    private val seasonCache = ConcurrentHashMap<String, Map<Int, EnrichedEpisodeMetadata>>()

    fun clearSessionCache() {
        titleCache.clear()
        seasonCache.clear()
    }

    suspend fun enrichTitle(
        parsed: ParsedMediaInfo,
        apiKey: String,
        language: String = "pt-BR",
    ): EnrichedTitleMetadata? {
        if (apiKey.isBlank() || parsed.cleanTitle.length < 2) return null
        val cacheKey = "${parsed.mediaType.name}|${parsed.cleanTitle.lowercase(Locale.ROOT)}|${parsed.year ?: 0}|$language"
        titleCache[cacheKey]?.let { return it.value }

        val result = try {
            if (parsed.mediaType == MediaType.MOVIE) {
                fetchMovie(parsed.cleanTitle, parsed.year, apiKey, language)
            } else {
                fetchSeries(parsed.cleanTitle, parsed.year, apiKey, language)
            }
        } catch (_: Exception) {
            null
        }

        titleCache[cacheKey] = CachedTitle(result)
        return result
    }

    suspend fun enrichEpisode(
        tmdbTvId: Int,
        seasonNumber: Int,
        episodeNumber: Int,
        apiKey: String,
        language: String = "pt-BR",
    ): EnrichedEpisodeMetadata? {
        if (apiKey.isBlank()) return null
        val (bearer, v3Key) = resolveAuth(apiKey)
        val key = "$tmdbTvId|$seasonNumber|$language"
        val seasonMap = seasonCache[key] ?: try {
            val response = api.getTvSeason(tmdbTvId, seasonNumber, bearer, v3Key, language)
            response.episodes.associate { ep ->
                ep.episodeNumber to EnrichedEpisodeMetadata(
                    episodeName = ep.name?.takeIf { it.isNotBlank() },
                    episodeOverview = ep.overview?.takeIf { it.isNotBlank() },
                    episodeStillUrl = ep.stillPath?.let { "$IMAGE_BACKDROP_BASE$it" },
                )
            }.also { seasonCache[key] = it }
        } catch (_: Exception) {
            emptyMap<Int, EnrichedEpisodeMetadata>().also { seasonCache[key] = it }
        }
        return seasonMap[episodeNumber]
    }

    private suspend fun fetchMovie(
        query: String,
        year: Int?,
        apiKey: String,
        language: String,
    ): EnrichedTitleMetadata? {
        val (bearer, v3Key) = resolveAuth(apiKey)
        val search = api.searchMovie(bearer, v3Key, query, language, year)
        val first = (search.results.firstOrNull()
            ?: if (year != null) api.searchMovie(bearer, v3Key, query, language, null).results.firstOrNull() else null)
            ?: return null

        val details = api.getMovieDetails(first.id, bearer, v3Key, language)
        val releaseYear = details.releaseDate?.take(4)?.toIntOrNull()
        return EnrichedTitleMetadata(
            tmdbId = details.id,
            title = details.title.ifBlank { first.title.orEmpty() },
            originalTitle = details.originalTitle,
            synopsis = details.overview?.takeIf { it.isNotBlank() },
            year = releaseYear ?: year,
            rating = details.voteAverage?.takeIf { it > 0.0 },
            genres = details.genres.map { it.name },
            posterUrl = details.posterPath?.let { "$IMAGE_POSTER_BASE$it" },
            backdropUrl = details.backdropPath?.let { "$IMAGE_BACKDROP_BASE$it" },
        )
    }

    private suspend fun fetchSeries(
        query: String,
        year: Int?,
        apiKey: String,
        language: String,
    ): EnrichedTitleMetadata? {
        val (bearer, v3Key) = resolveAuth(apiKey)
        val search = api.searchTv(bearer, v3Key, query, language, year)
        val first = (search.results.firstOrNull()
            ?: if (year != null) api.searchTv(bearer, v3Key, query, language, null).results.firstOrNull() else null)
            ?: return null

        val details = api.getTvDetails(first.id, bearer, v3Key, language)
        val firstYear = details.firstAirDate?.take(4)?.toIntOrNull()
        return EnrichedTitleMetadata(
            tmdbId = details.id,
            title = details.name.ifBlank { first.name.orEmpty() },
            originalTitle = details.originalName,
            synopsis = details.overview?.takeIf { it.isNotBlank() },
            year = firstYear ?: year,
            rating = details.voteAverage?.takeIf { it > 0.0 },
            genres = details.genres.map { it.name },
            posterUrl = details.posterPath?.let { "$IMAGE_POSTER_BASE$it" },
            backdropUrl = details.backdropPath?.let { "$IMAGE_BACKDROP_BASE$it" },
        )
    }

    /**
     * Supports both TMDB v3 API Key (32-char hex) and v4 Read Access Token (JWT starting with "eyJ").
     */
    private fun resolveAuth(rawCredential: String): Pair<String?, String?> {
        val trimmed = rawCredential.trim()
        val withoutBearer = trimmed.removePrefix("Bearer ").removePrefix("bearer ").trim()
        val isV4Token = trimmed.startsWith("Bearer ", ignoreCase = true) ||
            (withoutBearer.startsWith("eyJ") && withoutBearer.contains("."))
        return if (isV4Token) {
            "Bearer $withoutBearer" to null
        } else {
            null to withoutBearer
        }
    }

    companion object {
        private const val IMAGE_POSTER_BASE = "https://image.tmdb.org/t/p/w500"
        private const val IMAGE_BACKDROP_BASE = "https://image.tmdb.org/t/p/w1280"
    }
}
