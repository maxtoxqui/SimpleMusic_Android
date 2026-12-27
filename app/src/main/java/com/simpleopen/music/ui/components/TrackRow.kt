package com.simpleopen.music.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.simpleopen.music.R
import com.simpleopen.music.domain.model.DownloadStatus
import com.simpleopen.music.domain.model.Track
import kotlin.math.abs

private const val SWIPE_POSITIONAL_THRESHOLD = 0.45f
private const val SWIPE_ARM_FRACTION = 0.45f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleFavorite: () -> Unit,
    onGoToAlbum: (() -> Unit)? = null,
    onGoToArtist: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onDownloadTrack: (() -> Unit)? = null,
    onRemoveDownload: (() -> Unit)? = null,
    onEditTags: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isCurrentTrack: Boolean = false,
    showArtwork: Boolean = true,
    showTrackNumber: Boolean = false,
    showAlbumInSubtitle: Boolean = true,
    enableSwipeToQueue: Boolean = true,
) {
    val content = @Composable {
        TrackRowContent(
            track = track,
            onClick = onClick,
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onToggleFavorite = onToggleFavorite,
            onGoToAlbum = onGoToAlbum,
            onGoToArtist = onGoToArtist,
            onAddToPlaylist = onAddToPlaylist,
            onDownloadTrack = onDownloadTrack,
            onRemoveDownload = onRemoveDownload,
            onEditTags = onEditTags,
            isCurrentTrack = isCurrentTrack,
            showArtwork = showArtwork,
            showTrackNumber = showTrackNumber,
            showAlbumInSubtitle = showAlbumInSubtitle,
        )
    }

    if (!enableSwipeToQueue) {
        Box(modifier = modifier) { content() }
        return
    }

    var rowWidthPx by remember { mutableIntStateOf(0) }
    val stateHolder = remember { object { var state: SwipeToDismissBoxState? = null } }
    val haptic = LocalHapticFeedback.current
    val latestOnPlayNext by rememberUpdatedState(onPlayNext)
    val latestOnAddToQueue by rememberUpdatedState(onAddToQueue)

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            val offsetPx = runCatching { abs(stateHolder.state?.requireOffset() ?: 0f) }
                .getOrDefault(0f)
            val armedAtRelease = rowWidthPx > 0 && offsetPx >= rowWidthPx * SWIPE_ARM_FRACTION
            if (armedAtRelease) {
                when (value) {
                    SwipeToDismissBoxValue.StartToEnd -> latestOnPlayNext()
                    SwipeToDismissBoxValue.EndToStart -> latestOnAddToQueue()
                    SwipeToDismissBoxValue.Settled -> Unit
                }
            }
            false
        },
        positionalThreshold = { totalDistance -> totalDistance * SWIPE_POSITIONAL_THRESHOLD },
    )
    stateHolder.state = dismissState

    val isArmed by remember(dismissState) {
        derivedStateOf {
            val currentOffsetPx = runCatching { abs(dismissState.requireOffset()) }.getOrDefault(0f)
            rowWidthPx > 0 && currentOffsetPx >= rowWidthPx * SWIPE_ARM_FRACTION
        }
    }

    LaunchedEffect(isArmed) {
        if (isArmed) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier.onSizeChanged { rowWidthPx = it.width },
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val targetBgColor = when (direction) {
                SwipeToDismissBoxValue.StartToEnd ->
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isArmed) 1f else 0.45f)
                SwipeToDismissBoxValue.EndToStart ->
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isArmed) 1f else 0.45f)
                SwipeToDismissBoxValue.Settled -> MaterialTheme.colorScheme.surface
            }
            val bgColor by animateColorAsState(
                targetValue = targetBgColor,
                label = "swipeBg",
            )
            val contentColor = when (direction) {
                SwipeToDismissBoxValue.StartToEnd ->
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = if (isArmed) 1f else 0.6f)
                SwipeToDismissBoxValue.EndToStart ->
                    MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = if (isArmed) 1f else 0.6f)
                SwipeToDismissBoxValue.Settled -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bgColor)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = when (direction) {
                    SwipeToDismissBoxValue.StartToEnd -> Arrangement.Start
                    SwipeToDismissBoxValue.EndToStart -> Arrangement.End
                    SwipeToDismissBoxValue.Settled -> Arrangement.Center
                },
            ) {
                if (direction == SwipeToDismissBoxValue.StartToEnd) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = stringResource(R.string.action_play_next),
                        tint = contentColor,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_play_next),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isArmed) FontWeight.Bold else FontWeight.Medium,
                        color = contentColor,
                    )
                } else if (direction == SwipeToDismissBoxValue.EndToStart) {
                    Text(
                        text = stringResource(R.string.action_add_to_queue),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isArmed) FontWeight.Bold else FontWeight.Medium,
                        color = contentColor,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = stringResource(R.string.action_add_to_queue),
                        tint = contentColor,
                    )
                }
            }
        },
        content = { content() },
    )
}

