package com.teleflix.app.ui.screens.home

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.teleflix.app.AppContainer
import com.teleflix.app.data.livetv.LiveTvRepository
import com.teleflix.app.data.local.CatalogTitleEntity
import com.teleflix.app.data.local.ContinueWatchingItem
import com.teleflix.app.ui.theme.TeleFlixColors
import com.teleflix.core.domain.parser.LiveTvChannel
import kotlinx.coroutines.launch
import java.util.Locale

private enum class HomeSectionMode(val label: String, val icon: ImageVector) {
    STREAMING("Filmes & Séries", Icons.Default.Movie),
    LIVE_TV("TV ao Vivo", Icons.Default.LiveTv),
    COURSES("Cursos", Icons.Default.School),
    LIBRARY("Biblioteca", Icons.Default.MenuBook),
}

private enum class HomeFilter(val label: String) {
    ALL("Todos"),
    MOVIES("Filmes"),
    SERIES("Séries"),
    FAVORITES("Minha Lista"),
}

private enum class LibraryFilter(val label: String) {
    ALL("Todos"),
    PDF("PDF"),
    EPUB("EPUB"),
    OTHERS("Outros"),
    FAVORITES("Favoritos"),
}

@Composable
fun HomeScreen(
    container: AppContainer,
    onOpenDetail: (String) -> Unit,
    onPlaySource: (String) -> Unit,
    onOpenDocument: (String) -> Unit,
    onPlayLiveChannel: (String) -> Unit,
    onOpenChannels: () -> Unit,
    onOpenCast: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allTitles by container.catalogDao.observeAllTitles().collectAsState(initial = emptyList())
    val continueWatching by container.catalogDao.observeContinueWatching().collectAsState(initial = emptyList())
    val continueReading by container.catalogDao.observeContinueReading().collectAsState(initial = emptyList())
    val updateState by container.updateManager.state.collectAsState()
    val liveTvState by container.liveTvRepository.state.collectAsState()
    val settingsState by container.settingsRepository.settingsFlow.collectAsState(initial = null)

    var selectedMode by remember { mutableStateOf(HomeSectionMode.STREAMING) }
    var selectedFilter by remember { mutableStateOf(HomeFilter.ALL) }
    var selectedLibraryFilter by remember { mutableStateOf(LibraryFilter.ALL) }
    var liveSearchQuery by remember { mutableStateOf("") }
    var selectedLiveGroup by remember { mutableStateOf("Todos") }
    var showM3uManagerDialog by remember { mutableStateOf(false) }

    LaunchedEffect(selectedMode) {
        if (selectedMode == HomeSectionMode.LIVE_TV) {
            container.liveTvRepository.loadChannels(forceRefresh = false)
        }
    }

    val favoriteLiveUrls = settingsState?.favoriteLiveUrls.orEmpty()
    val liveGroups = remember(liveTvState.channels) {
        val groups = liveTvState.channels
            .groupingBy { it.group }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(12)
        listOf("Todos", "Favoritos") + groups
    }
    val filteredLiveChannels = remember(liveTvState.channels, liveSearchQuery, selectedLiveGroup, favoriteLiveUrls) {
        val q = liveSearchQuery.trim()
        liveTvState.channels.filter { ch ->
            val matchesGroup = when (selectedLiveGroup) {
                "Todos" -> true
                "Favoritos" -> ch.streamUrl in favoriteLiveUrls
                else -> ch.group == selectedLiveGroup
            }
            val matchesQuery = q.isEmpty() ||
                ch.name.contains(q, ignoreCase = true) ||
                ch.group.contains(q, ignoreCase = true)
            matchesGroup && matchesQuery
        }.sortedByDescending { it.streamUrl in favoriteLiveUrls }
    }

    val openContactTelegram: () -> Unit = {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Thiago_Dearo")))
        }
    }

    val streamingTitles = remember(allTitles) {
        allTitles.filter { it.mediaType == "MOVIE" || it.mediaType == "SERIES" }
    }
    val courseTitles = remember(allTitles) {
        allTitles.filter { it.mediaType == "COURSE" }
    }
    val bookTitles = remember(allTitles) {
        allTitles.filter { it.mediaType == "BOOK" }
    }

    val filteredStreaming = remember(streamingTitles, selectedFilter) {
        when (selectedFilter) {
            HomeFilter.ALL -> streamingTitles
            HomeFilter.MOVIES -> streamingTitles.filter { it.mediaType == "MOVIE" }
            HomeFilter.SERIES -> streamingTitles.filter { it.mediaType == "SERIES" }
            HomeFilter.FAVORITES -> streamingTitles.filter { it.isFavorite }
        }
    }

    val filteredBooks = remember(bookTitles, selectedLibraryFilter) {
        when (selectedLibraryFilter) {
            LibraryFilter.ALL -> bookTitles
            LibraryFilter.PDF -> bookTitles.filter { it.genres.any { g -> g.equals("PDF", ignoreCase = true) } }
            LibraryFilter.EPUB -> bookTitles.filter { it.genres.any { g -> g.equals("EPUB", ignoreCase = true) } }
            LibraryFilter.OTHERS -> bookTitles.filter { b ->
                b.genres.none { it.equals("PDF", ignoreCase = true) || it.equals("EPUB", ignoreCase = true) }
            }
            LibraryFilter.FAVORITES -> bookTitles.filter { it.isFavorite }
        }
    }

    val heroItem = remember(filteredStreaming) {
        filteredStreaming.firstOrNull { !it.backdropUrl.isNullOrBlank() } ?: filteredStreaming.firstOrNull()
    }

    val genreSections = remember(filteredStreaming) {
        val map = linkedMapOf<String, MutableList<CatalogTitleEntity>>()
        for (item in filteredStreaming) {
            val genres = item.genres.ifEmpty { listOf("Do Telegram") }
            for (g in genres.take(2)) {
                map.getOrPut(g) { mutableListOf() }.add(item)
            }
        }
        map.entries.filter { it.value.size >= 2 }.take(8)
    }

    val streamingContinue = remember(continueWatching) {
        continueWatching.filter { it.title.mediaType == "MOVIE" || it.title.mediaType == "SERIES" }
    }
    val courseContinue = remember(continueWatching) {
        continueWatching.filter { it.title.mediaType == "COURSE" }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TeleFlixColors.Background),
    ) {
        when (selectedMode) {
            HomeSectionMode.STREAMING -> {
                if (streamingTitles.isEmpty()) {
                    EmptyCatalogView(
                        title = "Nenhum filme ou série ainda",
                        subtitle = "Vá em Canais, ative seus grupos de Filmes/Séries do Telegram e toque em Sincronizar Agora.",
                        buttonText = "Escolher canais de Filmes/Séries",
                        onOpenChannels = onOpenChannels,
                        onOpenCast = onOpenCast,
                        onContactClick = openContactTelegram,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 100.dp),
                    ) {
                        if (heroItem != null) {
                            item(key = "hero") {
                                HeroBanner(
                                    item = heroItem,
                                    onPlayClick = {
                                        scope.launch {
                                            val firstSource = container.catalogDao.getSourcesForTitle(heroItem.id).firstOrNull()
                                            if (firstSource != null) onPlaySource(firstSource.id) else onOpenDetail(heroItem.id)
                                        }
                                    },
                                    onDetailClick = { onOpenDetail(heroItem.id) },
                                    onToggleFavorite = {
                                        scope.launch { container.catalogDao.setFavorite(heroItem.id, !heroItem.isFavorite) }
                                    },
                                )
                            }
                        } else {
                            item { Spacer(Modifier.height(165.dp)) }
                        }

                        if (streamingContinue.isNotEmpty() && selectedFilter == HomeFilter.ALL) {
                            item(key = "continue") {
                                SectionHeader("Continuar assistindo")
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(streamingContinue, key = { it.progress.sourceId }) { entry ->
                                        ContinueWatchingCard(
                                            item = entry,
                                            onClick = { onPlaySource(entry.source.id) },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(20.dp))
                            }
                        }

                        item(key = "recent") {
                            SectionHeader("Adicionados recentemente")
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(filteredStreaming.take(20), key = { it.id }) { title ->
                                    PosterCard(item = title, onClick = { onOpenDetail(title.id) })
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                        }

                        items(genreSections, key = { it.key }) { (genre, itemsForGenre) ->
                            SectionHeader(genre)
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(itemsForGenre.take(20), key = { "${genre}_${it.id}" }) { title ->
                                    PosterCard(item = title, onClick = { onOpenDetail(title.id) })
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                        }

                        item(key = "contact_footer") {
                            ContactFooter(onClick = openContactTelegram)
                        }
                    }
                }
            }

            HomeSectionMode.LIVE_TV -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 188.dp, bottom = 100.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "live_controls") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedTextField(
                                    value = liveSearchQuery,
                                    onValueChange = { liveSearchQuery = it },
                                    placeholder = { Text("Buscar canal ao vivo...", fontSize = 13.sp) },
                                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                    trailingIcon = {
                                        if (liveSearchQuery.isNotEmpty()) {
                                            IconButton(onClick = { liveSearchQuery = "" }) {
                                                Icon(Icons.Default.Close, contentDescription = "Limpar")
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { showM3uManagerDialog = true },
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(TeleFlixColors.Surface),
                                ) {
                                    Icon(Icons.Default.PlaylistAdd, contentDescription = "Listas M3U", tint = Color.White)
                                }
                                IconButton(
                                    enabled = !liveTvState.isLoading,
                                    onClick = {
                                        scope.launch { container.liveTvRepository.loadChannels(forceRefresh = true) }
                                    },
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(TeleFlixColors.Surface),
                                ) {
                                    if (liveTvState.isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = TeleFlixColors.PrimaryRed,
                                        )
                                    } else {
                                        Icon(Icons.Default.Refresh, contentDescription = "Recarregar lista", tint = Color.White)
                                    }
                                }
                            }
                            Text(
                                text = "${filteredLiveChannels.size} canais abertos • Toque para assistir ou transmitir pra TV",
                                color = TeleFlixColors.TextMuted,
                                fontSize = 11.sp,
                            )
                        }
                    }

                    if (liveTvState.isLoading && liveTvState.channels.isEmpty()) {
                        item(key = "live_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CircularProgressIndicator(color = TeleFlixColors.PrimaryRed)
                                    Text("Carregando canais abertos do Brasil...", color = TeleFlixColors.TextSecondary, fontSize = 13.sp)
                                }
                            }
                        }
                    } else if (!liveTvState.errorMessage.isNullOrBlank() && liveTvState.channels.isEmpty()) {
                        item(key = "live_error") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(liveTvState.errorMessage!!, color = Color(0xFFFF6B6B), fontSize = 13.sp)
                                Button(
                                    onClick = { scope.launch { container.liveTvRepository.loadChannels(forceRefresh = true) } },
                                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                                ) {
                                    Text("Tentar novamente")
                                }
                            }
                        }
                    } else {
                        items(filteredLiveChannels, key = { it.streamUrl }) { ch ->
                            LiveChannelCard(
                                channel = ch,
                                isFavorite = ch.streamUrl in favoriteLiveUrls,
                                onClick = {
                                    container.liveTvRepository.selectChannelForPlayback(ch)
                                    onPlayLiveChannel(ch.id)
                                },
                                onToggleFavorite = {
                                    scope.launch { container.settingsRepository.toggleFavoriteLiveUrl(ch.streamUrl) }
                                },
                            )
                        }
                    }

                    item(key = "contact_footer_live") {
                        Spacer(Modifier.height(8.dp))
                        ContactFooter(onClick = openContactTelegram)
                    }
                }
            }

            HomeSectionMode.COURSES -> {
                if (courseTitles.isEmpty()) {
                    EmptyCatalogView(
                        title = "Nenhum curso sincronizado",
                        subtitle = "Vá em Canais, marque seus grupos de aulas como 'Cursos', ative a chavinha e toque em Sincronizar Agora.",
                        buttonText = "Ativar grupos de Cursos",
                        onOpenChannels = onOpenChannels,
                        onOpenCast = onOpenCast,
                        onContactClick = openContactTelegram,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 148.dp, bottom = 100.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (courseContinue.isNotEmpty()) {
                            item(key = "continue_course") {
                                SectionHeader("Continuar estudando")
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(courseContinue, key = { it.progress.sourceId }) { entry ->
                                        ContinueWatchingCard(
                                            item = entry,
                                            onClick = { onPlaySource(entry.source.id) },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                        }

                        item(key = "courses_header") {
                            SectionHeader("Meus Cursos (${courseTitles.size})")
                        }

                        items(courseTitles, key = { it.id }) { course ->
                            CourseCard(
                                course = course,
                                onClick = { onOpenDetail(course.id) },
                            )
                        }

                        item(key = "contact_footer_courses") {
                            ContactFooter(onClick = openContactTelegram)
                        }
                    }
                }
            }

            HomeSectionMode.LIBRARY -> {
                if (bookTitles.isEmpty()) {
                    EmptyCatalogView(
                        title = "Sua biblioteca está vazia",
                        subtitle = "Vá em Canais, marque grupos de PDFs/eBooks como 'Biblioteca', ative e toque em Sincronizar Agora.",
                        buttonText = "Ativar grupos de Biblioteca",
                        onOpenChannels = onOpenChannels,
                        onOpenCast = onOpenCast,
                        onContactClick = openContactTelegram,
                    )
                } else {
                    val bookRows = remember(filteredBooks) { filteredBooks.chunked(3) }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 188.dp, bottom = 100.dp),
                    ) {
                        if (continueReading.isNotEmpty() && selectedLibraryFilter == LibraryFilter.ALL) {
                            item(key = "continue_reading") {
                                SectionHeader("Continuar lendo")
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    items(continueReading, key = { it.progress.sourceId }) { entry ->
                                        ContinueReadingCard(
                                            item = entry,
                                            onClick = { onOpenDocument(entry.source.id) },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(18.dp))
                            }
                        }

                        item(key = "library_header") {
                            SectionHeader("Biblioteca (${filteredBooks.size})")
                        }

                        items(bookRows) { rowItems ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowItems.forEach { book ->
                                    BookGridCard(
                                        item = book,
                                        onClick = { onOpenDetail(book.id) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(3 - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }

                        item(key = "contact_footer_library") {
                            Spacer(Modifier.height(12.dp))
                            ContactFooter(onClick = openContactTelegram)
                        }
                    }
                }
            }
        }

        // Translucent top overlay bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xF20B0B0F), Color(0xCC0B0B0F), Color.Transparent),
                    ),
                )
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "DEARO STREAMINGS",
                    color = TeleFlixColors.PrimaryRed,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.5.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        enabled = !updateState.isChecking,
                        onClick = {
                            scope.launch {
                                Toast.makeText(context, "Verificando atualizações...", Toast.LENGTH_SHORT).show()
                                val found = container.updateManager.checkForUpdates(
                                    notifyIfAvailable = true,
                                    userInitiated = true,
                                )
                                if (found == null) {
                                    val msg = container.updateManager.state.value.statusMessage
                                        ?: "Você já está na versão mais recente!"
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    ) {
                        Icon(
                            Icons.Default.SystemUpdate,
                            contentDescription = "Verificar atualização",
                            tint = if (updateState.availableUpdate != null) TeleFlixColors.PrimaryRed else Color.White,
                        )
                    }
                    IconButton(onClick = onOpenCast) {
                        Icon(Icons.Default.Cast, contentDescription = "Transmitir", tint = Color.White)
                    }
                }
            }

            // Primary Hub Mode Switcher
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(HomeSectionMode.entries) { mode ->
                    val count = when (mode) {
                        HomeSectionMode.STREAMING -> streamingTitles.size
                        HomeSectionMode.LIVE_TV -> liveTvState.channels.size
                        HomeSectionMode.COURSES -> courseTitles.size
                        HomeSectionMode.LIBRARY -> bookTitles.size
                    }
                    val label = if (count > 0) "${mode.label} ($count)" else mode.label
                    FilterChip(
                        selected = selectedMode == mode,
                        onClick = { selectedMode = mode },
                        leadingIcon = {
                            Icon(
                                mode.icon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TeleFlixColors.PrimaryRed,
                            selectedLabelColor = Color.White,
                            selectedLeadingIconColor = Color.White,
                            containerColor = Color(0x9914141B),
                            labelColor = TeleFlixColors.TextSecondary,
                            iconColor = TeleFlixColors.TextSecondary,
                        ),
                    )
                }
            }

            // Secondary filters per mode
            if (selectedMode == HomeSectionMode.STREAMING && streamingTitles.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(HomeFilter.entries) { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(filter.label, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color.White,
                                selectedLabelColor = Color.Black,
                                containerColor = Color(0x6614141B),
                                labelColor = Color.White,
                            ),
                        )
                    }
                }
            } else if (selectedMode == HomeSectionMode.LIVE_TV && liveTvState.channels.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(liveGroups) { group ->
                        FilterChip(
                            selected = selectedLiveGroup == group,
                            onClick = { selectedLiveGroup = group },
                            label = { Text(group, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color.White,
                                selectedLabelColor = Color.Black,
                                containerColor = Color(0x6614141B),
                                labelColor = Color.White,
                            ),
                        )
                    }
                }
            } else if (selectedMode == HomeSectionMode.LIBRARY && bookTitles.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LibraryFilter.entries) { filter ->
                        FilterChip(
                            selected = selectedLibraryFilter == filter,
                            onClick = { selectedLibraryFilter = filter },
                            label = { Text(filter.label, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color.White,
                                selectedLabelColor = Color.Black,
                                containerColor = Color(0x6614141B),
                                labelColor = Color.White,
                            ),
                        )
                    }
                }
            }
        }

        if (showM3uManagerDialog && settingsState != null) {
            M3uManagerDialog(
                currentPreset = settingsState!!.liveTvPreset,
                customUrls = settingsState!!.customM3uUrls,
                onSelectPreset = { preset ->
                    scope.launch {
                        container.settingsRepository.setLiveTvPreset(preset)
                        container.liveTvRepository.loadChannels(forceRefresh = true)
                    }
                },
                onAddCustomUrl = { url ->
                    scope.launch {
                        container.settingsRepository.addCustomM3uUrl(url)
                        container.liveTvRepository.loadChannels(forceRefresh = true)
                    }
                },
                onRemoveCustomUrl = { url ->
                    scope.launch {
                        container.settingsRepository.removeCustomM3uUrl(url)
                        container.liveTvRepository.loadChannels(forceRefresh = true)
                    }
                },
                onDismiss = { showM3uManagerDialog = false },
            )
        }
    }
}

