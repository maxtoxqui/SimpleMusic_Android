package com.simpleopen.music.ui.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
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
import com.simpleopen.music.domain.model.AlbumSortOrder
import com.simpleopen.music.domain.model.ArtistSortOrder
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.domain.model.TrackSortOrder
import com.simpleopen.music.ui.components.AlbumCard
import com.simpleopen.music.ui.components.ArtistRow
import com.simpleopen.music.ui.components.ArtworkFallbackType
import com.simpleopen.music.ui.components.ArtworkImage
import com.simpleopen.music.ui.components.TrackRow
import com.simpleopen.music.ui.components.rememberAudioPermissionRequester
import com.simpleopen.music.ui.playlist.AddToPlaylistSheet
import com.simpleopen.music.ui.playlist.CreatePlaylistDialog
import kotlinx.coroutines.launch

private enum class LibraryTab(val titleRes: Int) {
    ARTISTS(R.string.library_tab_artists),
    ALBUMS(R.string.library_tab_albums),
    SONGS(R.string.library_tab_songs),
    PLAYLISTS(R.string.library_tab_playlists),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenFavorites: () -> Unit,
    onEditTrackTags: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val favoritesCount by viewModel.favoritesCount.collectAsStateWithLifecycle()
    val offlineOnlyMode by viewModel.offlineOnlyMode.collectAsStateWithLifecycle()
    val artistSort by viewModel.artistSort.collectAsStateWithLifecycle()
    val albumSort by viewModel.albumSort.collectAsStateWithLifecycle()
    val trackSort by viewModel.trackSort.collectAsStateWithLifecycle()
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    val currentTrackId by viewModel.currentTrackId.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val resources = context.resources

    val tabs = LibraryTab.entries
    val pagerState = rememberPagerState(initialPage = 0) { tabs.size }
    val coroutineScope = rememberCoroutineScope()
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var playlistTargetTrack by remember { mutableStateOf<Track?>(null) }

    val playingNextMsg = stringResource(R.string.playing_next)
    val addedToQueueMsg = stringResource(R.string.added_to_queue)
    val permissionDeniedMsg = stringResource(R.string.permission_audio_denied)
    val downloadStartedMsg = stringResource(R.string.download_started)
    val downloadDeletedMsg = stringResource(R.string.download_deleted)
    val defaultPlaylistFallback = stringResource(R.string.playlist_import_m3u8)

    val requestScanWithPermission = rememberAudioPermissionRequester(
        onPermissionGranted = { viewModel.triggerScan() },
        onPermissionDenied = { onShowMessage(permissionDeniedMsg) },
    )

