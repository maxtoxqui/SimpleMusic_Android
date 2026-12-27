package com.simpleopen.music.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.simpleopen.music.R
import com.simpleopen.music.domain.model.LibrarySourceMode

/**
 * Synced 3-way segmented switch controlling whether Offline, Both, or Online tracks are shown.
 */
@Composable
fun SourceModeSelector(
    selectedMode: LibrarySourceMode,
    onModeSelected: (LibrarySourceMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(
        Triple(LibrarySourceMode.OFFLINE, R.string.source_mode_offline, Icons.Rounded.Smartphone),
        Triple(LibrarySourceMode.BOTH, R.string.source_mode_both, Icons.Rounded.AllInclusive),
        Triple(LibrarySourceMode.ONLINE, R.string.source_mode_online, Icons.Rounded.CloudQueue),
    )

    SingleChoiceSegmentedButtonRow(
        modifier = modifier.fillMaxWidth(),
    ) {
        options.forEachIndexed { index, (mode, labelRes, icon) ->
            val selected = selectedMode == mode
            SegmentedButton(
                selected = selected,
                onClick = { onModeSelected(mode) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                icon = {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}
