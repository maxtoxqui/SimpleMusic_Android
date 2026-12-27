package com.simpleopen.music.ui.tageditor

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simpleopen.music.R
import com.simpleopen.music.data.local.tageditor.TagWriteOutcome
import com.simpleopen.music.ui.components.ArtworkFallbackType
import com.simpleopen.music.ui.components.ArtworkImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagEditorScreen(
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TagEditorViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = context.resources

    var showSafPromptDialog by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            viewModel.onCoverArtSelected(uri)
        }
    }

    val writePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.save(allowDbOnlyFallback = false)
        } else {
            showSafPromptDialog = true
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            viewModel.saveSafFolderAndRetry(uri)
        } else {
            showSafPromptDialog = true
        }
    }

    LaunchedEffect(uiState.pendingOutcome) {
        when (val outcome = uiState.pendingOutcome) {
            is TagWriteOutcome.Success -> {
                viewModel.consumePendingOutcome()
                val msg = if (outcome.dbOnlyCount > 0 && outcome.fileWrittenCount == 0) {
                    resources.getString(R.string.tag_editor_saved_db_only, outcome.updatedTracks)
                } else {
                    resources.getString(R.string.tag_editor_saved_success, outcome.updatedTracks)
                }
                onShowMessage(msg)
                onBack()
            }

            is TagWriteOutcome.RequiresWritePermission -> {
                viewModel.consumePendingOutcome()
                val req = IntentSenderRequest.Builder(outcome.pendingIntent.intentSender).build()
                writePermissionLauncher.launch(req)
            }

            is TagWriteOutcome.RequiresSafFolder -> {
                viewModel.consumePendingOutcome()
                showSafPromptDialog = true
            }

            is TagWriteOutcome.Error -> {
                viewModel.consumePendingOutcome()
                onShowMessage(resources.getString(R.string.tag_editor_error, outcome.message))
            }

            null -> Unit
        }
    }

    val mixedPlaceholder = stringResource(R.string.tag_editor_mixed_values)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (uiState.isBatchMode) {
                                R.string.tag_editor_batch_title
                            } else {
                                R.string.tag_editor_title
                            },
                        ),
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
                    if (uiState.isSaving) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier
                                .padding(end = 16.dp)
                                .size(22.dp),
                        )
                    } else {
                        IconButton(
                            onClick = { viewModel.save(allowDbOnlyFallback = false) },
                            enabled = !uiState.isLoading && uiState.targetTracks.isNotEmpty(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = stringResource(R.string.action_save),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        when {
            uiState.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            uiState.targetTracks.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = stringResource(R.string.tag_editor_no_local_files),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (uiState.isBatchMode) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.tag_editor_batch_subtitle,
                                    uiState.targetTracks.size,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }

                    if (uiState.hasSubsonicDownloads) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.tag_editor_local_override_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }

                    // Cover art preview & picker
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        val previewBitmap = remember(uiState.pendingCoverArt) {
                            uiState.pendingCoverArt?.bytes?.let { bytes ->
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }
                        }
                        when {
                            previewBitmap != null -> {
                                Image(
                                    bitmap = previewBitmap.asImageBitmap(),
                                    contentDescription = stringResource(R.string.tag_editor_cover_cd),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(96.dp)
                                        .clip(RoundedCornerShape(14.dp)),
                                )
                            }

                            uiState.pendingRemoveCover -> {
                                ArtworkImage(
                                    artworkUri = null,
                                    contentDescription = stringResource(R.string.tag_editor_cover_cd),
                                    shape = RoundedCornerShape(14.dp),
                                    fallbackType = ArtworkFallbackType.ALBUM,
                                    iconSize = 36.dp,
                                    modifier = Modifier.size(96.dp),
                                )
                            }

                            else -> {
                                ArtworkImage(
                                    artworkUri = uiState.initialArtworkUri,
                                    contentDescription = stringResource(R.string.tag_editor_cover_cd),
                                    shape = RoundedCornerShape(14.dp),
                                    fallbackType = ArtworkFallbackType.ALBUM,
                                    iconSize = 36.dp,
                                    modifier = Modifier.size(96.dp),
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { imagePicker.launch("image/*") },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Image,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.tag_editor_change_cover))
                            }
                            TextButton(
                                onClick = viewModel::onRemoveCoverArt,
                                enabled = uiState.pendingCoverArt != null ||
                                    (!uiState.pendingRemoveCover && !uiState.initialArtworkUri.isNullOrBlank()),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.tag_editor_remove_cover))
                            }
                        }
                    }

                    if (!uiState.isBatchMode) {
                        OutlinedTextField(
                            value = uiState.title,
                            onValueChange = viewModel::onTitleChange,
                            label = { Text(stringResource(R.string.tag_editor_field_title)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    OutlinedTextField(
                        value = uiState.artist,
                        onValueChange = viewModel::onArtistChange,
                        label = { Text(stringResource(R.string.tag_editor_field_artist)) },
                        placeholder = if (uiState.artistMixed) {
                            { Text(mixedPlaceholder) }
                        } else {
                            null
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = uiState.album,
                        onValueChange = viewModel::onAlbumChange,
                        label = { Text(stringResource(R.string.tag_editor_field_album)) },
                        placeholder = if (uiState.albumMixed) {
                            { Text(mixedPlaceholder) }
                        } else {
                            null
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = uiState.albumArtist,
                        onValueChange = viewModel::onAlbumArtistChange,
                        label = { Text(stringResource(R.string.tag_editor_field_album_artist)) },
                        placeholder = if (uiState.albumArtistMixed) {
                            { Text(mixedPlaceholder) }
                        } else {
                            null
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (!uiState.isBatchMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedTextField(
                                value = uiState.trackNumber,
                                onValueChange = viewModel::onTrackNumberChange,
                                label = { Text(stringResource(R.string.tag_editor_field_track_number)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = uiState.discNumber,
                                onValueChange = viewModel::onDiscNumberChange,
                                label = { Text(stringResource(R.string.tag_editor_field_disc_number)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedTextField(
                            value = uiState.year,
                            onValueChange = viewModel::onYearChange,
                            label = { Text(stringResource(R.string.tag_editor_field_year)) },
                            placeholder = if (uiState.yearMixed) {
                                { Text(mixedPlaceholder) }
                            } else {
                                null
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = uiState.genre,
                            onValueChange = viewModel::onGenreChange,
                            label = { Text(stringResource(R.string.tag_editor_field_genre)) },
                            placeholder = if (uiState.genreMixed) {
                                { Text(mixedPlaceholder) }
                            } else {
                                null
                            },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { viewModel.save(allowDbOnlyFallback = false) },
                        enabled = !uiState.isSaving,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.action_save),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    if (showSafPromptDialog) {
        AlertDialog(
            onDismissRequest = { showSafPromptDialog = false },
            title = { Text(stringResource(R.string.tag_editor_permission_title)) },
            text = { Text(stringResource(R.string.tag_editor_permission_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        showSafPromptDialog = false
                        safFolderLauncher.launch(null)
                    },
                ) {
                    Text(stringResource(R.string.tag_editor_grant_folder))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showSafPromptDialog = false
                        viewModel.save(allowDbOnlyFallback = true)
                    },
                ) {
                    Text(stringResource(R.string.tag_editor_save_local_only))
                }
            },
        )
    }
}
