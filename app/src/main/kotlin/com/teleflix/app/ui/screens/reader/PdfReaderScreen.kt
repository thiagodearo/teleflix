package com.teleflix.app.ui.screens.reader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.teleflix.app.AppContainer
import com.teleflix.app.data.local.CatalogTitleEntity
import com.teleflix.app.data.local.MediaSourceEntity
import com.teleflix.app.data.local.WatchProgressEntity
import com.teleflix.app.ui.theme.TeleFlixColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private val nightModeColorMatrix = ColorMatrix(
    floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f,
    ),
)

@Composable
fun PdfReaderScreen(
    container: AppContainer,
    sourceId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var source by remember { mutableStateOf<MediaSourceEntity?>(null) }
    var title by remember { mutableStateOf<CatalogTitleEntity?>(null) }
    var sourceChannelName by remember { mutableStateOf<String?>(null) }
    var localFile by remember { mutableStateOf<File?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var pageCount by remember { mutableIntStateOf(0) }
    var initialPage by remember { mutableIntStateOf(0) }
    var nightMode by remember { mutableStateOf(false) }
    var zoomScale by remember { mutableFloatStateOf(1f) }

    val rendererMutex = remember { Mutex() }
    var parcelFd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var pdfRenderer by remember { mutableStateOf<PdfRenderer?>(null) }
    val bitmapCache = remember {
        object : LruCache<Int, Bitmap>(6) {}
    }

    val isPdf = remember(source) {
        val s = source ?: return@remember false
        s.mimeType.equals("application/pdf", ignoreCase = true) ||
            s.fileName.lowercase().endsWith(".pdf")
    }

    LaunchedEffect(sourceId) {
        isLoading = true
        errorMessage = null
        val loadedSource = container.catalogDao.getSourceById(sourceId)
        if (loadedSource == null) {
            errorMessage = "Arquivo não encontrado no catálogo."
            isLoading = false
            return@LaunchedEffect
        }
        source = loadedSource
        val loadedTitle = container.catalogDao.getTitleById(loadedSource.titleId)
        title = loadedTitle
        sourceChannelName = container.channelDao.getById(loadedSource.chatId)?.title
        val savedProgress = container.catalogDao.getProgress(sourceId)
        initialPage = ((savedProgress?.positionMs?.toInt() ?: 1) - 1).coerceAtLeast(0)

        val result = container.telegramClient.downloadDocumentFile(
            fileId = loadedSource.telegramFileId,
            remoteFileId = loadedSource.telegramRemoteFileId,
            onProgress = { pct -> downloadProgress = pct },
        )

        result.onSuccess { file ->
            localFile = file
            val fileIsPdf = loadedSource.mimeType.equals("application/pdf", ignoreCase = true) ||
                loadedSource.fileName.lowercase().endsWith(".pdf") ||
                file.name.lowercase().endsWith(".pdf")

            if (fileIsPdf) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                        val renderer = PdfRenderer(fd)
                        parcelFd = fd
                        pdfRenderer = renderer
                        pageCount = renderer.pageCount

                        // Render first page as cover thumbnail if this book has no poster yet
                        if (loadedTitle != null && loadedTitle.displayPoster.isNullOrBlank() && renderer.pageCount > 0) {
                            rendererMutex.withLock {
                                val coverFile = renderAndSaveCover(context, renderer, loadedSource.id)
                                if (coverFile != null) {
                                    container.catalogDao.updateTelegramPosterPath(loadedTitle.id, coverFile.absolutePath)
                                }
                            }
                        }
                    }.onFailure { err ->
                        errorMessage = "Não foi possível abrir o PDF internamente (${err.message}). Use o botão Abrir Externo."
                    }
                }
            }
            isLoading = false
        }.onFailure { err ->
            errorMessage = err.message ?: "Falha ao baixar arquivo do Telegram."
            isLoading = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { pdfRenderer?.close() }
            runCatching { parcelFd?.close() }
            bitmapCache.evictAll()
        }
    }

    val listState = rememberLazyListState()
    val currentPageIndex by remember {
        derivedStateOf { listState.firstVisibleItemIndex }
    }

    LaunchedEffect(pageCount, initialPage) {
        if (pageCount > 0 && initialPage in 0 until pageCount) {
            listState.scrollToItem(initialPage)
        }
    }

    // Save reading progress whenever visible page changes
    LaunchedEffect(currentPageIndex, pageCount, source) {
        val activeSource = source ?: return@LaunchedEffect
        if (pageCount <= 0) return@LaunchedEffect
        val completed = currentPageIndex >= (pageCount - 1).coerceAtLeast(0)
        container.catalogDao.upsertProgress(
            WatchProgressEntity(
                sourceId = activeSource.id,
                titleId = activeSource.titleId,
                positionMs = (currentPageIndex + 1).toLong(), // 1-based page number for display
                durationMs = pageCount.toLong(),
                updatedAt = System.currentTimeMillis(),
                completed = completed,
            ),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (nightMode) Color.Black else TeleFlixColors.Background),
    ) {
        // Top toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TeleFlixColors.Surface)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = source?.episodeName?.takeIf { it.isNotBlank() } ?: title?.title ?: "Leitor",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subLine = buildList {
                    if (pageCount > 0) add("Página ${currentPageIndex + 1} de $pageCount")
                    sourceChannelName?.takeIf { it.isNotBlank() }?.let { add("Grupo: $it") }
                }.joinToString(" • ")
                if (subLine.isNotBlank()) {
                    Text(
                        text = subLine,
                        color = TeleFlixColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isPdf && pageCount > 0) {
                IconButton(onClick = { zoomScale = (zoomScale - 0.25f).coerceAtLeast(1f) }) {
                    Icon(Icons.Default.ZoomOut, contentDescription = "Diminuir zoom", tint = Color.White)
                }
                IconButton(onClick = { zoomScale = (zoomScale + 0.25f).coerceAtMost(2.5f) }) {
                    Icon(Icons.Default.ZoomIn, contentDescription = "Aumentar zoom", tint = Color.White)
                }
                IconButton(onClick = { nightMode = !nightMode }) {
                    Icon(
                        if (nightMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = "Modo noturno",
                        tint = if (nightMode) TeleFlixColors.RatingGold else Color.White,
                    )
                }
            }
            localFile?.let { file ->
                IconButton(
                    onClick = {
                        openExternalDocument(
                            context = context,
                            sourceFile = file,
                            displayName = source?.fileName ?: file.name,
                            mimeType = source?.mimeType ?: "application/pdf",
                            asShare = false,
                        )
                    },
                ) {
                    Icon(Icons.Default.OpenInNew, contentDescription = "Abrir em app externo", tint = Color.White)
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isLoading -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(32.dp),
                    ) {
                        CircularProgressIndicator(color = TeleFlixColors.PrimaryRed)
                        Text(
                            text = "Baixando do Telegram... ${(downloadProgress * 100).toInt()}%",
                            color = Color.White,
                            fontSize = 14.sp,
                        )
                        LinearProgressIndicator(
                            progress = { downloadProgress },
                            modifier = Modifier.fillMaxWidth(0.7f),
                            color = TeleFlixColors.PrimaryRed,
                        )
                    }
                }

                isPdf && pdfRenderer != null && pageCount > 0 -> {
                    val activeRenderer = pdfRenderer!!
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = zoomScale,
                                scaleY = zoomScale,
                            ),
                        contentPadding = PaddingValues(vertical = 10.dp, horizontal = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(pageCount, key = { it }) { pageIndex ->
                            PdfPageItem(
                                renderer = activeRenderer,
                                mutex = rendererMutex,
                                cache = bitmapCache,
                                pageIndex = pageIndex,
                                nightMode = nightMode,
                            )
                        }
                    }
                }

                localFile != null -> {
                    val readyFile = localFile!!
                    val fmt = source?.quality ?: readyFile.extension.uppercase().ifBlank { "DOC" }
                    val sizeMb = String.format("%.1f MB", readyFile.length() / (1024.0 * 1024.0))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(
                            Icons.Default.Description,
                            contentDescription = null,
                            tint = TeleFlixColors.PrimaryRed,
                            modifier = Modifier.size(64.dp),
                        )
                        Text(
                            text = source?.episodeName ?: source?.fileName ?: readyFile.name,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "$fmt • $sizeMb • Pronto no celular",
                            color = TeleFlixColors.TextSecondary,
                            fontSize = 13.sp,
                        )
                        if (!errorMessage.isNullOrBlank()) {
                            Text(errorMessage!!, color = Color(0xFFFF6B6B), fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                openExternalDocument(
                                    context = context,
                                    sourceFile = readyFile,
                                    displayName = source?.fileName ?: readyFile.name,
                                    mimeType = source?.mimeType ?: "*/*",
                                    asShare = false,
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Abrir no app leitor (Kindle / ReadEra / Office)", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                openExternalDocument(
                                    context = context,
                                    sourceFile = readyFile,
                                    displayName = source?.fileName ?: readyFile.name,
                                    mimeType = source?.mimeType ?: "*/*",
                                    asShare = true,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, tint = Color.White)
                            Spacer(Modifier.width(8.dp))
                            Text("Compartilhar / Enviar para Kindle", color = Color.White)
                        }
                    }
                }

                else -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Text(
                            text = errorMessage ?: "Não foi possível carregar o arquivo.",
                            color = Color(0xFFFF6B6B),
                            fontSize = 14.sp,
                        )
                        OutlinedButton(onClick = onBack) {
                            Text("Voltar", color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPageItem(
    renderer: PdfRenderer,
    mutex: Mutex,
    cache: LruCache<Int, Bitmap>,
    pageIndex: Int,
    nightMode: Boolean,
) {
    var bitmap by remember(pageIndex) { mutableStateOf(cache.get(pageIndex)) }

    LaunchedEffect(pageIndex) {
        if (bitmap != null) return@LaunchedEffect
        val rendered = withContext(Dispatchers.IO) {
            mutex.withLock {
                cache.get(pageIndex) ?: runCatching {
                    renderer.openPage(pageIndex).use { page ->
                        val targetWidth = 1200
                        val scale = targetWidth.toFloat() / page.width.coerceAtLeast(1)
                        val targetHeight = (page.height * scale).toInt().coerceIn(200, 2600)
                        val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        cache.put(pageIndex, bmp)
                        bmp
                    }
                }.getOrNull()
            }
        }
        bitmap = rendered
    }

    val bmp = bitmap
    if (bmp != null) {
        val ratio = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.4f, 2f)
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "Página ${pageIndex + 1}",
            contentScale = ContentScale.FillWidth,
            colorFilter = if (nightMode) ColorFilter.colorMatrix(nightModeColorMatrix) else null,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .background(Color.White),
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp)
                .background(TeleFlixColors.Surface),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = TeleFlixColors.PrimaryRed, modifier = Modifier.size(28.dp))
        }
    }
}

