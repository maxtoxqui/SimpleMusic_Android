package com.simpleopen.music.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simpleopen.music.BuildConfig
import com.simpleopen.music.R
import com.simpleopen.music.data.local.scanner.ScannerFilter
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.domain.model.AudioFocusPolicy
import com.simpleopen.music.domain.model.MetadataNetworkPolicy
import com.simpleopen.music.domain.model.MetadataRefreshInterval
import com.simpleopen.music.domain.model.ReplayGainMode
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.simpleopen.i18n.AppLanguage
import com.simpleopen.music.simpleopen.i18n.LocaleManager
import com.simpleopen.music.simpleopen.theme.ThemeMode
import com.simpleopen.music.ui.components.rememberAudioPermissionRequester
import com.simpleopen.music.ui.components.rememberBluetoothConnectPermissionRequester
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

private val MIN_DURATION_OPTIONS = listOf(0, 15, 30, 60)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenServers: () -> Unit,
    onOpenStorage: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val serverCount by viewModel.serverCount.collectAsStateWithLifecycle()
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    val hasLastFmApiKey by viewModel.hasLastFmApiKey.collectAsStateWithLifecycle()
    val usbDacStatus by viewModel.usbDacStatus.collectAsStateWithLifecycle()
    val isBackupBusy by viewModel.isBackupBusy.collectAsStateWithLifecycle()
    val metadataCacheSizeBytes by viewModel.metadataCacheSizeBytes.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        viewModel.refreshMetadataCacheSize()
    }
    var showLastFmDialog by remember { mutableStateOf(false) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    val context = LocalContext.current
    val resources = context.resources
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val permissionDeniedMessage = stringResource(R.string.permission_audio_denied)
    val lastFmSavedMessage = stringResource(R.string.settings_lastfm_saved)
    val lastFmClearedMessage = stringResource(R.string.settings_lastfm_cleared)
    val folderFilterRescanMessage = stringResource(R.string.settings_folder_filter_rescan_started)
    val metadataCacheClearedMessage = stringResource(R.string.settings_metadata_cache_cleared)
    val sourceUrl = stringResource(R.string.settings_about_source_url)

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackup(uri) { result ->
                val message = result.fold(
                    onSuccess = { manifest ->
                        resources.getString(
                            R.string.settings_backup_export_success,
                            manifest.playlistCount,
                            manifest.favoriteCount,
                            manifest.playEventCount,
                        )
                    },
                    onFailure = { err ->
                        resources.getString(
                            R.string.settings_backup_export_error,
                            err.message ?: err.javaClass.simpleName,
                        )
                    },
                )
                scope.launch { snackbarHostState.showSnackbar(message) }
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pendingRestoreUri = uri
        }
    }

    val requestScanWithPermission = rememberAudioPermissionRequester(
        onPermissionGranted = { viewModel.rescanLibrary() },
        onPermissionDenied = {
            scope.launch { snackbarHostState.showSnackbar(permissionDeniedMessage) }
        },
    )

    val requestBluetoothForAutoResume = rememberBluetoothConnectPermissionRequester(
        onPermissionGranted = { viewModel.setAutoResumeOnBluetooth(true) },
        onPermissionDenied = { viewModel.setAutoResumeOnBluetooth(false) },
    )

    val whitelistFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            viewModel.addWhitelistedFolder(uri.toString())
            scope.launch { snackbarHostState.showSnackbar(folderFilterRescanMessage) }
        }
    }

    val blacklistFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            viewModel.addBlacklistedFolder(uri.toString())
            scope.launch { snackbarHostState.showSnackbar(folderFilterRescanMessage) }
        }
    }

    val activeLanguage = remember(prefs.languageTag) {
        LocaleManager.getCurrentLanguage()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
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
            // Section 0: Subsonic Servers & Storage Navigation
            item(key = "section_servers_storage") {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_section_servers),
                ) {
                    SettingsNavigationRow(
                        icon = Icons.Rounded.Cloud,
                        title = stringResource(R.string.settings_manage_servers),
                        subtitle = if (serverCount > 0) {
                            stringResource(R.string.settings_manage_servers_count, serverCount)
                        } else {
                            stringResource(R.string.settings_manage_servers_subtitle)
                        },
                        onClick = onOpenServers,
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                    SettingsNavigationRow(
                        icon = Icons.Rounded.Storage,
                        title = stringResource(R.string.settings_manage_storage),
                        subtitle = stringResource(R.string.settings_manage_storage_subtitle),
                        onClick = onOpenStorage,
                    )
                }
            }

            // Section 1: Appearance & Language
            item(key = "section_appearance") {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_section_appearance),
                ) {
                    Text(
                        text = stringResource(R.string.settings_language),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val languageOptions = listOf(
                            AppLanguage.SYSTEM to R.string.settings_language_system,
                            AppLanguage.ENGLISH to R.string.settings_language_english,
                            AppLanguage.SPANISH to R.string.settings_language_spanish,
                        )
                        languageOptions.forEach { (lang, labelRes) ->
                            FilterChip(
                                selected = activeLanguage == lang,
                                onClick = { viewModel.setLanguage(lang) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    Text(
                        text = stringResource(R.string.settings_theme),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val themeOptions = listOf(
                            ThemeMode.SYSTEM to R.string.settings_theme_system,
                            ThemeMode.LIGHT to R.string.settings_theme_light,
                            ThemeMode.DARK to R.string.settings_theme_dark,
                            ThemeMode.AMOLED to R.string.settings_theme_amoled,
                        )
                        themeOptions.forEach { (mode, labelRes) ->
                            FilterChip(
                                selected = prefs.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    val supportsMaterialYou = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_dynamic_color),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(
                                    if (supportsMaterialYou) {
                                        R.string.settings_dynamic_color_subtitle
                                    } else {
                                        R.string.settings_dynamic_color_unsupported
                                    },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = prefs.dynamicColor && supportsMaterialYou,
                            enabled = supportsMaterialYou,
                            onCheckedChange = viewModel::setDynamicColor,
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_album_art_theme),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.settings_album_art_theme_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = prefs.albumArtTheme,
                            onCheckedChange = viewModel::setAlbumArtTheme,
                        )
                    }
                }
            }

            // Section 2: Library & Scanner
            item(key = "section_library") {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_section_library),
                ) {
                    Text(
                        text = stringResource(R.string.settings_min_duration),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_min_duration_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MIN_DURATION_OPTIONS.forEach { seconds ->
                            val label = if (seconds == 0) {
                                stringResource(R.string.settings_min_duration_off)
                            } else {
                                stringResource(R.string.settings_min_duration_seconds, seconds)
                            }
                            FilterChip(
                                selected = prefs.minDurationSeconds == seconds,
                                onClick = { viewModel.setMinDurationSeconds(seconds) },
                                label = { Text(label) },
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    FolderListBlock(
                        title = stringResource(R.string.settings_whitelisted_folders),
                        subtitle = stringResource(R.string.settings_whitelisted_folders_subtitle),
                        folders = prefs.whitelistedFolders.toList().sorted(),
                        onAddFolder = { whitelistFolderPicker.launch(null) },
                        onRemoveFolder = { folder ->
                            viewModel.removeWhitelistedFolder(folder)
                            scope.launch { snackbarHostState.showSnackbar(folderFilterRescanMessage) }
                        },
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    FolderListBlock(
                        title = stringResource(R.string.settings_blacklisted_folders),
                        subtitle = stringResource(R.string.settings_blacklisted_folders_subtitle),
                        folders = prefs.blacklistedFolders.toList().sorted(),
                        onAddFolder = { blacklistFolderPicker.launch(null) },
                        onRemoveFolder = { folder ->
                            viewModel.removeBlacklistedFolder(folder)
                            scope.launch { snackbarHostState.showSnackbar(folderFilterRescanMessage) }
                        },
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    Text(
                        text = stringResource(R.string.settings_rescan_library),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_rescan_library_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    when (val state = scanState) {
                        is ScanState.Scanning -> {
                            val label = if (state.totalCount > 0) {
                                stringResource(
                                    R.string.scan_scanning_progress,
                                    state.scannedCount,
                                    state.totalCount,
                                )
                            } else {
                                stringResource(R.string.scan_in_progress)
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            if (state.totalCount > 0) {
                                LinearProgressIndicator(
                                    progress = { state.progress },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }

                        is ScanState.Completed -> {
                            Text(
                                text = stringResource(R.string.scan_complete, state.tracksFound),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(onClick = requestScanWithPermission) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.scan_rescan_now))
                            }
                        }

                        is ScanState.Error -> {
                            Text(
                                text = stringResource(R.string.scan_error, state.message),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(onClick = requestScanWithPermission) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.scan_rescan_now))
                            }
                        }

                        ScanState.Idle -> {
                            Button(onClick = requestScanWithPermission) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.scan_rescan_now))
                            }
                        }
                    }
                }
            }

            // Section 3: Audio & Playback
            item(key = "section_audio") {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_section_audio),
                ) {
                    Text(
                        text = stringResource(R.string.settings_replaygain),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_replaygain_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val rgOptions = listOf(
                            ReplayGainMode.OFF to R.string.settings_replaygain_off,
                            ReplayGainMode.TRACK to R.string.settings_replaygain_track,
                            ReplayGainMode.ALBUM to R.string.settings_replaygain_album,
                        )
                        rgOptions.forEach { (mode, labelRes) ->
                            FilterChip(
                                selected = prefs.replayGainMode == mode,
                                onClick = { viewModel.setReplayGainMode(mode) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    Text(
                        text = stringResource(R.string.settings_audio_focus),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_audio_focus_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val focusOptions = listOf(
                            AudioFocusPolicy.DUCK to R.string.settings_audio_focus_duck,
                            AudioFocusPolicy.PAUSE to R.string.settings_audio_focus_pause,
                        )
                        focusOptions.forEach { (policy, labelRes) ->
                            FilterChip(
                                selected = prefs.audioFocusPolicy == policy,
                                onClick = { viewModel.setAudioFocusPolicy(policy) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_bt_auto_resume),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.settings_bt_auto_resume_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = prefs.autoResumeOnBluetooth,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    requestBluetoothForAutoResume()
                                } else {
                                    viewModel.setAutoResumeOnBluetooth(false)
                                }
                            },
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    // Crossfade slider (0..12s, preserving gapless album playback)
                    var crossfadeSliderValue by remember(prefs.crossfadeSeconds) {
                        mutableStateOf(prefs.crossfadeSeconds.toFloat())
                    }
                    val displayedCrossfadeSec = crossfadeSliderValue.roundToInt()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_crossfade),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (displayedCrossfadeSec == 0) {
                                stringResource(R.string.settings_crossfade_off)
                            } else {
                                stringResource(R.string.settings_crossfade_seconds, displayedCrossfadeSec)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_crossfade_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = crossfadeSliderValue,
                        onValueChange = { crossfadeSliderValue = it },
                        onValueChangeFinished = {
                            val target = crossfadeSliderValue.roundToInt()
                            if (target != prefs.crossfadeSeconds) {
                                viewModel.setCrossfadeSeconds(target)
                            }
                        },
                        valueRange = 0f..AppPreferences.MAX_CROSSFADE_SECONDS.toFloat(),
                        steps = AppPreferences.MAX_CROSSFADE_SECONDS - 1,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    // Android 14+ USB DAC bit-perfect routing
                    val usbSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                    val usbSubtitle = when {
                        !usbSupported -> stringResource(R.string.settings_usb_bit_perfect_requires_api34)
                        usbDacStatus.connectedDeviceName == null ->
                            stringResource(R.string.settings_usb_bit_perfect_no_device)
                        !usbDacStatus.supportsBitPerfect ->
                            stringResource(
                                R.string.settings_usb_bit_perfect_unsupported,
                                usbDacStatus.connectedDeviceName.orEmpty(),
                            )
                        usbDacStatus.isActive ->
                            stringResource(
                                R.string.settings_usb_bit_perfect_active,
                                usbDacStatus.connectedDeviceName.orEmpty(),
                            )
                        else ->
                            stringResource(
                                R.string.settings_usb_bit_perfect_ready,
                                usbDacStatus.connectedDeviceName.orEmpty(),
                            )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_usb_bit_perfect),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = usbSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = prefs.usbBitPerfectEnabled && usbSupported,
                            enabled = usbSupported,
                            onCheckedChange = viewModel::setUsbBitPerfectEnabled,
                        )
                    }
                }
            }

            // Section 4: Backup & Restore
            item(key = "section_backup") {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_section_backup),
                ) {
                    Text(
                        text = stringResource(R.string.settings_backup_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (isBackupBusy) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(R.string.settings_section_backup),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    exportBackupLauncher.launch("simple-music-backup-${LocalDate.now()}.zip")
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Backup,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.settings_backup_export))
                            }
                            OutlinedButton(
                                onClick = {
                                    importBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Restore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.settings_backup_import))
                            }
                        }
                    }
                }
            }

            // Section 5: Online Metadata & Cache
            item(key = "section_metadata") {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_section_metadata),
                ) {
                    Text(
                        text = stringResource(R.string.settings_metadata_network_policy),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_metadata_network_policy_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val policyOptions = listOf(
                            MetadataNetworkPolicy.ALWAYS to R.string.settings_metadata_policy_always,
                            MetadataNetworkPolicy.WIFI_ONLY to R.string.settings_metadata_policy_wifi,
                            MetadataNetworkPolicy.NEVER to R.string.settings_metadata_policy_never,
                        )
                        policyOptions.forEach { (policy, labelRes) ->
                            FilterChip(
                                selected = prefs.metadataNetworkPolicy == policy,
                                onClick = { viewModel.setMetadataNetworkPolicy(policy) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    Text(
                        text = stringResource(R.string.settings_metadata_refresh_interval),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_metadata_refresh_interval_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val intervalOptions = listOf(
                            MetadataRefreshInterval.DAILY to R.string.settings_metadata_interval_daily,
                            MetadataRefreshInterval.WEEKLY to R.string.settings_metadata_interval_weekly,
                            MetadataRefreshInterval.BIWEEKLY to R.string.settings_metadata_interval_biweekly,
                            MetadataRefreshInterval.MONTHLY to R.string.settings_metadata_interval_monthly,
                            MetadataRefreshInterval.MANUAL to R.string.settings_metadata_interval_manual,
                        )
                        intervalOptions.forEach { (interval, labelRes) ->
                            FilterChip(
                                selected = prefs.metadataRefreshInterval == interval,
                                onClick = { viewModel.setMetadataRefreshInterval(interval) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    Text(
                        text = stringResource(R.string.settings_metadata_cache_limit),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_metadata_cache_limit_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AppPreferences.METADATA_CACHE_LIMIT_OPTIONS_MB.forEach { limitMb ->
                            val label = when (limitMb) {
                                0 -> stringResource(R.string.settings_metadata_cache_unlimited)
                                1024 -> stringResource(R.string.storage_cache_1gb)
                                else -> stringResource(R.string.settings_metadata_cache_mb, limitMb)
                            }
                            FilterChip(
                                selected = prefs.metadataCacheLimitMb == limitMb,
                                onClick = { viewModel.setMetadataCacheLimitMb(limitMb) },
                                label = { Text(label) },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.settings_metadata_cache_used,
                                Formatter.formatShortFileSize(context, metadataCacheSizeBytes),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = {
                                viewModel.clearMetadataCache {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(metadataCacheClearedMessage)
                                    }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_metadata_clear_cache))
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp))

                    Text(
                        text = stringResource(R.string.settings_metadata_keyless_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingsNavigationRow(
                        icon = Icons.Rounded.Key,
                        title = stringResource(R.string.settings_lastfm_api_key),
                        subtitle = stringResource(
                            if (hasLastFmApiKey) {
                                R.string.settings_lastfm_api_key_configured
                            } else {
                                R.string.settings_lastfm_api_key_not_set
                            },
                        ),
                        onClick = { showLastFmDialog = true },
                    )
                }
            }

            // Section 6: About
            item(key = "section_about") {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_section_about),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(
                                R.string.settings_about_version,
                                BuildConfig.VERSION_NAME,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.settings_about_license),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.settings_about_foss_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                    SettingsNavigationRow(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        title = stringResource(R.string.settings_about_source_code),
                        subtitle = sourceUrl,
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(sourceUrl)))
                            }
                        },
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }

    pendingRestoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            title = { Text(stringResource(R.string.settings_backup_restore_title)) },
            text = { Text(stringResource(R.string.settings_backup_restore_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRestoreUri = null
                        viewModel.importBackup(uri) { result ->
                            val message = result.fold(
                                onSuccess = { res ->
                                    resources.getString(
                                        R.string.settings_backup_restore_success,
                                        res.restoredPlaylists,
                                        res.restoredFavorites,
                                        res.restoredPlayEvents,
                                    )
                                },
                                onFailure = { err ->
                                    resources.getString(
                                        R.string.settings_backup_restore_error,
                                        err.message ?: err.javaClass.simpleName,
                                    )
                                },
                            )
                            scope.launch { snackbarHostState.showSnackbar(message) }
                        }
                    },
                ) {
                    Text(stringResource(R.string.settings_backup_restore_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreUri = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showLastFmDialog) {
        var apiKeyInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showLastFmDialog = false },
            title = { Text(stringResource(R.string.settings_lastfm_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.settings_lastfm_dialog_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        placeholder = {
                            Text(stringResource(R.string.settings_lastfm_dialog_placeholder))
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveLastFmApiKey(apiKeyInput)
                        showLastFmDialog = false
                        scope.launch { snackbarHostState.showSnackbar(lastFmSavedMessage) }
                    },
                    enabled = apiKeyInput.isNotBlank(),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hasLastFmApiKey) {
                        TextButton(
                            onClick = {
                                viewModel.clearLastFmApiKey()
                                showLastFmDialog = false
                                scope.launch { snackbarHostState.showSnackbar(lastFmClearedMessage) }
                            },
                        ) {
                            Text(
                                text = stringResource(R.string.action_clear),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    TextButton(onClick = { showLastFmDialog = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            },
        )
    }
}

@Composable
private fun SettingsSectionCard(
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
private fun FolderListBlock(
    title: String,
    subtitle: String,
    folders: List<String>,
    onAddFolder: () -> Unit,
    onRemoveFolder: (String) -> Unit,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(8.dp))

    if (folders.isEmpty()) {
        Text(
            text = stringResource(R.string.settings_no_folders),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            folders.forEach { folder ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = ScannerFilter.formatDisplayPath(folder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { onRemoveFolder(folder) },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_remove),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(8.dp))
    OutlinedButton(onClick = onAddFolder) {
        Icon(
            imageVector = Icons.Rounded.CreateNewFolder,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(stringResource(R.string.settings_add_folder))
    }
}

@Composable
private fun SettingsNavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
