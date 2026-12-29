package org.hackertube.android

import android.Manifest
import android.app.PictureInPictureParams
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import org.hackertube.android.player.PlayerController
import org.hackertube.android.ui.components.HackerTubeWordmark
import org.hackertube.android.ui.components.HtIcons
import org.hackertube.android.ui.components.MiniPlayer
import org.hackertube.android.ui.screens.AboutScreen
import org.hackertube.android.ui.screens.CategoriesScreen
import org.hackertube.android.ui.screens.DownloadsScreen
import org.hackertube.android.ui.screens.HomeScreen
import org.hackertube.android.ui.screens.LibraryScreen
import org.hackertube.android.ui.screens.PlaylistDetailScreen
import org.hackertube.android.ui.screens.PlaylistsScreen
import org.hackertube.android.ui.screens.ScopedVideoListScreen
import org.hackertube.android.ui.screens.SearchScreen
import org.hackertube.android.ui.screens.SettingsScreen
import org.hackertube.android.ui.screens.WatchScreen
import org.hackertube.android.ui.theme.HackerTubeTheme
import org.hackertube.android.ui.theme.LocalHtColors
import org.hackertube.android.ui.viewmodel.DownloadsViewModel
import org.hackertube.android.ui.viewmodel.ExploreViewModel
import org.hackertube.android.ui.viewmodel.HomeViewModel
import org.hackertube.android.ui.viewmodel.LibraryViewModel
import org.hackertube.android.ui.viewmodel.SearchViewModel
import org.hackertube.android.ui.viewmodel.SettingsViewModel
import org.hackertube.android.ui.viewmodel.WatchViewModel
import org.hackertube.data.model.ThemeMode
import org.hackertube.data.settings.SettingsStore
import org.hackertube.extractor.VideoExtractor
import org.koin.android.ext.android.inject
import org.koin.androidx.compose.koinViewModel

@OptIn(UnstableApi::class)
class MainActivity : ComponentActivity() {
    private val settingsStore: SettingsStore by inject()
    private val playerController: PlayerController by inject()
    private val extractor: VideoExtractor by inject()

    private var deepLinkVideoId by mutableStateOf<String?>(null)
    private var isInPipMode by mutableStateOf(false)
    private var canAutoEnterPip = false
    private var currentPipAspect = 16f / 9f
    private var lastCrashReport by mutableStateOf<String?>(null)

    private val notifPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    @kotlin.OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lastCrashReport = HackerTubeApp.readLastCrash(filesDir)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        handleIncomingIntent(intent)

        // Dynamically update auto-enter PiP params and video aspect ratio.
        lifecycleScope.launch {
            combine(playerController.state, settingsStore.settingsFlow) { pState, prefs ->
                val enabled = prefs.autoEnterPip && pState.isPlaying && !pState.audioOnly && pState.currentVid != null
                enabled to pState.videoAspectRatio
            }.collect { (enabled, ratio) ->
                canAutoEnterPip = enabled
                currentPipAspect = ratio
                updatePipParams(enabled, ratio)
            }
        }

