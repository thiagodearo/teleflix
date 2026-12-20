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
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.teleflix.app.data.local.ChannelEntity
import com.teleflix.app.data.local.MediaSourceWithProgress
import com.teleflix.app.data.local.WatchProgressEntity
import com.teleflix.app.data.tmdb.TmdbManualCandidate
import com.teleflix.app.streaming.StreamingForegroundService
import com.teleflix.app.ui.screens.cast.CastMediaRequest
import com.teleflix.app.ui.theme.TeleFlixColors
import com.teleflix.core.domain.model.MediaType
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun DetailScreen(
    container: AppContainer,
    titleId: String,
    onBack: () -> Unit,
    onPlaySource: (String) -> Unit,
    onOpenDocument: (String) -> Unit,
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
    val isCourse = currentTitle.mediaType == "COURSE"
    val isBook = currentTitle.mediaType == "BOOK"

    var showFixTmdbDialog by remember { mutableStateOf(false) }
    var showHideConfirm by remember { mutableStateOf(false) }
    var showBlockChannelConfirm by remember { mutableStateOf(false) }
    var sourceChannel by remember { mutableStateOf<ChannelEntity?>(null) }

    val seasons = remember(sources) {
        sources.mapNotNull { it.source.seasonNumber }.distinct().sorted().ifEmpty { listOf(1) }
    }
    var selectedSeason by remember(seasons) { mutableIntStateOf(seasons.first()) }
    var selectedSourceId by remember(sources) { mutableStateOf(sources.firstOrNull()?.source?.id) }

    val courseModules = remember(sources) {
        sources.map { it.source.moduleName?.takeIf { m -> m.isNotBlank() } ?: "Aulas" }.distinct()
    }
    var selectedModule by remember(courseModules) { mutableStateOf<String?>(null) }
    var newestFirstCourse by remember { mutableStateOf(false) }

    val courseItems = remember(sources, selectedModule, newestFirstCourse) {
        val base = if (selectedModule == null) {
            sources
        } else {
            sources.filter { (it.source.moduleName?.takeIf { m -> m.isNotBlank() } ?: "Aulas") == selectedModule }
        }
        if (newestFirstCourse) {
            base.sortedByDescending { it.source.messageDate }
        } else {
            base.sortedWith(compareBy({ it.source.messageDate }, { it.source.messageId }))
        }
    }

    val courseVideoSources = remember(sources) { sources.filter { !it.source.isDocument } }
    val completedLessons = remember(courseVideoSources) { courseVideoSources.count { it.completed == true } }
    val nextCourseLesson = remember(courseVideoSources) {
        courseVideoSources
            .sortedWith(compareBy({ it.source.messageDate }, { it.source.messageId }))
            .firstOrNull { it.completed != true }
            ?: courseVideoSources.firstOrNull()
    }

    val primarySource = remember(sources, selectedSourceId, isCourse, nextCourseLesson) {
        when {
            isCourse -> nextCourseLesson ?: sources.firstOrNull()
            else -> sources.firstOrNull { it.source.id == selectedSourceId } ?: sources.firstOrNull()
        }
    }
    LaunchedEffect(primarySource?.source?.chatId) {
        val chatId = primarySource?.source?.chatId
        sourceChannel = if (chatId != null) container.channelDao.getById(chatId) else null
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
                    val badge = when {
                        isCourse -> "Curso"
                        isBook -> primarySource?.source?.quality ?: "eBook"
                        currentTitle.tmdbId != null -> "TMDB"
                        else -> "Telegram"
                    }
                    Text(
                        text = badge,
                        color = TeleFlixColors.TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .background(TeleFlixColors.SurfaceElevated, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                if (isCourse && courseVideoSources.isNotEmpty()) {
                    val pct = completedLessons.toFloat() / courseVideoSources.size.toFloat()
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "$completedLessons de ${courseVideoSources.size} aulas concluídas (${(pct * 100).toInt()}%)",
                        color = TeleFlixColors.SuccessGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { pct },
                        modifier = Modifier.fillMaxWidth(),
                        color = TeleFlixColors.PrimaryRed,
                        trackColor = TeleFlixColors.SurfaceElevated,
                    )
                }

                if (isBook && primarySource != null) {
                    val page = primarySource.positionMs ?: 0L
                    val total = primarySource.durationMs ?: 0L
                    val sizeMb = if (primarySource.source.fileSize > 0L) {
                        String.format(Locale.ROOT, "%.1f MB", primarySource.source.fileSize / (1024.0 * 1024.0))
                    } else {
                        null
                    }
                    Spacer(Modifier.height(8.dp))
                    val metaLine = buildList {
                        if (sizeMb != null) add(sizeMb)
                        if (page > 0L && total > 0L) add("Página $page de $total")
                    }.joinToString(" • ")
                    if (metaLine.isNotBlank()) {
                        Text(metaLine, color = TeleFlixColors.TextSecondary, fontSize = 12.sp)
                    }
                }

                if (currentTitle.genres.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        currentTitle.genres.joinToString(" • "),
                        color = TeleFlixColors.TextMuted,
                        fontSize = 12.sp,
                    )
                }

                sourceChannel?.let { originChannel ->
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(TeleFlixColors.Surface)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Default.Folder,
                            contentDescription = null,
                            tint = TeleFlixColors.PrimaryRed,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Grupo: ${originChannel.title}",
                            color = TeleFlixColors.TextPrimary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { showBlockChannelConfirm = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                Icons.Default.Block,
                                contentDescription = null,
                                tint = Color(0xFFFF6B6B),
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Bloquear", color = Color(0xFFFF6B6B), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Primary CTA (Play or Read)
                Button(
                    onClick = {
                        primarySource?.let { src ->
                            if (src.source.isDocument || isBook) {
                                onOpenDocument(src.source.id)
                            } else {
                                onPlaySource(src.source.id)
                            }
                        }
                    },
                    enabled = primarySource != null,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Icon(
                        if (isBook || primarySource?.source?.isDocument == true) Icons.Default.MenuBook else Icons.Default.PlayArrow,
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(6.dp))
                    val ctaText = when {
                        isBook -> if ((primarySource?.positionMs ?: 0L) > 1L) "Continuar leitura" else "Ler agora"
                        isCourse -> if (completedLessons > 0) "Continuar curso" else "Iniciar curso"
                        (primarySource?.positionMs ?: 0L) > 10_000L && primarySource?.completed != true -> "Retomar reprodução"
                        else -> "Assistir agora"
                    }
                    Text(
                        ctaText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!isBook) {
                        OutlinedButton(
                            onClick = {
                                primarySource?.let { src ->
                                    if (!src.source.isDocument) {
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
                                }
                            },
                            enabled = primarySource != null && primarySource.source.isDocument.not(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Cast, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "TV / Cast",
                                color = Color.White,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                container.catalogDao.setFavorite(currentTitle.id, !currentTitle.isFavorite)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            if (currentTitle.isFavorite) Icons.Default.Check else Icons.Default.Add,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (currentTitle.isFavorite) "Salvo" else "Favoritos",
                            color = Color.White,
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (!isBook) {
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
                            enabled = primarySource != null && !primarySource.source.isDocument,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = "Player externo", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!isCourse && !isBook) {
                        OutlinedButton(
                            onClick = { showFixTmdbDialog = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "Corrigir no TMDB",
                                color = Color.White,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { showHideConfirm = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = if (!isCourse && !isBook) Modifier.weight(1f) else Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "Ocultar do catálogo",
                            color = Color(0xFFFF6B6B),
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    text = currentTitle.synopsis?.takeIf { it.isNotBlank() }
                        ?: if (isBook) "Documento sincronizado do Telegram." else "Sem sinopse disponível para este título.",
                    color = TeleFlixColors.TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )

                // Version selector for movies with multiple files
                if (!isSeries && !isCourse && !isBook && sources.size > 1) {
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

                if (isCourse) {
                    Spacer(Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Aulas e Materiais", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        FilterChip(
                            selected = newestFirstCourse,
                            onClick = { newestFirstCourse = !newestFirstCourse },
                            label = { Text(if (newestFirstCourse) "Mais recentes" else "Aula 1 → Fim", fontSize = 11.sp) },
                        )
                    }
                    if (courseModules.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedModule == null,
                                    onClick = { selectedModule = null },
                                    label = { Text("Todos (${sources.size})") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color.White,
                                        selectedLabelColor = Color.Black,
                                    ),
                                )
                            }
                            items(courseModules) { mod ->
                                FilterChip(
                                    selected = selectedModule == mod,
                                    onClick = { selectedModule = mod },
                                    label = { Text(mod) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color.White,
                                        selectedLabelColor = Color.Black,
                                    ),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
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

        if (isCourse) {
            items(courseItems, key = { it.source.id }) { lesson ->
                CourseLessonRow(
                    item = lesson,
                    onOpen = {
                        if (lesson.source.isDocument) {
                            onOpenDocument(lesson.source.id)
                        } else {
                            onPlaySource(lesson.source.id)
                        }
                    },
                    onToggleCompleted = {
                        scope.launch {
                            val nextCompleted = lesson.completed != true
                            container.catalogDao.upsertProgress(
                                WatchProgressEntity(
                                    sourceId = lesson.source.id,
                                    titleId = lesson.source.titleId,
                                    positionMs = if (nextCompleted) (lesson.durationMs ?: 1L) else 0L,
                                    durationMs = lesson.durationMs ?: (lesson.source.durationSec * 1000L),
                                    updatedAt = System.currentTimeMillis(),
                                    completed = nextCompleted,
                                ),
                            )
                        }
                    },
                )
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

    val originToBlock = sourceChannel
    if (showBlockChannelConfirm && originToBlock != null) {
        AlertDialog(
            onDismissRequest = { showBlockChannelConfirm = false },
            containerColor = TeleFlixColors.Surface,
            title = { Text("Bloquear e remover grupo?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Todos os vídeos e arquivos do grupo \"${originToBlock.title}\" serão removidos do catálogo do app e o grupo ficará bloqueado em Canais (nada é apagado do seu Telegram).",
                    color = TeleFlixColors.TextSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBlockChannelConfirm = false
                        scope.launch {
                            container.syncRepository.blockAndPurgeChannel(originToBlock.chatId)
                            Toast.makeText(context, "Grupo bloqueado e removido do catálogo.", Toast.LENGTH_SHORT).show()
                            onBack()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                ) {
                    Text("Bloquear grupo")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBlockChannelConfirm = false }) {
                    Text("Cancelar", color = TeleFlixColors.TextSecondary)
                }
            },
        )
    }

    if (showHideConfirm) {
        AlertDialog(
            onDismissRequest = { showHideConfirm = false },
            containerColor = TeleFlixColors.Surface,
            title = { Text("Ocultar do catálogo?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "\"${currentTitle.title}\" será removido do catálogo do Dearo Streamings (nada é apagado do seu Telegram).",
                    color = TeleFlixColors.TextSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showHideConfirm = false
                        scope.launch {
                            container.catalogDao.deleteTitleById(currentTitle.id)
                            onBack()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                ) {
                    Text("Ocultar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showHideConfirm = false }) {
                    Text("Cancelar", color = TeleFlixColors.TextSecondary)
                }
            },
        )
    }

    if (showFixTmdbDialog) {
        FixTmdbDialog(
            container = container,
            initialQuery = primarySource?.source?.fileName?.substringBeforeLast('.') ?: currentTitle.title,
            initialType = if (isSeries) MediaType.SERIES else MediaType.MOVIE,
            onDismiss = { showFixTmdbDialog = false },
            onSelectCandidate = { candidate ->
                showFixTmdbDialog = false
                scope.launch {
                    val s = container.settingsRepository.getSettings()
                    val details = container.tmdbEnricher.fetchDetailsById(
                        tmdbId = candidate.tmdbId,
                        mediaType = candidate.mediaType,
                        apiKey = s.tmdbApiKey,
                        language = s.tmdbLanguage,
                    )
                    if (details != null) {
                        container.catalogDao.upsertTitle(
                            currentTitle.copy(
                                mediaType = candidate.mediaType.name,
                                title = details.title.ifBlank { candidate.title },
                                originalTitle = details.originalTitle,
                                synopsis = details.synopsis ?: currentTitle.synopsis,
                                year = details.year ?: candidate.year,
                                tmdbId = details.tmdbId,
                                rating = details.rating,
                                genresCsv = details.genres.joinToString(","),
                                posterUrl = details.posterUrl,
                                backdropUrl = details.backdropUrl,
                                updatedAt = System.currentTimeMillis(),
                            ),
                        )
                        Toast.makeText(context, "Capa e dados atualizados!", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Não foi possível carregar detalhes do TMDB.", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }
}

@Composable
private fun FixTmdbDialog(
    container: AppContainer,
    initialQuery: String,
    initialType: MediaType,
    onDismiss: () -> Unit,
    onSelectCandidate: (TmdbManualCandidate) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(initialQuery) }
    var searchType by remember { mutableStateOf(initialType) }
    var results by remember { mutableStateOf<List<TmdbManualCandidate>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var infoText by remember { mutableStateOf("Digite o nome real do filme ou série e toque em Buscar.") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TeleFlixColors.Surface,
        title = { Text("Corrigir capa no TMDB", color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Nome do filme ou série") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = searchType == MediaType.MOVIE,
                        onClick = { searchType = MediaType.MOVIE },
                        label = { Text("Filme") },
                    )
                    FilterChip(
                        selected = searchType == MediaType.SERIES,
                        onClick = { searchType = MediaType.SERIES },
                        label = { Text("Série") },
                    )
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            scope.launch {
                                isSearching = true
                                val s = container.settingsRepository.getSettings()
                                if (!s.hasTmdbKey) {
                                    infoText = "Configure sua chave do TMDB em Ajustes primeiro."
                                    results = emptyList()
                                } else {
                                    results = container.tmdbEnricher.searchManualCandidates(
                                        query = query,
                                        mediaType = searchType,
                                        apiKey = s.tmdbApiKey,
                                        language = s.tmdbLanguage,
                                    )
                                    if (results.isEmpty()) infoText = "Nenhum resultado encontrado no TMDB."
                                }
                                isSearching = false
                            }
                        },
                        enabled = !isSearching && query.trim().length >= 2,
                        colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                    ) {
                        Text(if (isSearching) "..." else "Buscar")
                    }
                }
                if (results.isEmpty()) {
                    Text(infoText, color = TeleFlixColors.TextSecondary, fontSize = 12.sp)
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(results, key = { it.tmdbId }) { cand ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(TeleFlixColors.SurfaceElevated)
                                    .clickable { onSelectCandidate(cand) }
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AsyncImage(
                                    model = cand.posterUrl,
                                    contentDescription = cand.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .width(42.dp)
                                        .aspectRatio(2f / 3f)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(TeleFlixColors.Background),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = cand.title,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    cand.year?.let {
                                        Text(it.toString(), color = TeleFlixColors.TextSecondary, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar", color = TeleFlixColors.TextSecondary)
            }
        },
    )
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

@Composable
private fun CourseLessonRow(
    item: MediaSourceWithProgress,
    onOpen: () -> Unit,
    onToggleCompleted: () -> Unit,
) {
    val src = item.source
    val isDone = item.completed == true

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (src.isDocument) Color(0xFF282026) else TeleFlixColors.SurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (src.isDocument) Icons.Default.Description else Icons.Default.PlayArrow,
                contentDescription = null,
                tint = if (src.isDocument) TeleFlixColors.PrimaryRed else Color.White,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            val label = src.episodeName?.takeIf { it.isNotBlank() } ?: src.fileName
            Text(
                text = label,
                color = if (isDone) TeleFlixColors.TextSecondary else Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = buildList {
                src.moduleName?.takeIf { it.isNotBlank() }?.let { add(it) }
                if (src.isDocument) {
                    add(src.quality ?: "PDF/Material")
                } else if (src.durationSec > 0) {
                    add("${src.durationSec / 60} min")
                }
            }.joinToString(" • ")
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    color = TeleFlixColors.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onToggleCompleted) {
            Icon(
                if (isDone) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = "Marcar aula como concluída",
                tint = if (isDone) TeleFlixColors.SuccessGreen else TeleFlixColors.TextMuted,
            )
        }
    }
}
