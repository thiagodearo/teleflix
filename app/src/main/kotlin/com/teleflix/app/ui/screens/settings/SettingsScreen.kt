package com.teleflix.app.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teleflix.app.AppContainer
import com.teleflix.app.BuildConfig
import com.teleflix.app.ui.theme.TeleFlixColors
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    container: AppContainer,
    onLoggedOut: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var apiIdText by remember { mutableStateOf("") }
    var apiHashText by remember { mutableStateOf("") }
    var tmdbKeyText by remember { mutableStateOf("") }
    var tmdbLang by remember { mutableStateOf("pt-BR") }
    var maxCacheMb by remember { mutableFloatStateOf(1024f) }
    var usedCacheMb by remember { mutableLongStateOf(0L) }
    var githubTokenText by remember { mutableStateOf("") }
    var autoCheckUpdates by remember { mutableStateOf(true) }
    var minDurationMin by remember { mutableIntStateOf(10) }
    var geminiKeyText by remember { mutableStateOf("") }
    val updateState by container.updateManager.state.collectAsState()

    LaunchedEffect(Unit) {
        val s = container.settingsRepository.getSettings()
        apiIdText = if (s.telegramApiId > 0) s.telegramApiId.toString() else ""
        apiHashText = s.telegramApiHash
        tmdbKeyText = s.tmdbApiKey
        tmdbLang = s.tmdbLanguage
        maxCacheMb = s.maxCacheMb.toFloat()
        githubTokenText = s.githubToken
        autoCheckUpdates = s.autoCheckUpdates
        minDurationMin = s.minMovieDurationMinutes
        geminiKeyText = s.geminiApiKey
        usedCacheMb = container.telegramClient.getVideoCacheSizeMb()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TeleFlixColors.Background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Ajustes",
            color = TeleFlixColors.TextPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = TeleFlixColors.Surface),
            shape = RoundedCornerShape(14.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Chaves de API", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                OutlinedTextField(
                    value = apiIdText,
                    onValueChange = { apiIdText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Telegram api_id") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiHashText,
                    onValueChange = { apiHashText = it.trim() },
                    label = { Text("Telegram api_hash") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tmdbKeyText,
                    onValueChange = { tmdbKeyText = it.trim() },
                    label = { Text("TMDB API Key (v3) ou Token (v4)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Idioma do TMDB", color = TeleFlixColors.TextSecondary, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("pt-BR", "en-US", "es-ES").forEach { lang ->
                        FilterChip(
                            selected = tmdbLang == lang,
                            onClick = { tmdbLang = lang },
                            label = { Text(lang) },
                        )
                    }
                }
                Button(
                    onClick = {
                        scope.launch {
                            val id = apiIdText.toIntOrNull() ?: 0
                            container.settingsRepository.saveCredentials(id, apiHashText, tmdbKeyText)
                            container.settingsRepository.setTmdbLanguage(tmdbLang)
                            if (id > 0 && apiHashText.isNotBlank()) {
                                container.telegramClient.initialize(id, apiHashText)
                            }
                            Toast.makeText(context, "Configurações salvas!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Salvar alterações", fontWeight = FontWeight.Bold)
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = TeleFlixColors.Surface),
            shape = RoundedCornerShape(14.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Filtro e Qualidade do Catálogo", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(
                    "Duração mínima em canais de Filmes/Séries (ignora reels, trailers e anúncios curtos; não afeta Cursos):",
                    color = TeleFlixColors.TextSecondary,
                    fontSize = 12.sp,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(0 to "Desligado", 5 to "5 min", 10 to "10 min", 20 to "20 min", 30 to "30 min")) { (mins, label) ->
                        FilterChip(
                            selected = minDurationMin == mins,
                            onClick = {
                                minDurationMin = mins
                                scope.launch { container.settingsRepository.setMinMovieDurationMinutes(mins) }
                            },
                            label = { Text(label, fontSize = 12.sp) },
                        )
                    }
                }
                OutlinedTextField(
                    value = geminiKeyText,
                    onValueChange = { geminiKeyText = it.trim() },
                    label = { Text("Gemini API Key (IA gratuita - opcional)") },
                    placeholder = { Text("AIza... (aistudio.google.com)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Opcional: se informada, a IA gratuita do Google Gemini ajuda a identificar filmes com legendas bagunçadas quando o TMDB não encontra.",
                    color = TeleFlixColors.TextMuted,
                    fontSize = 11.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Pegar chave IA", color = Color.White, fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                container.settingsRepository.setGeminiApiKey(geminiKeyText)
                                Toast.makeText(context, "Chave Gemini salva!", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Salvar IA", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                OutlinedButton(
                    onClick = {
                        container.syncRepository.startRebuildCatalog()
                        Toast.makeText(context, "Reconstruindo catálogo limpo em segundo plano...", Toast.LENGTH_LONG).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Reconstruir catálogo limpo agora", color = Color.White)
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = TeleFlixColors.Surface),
            shape = RoundedCornerShape(14.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Cache de vídeo local", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(
                    "Espaço usado atualmente: $usedCacheMb MB • Limite automático: ${maxCacheMb.toInt()} MB",
                    color = TeleFlixColors.TextSecondary,
                    fontSize = 13.sp,
                )
                Slider(
                    value = maxCacheMb,
                    onValueChange = { maxCacheMb = it },
                    onValueChangeFinished = {
                        scope.launch { container.settingsRepository.setMaxCacheMb(maxCacheMb.toInt()) }
                    },
                    valueRange = 256f..8192f,
                    colors = SliderDefaults.colors(
                        thumbColor = TeleFlixColors.PrimaryRed,
                        activeTrackColor = TeleFlixColors.PrimaryRed,
                    ),
                )
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            container.telegramClient.clearVideoCache(keepMaxMb = 0)
                            usedCacheMb = container.telegramClient.getVideoCacheSizeMb()
                            Toast.makeText(context, "Cache de vídeo limpo!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Limpar cache agora", color = Color.White)
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = TeleFlixColors.Surface),
            shape = RoundedCornerShape(14.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Atualizações automáticas (GitHub)", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(
                    "Versão atual: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE} • ${BuildConfig.GIT_COMMIT_SHA})",
                    color = TeleFlixColors.TextSecondary,
                    fontSize = 12.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Notificar novas versões",
                        color = TeleFlixColors.TextPrimary,
                        fontSize = 14.sp,
                    )
                    Switch(
                        checked = autoCheckUpdates,
                        onCheckedChange = { checked ->
                            autoCheckUpdates = checked
                            scope.launch { container.settingsRepository.setAutoCheckUpdates(checked) }
                        },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = TeleFlixColors.PrimaryRed,
                            checkedThumbColor = Color.White,
                        ),
                    )
                }
                OutlinedTextField(
                    value = githubTokenText,
                    onValueChange = { githubTokenText = it.trim() },
                    label = { Text("GitHub Token (opcional)") },
                    placeholder = { Text("Só necessário se o repositório for privado") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Em repositório público não precisa de Token — basta clicar em Verificar agora. Se o repositório for privado, informe um Token somente leitura (Contents: Read).",
                    color = TeleFlixColors.TextMuted,
                    fontSize = 11.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                container.settingsRepository.setGithubToken(githubTokenText)
                                Toast.makeText(context, "Token salvo!", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Salvar token", color = Color.White)
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                container.settingsRepository.setGithubToken(githubTokenText)
                                container.updateManager.checkForUpdates(notifyIfAvailable = true, userInitiated = true)
                            }
                        },
                        enabled = !updateState.isChecking && !updateState.isDownloading,
                        colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (updateState.isChecking) "Buscando..." else "Verificar agora", fontWeight = FontWeight.Bold)
                    }
                }

                if (updateState.isDownloading) {
                    LinearProgressIndicator(
                        progress = { updateState.downloadProgress },
                        modifier = Modifier.fillMaxWidth(),
                        color = TeleFlixColors.PrimaryRed,
                    )
                }

                if (!updateState.statusMessage.isNullOrBlank()) {
                    Text(
                        text = updateState.statusMessage!!,
                        color = if (updateState.availableUpdate != null) TeleFlixColors.SuccessGreen else TeleFlixColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                }

                val foundUpdate = updateState.availableUpdate
                if (foundUpdate != null) {
                    Button(
                        onClick = {
                            scope.launch { container.updateManager.downloadAndInstall(foundUpdate) }
                        },
                        enabled = !updateState.isDownloading,
                        colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (updateState.isDownloading) {
                                "Baixando ${(updateState.downloadProgress * 100).toInt()}%..."
                            } else {
                                "Baixar e instalar ${foundUpdate.versionName}"
                            },
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = TeleFlixColors.Surface),
            shape = RoundedCornerShape(14.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Conta do Telegram", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            container.castCoordinator.stopAll()
                            container.telegramClient.logOut()
                            onLoggedOut()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Desconectar conta", color = Color(0xFFFF6B6B))
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = TeleFlixColors.Surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Thiago_Dearo")))
                    }
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Default.Send, contentDescription = null, tint = TeleFlixColors.PrimaryRed)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Contato no Telegram: @Thiago_Dearo",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                    )
                    Text(
                        "Toque aqui para abrir o chat no Telegram",
                        color = TeleFlixColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}
