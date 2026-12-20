package com.teleflix.app.ui.screens.cast

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Web
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.teleflix.app.cast.ActiveCastProtocol
import com.teleflix.app.cast.CastCoordinator
import com.teleflix.app.data.local.MediaSourceEntity
import com.teleflix.app.ui.theme.TeleFlixColors
import com.teleflix.core.domain.dlna.AvTransportSoapBuilder
import kotlinx.coroutines.launch

data class CastMediaRequest(
    val source: MediaSourceEntity? = null,
    val directStreamUrl: String? = null,
    val directMimeType: String = "application/x-mpegURL",
    val displayTitle: String,
    val posterUrl: String?,
    val startPositionMs: Long = 0L,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastPickerSheet(
    castCoordinator: CastCoordinator,
    mediaRequest: CastMediaRequest?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dlnaDevices by castCoordinator.dlnaDevices.collectAsState()
    val isScanning by castCoordinator.isScanningDlna.collectAsState()
    val castRoutes by castCoordinator.googleCastRoutes.collectAsState()
    val activeCast by castCoordinator.activeCast.collectAsState()
    val browserUrl = castCoordinator.getLocalServerUrl()
    val wifiIp = castCoordinator.getLocalWifiIp()

    var manualIp by remember { mutableStateOf("") }
    var isProbingIp by remember { mutableStateOf(false) }
    var manualIpError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        castCoordinator.scanForDevices()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = TeleFlixColors.Surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Transmitir para a TV",
                    color = TeleFlixColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(onClick = { castCoordinator.scanForDevices() }) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = TeleFlixColors.PrimaryRed,
                        )
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Buscar TVs", tint = Color.White)
                    }
                }
            }

            if (activeCast.protocol != ActiveCastProtocol.NONE) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = TeleFlixColors.SurfaceElevated),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Transmitindo em ${activeCast.deviceName}",
                            color = TeleFlixColors.PrimaryRed,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = activeCast.mediaTitle,
                            color = TeleFlixColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        if (activeCast.durationSec > 0L) {
                            Slider(
                                value = activeCast.positionSec.toFloat().coerceIn(0f, activeCast.durationSec.toFloat()),
                                onValueChange = { castCoordinator.seekTo(it.toLong()) },
                                valueRange = 0f..activeCast.durationSec.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = TeleFlixColors.PrimaryRed,
                                    activeTrackColor = TeleFlixColors.PrimaryRed,
                                ),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    AvTransportSoapBuilder.formatTime(activeCast.positionSec),
                                    color = TeleFlixColors.TextSecondary,
                                    fontSize = 11.sp,
                                )
                                Text(
                                    AvTransportSoapBuilder.formatTime(activeCast.durationSec),
                                    color = TeleFlixColors.TextSecondary,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            IconButton(onClick = { castCoordinator.togglePlayPause() }) {
                                Icon(
                                    if (activeCast.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "Play/Pause",
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                            IconButton(onClick = { castCoordinator.stopAll() }) {
                                Icon(
                                    Icons.Default.Stop,
                                    contentDescription = "Parar",
                                    tint = TeleFlixColors.PrimaryRed,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (activeCast.errorMessage != null) {
                Text(
                    text = activeCast.errorMessage!!,
                    color = Color(0xFFFF6B6B),
                    fontSize = 13.sp,
                )
            }

            Text(
                text = "TVs Samsung, LG e DLNA",
                color = TeleFlixColors.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )

            Text(
                text = if (wifiIp != null) {
                    "Wi-Fi do celular: $wifiIp"
                } else {
                    "Wi-Fi não detectado — conecte o celular ao mesmo Wi-Fi da TV."
                },
                color = TeleFlixColors.TextMuted,
                fontSize = 11.sp,
            )

            if (dlnaDevices.isEmpty()) {
                Text(
                    text = if (isScanning) {
                        "Procurando Smart TVs Samsung, LG e DLNA na rede Wi-Fi..."
                    } else {
                        "Nenhuma TV DLNA encontrada automaticamente. Você também pode digitar o IP da TV abaixo."
                    },
                    color = TeleFlixColors.TextMuted,
                    fontSize = 13.sp,
                )
            } else {
                dlnaDevices.forEach { device ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TeleFlixColors.SurfaceElevated, RoundedCornerShape(10.dp))
                            .clickable {
                                if (mediaRequest?.source != null) {
                                    castCoordinator.castToDlna(
                                        device = device,
                                        source = mediaRequest.source,
                                        displayTitle = mediaRequest.displayTitle,
                                        posterUrl = mediaRequest.posterUrl,
                                        startPositionSec = mediaRequest.startPositionMs / 1000L,
                                    )
                                    Toast.makeText(context, "Enviando para ${device.friendlyName}...", Toast.LENGTH_SHORT).show()
                                } else if (!mediaRequest?.directStreamUrl.isNullOrBlank()) {
                                    castCoordinator.castDirectUrlToDlna(
                                        device = device,
                                        streamUrl = mediaRequest!!.directStreamUrl!!,
                                        displayTitle = mediaRequest.displayTitle,
                                        mimeType = mediaRequest.directMimeType,
                                        posterUrl = mediaRequest.posterUrl,
                                    )
                                    Toast.makeText(context, "Enviando canal ao vivo para ${device.friendlyName}...", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Abra um filme, episódio ou canal ao vivo para transmitir.", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Default.Tv, contentDescription = null, tint = Color.White)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(device.friendlyName, color = Color.White, fontWeight = FontWeight.Medium)
                            val sub = listOf(device.manufacturer, device.modelName)
                                .filter { it.isNotBlank() }
                                .joinToString(" • ")
                                .ifBlank { "Receptor DLNA" }
                            Text(sub, color = TeleFlixColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = manualIp,
                    onValueChange = {
                        manualIp = it
                        manualIpError = null
                    },
                    placeholder = { Text("IP da TV (ex: 192.168.0.15)", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        scope.launch {
                            isProbingIp = true
                            manualIpError = null
                            castCoordinator.addDlnaDeviceByIp(manualIp)
                                .onSuccess { found ->
                                    manualIp = ""
                                    Toast.makeText(context, "TV encontrada: ${found.friendlyName}", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { err ->
                                    manualIpError = err.message
                                }
                            isProbingIp = false
                        }
                    },
                    enabled = !isProbingIp && manualIp.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    if (isProbingIp) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                    } else {
                        Text("Buscar IP", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (manualIpError != null) {
                Text(manualIpError!!, color = Color(0xFFFF6B6B), fontSize = 12.sp)
            }

            HorizontalDivider(color = TeleFlixColors.Divider)

            Text(
                text = "Chromecast e Android TV",
                color = TeleFlixColors.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )

            if (castRoutes.isEmpty()) {
                Text(
                    text = "Nenhum dispositivo Google Cast detectado no momento.",
                    color = TeleFlixColors.TextMuted,
                    fontSize = 13.sp,
                )
            } else {
                castRoutes.forEach { route ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TeleFlixColors.SurfaceElevated, RoundedCornerShape(10.dp))
                            .clickable {
                                if (mediaRequest?.source != null) {
                                    castCoordinator.castToGoogleCast(
                                        route = route,
                                        source = mediaRequest.source,
                                        displayTitle = mediaRequest.displayTitle,
                                        posterUrl = mediaRequest.posterUrl,
                                        startPositionMs = mediaRequest.startPositionMs,
                                    )
                                } else if (!mediaRequest?.directStreamUrl.isNullOrBlank()) {
                                    castCoordinator.castDirectUrlToGoogleCast(
                                        route = route,
                                        streamUrl = mediaRequest!!.directStreamUrl!!,
                                        displayTitle = mediaRequest.displayTitle,
                                        mimeType = mediaRequest.directMimeType,
                                        posterUrl = mediaRequest.posterUrl,
                                    )
                                } else {
                                    Toast.makeText(context, "Abra um filme, episódio ou canal ao vivo para transmitir.", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Default.Cast, contentDescription = null, tint = Color.White)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(route.name, color = Color.White, fontWeight = FontWeight.Medium)
                            Text(route.description, color = TeleFlixColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }

            HorizontalDivider(color = TeleFlixColors.Divider)

            Text(
                text = "Fire TV Stick (Silk Browser) / Navegador da TV",
                color = TeleFlixColors.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Card(
                colors = CardDefaults.cardColors(containerColor = TeleFlixColors.SurfaceElevated),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Web, contentDescription = null, tint = TeleFlixColors.PrimaryRed)
                            Text(browserUrl, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                        IconButton(onClick = {
                            if (mediaRequest?.source != null) {
                                castCoordinator.castToWebReceiver(
                                    source = mediaRequest.source,
                                    displayTitle = mediaRequest.displayTitle,
                                    posterUrl = mediaRequest.posterUrl,
                                    startPositionSec = mediaRequest.startPositionMs / 1000L,
                                )
                            } else if (!mediaRequest?.directStreamUrl.isNullOrBlank()) {
                                castCoordinator.castDirectUrlToWebReceiver(
                                    streamUrl = mediaRequest!!.directStreamUrl!!,
                                    displayTitle = mediaRequest.displayTitle,
                                )
                            }
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Dearo Streamings URL", browserUrl))
                            Toast.makeText(context, "Endereço copiado!", Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copiar", tint = Color.White)
                        }
                    }
                    if (mediaRequest != null) {
                        Button(
                            onClick = {
                                if (mediaRequest.source != null) {
                                    castCoordinator.castToWebReceiver(
                                        source = mediaRequest.source,
                                        displayTitle = mediaRequest.displayTitle,
                                        posterUrl = mediaRequest.posterUrl,
                                        startPositionSec = mediaRequest.startPositionMs / 1000L,
                                    )
                                } else if (!mediaRequest.directStreamUrl.isNullOrBlank()) {
                                    castCoordinator.castDirectUrlToWebReceiver(
                                        streamUrl = mediaRequest.directStreamUrl,
                                        displayTitle = mediaRequest.displayTitle,
                                    )
                                }
                                Toast.makeText(
                                    context,
                                    "Enviado! Abra $browserUrl no Silk Browser do Fire TV Stick.",
                                    Toast.LENGTH_LONG,
                                ).show()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Enviar para Fire TV Stick / Navegador", fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(
                        text = "O Fire TV Stick não tem Chromecast nem DLNA nativo. Abra o Silk Browser no endereço acima (salve nos favoritos!) — o vídeo inicia e troca automaticamente quando você enviar pelo celular. Se preferir DLNA na lista acima, instale AirScreen ou Kodi (UPnP) no Fire Stick.",
                        color = TeleFlixColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
