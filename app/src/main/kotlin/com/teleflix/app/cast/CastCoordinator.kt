package com.teleflix.app.cast

import android.content.Context
import android.net.Uri
import com.teleflix.app.data.local.MediaSourceEntity
import com.teleflix.app.streaming.LocalStreamingServer
import com.teleflix.app.streaming.NetworkUtils
import com.teleflix.app.streaming.StreamingForegroundService
import com.teleflix.core.domain.dlna.DlnaDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class ActiveCastProtocol {
    NONE,
    DLNA,
    GOOGLE_CAST,
    WEB_RECEIVER,
}

data class ActiveCastState(
    val protocol: ActiveCastProtocol = ActiveCastProtocol.NONE,
    val deviceName: String = "",
    val mediaTitle: String = "",
    val isPlaying: Boolean = false,
    val positionSec: Long = 0L,
    val durationSec: Long = 0L,
    val errorMessage: String? = null,
)

class CastCoordinator(
    private val context: Context,
    private val localServer: LocalStreamingServer,
    private val dlnaManager: DlnaCastManager,
    private val googleCastManager: GoogleCastManager,
    private val ensureServerStarted: () -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val dlnaDevices: StateFlow<List<DlnaDevice>> = dlnaManager.devices
    val isScanningDlna: StateFlow<Boolean> = dlnaManager.isScanning
    val googleCastRoutes: StateFlow<List<GoogleCastRouteDevice>> = googleCastManager.routes
    val isGoogleCastAvailable: StateFlow<Boolean> = googleCastManager.isAvailable

    private val _activeCast = MutableStateFlow(ActiveCastState())
    val activeCast: StateFlow<ActiveCastState> = _activeCast.asStateFlow()

    @Volatile
    private var lastSubtitleUrl: String? = null

    fun initialize() {
        googleCastManager.initializeIfSupported()
    }

    fun getLocalWifiIp(): String? = NetworkUtils.getLocalWifiIpAddress()

    fun getLocalServerUrl(): String {
        ensureServerStarted()
        return localServer.getServerBaseUrl()
    }

    suspend fun addDlnaDeviceByIp(ip: String): Result<DlnaDevice> {
        return dlnaManager.addDeviceByIp(ip)
    }

    fun registerExternalSubtitle(uri: Uri): String? {
        ensureServerStarted()
        return localServer.registerSubtitleFromUri(uri).also { lastSubtitleUrl = it }
    }

    fun prepareStreamUrl(source: MediaSourceEntity, title: String, posterUrl: String?): String {
        ensureServerStarted()
        return localServer.registerStream(source, title, posterUrl)
    }

    fun scanForDevices() {
        dlnaManager.startDiscovery { err ->
            _activeCast.value = _activeCast.value.copy(errorMessage = err)
        }
    }

    fun castToDlna(
        device: DlnaDevice,
        source: MediaSourceEntity,
        displayTitle: String,
        posterUrl: String?,
        startPositionSec: Long = 0L,
    ) {
        scope.launch {
            StreamingForegroundService.start(context, displayTitle)
            ensureServerStarted()
            val streamUrl = localServer.registerStream(source, displayTitle, posterUrl)
            _activeCast.value = ActiveCastState(
                protocol = ActiveCastProtocol.DLNA,
                deviceName = device.friendlyName,
                mediaTitle = displayTitle,
                isPlaying = true,
                positionSec = startPositionSec,
                durationSec = source.durationSec.toLong(),
            )
            val result = dlnaManager.castMedia(
                device = device,
                title = displayTitle,
                streamUrl = streamUrl,
                mimeType = source.mimeType.ifBlank { "video/mp4" },
                durationSec = source.durationSec.toLong(),
                fileSizeBytes = source.fileSize,
                posterUrl = posterUrl,
                subtitleUrl = lastSubtitleUrl,
                startPositionSec = startPositionSec,
            ) { posSec, durSec, playing ->
                _activeCast.value = _activeCast.value.copy(
                    positionSec = posSec,
                    durationSec = if (durSec > 0L) durSec else _activeCast.value.durationSec,
                    isPlaying = playing,
                )
            }
            result.onFailure { err ->
                _activeCast.value = _activeCast.value.copy(
                    isPlaying = false,
                    errorMessage = "Falha ao enviar para ${device.friendlyName}: ${err.message}",
                )
            }
        }
    }

    fun castToGoogleCast(
        route: GoogleCastRouteDevice,
        source: MediaSourceEntity,
        displayTitle: String,
        posterUrl: String?,
        startPositionMs: Long = 0L,
    ) {
        StreamingForegroundService.start(context, displayTitle)
        ensureServerStarted()
        val streamUrl = localServer.registerStream(source, displayTitle, posterUrl)
        _activeCast.value = ActiveCastState(
            protocol = ActiveCastProtocol.GOOGLE_CAST,
            deviceName = route.name,
            mediaTitle = displayTitle,
            isPlaying = true,
            positionSec = startPositionMs / 1000L,
            durationSec = source.durationSec.toLong(),
        )
        googleCastManager.castToRoute(
            routeId = route.routeId,
            title = displayTitle,
            streamUrl = streamUrl,
            mimeType = source.mimeType.ifBlank { "video/mp4" },
            posterUrl = posterUrl,
            subtitleUrl = lastSubtitleUrl,
            startPositionMs = startPositionMs,
        )
    }

    fun castToWebReceiver(
        source: MediaSourceEntity,
        displayTitle: String,
        posterUrl: String?,
        startPositionSec: Long = 0L,
    ) {
        StreamingForegroundService.start(context, displayTitle)
        ensureServerStarted()
        localServer.registerStream(source, displayTitle, posterUrl)
        if (startPositionSec > 5L) {
            localServer.seekBrowserTo(startPositionSec)
        }
        _activeCast.value = ActiveCastState(
            protocol = ActiveCastProtocol.WEB_RECEIVER,
            deviceName = "Fire TV / Navegador",
            mediaTitle = displayTitle,
            isPlaying = true,
            positionSec = startPositionSec,
            durationSec = source.durationSec.toLong(),
        )
    }

    fun castDirectUrlToDlna(
        device: DlnaDevice,
        streamUrl: String,
        displayTitle: String,
        mimeType: String,
        posterUrl: String?,
    ) {
        scope.launch {
            _activeCast.value = ActiveCastState(
                protocol = ActiveCastProtocol.DLNA,
                deviceName = device.friendlyName,
                mediaTitle = displayTitle,
                isPlaying = true,
                positionSec = 0L,
                durationSec = 0L,
            )
            val result = dlnaManager.castMedia(
                device = device,
                title = displayTitle,
                streamUrl = streamUrl,
                mimeType = mimeType,
                durationSec = 0L,
                fileSizeBytes = 0L,
                posterUrl = posterUrl,
                subtitleUrl = null,
                startPositionSec = 0L,
            ) { posSec, durSec, playing ->
                _activeCast.value = _activeCast.value.copy(
                    positionSec = posSec,
                    durationSec = durSec,
                    isPlaying = playing,
                )
            }
            result.onFailure { err ->
                _activeCast.value = _activeCast.value.copy(
                    isPlaying = false,
                    errorMessage = "Falha ao enviar TV ao vivo para ${device.friendlyName}: ${err.message}",
                )
            }
        }
    }

    fun castDirectUrlToGoogleCast(
        route: GoogleCastRouteDevice,
        streamUrl: String,
        displayTitle: String,
        mimeType: String,
        posterUrl: String?,
    ) {
        _activeCast.value = ActiveCastState(
            protocol = ActiveCastProtocol.GOOGLE_CAST,
            deviceName = route.name,
            mediaTitle = displayTitle,
            isPlaying = true,
            positionSec = 0L,
            durationSec = 0L,
        )
        googleCastManager.castToRoute(
            routeId = route.routeId,
            title = displayTitle,
            streamUrl = streamUrl,
            mimeType = mimeType,
            posterUrl = posterUrl,
            subtitleUrl = null,
            startPositionMs = 0L,
        )
    }

    fun castDirectUrlToWebReceiver(
        streamUrl: String,
        displayTitle: String,
    ) {
        StreamingForegroundService.start(context, displayTitle)
        ensureServerStarted()
        localServer.registerExternalStream(streamUrl, displayTitle)
        _activeCast.value = ActiveCastState(
            protocol = ActiveCastProtocol.WEB_RECEIVER,
            deviceName = "Fire TV / Navegador",
            mediaTitle = displayTitle,
            isPlaying = true,
            positionSec = 0L,
            durationSec = 0L,
        )
    }

    fun togglePlayPause() {
        val current = _activeCast.value
        scope.launch {
            when (current.protocol) {
                ActiveCastProtocol.DLNA -> {
                    val res = if (current.isPlaying) dlnaManager.pause() else dlnaManager.play()
                    res.onSuccess {
                        _activeCast.value = _activeCast.value.copy(isPlaying = !current.isPlaying)
                    }
                }

                ActiveCastProtocol.GOOGLE_CAST -> {
                    googleCastManager.togglePlayPause()
                    _activeCast.value = _activeCast.value.copy(isPlaying = !current.isPlaying)
                }

                ActiveCastProtocol.WEB_RECEIVER -> {
                    val next = !current.isPlaying
                    localServer.setBrowserPlaying(next)
                    _activeCast.value = _activeCast.value.copy(isPlaying = next)
                }

                ActiveCastProtocol.NONE -> Unit
            }
        }
    }

    fun seekTo(positionSec: Long) {
        val current = _activeCast.value
        scope.launch {
            when (current.protocol) {
                ActiveCastProtocol.DLNA -> {
                    dlnaManager.seekTo(positionSec)
                    _activeCast.value = _activeCast.value.copy(positionSec = positionSec)
                }

                ActiveCastProtocol.GOOGLE_CAST -> {
                    googleCastManager.seekTo(positionSec * 1000L)
                    _activeCast.value = _activeCast.value.copy(positionSec = positionSec)
                }

                ActiveCastProtocol.WEB_RECEIVER -> {
                    localServer.seekBrowserTo(positionSec)
                    _activeCast.value = _activeCast.value.copy(positionSec = positionSec)
                }

                ActiveCastProtocol.NONE -> Unit
            }
        }
    }

    fun stopAll() {
        scope.launch {
            dlnaManager.stop()
            googleCastManager.stopSession()
            localServer.clearBrowserStream()
            _activeCast.value = ActiveCastState()
            StreamingForegroundService.stop(context)
        }
    }

    fun clearError() {
        _activeCast.value = _activeCast.value.copy(errorMessage = null)
    }
}
