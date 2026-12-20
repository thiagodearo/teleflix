package com.teleflix.core.domain.dlna

import org.w3c.dom.Element
import org.w3c.dom.NodeList
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

object UpnpDeviceXmlParser {

    const val SERVICE_AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
    const val SERVICE_AV_TRANSPORT_PREFIX = "urn:schemas-upnp-org:service:AVTransport:"
    const val SERVICE_RENDERING_CONTROL = "urn:schemas-upnp-org:service:RenderingControl:1"
    const val SERVICE_RENDERING_CONTROL_PREFIX = "urn:schemas-upnp-org:service:RenderingControl:"

    fun parse(xml: String, locationUrl: String): DlnaDevice? {
        if (xml.isBlank() || locationUrl.isBlank()) return null
        val cleaned = xml.trimStart('\uFEFF').trim()
        if (cleaned.contains("<!DOCTYPE", ignoreCase = true) || cleaned.contains("<!ENTITY", ignoreCase = true)) {
            return null
        }
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                // Android's Harmony DOM parser does not support Xerces-specific feature flags and throws
                // ParserConfigurationException if not guarded.
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { isExpandEntityReferences = false }
            }
            val builder = factory.newDocumentBuilder()
            val document = builder.parse(InputSource(StringReader(cleaned)))
            val root = document.documentElement ?: return null

            val urlBase = directChildText(root, "URLBase")?.trim().takeUnless { it.isNullOrBlank() }
                ?: locationUrl

            val deviceElement = findFirstDeviceWithService(root, SERVICE_AV_TRANSPORT_PREFIX) ?: return null

            val udn = directChildText(deviceElement, "UDN")?.trim().orEmpty()
                .ifBlank { locationUrl }
            val friendlyName = directChildText(deviceElement, "friendlyName")?.trim().orEmpty()
                .ifBlank { "Smart TV DLNA" }
            val manufacturer = directChildText(deviceElement, "manufacturer")?.trim().orEmpty()
            val modelName = directChildText(deviceElement, "modelName")?.trim().orEmpty()

            val avTransportPath = findServiceControlUrl(deviceElement, SERVICE_AV_TRANSPORT_PREFIX) ?: return null
            val renderingPath = findServiceControlUrl(deviceElement, SERVICE_RENDERING_CONTROL_PREFIX)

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

    private fun findFirstDeviceWithService(root: Element, targetServicePrefix: String): Element? {
        val allElements: NodeList = root.getElementsByTagName("*")
        for (i in 0 until allElements.length) {
            val elem = allElements.item(i) as? Element ?: continue
            if (elem.tagName.substringAfter(':').equals("device", ignoreCase = true)) {
                if (findServiceControlUrl(elem, targetServicePrefix) != null) {
                    return elem
                }
            }
        }
        return null
    }

    private fun findServiceControlUrl(deviceElement: Element, serviceTypePrefix: String): String? {
        val serviceListNodes = directChildren(deviceElement, "serviceList")
        for (sl in serviceListNodes) {
            val serviceNodes = directChildren(sl, "service")
            for (svc in serviceNodes) {
                val type = directChildText(svc, "serviceType")?.trim().orEmpty()
                if (type.startsWith(serviceTypePrefix, ignoreCase = true)) {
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
            if (node is Element && node.tagName.substringAfter(':').equals(tagName, ignoreCase = true)) {
                result.add(node)
            }
        }
        return result
    }

    private fun directChildText(parent: Element, tagName: String): String? {
        return directChildren(parent, tagName).firstOrNull()?.textContent
    }
}
