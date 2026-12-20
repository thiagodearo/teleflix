package com.teleflix.core.domain.dlna

import org.w3c.dom.Element
import org.w3c.dom.NodeList
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

object UpnpDeviceXmlParser {

    const val SERVICE_AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
    const val SERVICE_RENDERING_CONTROL = "urn:schemas-upnp-org:service:RenderingControl:1"

    fun parse(xml: String, locationUrl: String): DlnaDevice? {
        if (xml.isBlank() || locationUrl.isBlank()) return null
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }
            val builder = factory.newDocumentBuilder()
            val document = builder.parse(InputSource(StringReader(xml.trimStart('\uFEFF'))))
            val root = document.documentElement ?: return null

            val urlBase = directChildText(root, "URLBase")?.trim().takeUnless { it.isNullOrBlank() }
                ?: locationUrl

            val deviceElement = findFirstDeviceWithService(root, SERVICE_AV_TRANSPORT) ?: return null

            val udn = directChildText(deviceElement, "UDN")?.trim().orEmpty()
                .ifBlank { locationUrl }
            val friendlyName = directChildText(deviceElement, "friendlyName")?.trim().orEmpty()
                .ifBlank { "Smart TV DLNA" }
            val manufacturer = directChildText(deviceElement, "manufacturer")?.trim().orEmpty()
            val modelName = directChildText(deviceElement, "modelName")?.trim().orEmpty()

            val avTransportPath = findServiceControlUrl(deviceElement, SERVICE_AV_TRANSPORT) ?: return null
            val renderingPath = findServiceControlUrl(deviceElement, SERVICE_RENDERING_CONTROL)

            val resolvedAvUrl = resolveUrl(urlBase, avTransportPath) ?: return null
            val resolvedRenderingUrl = renderingPath?.let { resolveUrl(urlBase, it) }

            DlnaDevice(
                udn = udn,
                friendlyName = friendlyName,
                manufacturer = manufacturer,
                modelName = modelName,
                locationUrl = locationUrl,
                avTransportControlUrl = resolvedAvUrl,
                renderingControlUrl = resolvedRenderingUrl,
            )
        } catch (_: Exception) {
            null
        }
    }

    internal fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String? {
        val trimmed = relativeOrAbsolute.trim()
        if (trimmed.isBlank()) return null
        return try {
            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                trimmed
            } else {
                URI(baseUrl).resolve(trimmed).toString()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun findFirstDeviceWithService(root: Element, targetServiceType: String): Element? {
        val deviceNodes: NodeList = root.getElementsByTagName("device")
        for (i in 0 until deviceNodes.length) {
            val elem = deviceNodes.item(i) as? Element ?: continue
            if (findServiceControlUrl(elem, targetServiceType) != null) {
                return elem
            }
        }
        return null
    }

    private fun findServiceControlUrl(deviceElement: Element, serviceType: String): String? {
        val serviceListNodes = directChildren(deviceElement, "serviceList")
        for (sl in serviceListNodes) {
            val serviceNodes = directChildren(sl, "service")
            for (svc in serviceNodes) {
                val type = directChildText(svc, "serviceType")?.trim().orEmpty()
                if (type.equals(serviceType, ignoreCase = true)) {
                    val controlUrl = directChildText(svc, "controlURL")?.trim()
                    if (!controlUrl.isNullOrBlank()) return controlUrl
                }
            }
        }
        return null
    }

    private fun directChildren(parent: Element, tagName: String): List<Element> {
        val result = mutableListOf<Element>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node is Element && node.tagName.equals(tagName, ignoreCase = true)) {
                result.add(node)
            }
        }
        return result
    }

    private fun directChildText(parent: Element, tagName: String): String? {
        return directChildren(parent, tagName).firstOrNull()?.textContent
    }
}
