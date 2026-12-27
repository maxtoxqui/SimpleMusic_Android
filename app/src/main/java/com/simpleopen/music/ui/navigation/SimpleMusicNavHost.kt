package com.simpleopen.music.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.simpleopen.music.R
import com.simpleopen.music.ui.album.AlbumDetailScreen
import com.simpleopen.music.ui.artist.ArtistProfileScreen
import com.simpleopen.music.ui.components.MiniPlayer
import com.simpleopen.music.ui.home.HomeScreen
import com.simpleopen.music.ui.library.LibraryScreen
import com.simpleopen.music.ui.mix.SmartMixDetailScreen
import com.simpleopen.music.ui.player.NowPlayingScreen
import com.simpleopen.music.ui.player.PlayerViewModel
import com.simpleopen.music.ui.player.QueueScreen
import com.simpleopen.music.ui.playlist.FavoritesScreen
import com.simpleopen.music.ui.playlist.PlaylistDetailScreen
import com.simpleopen.music.ui.search.SearchScreen
import com.simpleopen.music.ui.settings.ServersScreen
import com.simpleopen.music.ui.settings.SettingsScreen
import com.simpleopen.music.ui.settings.StorageScreen
import com.simpleopen.music.ui.stats.StatsScreen
import com.simpleopen.music.ui.tageditor.TagEditorScreen
import kotlinx.coroutines.launch

private data class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val TOP_LEVEL_DESTINATIONS = listOf(
    TopLevelDestination(
        route = Routes.HOME,
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Rounded.Home,
        unselectedIcon = Icons.Outlined.Home,
    ),
    TopLevelDestination(
        route = Routes.LIBRARY,
        labelRes = R.string.nav_library,
        selectedIcon = Icons.Rounded.LibraryMusic,
        unselectedIcon = Icons.Outlined.LibraryMusic,
    ),
    TopLevelDestination(
        route = Routes.NOW_PLAYING,
        labelRes = R.string.nav_playing,
        selectedIcon = Icons.Rounded.PlayCircle,
        unselectedIcon = Icons.Outlined.PlayCircle,
    ),
    TopLevelDestination(
        route = Routes.QUEUE,
        labelRes = R.string.nav_queue,
        selectedIcon = Icons.AutoMirrored.Rounded.QueueMusic,
        unselectedIcon = Icons.AutoMirrored.Outlined.QueueMusic,
    ),
    TopLevelDestination(
        route = Routes.SEARCH,
        labelRes = R.string.nav_search,
        selectedIcon = Icons.Rounded.Search,
        unselectedIcon = Icons.Outlined.Search,
    ),
)

private val TOP_LEVEL_ROUTES = TOP_LEVEL_DESTINATIONS.map { it.route }.toSet()

