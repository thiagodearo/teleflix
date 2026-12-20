package com.teleflix.core.domain.dlna

object SsdpProtocol {

    const val MULTICAST_ADDRESS = "239.255.255.250"
    const val MULTICAST_PORT = 1900

    const val ST_MEDIA_RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"
    const val ST_AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
    const val ST_ROOT_DEVICE = "upnp:rootdevice"
    const val ST_ALL = "ssdp:all"

    fun buildMSearchRequest(
        searchTarget: String = ST_MEDIA_RENDERER,
        mxSeconds: Int = 3,
    ): String {
        return buildString {
            append("M-SEARCH * HTTP/1.1\r\n")
            append("HOST: $MULTICAST_ADDRESS:$MULTICAST_PORT\r\n")
            append("MAN: \"ssdp:discover\"\r\n")
            append("MX: $mxSeconds\r\n")
            append("ST: $searchTarget\r\n")
            append("USER-AGENT: Android/14 UPnP/1.1 DearoStreamings/1.0\r\n")
            append("\r\n")
        }
    }

    fun parseResponse(rawPacket: String): SsdpDiscoveryResult? {
        if (rawPacket.isBlank()) return null
        val lines = rawPacket.split("\r\n", "\n")
        val statusLine = lines.firstOrNull()?.trim().orEmpty()
        if (!statusLine.startsWith("HTTP/", ignoreCase = true) || !statusLine.contains("200")) {
            return null
        }

        val headers = mutableMapOf<String, String>()
        for (line in lines.drop(1)) {
            val idx = line.indexOf(':')
            if (idx > 0) {
                val key = line.substring(0, idx).trim().lowercase()
                val value = line.substring(idx + 1).trim()
                headers[key] = value
            }
        }

        val location = headers["location"] ?: return null
        if (!location.startsWith("http://", ignoreCase = true) && !location.startsWith("https://", ignoreCase = true)) {
            return null
        }

        return SsdpDiscoveryResult(
            locationUrl = location,
            usn = headers["usn"].orEmpty(),
            searchTarget = headers["st"] ?: headers["nt"].orEmpty(),
            server = headers["server"].orEmpty(),
        )
    }
}
