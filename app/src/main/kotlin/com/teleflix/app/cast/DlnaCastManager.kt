package com.teleflix.app.cast

import android.content.Context
import android.net.wifi.WifiManager
import com.teleflix.core.domain.dlna.AvTransportSoapBuilder
import com.teleflix.core.domain.dlna.DlnaDevice
import com.teleflix.core.domain.dlna.SsdpProtocol
import com.teleflix.core.domain.dlna.UpnpDeviceXmlParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap

class DlnaCastManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _devices = MutableStateFlow<List<DlnaDevice>>(emptyList())
    val devices: StateFlow<List<DlnaDevice>> = _devices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private var activeDevice: DlnaDevice? = null
    private var pollJob: Job? = null
    private var scanJob: Job? = null

    fun startDiscovery(onError: ((String) -> Unit)? = null) {
        scanJob?.cancel()
        scanJob = scope.launch {
            _isScanning.value = true
            val foundMap = ConcurrentHashMap<String, DlnaDevice>()
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val multicastLock = wifiManager?.createMulticastLock("TeleFlix:SsdpDiscovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }

            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 1200
                    val group = InetAddress.getByName(SsdpProtocol.MULTICAST_ADDRESS)

                    listOf(SsdpProtocol.ST_MEDIA_RENDERER, SsdpProtocol.ST_AV_TRANSPORT).forEach { target ->
                        val payload = SsdpProtocol.buildMSearchRequest(searchTarget = target, mxSeconds = 3)
                            .toByteArray(Charsets.UTF_8)
                        val packet = DatagramPacket(payload, payload.size, group, SsdpProtocol.MULTICAST_PORT)
                        repeat(2) {
                            runCatching { socket.send(packet) }
                        }
                    }

                    val visitedLocations = mutableSetOf<String>()
                    val buf = ByteArray(4096)
                    val endTime = System.currentTimeMillis() + 5_000L

                    while (isActive && System.currentTimeMillis() < endTime) {
                        val responsePacket = DatagramPacket(buf, buf.size)
                        try {
                            socket.receive(responsePacket)
                            val raw = String(responsePacket.data, 0, responsePacket.length, Charsets.UTF_8)
                            val parsed = SsdpProtocol.parseResponse(raw) ?: continue
                            if (visitedLocations.add(parsed.locationUrl)) {
                                launch {
                                    val device = fetchAndParseDeviceXml(parsed.locationUrl)
                                    if (device != null) {
                                        foundMap[device.udn] = device
                                        _devices.value = foundMap.values.sortedBy { it.friendlyName.lowercase() }
                                    }
                                }
                            }
                        } catch (_: SocketTimeoutException) {
                            // continue loop until endTime
                        }
                    }
                }
            } catch (e: Exception) {
                onError?.invoke(e.message ?: "Erro na busca DLNA")
            } finally {
                runCatching { if (multicastLock?.isHeld == true) multicastLock.release() }
                _isScanning.value = false
            }
        }
    }

    suspend fun castMedia(
        device: DlnaDevice,
        title: String,
        streamUrl: String,
        mimeType: String,
        durationSec: Long,
        fileSizeBytes: Long,
        posterUrl: String?,
        subtitleUrl: String?,
        startPositionSec: Long,
        onStateUpdate: (positionSec: Long, durationSec: Long, isPlaying: Boolean) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val didl = AvTransportSoapBuilder.buildDidlLite(
                title = title,
                streamUrl = streamUrl,
                mimeType = mimeType,
                durationSec = durationSec,
                fileSizeBytes = fileSizeBytes,
                subtitleUrl = subtitleUrl,
                posterUrl = posterUrl,
            )
            val setUriBody = AvTransportSoapBuilder.buildSetAvTransportUri(streamUrl, didl)
            sendSoap(device.avTransportControlUrl, "SetAVTransportURI", setUriBody).getOrThrow()

            val playBody = AvTransportSoapBuilder.buildPlay()
            sendSoap(device.avTransportControlUrl, "Play", playBody).getOrThrow()

            if (startPositionSec > 5L) {
                delay(1200)
                runCatching {
                    sendSoap(device.avTransportControlUrl, "Seek", AvTransportSoapBuilder.buildSeek(startPositionSec))
                }
            }

            activeDevice = device
            startPositionPolling(device, onStateUpdate)
        }
    }

    suspend fun play(): Result<Unit> {
        val device = activeDevice ?: return Result.failure(IllegalStateException("Nenhuma TV DLNA conectada"))
        return sendSoap(device.avTransportControlUrl, "Play", AvTransportSoapBuilder.buildPlay()).map { }
    }

    suspend fun pause(): Result<Unit> {
        val device = activeDevice ?: return Result.failure(IllegalStateException("Nenhuma TV DLNA conectada"))
        return sendSoap(device.avTransportControlUrl, "Pause", AvTransportSoapBuilder.buildPause()).map { }
    }

    suspend fun seekTo(positionSec: Long): Result<Unit> {
        val device = activeDevice ?: return Result.failure(IllegalStateException("Nenhuma TV DLNA conectada"))
        return sendSoap(device.avTransportControlUrl, "Seek", AvTransportSoapBuilder.buildSeek(positionSec)).map { }
    }

    suspend fun stop() {
        pollJob?.cancel()
        pollJob = null
        val device = activeDevice
        activeDevice = null
        if (device != null) {
            runCatching {
                sendSoap(device.avTransportControlUrl, "Stop", AvTransportSoapBuilder.buildStop())
            }
        }
    }

    private fun startPositionPolling(
        device: DlnaDevice,
        onStateUpdate: (positionSec: Long, durationSec: Long, isPlaying: Boolean) -> Unit,
    ) {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive && activeDevice?.udn == device.udn) {
                val posXml = sendSoap(
                    device.avTransportControlUrl,
                    "GetPositionInfo",
                    AvTransportSoapBuilder.buildGetPositionInfo(),
                ).getOrNull()
                val stateXml = sendSoap(
                    device.avTransportControlUrl,
                    "GetTransportInfo",
                    AvTransportSoapBuilder.buildGetTransportInfo(),
                ).getOrNull()

                val pos = posXml?.let { AvTransportSoapBuilder.parsePositionInfo(it) }
                val state = stateXml?.let { AvTransportSoapBuilder.parseTransportState(it) }.orEmpty()
                if (pos != null) {
                    onStateUpdate(pos.second, pos.first, state.equals("PLAYING", ignoreCase = true))
                }
                delay(2000)
            }
        }
    }

    private suspend fun fetchAndParseDeviceXml(locationUrl: String): DlnaDevice? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(locationUrl).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val xml = resp.body.string()
                UpnpDeviceXmlParser.parse(xml, locationUrl)
            }
        }.getOrNull()
    }

    private suspend fun sendSoap(
        controlUrl: String,
        action: String,
        soapXml: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val mediaType = "text/xml; charset=\"utf-8\"".toMediaType()
            val req = Request.Builder()
                .url(controlUrl)
                .header("SOAPACTION", AvTransportSoapBuilder.soapActionHeader(action))
                .post(soapXml.toRequestBody(mediaType))
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body.string()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("DLNA $action falhou (${resp.code})")
                }
                body
            }
        }
    }
}
