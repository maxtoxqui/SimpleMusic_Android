package com.simpleopen.music.ui.album

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import com.simpleopen.music.domain.model.DownloadStatus
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.ui.components.ArtworkFallbackType
import com.simpleopen.music.ui.components.ArtworkImage
import com.simpleopen.music.ui.components.AudioQualityBadge
import com.simpleopen.music.ui.components.TrackRow
import com.simpleopen.music.ui.components.formatDuration
import com.simpleopen.music.ui.playlist.AddToPlaylistSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumDetailScreen(
    onBack: () -> Unit,
    onOpenArtist: (Long) -> Unit,
    onEditAlbumTags: (Long) -> Unit,
    onEditTrackTags: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AlbumDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val album = uiState.album
    val tracks = uiState.tracks
    val resources = LocalContext.current.resources

    var playlistTargetTrack by remember { mutableStateOf<Track?>(null) }

    val playingNextMsg = stringResource(R.string.playing_next)
    val addedToQueueMsg = stringResource(R.string.added_to_queue)
    val downloadStartedMsg = stringResource(R.string.download_started)
    val downloadDeletedMsg = stringResource(R.string.download_deleted)

    val distinctDiscs = tracks.mapNotNull { it.discNumber?.takeIf { d -> d > 0 } }.distinct()
    val showDiscHeaders = distinctDiscs.size > 1
    val hasLocalEditableTracks = tracks.any { !it.localUri.isNullOrBlank() || !it.localPath.isNullOrBlank() }

    val remoteTracks = tracks.filter { !it.subsonicSongId.isNullOrBlank() }
    val hasDownloadableTracks = remoteTracks.any {
        it.localUri.isNullOrBlank() &&
            it.downloadStatus != DownloadStatus.DOWNLOADING &&
            it.downloadStatus != DownloadStatus.QUEUED
    }
    val isDownloadingAny = remoteTracks.any {
        it.downloadStatus == DownloadStatus.DOWNLOADING ||
            it.downloadStatus == DownloadStatus.QUEUED
    }
    val allRemoteDownloaded = remoteTracks.isNotEmpty() &&
        remoteTracks.all { !it.localUri.isNullOrBlank() || it.downloadStatus == DownloadStatus.DOWNLOADED }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = album?.title?.ifBlank { stringResource(R.string.unknown_album) } ?: "",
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
                actions = {
                    if (album != null && hasLocalEditableTracks) {
                        IconButton(onClick = { onEditAlbumTags(album.id) }) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = stringResource(R.string.tag_editor_batch_title),
                            )
                        }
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
            if (album != null) {
                item(key = "album_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ArtworkImage(
                            artworkUri = album.artworkUri,
                            contentDescription = album.title,
                            shape = RoundedCornerShape(20.dp),
                            fallbackType = ArtworkFallbackType.ALBUM,
                            iconSize = 64.dp,
                            modifier = Modifier
                                .widthIn(max = 240.dp)
                                .fillMaxWidth(0.65f)
                                .aspectRatio(1f),
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = album.title.ifBlank { stringResource(R.string.unknown_album) },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = album.artistName.ifBlank { stringResource(R.string.unknown_artist) },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.clickable { onOpenArtist(album.artistId) },
                        )
                        Spacer(modifier = Modifier.height(6.dp))

                        val metaParts = buildList {
                            album.year?.takeIf { it > 0 }?.let { add(it.toString()) }
                            add(stringResource(R.string.tracks_count, tracks.size.coerceAtLeast(album.trackCount)))
                            val totalDuration = tracks.sumOf { it.durationMs }.takeIf { it > 0L } ?: album.totalDurationMs
                            if (totalDuration > 0L) {
                                add(formatDuration(totalDuration))
                            }
                        }
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )

                        uiState.representativeQuality?.let { quality ->
                            Spacer(modifier = Modifier.height(10.dp))
                            AudioQualityBadge(audioQuality = quality, compact = false)
                        }

                        Spacer(modifier = Modifier.height(18.dp))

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

                        if (remoteTracks.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            when {
                                isDownloadingAny -> {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                            Text(
                                                text = stringResource(R.string.download_status_downloading),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                        }
                                    }
                                }

                                hasDownloadableTracks -> {
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.downloadAlbum()
                                            onShowMessage(downloadStartedMsg)
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CloudDownload,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(stringResource(R.string.download_album))
                                    }
                                }

                                allRemoteDownloaded -> {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DownloadDone,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Text(
                                                text = stringResource(R.string.download_status_downloaded),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            itemsIndexed(
                items = tracks,
                key = { _, track -> track.id },
            ) { index, track ->
                val discNum = track.discNumber?.takeIf { it > 0 } ?: 1
                val prevDiscNum = if (index > 0) {
                    tracks[index - 1].discNumber?.takeIf { it > 0 } ?: 1
                } else {
                    null
                }
                if (showDiscHeaders && discNum != prevDiscNum) {
                    Text(
                        text = stringResource(R.string.disc_header, discNum),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
                    )
                }

                TrackRow(
                    track = track,
                    isCurrentTrack = uiState.currentTrackId == track.id,
                    showArtwork = false,
                    showTrackNumber = true,
                    showAlbumInSubtitle = false,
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
                    onGoToAlbum = null,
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