    val importM3uLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val fallbackName = resolveDisplayName(context, uri)
                ?.substringBeforeLast('.')
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: defaultPlaylistFallback
            viewModel.importM3u(uri = uri, fallbackName = fallbackName) { result ->
                result.fold(
                    onSuccess = { newPlaylistId ->
                        onShowMessage(
                            resources.getString(R.string.playlist_created_toast, fallbackName),
                        )
                        onOpenPlaylist(newPlaylistId)
                    },
                    onFailure = { err ->
                        onShowMessage(
                            resources.getString(
                                R.string.playlist_import_error,
                                err.message ?: err.javaClass.simpleName,
                            ),
                        )
                    },
                )
            }
        }
    }

    val currentTab = tabs[pagerState.currentPage]

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.nav_library),
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    if (currentTab != LibraryTab.PLAYLISTS) {
                        Box {
                            IconButton(onClick = { sortMenuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Sort,
                                    contentDescription = stringResource(R.string.sort_by),
                                )
                            }
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false },
                            ) {
                                when (currentTab) {
                                    LibraryTab.ARTISTS -> {
                                        val options = listOf(
                                            ArtistSortOrder.NAME_ASC to R.string.sort_name_asc,
                                            ArtistSortOrder.ALBUM_COUNT_DESC to R.string.sort_album_count_desc,
                                            ArtistSortOrder.TRACK_COUNT_DESC to R.string.sort_track_count_desc,
                                        )
                                        options.forEach { (order, labelRes) ->
                                            SortDropdownItem(
                                                label = stringResource(labelRes),
                                                selected = artistSort == order,
                                                onClick = {
                                                    viewModel.setArtistSort(order)
                                                    sortMenuExpanded = false
                                                },
                                            )
                                        }
                                    }

                                    LibraryTab.ALBUMS -> {
                                        val options = listOf(
                                            AlbumSortOrder.TITLE_ASC to R.string.sort_title_asc,
                                            AlbumSortOrder.ARTIST_ASC to R.string.sort_artist_asc,
                                            AlbumSortOrder.YEAR_DESC to R.string.sort_year_desc,
                                            AlbumSortOrder.DATE_ADDED_DESC to R.string.sort_date_added_desc,
                                            AlbumSortOrder.TRACK_COUNT_DESC to R.string.sort_track_count_desc,
                                        )
                                        options.forEach { (order, labelRes) ->
                                            SortDropdownItem(
                                                label = stringResource(labelRes),
                                                selected = albumSort == order,
                                                onClick = {
                                                    viewModel.setAlbumSort(order)
                                                    sortMenuExpanded = false
                                                },
                                            )
                                        }
                                    }

                                    LibraryTab.SONGS -> {
                                        val options = listOf(
                                            TrackSortOrder.TITLE_ASC to R.string.sort_title_asc,
                                            TrackSortOrder.TITLE_DESC to R.string.sort_title_desc,
                                            TrackSortOrder.ARTIST_ASC to R.string.sort_artist_asc,
                                            TrackSortOrder.ALBUM_ASC to R.string.sort_album_asc,
                                            TrackSortOrder.YEAR_DESC to R.string.sort_year_desc,
                                            TrackSortOrder.DATE_ADDED_DESC to R.string.sort_date_added_desc,
                                            TrackSortOrder.DURATION_DESC to R.string.sort_duration_desc,
                                        )
                                        options.forEach { (order, labelRes) ->
                                            SortDropdownItem(
                                                label = stringResource(labelRes),
                                                selected = trackSort == order,
                                                onClick = {
                                                    viewModel.setTrackSort(order)
                                                    sortMenuExpanded = false
                                                },
                                            )
                                        }
                                    }

                                    LibraryTab.PLAYLISTS -> Unit
                                }
                            }
                        }
                    }
                    IconButton(onClick = requestScanWithPermission) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.home_rescan_cd),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            SecondaryTabRow(selectedTabIndex = pagerState.currentPage) {
                tabs.forEachIndexed { index, tab ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = {
                            coroutineScope.launch { pagerState.animateScrollToPage(index) }
                        },
                        text = {
                            Text(
                                text = stringResource(tab.titleRes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }

            // Persistent Offline Only filter chip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = offlineOnlyMode,
                    onClick = { viewModel.setOfflineOnlyMode(!offlineOnlyMode) },
                    label = { Text(stringResource(R.string.offline_only_mode)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                )
            }

            if (scanState is ScanState.Scanning) {
                val scanning = scanState as ScanState.Scanning
                if (scanning.totalCount > 0) {
                    LinearProgressIndicator(
                        progress = { scanning.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                when (tabs[page]) {
                    LibraryTab.ARTISTS -> {
                        if (artists.isEmpty()) {
                            LibraryEmptyPlaceholder(stringResource(R.string.library_empty_artists))
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(vertical = 8.dp),
                            ) {
                                items(
                                    items = artists,
                                    key = { it.id },
                                ) { artist ->
                                    ArtistRow(
                                        artist = artist,
                                        onClick = { onOpenArtist(artist.id) },
                                    )
                                }
                            }
                        }
                    }

                    LibraryTab.ALBUMS -> {
                        if (albums.isEmpty()) {
                            LibraryEmptyPlaceholder(stringResource(R.string.library_empty_albums))
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(
                                    items = albums,
                                    key = { it.id },
                                ) { album ->
                                    AlbumCard(
                                        album = album,
                                        onClick = { onOpenAlbum(album.id) },
                                    )
                                }
                            }
                        }
                    }

                    LibraryTab.SONGS -> {
                        if (tracks.isEmpty()) {
                            LibraryEmptyPlaceholder(stringResource(R.string.library_empty_songs))
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(vertical = 6.dp),
                            ) {
                                itemsIndexed(
                                    items = tracks,
                                    key = { _, track -> track.id },
                                ) { index, track ->
                                    TrackRow(
                                        track = track,
                                        isCurrentTrack = currentTrackId == track.id,
                                        onClick = { viewModel.playTracks(tracks, index) },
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

                    LibraryTab.PLAYLISTS -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item(key = "playlist_actions") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        onClick = { showCreatePlaylistDialog = true },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(R.string.playlist_create),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            importM3uLauncher.launch(
                                                arrayOf(
                                                    "audio/x-mpegurl",
                                                    "application/vnd.apple.mpegurl",
                                                    "audio/mpegurl",
                                                    "text/plain",
                                                    "*/*",
                                                ),
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.FileDownload,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(R.string.playlist_import_m3u8),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            item(key = "favorites_card") {
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(onClick = onOpenFavorites),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Favorite,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.favorites_title),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = stringResource(R.string.tracks_count, favoritesCount),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }

                            if (playlists.isEmpty()) {
                                item(key = "playlists_empty") {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 24.dp, vertical = 40.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                            modifier = Modifier.size(48.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.library_empty_playlists),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.Center,
                                        )
                                        Text(
                                            text = stringResource(R.string.playlists_empty_subtitle),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            } else {
                                items(
                                    items = playlists,
                                    key = { it.id },
                                ) { playlist ->
                                    PlaylistListRow(
                                        playlist = playlist,
                                        onClick = { onOpenPlaylist(playlist.id) },
                                    )
                                }
                            }

                            item(key = "playlists_bottom_spacer") {
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylistDialog = false },
            onConfirm = { name, description ->
                showCreatePlaylistDialog = false
                viewModel.createPlaylist(name, description) { newId ->
                    onShowMessage(resources.getString(R.string.playlist_created_toast, name))
                    onOpenPlaylist(newId)
                }
            },
        )
    }

    playlistTargetTrack?.let { target ->
        AddToPlaylistSheet(
            playlists = playlists,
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
private fun PlaylistListRow(
    playlist: Playlist,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArtworkImage(
                artworkUri = playlist.artworkUri,
                contentDescription = playlist.name,
                shape = RoundedCornerShape(10.dp),
                fallbackType = ArtworkFallbackType.ALBUM,
                iconSize = 22.dp,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.tracks_count, playlist.trackCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (playlist.isSyncedToSubsonic) {
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.playlist_synced_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }
    }
}

private fun resolveDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (col >= 0) cursor.getString(col) else null
            } else {
                null
            }
        }
    }.getOrNull() ?: uri.lastPathSegment
}

@Composable
private fun SortDropdownItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        },
        trailingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            null
        },
        onClick = onClick,
    )
}

@Composable
private fun LibraryEmptyPlaceholder(message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
