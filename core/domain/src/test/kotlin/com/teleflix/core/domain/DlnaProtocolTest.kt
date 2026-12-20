package com.teleflix.core.domain

import com.teleflix.core.domain.dlna.AvTransportSoapBuilder
import com.teleflix.core.domain.dlna.SsdpProtocol
import com.teleflix.core.domain.dlna.UpnpDeviceXmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaProtocolTest {

    @Test
    fun parsesValidSsdpResponseAndIgnoresInvalid() {
        val valid = """
            HTTP/1.1 200 OK
            CACHE-CONTROL: max-age=1800
            LOCATION: http://192.168.1.50:9197/dmr
            SERVER: Samsung-Linux/4.1 UPnP/1.0 Samsung_UPnP_SDK/1.0
            ST: urn:schemas-upnp-org:device:MediaRenderer:1
            USN: uuid:12345678-abcd::urn:schemas-upnp-org:device:MediaRenderer:1
        """.trimIndent().replace("\n", "\r\n")

        val result = SsdpProtocol.parseResponse(valid)
        assertNotNull(result)
        assertEquals("http://192.168.1.50:9197/dmr", result!!.locationUrl)
        assertEquals(SsdpProtocol.ST_MEDIA_RENDERER, result.searchTarget)

        assertNull(SsdpProtocol.parseResponse("NOTIFY * HTTP/1.1\r\nLOCATION: http://192.168.1.50\r\n"))
        assertNull(SsdpProtocol.parseResponse(""))
    }

    @Test
    fun parsesSamsungUpnpDeviceXmlWithRelativeControlUrl() {
        val xml = """
            <?xml version="1.0"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                <friendlyName>[TV] Samsung 6 Series (55)</friendlyName>
                <manufacturer>Samsung Electronics</manufacturer>
                <modelName>UN55RU7100</modelName>
                <UDN>uuid:samsung-tv-001</UDN>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <controlURL>/upnp/control/RenderingControl1</controlURL>
                  </service>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>/upnp/control/AVTransport1</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()

        val device = UpnpDeviceXmlParser.parse(xml, "http://192.168.1.50:9197/dmr")
        assertNotNull(device)
        assertEquals("uuid:samsung-tv-001", device!!.udn)
        assertEquals("[TV] Samsung 6 Series (55)", device.friendlyName)
        assertEquals("Samsung Electronics", device.manufacturer)
        assertEquals("http://192.168.1.50:9197/upnp/control/AVTransport1", device.avTransportControlUrl)
        assertEquals("http://192.168.1.50:9197/upnp/control/RenderingControl1", device.renderingControlUrl)
    }

    @Test
    fun buildsDidlLiteWithSamsungCaptionInfoExAndSoapEnvelope() {
        val didl = AvTransportSoapBuilder.buildDidlLite(
            title = "Oppenheimer & Co <4K>",
            streamUrl = "http://192.168.1.10:8765/stream/12/movie.mp4",
            mimeType = "video/mp4",
            durationSec = 10800,
            subtitleUrl = "http://192.168.1.10:8765/subtitle/12.srt",
        )
        assertTrue(didl.contains("Oppenheimer &amp; Co &lt;4K&gt;"))
        assertTrue(didl.contains("sec:CaptionInfoEx sec:type=\"srt\""))
        assertTrue(didl.contains("http-get:*:text/srt:*"))
        assertTrue(didl.contains("duration=\"03:00:00\""))

        val soap = AvTransportSoapBuilder.buildSetAvTransportUri(
            streamUrl = "http://192.168.1.10:8765/stream/12/movie.mp4",
            didlLiteXml = didl,
        )
        assertTrue(soap.contains("SetAVTransportURI"))
        assertTrue(soap.contains("&lt;DIDL-Lite"))
    }

    @Test
    fun parsesPositionInfoAndTransportStateResponses() {
        val posXml = """
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
              <s:Body>
                <u:GetPositionInfoResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                  <TrackDuration>02:15:30</TrackDuration>
                  <RelTime>00:42:10</RelTime>
                </u:GetPositionInfoResponse>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        val pos = AvTransportSoapBuilder.parsePositionInfo(posXml)
        assertEquals(8130L to 2530L, pos)

        val stateXml = """
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
              <s:Body>
                <u:GetTransportInfoResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                  <CurrentTransportState>PLAYING</CurrentTransportState>
                </u:GetTransportInfoResponse>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        assertEquals("PLAYING", AvTransportSoapBuilder.parseTransportState(stateXml))
        assertEquals("01:05:09", AvTransportSoapBuilder.formatTime(3909))
    }
}