@Composable
fun SimpleMusicAppRoot(
    playerViewModel: PlayerViewModel = hiltViewModel(),
) {
    val navController = rememberNavController()
    val hasActiveTrack by playerViewModel.hasActiveTrack.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val resources = LocalContext.current.resources

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val showMessage: (String) -> Unit = remember(scope, snackbarHostState) {
        { message ->
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(message)
            }
        }
    }

    val navigateToTopLevel: (String) -> Unit = remember(navController) {
        { route ->
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val navigateToNowPlaying: () -> Unit = remember(navController) {
        {
            navController.navigate(Routes.NOW_PLAYING) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = false
            }
        }
    }

    val isUtilityRoute = currentRoute in setOf(
        Routes.SETTINGS,
        Routes.SERVERS,
        Routes.STORAGE,
        Routes.TAG_EDITOR_TRACK,
        Routes.TAG_EDITOR_ALBUM,
    )
    val showBottomNavBar = currentRoute in TOP_LEVEL_ROUTES
    val showMiniPlayer = !isUtilityRoute && hasActiveTrack && currentRoute != Routes.NOW_PLAYING

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = if (!showBottomNavBar && !showMiniPlayer) {
                    Modifier.navigationBarsPadding()
                } else {
                    Modifier
                },
            )
        },
        bottomBar = {
            Column {
                AnimatedVisibility(
                    visible = showMiniPlayer,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                ) {
                    val playbackState by playerViewModel.playbackState.collectAsStateWithLifecycle()
                    MiniPlayer(
                        playbackState = playbackState,
                        onOpenNowPlaying = navigateToNowPlaying,
                        onTogglePlayPause = playerViewModel::togglePlayPause,
                        onSkipNext = playerViewModel::skipNext,
                        modifier = if (!showBottomNavBar) {
                            Modifier.navigationBarsPadding()
                        } else {
                            Modifier
                        },
                    )
                }

                if (showBottomNavBar) {
                    NavigationBar {
                        TOP_LEVEL_DESTINATIONS.forEach { destination ->
                            val selected = currentRoute == destination.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (!selected) {
                                        navigateToTopLevel(destination.route)
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) {
                                            destination.selectedIcon
                                        } else {
                                            destination.unselectedIcon
                                        },
                                        contentDescription = stringResource(destination.labelRes),
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(destination.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenServers = { navController.navigate(Routes.SERVERS) },
                    onOpenAlbum = { albumId -> navController.navigate(Routes.albumDetail(albumId)) },
                    onOpenArtist = { artistId -> navController.navigate(Routes.artistDetail(artistId)) },
                    onOpenMix = { mixId -> navController.navigate(Routes.smartMixDetail(mixId)) },
                    onEditTrackTags = { trackId -> navController.navigate(Routes.tagEditorTrack(trackId)) },
                    onShowMessage = showMessage,
                )
            }

            composable(Routes.LIBRARY) {
                LibraryScreen(
                    onOpenAlbum = { albumId -> navController.navigate(Routes.albumDetail(albumId)) },
                    onOpenArtist = { artistId -> navController.navigate(Routes.artistDetail(artistId)) },
                    onOpenPlaylist = { playlistId -> navController.navigate(Routes.playlistDetail(playlistId)) },
                    onOpenFavorites = { navController.navigate(Routes.FAVORITES) },
                    onOpenStats = { navController.navigate(Routes.STATS) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onEditTrackTags = { trackId -> navController.navigate(Routes.tagEditorTrack(trackId)) },
                    onShowMessage = showMessage,
                )
            }

            composable(Routes.NOW_PLAYING) {
                val playbackState by playerViewModel.playbackState.collectAsStateWithLifecycle()
                val lyricsUiState by playerViewModel.lyricsUiState.collectAsStateWithLifecycle()
                NowPlayingScreen(
                    playbackState = playbackState,
                    lyricsUiState = lyricsUiState,
                    onOpenQueue = { navigateToTopLevel(Routes.QUEUE) },
                    onBrowseLibrary = { navigateToTopLevel(Routes.LIBRARY) },
                    onTogglePlayPause = playerViewModel::togglePlayPause,
                    onSeekTo = playerViewModel::seekTo,
                    onSkipPrevious = playerViewModel::skipPrevious,
                    onSkipNext = playerViewModel::skipNext,
                    onToggleShuffle = playerViewModel::toggleShuffle,
                    onCycleRepeatMode = playerViewModel::cycleRepeatMode,
                    onToggleFavorite = playerViewModel::toggleFavorite,
                    onSetSleepTimerMinutes = playerViewModel::setSleepTimerMinutes,
                    onSetSleepTimerEndOfTrack = playerViewModel::setSleepTimerEndOfTrack,
                    onCancelSleepTimer = playerViewModel::cancelSleepTimer,
                    onSetSpeed = playerViewModel::setPlaybackSpeed,
                    onSetPitch = playerViewModel::setPlaybackPitch,
                    onResetSpeedPitch = playerViewModel::resetSpeedAndPitch,
                    onSetLoopA = playerViewModel::setLoopStart,
                    onSetLoopB = playerViewModel::setLoopEnd,
                    onClearLoop = playerViewModel::clearAbLoop,
                    onGoToArtist = { artistId ->
                        navController.navigate(Routes.artistDetail(artistId)) {
                            launchSingleTop = true
                        }
                    },
                    onGoToAlbum = { albumId ->
                        navController.navigate(Routes.albumDetail(albumId)) {
                            launchSingleTop = true
                        }
                    },
                    onEditTrackTags = { trackId ->
                        navController.navigate(Routes.tagEditorTrack(trackId)) {
                            launchSingleTop = true
                        }
                    },
                    onRefreshLyrics = playerViewModel::refreshLyrics,
                    onExportSidecarLrc = playerViewModel::exportCurrentLyricsToSidecar,
                    onExportLrcToUri = playerViewModel::exportCurrentLyricsToUri,
                    suggestedLrcFilename = playerViewModel::suggestedCurrentLrcFilename,
                    onShowMessage = showMessage,
                )
            }

            composable(Routes.QUEUE) {
                val playbackState by playerViewModel.playbackState.collectAsStateWithLifecycle()
                QueueScreen(
                    queue = playbackState.queue,
                    currentIndex = playbackState.currentIndex,
                    onSelectIndex = playerViewModel::skipToQueueIndex,
                    onMoveItem = playerViewModel::moveQueueItem,
                    onRemoveItem = playerViewModel::removeQueueItem,
                    onClearQueue = playerViewModel::clearQueue,
                    onSaveQueueAsPlaylist = { name, description ->
                        playerViewModel.saveQueueAsPlaylist(name, description) {
                            showMessage(resources.getString(R.string.playlist_created_toast, name))
                        }
                    },
                    onBrowseLibrary = { navigateToTopLevel(Routes.LIBRARY) },
                )
            }

            composable(Routes.SEARCH) {
                SearchScreen(
                    onOpenAlbum = { albumId -> navController.navigate(Routes.albumDetail(albumId)) },
                    onOpenArtist = { artistId -> navController.navigate(Routes.artistDetail(artistId)) },
                    onOpenPlaylist = { playlistId -> navController.navigate(Routes.playlistDetail(playlistId)) },
                    onOpenMix = { mixId -> navController.navigate(Routes.smartMixDetail(mixId)) },
                    onEditTrackTags = { trackId -> navController.navigate(Routes.tagEditorTrack(trackId)) },
                    onShowMessage = showMessage,
                )
            }

            composable(
                route = Routes.ALBUM_DETAIL,
                arguments = listOf(
                    navArgument(Routes.ARG_ALBUM_ID) { type = NavType.LongType },
                ),
            ) {
                AlbumDetailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenArtist = { artistId -> navController.navigate(Routes.artistDetail(artistId)) },
                    onEditAlbumTags = { albumId -> navController.navigate(Routes.tagEditorAlbum(albumId)) },
                    onEditTrackTags = { trackId -> navController.navigate(Routes.tagEditorTrack(trackId)) },
                    onShowMessage = showMessage,
                )
            }

            composable(
                route = Routes.ARTIST_DETAIL,
                arguments = listOf(
                    navArgument(Routes.ARG_ARTIST_ID) { type = NavType.LongType },
                ),
            ) {
                ArtistProfileScreen(
                    onBack = { navController.popBackStack() },
                    onOpenAlbum = { albumId -> navController.navigate(Routes.albumDetail(albumId)) },
                    onOpenArtist = { nextArtistId ->
                        navController.navigate(Routes.artistDetail(nextArtistId))
                    },
                    onOpenMix = { mixId -> navController.navigate(Routes.smartMixDetail(mixId)) },
                    onEditTrackTags = { trackId -> navController.navigate(Routes.tagEditorTrack(trackId)) },
                    onShowMessage = showMessage,
                )
            }

            composable(Routes.STATS) {
                StatsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenAlbum = { albumId -> navController.navigate(Routes.albumDetail(albumId)) },
                    onOpenArtist = { artistId -> navController.navigate(Routes.artistDetail(artistId)) },
                    onOpenMix = { mixId -> navController.navigate(Routes.smartMixDetail(mixId)) },
                    onShowMessage = showMessage,
                )
            }

            composable(
                route = Routes.SMART_MIX_DETAIL,
                arguments = listOf(
                    navArgument(Routes.ARG_MIX_ID) { type = NavType.StringType },
                ),
            ) {
                SmartMixDetailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenAlbum = { albumId -> navController.navigate(Routes.albumDetail(albumId)) },
                    onOpenArtist = { artistId -> navController.navigate(Routes.artistDetail(artistId)) },
                    onEditTrackTags = { trackId -> navController.navigate(Routes.tagEditorTrack(trackId)) },
                    onShowMessage = showMessage,
                )
            }

            composable(Routes.FAVORITES) {
                FavoritesScreen(
                    onBack = { navController.popBackStack() },
                    onOpenAlbum = { albumId -> navController.navigate(Routes.albumDetail(albumId)) },
                    onOpenArtist = { artistId -> navController.navigate(Routes.artistDetail(artistId)) },
                    onEditTrackTags = { trackId -> navController.navigate(Routes.tagEditorTrack(trackId)) },
                    onShowMessage = showMessage,
                )
            }

            composable(
                route = Routes.PLAYLIST_DETAIL,
                arguments = listOf(
                    navArgument(Routes.ARG_PLAYLIST_ID) { type = NavType.LongType },
                ),
            ) {
                PlaylistDetailScreen(
                    onBack = { navController.popBackStack() },
                    onShowMessage = showMessage,
                )
            }

            composable(
                route = Routes.TAG_EDITOR_TRACK,
                arguments = listOf(
                    navArgument(Routes.ARG_TAG_TRACK_ID) { type = NavType.LongType },
                ),
            ) {
                TagEditorScreen(
                    onBack = { navController.popBackStack() },
                    onShowMessage = showMessage,
                )
            }

            composable(
                route = Routes.TAG_EDITOR_ALBUM,
                arguments = listOf(
                    navArgument(Routes.ARG_TAG_ALBUM_ID) { type = NavType.LongType },
                ),
            ) {
                TagEditorScreen(
                    onBack = { navController.popBackStack() },
                    onShowMessage = showMessage,
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenServers = { navController.navigate(Routes.SERVERS) },
                    onOpenStorage = { navController.navigate(Routes.STORAGE) },
                )
            }

            composable(Routes.SERVERS) {
                ServersScreen(
                    onBack = { navController.popBackStack() },
                    onShowMessage = showMessage,
                )
            }

            composable(Routes.STORAGE) {
                StorageScreen(
                    onBack = { navController.popBackStack() },
                    onShowMessage = showMessage,
                )
            }
        }
    }
}
