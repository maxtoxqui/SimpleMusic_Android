package com.simpleopen.music.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.ui.components.AlbumCard
import com.simpleopen.music.ui.components.ArtistRow
import com.simpleopen.music.ui.components.ArtworkFallbackType
import com.simpleopen.music.ui.components.ArtworkImage
import com.simpleopen.music.ui.components.TrackRow
import com.simpleopen.music.ui.mix.SmartMixArtworkCollage
import com.simpleopen.music.ui.mix.localizedTitle
import com.simpleopen.music.ui.playlist.AddToPlaylistSheet

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenMix: (String) -> Unit,
    onEditTrackTags: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val quickExplore by viewModel.quickExplore.collectAsStateWithLifecycle()
    val quickMixes by viewModel.quickMixes.collectAsStateWithLifecycle()
    val sourceMode by viewModel.sourceMode.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val currentTrackId by viewModel.currentTrackId.collectAsStateWithLifecycle()
    val resources = LocalContext.current.resources

    var playlistTargetTrack by remember { mutableStateOf<Track?>(null) }

    val playingNextMsg = stringResource(R.string.playing_next)
    val addedToQueueMsg = stringResource(R.string.added_to_queue)
    val downloadStartedMsg = stringResource(R.string.download_started)
    val downloadDeletedMsg = stringResource(R.string.download_deleted)

    val showArtists = filter == SearchFilter.ALL || filter == SearchFilter.ARTISTS
    val showAlbums = filter == SearchFilter.ALL || filter == SearchFilter.ALBUMS
    val showSongs = filter == SearchFilter.ALL || filter == SearchFilter.SONGS
    val showPlaylists = filter == SearchFilter.ALL || filter == SearchFilter.PLAYLISTS

    val hasFilteredResults = (showArtists && results.artists.isNotEmpty()) ||
        (showAlbums && results.albums.isNotEmpty()) ||
        (showSongs && results.tracks.isNotEmpty()) ||
        (showPlaylists && results.playlists.isNotEmpty())

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = viewModel::onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            placeholder = { Text(stringResource(R.string.search_placeholder)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                )
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = viewModel::clearQuery) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.search_clear_cd),
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        )

        if (sourceMode != LibrarySourceMode.BOTH) {
            val isOffline = sourceMode == LibrarySourceMode.OFFLINE
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (isOffline) Icons.Rounded.CloudOff else Icons.Rounded.CloudDone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(
                            if (isOffline) {
                                R.string.search_filtered_offline_banner
                            } else {
                                R.string.search_filtered_online_banner
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }

        if (query.isNotBlank()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val tabs = listOf(
                    SearchFilter.ALL to R.string.search_filter_all,
                    SearchFilter.SONGS to R.string.search_filter_songs,
                    SearchFilter.ALBUMS to R.string.search_filter_albums,
                    SearchFilter.ARTISTS to R.string.search_filter_artists,
                    SearchFilter.PLAYLISTS to R.string.search_filter_playlists,
                )
                items(tabs) { (tab, labelRes) ->
                    FilterChip(
                        selected = filter == tab,
                        onClick = { viewModel.selectFilter(tab) },
                        label = { Text(stringResource(labelRes)) },
                    )
                }
            }
        }

        when {
            query.isBlank() -> {
                val hasExploreContent = quickMixes.isNotEmpty() ||
                    quickExplore.genres.isNotEmpty() ||
                    quickExplore.decades.isNotEmpty()
                if (!hasExploreContent) {
                    SearchStateMessage(
                        icon = Icons.Rounded.Search,
                        title = stringResource(R.string.search_idle_title),
                        subtitle = stringResource(R.string.search_idle_subtitle),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        if (quickMixes.isNotEmpty()) {
                            item(key = "explore_mixes_header") {
                                SearchSectionHeader(stringResource(R.string.search_explore_mixes))
                            }
                            item(key = "explore_mixes_row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(
                                        items = quickMixes,
                                        key = { "explore_mix_${it.id}" },
                                    ) { mix ->
                                        val title = mix.localizedTitle()
                                        Card(
                                            modifier = Modifier
                                                .width(136.dp)
                                                .clickable { onOpenMix(mix.id) },
                                            shape = RoundedCornerShape(14.dp),
                                            colors = CardDefaults.cardColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                            ),
                                        ) {
                                            Column(modifier = Modifier.padding(8.dp)) {
                                                SmartMixArtworkCollage(
                                                    mix = mix,
                                                    contentDescription = title,
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(108.dp),
                                                )
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Text(
                                                    text = title,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (quickExplore.genres.isNotEmpty()) {
                            item(key = "explore_genres_header") {
                                SearchSectionHeader(stringResource(R.string.search_explore_genres))
                            }
                            item(key = "explore_genres_chips") {
                                FlowRow(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    quickExplore.genres.forEach { (genre, _) ->
                                        AssistChip(
                                            onClick = { onOpenMix(SmartMixRepository.genreMixId(genre)) },
                                            label = { Text(genre) },
                                        )
                                    }
                                }
                            }
                        }

                        if (quickExplore.decades.isNotEmpty()) {
                            item(key = "explore_decades_header") {
                                SearchSectionHeader(stringResource(R.string.search_explore_decades))
                            }
                            item(key = "explore_decades_chips") {
                                FlowRow(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    quickExplore.decades.forEach { (decade, _) ->
                                        AssistChip(
                                            onClick = { onOpenMix(SmartMixRepository.decadeMixId(decade)) },
                                            label = { Text(stringResource(R.string.mix_decade_title, decade)) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            !hasFilteredResults -> {
                SearchStateMessage(
                    icon = Icons.Rounded.SearchOff,
                    title = stringResource(R.string.search_no_results_title),
                    subtitle = stringResource(R.string.search_no_results_subtitle),
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    if (showArtists && results.artists.isNotEmpty()) {
                        item(key = "section_artists") {
                            SearchSectionHeader(stringResource(R.string.search_section_artists))
                        }
                        items(
                            items = results.artists,
                            key = { "artist_${it.id}" },
                        ) { artist ->
                            ArtistRow(
                                artist = artist,
                                onClick = { onOpenArtist(artist.id) },
                            )
                        }
                    }

                    if (showAlbums && results.albums.isNotEmpty()) {
                        item(key = "section_albums") {
                            SearchSectionHeader(stringResource(R.string.search_section_albums))
                        }
                        item(key = "albums_carousel") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(
                                    items = results.albums,
                                    key = { "album_${it.id}" },
                                ) { album ->
                                    AlbumCard(
                                        album = album,
                                        onClick = { onOpenAlbum(album.id) },
                                        modifier = Modifier.width(152.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (showPlaylists && results.playlists.isNotEmpty()) {
                        item(key = "section_playlists") {
                            SearchSectionHeader(stringResource(R.string.search_section_playlists))
                        }
                        items(
                            items = results.playlists,
                            key = { "playlist_${it.id}" },
                        ) { playlist ->
                            SearchPlaylistRow(
                                playlist = playlist,
                                onClick = { onOpenPlaylist(playlist.id) },
                            )
                        }
                    }

                    if (showSongs && results.tracks.isNotEmpty()) {
                        item(key = "section_tracks") {
                            SearchSectionHeader(stringResource(R.string.search_section_songs))
                        }
                        itemsIndexed(
                            items = results.tracks,
                            key = { _, track -> "track_${track.id}" },
                        ) { index, track ->
                            TrackRow(
                                track = track,
                                isCurrentTrack = currentTrackId == track.id,
                                onClick = { viewModel.playTracks(results.tracks, index) },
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
private fun SearchPlaylistRow(
    playlist: Playlist,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!playlist.artworkUri.isNullOrBlank()) {
            ArtworkImage(
                artworkUri = playlist.artworkUri,
                contentDescription = playlist.name,
                shape = RoundedCornerShape(10.dp),
                fallbackType = ArtworkFallbackType.ALBUM,
                iconSize = 20.dp,
                modifier = Modifier.size(48.dp),
            )
        } else {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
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
    }
}

@Composable
private fun SearchSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun SearchStateMessage(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(56.dp),
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