@Composable
private fun LiveChannelCard(
    channel: LiveTvChannel,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = TeleFlixColors.Surface),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(TeleFlixColors.SurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                if (!channel.logoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = channel.logoUrl,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(6.dp),
                    )
                } else {
                    Icon(
                        Icons.Default.Tv,
                        contentDescription = null,
                        tint = TeleFlixColors.PrimaryRed,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = channel.name,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "● AO VIVO • ${channel.group}",
                    color = TeleFlixColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = "Favoritar canal",
                    tint = if (isFavorite) TeleFlixColors.RatingGold else TeleFlixColors.TextMuted,
                )
            }
        }
    }
}

@Composable
private fun M3uManagerDialog(
    currentPreset: String,
    customUrls: List<String>,
    onSelectPreset: (String) -> Unit,
    onAddCustomUrl: (String) -> Unit,
    onRemoveCustomUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newUrl by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TeleFlixColors.Surface,
        title = { Text("Listas M3U (TV ao Vivo)", color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Fonte padrão de TV aberta do Brasil:", color = TeleFlixColors.TextSecondary, fontSize = 12.sp)
                listOf(
                    LiveTvRepository.PRESET_BR_ALL to "Brasil Completo (iptv-com + iptv-org)",
                    LiveTvRepository.PRESET_IPTV_COM to "Só iptv-com (Brasil)",
                    LiveTvRepository.PRESET_IPTV_ORG to "Só iptv-org (Brasil)",
                    LiveTvRepository.PRESET_CUSTOM_ONLY to "Só minhas listas M3U",
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = currentPreset == key,
                        onClick = { onSelectPreset(key) },
                        label = { Text(label, fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = newUrl,
                    onValueChange = { newUrl = it.trim() },
                    label = { Text("Adicionar URL .m3u própria") },
                    placeholder = { Text("https://.../lista.m3u", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        if (newUrl.startsWith("http://", ignoreCase = true) || newUrl.startsWith("https://", ignoreCase = true)) {
                            onAddCustomUrl(newUrl)
                            newUrl = ""
                        }
                    },
                    enabled = newUrl.startsWith("http://", ignoreCase = true) || newUrl.startsWith("https://", ignoreCase = true),
                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Adicionar lista M3U", fontWeight = FontWeight.Bold)
                }
                if (customUrls.isNotEmpty()) {
                    Text("Suas listas salvas:", color = TeleFlixColors.TextSecondary, fontSize = 12.sp)
                    customUrls.forEach { url ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = url,
                                color = Color.White,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { onRemoveCustomUrl(url) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Remover", tint = Color(0xFFFF6B6B), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar", color = Color.White)
            }
        },
    )
}

@Composable
private fun CourseCard(
    course: CatalogTitleEntity,
    onClick: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = TeleFlixColors.Surface),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .aspectRatio(16f / 10f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(TeleFlixColors.SurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                if (!course.displayPoster.isNullOrBlank()) {
                    AsyncImage(
                        model = course.displayPoster,
                        contentDescription = course.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        Icons.Default.School,
                        contentDescription = null,
                        tint = TeleFlixColors.PrimaryRed,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = course.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = course.synopsis?.takeIf { it.isNotBlank() } ?: "Toque para ver módulos e aulas",
                    color = TeleFlixColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
        }
    }
}

@Composable
private fun ContinueReadingCard(
    item: ContinueWatchingItem,
    onClick: () -> Unit,
) {
    val page = item.progress.positionMs
    val total = item.progress.durationMs
    val pct = if (total > 0L) (page.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier
            .width(120.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(TeleFlixColors.SurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            if (!item.title.displayPoster.isNullOrBlank()) {
                AsyncImage(
                    model = item.title.displayPoster,
                    contentDescription = item.title.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    Icons.Default.MenuBook,
                    contentDescription = null,
                    tint = TeleFlixColors.PrimaryRed,
                    modifier = Modifier.size(36.dp),
                )
            }
            if (total > 0L) {
                LinearProgressIndicator(
                    progress = { pct },
                    color = TeleFlixColors.PrimaryRed,
                    trackColor = Color(0x66FFFFFF),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = item.title.title,
            color = Color.White,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (total > 0L) {
            Text(
                text = "Pág. $page / $total",
                color = TeleFlixColors.TextSecondary,
                fontSize = 10.sp,
            )
        }
    }
}

@Composable
private fun BookGridCard(
    item: CatalogTitleEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val format = item.genres.firstOrNull() ?: "PDF"
    Column(
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(TeleFlixColors.SurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            if (!item.displayPoster.isNullOrBlank()) {
                AsyncImage(
                    model = item.displayPoster,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(8.dp),
                ) {
                    Icon(
                        Icons.Default.MenuBook,
                        contentDescription = null,
                        tint = TeleFlixColors.PrimaryRed,
                        modifier = Modifier.size(34.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = item.title,
                        color = TeleFlixColors.TextSecondary,
                        fontSize = 10.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .background(TeleFlixColors.PrimaryRed, RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Text(
                    text = format,
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = item.title,
            color = TeleFlixColors.TextPrimary,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HeroBanner(
    item: CatalogTitleEntity,
    onPlayClick: () -> Unit,
    onDetailClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(490.dp)
            .clickable(onClick = onDetailClick),
    ) {
        AsyncImage(
            model = item.displayBackdrop,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x770B0B0F),
                            Color.Transparent,
                            Color(0xCC0B0B0F),
                            TeleFlixColors.Background,
                        ),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = item.title,
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item.year?.let { Text(it.toString(), color = TeleFlixColors.TextSecondary, fontSize = 13.sp) }
                if (item.rating != null && item.rating > 0.0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Star,
                            contentDescription = null,
                            tint = TeleFlixColors.RatingGold,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            String.format(Locale.ROOT, "%.1f", item.rating),
                            color = TeleFlixColors.RatingGold,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                if (item.genres.isNotEmpty()) {
                    Text(
                        item.genres.take(2).joinToString(" • "),
                        color = TeleFlixColors.TextSecondary,
                        fontSize = 13.sp,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onPlayClick,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Assistir", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onDetailClick,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(4.dp))
                    Text("Detalhes", color = Color.White)
                }
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        if (item.isFavorite) Icons.Default.Check else Icons.Default.Add,
                        contentDescription = "Minha Lista",
                        tint = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        color = TeleFlixColors.TextPrimary,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

@Composable
private fun PosterCard(
    item: CatalogTitleEntity,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(120.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(TeleFlixColors.SurfaceElevated),
        ) {
            AsyncImage(
                model = item.displayPoster,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (item.rating != null && item.rating > 0.0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(Color(0xCC0B0B0F), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        String.format(Locale.ROOT, "%.1f", item.rating),
                        color = TeleFlixColors.RatingGold,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = item.title,
            color = TeleFlixColors.TextPrimary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ContinueWatchingCard(
    item: ContinueWatchingItem,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(210.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(TeleFlixColors.SurfaceElevated),
        ) {
            AsyncImage(
                model = item.source.episodeStillUrl ?: item.title.displayBackdrop,
                contentDescription = item.title.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(40.dp)
                    .background(Color(0x99000000), RoundedCornerShape(50)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
            }
            LinearProgressIndicator(
                progress = { item.progressFraction },
                color = TeleFlixColors.PrimaryRed,
                trackColor = Color(0x66FFFFFF),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        val subtitle = when {
            item.title.mediaType == "COURSE" -> item.source.episodeName ?: item.title.title
            item.source.episodeNumber != null -> "${item.title.title} • T${item.source.seasonNumber ?: 1}E${item.source.episodeNumber}"
            else -> item.title.title
        }
        Text(
            text = subtitle,
            color = TeleFlixColors.TextPrimary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptyCatalogView(
    title: String,
    subtitle: String,
    buttonText: String,
    onOpenChannels: () -> Unit,
    onOpenCast: () -> Unit,
    onContactClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp)
            .padding(top = 120.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = title,
            color = TeleFlixColors.TextPrimary,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = subtitle,
            color = TeleFlixColors.TextSecondary,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onOpenChannels,
            colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
        ) {
            Text(buttonText, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onOpenCast) {
            Icon(Icons.Default.Cast, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text("Testar TVs na rede", color = Color.White)
        }
        Spacer(Modifier.height(24.dp))
        ContactFooter(onClick = onContactClick)
    }
}

@Composable
private fun ContactFooter(onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(TeleFlixColors.Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Default.Send,
                contentDescription = null,
                tint = TeleFlixColors.PrimaryRed,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "Contato no Telegram: @Thiago_Dearo",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            text = "Toque para chamar no Telegram",
            color = TeleFlixColors.TextMuted,
            fontSize = 11.sp,
        )
    }
}
