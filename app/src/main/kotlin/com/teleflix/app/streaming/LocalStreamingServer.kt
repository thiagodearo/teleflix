package com.teleflix.app.streaming

import android.content.Context
import android.net.Uri
import com.teleflix.app.data.local.MediaSourceEntity
import com.teleflix.app.data.telegram.TelegramClientManager
import com.teleflix.core.domain.dlna.AvTransportSoapBuilder
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class RegisteredStream(
    val sourceId: String,
    val title: String,
    val fileName: String,
    val mimeType: String,
    val fileId: Int,
    val remoteFileId: String,
    val fileSize: Long,
    val durationSec: Long,
    val posterUrl: String?,
)

data class RegisteredSubtitle(
    val id: String,
    val mimeType: String,
    val bytes: ByteArray,
)

object NetworkUtils {
    fun getLocalWifiIpAddress(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = mutableListOf<Pair<String, String>>()
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                for (addr in intf.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        candidates.add(intf.name to addr.hostAddress.orEmpty())
                    }
                }
            }
            candidates.firstOrNull { it.first.startsWith("wlan", ignoreCase = true) }?.second
                ?: candidates.firstOrNull()?.second
        } catch (_: Exception) {
            null
        }
    }
}

class LocalStreamingServer(
    private val context: Context,
    private val telegramClient: TelegramClientManager,
    private val onFileIdResolved: ((String, Int) -> Unit)? = null,
    port: Int = DEFAULT_PORT,
) : NanoHTTPD(port) {

    private val registeredStreams = ConcurrentHashMap<String, RegisteredStream>()
    private val registeredSubtitles = ConcurrentHashMap<String, RegisteredSubtitle>()

    @Volatile
    private var lastActiveStream: RegisteredStream? = null

    @Volatile
    private var lastActiveSubtitleId: String? = null

    fun registerStream(source: MediaSourceEntity, displayTitle: String, posterUrl: String?): String {
        val stream = RegisteredStream(
            sourceId = source.id,
            title = displayTitle,
            fileName = sanitizeFileName(source.fileName),
            mimeType = source.mimeType.ifBlank { "video/mp4" },
            fileId = source.telegramFileId,
            remoteFileId = source.telegramRemoteFileId,
            fileSize = source.fileSize,
            durationSec = source.durationSec.toLong(),
            posterUrl = posterUrl,
        )
        registeredStreams[source.id] = stream
        lastActiveStream = stream
        return buildStreamUrl(stream)
    }

    fun registerSubtitleFromUri(uri: Uri): String? {
        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val isVtt = uri.toString().lowercase().endsWith(".vtt")
            val subId = "sub_${System.currentTimeMillis()}"
            registeredSubtitles[subId] = RegisteredSubtitle(
                id = subId,
                mimeType = if (isVtt) "text/vtt" else "text/srt",
                bytes = bytes,
            )
            lastActiveSubtitleId = subId
            val ip = NetworkUtils.getLocalWifiIpAddress() ?: "127.0.0.1"
            val ext = if (isVtt) "vtt" else "srt"
            "http://$ip:$listeningPort/subtitle/$subId.$ext"
        } catch (_: Exception) {
            null
        }
    }

    fun getServerBaseUrl(): String {
        val ip = NetworkUtils.getLocalWifiIpAddress() ?: "127.0.0.1"
        return "http://$ip:$listeningPort"
    }

    fun buildStreamUrl(stream: RegisteredStream): String {
        val ip = NetworkUtils.getLocalWifiIpAddress() ?: "127.0.0.1"
        val encodedName = URLEncoder.encode(stream.fileName, "UTF-8").replace("+", "%20")
        return "http://$ip:$listeningPort/stream/${stream.sourceId}/$encodedName"
    }

    override fun serve(session: IHTTPSession): Response {
        val uriPath = session.uri ?: "/"
        if (session.method == Method.OPTIONS) {
            return addCorsHeaders(newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, ""))
        }

        return when {
            uriPath == "/" || uriPath == "/index.html" -> serveBrowserPlayerPage()
            uriPath.startsWith("/subtitle/") -> serveSubtitle(uriPath)
            uriPath.startsWith("/stream/") -> serveVideoStream(session, uriPath)
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
        }
    }

    private fun serveSubtitle(uriPath: String): Response {
        val fileName = uriPath.removePrefix("/subtitle/")
        val subId = fileName.substringBefore('.')
        val sub = registeredSubtitles[subId]
            ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Subtitle not found")
        val response = newFixedLengthResponse(
            Response.Status.OK,
            sub.mimeType,
            ByteArrayInputStream(sub.bytes),
            sub.bytes.size.toLong(),
        )
        return addCorsHeaders(response)
    }

    private fun serveVideoStream(session: IHTTPSession, uriPath: String): Response {
        val segments = uriPath.removePrefix("/stream/").split("/")
        val sourceId = segments.firstOrNull().orEmpty()
        val stream = registeredStreams[sourceId]
            ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Stream not registered")

        val reader = TelegramChunkReader(
            telegramClient = telegramClient,
            initialFileId = stream.fileId,
            remoteFileId = stream.remoteFileId,
            knownSize = stream.fileSize,
            onFileIdResolved = { newId -> onFileIdResolved?.invoke(sourceId, newId) },
        )
        reader.ensureResolved()
        val totalLength = reader.getTotalSize()
        if (totalLength <= 0L) {
            reader.close()
            return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Tamanho do arquivo desconhecido")
        }

        val rangeHeader = session.headers["range"]
        var start = 0L
        var end = totalLength - 1L
        var isPartial = false

        if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=")) {
            val rangeSpec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
            val dashIdx = rangeSpec.indexOf('-')
            if (dashIdx >= 0) {
                val startStr = rangeSpec.substring(0, dashIdx).trim()
                val endStr = rangeSpec.substring(dashIdx + 1).trim()
                if (startStr.isNotEmpty()) {
                    start = startStr.toLongOrNull() ?: 0L
                    end = if (endStr.isNotEmpty()) endStr.toLongOrNull() ?: (totalLength - 1L) else totalLength - 1L
                } else if (endStr.isNotEmpty()) {
                    val suffixLength = endStr.toLongOrNull() ?: 0L
                    start = (totalLength - suffixLength).coerceAtLeast(0L)
                    end = totalLength - 1L
                }
                end = end.coerceAtMost(totalLength - 1L)
                if (start in 0..end) {
                    isPartial = true
                }
            }
        }

        val contentLength = (end - start + 1L).coerceAtLeast(0L)
        val status = if (isPartial) Response.Status.PARTIAL_CONTENT else Response.Status.OK

        val response = if (session.method == Method.HEAD) {
            reader.close()
            newFixedLengthResponse(status, stream.mimeType, ByteArrayInputStream(ByteArray(0)), 0L)
        } else {
            val inputStream = TelegramRangeInputStream(reader, start, contentLength)
            newFixedLengthResponse(status, stream.mimeType, inputStream, contentLength)
        }

        response.addHeader("Accept-Ranges", "bytes")
        response.addHeader("Content-Length", contentLength.toString())
        if (isPartial) {
            response.addHeader("Content-Range", "bytes $start-$end/$totalLength")
        }
        // DLNA streaming headers required by Samsung/LG TVs for smooth seeking
        response.addHeader("transferMode.dlna.org", "Streaming")
        response.addHeader("contentFeatures.dlna.org", AvTransportSoapBuilder.DLNA_CONTENT_FEATURES)
        return addCorsHeaders(response)
    }

    private fun serveBrowserPlayerPage(): Response {
        val stream = lastActiveStream
        val videoUrl = stream?.let { "/stream/${it.sourceId}/${URLEncoder.encode(it.fileName, "UTF-8").replace("+", "%20")}" }
        val title = stream?.title ?: "Dearo Streamings TV Player"
        val subTag = lastActiveSubtitleId?.let { subId ->
            val sub = registeredSubtitles[subId]
            val ext = if (sub?.mimeType == "text/vtt") "vtt" else "srt"
            """<track kind="subtitles" src="/subtitle/$subId.$ext" srclang="pt" label="Português" default>"""
        }.orEmpty()

        val html = if (videoUrl != null) {
            """
            <!DOCTYPE html>
            <html lang="pt-BR">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width,initial-scale=1">
              <title>$title - Dearo Streamings</title>
              <style>
                body { margin:0; background:#0b0b0f; color:#fff; font-family:sans-serif; display:flex; flex-direction:column; align-items:center; justify-content:center; min-height:100vh; }
                h2 { font-size:1.3rem; margin:16px; text-align:center; }
                video { width:95vw; max-width:1280px; max-height:80vh; background:#000; border-radius:8px; }
                .brand { color:#e50914; font-weight:800; letter-spacing:2px; margin-top:12px; }
              </style>
            </head>
            <body>
              <div class="brand">DEARO STREAMINGS</div>
              <h2>$title</h2>
              <video controls autoplay playsinline src="$videoUrl">$subTag</video>
            </body>
            </html>
            """.trimIndent()
        } else {
            """
            <!DOCTYPE html>
            <html lang="pt-BR">
            <head>
              <meta charset="utf-8">
              <title>Dearo Streamings TV Player</title>
              <style>
                body { margin:0; background:#0b0b0f; color:#fff; font-family:sans-serif; display:flex; flex-direction:column; align-items:center; justify-content:center; min-height:100vh; text-align:center; padding:24px; }
                .brand { color:#e50914; font-size:2rem; font-weight:800; letter-spacing:3px; }
                p { color:#b3b3bd; max-width:480px; }
              </style>
            </head>
            <body>
              <div class="brand">DEARO STREAMINGS</div>
              <p>Escolha um filme ou episódio no celular e toque em <strong>Transmitir</strong> para reproduzir aqui na TV ou Fire TV Stick.</p>
            </body>
            </html>
            """.trimIndent()
        }
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html)
    }

    private fun addCorsHeaders(response: Response): Response {
        response.addHeader("Access-Control-Allow-Origin", "*")
        response.addHeader("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS")
        response.addHeader("Access-Control-Allow-Headers", "Range, Content-Type")
        return response
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "video.mp4" }
    }

    private class TelegramRangeInputStream(
        private val reader: TelegramChunkReader,
        private var currentOffset: Long,
        private var remaining: Long,
    ) : InputStream() {
        private val singleByte = ByteArray(1)

        override fun read(): Int {
            val count = read(singleByte, 0, 1)
            return if (count == -1) -1 else (singleByte[0].toInt() and 0xFF)
        }

        @Throws(IOException::class)
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val read = reader.readAt(currentOffset, b, off, toRead)
            if (read == -1) return -1
            currentOffset += read
            remaining -= read
            return read
        }

        override fun close() {
            reader.close()
        }
    }

    companion object {
        const val DEFAULT_PORT = 8765
    }
}
