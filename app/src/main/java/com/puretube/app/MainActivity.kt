package com.puretube.app

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.puretube.app.core.shorts.SanitizedUrlResult
import com.puretube.app.domain.model.VideoItem
import com.puretube.app.ui.components.MiniPlayerBar
import com.puretube.app.ui.navigation.Screen
import com.puretube.app.ui.screens.HomeScreen
import com.puretube.app.ui.screens.LibraryScreen
import com.puretube.app.ui.screens.PlayerScreen
import com.puretube.app.ui.screens.SearchScreen
import com.puretube.app.ui.screens.SubscriptionsScreen
import com.puretube.app.ui.theme.PureTubeTheme

class MainActivity : ComponentActivity() {

    private lateinit var app: PureTubeApplication
    private var activeVideo by mutableStateOf<VideoItem?>(null)
    private var isPlayerExpanded by mutableStateOf(false)
    private var isFullscreen by mutableStateOf(false)
    private var isInPipMode by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Mandatory modern Edge-to-Edge display in Android 16
        enableEdgeToEdge()

        app = application as PureTubeApplication

        // Handle incoming deep links (e.g. youtube.com/watch?v=... or youtube.com/shorts/...)
        handleIncomingIntent(intent)

        setContent {
            PureTubeTheme {
                PureTubeMainContent()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val data = intent?.data ?: return
        val url = data.toString()
        val sanitized = app.shortsFilterEngine.sanitizeUrl(url)

        val targetVideoId = when (sanitized) {
            is SanitizedUrlResult.ConvertedShort -> sanitized.videoId
            is SanitizedUrlResult.StandardUrl -> {
                if (url.contains("watch?v=")) {
                    url.substringAfter("watch?v=").substringBefore("&")
                } else if (url.contains("youtu.be/")) {
                    url.substringAfter("youtu.be/").substringBefore("?")
                } else null
            }
        }

        if (targetVideoId != null) {
            activeVideo = VideoItem(
                id = targetVideoId,
                title = "Loaded Video",
                channelId = "",
                channelTitle = "YouTube Channel",
                channelAvatarUrl = "https://ui-avatars.com/api/?name=YouTube&background=E53935&color=fff&bold=true&rounded=true",
                thumbnailUrl = "https://i.ytimg.com/vi/$targetVideoId/hqdefault.jpg",
                durationSeconds = 180,
                durationFormatted = "3:00"
            )
            isPlayerExpanded = true
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Enter Picture-in-Picture automatically when leaving app during playback across BOTH engines
        val isPlaying = app.playerManager.uiState.value.isPlaying
        if (isPlaying && activeVideo != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
    }

    @Composable
    private fun PureTubeMainContent() {
        val navController = rememberNavController()
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route

        // If in PiP mode, show ONLY the player
        if (isInPipMode && activeVideo != null) {
            PlayerScreen(
                video = activeVideo!!,
                playerManager = app.playerManager,
                repository = app.youtubeRepository,
                onRelatedVideoClick = { nextVideo -> activeVideo = nextVideo },
                onToggleFullscreen = {},
                isInPipMode = true
            )
            return
        }

        val showBottomBar = !isFullscreen && (!isPlayerExpanded || activeVideo == null)

        BackHandler(enabled = isFullscreen || isPlayerExpanded) {
            if (isFullscreen) {
                toggleOrientationFullscreen()
            } else if (isPlayerExpanded) {
                // Collapse into Miniplayer instead of killing playback!
                isPlayerExpanded = false
            }
        }

        Scaffold(
            bottomBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // MiniPlayer Bar: Docked directly above Bottom Navigation when video is playing but collapsed
                    if (activeVideo != null && !isPlayerExpanded && !isFullscreen) {
                        MiniPlayerBar(
                            video = activeVideo!!,
                            playerManager = app.playerManager,
                            onExpand = { isPlayerExpanded = true },
                            onClose = {
                                activeVideo = null
                                app.playerManager.togglePlayPause()
                            }
                        )
                    }

                    AnimatedVisibility(
                        visible = showBottomBar,
                        enter = slideInVertically(initialOffsetY = { it }),
                        exit = slideOutVertically(targetOffsetY = { it })
                    ) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            Screen.bottomNavItems.forEach { screen ->
                                val isSelected = currentRoute == screen.route
                                NavigationBarItem(
                                    selected = isSelected,
                                    onClick = {
                                        navController.navigate(screen.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (isSelected) screen.selectedIcon else screen.unselectedIcon,
                                            contentDescription = screen.title
                                        )
                                    },
                                    label = { Text(screen.title) }
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (isFullscreen || isPlayerExpanded) androidx.compose.foundation.layout.PaddingValues() else innerPadding)
            ) {
                // Main Navigation Tabs
                NavHost(
                    navController = navController,
                    startDestination = Screen.Home.route,
                    modifier = Modifier.fillMaxSize()
                ) {
                    composable(Screen.Home.route) {
                        HomeScreen(
                            repository = app.youtubeRepository,
                            onVideoClick = { video ->
                                activeVideo = video
                                isPlayerExpanded = true
                            },
                            onSearchClick = {
                                navController.navigate(Screen.Search.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        )
                    }

                    composable(Screen.Subscriptions.route) {
                        SubscriptionsScreen(
                            repository = app.youtubeRepository,
                            onVideoClick = { video ->
                                activeVideo = video
                                isPlayerExpanded = true
                            }
                        )
                    }

                    composable(Screen.Search.route) {
                        SearchScreen(
                            repository = app.youtubeRepository,
                            onVideoClick = { video ->
                                activeVideo = video
                                isPlayerExpanded = true
                            },
                            onBackClick = {
                                navController.navigate(Screen.Home.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        )
                    }

                    composable(Screen.Library.route) {
                        LibraryScreen(
                            repository = app.youtubeRepository,
                            authManager = app.googleAuthManager,
                            onVideoClick = { video ->
                                activeVideo = video
                                isPlayerExpanded = true
                            }
                        )
                    }
                }

                // Expanded Full-Screen Video Player Overlay
                if (activeVideo != null && isPlayerExpanded) {
                    PlayerScreen(
                        video = activeVideo!!,
                        playerManager = app.playerManager,
                        repository = app.youtubeRepository,
                        onRelatedVideoClick = { nextVideo -> activeVideo = nextVideo },
                        onToggleFullscreen = {
                            toggleOrientationFullscreen()
                        },
                        isInPipMode = false,
                        isFullscreen = isFullscreen
                    )
                }
            }
        }
    }

    private fun toggleOrientationFullscreen() {
        isFullscreen = !isFullscreen
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        if (isFullscreen) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
            insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}
