package com.simpleopen.music.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simpleopen.music.R
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.ui.components.AlbumCard
import com.simpleopen.music.ui.components.ArtistRow
import com.simpleopen.music.ui.components.TrackRow
import com.simpleopen.music.ui.playlist.AddToPlaylistSheet

@Composable
fun SearchScreen(
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val currentTrackId by viewModel.currentTrackId.collectAsStateWithLifecycle()
    val resources = LocalContext.current.resources

    var playlistTargetTrack by remember { mutableStateOf<Track?>(null) }

    val playingNextMsg = stringResource(R.string.playing_next)
    val addedToQueueMsg = stringResource(R.string.added_to_queue)
    val downloadStartedMsg = stringResource(R.string.download_started)
    val downloadDeletedMsg = stringResource(R.string.download_deleted)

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

        when {
            query.isBlank() -> {
                SearchStateMessage(
                    icon = Icons.Rounded.Search,
                    title = stringResource(R.string.search_idle_title),
                    subtitle = stringResource(R.string.search_idle_subtitle),
                )
            }

            results.isEmpty -> {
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
                    if (results.artists.isNotEmpty()) {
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

                    if (results.albums.isNotEmpty()) {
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

                    if (results.tracks.isNotEmpty()) {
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
