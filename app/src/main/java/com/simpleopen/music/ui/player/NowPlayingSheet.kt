package com.simpleopen.music.ui.player

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.simpleopen.music.R
import com.simpleopen.music.domain.model.PlaybackState
import com.simpleopen.music.domain.model.RepeatMode
import com.simpleopen.music.domain.model.SidecarWriteResult
import com.simpleopen.music.ui.components.ArtworkFallbackType
import com.simpleopen.music.ui.components.ArtworkImage
import com.simpleopen.music.ui.components.AudioQualityBadge
import com.simpleopen.music.ui.components.formatCountdown
import com.simpleopen.music.ui.components.formatDuration
import com.simpleopen.music.ui.components.formatRemainingDuration

@Composable
fun NowPlayingSheet(
    playbackState: PlaybackState,
    lyricsUiState: LyricsUiState,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onSaveQueueAsPlaylist: (name: String, description: String?) -> Unit,
    onSetSleepTimerMinutes: (Int) -> Unit,
    onSetSleepTimerEndOfTrack: () -> Unit,
    onCancelSleepTimer: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetPitch: (Float) -> Unit,
    onResetSpeedPitch: () -> Unit,
    onSetLoopA: () -> Unit,
    onSetLoopB: () -> Unit,
    onClearLoop: () -> Unit,
    onGoToArtist: (Long) -> Unit,
    onGoToAlbum: (Long) -> Unit,
    onEditTrackTags: (Long) -> Unit,
    onRefreshLyrics: () -> Unit,
    onExportSidecarLrc: ((SidecarWriteResult) -> Unit) -> Unit,
    onExportLrcToUri: (Uri, (Result<Unit>) -> Unit) -> Unit,
    suggestedLrcFilename: () -> String,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showControlsSheet by remember { mutableStateOf(false) }

    BackHandler {
        if (showLyrics) {
            showLyrics = false
        } else {
            onCollapse()
        }
    }

    val resources = LocalContext.current.resources
    val createLrcLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri != null) {
            val fileName = suggestedLrcFilename()
            onExportLrcToUri(uri) { result ->
                result.fold(
                    onSuccess = {
                        onShowMessage(resources.getString(R.string.lyrics_save_success, fileName))
                    },
                    onFailure = { err ->
                        onShowMessage(
                            resources.getString(
                                R.string.lyrics_save_error,
                                err.message ?: err.javaClass.simpleName,
                            ),
                        )
                    },
                )
            }
        }
    }

    val handleExportLrc: () -> Unit = {
        onExportSidecarLrc { writeResult ->
            when (writeResult) {
                is SidecarWriteResult.Success -> {
                    onShowMessage(
                        resources.getString(R.string.lyrics_save_success, writeResult.locationLabel),
                    )
                }

                is SidecarWriteResult.RequiresSafPicker -> {
                    createLrcLauncher.launch(suggestedLrcFilename())
                }

                is SidecarWriteResult.Error -> {
                    onShowMessage(
                        resources.getString(R.string.lyrics_save_error, writeResult.message),
                    )
                }
            }
        }
    }

    val track = playbackState.currentTrack

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.player_collapse_cd),
                        modifier = Modifier.size(30.dp),
                    )
                }
                Text(
                    text = stringResource(
                        if (showLyrics) R.string.lyrics_title else R.string.player_now_playing,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (track != null) {
                    if (!track.localUri.isNullOrBlank() || !track.localPath.isNullOrBlank()) {
                        IconButton(onClick = { onEditTrackTags(track.id) }) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = stringResource(R.string.tag_editor_action),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = { showLyrics = !showLyrics }) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = stringResource(
                                if (showLyrics) R.string.lyrics_hide_cd else R.string.lyrics_show_cd,
                            ),
                            tint = if (showLyrics) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.size(48.dp))
                }
            }

            if (track == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.player_no_track_loaded),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (showLyrics) {
                // Non-scrollable container so SyncedLyricsView's LazyColumn never nests in verticalScroll.
                Text(
                    text = "${track.title.ifBlank { stringResource(R.string.unknown_title) }} · ${track.artistName.ifBlank { stringResource(R.string.unknown_artist) }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                )
                Spacer(modifier = Modifier.height(4.dp))
                SyncedLyricsView(
                    lyricsUiState = lyricsUiState,
                    positionMs = playbackState.positionMs,
                    onSeekTo = onSeekTo,
                    onRefresh = onRefreshLyrics,
                    onExportLrc = handleExportLrc,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                val durationMs = playbackState.durationMs.takeIf { it > 0L } ?: track.durationMs.coerceAtLeast(1L)
                var isScrubbing by remember(track.id) { mutableStateOf(false) }
                var scrubPositionMs by remember(track.id) { mutableFloatStateOf(0f) }
                val displayedPosMs = if (isScrubbing) {
                    scrubPositionMs.toLong()
                } else {
                    playbackState.positionMs.coerceIn(0L, durationMs)
                }
                Slider(
                    value = displayedPosMs.toFloat(),
                    onValueChange = { value ->
                        isScrubbing = true
                        scrubPositionMs = value
                    },
                    onValueChangeFinished = {
                        isScrubbing = false
                        onSeekTo(scrubPositionMs.toLong())
                    },
                    valueRange = 0f..durationMs.toFloat(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatDuration(displayedPosMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = formatRemainingDuration(displayedPosMs, durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onToggleShuffle) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = stringResource(R.string.player_shuffle_cd),
                            tint = if (playbackState.isShuffleEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    IconButton(
                        onClick = onSkipPrevious,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = stringResource(R.string.player_previous_cd),
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    FilledIconButton(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.size(60.dp),
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) {
                                Icons.Rounded.Pause
                            } else {
                                Icons.Rounded.PlayArrow
                            },
                            contentDescription = stringResource(
                                if (playbackState.isPlaying) {
                                    R.string.player_pause_cd
                                } else {
                                    R.string.player_play_cd
                                },
                            ),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.player_next_cd),
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    IconButton(onClick = onCycleRepeatMode) {
                        val repeatIcon = when (playbackState.repeatMode) {
                            RepeatMode.ONE -> Icons.Rounded.RepeatOne
                            RepeatMode.OFF, RepeatMode.ALL -> Icons.Rounded.Repeat
                        }
                        val repeatTint = when (playbackState.repeatMode) {
                            RepeatMode.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
                            RepeatMode.ALL, RepeatMode.ONE -> MaterialTheme.colorScheme.primary
                        }
                        Icon(
                            imageVector = repeatIcon,
                            contentDescription = stringResource(R.string.player_repeat_cd),
                            tint = repeatTint,
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                // Large rounded album artwork
                ArtworkImage(
                    artworkUri = track.artworkUri,
                    contentDescription = track.title,
                    shape = RoundedCornerShape(24.dp),
                    fallbackType = ArtworkFallbackType.ALBUM,
                    iconSize = 72.dp,
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .aspectRatio(1f),
                )

                Spacer(modifier = Modifier.height(24.dp))

                // Title, Artist, Album + Favorite Heart
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = track.title.ifBlank { stringResource(R.string.unknown_title) },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(),
                        )
                        Text(
                            text = track.artistName.ifBlank { stringResource(R.string.unknown_artist) },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable {
                                onCollapse()
                                onGoToArtist(track.artistId)
                            },
                        )
                        Text(
                            text = track.albumTitle.ifBlank { stringResource(R.string.unknown_album) },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable {
                                onCollapse()
                                onGoToAlbum(track.albumId)
                            },
                        )
                    }
                    IconButton(onClick = { onToggleFavorite(track.id) }) {
                        Icon(
                            imageVector = if (track.isFavorite) {
                                Icons.Rounded.Favorite
                            } else {
                                Icons.Rounded.FavoriteBorder
                            },
                            contentDescription = stringResource(
                                if (track.isFavorite) {
                                    R.string.action_unfavorite
                                } else {
                                    R.string.action_favorite
                                },
                            ),
                            tint = if (track.isFavorite) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Audio quality badge + A-B loop indicator
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AudioQualityBadge(
                        audioQuality = track.audioQuality,
                        compact = false,
                    )
                    if (playbackState.abLoop.isEnabled && playbackState.abLoop.isValid) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.controls_ab_loop_active),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Seekbar + elapsed / remaining time
                val durationMs = playbackState.durationMs.takeIf { it > 0L } ?: track.durationMs.coerceAtLeast(1L)
                var isScrubbing by remember(track.id) { mutableStateOf(false) }
                var scrubPositionMs by remember(track.id) { mutableFloatStateOf(0f) }

                val displayedPosMs = if (isScrubbing) {
                    scrubPositionMs.toLong()
                } else {
                    playbackState.positionMs.coerceIn(0L, durationMs)
                }

                Slider(
                    value = displayedPosMs.toFloat(),
                    onValueChange = { value ->
                        isScrubbing = true
                        scrubPositionMs = value
                    },
                    onValueChangeFinished = {
                        isScrubbing = false
                        onSeekTo(scrubPositionMs.toLong())
                    },
                    valueRange = 0f..durationMs.toFloat(),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatDuration(displayedPosMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = formatRemainingDuration(displayedPosMs, durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Transport controls: Shuffle / Prev / Play-Pause / Next / Repeat
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onToggleShuffle) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = stringResource(R.string.player_shuffle_cd),
                            tint = if (playbackState.isShuffleEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    IconButton(
                        onClick = onSkipPrevious,
                        modifier = Modifier.size(52.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = stringResource(R.string.player_previous_cd),
                            modifier = Modifier.size(34.dp),
                        )
                    }

                    FilledIconButton(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.size(72.dp),
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) {
                                Icons.Rounded.Pause
                            } else {
                                Icons.Rounded.PlayArrow
                            },
                            contentDescription = stringResource(
                                if (playbackState.isPlaying) {
                                    R.string.player_pause_cd
                                } else {
                                    R.string.player_play_cd
                                },
                            ),
                            modifier = Modifier.size(38.dp),
                        )
                    }

                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier.size(52.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.player_next_cd),
                            modifier = Modifier.size(34.dp),
                        )
                    }

                    IconButton(onClick = onCycleRepeatMode) {
                        val repeatIcon = when (playbackState.repeatMode) {
                            RepeatMode.ONE -> Icons.Rounded.RepeatOne
                            RepeatMode.OFF, RepeatMode.ALL -> Icons.Rounded.Repeat
                        }
                        val repeatTint = when (playbackState.repeatMode) {
                            RepeatMode.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
                            RepeatMode.ALL, RepeatMode.ONE -> MaterialTheme.colorScheme.primary
                        }
                        Icon(
                            imageVector = repeatIcon,
                            contentDescription = stringResource(R.string.player_repeat_cd),
                            tint = repeatTint,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Bottom utility row: Queue, Sleep Timer (with active countdown badge), Speed & Loop
                val sleepBadge = when {
                    !playbackState.sleepTimer.isActive -> null
                    playbackState.sleepTimer.stopAfterCurrentTrack -> stringResource(R.string.sleep_timer_end_of_track)
                    else -> formatCountdown(playbackState.sleepTimer.remainingMs)
                }
                val controlsActive = playbackState.playbackSpeed != 1.0f ||
                    playbackState.playbackPitch != 1.0f ||
                    (playbackState.abLoop.isEnabled && playbackState.abLoop.isValid)
                val controlsBadge = if (playbackState.playbackSpeed != 1.0f) {
                    stringResource(R.string.controls_multiplier_value, playbackState.playbackSpeed)
                } else {
                    null
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PlayerUtilityChip(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        label = stringResource(R.string.player_queue),
                        badge = playbackState.queue.size.takeIf { it > 0 }?.toString(),
                        isActive = false,
                        onClick = { showQueueSheet = true },
                        modifier = Modifier.weight(1f),
                    )
                    PlayerUtilityChip(
                        icon = Icons.Rounded.Bedtime,
                        label = stringResource(R.string.player_sleep_timer),
                        badge = sleepBadge,
                        isActive = playbackState.sleepTimer.isActive,
                        onClick = { showSleepTimerSheet = true },
                        modifier = Modifier.weight(1f),
                    )
                    PlayerUtilityChip(
                        icon = Icons.Rounded.Tune,
                        label = stringResource(R.string.player_playback_controls),
                        badge = controlsBadge,
                        isActive = controlsActive,
                        onClick = { showControlsSheet = true },
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    if (showQueueSheet) {
        QueueSheet(
            queue = playbackState.queue,
            currentIndex = playbackState.currentIndex,
            onDismiss = { showQueueSheet = false },
            onSelectIndex = onSelectQueueIndex,
            onMoveItem = onMoveQueueItem,
            onRemoveItem = onRemoveQueueItem,
            onClearQueue = onClearQueue,
            onSaveQueueAsPlaylist = onSaveQueueAsPlaylist,
        )
    }

    if (showSleepTimerSheet) {
        SleepTimerSheet(
            sleepTimer = playbackState.sleepTimer,
            onDismiss = { showSleepTimerSheet = false },
            onSetMinutes = onSetSleepTimerMinutes,
            onSetEndOfTrack = onSetSleepTimerEndOfTrack,
            onCancelTimer = onCancelSleepTimer,
        )
    }

    if (showControlsSheet) {
        PlaybackControlsSheet(
            speed = playbackState.playbackSpeed,
            pitch = playbackState.playbackPitch,
            abLoop = playbackState.abLoop,
            onDismiss = { showControlsSheet = false },
            onSpeedChange = onSetSpeed,
            onPitchChange = onSetPitch,
            onResetSpeedPitch = onResetSpeedPitch,
            onSetLoopA = onSetLoopA,
            onSetLoopB = onSetLoopB,
            onClearLoop = onClearLoop,
        )
    }
}

@Composable
private fun PlayerUtilityChip(
    icon: ImageVector,
    label: String,
    badge: String?,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (isActive) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (isActive) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = badge ?: label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
