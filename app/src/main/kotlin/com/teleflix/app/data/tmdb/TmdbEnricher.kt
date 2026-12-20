package com.teleflix.app.data.tmdb

import com.teleflix.core.domain.model.MediaType
import com.teleflix.core.domain.model.ParsedMediaInfo
import com.teleflix.core.domain.parser.TmdbCandidateInfo
import com.teleflix.core.domain.parser.TmdbMatchScorer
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
    val runtimeMinutes: Int? = null,
)

data class EnrichedEpisodeMetadata(
    val episodeName: String?,
    val episodeOverview: String?,
    val episodeStillUrl: String?,
)

data class TmdbManualCandidate(
    val tmdbId: Int,
    val mediaType: MediaType,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
    val overview: String?,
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
        videoDurationSec: Int = 0,
    ): EnrichedTitleMetadata? {
        if (apiKey.isBlank() || parsed.cleanTitle.length < 2) return null
        val cacheKey = "${parsed.mediaType.name}|${parsed.cleanTitle.lowercase(Locale.ROOT)}|${parsed.year ?: 0}|$language"
        val cached = titleCache[cacheKey]
        val resolved = if (cached != null) {
            cached.value
        } else {
            val fetched = try {
                if (parsed.mediaType == MediaType.MOVIE) {
                    fetchMovie(parsed.cleanTitle, parsed.year, apiKey, language)
                } else {
                    fetchSeries(parsed.cleanTitle, parsed.year, apiKey, language)
                }
            } catch (_: Exception) {
                null
            }
            titleCache[cacheKey] = CachedTitle(fetched)
            fetched
        } ?: return null

        // Never assign a feature film cover to a short clip/trailer whose duration doesn't match
        if (parsed.mediaType == MediaType.MOVIE &&
            !TmdbMatchScorer.isMovieRuntimeCompatible(videoDurationSec, resolved.runtimeMinutes)
        ) {
            return null
        }

        return resolved
    }

    suspend fun searchManualCandidates(
        query: String,
        mediaType: MediaType,
        apiKey: String,
        language: String = "pt-BR",
    ): List<TmdbManualCandidate> {
        if (apiKey.isBlank() || query.trim().length < 2) return emptyList()
        val (bearer, v3Key) = resolveAuth(apiKey)
        return try {
            val results = if (mediaType == MediaType.SERIES) {
                api.searchTv(bearer, v3Key, query.trim(), language, null).results
            } else {
                api.searchMovie(bearer, v3Key, query.trim(), language, null).results
            }
            results.take(12).map { item ->
                val rawDate = if (mediaType == MediaType.SERIES) item.firstAirDate else item.releaseDate
                TmdbManualCandidate(
                    tmdbId = item.id,
                    mediaType = if (mediaType == MediaType.SERIES) MediaType.SERIES else MediaType.MOVIE,
                    title = (if (mediaType == MediaType.SERIES) item.name else item.title).orEmpty().ifBlank { "Sem título" },
                    year = rawDate?.take(4)?.toIntOrNull(),
                    posterUrl = item.posterPath?.let { "$IMAGE_POSTER_BASE$it" },
                    overview = item.overview?.takeIf { it.isNotBlank() },
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchDetailsById(
        tmdbId: Int,
        mediaType: MediaType,
        apiKey: String,
        language: String = "pt-BR",
    ): EnrichedTitleMetadata? {
        if (apiKey.isBlank()) return null
        val (bearer, v3Key) = resolveAuth(apiKey)
        return try {
            if (mediaType == MediaType.SERIES) {
                val details = api.getTvDetails(tmdbId, bearer, v3Key, language)
                EnrichedTitleMetadata(
                    tmdbId = details.id,
                    title = details.name,
                    originalTitle = details.originalName,
                    synopsis = details.overview?.takeIf { it.isNotBlank() },
                    year = details.firstAirDate?.take(4)?.toIntOrNull(),
                    rating = details.voteAverage?.takeIf { it > 0.0 },
                    genres = details.genres.map { it.name },
                    posterUrl = details.posterPath?.let { "$IMAGE_POSTER_BASE$it" },
                    backdropUrl = details.backdropPath?.let { "$IMAGE_BACKDROP_BASE$it" },
                )
            } else {
                val details = api.getMovieDetails(tmdbId, bearer, v3Key, language)
                EnrichedTitleMetadata(
                    tmdbId = details.id,
                    title = details.title,
                    originalTitle = details.originalTitle,
                    synopsis = details.overview?.takeIf { it.isNotBlank() },
                    year = details.releaseDate?.take(4)?.toIntOrNull(),
                    rating = details.voteAverage?.takeIf { it > 0.0 },
                    genres = details.genres.map { it.name },
                    posterUrl = details.posterPath?.let { "$IMAGE_POSTER_BASE$it" },
                    backdropUrl = details.backdropPath?.let { "$IMAGE_BACKDROP_BASE$it" },
                    runtimeMinutes = details.runtime,
                )
            }
        } catch (_: Exception) {
            null
        }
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
        val rawList = search.results.ifEmpty {
            if (year != null) api.searchMovie(bearer, v3Key, query, language, null).results else emptyList()
        }
        val candidates = rawList.map { r ->
            TmdbCandidateInfo(
                id = r.id,
                title = r.title.orEmpty(),
                originalTitle = r.originalTitle,
                year = r.releaseDate?.take(4)?.toIntOrNull(),
                popularity = r.popularity ?: 0.0,
            )
        }
        val matched = TmdbMatchScorer.pickBestCandidate(query, year, candidates) ?: return null
        val details = api.getMovieDetails(matched.id, bearer, v3Key, language)
        val releaseYear = details.releaseDate?.take(4)?.toIntOrNull()
        return EnrichedTitleMetadata(
            tmdbId = details.id,
            title = details.title.ifBlank { matched.title },
            originalTitle = details.originalTitle,
            synopsis = details.overview?.takeIf { it.isNotBlank() },
            year = releaseYear ?: year,
            rating = details.voteAverage?.takeIf { it > 0.0 },
            genres = details.genres.map { it.name },
            posterUrl = details.posterPath?.let { "$IMAGE_POSTER_BASE$it" },
            backdropUrl = details.backdropPath?.let { "$IMAGE_BACKDROP_BASE$it" },
            runtimeMinutes = details.runtime,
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
        val rawList = search.results.ifEmpty {
            if (year != null) api.searchTv(bearer, v3Key, query, language, null).results else emptyList()
        }
        val candidates = rawList.map { r ->
            TmdbCandidateInfo(
                id = r.id,
                title = r.name.orEmpty(),
                originalTitle = r.originalName,
                year = r.firstAirDate?.take(4)?.toIntOrNull(),
                popularity = r.popularity ?: 0.0,
            )
        }
        val matched = TmdbMatchScorer.pickBestCandidate(query, year, candidates) ?: return null
        val details = api.getTvDetails(matched.id, bearer, v3Key, language)
        val firstYear = details.firstAirDate?.take(4)?.toIntOrNull()
        return EnrichedTitleMetadata(
            tmdbId = details.id,
            title = details.name.ifBlank { matched.title },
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
