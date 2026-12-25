package com.simpleopen.music.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.simpleopen.music.R
import com.simpleopen.music.domain.lyrics.LrcParser
import com.simpleopen.music.domain.model.LyricLine
import com.simpleopen.music.domain.model.LyricsResult
import com.simpleopen.music.domain.model.LyricsSource
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val MANUAL_SCROLL_PAUSE_MS = 4_000L

@Composable
fun SyncedLyricsView(
    lyricsUiState: LyricsUiState,
    positionMs: Long,
    onSeekTo: (Long) -> Unit,
    onRefresh: () -> Unit,
    onExportLrc: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        LyricsHeaderBar(
            lyricsUiState = lyricsUiState,
            onRefresh = onRefresh,
            onExportLrc = onExportLrc,
        )

        when (lyricsUiState) {
            is LyricsUiState.Idle,
            is LyricsUiState.Loading,
            -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = stringResource(R.string.lyrics_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            is LyricsUiState.Empty -> {
                LyricsStatusMessage(
                    icon = if (lyricsUiState.offlineBlocked) {
                        Icons.Rounded.CloudOff
                    } else {
                        Icons.Rounded.Lyrics
                    },
                    title = stringResource(R.string.lyrics_not_found),
                    subtitle = stringResource(
                        if (lyricsUiState.offlineBlocked) {
                            R.string.lyrics_offline_unavailable
                        } else {
                            R.string.lyrics_not_found_subtitle
                        },
                    ),
                    actionLabel = if (lyricsUiState.offlineBlocked) {
                        null
                    } else {
                        stringResource(R.string.lyrics_search_online)
                    },
                    onAction = onRefresh,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }

            is LyricsUiState.Error -> {
                LyricsStatusMessage(
                    icon = Icons.Rounded.Lyrics,
                    title = stringResource(R.string.lyrics_error, lyricsUiState.message),
                    subtitle = stringResource(R.string.lyrics_not_found_subtitle),
                    actionLabel = stringResource(R.string.lyrics_search_online),
                    onAction = onRefresh,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }

            is LyricsUiState.Loaded -> {
                val result = lyricsUiState.result
                if (result.isInstrumental && !result.hasLyrics) {
                    LyricsStatusMessage(
                        icon = Icons.Rounded.MusicNote,
                        title = stringResource(R.string.lyrics_instrumental),
                        subtitle = stringResource(R.string.lyrics_instrumental_subtitle),
                        actionLabel = null,
                        onAction = onRefresh,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                } else {
                    LyricsLinesList(
                        result = result,
                        positionMs = positionMs,
                        onSeekTo = onSeekTo,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsHeaderBar(
    lyricsUiState: LyricsUiState,
    onRefresh: () -> Unit,
    onExportLrc: () -> Unit,
) {
    val loadedResult = (lyricsUiState as? LyricsUiState.Loaded)?.result

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (loadedResult != null) {
            val sourceLabel = when (loadedResult.source) {
                LyricsSource.SIDECAR_LRC -> stringResource(R.string.lyrics_source_sidecar)
                LyricsSource.EMBEDDED -> stringResource(R.string.lyrics_source_embedded)
                LyricsSource.SUBSONIC -> stringResource(R.string.lyrics_source_subsonic)
                LyricsSource.LRCLIB -> stringResource(R.string.lyrics_source_lrclib)
                LyricsSource.NONE -> ""
            }
            if (sourceLabel.isNotEmpty()) {
                LyricsBadgeChip(text = sourceLabel, emphasized = true)
            }
            if (loadedResult.fromCache) {
                LyricsBadgeChip(
                    text = stringResource(R.string.lyrics_source_cached),
                    emphasized = false,
                )
            }
            if (loadedResult.hasLyrics && !loadedResult.parsed.isSynced) {
                LyricsBadgeChip(
                    text = stringResource(R.string.lyrics_unsynced_badge),
                    emphasized = false,
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        if (loadedResult != null && loadedResult.hasLyrics) {
            IconButton(onClick = onExportLrc) {
                Icon(
                    imageVector = Icons.Rounded.SaveAlt,
                    contentDescription = stringResource(R.string.lyrics_save_lrc_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        IconButton(onClick = onRefresh) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.lyrics_refresh_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LyricsBadgeChip(
    text: String,
    emphasized: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (emphasized) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = if (emphasized) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun LyricsLinesList(
    result: LyricsResult,
    positionMs: Long,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val parsed = result.parsed
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val activeLineIndex = remember(parsed, positionMs) {
        LrcParser.findActiveLineIndex(parsed, positionMs)
    }

    val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
    var lastUserScrollMs by remember(result) { mutableLongStateOf(0L) }
    LaunchedEffect(isUserDragging) {
        if (isUserDragging) {
            lastUserScrollMs = System.currentTimeMillis()
        }
    }

    // Center active line smoothly when synced and user isn't manually scrolling.
    LaunchedEffect(activeLineIndex, parsed.isSynced, isUserDragging) {
        if (!parsed.isSynced || activeLineIndex < 0 || isUserDragging) return@LaunchedEffect
        val elapsedSinceManualScroll = System.currentTimeMillis() - lastUserScrollMs
        if (lastUserScrollMs > 0L && elapsedSinceManualScroll < MANUAL_SCROLL_PAUSE_MS) {
            return@LaunchedEffect
        }
        val visibleItems = listState.layoutInfo.visibleItemsInfo
        val viewportHeight = listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset
        val targetOffset = if (viewportHeight > 0) -(viewportHeight / 3) else 0
        if (visibleItems.isNotEmpty() || activeLineIndex == 0) {
            listState.animateScrollToItem(
                index = activeLineIndex,
                scrollOffset = targetOffset,
            )
        }
    }

    val isScrolledAway by remember(activeLineIndex, parsed.isSynced) {
        derivedStateOf {
            if (!parsed.isSynced || activeLineIndex < 0) {
                false
            } else {
                val visible = listState.layoutInfo.visibleItemsInfo
                if (visible.isEmpty()) {
                    false
                } else {
                    visible.none { it.index == activeLineIndex } ||
                        abs(visible[visible.size / 2].index - activeLineIndex) > 3
                }
            }
        }
    }

    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = 48.dp, horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(
                items = parsed.lines,
                key = { index, line -> "${index}_${line.timestampMs}" },
            ) { index, line ->
                val isActive = parsed.isSynced && index == activeLineIndex
                val isPast = parsed.isSynced && activeLineIndex >= 0 && index < activeLineIndex
                LyricLineRow(
                    line = line,
                    isSynced = parsed.isSynced,
                    isActive = isActive,
                    isPast = isPast,
                    positionMs = positionMs,
                    onClick = {
                        if (parsed.isSynced) {
                            lastUserScrollMs = 0L
                            onSeekTo(line.timestampMs)
                        }
                    },
                )
            }
        }

        AnimatedVisibility(
            visible = isScrolledAway,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp),
        ) {
            FilledTonalButton(
                onClick = {
                    lastUserScrollMs = 0L
                    scope.launch {
                        val viewportHeight = listState.layoutInfo.viewportEndOffset -
                            listState.layoutInfo.viewportStartOffset
                        val targetOffset = if (viewportHeight > 0) -(viewportHeight / 3) else 0
                        listState.animateScrollToItem(
                            index = activeLineIndex.coerceAtLeast(0),
                            scrollOffset = targetOffset,
                        )
                    }
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.lyrics_sync_jump))
            }
        }
    }
}

@Composable
private fun LyricLineRow(
    line: LyricLine,
    isSynced: Boolean,
    isActive: Boolean,
    isPast: Boolean,
    positionMs: Long,
    onClick: () -> Unit,
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val upcomingColor = if (isSynced) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isPast) 0.55f else 0.72f)
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val inactiveWordColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)

    val textContent = line.text
    if (textContent.isEmpty()) {
        Spacer(modifier = Modifier.height(10.dp))
        return
    }

    val rowModifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(10.dp))
        .then(if (isSynced) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(horizontal = 8.dp, vertical = 6.dp)

    if (isActive && line.words.isNotEmpty()) {
        val activeWordIdx = remember(line, positionMs) {
            LrcParser.findActiveWordIndex(line, positionMs)
        }
        val annotated = remember(line.words, activeWordIdx, activeColor, inactiveWordColor) {
            buildAnnotatedString {
                line.words.forEachIndexed { idx, word ->
                    val style = if (idx <= activeWordIdx) {
                        SpanStyle(color = activeColor, fontWeight = FontWeight.Bold)
                    } else {
                        SpanStyle(color = inactiveWordColor, fontWeight = FontWeight.SemiBold)
                    }
                    pushStyle(style)
                    append(word.text)
                    pop()
                }
            }
        }
        Text(
            text = annotated,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Start,
            modifier = rowModifier,
        )
    } else {
        Text(
            text = textContent,
            style = if (isActive) {
                MaterialTheme.typography.titleLarge
            } else {
                MaterialTheme.typography.titleMedium
            },
            fontWeight = when {
                isActive -> FontWeight.Bold
                !isSynced -> FontWeight.Normal
                else -> FontWeight.Medium
            },
            color = if (isActive) activeColor else upcomingColor,
            textAlign = TextAlign.Start,
            modifier = rowModifier,
        )
    }
}

@Composable
private fun LyricsStatusMessage(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String?,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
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
        if (actionLabel != null) {
            Spacer(modifier = Modifier.height(16.dp))
            FilledTonalButton(onClick = onAction) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = actionLabel)
            }
        }
    }
}
