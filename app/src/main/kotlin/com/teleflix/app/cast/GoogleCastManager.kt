package com.teleflix.app.cast

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.common.images.WebImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class GoogleCastRouteDevice(
    val routeId: String,
    val name: String,
    val description: String,
)

class GoogleCastManager(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var castContext: CastContext? = null
    private var mediaRouter: MediaRouter? = null

    private val _routes = MutableStateFlow<List<GoogleCastRouteDevice>>(emptyList())
    val routes: StateFlow<List<GoogleCastRouteDevice>> = _routes.asStateFlow()

    private val _connectedDeviceName = MutableStateFlow<String?>(null)
    val connectedDeviceName: StateFlow<String?> = _connectedDeviceName.asStateFlow()

    private val _isAvailable = MutableStateFlow(false)
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()

    private var pendingLoad: PendingCastMedia? = null

    private data class PendingCastMedia(
        val title: String,
        val streamUrl: String,
        val mimeType: String,
        val posterUrl: String?,
        val subtitleUrl: String?,
        val startPositionMs: Long,
    )

    private val routeCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshRoutes(router)
        }

        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshRoutes(router)
        }

        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshRoutes(router)
        }
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) = Unit
        override fun onSessionStarted(session: CastSession, sessionId: String) {
            _connectedDeviceName.value = session.castDevice?.friendlyName ?: "Chromecast"
            pendingLoad?.let { loadIntoSession(session, it) }
            pendingLoad = null
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            _connectedDeviceName.value = null
            pendingLoad = null
        }

        override fun onSessionEnding(session: CastSession) = Unit
        override fun onSessionEnded(session: CastSession, error: Int) {
            _connectedDeviceName.value = null
        }

        override fun onSessionResuming(session: CastSession, sessionId: String) = Unit
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            _connectedDeviceName.value = session.castDevice?.friendlyName ?: "Chromecast"
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) = Unit
        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
    }

    fun initializeIfSupported() {
        mainHandler.post {
            runCatching {
                val ctx = CastContext.getSharedInstance(context)
                castContext = ctx
                ctx.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
                val router = MediaRouter.getInstance(context)
                mediaRouter = router
                ctx.mergedSelector?.let { selector ->
                    router.addCallback(selector, routeCallback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
                }
                refreshRoutes(router)
                _isAvailable.value = true
            }.onFailure {
                _isAvailable.value = false
            }
        }
    }

    fun castToRoute(
        routeId: String,
        title: String,
        streamUrl: String,
        mimeType: String,
        posterUrl: String?,
        subtitleUrl: String?,
        startPositionMs: Long,
    ) {
        mainHandler.post {
            val router = mediaRouter ?: return@post
            val targetRoute = router.routes.firstOrNull { it.id == routeId } ?: return@post
            val media = PendingCastMedia(title, streamUrl, mimeType, posterUrl, subtitleUrl, startPositionMs)
            val currentSession = castContext?.sessionManager?.currentCastSession
            if (currentSession != null && currentSession.isConnected && targetRoute.isSelected) {
                loadIntoSession(currentSession, media)
            } else {
                pendingLoad = media
                targetRoute.select()
            }
        }
    }

    fun togglePlayPause() {
        mainHandler.post {
            val client = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return@post
            if (client.isPlaying) client.pause() else client.play()
        }
    }

    fun seekTo(positionMs: Long) {
        mainHandler.post {
            castContext?.sessionManager?.currentCastSession?.remoteMediaClient?.seek(positionMs)
        }
    }

    fun stopSession() {
        mainHandler.post {
            castContext?.sessionManager?.endCurrentSession(true)
            _connectedDeviceName.value = null
        }
    }

    private fun loadIntoSession(session: CastSession, media: PendingCastMedia) {
        val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, media.title)
            if (!media.posterUrl.isNullOrBlank()) {
                addImage(WebImage(Uri.parse(media.posterUrl)))
            }
        }

        val tracks = if (!media.subtitleUrl.isNullOrBlank()) {
            listOf(
                MediaTrack.Builder(1L, MediaTrack.TYPE_TEXT)
                    .setName("Português")
                    .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                    .setContentId(media.subtitleUrl)
                    .setContentType(if (media.subtitleUrl.endsWith(".vtt")) "text/vtt" else "text/srt")
                    .setLanguage("pt-BR")
                    .build(),
            )
        } else {
            emptyList()
        }

        val info = MediaInfo.Builder(media.streamUrl)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(media.mimeType.ifBlank { "video/mp4" })
            .setMetadata(metadata)
            .apply { if (tracks.isNotEmpty()) setMediaTracks(tracks) }
            .build()

        val request = MediaLoadRequestData.Builder()
            .setMediaInfo(info)
            .setAutoplay(true)
            .setCurrentTime(media.startPositionMs)
            .apply { if (tracks.isNotEmpty()) setActiveTrackIds(longArrayOf(1L)) }
            .build()

        session.remoteMediaClient?.load(request)
    }

    private fun refreshRoutes(router: MediaRouter) {
        val selector = castContext?.mergedSelector ?: return
        _routes.value = router.routes
            .filter { it.matchesSelector(selector) && !it.isDefault }
            .map {
                GoogleCastRouteDevice(
                    routeId = it.id,
                    name = it.name,
                    description = it.description.orEmpty().ifBlank { "Google Cast" },
                )
            }
    }
}
