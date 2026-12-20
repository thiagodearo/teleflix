package com.teleflix.app.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.teleflix.app.BuildConfig
import com.teleflix.app.MainActivity
import com.teleflix.app.R
import com.teleflix.app.data.prefs.UserSettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

@Serializable
private data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("published_at") val publishedAt: String = "",
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
private data class GitHubAssetDto(
    val id: Long = 0L,
    val name: String = "",
    val url: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L,
    @SerialName("updated_at") val updatedAt: String = "",
)

data class AvailableUpdate(
    val updateKey: String,
    val versionName: String,
    val versionCode: Int,
    val commitSha: String,
    val notes: String,
    val releaseHtmlUrl: String,
    val assetApiUrl: String,
    val browserDownloadUrl: String,
    val assetName: String,
    val sizeBytes: Long,
)

data class UpdateUiState(
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val availableUpdate: AvailableUpdate? = null,
    val statusMessage: String? = null,
    val dismissedUpdateKey: String? = null,
)

class AppUpdateManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val settingsRepository: UserSettingsRepository,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val noRedirectClient: OkHttpClient = okHttpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    suspend fun checkForUpdates(
        notifyIfAvailable: Boolean = true,
        userInitiated: Boolean = false,
    ): AvailableUpdate? = withContext(Dispatchers.IO) {
        _state.value = _state.value.copy(
            isChecking = true,
            statusMessage = if (userInitiated) "Verificando no GitHub..." else _state.value.statusMessage,
        )

        try {
            val settings = settingsRepository.getSettings()
            val token = settings.githubToken.trim()
            val repo = BuildConfig.GITHUB_REPO
            val apiUrl = "https://api.github.com/repos/$repo/releases/tags/latest-apk"

            val reqBuilder = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "DearoStreamings/${BuildConfig.VERSION_NAME}")
            if (token.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer $token")
            }

            val release: GitHubReleaseDto? = okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                when (resp.code) {
                    200 -> json.decodeFromString(GitHubReleaseDto.serializer(), resp.body.string())
                    401, 403, 404 -> {
                        val msg = if (token.isBlank()) {
                            "Repositório privado: informe um Token do GitHub (somente leitura) em Ajustes para checar atualizações."
                        } else {
                            "Não foi possível acessar o Release no GitHub (HTTP ${resp.code}). Verifique o Token em Ajustes."
                        }
                        _state.value = _state.value.copy(
                            isChecking = false,
                            statusMessage = if (userInitiated) msg else null,
                        )
                        return@withContext null
                    }
                    else -> {
                        _state.value = _state.value.copy(
                            isChecking = false,
                            statusMessage = if (userInitiated) "Erro ao consultar GitHub (HTTP ${resp.code})." else null,
                        )
                        return@withContext null
                    }
                }
            }

            if (release == null) {
                _state.value = _state.value.copy(isChecking = false)
                return@withContext null
            }

            val apkAsset = release.assets.firstOrNull { it.name.equals("dearo-streamings-debug.apk", ignoreCase = true) }
                ?: release.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }

            if (apkAsset == null) {
                _state.value = _state.value.copy(
                    isChecking = false,
                    statusMessage = if (userInitiated) "Nenhum APK encontrado no último Release." else null,
                )
                return@withContext null
            }

            val remoteCommit = extractCommitSha(release.body)
            val remoteVersionCode = extractVersionCode(release.body)
            val remoteVersionName = extractVersionName(release.body).ifBlank { release.name.ifBlank { "Nova versão" } }

            val localCommit = BuildConfig.GIT_COMMIT_SHA
            val localVersionCode = BuildConfig.VERSION_CODE

            val hasNewVersion = when {
                remoteVersionCode > localVersionCode -> true
                remoteCommit.isNotBlank() &&
                    localCommit.isNotBlank() &&
                    !localCommit.equals("local", ignoreCase = true) &&
                    !remoteCommit.equals(localCommit, ignoreCase = true) -> true
                else -> false
            }

            if (!hasNewVersion) {
                _state.value = _state.value.copy(
                    isChecking = false,
                    availableUpdate = null,
                    statusMessage = if (userInitiated) {
                        "Você já está na versão mais recente (v${BuildConfig.VERSION_NAME} • $localCommit)."
                    } else {
                        null
                    },
                )
                return@withContext null
            }

            val updateKey = "${remoteVersionCode}_${remoteCommit.ifBlank { apkAsset.updatedAt }}"
            val update = AvailableUpdate(
                updateKey = updateKey,
                versionName = remoteVersionName,
                versionCode = remoteVersionCode,
                commitSha = remoteCommit,
                notes = release.body,
                releaseHtmlUrl = release.htmlUrl,
                assetApiUrl = apkAsset.url,
                browserDownloadUrl = apkAsset.browserDownloadUrl,
                assetName = apkAsset.name,
                sizeBytes = apkAsset.size,
            )

            _state.value = _state.value.copy(
                isChecking = false,
                availableUpdate = update,
                dismissedUpdateKey = if (userInitiated) null else _state.value.dismissedUpdateKey,
                statusMessage = "Atualização disponível: ${update.versionName}" +
                    if (update.commitSha.isNotBlank()) " (${update.commitSha})" else "",
            )

            if (notifyIfAvailable) {
                val lastNotified = settingsRepository.getLastNotifiedUpdateKey()
                if (lastNotified != updateKey) {
                    showUpdateNotification(update)
                    settingsRepository.setLastNotifiedUpdateKey(updateKey)
                }
            }

            update
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                isChecking = false,
                statusMessage = if (userInitiated) "Falha ao verificar atualizações: ${e.message}" else null,
            )
            null
        }
    }

    fun dismissDialogForCurrentUpdate() {
        val key = _state.value.availableUpdate?.updateKey ?: return
        _state.value = _state.value.copy(dismissedUpdateKey = key)
    }

    suspend fun downloadAndInstall(update: AvailableUpdate): Result<Unit> = withContext(Dispatchers.IO) {
        if (_state.value.isDownloading) {
            return@withContext Result.failure(IllegalStateException("Download já está em andamento."))
        }

        _state.value = _state.value.copy(
            isDownloading = true,
            downloadProgress = 0f,
            statusMessage = "Baixando ${update.assetName}...",
        )

        runCatching {
            val token = settingsRepository.getSettings().githubToken.trim()
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(updatesDir, "dearo-streamings-update.apk")
            if (apkFile.exists()) apkFile.delete()

            // For private GitHub releases, request the asset API endpoint without following redirects,
            // then fetch the signed CDN Location URL without the GitHub Authorization header.
            val downloadUrlToFetch: String
            val sendAuthOnDownload: Boolean

            if (token.isNotBlank() && update.assetApiUrl.isNotBlank()) {
                val apiReq = Request.Builder()
                    .url(update.assetApiUrl)
                    .header("Accept", "application/octet-stream")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("Authorization", "Bearer $token")
                    .header("User-Agent", "DearoStreamings/${BuildConfig.VERSION_NAME}")
                    .get()
                    .build()

                noRedirectClient.newCall(apiReq).execute().use { resp ->
                    if (resp.isRedirect) {
                        val location = resp.header("Location")
                            ?: throw IllegalStateException("Redirecionamento sem URL do APK.")
                        downloadUrlToFetch = location
                        sendAuthOnDownload = false
                    } else if (resp.isSuccessful) {
                        streamBodyToFile(resp.body.byteStream(), resp.body.contentLength().takeIf { it > 0 } ?: update.sizeBytes, apkFile)
                        launchApkInstaller(apkFile)
                        _state.value = _state.value.copy(
                            isDownloading = false,
                            downloadProgress = 1f,
                            statusMessage = "Instalador aberto!",
                        )
                        return@runCatching
                    } else {
                        throw IllegalStateException("GitHub recusou o download (HTTP ${resp.code}).")
                    }
                }
            } else {
                downloadUrlToFetch = update.browserDownloadUrl
                sendAuthOnDownload = false
            }

            val dlReqBuilder = Request.Builder()
                .url(downloadUrlToFetch)
                .header("User-Agent", "DearoStreamings/${BuildConfig.VERSION_NAME}")
            if (sendAuthOnDownload && token.isNotBlank()) {
                dlReqBuilder.header("Authorization", "Bearer $token")
            }

            okHttpClient.newCall(dlReqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Erro ao baixar APK (HTTP ${resp.code}).")
                }
                val total = resp.body.contentLength().takeIf { it > 0 } ?: update.sizeBytes
                streamBodyToFile(resp.body.byteStream(), total, apkFile)
            }

            launchApkInstaller(apkFile)
            _state.value = _state.value.copy(
                isDownloading = false,
                downloadProgress = 1f,
                statusMessage = "Download concluído! Confirme a instalação no Android.",
            )
        }.onFailure { err ->
            _state.value = _state.value.copy(
                isDownloading = false,
                statusMessage = "Erro ao baixar atualização: ${err.message}",
            )
        }
    }

    private fun streamBodyToFile(input: java.io.InputStream, totalBytes: Long, destFile: File) {
        input.use { src ->
            FileOutputStream(destFile).use { out ->
                val buffer = ByteArray(16 * 1024)
                var downloaded = 0L
                var read: Int
                while (src.read(buffer).also { read = it } != -1) {
                    out.write(buffer, 0, read)
                    downloaded += read
                    if (totalBytes > 0L) {
                        val pct = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                        _state.value = _state.value.copy(downloadProgress = pct)
                    }
                }
                out.flush()
            }
        }
    }

    private fun launchApkInstaller(apkFile: File) {
        val apkUri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
    }

    private fun showUpdateNotification(update: AvailableUpdate) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            UPDATE_CHANNEL_ID,
            context.getString(R.string.update_notification_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        nm.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            context,
            1001,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_UPDATE, true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val versionLabel = buildString {
            append(update.versionName)
            if (update.commitSha.isNotBlank()) append(" (${update.commitSha})")
        }

        val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Atualização do Dearo Streamings disponível")
            .setContentText("Toque para baixar e instalar $versionLabel")
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, notification)
    }

    private fun extractCommitSha(notes: String): String {
        val regex = Regex("""commit[:\s]+([0-9a-fA-F]{7,40})""", RegexOption.IGNORE_CASE)
        return regex.find(notes)?.groupValues?.getOrNull(1)?.take(7).orEmpty()
    }

    private fun extractVersionCode(notes: String): Int {
        val regex = Regex("""versionCode[:\s]+(\d+)""", RegexOption.IGNORE_CASE)
        return regex.find(notes)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun extractVersionName(notes: String): String {
        val regex = Regex("""versionName[:\s]+([0-9A-Za-z._-]+)""", RegexOption.IGNORE_CASE)
        return regex.find(notes)?.groupValues?.getOrNull(1)?.let { "v$it" }.orEmpty()
    }

    companion object {
        const val UPDATE_CHANNEL_ID = "dearo_updates"
        const val UPDATE_NOTIFICATION_ID = 4202
        const val EXTRA_OPEN_UPDATE = "extra_open_update"
    }
}
