package com.teleflix.app.ui.screens.setup

import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teleflix.app.AppContainer
import com.teleflix.app.ui.theme.TeleFlixColors
import kotlinx.coroutines.launch

@Composable
fun SetupScreen(
    container: AppContainer,
    onCompleted: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var apiIdText by remember { mutableStateOf("") }
    var apiHashText by remember { mutableStateOf("") }
    var tmdbKeyText by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TeleFlixColors.Background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "DEARO STREAMINGS",
            color = TeleFlixColors.PrimaryRed,
            fontSize = 26.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 2.sp,
        )
        Text(
            text = "Configuração inicial gratuita",
            color = TeleFlixColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "O Dearo Streamings roda 100% no seu celular, sem servidores externos. " +
                "Informe suas próprias chaves gratuitas do Telegram (obrigatório) e do TMDB (opcional, para capas e sinopses HD).",
            color = TeleFlixColors.TextSecondary,
            fontSize = 14.sp,
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = TeleFlixColors.Surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "1. API do Telegram (obrigatório)",
                        color = TeleFlixColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                    )
                }
                Text(
                    text = "Acesse my.telegram.org, faça login, entre em \"API development tools\" e copie seu api_id e api_hash.",
                    color = TeleFlixColors.TextSecondary,
                    fontSize = 13.sp,
                )
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://my.telegram.org")))
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text("Abrir my.telegram.org")
                }

                OutlinedTextField(
                    value = apiIdText,
                    onValueChange = { apiIdText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Telegram api_id (números)") },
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
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = TeleFlixColors.Surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "2. API do TMDB (opcional)",
                    color = TeleFlixColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                )
                Text(
                    text = "Deixa o catálogo com capas HD, banners, notas e sinopses em português. Se deixar em branco, o app usa as fotos e legendas dos canais.",
                    color = TeleFlixColors.TextSecondary,
                    fontSize = 13.sp,
                )
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.themoviedb.org/settings/api")),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text("Pegar chave gratuita no TMDB")
                }
                OutlinedTextField(
                    value = tmdbKeyText,
                    onValueChange = { tmdbKeyText = it.trim() },
                    label = { Text("TMDB API Key (v3) ou Token (v4)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (errorMsg != null) {
            Text(
                text = errorMsg!!,
                color = Color(0xFFFF6B6B),
                fontSize = 13.sp,
            )
        }

        Spacer(Modifier.height(4.dp))

        Button(
            onClick = {
                val apiId = apiIdText.toIntOrNull()
                if (apiId == null || apiId <= 0 || apiHashText.length < 10) {
                    errorMsg = "Informe um api_id válido e o api_hash completo do Telegram."
                    return@Button
                }
                errorMsg = null
                scope.launch {
                    container.settingsRepository.saveCredentials(
                        telegramApiId = apiId,
                        telegramApiHash = apiHashText,
                        tmdbApiKey = tmdbKeyText,
                        markOnboardingComplete = true,
                    )
                    container.telegramClient.initialize(apiId, apiHashText)
                    onCompleted()
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Text("Salvar e conectar ao Telegram", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}
