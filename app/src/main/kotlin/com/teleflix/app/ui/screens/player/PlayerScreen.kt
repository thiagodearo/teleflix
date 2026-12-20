package com.teleflix.app.ui.screens.player

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.teleflix.app.AppContainer
import com.teleflix.app.data.local.CatalogTitleEntity
import com.teleflix.app.data.local.MediaSourceEntity
import com.teleflix.app.data.local.WatchProgressEntity
import com.teleflix.app.streaming.StreamingForegroundService
import com.teleflix.app.streaming.TelegramMediaDataSource
import com.teleflix.app.ui.screens.cast.CastMediaRequest
import com.teleflix.app.ui.theme.TeleFlixColors
import com.teleflix.core.domain.dlna.AvTransportSoapBuilder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    container: AppContainer,
    sourceId: String,
    onBack: () -> Unit,
    onSwitchSource: (String) -> Unit,
    onCastRequest: (CastMediaRequest) -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    var source by remember { mutableStateOf<MediaSourceEntity?>(null) }
    var title by remember { mutableStateOf<CatalogTitleEntity?>(null) }
    var nextEpisode by remember { mutableStateOf<MediaSourceEntity?>(null) }
    var savedPosMs by remember { mutableLongStateOf(0L) }
    var externalSubtitleUri by remember { mutableStateOf<Uri?>(null) }

    var showControls by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var showTracksDialog by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    val speedOptions = remember { listOf(1f, 1.25f, 1.5f, 1.75f, 2f) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var availableTracks by remember { mutableStateOf(Tracks.EMPTY) }

    // Switch to immersive landscape while playing
    DisposableEffect(Unit) {
        val originalOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            activity?.requestedOrientation = originalOrientation
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val exoPlayer = remember(context) {
        val dsFactory = TelegramMediaDataSource.Factory(
            telegramClient = container.telegramClient,
            onFileIdResolved = { id, newFileId ->
                scope.launch { container.catalogDao.updateTelegramFileId(id, newFileId) }
            },
        )
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
            .build()
            .apply {
                playWhenReady = true
            }
    }

    LaunchedEffect(sourceId) {
        val loadedSource = container.catalogDao.getSourceById(sourceId) ?: return@LaunchedEffect
        val loadedTitle = container.catalogDao.getTitleById(loadedSource.titleId)
        val progress = container.catalogDao.getProgress(sourceId)
        source = loadedSource
        title = loadedTitle
        savedPosMs = if (progress != null && !progress.completed) progress.positionMs else 0L

        if (loadedTitle?.mediaType == "SERIES") {
            val allSources = container.catalogDao.getSourcesForTitle(loadedTitle.id)
                .filter { !it.isDocument }
                .sortedWith(compareBy({ it.seasonNumber ?: 1 }, { it.episodeNumber ?: 0 }, { it.messageDate }))
            val idx = allSources.indexOfFirst { it.id == loadedSource.id }
            nextEpisode = if (idx >= 0 && idx + 1 < allSources.size) allSources[idx + 1] else null
        } else if (loadedTitle?.mediaType == "COURSE") {
            val allLessons = container.catalogDao.getSourcesForTitle(loadedTitle.id)
                .filter { !it.isDocument }
                .sortedWith(compareBy({ it.messageDate }, { it.messageId }))
            val idx = allLessons.indexOfFirst { it.id == loadedSource.id }
            nextEpisode = if (idx >= 0 && idx + 1 < allLessons.size) allLessons[idx + 1] else null
        } else {
            nextEpisode = null
        }
    }

    LaunchedEffect(source, externalSubtitleUri) {
        val activeSource = source ?: return@LaunchedEffect
        val uri = TelegramMediaDataSource.buildUri(
            sourceId = activeSource.id,
            fileId = activeSource.telegramFileId,
            remoteFileId = activeSource.telegramRemoteFileId,
            fileSize = activeSource.fileSize,
        )
        val mediaItemBuilder = MediaItem.Builder().setUri(uri)
        externalSubtitleUri?.let { subUri ->
            val subMime = if (subUri.toString().lowercase().endsWith(".vtt")) {
                MimeTypes.TEXT_VTT
            } else {
                MimeTypes.APPLICATION_SUBRIP
            }
            val subConfig = MediaItem.SubtitleConfiguration.Builder(subUri)
                .setMimeType(subMime)
                .setLanguage("pt")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            mediaItemBuilder.setSubtitleConfigurations(listOf(subConfig))
        }
        val resumeAt = if (currentPositionMs > 0L) currentPositionMs else savedPosMs
        exoPlayer.setMediaItem(mediaItemBuilder.build(), resumeAt)
        exoPlayer.prepare()
    }

    fun persistProgress() {
        val activeSource = source ?: return
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.takeIf { it > 0L } ?: (activeSource.durationSec * 1000L)
        if (pos <= 0L) return
        val completed = dur > 0L && (pos.toDouble() / dur.toDouble()) >= 0.92
        scope.launch {
            container.catalogDao.upsertProgress(
                WatchProgressEntity(
                    sourceId = activeSource.id,
                    titleId = activeSource.titleId,
                    positionMs = pos,
                    durationMs = dur,
                    updatedAt = System.currentTimeMillis(),
                    completed = completed,
                ),
            )
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                availableTracks = tracks
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            persistProgress()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Periodic progress UI & DB save
    LaunchedEffect(exoPlayer, source) {
        var tick = 0
        while (true) {
            currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val d = exoPlayer.duration
            if (d > 0L) durationMs = d
            if (tick % 5 == 0 && exoPlayer.isPlaying) {
                persistProgress()
            }
            tick++
            delay(1000)
        }
    }

    // Auto-hide controls
    LaunchedEffect(showControls, isPlaying) {
        if (showControls && isPlaying && !isLocked && !showTracksDialog) {
            delay(4000)
            showControls = false
        }
    }

    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            externalSubtitleUri = uri
            container.castCoordinator.registerExternalSubtitle(uri)
            Toast.makeText(context, "Legenda carregada!", Toast.LENGTH_SHORT).show()
        }
    }

    val displayTitle = buildString {
        append(title?.title ?: "Carregando...")
        source?.episodeNumber?.let { ep ->
            append(" • T${source?.seasonNumber ?: 1}E$ep")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { showControls = !showControls },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    keepScreenOn = true
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (isBuffering) {
            CircularProgressIndicator(
                color = TeleFlixColors.PrimaryRed,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(48.dp),
            )
        }

        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000)),
            ) {
                if (!isLocked) {
                    // Top bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = {
                            persistProgress()
                            onBack()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
                        }
                        Text(
                            text = displayTitle,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = {
                            source?.let { s ->
                                exoPlayer.pause()
                                onCastRequest(
                                    CastMediaRequest(
                                        source = s,
                                        displayTitle = displayTitle,
                                        posterUrl = title?.displayPoster,
                                        startPositionMs = currentPositionMs,
                                    ),
                                )
                            }
                        }) {
                            Icon(Icons.Default.Cast, contentDescription = "Transmitir", tint = Color.White)
                        }
                        IconButton(onClick = {
                            source?.let { s ->
                                StreamingForegroundService.start(context, displayTitle)
                                val url = container.castCoordinator.prepareStreamUrl(s, displayTitle, title?.displayPoster)
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(url), s.mimeType.ifBlank { "video/*" })
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { context.startActivity(intent) }
                                    .onFailure {
                                        Toast.makeText(context, "Instale VLC ou MX Player.", Toast.LENGTH_SHORT).show()
                                    }
                            }
                        }) {
                            Icon(Icons.Default.OpenInNew, contentDescription = "Player externo", tint = Color.White)
                        }
                    }

                    // Center controls
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(32.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)) },
                            modifier = Modifier.size(56.dp),
                        ) {
                            Icon(Icons.Default.Replay10, contentDescription = "-10s", tint = Color.White, modifier = Modifier.size(40.dp))
                        }
                        IconButton(
                            onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
                            modifier = Modifier.size(72.dp),
                        ) {
                            Icon(
                                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = Color.White,
                                modifier = Modifier.size(56.dp),
                            )
                        }
                        IconButton(
                            onClick = { exoPlayer.seekTo(exoPlayer.currentPosition + 10_000L) },
                            modifier = Modifier.size(56.dp),
                        ) {
                            Icon(Icons.Default.Forward10, contentDescription = "+10s", tint = Color.White, modifier = Modifier.size(40.dp))
                        }
                    }

                    // Bottom bar
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                AvTransportSoapBuilder.formatTime(currentPositionMs / 1000L),
                                color = Color.White,
                                fontSize = 12.sp,
                            )
                            Slider(
                                value = currentPositionMs.toFloat().coerceIn(0f, durationMs.coerceAtLeast(1L).toFloat()),
                                onValueChange = { exoPlayer.seekTo(it.toLong()) },
                                valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = TeleFlixColors.PrimaryRed,
                                    activeTrackColor = TeleFlixColors.PrimaryRed,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                AvTransportSoapBuilder.formatTime(durationMs / 1000L),
                                color = Color.White,
                                fontSize = 12.sp,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = { isLocked = true }) {
                                Icon(Icons.Default.LockOpen, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Bloquear", color = Color.White)
                            }
                            TextButton(
                                onClick = {
                                    val nextIdx = (speedOptions.indexOf(playbackSpeed) + 1) % speedOptions.size
                                    val nextSpeed = speedOptions[nextIdx]
                                    playbackSpeed = nextSpeed
                                    exoPlayer.setPlaybackSpeed(nextSpeed)
                                },
                            ) {
                                Icon(Icons.Default.Speed, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                val speedText = if (playbackSpeed % 1f == 0f) "${playbackSpeed.toInt()}x" else "${playbackSpeed}x"
                                Text(speedText, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = { showTracksDialog = true }) {
                                Icon(Icons.Default.Subtitles, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Áudio e Legendas", color = Color.White)
                            }
                            if (nextEpisode != null) {
                                TextButton(onClick = {
                                    persistProgress()
                                    onSwitchSource(nextEpisode!!.id)
                                }) {
                                    Icon(Icons.Default.SkipNext, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Próximo Ep.", color = Color.White)
                                }
                            }
                        }
                    }
                } else {
                    IconButton(
                        onClick = { isLocked = false },
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(24.dp)
                            .background(Color(0xAA000000), RoundedCornerShape(50)),
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = "Desbloquear", tint = Color.White)
                    }
                }
            }
        }
    }

    if (showTracksDialog) {
        val audioGroups = availableTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val textGroups = availableTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }

        AlertDialog(
            onDismissRequest = { showTracksDialog = false },
            containerColor = TeleFlixColors.Surface,
            title = { Text("Áudio e Legendas", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Faixas de Áudio", color = TeleFlixColors.PrimaryRed, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    if (audioGroups.isEmpty()) {
                        Text("Faixa padrão em uso", color = TeleFlixColors.TextSecondary, fontSize = 13.sp)
                    } else {
                        audioGroups.forEach { group ->
                            for (i in 0 until group.length) {
                                val fmt = group.getTrackFormat(i)
                                val label = listOfNotNull(fmt.language, fmt.label).joinToString(" - ").ifBlank { "Áudio ${i + 1}" }
                                val selected = group.isTrackSelected(i)
                                Text(
                                    text = if (selected) "✓ $label" else label,
                                    color = if (selected) TeleFlixColors.SuccessGreen else Color.White,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                                .buildUpon()
                                                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                                                .build()
                                            showTracksDialog = false
                                        }
                                        .padding(vertical = 6.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text("Legendas", color = TeleFlixColors.PrimaryRed, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        text = "Desativar legendas",
                        color = TeleFlixColors.TextSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build()
                                showTracksDialog = false
                            }
                            .padding(vertical = 6.dp),
                    )
                    textGroups.forEach { group ->
                        for (i in 0 until group.length) {
                            val fmt = group.getTrackFormat(i)
                            val label = listOfNotNull(fmt.language, fmt.label).joinToString(" - ").ifBlank { "Legenda ${i + 1}" }
                            val selected = group.isTrackSelected(i)
                            Text(
                                text = if (selected) "✓ $label" else label,
                                color = if (selected) TeleFlixColors.SuccessGreen else Color.White,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                            .buildUpon()
                                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                                            .build()
                                        showTracksDialog = false
                                    }
                                    .padding(vertical = 6.dp),
                            )
                        }
                    }
                    TextButton(onClick = {
                        showTracksDialog = false
                        subtitlePicker.launch(arrayOf("*/*"))
                    }) {
                        Text("+ Carregar legenda .srt / .vtt do celular", color = TeleFlixColors.PrimaryRed)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTracksDialog = false }) {
                    Text("Fechar", color = Color.White)
                }
            },
        )
    }
}