        setContent {
            val widthClass = calculateWindowSizeClass(this).widthSizeClass
            val settings by settingsStore.settingsFlow.collectAsState(initial = org.hackertube.data.settings.AppSettings())
            HackerTubeTheme(themeMode = settings.themeMode, dynamicColor = settings.dynamicColor) {
                HackerTubeRoot(
                    widthClass = widthClass,
                    isInPipMode = isInPipMode,
                    initialDeepLinkVid = deepLinkVideoId,
                    onConsumeDeepLink = { deepLinkVideoId = null },
                    onToggleTheme = {
                        val next = when (settings.themeMode) {
                            ThemeMode.DARK, ThemeMode.OLED -> ThemeMode.LIGHT
                            else -> ThemeMode.DARK
                        }
                        lifecycleScope.launch {
                            settingsStore.update { it.copy(themeMode = next) }
                        }
                    },
                    onEnterPip = { enterVideoPip() },
                    settings = settings
                )
                lastCrashReport?.let { report ->
                    AlertDialog(
                        onDismissRequest = {
                            HackerTubeApp.clearLastCrash(filesDir)
                            lastCrashReport = null
                        },
                        title = { Text("Previous crash detected") },
                        text = { Text("HackerTube saved the last crash log locally so you can copy or report it on GitHub.") },
                        confirmButton = {
                            Button(
                                onClick = {
                                    getSystemService(ClipboardManager::class.java)
                                        ?.setPrimaryClip(ClipData.newPlainText("HackerTube Crash Log", report))
                                    try {
                                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("${DeveloperInfo.REPO_URL}/issues/new")))
                                    } catch (_: Exception) {
                                    }
                                    HackerTubeApp.clearLastCrash(filesDir)
                                    lastCrashReport = null
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = LocalHtColors.current.accent)
                            ) { Text("Copy & Report") }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                getSystemService(ClipboardManager::class.java)
                                    ?.setPrimaryClip(ClipData.newPlainText("HackerTube Crash Log", report))
                                HackerTubeApp.clearLastCrash(filesDir)
                                lastCrashReport = null
                            }) { Text("Copy & Dismiss") }
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val data = intent?.dataString ?: return
        extractor.extractVideoId(data)?.let { vid -> deepLinkVideoId = vid }
    }

    private fun buildPipParams(autoEnter: Boolean, aspectRatio: Float): PictureInPictureParams {
        val clamped = org.hackertube.android.util.clampPipAspectRatio(
            (aspectRatio * 1000f).toInt().coerceAtLeast(1),
            1000
        )
        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational((clamped * 1000f).toInt(), 1000))
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(autoEnter)
                }
            }
            .build()
    }

    private fun updatePipParams(autoEnter: Boolean, aspectRatio: Float) {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        try {
            setPictureInPictureParams(buildPipParams(autoEnter, aspectRatio))
        } catch (_: Exception) {
        }
    }

    private fun enterVideoPip() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        try {
            enterPictureInPictureMode(buildPipParams(canAutoEnterPip, currentPipAspect))
        } catch (_: Exception) {
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && canAutoEnterPip) {
            enterVideoPip()
        }
    }
}

private data class NavTab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)
private val TOP_LEVEL_ROUTES = setOf("home", "categories", "playlists", "library", "settings")

