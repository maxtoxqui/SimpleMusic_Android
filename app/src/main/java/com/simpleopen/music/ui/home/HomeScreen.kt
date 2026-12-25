package com.simpleopen.music.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simpleopen.music.R
import com.simpleopen.music.data.repository.SmartMixRepository
import com.simpleopen.music.domain.model.ListeningStatsSummary
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.domain.model.SmartMix
import com.simpleopen.music.domain.model.StatsPeriod
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.ui.components.AlbumCard
import com.simpleopen.music.ui.components.ArtworkFallbackType
import com.simpleopen.music.ui.components.ArtworkImage
import com.simpleopen.music.ui.components.AudioQualityBadge
import com.simpleopen.music.ui.components.TrackRow
import com.simpleopen.music.ui.components.openAppSettings
import com.simpleopen.music.ui.components.rememberAudioPermissionRequester
import com.simpleopen.music.ui.mix.SmartMixArtworkCollage
import com.simpleopen.music.ui.mix.formatListeningDuration
import com.simpleopen.music.ui.mix.localizedTitle
import com.simpleopen.music.ui.playlist.AddToPlaylistSheet
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    onOpenSettings: () -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenMix: (String) -> Unit,
    onEditTrackTags: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = context.resources
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var playlistTargetTrack by remember { mutableStateOf<Track?>(null) }

    val permissionDeniedMsg = stringResource(R.string.permission_audio_denied)
    val openSettingsLabel = stringResource(R.string.permission_audio_settings)
    val playingNextMsg = stringResource(R.string.playing_next)
    val addedToQueueMsg = stringResource(R.string.added_to_queue)
    val downloadStartedMsg = stringResource(R.string.download_started)
    val downloadDeletedMsg = stringResource(R.string.download_deleted)

    val requestScanWithPermission = rememberAudioPermissionRequester(
        onPermissionGranted = { viewModel.triggerScan() },
        onPermissionDenied = {
            scope.launch {
                val result = snackbarHostState.showSnackbar(
                    message = permissionDeniedMsg,
                    actionLabel = openSettingsLabel,
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    openAppSettings(context)
                }
            }
        },
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.app_name),
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    IconButton(onClick = requestScanWithPermission) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.home_rescan_cd),
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = stringResource(R.string.home_settings_cd),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            // Offline Only Active Banner
            if (uiState.offlineOnlyMode) {
                item(key = "offline_only_banner") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.offline_only_active_banner),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { viewModel.setOfflineOnlyMode(false) },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_remove),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Live Scan Progress Banner
            if (uiState.scanState is ScanState.Scanning) {
                val scanning = uiState.scanState as ScanState.Scanning
                item(key = "scan_banner") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            val label = if (scanning.totalCount > 0) {
                                stringResource(
                                    R.string.scan_scanning_progress,
                                    scanning.scannedCount,
                                    scanning.totalCount,
                                )
                            } else {
                                stringResource(R.string.scan_in_progress)
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            if (scanning.totalCount > 0) {
                                LinearProgressIndicator(
                                    progress = { scanning.progress },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }

            // Empty Library State
            if (uiState.stats.trackCount == 0 && uiState.scanState !is ScanState.Scanning) {
                item(key = "empty_state") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp, vertical = 64.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(80.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LibraryMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.home_empty_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = stringResource(R.string.home_empty_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(onClick = requestScanWithPermission) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.home_scan_device_music))
                        }
                    }
                }
            } else {
                // Library Overview Chips
                item(key = "overview_chips") {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(stringResource(R.string.home_songs_count, uiState.stats.trackCount))
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(stringResource(R.string.home_albums_count, uiState.stats.albumCount))
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Album,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(stringResource(R.string.home_artists_count, uiState.stats.artistCount))
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                    }
                }

                // Continue Listening Card
                val activeTrack = uiState.currentTrack
                if (activeTrack != null) {
                    item(key = "continue_listening") {
                        ContinueListeningCard(
                            track = activeTrack,
                            isPlaying = uiState.isPlaying,
                            onCardClick = onOpenNowPlaying,
                            onTogglePlayPause = viewModel::togglePlayPause,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }

                // Weekly / Monthly Listening Stats Card
                item(key = "listening_stats_card") {
                    HomeListeningStatsCard(
                        selectedPeriod = uiState.selectedStatsPeriod,
                        summary = uiState.listeningStats,
                        onSelectPeriod = viewModel::selectStatsPeriod,
                        onOpenFullStats = onOpenStats,
                        onOpenTopMix = {
                            val targetMixId = if (uiState.selectedStatsPeriod == StatsPeriod.MONTHLY) {
                                SmartMixRepository.MONTHLY_TOP_ID
                            } else {
                                SmartMixRepository.WEEKLY_TOP_ID
                            }
                            onOpenMix(targetMixId)
                        },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                // Smart Mixes Carousel
                if (uiState.smartMixes.isNotEmpty()) {
                    item(key = "smart_mixes_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.home_smart_mixes_header),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = viewModel::refreshMixes) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.mix_refresh_cd),
                                )
                            }
                        }
                    }
                    item(key = "smart_mixes_carousel") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(
                                items = uiState.smartMixes,
                                key = { it.id },
                            ) { mix ->
                                SmartMixCard(
                                    mix = mix,
                                    onClick = { onOpenMix(mix.id) },
                                    onQuickPlay = { viewModel.playMix(mix) },
                                )
                            }
                        }
                    }
                }

                // Recently Played Section
                if (uiState.recentlyPlayedTracks.isNotEmpty()) {
                    item(key = "recently_played_header") {
                        Text(
                            text = stringResource(R.string.home_recently_played_header),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
                        )
                    }
                    itemsIndexed(
                        items = uiState.recentlyPlayedTracks,
                        key = { _, track -> "recent_played_${track.id}" },
                    ) { index, track ->
                        TrackRow(
                            track = track,
                            isCurrentTrack = uiState.currentTrack?.id == track.id,
                            onClick = { viewModel.playTracks(uiState.recentlyPlayedTracks, index) },
                            onPlayNext = {
                                viewModel.playNext(track)
                                onShowMessage(playingNextMsg)
                            },
                            onAddToQueue = {
                                viewModel.addToQueue(track)
                                onShowMessage(addedToQueueMsg)
                            },
                            onToggleFavorite = { viewModel.toggleFavorite(track.id) },
                            onGoToAlbum = { onOpenAlbum(track.albumId) },
                            onGoToArtist = { onOpenArtist(track.artistId) },
                            onAddToPlaylist = { playlistTargetTrack = track },
                            onDownloadTrack = {
                                viewModel.downloadTrack(track.id)
                                onShowMessage(downloadStartedMsg)
                            },
                            onRemoveDownload = {
                                viewModel.removeDownload(track.id)
                                onShowMessage(downloadDeletedMsg)
                            },
                            onEditTags = { onEditTrackTags(track.id) },
                        )
                    }
                }

                // Recently Added Albums Carousel
                if (uiState.recentlyAddedAlbums.isNotEmpty()) {
                    item(key = "recent_albums_header") {
                        Text(
                            text = stringResource(R.string.home_recently_added),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 10.dp),
                        )
                    }
                    item(key = "recent_albums_carousel") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(
                                items = uiState.recentlyAddedAlbums,
                                key = { it.id },
                            ) { album ->
                                AlbumCard(
                                    album = album,
                                    onClick = { onOpenAlbum(album.id) },
                                    modifier = Modifier.width(156.dp),
                                )
                            }
                        }
                    }
                }

                // Recently Added Tracks
                if (uiState.recentlyAddedTracks.isNotEmpty()) {
                    item(key = "recent_tracks_header") {
                        Text(
                            text = stringResource(R.string.songs_header),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
                        )
                    }
                    itemsIndexed(
                        items = uiState.recentlyAddedTracks,
                        key = { _, track -> track.id },
                    ) { index, track ->
                        TrackRow(
                            track = track,
                            isCurrentTrack = uiState.currentTrack?.id == track.id,
                            onClick = { viewModel.playTracks(uiState.recentlyAddedTracks, index) },
                            onPlayNext = {
                                viewModel.playNext(track)
                                onShowMessage(playingNextMsg)
                            },
                            onAddToQueue = {
                                viewModel.addToQueue(track)
                                onShowMessage(addedToQueueMsg)
                            },
                            onToggleFavorite = { viewModel.toggleFavorite(track.id) },
                            onGoToAlbum = { onOpenAlbum(track.albumId) },
                            onGoToArtist = { onOpenArtist(track.artistId) },
                            onAddToPlaylist = { playlistTargetTrack = track },
                            onDownloadTrack = {
                                viewModel.downloadTrack(track.id)
                                onShowMessage(downloadStartedMsg)
                            },
                            onRemoveDownload = {
                                viewModel.removeDownload(track.id)
                                onShowMessage(downloadDeletedMsg)
                            },
                            onEditTags = { onEditTrackTags(track.id) },
                        )
                    }
                }
            }
        }
    }

    playlistTargetTrack?.let { target ->
        AddToPlaylistSheet(
            playlists = uiState.playlists,
            onDismiss = { playlistTargetTrack = null },
            onSelectPlaylist = { playlist ->
                playlistTargetTrack = null
                viewModel.addTrackToPlaylist(playlist.id, target.id)
                onShowMessage(resources.getString(R.string.playlist_added_toast, playlist.name))
            },
            onCreateNewPlaylist = { name, description ->
                playlistTargetTrack = null
                viewModel.createPlaylistWithTrack(name, description, target.id)
                onShowMessage(resources.getString(R.string.playlist_created_toast, name))
            },
        )
    }
}

