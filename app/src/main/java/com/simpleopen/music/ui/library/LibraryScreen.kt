package com.simpleopen.music.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simpleopen.music.R
import com.simpleopen.music.domain.model.AlbumSortOrder
import com.simpleopen.music.domain.model.ArtistSortOrder
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.domain.model.TrackSortOrder
import com.simpleopen.music.ui.components.AlbumCard
import com.simpleopen.music.ui.components.ArtistRow
import com.simpleopen.music.ui.components.TrackRow
import com.simpleopen.music.ui.components.rememberAudioPermissionRequester
import kotlinx.coroutines.launch

private enum class LibraryTab(val titleRes: Int) {
    ARTISTS(R.string.library_tab_artists),
    ALBUMS(R.string.library_tab_albums),
    SONGS(R.string.library_tab_songs),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val artistSort by viewModel.artistSort.collectAsStateWithLifecycle()
    val albumSort by viewModel.albumSort.collectAsStateWithLifecycle()
    val trackSort by viewModel.trackSort.collectAsStateWithLifecycle()
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    val currentTrackId by viewModel.currentTrackId.collectAsStateWithLifecycle()

    val tabs = LibraryTab.entries
    val pagerState = rememberPagerState(initialPage = 0) { tabs.size }
    val coroutineScope = rememberCoroutineScope()
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val playingNextMsg = stringResource(R.string.playing_next)
    val addedToQueueMsg = stringResource(R.string.added_to_queue)
    val permissionDeniedMsg = stringResource(R.string.permission_audio_denied)

    val requestScanWithPermission = rememberAudioPermissionRequester(
        onPermissionGranted = { viewModel.triggerScan() },
        onPermissionDenied = { onShowMessage(permissionDeniedMsg) },
    )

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
                        text = { Text(stringResource(tab.titleRes)) },
                    )
                }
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
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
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
