package com.simpleopen.music.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.simpleopen.music.domain.model.AudioQuality

@Composable
fun AudioQualityBadge(
    audioQuality: AudioQuality,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val label = audioQuality.formatBadge()
    if (label.isBlank()) return

    val isHiRes = audioQuality.isHiRes
    val isLossless = audioQuality.isLossless

    val containerColor = when {
        isHiRes -> MaterialTheme.colorScheme.primaryContainer
        isLossless -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        isHiRes -> MaterialTheme.colorScheme.onPrimaryContainer
        isLossless -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = when {
        isHiRes -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        isLossless -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(0.75.dp, borderColor),
    ) {
        Text(
            text = label,
            style = if (compact) {
                MaterialTheme.typography.labelSmall
            } else {
                MaterialTheme.typography.labelMedium
            },
            fontWeight = if (isHiRes || isLossless) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(
                horizontal = if (compact) 6.dp else 10.dp,
                vertical = if (compact) 2.dp else 4.dp,
            ),
        )
    }
}
