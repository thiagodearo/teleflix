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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class DlnaCastManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val probeClient: OkHttpClient = okHttpClient.newBuilder()
        .connectTimeout(650, TimeUnit.MILLISECONDS)
        .readTimeout(1500, TimeUnit.MILLISECONDS)
        .writeTimeout(1500, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val _devices = MutableStateFlow<List<DlnaDevice>>(emptyList())
    val devices: StateFlow<List<DlnaDevice>> = _devices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val knownDevices = ConcurrentHashMap<String, DlnaDevice>()
    private var activeDevice: DlnaDevice? = null
    private var pollJob: Job? = null
    private var scanJob: Job? = null

    fun startDiscovery(onError: ((String) -> Unit)? = null) {
        scanJob?.cancel()
        scanJob = scope.launch {
            _isScanning.value = true
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val multicastLock = wifiManager?.createMulticastLock("DearoStreamings:SsdpDiscovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }

            try {
                val wifiBinding = findWifiInterface()
                coroutineScope {
                    val ssdpJob = launch {
                        runSsdpSearch(wifiBinding, onError)
                    }
                    val subnetJob = launch {
                        val localIp = wifiBinding?.second?.hostAddress
                        if (!localIp.isNullOrBlank()) {
                            probeSamsungSubnet(localIp)
                        }
                    }
                    joinAll(ssdpJob, subnetJob)
                }
            } catch (e: Exception) {
                onError?.invoke(e.message ?: "Erro na busca DLNA")
            } finally {
                runCatching { if (multicastLock?.isHeld == true) multicastLock.release() }
                _isScanning.value = false
            }
        }
    }

    suspend fun addDeviceByIp(rawInput: String): Result<DlnaDevice> = withContext(Dispatchers.IO) {
        val cleaned = rawInput.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore('/')
            .substringBefore(':')
        if (cleaned.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Informe o IP da TV (ex: 192.168.0.15)."))
        }

        val candidateUrls = listOf(
            "http://$cleaned:9197/dmr",
            "http://$cleaned:7676/smp_15_",
            "http://$cleaned:7676/smp_14_",
            "http://$cleaned:7676/smp_16_",
            "http://$cleaned:7676/smp_8_",
            "http://$cleaned:7676/smp_2_",
            "http://$cleaned:9119/screen_sharing",
            "http://$cleaned:49152/description.xml",
            "http://$cleaned:49153/description.xml",
            "http://$cleaned:38400/description.xml",
            "http://$cleaned:1400/xml/device_description.xml",
            "http://$cleaned:1610/description.xml",
            "http://$cleaned:1096/",
        )

        for (url in candidateUrls) {
            val device = fetchAndParseDeviceXml(url)
            if (device != null) {
                registerFoundDevice(device)
                return@withContext Result.success(device)
            }
        }

        // Check if it's a reachable Samsung Tizen TV on port 8001 to provide a clearer diagnostic
        val samsungReachable = runCatching {
            val req = Request.Builder().url("http://$cleaned:8001/api/v2/").get().build()
            probeClient.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)

        if (samsungReachable) {
            Result.failure(
                IllegalStateException(
                    "TV Samsung encontrada em $cleaned, mas o receptor DLNA não respondeu. " +
                        "Verifique na TV em Configurações → Geral → Rede → Configurações avançadas / Gerenciador de dispositivos externos.",
                ),
            )
        } else {
            Result.failure(
                IllegalStateException(
                    "Nenhuma TV DLNA respondeu em $cleaned. Confirme se a TV está ligada e no mesmo Wi-Fi do celular.",
                ),
            )
        }
    }

    private suspend fun runSsdpSearch(
        wifiBinding: Pair<NetworkInterface, Inet4Address>?,
        onError: ((String) -> Unit)?,
    ) = coroutineScope {
        val visitedLocations = Collections.synchronizedSet(mutableSetOf<String>())
        val targets = listOf(
            SsdpProtocol.ST_MEDIA_RENDERER,
            SsdpProtocol.ST_AV_TRANSPORT,
            SsdpProtocol.ST_ROOT_DEVICE,
            SsdpProtocol.ST_ALL,
        )

        val socket = try {
            if (wifiBinding != null) {
                MulticastSocket(InetSocketAddress(wifiBinding.second, 0)).apply {
                    runCatching { networkInterface = wifiBinding.first }
                }
            } else {
                MulticastSocket()
            }
        } catch (_: Exception) {
            MulticastSocket()
        }

        try {
            socket.use { sock ->
                runCatching { sock.broadcast = true }
                runCatching { sock.timeToLive = 4 }
                sock.soTimeout = 700
                val group = InetAddress.getByName(SsdpProtocol.MULTICAST_ADDRESS)

                targets.forEach { target ->
                    val payload = SsdpProtocol.buildMSearchRequest(searchTarget = target, mxSeconds = 3)
                        .toByteArray(Charsets.UTF_8)
                    val packet = DatagramPacket(payload, payload.size, group, SsdpProtocol.MULTICAST_PORT)
                    repeat(2) {
                        runCatching { sock.send(packet) }
                    }
                }

                val buf = ByteArray(8192)
                val endTime = System.currentTimeMillis() + 5_000L

                while (isActive && System.currentTimeMillis() < endTime) {
                    val responsePacket = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(responsePacket)
                        val raw = String(responsePacket.data, 0, responsePacket.length, Charsets.UTF_8)
                        val parsed = SsdpProtocol.parseResponse(raw) ?: continue
                        if (visitedLocations.add(parsed.locationUrl)) {
                            launch {
                                val device = fetchAndParseDeviceXml(parsed.locationUrl)
                                if (device != null) {
                                    registerFoundDevice(device)
                                }
                            }
                        }
                    } catch (_: SocketTimeoutException) {
                        // Continue waiting until endTime
                    }
                }
            }
        } catch (e: Exception) {
            onError?.invoke("Busca SSDP: ${e.message ?: "falha de rede"}")
        }
    }

    /**
     * Fast fallback for routers that block UDP multicast (AP isolation / IGMP snooping):
     * probes Samsung Tizen's standard DLNA DMR endpoint (:9197/dmr) across the local /24 Wi-Fi subnet.
     */
    private suspend fun probeSamsungSubnet(localIp: String) = coroutineScope {
        val parts = localIp.split(".")
        if (parts.size != 4) return@coroutineScope
        val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
        val myLastOctet = parts[3].toIntOrNull()
        val semaphore = Semaphore(32)

        val jobs = (1..254).filter { it != myLastOctet }.map { host ->
            launch {
                semaphore.withPermit {
                    val url = "http://$prefix.$host:9197/dmr"
                    val device = fetchAndParseDeviceXml(url)
                    if (device != null) {
                        registerFoundDevice(device)
                    }
                }
            }
        }
        jobs.joinAll()
    }

    private fun registerFoundDevice(device: DlnaDevice) {
        knownDevices[device.udn] = device
        _devices.value = knownDevices.values.sortedBy { it.friendlyName.lowercase() }
    }

    private fun findWifiInterface(): Pair<NetworkInterface, Inet4Address>? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = mutableListOf<Pair<NetworkInterface, Inet4Address>>()
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback || intf.isPointToPoint) continue
                val name = intf.name.lowercase()
                if (name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("pdp") || name.startsWith("tun")) {
                    continue
                }
                for (addr in intf.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        candidates.add(intf to addr)
                    }
                }
            }
            candidates.firstOrNull { it.first.name.startsWith("wlan", ignoreCase = true) }
                ?: candidates.firstOrNull { it.first.name.startsWith("eth", ignoreCase = true) }
                ?: candidates.firstOrNull()
        } catch (_: Exception) {
            null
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
            probeClient.newCall(req).execute().use { resp ->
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
