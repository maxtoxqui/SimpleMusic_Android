package com.simpleopen.music.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.simpleopen.music.R
import com.simpleopen.music.domain.model.DownloadStatus
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.domain.model.TrackSourceType

/**
 * Compact source indicator distinguishing local device files, downloaded Subsonic tracks,
 * and online-only Subsonic streams (or active download progress).
 */
@Composable
fun TrackSourceIcon(
    track: Track,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
) {
    when (track.downloadStatus) {
        DownloadStatus.DOWNLOADING,
        DownloadStatus.QUEUED -> {
            CircularProgressIndicator(
                modifier = modifier.size(size - 2.dp),
                strokeWidth = 1.8.dp,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        else -> {
            val (icon, tint, descriptionRes) = when (track.sourceType) {
                TrackSourceType.LOCAL -> Triple(
                    Icons.Rounded.Smartphone,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    R.string.track_source_local,
                )
                TrackSourceType.DOWNLOADED_SUBSONIC -> Triple(
                    Icons.Rounded.DownloadDone,
                    MaterialTheme.colorScheme.primary,
                    R.string.track_source_downloaded,
                )
                TrackSourceType.ONLINE_SUBSONIC -> Triple(
                    Icons.Rounded.CloudQueue,
                    MaterialTheme.colorScheme.secondary,
                    R.string.track_source_online,
                )
            }
            Icon(
                imageVector = icon,
                contentDescription = stringResource(descriptionRes),
                tint = tint,
                modifier = modifier.size(size),
            )
        }
    }
}