@OptIn(UnstableApi::class)
@Composable
private fun HackerTubeRoot(
    widthClass: WindowWidthSizeClass,
    isInPipMode: Boolean,
    initialDeepLinkVid: String?,
    onConsumeDeepLink: () -> Unit,
    onToggleTheme: () -> Unit,
    onEnterPip: () -> Unit,
    settings: org.hackertube.data.settings.AppSettings
) {
    val colors = LocalHtColors.current
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: "home"
    val playerController: PlayerController = org.koin.compose.koinInject()
    val playerState by playerController.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = androidx.compose.runtime.rememberCoroutineScope()
    val showMessage: (String) -> Unit = remember(snackbarHostState, uiScope) {
        { msg ->
            uiScope.launch {
                snackbarHostState.showSnackbar(msg)
            }
        }
    }

    val homeVm: HomeViewModel = koinViewModel()
    val exploreVm: ExploreViewModel = koinViewModel()
    val searchVm: SearchViewModel = koinViewModel()
    val libraryVm: LibraryViewModel = koinViewModel()
    val downloadsVm: DownloadsViewModel = koinViewModel()
    val settingsVm: SettingsViewModel = koinViewModel()
    var homeScrollTick by remember { mutableIntStateOf(0) }

    val quickToast by homeVm.quickToast.collectAsState()
    LaunchedEffect(quickToast) {
        quickToast?.let {
            snackbarHostState.showSnackbar(it)
            homeVm.consumeToast()
        }
    }

    LaunchedEffect(initialDeepLinkVid) {
        if (!initialDeepLinkVid.isNullOrBlank()) {
            navController.navigate("watch/${Uri.encode(initialDeepLinkVid)}") {
                launchSingleTop = true
            }
            onConsumeDeepLink()
        }
    }

    val isCompact = widthClass == WindowWidthSizeClass.Compact
    val gridColumns = when (widthClass) {
        WindowWidthSizeClass.Compact -> 1
        WindowWidthSizeClass.Medium -> 2
        else -> 3
    }

    val tabs = listOf(
        NavTab("home", "Home", HtIcons.Home),
        NavTab("categories", "Topics", HtIcons.Categories),
        NavTab("playlists", "Playlists", HtIcons.Playlists),
        NavTab("library", "Library", HtIcons.Library),
        NavTab("settings", "Settings", HtIcons.Settings)
    )
    val isWatch = currentRoute.startsWith("watch/")
    val isSearch = currentRoute.startsWith("search")
    val showTopBar = !isInPipMode && !isWatch && !isSearch && !currentRoute.startsWith("about") && !currentRoute.startsWith("downloads") && !currentRoute.startsWith("area/") && !currentRoute.startsWith("category/") && !currentRoute.startsWith("playlist/") && !currentRoute.startsWith("longs")
    val showBottomOrRail = !isInPipMode && !isWatch && !isSearch

    val rootMod = if (isInPipMode) {
        Modifier.fillMaxSize().background(colors.bg)
    } else {
        Modifier.fillMaxSize().background(colors.bg).windowInsetsPadding(WindowInsets.safeDrawing)
    }
    Row(modifier = rootMod) {
        if (!isCompact && showBottomOrRail) {
            NavigationRail(
                containerColor = colors.bg,
                modifier = Modifier.fillMaxHeight()
            ) {
                Spacer(Modifier.height(8.dp))
                tabs.forEach { tab ->
                    val selected = currentRoute == tab.route
                    NavigationRailItem(
                        selected = selected,
                        onClick = {
                            if (selected && tab.route == "home") {
                                homeScrollTick++
                            } else {
                                navController.navigate(tab.route) {
                                    popUpTo("home") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label, modifier = Modifier.size(22.dp)) },
                        label = { Text(tab.label) },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = colors.accent,
                            selectedTextColor = colors.accent,
                            indicatorColor = colors.bg2,
                            unselectedIconColor = colors.muted,
                            unselectedTextColor = colors.muted
                        )
                    )
                }
            }
        }

        Scaffold(
            modifier = Modifier.weight(1f),
            containerColor = colors.bg,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                if (showTopBar) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(56.dp).background(colors.bg).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HackerTubeWordmark()
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { navController.navigate("search") }) {
                            Icon(HtIcons.Search, contentDescription = "Search", tint = colors.text)
                        }
                        IconButton(onClick = { navController.navigate("downloads") }) {
                            Icon(HtIcons.Download, contentDescription = "Downloads", tint = colors.text)
                        }
                        IconButton(onClick = onToggleTheme) {
                            Icon(HtIcons.Theme, contentDescription = "Toggle theme", tint = colors.text)
                        }
                        IconButton(onClick = { navController.navigate("about") }) {
                            Icon(HtIcons.Info, contentDescription = "About", tint = colors.text)
                        }
                    }
                }
            },
            bottomBar = {
                Column {
                    if (!isInPipMode && !isWatch && playerState.currentVid != null) {
                        MiniPlayer(
                            playerState = playerState,
                            progressFlow = playerController.progress,
                            onExpand = {
                                playerState.currentVid?.let { vid ->
                                    navController.navigate("watch/${Uri.encode(vid)}")
                                }
                            },
                            onTogglePlay = { playerController.togglePlayPause() },
                            onClose = { playerController.dismissMiniPlayer() }
                        )
                    }
                    if (isCompact && showBottomOrRail) {
                        NavigationBar(containerColor = colors.bg, tonalElevation = 0.dp) {
                            tabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        if (selected && tab.route == "home") {
                                            homeScrollTick++
                                        } else {
                                            navController.navigate(tab.route) {
                                                popUpTo("home") { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    },
                                    icon = { Icon(tab.icon, contentDescription = tab.label, modifier = Modifier.size(22.dp)) },
                                    label = { Text(tab.label, maxLines = 1) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = colors.accent,
                                        selectedTextColor = colors.accent,
                                        indicatorColor = colors.bg2,
                                        unselectedIconColor = colors.muted,
                                        unselectedTextColor = colors.muted
                                    )
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().background(colors.bg).padding(innerPadding)) {
                NavHost(
                    navController = navController,
                    startDestination = "home",
                    enterTransition = {
                        val isTabSwitch = initialState.destination.route in TOP_LEVEL_ROUTES &&
                            targetState.destination.route in TOP_LEVEL_ROUTES
                        if (isTabSwitch) {
                            fadeIn(animationSpec = tween(160, easing = FastOutSlowInEasing))
                        } else {
                            slideInHorizontally(
                                animationSpec = tween(240, easing = FastOutSlowInEasing),
                                initialOffsetX = { it / 6 }
                            ) + fadeIn(animationSpec = tween(200, easing = FastOutSlowInEasing))
                        }
                    },
                    exitTransition = {
                        val isTabSwitch = initialState.destination.route in TOP_LEVEL_ROUTES &&
                            targetState.destination.route in TOP_LEVEL_ROUTES
                        if (isTabSwitch) {
                            fadeOut(animationSpec = tween(140, easing = FastOutSlowInEasing))
                        } else {
                            slideOutHorizontally(
                                animationSpec = tween(240, easing = FastOutSlowInEasing),
                                targetOffsetX = { -it / 12 }
                            ) + fadeOut(animationSpec = tween(180, easing = FastOutSlowInEasing))
                        }
                    },
                    popEnterTransition = {
                        val isTabSwitch = initialState.destination.route in TOP_LEVEL_ROUTES &&
                            targetState.destination.route in TOP_LEVEL_ROUTES
                        if (isTabSwitch) {
                            fadeIn(animationSpec = tween(160, easing = FastOutSlowInEasing))
                        } else {
                            slideInHorizontally(
                                animationSpec = tween(240, easing = FastOutSlowInEasing),
                                initialOffsetX = { -it / 12 }
                            ) + fadeIn(animationSpec = tween(200, easing = FastOutSlowInEasing))
                        }
                    },
                    popExitTransition = {
                        val isTabSwitch = initialState.destination.route in TOP_LEVEL_ROUTES &&
                            targetState.destination.route in TOP_LEVEL_ROUTES
                        if (isTabSwitch) {
                            fadeOut(animationSpec = tween(140, easing = FastOutSlowInEasing))
                        } else {
                            slideOutHorizontally(
                                animationSpec = tween(240, easing = FastOutSlowInEasing),
                                targetOffsetX = { it / 5 }
                            ) + fadeOut(animationSpec = tween(180, easing = FastOutSlowInEasing))
                        }
                    }
                ) {
                    composable("home") {
                        HomeScreen(homeVm, gridColumns, scrollToTopTick = homeScrollTick, onOpenVideo = { vid -> navController.navigate("watch/${Uri.encode(vid)}") })
                    }
                    composable("categories") {
                        CategoriesScreen(
                            exploreVm,
                            onOpenArea = { id -> navController.navigate("area/${Uri.encode(id)}") },
                            onOpenCategory = { id -> navController.navigate("category/${Uri.encode(id)}") },
                            onOpenLongs = { navController.navigate("longs") }
                        )
                    }
                    composable("longs") {
                        ScopedVideoListScreen(
                            loadKey = "longs",
                            title = "Longs",
                            subtitle = "Every video over an hour. The opposite of Shorts.",
                            vm = exploreVm,
                            columns = gridColumns,
                            thumbnailSource = settings.thumbnailSource,
                            onOpenVideo = { vid -> navController.navigate("watch/${Uri.encode(vid)}") },
                            onBack = { navController.popBackStack() },
                            onLoad = { exploreVm.loadLongs() },
                            onApplyFilter = { exploreVm.loadLongs(it) }
                        )
                    }
                    composable("area/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
                        val id = entry.arguments?.getString("id").orEmpty()
                        val curArea by exploreVm.currentArea.collectAsState()
                        val matchedArea = curArea?.takeIf { it.area.id == id }
                        ScopedVideoListScreen(
                            loadKey = "area:$id",
                            title = matchedArea?.area?.name ?: id,
                            subtitle = matchedArea?.let { "${it.area.videoCount} videos" },
                            vm = exploreVm,
                            columns = gridColumns,
                            thumbnailSource = settings.thumbnailSource,
                            subCategories = matchedArea?.categories?.map { it.id to it.name }.orEmpty(),
                            onOpenCategory = { cid -> navController.navigate("category/${Uri.encode(cid)}") },
                            onOpenVideo = { vid -> navController.navigate("watch/${Uri.encode(vid)}") },
                            onBack = { navController.popBackStack() },
                            onLoad = { exploreVm.loadArea(id) },
                            onApplyFilter = { exploreVm.loadArea(id, it) }
                        )
                    }
                    composable("category/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
                        val id = entry.arguments?.getString("id").orEmpty()
                        val curCat by exploreVm.currentCategory.collectAsState()
                        val matchedCat = curCat?.takeIf { it.second.id == id }
                        ScopedVideoListScreen(
                            loadKey = "category:$id",
                            title = matchedCat?.second?.name ?: id,
                            subtitle = matchedCat?.first?.name,
                            vm = exploreVm,
                            columns = gridColumns,
                            thumbnailSource = settings.thumbnailSource,
                            onOpenVideo = { vid -> navController.navigate("watch/${Uri.encode(vid)}") },
                            onBack = { navController.popBackStack() },
                            onLoad = { exploreVm.loadCategory(id) },
                            onApplyFilter = { exploreVm.loadCategory(id, it) }
                        )
                    }
                    composable("playlists") {
                        PlaylistsScreen(
                            exploreVm,
                            columns = gridColumns,
                            onOpenPlaylist = { slug -> navController.navigate("playlist/${Uri.encode(slug)}") }
                        )
                    }
                    composable("playlist/{slug}", arguments = listOf(navArgument("slug") { type = NavType.StringType })) { entry ->
                        val slug = entry.arguments?.getString("slug").orEmpty()
                        PlaylistDetailScreen(
                            slug = slug,
                            vm = exploreVm,
                            thumbnailSource = settings.thumbnailSource,
                            onOpenVideo = { vid, plSlug -> navController.navigate("watch/${Uri.encode(vid)}?pl=${Uri.encode(plSlug)}") },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("search") {
                        SearchScreen(
                            searchVm,
                            settings.thumbnailSource,
                            onOpenVideo = { vid -> navController.navigate("watch/${Uri.encode(vid)}") },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(
                        "watch/{vid}?pl={pl}",
                        arguments = listOf(
                            navArgument("vid") { type = NavType.StringType },
                            navArgument("pl") { type = NavType.StringType; nullable = true; defaultValue = null }
                        )
                    ) { entry ->
                        val vid = entry.arguments?.getString("vid").orEmpty()
                        val pl = entry.arguments?.getString("pl")
                        val watchVm: WatchViewModel = koinViewModel(viewModelStoreOwner = entry)
                        WatchScreen(
                            vid = vid,
                            playlistSlug = pl,
                            vm = watchVm,
                            isExpanded = widthClass == WindowWidthSizeClass.Expanded,
                            isInPipMode = isInPipMode,
                            onShowMessage = showMessage,
                            onOpenVideo = { nextVid -> navController.navigate("watch/${Uri.encode(nextVid)}") },
                            onOpenCategory = { cid -> navController.navigate("category/${Uri.encode(cid)}") },
                            onEnterPip = onEnterPip,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("library") {
                        LibraryScreen(
                            libraryVm,
                            settings.thumbnailSource,
                            onShowMessage = showMessage,
                            onOpenVideo = { vid -> navController.navigate("watch/${Uri.encode(vid)}") },
                            onOpenDownloads = { navController.navigate("downloads") }
                        )
                    }
                    composable("downloads") {
                        DownloadsScreen(
                            downloadsVm,
                            onShowMessage = showMessage,
                            onOpenVideo = { vid -> navController.navigate("watch/${Uri.encode(vid)}") },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("settings") {
                        SettingsScreen(
                            settingsVm,
                            onShowMessage = showMessage,
                            onOpenAbout = { navController.navigate("about") }
                        )
                    }
                    composable("about") {
                        AboutScreen(
                            onShowMessage = showMessage,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
