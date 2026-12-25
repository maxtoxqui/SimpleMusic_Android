package com.simpleopen.music.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simpleopen.music.R
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.domain.model.StreamingQuality
import com.simpleopen.music.ui.components.formatBytes
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

private val QUALITY_OPTIONS: List<Pair<StreamingQuality, Int>> = listOf(
    StreamingQuality.RAW to R.string.quality_raw,
    StreamingQuality.OPUS_320 to R.string.quality_opus_320,
    StreamingQuality.OPUS_192 to R.string.quality_opus_192,
    StreamingQuality.OPUS_128 to R.string.quality_opus_128,
    StreamingQuality.MP3_320 to R.string.quality_mp3_320,
    StreamingQuality.MP3_192 to R.string.quality_mp3_192,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StorageScreen(
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StorageViewModel = hiltViewModel(),
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val summary by viewModel.storageSummary.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showDeleteAllDialog by remember { mutableStateOf(false) }

    val cacheClearedMsg = stringResource(R.string.storage_cache_cleared)
    val downloadsClearedMsg = stringResource(R.string.storage_downloads_cleared)

    LaunchedEffect(Unit) {
        viewModel.refreshSummary()
    }

    val downloadFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            viewModel.setCustomDownloadFolderUri(uri.toString())
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.storage_title)) },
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
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (activeDownloads.isNotEmpty()) {
                item(key = "active_downloads") {
                    StorageSectionCard(title = stringResource(R.string.downloads_active_header)) {
                        Text(
                            text = stringResource(
                                R.string.notification_download_progress,
                                activeDownloads.first().title,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            // Section 1: Streaming Quality (Wi-Fi & Cellular)
            item(key = "section_streaming_quality") {
                StorageSectionCard(title = stringResource(R.string.storage_streaming_section)) {
                    Text(
                        text = stringResource(R.string.settings_wifi_quality),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        QUALITY_OPTIONS.forEach { (quality, labelRes) ->
                            FilterChip(
                                selected = prefs.wifiStreamQuality == quality,
                                onClick = { viewModel.setWifiStreamQuality(quality) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    Text(
                        text = stringResource(R.string.settings_cellular_quality),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        QUALITY_OPTIONS.forEach { (quality, labelRes) ->
                            FilterChip(
                                selected = prefs.cellularStreamQuality == quality,
                                onClick = { viewModel.setCellularStreamQuality(quality) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                }
            }

            // Section 2: Download Folder & Stream Cache Limit
            item(key = "section_download_folder_and_cache") {
                StorageSectionCard(title = stringResource(R.string.storage_download_folder)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (prefs.customDownloadFolderUri == null) {
                                    stringResource(R.string.storage_download_folder_default)
                                } else {
                                    stringResource(R.string.storage_download_folder_custom)
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = prefs.customDownloadFolderUri?.let { formatSafFolderLabel(it) }
                                    ?: stringResource(R.string.storage_download_folder_default_path),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(onClick = { downloadFolderPicker.launch(null) }) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.storage_download_folder_choose))
                        }
                        if (prefs.customDownloadFolderUri != null) {
                            TextButton(onClick = { viewModel.setCustomDownloadFolderUri(null) }) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.storage_download_folder_reset))
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    Text(
                        text = stringResource(R.string.storage_stream_cache_limit),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.storage_stream_cache_limit_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AppPreferences.STREAM_CACHE_LIMIT_OPTIONS_MB.forEach { limitMb ->
                            FilterChip(
                                selected = prefs.streamCacheLimitMb == limitMb,
                                onClick = { viewModel.setStreamCacheLimitMb(limitMb) },
                                label = { Text(stringResource(cacheLimitLabelRes(limitMb))) },
                            )
                        }
                    }
                }
            }

            // Section 3: Storage Breakdown Dashboard
            item(key = "section_storage_breakdown") {
                StorageSectionCard(title = stringResource(R.string.storage_breakdown_section)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.storage_total_used),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = formatBytes(summary.totalBytes),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    // Offline downloads row
                    StorageBreakdownRow(
                        title = stringResource(R.string.storage_downloads),
                        detail = stringResource(
                            R.string.storage_downloads_detail,
                            summary.downloadCount,
                            formatBytes(summary.downloadsBytes),
                        ),
                        actionLabel = stringResource(R.string.action_delete),
                        actionEnabled = summary.downloadCount > 0 || summary.downloadsBytes > 0L,
                        isDestructive = true,
                        onAction = { showDeleteAllDialog = true },
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    // Audio Stream Cache row
                    StorageBreakdownRow(
                        title = stringResource(R.string.storage_stream_cache),
                        detail = formatBytes(summary.streamCacheBytes),
                        actionLabel = stringResource(R.string.action_clear),
                        actionEnabled = summary.streamCacheBytes > 0L,
                        isDestructive = false,
                        onAction = {
                            viewModel.clearStreamCache {
                                onShowMessage(cacheClearedMsg)
                            }
                        },
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    // Artwork Cache row
                    StorageBreakdownRow(
                        title = stringResource(R.string.storage_artwork_cache),
                        detail = formatBytes(summary.artworkCacheBytes),
                        actionLabel = stringResource(R.string.action_clear),
                        actionEnabled = summary.artworkCacheBytes > 0L,
                        isDestructive = false,
                        onAction = {
                            viewModel.clearArtworkCache {
                                onShowMessage(cacheClearedMsg)
                            }
                        },
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showDeleteAllDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            title = { Text(stringResource(R.string.storage_delete_all_downloads)) },
            text = {
                Text(
                    stringResource(
                        R.string.storage_delete_all_downloads_confirm,
                        summary.downloadCount,
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteAllDialog = false
                        viewModel.clearAllDownloads {
                            onShowMessage(downloadsClearedMsg)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun StorageSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun StorageBreakdownRow(
    title: String,
    detail: String,
    actionLabel: String,
    actionEnabled: Boolean,
    isDestructive: Boolean,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        OutlinedButton(
            onClick = onAction,
            enabled = actionEnabled,
            colors = if (isDestructive) {
                ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                )
            } else {
                ButtonDefaults.outlinedButtonColors()
            },
        ) {
            if (isDestructive) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(actionLabel)
        }
    }
}

@StringRes
private fun cacheLimitLabelRes(limitMb: Int): Int = when (limitMb) {
    512 -> R.string.storage_cache_512mb
    2048 -> R.string.storage_cache_2gb
    else -> R.string.storage_cache_1gb
}

private fun formatSafFolderLabel(raw: String): String {
    val decoded = runCatching {
        URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
    }.getOrDefault(raw)
    val treeIdx = decoded.indexOf("/tree/")
    if (treeIdx >= 0) {
        val segment = decoded.substring(treeIdx + "/tree/".length).substringBefore('?')
        val colonIdx = segment.indexOf(':')
        if (colonIdx >= 0) {
            val volume = segment.substring(0, colonIdx)
            val relative = segment.substring(colonIdx + 1).trimStart('/')
            return if (volume.equals("primary", ignoreCase = true)) {
                if (relative.isEmpty()) "/" else "/$relative"
            } else {
                if (relative.isEmpty()) volume else "$volume/$relative"
            }
        }
        return segment
    }
    return decoded
}
