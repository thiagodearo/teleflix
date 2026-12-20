package com.teleflix.app.data.ai

import com.teleflix.core.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class GeminiResolvedTitle(
    val isMovieOrSeries: Boolean = false,
    val title: String = "",
    val year: Int? = null,
    val mediaType: String = "MOVIE",
    val season: Int? = null,
    val episode: Int? = null,
) {
    fun toMediaType(): MediaType = if (mediaType.equals("SERIES", ignoreCase = true)) MediaType.SERIES else MediaType.MOVIE
}

/**
 * Optional free-tier Google Gemini API helper used ONLY as a fallback when regex + TMDB
 * cannot confidently identify a messy Telegram movie/series post.
 */
class GeminiTitleResolver(private val okHttpClient: OkHttpClient) {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private class CacheBox(val value: GeminiResolvedTitle?)
    private val cache = ConcurrentHashMap<String, CacheBox>()

    fun clearCache() {
        cache.clear()
    }

    suspend fun resolveTitle(
        apiKey: String,
        fileName: String,
        caption: String,
        topicTitle: String?,
        durationSec: Int,
    ): GeminiResolvedTitle? = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) return@withContext null

        val snippet = caption.trim().take(350)
        val cacheKey = "$fileName|${snippet.take(120)}|${topicTitle.orEmpty()}"
        cache[cacheKey]?.let { return@withContext it.value }

        val durationMin = if (durationSec > 0) "${durationSec / 60} min" else "desconhecida"
        val prompt = """
            Analise este post de canal de Telegram e diga se é um filme/série real e qual é o título oficial para buscar no TMDB.
            Se for anúncio, trailer, vídeo curto de TikTok/meme, aviso ou não der para saber o filme, responda isMovieOrSeries=false.
            Responda APENAS JSON válido no formato:
            {"isMovieOrSeries": true/false, "title": "Nome Oficial", "year": 2023 ou null, "mediaType": "MOVIE" ou "SERIES", "season": numero ou null, "episode": numero ou null}

            Arquivo: $fileName
            Tópico: ${topicTitle.orEmpty()}
            Duração: $durationMin
            Legenda: $snippet
        """.trimIndent()

        val payload = buildJsonObject {
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put(
                                "parts",
                                buildJsonArray {
                                    add(buildJsonObject { put("text", prompt) })
                                },
                            )
                        },
                    )
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("temperature", 0.1)
                    put("responseMimeType", "application/json")
                },
            )
        }.toString()

        val resolved = runCatching {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-lite:generateContent?key=$cleanKey"
            val req = Request.Builder()
                .url(url)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = json.parseToJsonElement(resp.body.string()).jsonObject
                val text = root["candidates"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("content")
                    ?.jsonObject?.get("parts")?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                    ?.trim()
                    ?: return@use null

                val cleanedJson = text
                    .removePrefix("```json")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()
                val parsed = json.decodeFromString(GeminiResolvedTitle.serializer(), cleanedJson)
                parsed.takeIf { it.isMovieOrSeries && it.title.trim().length >= 2 }
            }
        }.getOrNull()

        cache[cacheKey] = CacheBox(resolved)
        resolved
    }
}
