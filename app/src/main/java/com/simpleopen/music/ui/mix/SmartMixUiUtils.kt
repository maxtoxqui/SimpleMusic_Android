package com.simpleopen.music.ui.mix

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.simpleopen.music.R
import com.simpleopen.music.domain.model.SmartMix
import com.simpleopen.music.domain.model.SmartMixType
import com.simpleopen.music.ui.components.ArtworkFallbackType
import com.simpleopen.music.ui.components.ArtworkImage

@Composable
fun SmartMix.localizedTitle(): String = when (type) {
    SmartMixType.WEEKLY_TOP -> stringResource(R.string.mix_weekly_top)
    SmartMixType.MONTHLY_TOP -> stringResource(R.string.mix_monthly_top)
    SmartMixType.UNPLAYED_DEEP_CUTS -> stringResource(R.string.mix_unplayed_deep_cuts)
    SmartMixType.FORGOTTEN_GEMS -> stringResource(R.string.mix_forgotten_gems)
    SmartMixType.OFFLINE_ONLY -> stringResource(R.string.mix_offline_only)
    SmartMixType.GENRE_MIX -> stringResource(R.string.mix_genre_title, seedGenre.orEmpty())
    SmartMixType.DECADE_MIX -> stringResource(R.string.mix_decade_title, seedDecade ?: 0)
    SmartMixType.ARTIST_RADIO -> stringResource(R.string.mix_artist_radio_title, seedArtistName.orEmpty())
}

@Composable
fun SmartMix.localizedSubtitle(): String = when (type) {
    SmartMixType.WEEKLY_TOP -> stringResource(R.string.mix_weekly_top_subtitle)
    SmartMixType.MONTHLY_TOP -> stringResource(R.string.mix_monthly_top_subtitle)
    SmartMixType.UNPLAYED_DEEP_CUTS -> stringResource(R.string.mix_unplayed_deep_cuts_subtitle)
    SmartMixType.FORGOTTEN_GEMS -> stringResource(R.string.mix_forgotten_gems_subtitle)
    SmartMixType.OFFLINE_ONLY -> stringResource(R.string.mix_offline_only_subtitle)
    SmartMixType.GENRE_MIX -> stringResource(R.string.mix_genre_subtitle, seedGenre.orEmpty())
    SmartMixType.DECADE_MIX -> stringResource(R.string.mix_decade_subtitle, seedDecade ?: 0)
    SmartMixType.ARTIST_RADIO -> stringResource(R.string.mix_artist_radio_subtitle, seedArtistName.orEmpty())
}

fun resolveLocalizedMixTitle(resources: Resources, mix: SmartMix): String = when (mix.type) {
    SmartMixType.WEEKLY_TOP -> resources.getString(R.string.mix_weekly_top)
    SmartMixType.MONTHLY_TOP -> resources.getString(R.string.mix_monthly_top)
    SmartMixType.UNPLAYED_DEEP_CUTS -> resources.getString(R.string.mix_unplayed_deep_cuts)
    SmartMixType.FORGOTTEN_GEMS -> resources.getString(R.string.mix_forgotten_gems)
    SmartMixType.OFFLINE_ONLY -> resources.getString(R.string.mix_offline_only)
    SmartMixType.GENRE_MIX -> resources.getString(R.string.mix_genre_title, mix.seedGenre.orEmpty())
    SmartMixType.DECADE_MIX -> resources.getString(R.string.mix_decade_title, mix.seedDecade ?: 0)
    SmartMixType.ARTIST_RADIO -> resources.getString(R.string.mix_artist_radio_title, mix.seedArtistName.orEmpty())
}

fun resolveLocalizedMixSubtitle(resources: Resources, mix: SmartMix): String = when (mix.type) {
    SmartMixType.WEEKLY_TOP -> resources.getString(R.string.mix_weekly_top_subtitle)
    SmartMixType.MONTHLY_TOP -> resources.getString(R.string.mix_monthly_top_subtitle)
    SmartMixType.UNPLAYED_DEEP_CUTS -> resources.getString(R.string.mix_unplayed_deep_cuts_subtitle)
    SmartMixType.FORGOTTEN_GEMS -> resources.getString(R.string.mix_forgotten_gems_subtitle)
    SmartMixType.OFFLINE_ONLY -> resources.getString(R.string.mix_offline_only_subtitle)
    SmartMixType.GENRE_MIX -> resources.getString(R.string.mix_genre_subtitle, mix.seedGenre.orEmpty())
    SmartMixType.DECADE_MIX -> resources.getString(R.string.mix_decade_subtitle, mix.seedDecade ?: 0)
    SmartMixType.ARTIST_RADIO -> resources.getString(R.string.mix_artist_radio_subtitle, mix.seedArtistName.orEmpty())
}

fun SmartMixType.icon(): ImageVector = when (this) {
    SmartMixType.WEEKLY_TOP -> Icons.Rounded.GraphicEq
    SmartMixType.MONTHLY_TOP -> Icons.Rounded.CalendarMonth
    SmartMixType.UNPLAYED_DEEP_CUTS -> Icons.Rounded.Explore
    SmartMixType.FORGOTTEN_GEMS -> Icons.Rounded.History
    SmartMixType.GENRE_MIX -> Icons.Rounded.AutoAwesome
    SmartMixType.DECADE_MIX -> Icons.Rounded.CalendarMonth
    SmartMixType.ARTIST_RADIO -> Icons.Rounded.Radio
    SmartMixType.OFFLINE_ONLY -> Icons.Rounded.CloudOff
}

@Composable
fun SmartMixArtworkCollage(
    mix: SmartMix,
    contentDescription: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
) {
    val artworks = mix.artworkUris
    Surface(
        modifier = modifier.clip(shape),
        shape = shape,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        when {
            artworks.size >= 4 -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        ArtworkImage(
                            artworkUri = artworks[0],
                            contentDescription = contentDescription,
                            shape = RoundedCornerShape(0.dp),
                            fallbackType = ArtworkFallbackType.ALBUM,
                            iconSize = 20.dp,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        ArtworkImage(
                            artworkUri = artworks[1],
                            contentDescription = null,
                            shape = RoundedCornerShape(0.dp),
                            fallbackType = ArtworkFallbackType.ALBUM,
                            iconSize = 20.dp,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        ArtworkImage(
                            artworkUri = artworks[2],
                            contentDescription = null,
                            shape = RoundedCornerShape(0.dp),
                            fallbackType = ArtworkFallbackType.ALBUM,
                            iconSize = 20.dp,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        ArtworkImage(
                            artworkUri = artworks[3],
                            contentDescription = null,
                            shape = RoundedCornerShape(0.dp),
                            fallbackType = ArtworkFallbackType.ALBUM,
                            iconSize = 20.dp,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }

            artworks.isNotEmpty() -> {
                ArtworkImage(
                    artworkUri = artworks.first(),
                    contentDescription = contentDescription,
                    shape = shape,
                    fallbackType = ArtworkFallbackType.ALBUM,
                    iconSize = 36.dp,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            else -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = mix.type.icon(),
                        contentDescription = contentDescription,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SaveMixAsPlaylistDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.mix_save_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text(stringResource(R.string.mix_save_dialog_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim()) },
                enabled = name.isNotBlank(),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
fun formatListeningDuration(durationMs: Long): String {
    val totalMinutes = (durationMs.coerceAtLeast(0L) / 60_000L).toInt()
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) {
        stringResource(R.string.stats_hours_minutes_format, hours, minutes)
    } else {
        stringResource(R.string.stats_minutes_format, totalMinutes)
    }
}
