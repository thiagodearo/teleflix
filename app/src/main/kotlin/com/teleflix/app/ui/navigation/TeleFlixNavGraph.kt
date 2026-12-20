package com.teleflix.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.teleflix.app.AppContainer
import com.teleflix.app.cast.ActiveCastProtocol
import com.teleflix.app.data.telegram.TelegramAuthUiState
import com.teleflix.app.ui.screens.auth.AuthScreen
import com.teleflix.app.ui.screens.cast.CastMediaRequest
import com.teleflix.app.ui.screens.cast.CastPickerSheet
import com.teleflix.app.ui.screens.channels.ChannelsScreen
import com.teleflix.app.ui.screens.detail.DetailScreen
import com.teleflix.app.ui.screens.home.HomeScreen
import com.teleflix.app.ui.screens.player.LivePlayerScreen
import com.teleflix.app.ui.screens.player.PlayerScreen
import com.teleflix.app.ui.screens.reader.PdfReaderScreen
import com.teleflix.app.ui.screens.search.SearchScreen
import com.teleflix.app.ui.screens.settings.SettingsScreen
import com.teleflix.app.ui.screens.setup.SetupScreen
import com.teleflix.app.ui.theme.TeleFlixColors
import kotlinx.coroutines.launch
import java.net.URLDecoder
import java.net.URLEncoder

private object Routes {
    const val SETUP = "setup"
    const val AUTH = "auth"
    const val HOME = "home"
    const val SEARCH = "search"
    const val CHANNELS = "channels"
    const val SETTINGS = "settings"
    const val DETAIL = "detail/{titleId}"
    const val PLAYER = "player/{sourceId}"
    const val LIVE_PLAYER = "live_player/{channelId}"
    const val READER = "reader/{sourceId}"

    fun detail(titleId: String): String = "detail/${URLEncoder.encode(titleId, "UTF-8")}"
    fun player(sourceId: String): String = "player/${URLEncoder.encode(sourceId, "UTF-8")}"
    fun livePlayer(channelId: String): String = "live_player/${URLEncoder.encode(channelId, "UTF-8")}"
    fun reader(sourceId: String): String = "reader/${URLEncoder.encode(sourceId, "UTF-8")}"
}

private data class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val topLevelTabs = listOf(
    BottomTab(Routes.HOME, "Início", Icons.Default.Home),
    BottomTab(Routes.SEARCH, "Buscar", Icons.Default.Search),
    BottomTab(Routes.CHANNELS, "Canais", Icons.Default.Subscriptions),
    BottomTab(Routes.SETTINGS, "Ajustes", Icons.Default.Settings),
)

