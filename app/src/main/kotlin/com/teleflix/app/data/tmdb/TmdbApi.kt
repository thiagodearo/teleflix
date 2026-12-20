package com.teleflix.app.data.tmdb

import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Query

interface TmdbApi {

    @GET("search/movie")
    suspend fun searchMovie(
        @Header("Authorization") bearerAuth: String?,
        @Query("api_key") apiKey: String?,
        @Query("query") query: String,
        @Query("language") language: String,
        @Query("year") year: Int? = null,
    ): TmdbSearchResponse

    @GET("search/tv")
    suspend fun searchTv(
        @Header("Authorization") bearerAuth: String?,
        @Query("api_key") apiKey: String?,
        @Query("query") query: String,
        @Query("language") language: String,
        @Query("first_air_date_year") firstAirDateYear: Int? = null,
    ): TmdbSearchResponse

    @GET("movie/{movie_id}")
    suspend fun getMovieDetails(
        @Path("movie_id") movieId: Int,
        @Header("Authorization") bearerAuth: String?,
        @Query("api_key") apiKey: String?,
        @Query("language") language: String,
    ): TmdbMovieDetails

    @GET("tv/{tv_id}")
    suspend fun getTvDetails(
        @Path("tv_id") tvId: Int,
        @Header("Authorization") bearerAuth: String?,
        @Query("api_key") apiKey: String?,
        @Query("language") language: String,
    ): TmdbTvDetails

    @GET("tv/{tv_id}/season/{season_number}")
    suspend fun getTvSeason(
        @Path("tv_id") tvId: Int,
        @Path("season_number") seasonNumber: Int,
        @Header("Authorization") bearerAuth: String?,
        @Query("api_key") apiKey: String?,
        @Query("language") language: String,
    ): TmdbSeasonResponse
}
