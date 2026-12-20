package com.teleflix.app.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teleflix.app.AppContainer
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

    LaunchedEffect(Unit) {
        val s = container.settingsRepository.getSettings()
        apiIdText = if (s.telegramApiId > 0) s.telegramApiId.toString() else ""
        apiHashText = s.telegramApiHash
        tmdbKeyText = s.tmdbApiKey
        tmdbLang = s.tmdbLanguage
        maxCacheMb = s.maxCacheMb.toFloat()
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
    }
}
