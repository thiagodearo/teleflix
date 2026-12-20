package com.teleflix.app.ui.screens.channels

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teleflix.app.AppContainer
import com.teleflix.app.data.local.ChannelEntity
import com.teleflix.app.ui.theme.TeleFlixColors
import kotlinx.coroutines.launch

@Composable
fun ChannelsScreen(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val channels by container.channelDao.observeAll().collectAsState(initial = emptyList())
    val blockedChannels by container.channelDao.observeBlocked().collectAsState(initial = emptyList())
    val syncStatus by container.syncRepository.syncStatus.collectAsState()
    var isRefreshingList by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showBlockedSection by remember { mutableStateOf(false) }
    var channelToBlock by remember { mutableStateOf<ChannelEntity?>(null) }

    val enabledCount = remember(channels) { channels.count { it.enabled } }
    val filteredChannels = remember(channels, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) channels
        else channels.filter { it.title.contains(q, ignoreCase = true) }
    }

    LaunchedEffect(Unit) {
        if (channels.isEmpty() && blockedChannels.isEmpty()) {
            isRefreshingList = true
            container.syncRepository.refreshChannelList()
            isRefreshingList = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TeleFlixColors.Background)
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Canais do Telegram",
                color = TeleFlixColors.TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            IconButton(
                onClick = {
                    scope.launch {
                        isRefreshingList = true
                        container.syncRepository.refreshChannelList()
                            .onSuccess { count ->
                                Toast.makeText(context, "$count canais/grupos carregados.", Toast.LENGTH_SHORT).show()
                            }
                            .onFailure {
                                Toast.makeText(context, "Erro: ${it.message}", Toast.LENGTH_SHORT).show()
                            }
                        isRefreshingList = false
                    }
                },
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Atualizar lista", tint = Color.White)
            }
        }
        Text(
            text = "Ative os canais ou toque no ícone 🔄 em um grupo específico para sincronizar só ele na hora.",
            color = TeleFlixColors.TextSecondary,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { container.syncRepository.startSyncEnabledChannels() },
                enabled = !syncStatus.isSyncing,
                colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Icon(Icons.Default.Sync, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (syncStatus.isSyncing) "Sincronizando..." else "Sincronizar Ativos ($enabledCount)",
                    fontWeight = FontWeight.Bold,
                )
            }
            if (syncStatus.isSyncing) {
                OutlinedButton(
                    onClick = { container.syncRepository.cancelSync() },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(48.dp),
                ) {
                    Text("Parar", color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold)
                }
            }
        }

        if (isRefreshingList) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = TeleFlixColors.PrimaryRed)
        }

        if (syncStatus.isSyncing) {
            Spacer(Modifier.height(10.dp))
            val progress = if (syncStatus.totalChannels > 0) {
                syncStatus.processedChannels.toFloat() / syncStatus.totalChannels.toFloat()
            } else {
                0f
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
                color = TeleFlixColors.PrimaryRed,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Lendo (${syncStatus.processedChannels + 1}/${syncStatus.totalChannels}): ${syncStatus.currentChannelTitle} • ${syncStatus.videosIndexed} itens",
                color = TeleFlixColors.TextSecondary,
                fontSize = 12.sp,
            )
        } else if (syncStatus.errorMessage != null) {
            Spacer(Modifier.height(8.dp))
            Text(syncStatus.errorMessage!!, color = Color(0xFFFF6B6B), fontSize = 12.sp)
        } else if (syncStatus.videosIndexed > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Última sincronização: ${syncStatus.videosIndexed} itens processados.",
                color = TeleFlixColors.SuccessGreen,
                fontSize = 12.sp,
            )
        }

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Filtrar canais ou grupos...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Limpar")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "$enabledCount ativo(s) • ${filteredChannels.size} de ${channels.size} canais" +
                if (blockedChannels.isNotEmpty()) " • ${blockedChannels.size} bloqueado(s)" else "",
            color = TeleFlixColors.TextMuted,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(10.dp))

        LazyColumn(
            contentPadding = PaddingValues(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(filteredChannels, key = { it.chatId }) { channel ->
                val isThisChannelSyncing = syncStatus.isSyncing && syncStatus.syncingChatId == channel.chatId
                Card(
                    colors = CardDefaults.cardColors(containerColor = TeleFlixColors.Surface),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = channel.title,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                )
                                val tags = buildList {
                                    if (channel.isForum) add("Com tópicos")
                                    when {
                                        isThisChannelSyncing -> add("Sincronizando agora...")
                                        channel.videoCount > 0 -> add("${channel.videoCount} itens")
                                        channel.lastSyncedAt > 0L -> add("Sincronizado • 0 arquivos diretos")
                                        else -> add("Ainda não sincronizado")
                                    }
                                }
                                Text(
                                    text = tags.joinToString(" • "),
                                    color = if (isThisChannelSyncing) TeleFlixColors.PrimaryRed else TeleFlixColors.TextSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    enabled = !syncStatus.isSyncing,
                                    onClick = {
                                        container.syncRepository.startSyncSingleChannel(channel.chatId)
                                        Toast.makeText(context, "Sincronizando ${channel.title}...", Toast.LENGTH_SHORT).show()
                                    },
                                ) {
                                    if (isThisChannelSyncing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = TeleFlixColors.PrimaryRed,
                                        )
                                    } else {
                                        Icon(
                                            Icons.Default.Sync,
                                            contentDescription = "Sincronizar só este grupo",
                                            tint = if (syncStatus.isSyncing) TeleFlixColors.TextMuted else Color.White,
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { channelToBlock = channel },
                                ) {
                                    Icon(
                                        Icons.Default.Block,
                                        contentDescription = "Bloquear grupo",
                                        tint = TeleFlixColors.TextMuted,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Switch(
                                    checked = channel.enabled,
                                    onCheckedChange = { checked ->
                                        scope.launch { container.channelDao.setEnabled(channel.chatId, checked) }
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedTrackColor = TeleFlixColors.PrimaryRed,
                                        checkedThumbColor = Color.White,
                                    ),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                "MOVIES_SERIES" to "Filmes/Séries",
                                "COURSES" to "Cursos",
                                "LIBRARY" to "Biblioteca",
                            ).forEach { (catKey, catLabel) ->
                                FilterChip(
                                    selected = channel.category == catKey,
                                    onClick = {
                                        scope.launch { container.channelDao.setCategory(channel.chatId, catKey) }
                                    },
                                    label = { Text(catLabel, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = TeleFlixColors.PrimaryRed.copy(alpha = 0.28f),
                                        selectedLabelColor = Color.White,
                                        containerColor = TeleFlixColors.SurfaceElevated,
                                        labelColor = TeleFlixColors.TextSecondary,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            if (blockedChannels.isNotEmpty()) {
                item(key = "blocked_header") {
                    Spacer(Modifier.height(6.dp))
                    Card(
                        colors = CardDefaults.cardColors(containerColor = TeleFlixColors.SurfaceElevated),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showBlockedSection = !showBlockedSection },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Default.Block, contentDescription = null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(18.dp))
                                Text(
                                    text = "Grupos bloqueados (${blockedChannels.size})",
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                )
                            }
                            Icon(
                                if (showBlockedSection) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = Color.White,
                            )
                        }
                    }
                }

                if (showBlockedSection) {
                    items(blockedChannels, key = { "blocked_${it.chatId}" }) { blocked ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = TeleFlixColors.Surface),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = blocked.title,
                                    color = TeleFlixColors.TextSecondary,
                                    fontSize = 13.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            container.syncRepository.unblockChannel(blocked.chatId)
                                            Toast.makeText(context, "Grupo desbloqueado!", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                ) {
                                    Text("Desbloquear", color = TeleFlixColors.PrimaryRed, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val pendingBlock = channelToBlock
    if (pendingBlock != null) {
        AlertDialog(
            onDismissRequest = { channelToBlock = null },
            containerColor = TeleFlixColors.Surface,
            title = { Text("Bloquear grupo?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "\"${pendingBlock.title}\" será desativado, todos os vídeos/PDFs dele serão removidos do catálogo do app e ele ficará em \"Grupos bloqueados\" (nada é apagado do seu Telegram).",
                    color = TeleFlixColors.TextSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = pendingBlock.chatId
                        channelToBlock = null
                        scope.launch {
                            container.syncRepository.blockAndPurgeChannel(id)
                            Toast.makeText(context, "Grupo bloqueado e removido do catálogo.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                ) {
                    Text("Bloquear")
                }
            },
            dismissButton = {
                TextButton(onClick = { channelToBlock = null }) {
                    Text("Cancelar", color = TeleFlixColors.TextSecondary)
                }
            },
        )
    }
}
