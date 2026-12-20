package com.teleflix.app.streaming

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.teleflix.app.data.telegram.TelegramClientManager
import java.io.EOFException
import java.io.IOException
import kotlin.math.min

/**
 * Custom Media3 DataSource that streams Telegram video files progressively via TDLib.
 * Supports URI format: `teleflix://telegram/{fileId}?remote={remoteFileId}&size={size}`
 */
@OptIn(UnstableApi::class)
class TelegramMediaDataSource(
    private val telegramClient: TelegramClientManager,
    private val onFileIdResolved: ((String, Int) -> Unit)? = null,
) : BaseDataSource(/* isNetwork = */ true) {

    private var uri: Uri? = null
    private var reader: TelegramChunkReader? = null
    private var position: Long = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val specUri = dataSpec.uri
        uri = specUri

        val fileId = specUri.lastPathSegment?.toIntOrNull() ?: 0
        val remoteFileId = specUri.getQueryParameter("remote").orEmpty()
        val knownSize = specUri.getQueryParameter("size")?.toLongOrNull() ?: 0L
        val sourceId = specUri.getQueryParameter("sourceId").orEmpty()

        val chunkReader = TelegramChunkReader(
            telegramClient = telegramClient,
            initialFileId = fileId,
            remoteFileId = remoteFileId,
            knownSize = knownSize,
            onFileIdResolved = { newId ->
                if (sourceId.isNotBlank()) onFileIdResolved?.invoke(sourceId, newId)
            },
        )
        chunkReader.ensureResolved()
        reader = chunkReader

        val totalSize = chunkReader.getTotalSize()
        position = dataSpec.position

        if (totalSize > 0L && position > totalSize) {
            throw EOFException("Posição solicitada ($position) excede o tamanho ($totalSize)")
        }

        bytesRemaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            totalSize > 0L -> totalSize - position
            else -> C.LENGTH_UNSET.toLong()
        }

        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val activeReader = reader ?: throw IOException("TelegramMediaDataSource não está aberto")

        val toRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            min(bytesRemaining, length.toLong()).toInt()
        }

        val read = activeReader.readAt(position, buffer, offset, toRead)
        if (read == -1) return C.RESULT_END_OF_INPUT

        position += read
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= read
        }
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        reader?.close()
        reader = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(
        private val telegramClient: TelegramClientManager,
        private val onFileIdResolved: ((String, Int) -> Unit)? = null,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = TelegramMediaDataSource(telegramClient, onFileIdResolved)
    }

    companion object {
        fun buildUri(sourceId: String, fileId: Int, remoteFileId: String, fileSize: Long): Uri {
            return Uri.Builder()
                .scheme("teleflix")
                .authority("telegram")
                .appendPath(fileId.toString())
                .appendQueryParameter("sourceId", sourceId)
                .appendQueryParameter("remote", remoteFileId)
                .appendQueryParameter("size", fileSize.toString())
                .build()
        }
    }
}