@Composable
fun TeleFlixNavHost(container: AppContainer) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val settingsState by container.settingsRepository.settingsFlow.collectAsState(initial = null)
    val authState by container.telegramClient.authState.collectAsState()
    val activeCast by container.castCoordinator.activeCast.collectAsState()
    val updateState by container.updateManager.state.collectAsState()

    var showCastSheet by remember { mutableStateOf(false) }
    var castMediaRequest by remember { mutableStateOf<CastMediaRequest?>(null) }

    val settings = settingsState
    if (settings == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(TeleFlixColors.Background),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = TeleFlixColors.PrimaryRed)
        }
        return
    }

    val startDestination = remember {
        when {
            !settings.hasTelegramCredentials -> Routes.SETUP
            authState !is TelegramAuthUiState.Ready -> Routes.AUTH
            else -> Routes.HOME
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomChrome = currentRoute in topLevelTabs.map { it.route }

    fun navigateToTab(route: String) {
        if (currentRoute == route) return
        if (route == Routes.HOME) {
            val popped = navController.popBackStack(Routes.HOME, inclusive = false)
            if (!popped) {
                navController.navigate(Routes.HOME) {
                    popUpTo(0) { inclusive = true }
                    launchSingleTop = true
                }
            }
        } else {
            navController.navigate(route) {
                popUpTo(Routes.HOME) {
                    inclusive = false
                    saveState = false
                }
                launchSingleTop = true
                restoreState = false
            }
        }
    }

    LaunchedEffect(showCastSheet) {
        if (!showCastSheet) castMediaRequest = null
    }

    Scaffold(
        containerColor = TeleFlixColors.Background,
        bottomBar = {
            if (showBottomChrome) {
                Column {
                    if (activeCast.protocol != ActiveCastProtocol.NONE) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(TeleFlixColors.SurfaceElevated)
                                .clickable { showCastSheet = true }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Default.Cast, contentDescription = null, tint = TeleFlixColors.PrimaryRed)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeCast.deviceName,
                                    color = TeleFlixColors.PrimaryRed,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = activeCast.mediaTitle,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { container.castCoordinator.togglePlayPause() }) {
                                Icon(
                                    if (activeCast.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "Play/Pause",
                                    tint = Color.White,
                                )
                            }
                            IconButton(onClick = { container.castCoordinator.stopAll() }) {
                                Icon(Icons.Default.Stop, contentDescription = "Parar", tint = Color.White)
                            }
                        }
                    }

                    NavigationBar(containerColor = TeleFlixColors.Surface) {
                        topLevelTabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = { navigateToTab(tab.route) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, fontSize = 11.sp) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Color.White,
                                    selectedTextColor = Color.White,
                                    unselectedIconColor = TeleFlixColors.TextMuted,
                                    unselectedTextColor = TeleFlixColors.TextMuted,
                                    indicatorColor = TeleFlixColors.PrimaryRed.copy(alpha = 0.25f),
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (showBottomChrome) innerPadding.calculateBottomPadding() else 0.dp),
        ) {
            composable(Routes.SETUP) {
                SetupScreen(
                    container = container,
                    onCompleted = {
                        navController.navigate(Routes.AUTH) {
                            popUpTo(Routes.SETUP) { inclusive = true }
                        }
                    },
                )
            }

            composable(Routes.AUTH) {
                AuthScreen(
                    container = container,
                    onAuthenticated = {
                        navController.navigate(Routes.HOME) {
                            popUpTo(0) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                    onEditKeys = {
                        navController.navigate(Routes.SETUP) {
                            popUpTo(0) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(Routes.HOME) {
                HomeScreen(
                    container = container,
                    onOpenDetail = { titleId -> navController.navigate(Routes.detail(titleId)) },
                    onPlaySource = { sourceId -> navController.navigate(Routes.player(sourceId)) },
                    onOpenDocument = { sourceId -> navController.navigate(Routes.reader(sourceId)) },
                    onPlayLiveChannel = { channelId -> navController.navigate(Routes.livePlayer(channelId)) },
                    onOpenChannels = { navigateToTab(Routes.CHANNELS) },
                    onOpenCast = {
                        castMediaRequest = null
                        showCastSheet = true
                    },
                )
            }

            composable(Routes.SEARCH) {
                SearchScreen(
                    container = container,
                    onOpenDetail = { titleId -> navController.navigate(Routes.detail(titleId)) },
                )
            }

            composable(Routes.CHANNELS) {
                ChannelsScreen(container = container)
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    container = container,
                    onLoggedOut = {
                        navController.navigate(Routes.AUTH) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }

            composable(
                route = Routes.DETAIL,
                arguments = listOf(navArgument("titleId") { type = NavType.StringType }),
            ) { entry ->
                val encoded = entry.arguments?.getString("titleId").orEmpty()
                val titleId = URLDecoder.decode(encoded, "UTF-8")
                DetailScreen(
                    container = container,
                    titleId = titleId,
                    onBack = { navController.popBackStack() },
                    onPlaySource = { sourceId -> navController.navigate(Routes.player(sourceId)) },
                    onOpenDocument = { sourceId -> navController.navigate(Routes.reader(sourceId)) },
                    onCastRequest = { req ->
                        castMediaRequest = req
                        showCastSheet = true
                    },
                )
            }

            composable(
                route = Routes.LIVE_PLAYER,
                arguments = listOf(navArgument("channelId") { type = NavType.StringType }),
            ) { entry ->
                val encoded = entry.arguments?.getString("channelId").orEmpty()
                val channelId = URLDecoder.decode(encoded, "UTF-8")
                LivePlayerScreen(
                    container = container,
                    channelId = channelId,
                    onBack = { navController.popBackStack() },
                    onCastRequest = { req ->
                        castMediaRequest = req
                        showCastSheet = true
                    },
                )
            }

            composable(
                route = Routes.READER,
                arguments = listOf(navArgument("sourceId") { type = NavType.StringType }),
            ) { entry ->
                val encoded = entry.arguments?.getString("sourceId").orEmpty()
                val sourceId = URLDecoder.decode(encoded, "UTF-8")
                PdfReaderScreen(
                    container = container,
                    sourceId = sourceId,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.PLAYER,
                arguments = listOf(navArgument("sourceId") { type = NavType.StringType }),
            ) { entry ->
                val encoded = entry.arguments?.getString("sourceId").orEmpty()
                val sourceId = URLDecoder.decode(encoded, "UTF-8")
                PlayerScreen(
                    container = container,
                    sourceId = sourceId,
                    onBack = { navController.popBackStack() },
                    onSwitchSource = { nextId ->
                        navController.navigate(Routes.player(nextId)) {
                            popUpTo(Routes.PLAYER) { inclusive = true }
                        }
                    },
                    onCastRequest = { req ->
                        castMediaRequest = req
                        showCastSheet = true
                    },
                )
            }
        }
    }

    if (showCastSheet) {
        CastPickerSheet(
            castCoordinator = container.castCoordinator,
            mediaRequest = castMediaRequest,
            onDismiss = { showCastSheet = false },
        )
    }

    val pendingUpdate = updateState.availableUpdate
    if (pendingUpdate != null && pendingUpdate.updateKey != updateState.dismissedUpdateKey) {
        AlertDialog(
            onDismissRequest = {
                if (!updateState.isDownloading) container.updateManager.dismissDialogForCurrentUpdate()
            },
            containerColor = TeleFlixColors.Surface,
            titleContentColor = TeleFlixColors.TextPrimary,
            textContentColor = TeleFlixColors.TextSecondary,
            title = {
                Text(
                    text = "Nova atualização disponível!",
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val label = buildString {
                        append(pendingUpdate.versionName)
                        if (pendingUpdate.commitSha.isNotBlank()) append(" (${pendingUpdate.commitSha})")
                    }
                    Text("Uma nova versão do Dearo Streamings ($label) foi publicada no GitHub.")
                    if (updateState.isDownloading) {
                        LinearProgressIndicator(
                            progress = { updateState.downloadProgress },
                            modifier = Modifier.fillMaxWidth(),
                            color = TeleFlixColors.PrimaryRed,
                        )
                        Text(
                            text = "Baixando APK... ${(updateState.downloadProgress * 100).toInt()}%",
                            fontSize = 12.sp,
                            color = TeleFlixColors.TextPrimary,
                        )
                    } else if (!updateState.statusMessage.isNullOrBlank()) {
                        Text(updateState.statusMessage!!, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch { container.updateManager.downloadAndInstall(pendingUpdate) }
                    },
                    enabled = !updateState.isDownloading,
                    colors = ButtonDefaults.buttonColors(containerColor = TeleFlixColors.PrimaryRed),
                ) {
                    Text(if (updateState.isDownloading) "Baixando..." else "Baixar e instalar")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { container.updateManager.dismissDialogForCurrentUpdate() },
                    enabled = !updateState.isDownloading,
                ) {
                    Text("Depois", color = TeleFlixColors.TextSecondary)
                }
            },
        )
    }
}
