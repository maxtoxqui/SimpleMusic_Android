package com.simpleopen.music.ui.artist

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.ui.components.AlbumCard
import com.simpleopen.music.ui.components.ArtworkFallbackType
import com.simpleopen.music.ui.components.ArtworkImage
import com.simpleopen.music.ui.components.TrackRow
import com.simpleopen.music.ui.playlist.AddToPlaylistSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistDetailScreen(
    onBack: () -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ArtistDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val artist = uiState.artist
    val albums = uiState.albums
    val tracks = uiState.tracks
    val resources = LocalContext.current.resources

    var playlistTargetTrack by remember { mutableStateOf<Track?>(null) }

    val playingNextMsg = stringResource(R.string.playing_next)
    val addedToQueueMsg = stringResource(R.string.added_to_queue)
    val downloadStartedMsg = stringResource(R.string.download_started)
    val downloadDeletedMsg = stringResource(R.string.download_deleted)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = artist?.name?.ifBlank { stringResource(R.string.unknown_artist) } ?: "",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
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
            if (artist != null) {
                item(key = "artist_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ArtworkImage(
                            artworkUri = artist.artworkUri ?: albums.firstOrNull()?.artworkUri,
                            contentDescription = artist.name,
                            shape = CircleShape,
                            fallbackType = ArtworkFallbackType.ARTIST,
                            iconSize = 54.dp,
                            modifier = Modifier.size(136.dp),
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = artist.name.ifBlank { stringResource(R.string.unknown_artist) },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val albumsLabel = stringResource(
                            R.string.albums_count,
                            if (uiState.offlineOnlyMode) albums.size else albums.size.coerceAtLeast(artist.albumCount),
                        )
                        val songsLabel = stringResource(
                            R.string.tracks_count,
                            if (uiState.offlineOnlyMode) tracks.size else tracks.size.coerceAtLeast(artist.trackCount),
                        )
                        Text(
                            text = "$albumsLabel · $songsLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Button(
                                onClick = viewModel::playAll,
                                enabled = tracks.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.action_play_all))
                            }
                            FilledTonalButton(
                                onClick = viewModel::shuffleAll,
                                enabled = tracks.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.action_shuffle))
                            }
                        }
                    }
                }
            }

            if (albums.isNotEmpty()) {
                item(key = "artist_albums_header") {
                    Text(
                        text = stringResource(R.string.albums_header),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
                    )
                }
                item(key = "artist_albums_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            items = albums,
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

            if (tracks.isNotEmpty()) {
                item(key = "artist_tracks_header") {
                    Text(
                        text = stringResource(R.string.songs_header),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
                    )
                }
                itemsIndexed(
                    items = tracks,
                    key = { _, track -> track.id },
                ) { index, track ->
                    TrackRow(
                        track = track,
                        isCurrentTrack = uiState.currentTrackId == track.id,
                        onClick = { viewModel.playTrackAt(index) },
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
                        onGoToArtist = null,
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