private fun renderAndSaveCover(context: Context, renderer: PdfRenderer, sourceId: String): File? {
    return runCatching {
        val coversDir = File(context.filesDir, "pdf_covers").apply { mkdirs() }
        val safeName = sourceId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val outFile = File(coversDir, "$safeName.jpg")
        renderer.openPage(0).use { page ->
            val targetWidth = 420
            val scale = targetWidth.toFloat() / page.width.coerceAtLeast(1)
            val targetHeight = (page.height * scale).toInt().coerceIn(200, 720)
            val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawColor(AndroidColor.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            FileOutputStream(outFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            bmp.recycle()
        }
        outFile
    }.getOrNull()
}

fun openExternalDocument(
    context: Context,
    sourceFile: File,
    displayName: String,
    mimeType: String,
    asShare: Boolean,
) {
    runCatching {
        val sharedDir = File(context.cacheDir, "shared_docs").apply { mkdirs() }
        val safeFileName = displayName.replace(Regex("[^a-zA-Z0-9._\\- ()]"), "_").ifBlank { sourceFile.name }
        val targetFile = File(sharedDir, safeFileName)
        if (!targetFile.exists() || targetFile.length() != sourceFile.length()) {
            sourceFile.copyTo(targetFile, overwrite = true)
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", targetFile)
        val intent = if (asShare) {
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(Intent.createChooser(intent, if (asShare) "Enviar arquivo" else "Abrir com"))
    }.onFailure {
        Toast.makeText(context, "Nenhum aplicativo encontrado para abrir este formato.", Toast.LENGTH_SHORT).show()
    }
}
