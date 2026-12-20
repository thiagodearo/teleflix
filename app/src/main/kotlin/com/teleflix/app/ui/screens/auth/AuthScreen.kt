package com.teleflix.app.ui.screens.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teleflix.app.AppContainer
import com.teleflix.app.data.telegram.TelegramAuthUiState
import com.teleflix.app.ui.theme.TeleFlixColors
import kotlinx.coroutines.launch

@Composable
fun AuthScreen(
    container: AppContainer,
    onAuthenticated: () -> Unit,
    onEditKeys: () -> Unit,
) {
    val authState by container.telegramClient.authState.collectAsState()
    val scope = rememberCoroutineScope()

    var phone by remember { mutableStateOf("+55") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    LaunchedEffect(authState) {
        if (authState is TelegramAuthUiState.Ready) {
            onAuthenticated()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TeleFlixColors.Background)
            .statusBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "DEARO STREAMINGS",
            color = TeleFlixColors.PrimaryRed,
            fontSize = 26.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 2.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Conecte sua conta do Telegram",
            color = TeleFlixColors.TextPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(24.dp))

        when (val state = authState) {
            is TelegramAuthUiState.Uninitialized,
            is TelegramAuthUiState.Initializing,
            -> {
                CircularProgressIndicator(color = TeleFlixColors.PrimaryRed)
                Spacer(Modifier.height(12.dp))
                Text("Iniciando Telegram...", color = TeleFlixColors.TextSecondary)
            }

            is TelegramAuthUiState.NeedsCredentials -> {
                Text(
                    "As chaves do Telegram ainda não foram configuradas.",
                    color = TeleFlixColors.TextSecondary,
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onEditKeys,
                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                ) {
                    Text("Configurar chaves")
                }
            }

            is TelegramAuthUiState.WaitPhoneNumber -> {
                Text(
                    "Digite seu telefone com código do país (ex: +5511999999999).",
                    color = TeleFlixColors.TextSecondary,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Número de telefone") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        scope.launch {
                            isBusy = true
                            localError = null
                            container.telegramClient.sendPhoneNumber(phone)
                                .onFailure { localError = it.message }
                            isBusy = false
                        }
                    },
                    enabled = !isBusy && phone.length >= 8,
                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    if (isBusy) CircularProgressIndicator(color = Color.White) else Text("Enviar código")
                }
            }

            is TelegramAuthUiState.WaitCode -> {
                Text(
                    "Digite o código de verificação enviado pelo aplicativo do Telegram.",
                    color = TeleFlixColors.TextSecondary,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Código do Telegram") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        scope.launch {
                            isBusy = true
                            localError = null
                            container.telegramClient.sendAuthCode(code)
                                .onFailure { localError = it.message }
                            isBusy = false
                        }
                    },
                    enabled = !isBusy && code.length >= 4,
                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    if (isBusy) CircularProgressIndicator(color = Color.White) else Text("Confirmar código")
                }
            }

            is TelegramAuthUiState.WaitPassword -> {
                Text(
                    "Sua conta possui verificação em duas etapas." +
                        if (state.hint.isNotBlank()) " Dica: ${state.hint}" else "",
                    color = TeleFlixColors.TextSecondary,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Senha 2FA") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        scope.launch {
                            isBusy = true
                            localError = null
                            container.telegramClient.sendPassword(password)
                                .onFailure { localError = it.message }
                            isBusy = false
                        }
                    },
                    enabled = !isBusy && password.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    if (isBusy) CircularProgressIndicator(color = Color.White) else Text("Entrar")
                }
            }

            is TelegramAuthUiState.Error -> {
                Text(
                    state.message,
                    color = Color(0xFFFF6B6B),
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onEditKeys,
                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                ) {
                    Text("Revisar chaves da API")
                }
            }

            is TelegramAuthUiState.Ready -> {
                CircularProgressIndicator(color = TeleFlixColors.PrimaryRed)
            }
        }

        if (localError != null) {
            Spacer(Modifier.height(12.dp))
            Text(localError!!, color = Color(0xFFFF6B6B), fontSize = 13.sp)
        }

        Spacer(Modifier.height(20.dp))
        TextButton(onClick = onEditKeys) {
            Text("Alterar api_id / api_hash", color = TeleFlixColors.TextSecondary)
        }
    }
}