@Composable
private fun TrackRowContent(
    track: Track,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleFavorite: () -> Unit,
    onGoToAlbum: (() -> Unit)?,
    onGoToArtist: (() -> Unit)?,
    onAddToPlaylist: (() -> Unit)?,
    onDownloadTrack: (() -> Unit)?,
    onRemoveDownload: (() -> Unit)?,
    onEditTags: (() -> Unit)?,
    isCurrentTrack: Boolean,
    showArtwork: Boolean,
    showTrackNumber: Boolean,
    showAlbumInSubtitle: Boolean,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val displayTitle = track.title.ifBlank { stringResource(R.string.unknown_title) }
    val displayArtist = track.artistName.ifBlank { stringResource(R.string.unknown_artist) }
    val displayAlbum = track.albumTitle.ifBlank { stringResource(R.string.unknown_album) }
    val subtitle = if (showAlbumInSubtitle) {
        "$displayArtist · $displayAlbum"
    } else {
        displayArtist
    }

    val rowBackground = if (isCurrentTrack) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    val isRemoteDownloadable = track.subsonicServerId != null &&
        track.subsonicSongId != null &&
        track.localUri == null &&
        track.downloadStatus != DownloadStatus.DOWNLOADING &&
        track.downloadStatus != DownloadStatus.QUEUED

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBackground)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showArtwork) {
            ArtworkImage(
                artworkUri = track.artworkUri,
                contentDescription = displayTitle,
                shape = RoundedCornerShape(10.dp),
                fallbackType = ArtworkFallbackType.TRACK,
                iconSize = 22.dp,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
        } else if (showTrackNumber) {
            Box(
                modifier = Modifier.width(34.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isCurrentTrack) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = stringResource(R.string.player_now_playing),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Text(
                        text = track.trackNumber?.takeIf { it > 0 }?.toString() ?: "–",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isCurrentTrack && showArtwork) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = stringResource(R.string.player_now_playing),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrentTrack) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isCurrentTrack) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 2.dp),
            ) {
                Text(
                    text = formatDuration(track.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AudioQualityBadge(
                    audioQuality = track.audioQuality,
                    compact = true,
                )
                TrackSourceIcon(track = track)
            }
        }

        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.action_more_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_play_next)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onPlayNext()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_add_to_queue)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onAddToQueue()
                    },
                )
                if (onAddToPlaylist != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.playlist_add_to)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onAddToPlaylist()
                        },
                    )
                }
                if (onDownloadTrack != null && isRemoteDownloadable) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.download_track_original)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDownloadTrack()
                        },
                    )
                }
                if (onRemoveDownload != null && track.downloadStatus == DownloadStatus.DOWNLOADED) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.download_delete)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onRemoveDownload()
                        },
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                if (track.isFavorite) {
                                    R.string.action_unfavorite
                                } else {
                                    R.string.action_favorite
                                },
                            ),
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (track.isFavorite) {
                                Icons.Rounded.Favorite
                            } else {
                                Icons.Rounded.FavoriteBorder
                            },
                            contentDescription = null,
                            tint = if (track.isFavorite) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onToggleFavorite()
                    },
                )
                if (onGoToAlbum != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_go_to_album)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Album,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onGoToAlbum()
                        },
                    )
                }
                if (onGoToArtist != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_go_to_artist)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onGoToArtist()
                        },
                    )
                }
                if (onEditTags != null && (!track.localUri.isNullOrBlank() || !track.localPath.isNullOrBlank())) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tag_editor_action)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onEditTags()
                        },
                    )
                }
            }
        }
    }
}