@Composable
private fun HomeListeningStatsCard(
    selectedPeriod: StatsPeriod,
    summary: ListeningStatsSummary,
    onSelectPeriod: (StatsPeriod) -> Unit,
    onOpenFullStats: () -> Unit,
    onOpenTopMix: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenFullStats),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.stats_card_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onOpenFullStats,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(stringResource(R.string.stats_view_full))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedPeriod == StatsPeriod.WEEKLY,
                    onClick = { onSelectPeriod(StatsPeriod.WEEKLY) },
                    label = { Text(stringResource(R.string.stats_period_weekly)) },
                )
                FilterChip(
                    selected = selectedPeriod == StatsPeriod.MONTHLY,
                    onClick = { onSelectPeriod(StatsPeriod.MONTHLY) },
                    label = { Text(stringResource(R.string.stats_period_monthly)) },
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (summary.totalPlays == 0) {
                Text(
                    text = stringResource(R.string.stats_empty_title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = formatListeningDuration(summary.totalListeningMs),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.stats_listening_time),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = summary.totalPlays.toString(),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.stats_total_plays),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val topArtist = summary.topArtists.firstOrNull()?.artist?.name
                val topSong = summary.topTracks.firstOrNull()?.track?.title
                if (topArtist != null || topSong != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    topArtist?.let {
                        Text(
                            text = stringResource(R.string.stats_top_artist_label, it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    topSong?.let {
                        Text(
                            text = stringResource(R.string.stats_top_song_label, it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (summary.topTracks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = onOpenTopMix,
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.stats_open_top_mix))
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartMixCard(
    mix: SmartMix,
    onClick: () -> Unit,
    onQuickPlay: () -> Unit,
) {
    val title = mix.localizedTitle()
    Card(
        modifier = Modifier
            .width(164.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(modifier = Modifier.fillMaxWidth()) {
                SmartMixArtworkCollage(
                    mix = mix,
                    contentDescription = title,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(144.dp),
                )
                FilledTonalIconButton(
                    onClick = onQuickPlay,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.player_play_cd),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.tracks_count, mix.tracks.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ContinueListeningCard(
    track: Track,
    isPlaying: Boolean,
    onCardClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val displayTitle = track.title.ifBlank { stringResource(R.string.unknown_title) }
    val displayArtist = track.artistName.ifBlank { stringResource(R.string.unknown_artist) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onCardClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = stringResource(R.string.home_continue_listening),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtworkImage(
                    artworkUri = track.artworkUri,
                    contentDescription = displayTitle,
                    shape = RoundedCornerShape(12.dp),
                    fallbackType = ArtworkFallbackType.TRACK,
                    iconSize = 28.dp,
                    modifier = Modifier.size(60.dp),
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = displayArtist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AudioQualityBadge(
                        audioQuality = track.audioQuality,
                        compact = true,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.size(46.dp),
                ) {
                    Icon(
                        imageVector = if (isPlaying) {
                            Icons.Rounded.Pause
                        } else {
                            Icons.Rounded.PlayArrow
                        },
                        contentDescription = stringResource(
                            if (isPlaying) {
                                R.string.player_pause_cd
                            } else {
                                R.string.player_play_cd
                            },
                        ),
                    )
                }
            }
        }
    }
}
