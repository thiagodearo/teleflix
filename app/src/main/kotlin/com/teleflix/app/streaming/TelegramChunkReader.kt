package com.teleflix.app.streaming

import com.teleflix.app.data.telegram.TelegramClientManager
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.math.min

/**
 * Thread-safe progressive byte reader backed by TDLib chunk downloads.
 * Shared by both ExoPlayer (Media3) and the local HTTP range server (DLNA / Cast / VLC).
 */
class TelegramChunkReader(
    private val telegramClient: TelegramClientManager,
    private val initialFileId: Int,
    private val remoteFileId: String,
    private val knownSize: Long,
    private val onFileIdResolved: ((Int) -> Unit)? = null,
) {
    @Volatile
    private var resolvedFileId: Int = initialFileId

    @Volatile
    private var totalSize: Long = knownSize

    @Volatile
    private var closed: Boolean = false

    fun getTotalSize(): Long = totalSize

    fun ensureResolved(): Int {
        if (closed) throw IOException("Stream fechado")
        val file = runBlocking { telegramClient.resolveFile(resolvedFileId, remoteFileId) }
        if (file != null) {
            if (file.id != resolvedFileId) {
                resolvedFileId = file.id
                onFileIdResolved?.invoke(file.id)
            }
            val size = file.size.takeIf { it > 0L } ?: file.expectedSize
            if (size > 0L) totalSize = size
        }
        return resolvedFileId
    }

    @Throws(IOException::class)
    fun readAt(
        offset: Long,
        buffer: ByteArray,
        bufferOffset: Int,
        length: Int,
    ): Int {
        if (closed) throw IOException("Stream fechado")
        if (length <= 0) return 0
        if (totalSize > 0L && offset >= totalSize) return -1

        val fileId = ensureResolved()
        val maxReadable = if (totalSize > 0L) {
            min(length.toLong(), totalSize - offset).toInt()
        } else {
            length
        }
        if (maxReadable <= 0) return -1

        // Request a larger prefetch window so playback stays smooth on Wi-Fi/DLNA
        val windowRequestBytes = maxOf(maxReadable.toLong(), PREFETCH_WINDOW_BYTES)
        val minRequiredBytes = min(maxReadable.toLong(), MIN_WAIT_BYTES)

        val localPath = runBlocking {
            telegramClient.ensureFileRangeDownloaded(
                fileId = fileId,
                offset = offset,
                requestLength = windowRequestBytes,
                minBytes = minRequiredBytes,
                priority = 32,
            )
        } ?: throw IOException("Não foi possível baixar o trecho do Telegram no offset $offset")

        return RandomAccessFile(localPath, "r").use { raf ->
            raf.seek(offset)
            val bytesRead = raf.read(buffer, bufferOffset, maxReadable)
            if (bytesRead <= 0) -1 else bytesRead
        }
    }

    fun close() {
        closed = true
    }

    companion object {
        const val PREFETCH_WINDOW_BYTES = 4L * 1024L * 1024L // 4 MB sliding window
        const val MIN_WAIT_BYTES = 256L * 1024L // Wait for at least 256 KB
    }
}
