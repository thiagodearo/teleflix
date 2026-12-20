package com.teleflix.core.domain.dlna

import java.util.Locale

object AvTransportSoapBuilder {

    const val SERVICE_TYPE = "urn:schemas-upnp-org:service:AVTransport:1"
    const val DLNA_CONTENT_FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

    fun soapActionHeader(actionName: String): String = "\"$SERVICE_TYPE#$actionName\""

    fun buildDidlLite(
        title: String,
        streamUrl: String,
        mimeType: String = "video/mp4",
        durationSec: Long = 0L,
        fileSizeBytes: Long = 0L,
        subtitleUrl: String? = null,
        posterUrl: String? = null,
    ): String {
        val safeTitle = escapeXml(title.ifBlank { "Dearo Streamings Video" })
        val safeUrl = escapeXml(streamUrl)
        val safeMime = escapeXml(mimeType.ifBlank { "video/mp4" })
        val durationAttr = if (durationSec > 0) " duration=\"${formatTime(durationSec)}\"" else ""
        val sizeAttr = if (fileSizeBytes > 0) " size=\"$fileSizeBytes\"" else ""

        return buildString {
            append("""<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" """)
            append("""xmlns:dc="http://purl.org/dc/elements/1.1/" """)
            append("""xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" """)
            append("""xmlns:sec="http://www.sec.co.kr/">""")
            append("""<item id="0" parentID="-1" restricted="1">""")
            append("""<dc:title>$safeTitle</dc:title>""")
            append("""<upnp:class>object.item.videoItem.movie</upnp:class>""")
            if (!posterUrl.isNullOrBlank()) {
                append("""<upnp:albumArtURI>${escapeXml(posterUrl)}</upnp:albumArtURI>""")
            }
            append("""<res protocolInfo="http-get:*:$safeMime:$DLNA_CONTENT_FEATURES"$durationAttr$sizeAttr>$safeUrl</res>""")
            if (!subtitleUrl.isNullOrBlank()) {
                val safeSub = escapeXml(subtitleUrl)
                val subType = if (subtitleUrl.lowercase(Locale.ROOT).endsWith(".vtt")) "vtt" else "srt"
                val subMime = if (subType == "vtt") "text/vtt" else "text/srt"
                append("""<res protocolInfo="http-get:*:$subMime:*">$safeSub</res>""")
                // Samsung Smart TV external subtitle metadata extension
                append("""<sec:CaptionInfoEx sec:type="$subType">$safeSub</sec:CaptionInfoEx>""")
                append("""<sec:CaptionInfo sec:type="$subType">$safeSub</sec:CaptionInfo>""")
            }
            append("</item></DIDL-Lite>")
        }
    }

    fun buildSetAvTransportUri(
        streamUrl: String,
        didlLiteXml: String,
        instanceId: Int = 0,
    ): String {
        val body = """
            <u:SetAVTransportURI xmlns:u="$SERVICE_TYPE">
                <InstanceID>$instanceId</InstanceID>
                <CurrentURI>${escapeXml(streamUrl)}</CurrentURI>
                <CurrentURIMetaData>${escapeXml(didlLiteXml)}</CurrentURIMetaData>
            </u:SetAVTransportURI>
        """.trimIndent()
        return wrapEnvelope(body)
    }

    fun buildPlay(speed: String = "1", instanceId: Int = 0): String {
        val body = """
            <u:Play xmlns:u="$SERVICE_TYPE">
                <InstanceID>$instanceId</InstanceID>
                <Speed>${escapeXml(speed)}</Speed>
            </u:Play>
        """.trimIndent()
        return wrapEnvelope(body)
    }

    fun buildPause(instanceId: Int = 0): String {
        val body = """
            <u:Pause xmlns:u="$SERVICE_TYPE">
                <InstanceID>$instanceId</InstanceID>
            </u:Pause>
        """.trimIndent()
        return wrapEnvelope(body)
    }

    fun buildStop(instanceId: Int = 0): String {
        val body = """
            <u:Stop xmlns:u="$SERVICE_TYPE">
                <InstanceID>$instanceId</InstanceID>
            </u:Stop>
        """.trimIndent()
        return wrapEnvelope(body)
    }

    fun buildSeek(positionSec: Long, instanceId: Int = 0): String {
        val formatted = formatTime(positionSec.coerceAtLeast(0L))
        val body = """
            <u:Seek xmlns:u="$SERVICE_TYPE">
                <InstanceID>$instanceId</InstanceID>
                <Unit>REL_TIME</Unit>
                <Target>$formatted</Target>
            </u:Seek>
        """.trimIndent()
        return wrapEnvelope(body)
    }

    fun buildGetPositionInfo(instanceId: Int = 0): String {
        val body = """
            <u:GetPositionInfo xmlns:u="$SERVICE_TYPE">
                <InstanceID>$instanceId</InstanceID>
            </u:GetPositionInfo>
        """.trimIndent()
        return wrapEnvelope(body)
    }

    fun buildGetTransportInfo(instanceId: Int = 0): String {
        val body = """
            <u:GetTransportInfo xmlns:u="$SERVICE_TYPE">
                <InstanceID>$instanceId</InstanceID>
            </u:GetTransportInfo>
        """.trimIndent()
        return wrapEnvelope(body)
    }

    fun parsePositionInfo(soapResponseXml: String): Pair<Long, Long>? {
        val durationText = extractTagValue(soapResponseXml, "TrackDuration") ?: return null
        val relTimeText = extractTagValue(soapResponseXml, "RelTime") ?: return null
        return parseTime(durationText) to parseTime(relTimeText)
    }

    fun parseTransportState(soapResponseXml: String): String {
        return extractTagValue(soapResponseXml, "CurrentTransportState")?.trim().orEmpty()
    }

    fun formatTime(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val seconds = safe % 60
        return String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    fun parseTime(timeString: String): Long {
        val clean = timeString.trim().substringBefore('.')
        val parts = clean.split(':')
        if (parts.size != 3) return 0L
        val h = parts[0].toLongOrNull() ?: return 0L
        val m = parts[1].toLongOrNull() ?: return 0L
        val s = parts[2].toLongOrNull() ?: return 0L
        return (h * 3600) + (m * 60) + s
    }

    fun escapeXml(input: String): String {
        return buildString(input.length + 16) {
            for (ch in input) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> append(ch)
                }
            }
        }
    }

    private fun extractTagValue(xml: String, tagName: String): String? {
        val regex = Regex("<(?:[\\w-]+:)?$tagName(?:\\s[^>]*)?>(.*?)</(?:[\\w-]+:)?$tagName>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        return regex.find(xml)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun wrapEnvelope(body: String): String {
        return """<?xml version="1.0" encoding="utf-8"?>""" +
            """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
            """<s:Body>$body</s:Body></s:Envelope>"""
    }
}
