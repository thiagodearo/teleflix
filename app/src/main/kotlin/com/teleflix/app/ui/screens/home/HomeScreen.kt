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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.teleflix.app.data.local.CatalogTitleEntity
import com.teleflix.app.data.local.ContinueWatchingItem
import com.teleflix.app.ui.theme.TeleFlixColors
import kotlinx.coroutines.launch
import java.util.Locale

private enum class HomeFilter(val label: String) {
    ALL("Todos"),
    MOVIES("Filmes"),
    SERIES("Séries"),
    FAVORITES("Minha Lista"),
}

@Composable
fun HomeScreen(
    container: AppContainer,
    onOpenDetail: (String) -> Unit,
    onPlaySource: (String) -> Unit,
    onOpenChannels: () -> Unit,
    onOpenCast: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allTitles by container.catalogDao.observeAllTitles().collectAsState(initial = emptyList())
    val continueWatching by container.catalogDao.observeContinueWatching().collectAsState(initial = emptyList())
    val updateState by container.updateManager.state.collectAsState()
    var selectedFilter by remember { mutableStateOf(HomeFilter.ALL) }

    val openContactTelegram: () -> Unit = {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Thiago_Dearo")))
        }
    }

    val filteredTitles = remember(allTitles, selectedFilter) {
        when (selectedFilter) {
            HomeFilter.ALL -> allTitles
            HomeFilter.MOVIES -> allTitles.filter { it.mediaType == "MOVIE" }
            HomeFilter.SERIES -> allTitles.filter { it.mediaType == "SERIES" }
            HomeFilter.FAVORITES -> allTitles.filter { it.isFavorite }
        }
    }

    val heroItem = remember(filteredTitles) {
        filteredTitles.firstOrNull { !it.backdropUrl.isNullOrBlank() } ?: filteredTitles.firstOrNull()
    }

    val genreSections = remember(filteredTitles) {
        val map = linkedMapOf<String, MutableList<CatalogTitleEntity>>()
        for (item in filteredTitles) {
            val genres = item.genres.ifEmpty { listOf("Do Telegram") }
            for (g in genres.take(2)) {
                map.getOrPut(g) { mutableListOf() }.add(item)
            }
        }
        map.entries.filter { it.value.size >= 2 }.take(8)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TeleFlixColors.Background),
    ) {
        if (allTitles.isEmpty()) {
            EmptyCatalogView(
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
                    item { Spacer(Modifier.height(110.dp)) }
                }

                if (continueWatching.isNotEmpty() && selectedFilter == HomeFilter.ALL) {
                    item(key = "continue") {
                        SectionHeader("Continuar assistindo")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(continueWatching, key = { it.progress.sourceId }) { entry ->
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
                        items(filteredTitles.take(20), key = { it.id }) { title ->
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

        // Translucent top overlay bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xE60B0B0F), Color(0x800B0B0F), Color.Transparent),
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
            if (allTitles.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(HomeFilter.entries) { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(filter.label, fontSize = 12.sp) },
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
            .height(470.dp)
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
                            Color(0x550B0B0F),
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
        val subtitle = if (item.source.episodeNumber != null) {
            "${item.title.title} • T${item.source.seasonNumber ?: 1}E${item.source.episodeNumber}"
        } else {
            item.title.title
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
    onOpenChannels: () -> Unit,
    onOpenCast: () -> Unit,
    onContactClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Seu catálogo está vazio",
            color = TeleFlixColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Vá em Canais, ative os canais de filmes e séries do seu Telegram e toque em Sincronizar Agora.",
            color = TeleFlixColors.TextSecondary,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onOpenChannels,
            colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
        ) {
            Text("Escolher canais do Telegram", fontWeight = FontWeight.Bold)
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
