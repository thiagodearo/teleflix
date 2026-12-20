package com.teleflix.app.ui.screens.detail

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.teleflix.app.AppContainer
import com.teleflix.app.data.local.MediaSourceWithProgress
import com.teleflix.app.streaming.StreamingForegroundService
import com.teleflix.app.ui.screens.cast.CastMediaRequest
import com.teleflix.app.ui.theme.TeleFlixColors
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun DetailScreen(
    container: AppContainer,
    titleId: String,
    onBack: () -> Unit,
    onPlaySource: (String) -> Unit,
    onCastRequest: (CastMediaRequest) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val title by container.catalogDao.observeTitleById(titleId).collectAsState(initial = null)
    val sources by container.catalogDao.observeSourcesWithProgress(titleId).collectAsState(initial = emptyList())

    val currentTitle = title
    if (currentTitle == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(TeleFlixColors.Background),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = TeleFlixColors.PrimaryRed)
        }
        return
    }

    val isSeries = currentTitle.mediaType == "SERIES"
    val seasons = remember(sources) {
        sources.mapNotNull { it.source.seasonNumber }.distinct().sorted().ifEmpty { listOf(1) }
    }
    var selectedSeason by remember(seasons) { mutableIntStateOf(seasons.first()) }
    var selectedSourceId by remember(sources) { mutableStateOf(sources.firstOrNull()?.source?.id) }

    val primarySource = remember(sources, selectedSourceId) {
        sources.firstOrNull { it.source.id == selectedSourceId } ?: sources.firstOrNull()
    }
    val seasonEpisodes = remember(sources, selectedSeason) {
        sources.filter { (it.source.seasonNumber ?: 1) == selectedSeason }
            .sortedWith(compareBy({ it.source.episodeNumber ?: 0 }, { it.source.messageDate }))
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(TeleFlixColors.Background),
        contentPadding = PaddingValues(bottom = 80.dp),
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(270.dp),
            ) {
                AsyncImage(
                    model = currentTitle.displayBackdrop,
                    contentDescription = currentTitle.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0x880B0B0F), Color.Transparent, TeleFlixColors.Background),
                            ),
                        ),
                )
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(8.dp)
                        .background(Color(0x88000000), RoundedCornerShape(50)),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
                }
            }
        }

        item {
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = currentTitle.title,
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    currentTitle.year?.let {
                        Text(it.toString(), color = TeleFlixColors.TextSecondary, fontSize = 13.sp)
                    }
                    if (currentTitle.rating != null && currentTitle.rating > 0.0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Star, contentDescription = null, tint = TeleFlixColors.RatingGold, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(
                                String.format(Locale.ROOT, "%.1f", currentTitle.rating),
                                color = TeleFlixColors.RatingGold,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    val badge = if (currentTitle.tmdbId != null) "TMDB" else "Telegram"
                    Text(
                        text = badge,
                        color = TeleFlixColors.TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .background(TeleFlixColors.SurfaceElevated, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                if (currentTitle.genres.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        currentTitle.genres.joinToString(" • "),
                        color = TeleFlixColors.TextMuted,
                        fontSize = 12.sp,
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Primary Play CTA
                Button(
                    onClick = { primarySource?.let { onPlaySource(it.source.id) } },
                    enabled = primarySource != null,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    val resume = (primarySource?.positionMs ?: 0L) > 10_000L && primarySource?.completed != true
                    Text(
                        if (resume) "Retomar reprodução" else "Assistir agora",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            primarySource?.let { src ->
                                val epLabel = if (src.source.episodeNumber != null) {
                                    "${currentTitle.title} - T${src.source.seasonNumber ?: 1}E${src.source.episodeNumber}"
                                } else {
                                    currentTitle.title
                                }
                                onCastRequest(
                                    CastMediaRequest(
                                        source = src.source,
                                        displayTitle = epLabel,
                                        posterUrl = currentTitle.displayPoster,
                                        startPositionMs = src.positionMs ?: 0L,
                                    ),
                                )
                            }
                        },
                        enabled = primarySource != null,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Cast, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("TV / Cast", color = Color.White, fontSize = 13.sp)
                    }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                container.catalogDao.setFavorite(currentTitle.id, !currentTitle.isFavorite)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            if (currentTitle.isFavorite) Icons.Default.Check else Icons.Default.Add,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Lista", color = Color.White, fontSize = 13.sp)
                    }

                    OutlinedButton(
                        onClick = {
                            primarySource?.let { src ->
                                StreamingForegroundService.start(context, currentTitle.title)
                                val url = container.castCoordinator.prepareStreamUrl(
                                    source = src.source,
                                    title = currentTitle.title,
                                    posterUrl = currentTitle.displayPoster,
                                )
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(url), src.source.mimeType.ifBlank { "video/*" })
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { context.startActivity(intent) }
                                    .onFailure {
                                        Toast.makeText(context, "Instale VLC ou MX Player para abrir externamente.", Toast.LENGTH_SHORT).show()
                                    }
                            }
                        },
                        enabled = primarySource != null,
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = "Player externo", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    text = currentTitle.synopsis?.takeIf { it.isNotBlank() }
                        ?: "Sem sinopse disponível para este título.",
                    color = TeleFlixColors.TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )

                // Version selector for movies with multiple files
                if (!isSeries && sources.size > 1) {
                    Spacer(Modifier.height(18.dp))
                    Text("Versões disponíveis", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(sources, key = { it.source.id }) { src ->
                            FilterChip(
                                selected = src.source.id == primarySource?.source?.id,
                                onClick = { selectedSourceId = src.source.id },
                                label = { Text(src.source.label, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = TeleFlixColors.PrimaryRed,
                                    selectedLabelColor = Color.White,
                                ),
                            )
                        }
                    }
                }

                if (isSeries) {
                    Spacer(Modifier.height(20.dp))
                    Text("Episódios", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    if (seasons.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons) { seasonNum ->
                                FilterChip(
                                    selected = selectedSeason == seasonNum,
                                    onClick = { selectedSeason = seasonNum },
                                    label = { Text("Temporada $seasonNum") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color.White,
                                        selectedLabelColor = Color.Black,
                                    ),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        }

        if (isSeries) {
            items(seasonEpisodes, key = { it.source.id }) { ep ->
                EpisodeRow(
                    item = ep,
                    fallbackBackdrop = currentTitle.displayBackdrop,
                    onPlay = { onPlaySource(ep.source.id) },
                    onCast = {
                        onCastRequest(
                            CastMediaRequest(
                                source = ep.source,
                                displayTitle = "${currentTitle.title} - T${ep.source.seasonNumber ?: 1}E${ep.source.episodeNumber ?: 1}",
                                posterUrl = currentTitle.displayPoster,
                                startPositionMs = ep.positionMs ?: 0L,
                            ),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    item: MediaSourceWithProgress,
    fallbackBackdrop: String?,
    onPlay: () -> Unit,
    onCast: () -> Unit,
) {
    val src = item.source
    val progress = if ((item.durationMs ?: 0L) > 0L) {
        ((item.positionMs ?: 0L).toFloat() / item.durationMs!!.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(130.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(TeleFlixColors.SurfaceElevated),
            ) {
                AsyncImage(
                    model = src.episodeStillUrl ?: fallbackBackdrop,
                    contentDescription = src.episodeName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color(0x99000000), RoundedCornerShape(50))
                        .padding(4.dp),
                )
                if (progress > 0f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = TeleFlixColors.PrimaryRed,
                        trackColor = Color(0x55FFFFFF),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                val epTitle = buildString {
                    append("${src.episodeNumber ?: 1}. ")
                    append(src.episodeName?.takeIf { it.isNotBlank() } ?: src.fileName)
                }
                Text(
                    text = epTitle,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (src.durationSec > 0) {
                    Text(
                        "${src.durationSec / 60} min • ${src.label}",
                        color = TeleFlixColors.TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        src.label,
                        color = TeleFlixColors.TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onCast) {
                Icon(Icons.Default.Cast, contentDescription = "Transmitir episódio", tint = Color.White)
            }
        }
        if (!src.episodeOverview.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = src.episodeOverview,
                color = TeleFlixColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
