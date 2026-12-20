package com.teleflix.app

import android.content.Context
import com.teleflix.app.cast.CastCoordinator
import com.teleflix.app.cast.DlnaCastManager
import com.teleflix.app.cast.GoogleCastManager
import com.teleflix.app.data.ai.GeminiTitleResolver
import com.teleflix.app.data.livetv.LiveTvRepository
import com.teleflix.app.data.local.TeleFlixDatabase
import com.teleflix.app.data.prefs.UserSettingsRepository
import com.teleflix.app.data.sync.CatalogSyncRepository
import com.teleflix.app.data.telegram.TelegramClientManager
import com.teleflix.app.data.tmdb.TmdbEnricher
import com.teleflix.app.streaming.LocalStreamingServer
import com.teleflix.app.update.AppUpdateManager
import com.teleflix.app.update.UpdateCheckWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    val settingsRepository = UserSettingsRepository(appContext)
    val database = TeleFlixDatabase.build(appContext)
    val channelDao = database.channelDao()
    val catalogDao = database.catalogDao()

    val telegramClient = TelegramClientManager(appContext)
    val tmdbEnricher = TmdbEnricher(okHttpClient)
    val geminiTitleResolver = GeminiTitleResolver(okHttpClient)
    val liveTvRepository = LiveTvRepository(okHttpClient, settingsRepository)

    val syncRepository = CatalogSyncRepository(
        channelDao = channelDao,
        catalogDao = catalogDao,
        telegramClient = telegramClient,
        tmdbEnricher = tmdbEnricher,
        geminiTitleResolver = geminiTitleResolver,
        settingsRepository = settingsRepository,
    )

    val localStreamingServer = LocalStreamingServer(
        context = appContext,
        telegramClient = telegramClient,
        onFileIdResolved = { sourceId, newFileId ->
            appScope.launch { catalogDao.updateTelegramFileId(sourceId, newFileId) }
        },
    )

    private val dlnaCastManager = DlnaCastManager(appContext, okHttpClient)
    private val googleCastManager = GoogleCastManager(appContext)

    val updateManager = AppUpdateManager(
        context = appContext,
        okHttpClient = okHttpClient,
        settingsRepository = settingsRepository,
    )

    val castCoordinator = CastCoordinator(
        context = appContext,
        localServer = localStreamingServer,
        dlnaManager = dlnaCastManager,
        googleCastManager = googleCastManager,
        ensureServerStarted = ::ensureLocalServerStarted,
    )

    @Synchronized
    fun ensureLocalServerStarted() {
        if (!localStreamingServer.isAlive) {
            runCatching { localStreamingServer.start(5_000, false) }
        }
    }

    fun bootstrap() {
        castCoordinator.initialize()
        UpdateCheckWorker.schedule(appContext)
        appScope.launch {
            val settings = settingsRepository.getSettings()
            if (settings.hasTelegramCredentials) {
                telegramClient.initialize(settings.telegramApiId, settings.telegramApiHash)
            }
            // Enforce user's max cache preference silently on launch
            telegramClient.clearVideoCache(keepMaxMb = settings.maxCacheMb)
            if (settings.autoCheckUpdates) {
                updateManager.checkForUpdates(notifyIfAvailable = true, userInitiated = false)
            }
        }
    }
}
