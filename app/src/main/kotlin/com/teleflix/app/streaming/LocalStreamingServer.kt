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
    private var lastExternalStreamUrl: String? = null

    @Volatile
    private var lastExternalTitle: String? = null

    @Volatile
    private var lastActiveSubtitleId: String? = null

    @Volatile
    private var browserRevision: Long = 0L

    @Volatile
    private var browserPlaying: Boolean = true

    @Volatile
    private var browserSeekNonce: Long = 0L

    @Volatile
    private var browserSeekTargetSec: Long = 0L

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
        lastExternalStreamUrl = null
        lastExternalTitle = null
        browserPlaying = true
        browserRevision++
        return buildStreamUrl(stream)
    }

    fun registerExternalStream(streamUrl: String, displayTitle: String) {
        lastActiveStream = null
        lastExternalStreamUrl = streamUrl
        lastExternalTitle = displayTitle
        lastActiveSubtitleId = null
        browserPlaying = true
        browserRevision++
    }

    fun setBrowserPlaying(playing: Boolean) {
        browserPlaying = playing
    }

    fun seekBrowserTo(positionSec: Long) {
        browserSeekTargetSec = positionSec.coerceAtLeast(0L)
        browserSeekNonce++
    }

    fun clearBrowserStream() {
        lastActiveStream = null
        lastExternalStreamUrl = null
        lastExternalTitle = null
        browserPlaying = false
        browserRevision++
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
            uriPath == "/api/state" -> serveBrowserStateJson()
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

    private fun serveBrowserStateJson(): Response {
        val stream = lastActiveStream
        val videoUrl = stream?.let { "/stream/${it.sourceId}/${URLEncoder.encode(it.fileName, "UTF-8").replace("+", "%20")}" }
            ?: lastExternalStreamUrl
        val subtitleUrl = if (stream != null) {
            lastActiveSubtitleId?.let { subId ->
                val sub = registeredSubtitles[subId]
                val ext = if (sub?.mimeType == "text/vtt") "vtt" else "srt"
                "/subtitle/$subId.$ext"
            }
        } else {
            null
        }
        val titleEscaped = (stream?.title ?: lastExternalTitle ?: "")
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", " ")
        val videoJson = videoUrl?.let { "\"${it.replace("\\", "\\\\").replace("\"", "\\\"")}\"" } ?: "null"
        val subJson = subtitleUrl?.let { "\"$it\"" } ?: "null"
        val json = """{"revision":$browserRevision,"title":"$titleEscaped","videoUrl":$videoJson,"subtitleUrl":$subJson,"playing":$browserPlaying,"seekNonce":$browserSeekNonce,"seekSec":$browserSeekTargetSec}"""
        val resp = newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", json)
        resp.addHeader("Cache-Control", "no-store, no-cache, must-revalidate")
        return addCorsHeaders(resp)
    }

    private fun serveBrowserPlayerPage(): Response {
        val html = """
            <!DOCTYPE html>
            <html lang="pt-BR">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width,initial-scale=1">
              <title>Dearo Streamings TV Player</title>
              <style>
                * { box-sizing: border-box; }
                body { margin:0; background:#0b0b0f; color:#fff; font-family:-apple-system,BlinkMacSystemFont,sans-serif; display:flex; flex-direction:column; align-items:center; justify-content:center; min-height:100vh; padding:16px; }
                .brand { color:#e50914; font-size:1.6rem; font-weight:900; letter-spacing:3px; margin-bottom:8px; }
                h2 { font-size:1.2rem; margin:6px 0 14px; text-align:center; font-weight:600; }
                .status { color:#b3b3bd; font-size:0.95rem; text-align:center; max-width:540px; line-height:1.5; }
                .player-wrap { display:none; flex-direction:column; align-items:center; width:100%; max-width:1280px; }
                video { width:100%; max-height:76vh; background:#000; border-radius:10px; outline:none; }
                .actions { margin-top:12px; display:flex; gap:12px; }
                button { background:#e50914; color:#fff; border:none; padding:10px 20px; border-radius:8px; font-size:1rem; font-weight:700; cursor:pointer; }
                button:focus { outline:3px solid #fff; }
              </style>
            </head>
            <body>
              <div class="brand">DEARO STREAMINGS</div>
              <div id="waiting">
                <p class="status">Receptor pronto para <strong>Fire TV Stick</strong> e <strong>Smart TV</strong>.<br>Escolha um filme ou episódio no celular e toque em <strong>Enviar para Fire TV / Navegador</strong> — o vídeo inicia aqui automaticamente.</p>
              </div>
              <div id="playerWrap" class="player-wrap">
                <h2 id="title"></h2>
                <video id="video" controls autoplay playsinline></video>
                <div class="actions">
                  <button id="fsBtn" onclick="enterFs()">Tela cheia</button>
                </div>
              </div>
              <script>
                var currentRevision = -1;
                var currentSeekNonce = 0;
                var lastPlaying = true;
                var video = document.getElementById('video');
                var waiting = document.getElementById('waiting');
                var playerWrap = document.getElementById('playerWrap');
                var titleEl = document.getElementById('title');

                function enterFs() {
                  if (video.requestFullscreen) video.requestFullscreen();
                  else if (video.webkitRequestFullscreen) video.webkitRequestFullscreen();
                }

                function poll() {
                  fetch('/api/state', { cache: 'no-store' })
                    .then(function(r) { return r.json(); })
                    .then(function(state) {
                      if (!state.videoUrl) {
                        if (currentRevision !== state.revision) {
                          currentRevision = state.revision;
                          video.pause();
                          video.removeAttribute('src');
                          video.load();
                          playerWrap.style.display = 'none';
                          waiting.style.display = 'block';
                        }
                        return;
                      }
                      if (state.revision !== currentRevision) {
                        currentRevision = state.revision;
                        currentSeekNonce = state.seekNonce;
                        lastPlaying = state.playing;
                        waiting.style.display = 'none';
                        playerWrap.style.display = 'flex';
                        titleEl.textContent = state.title || 'Dearo Streamings';
                        video.innerHTML = '';
                        if (state.subtitleUrl) {
                          var tr = document.createElement('track');
                          tr.kind = 'subtitles';
                          tr.src = state.subtitleUrl;
                          tr.srclang = 'pt';
                          tr.label = 'Português';
                          tr.default = true;
                          video.appendChild(tr);
                        }
                        video.src = state.videoUrl;
                        if (state.seekSec > 5) {
                          video.onloadedmetadata = function() {
                            video.currentTime = state.seekSec;
                            video.onloadedmetadata = null;
                          };
                        }
                        var p = video.play();
                        if (p && p.catch) p.catch(function(){});
                      } else {
                        if (state.seekNonce !== currentSeekNonce) {
                          currentSeekNonce = state.seekNonce;
                          video.currentTime = state.seekSec;
                        }
                        if (state.playing !== lastPlaying) {
                          lastPlaying = state.playing;
                          if (state.playing) {
                            var p2 = video.play();
                            if (p2 && p2.catch) p2.catch(function(){});
                          } else {
                            video.pause();
                          }
                        }
                      }
                    })
                    .catch(function(){});
                }
                poll();
                setInterval(poll, 1500);
              </script>
            </body>
            </html>
        """.trimIndent()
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
