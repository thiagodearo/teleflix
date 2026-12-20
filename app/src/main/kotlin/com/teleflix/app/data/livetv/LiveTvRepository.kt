package com.teleflix.app.data.livetv

import com.teleflix.app.data.prefs.UserSettingsRepository
import com.teleflix.core.domain.parser.LiveTvChannel
import com.teleflix.core.domain.parser.M3uPlaylistParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class LiveTvUiState(
    val isLoading: Boolean = false,
    val channels: List<LiveTvChannel> = emptyList(),
    val errorMessage: String? = null,
    val loadedAtMs: Long = 0L,
)

class LiveTvRepository(
    private val okHttpClient: OkHttpClient,
    private val settingsRepository: UserSettingsRepository,
) {
    private val _state = MutableStateFlow(LiveTvUiState())
    val state: StateFlow<LiveTvUiState> = _state.asStateFlow()

    @Volatile
    private var selectedChannel: LiveTvChannel? = null

    fun selectChannelForPlayback(channel: LiveTvChannel) {
        selectedChannel = channel
    }

    fun getChannelById(id: String): LiveTvChannel? {
        return selectedChannel?.takeIf { it.id == id }
            ?: _state.value.channels.firstOrNull { it.id == id }
    }

    suspend fun loadChannels(forceRefresh: Boolean = false) = withContext(Dispatchers.IO) {
        val current = _state.value
        if (current.isLoading) return@withContext
        if (!forceRefresh && current.channels.isNotEmpty()) return@withContext

        _state.value = current.copy(isLoading = true, errorMessage = null)

        try {
            val settings = settingsRepository.getSettings()
            val urls = buildList {
                when (settings.liveTvPreset) {
                    PRESET_IPTV_COM -> add(URL_IPTV_COM_BR)
                    PRESET_IPTV_ORG -> add(URL_IPTV_ORG_BR)
                    PRESET_CUSTOM_ONLY -> Unit
                    else -> {
                        add(URL_IPTV_COM_BR)
                        add(URL_IPTV_ORG_BR)
                    }
                }
                addAll(settings.customM3uUrls)
            }.distinct()

            if (urls.isEmpty()) {
                _state.value = LiveTvUiState(
                    isLoading = false,
                    channels = emptyList(),
                    errorMessage = "Nenhuma lista M3U configurada. Adicione uma URL em Listas M3U.",
                )
                return@withContext
            }

            val merged = mutableListOf<LiveTvChannel>()
            val seenUrls = mutableSetOf<String>()
            val errors = mutableListOf<String>()

            for (url in urls) {
                runCatching {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "DearoStreamings/2.3")
                        .get()
                        .build()
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IllegalStateException("HTTP ${resp.code}")
                        }
                        val parsed = M3uPlaylistParser.parse(resp.body.string())
                        for (ch in parsed) {
                            if (seenUrls.add(ch.streamUrl)) {
                                merged.add(ch)
                            }
                        }
                    }
                }.onFailure { err ->
                    errors.add(err.message ?: "falha de rede")
                }
            }

            val sorted = merged.sortedBy { it.name.lowercase() }
            _state.value = LiveTvUiState(
                isLoading = false,
                channels = sorted,
                errorMessage = if (sorted.isEmpty()) {
                    "Não foi possível carregar os canais (${errors.firstOrNull() ?: "sem conexão"})."
                } else {
                    null
                },
                loadedAtMs = System.currentTimeMillis(),
            )
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                isLoading = false,
                errorMessage = "Erro ao carregar lista M3U: ${e.message}",
            )
        }
    }

    companion object {
        const val PRESET_BR_ALL = "BR_ALL"
        const val PRESET_IPTV_COM = "IPTV_COM"
        const val PRESET_IPTV_ORG = "IPTV_ORG"
        const val PRESET_CUSTOM_ONLY = "CUSTOM_ONLY"

        const val URL_IPTV_COM_BR = "https://raw.githubusercontent.com/iptv-com/iptv/main/lists/brazil.m3u"
        const val URL_IPTV_ORG_BR = "https://iptv-org.github.io/iptv/countries/br.m3u"
    }
}
