package com.simpleopen.music.ui.settings

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simpleopen.music.R
import com.simpleopen.music.domain.model.SubsonicServer
import com.simpleopen.music.ui.components.formatTimestamp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServersScreen(
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ServersViewModel = hiltViewModel(),
) {
    val servers by viewModel.servers.collectAsStateWithLifecycle()
    val syncingServerIds by viewModel.syncingServerIds.collectAsStateWithLifecycle()
    val testState by viewModel.connectionTestState.collectAsStateWithLifecycle()

    var showEditorDialog by remember { mutableStateOf(false) }
    var editingServer by remember { mutableStateOf<SubsonicServer?>(null) }
    var deletingServer by remember { mutableStateOf<SubsonicServer?>(null) }

    val savedMsg = stringResource(R.string.server_saved_toast)
    val deletedMsg = stringResource(R.string.server_deleted_toast)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.servers_title)) },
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
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingServer = null
                    viewModel.resetConnectionTest()
                    showEditorDialog = true
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.server_add),
                )
            }
        },
    ) { innerPadding ->
        if (servers.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(76.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cloud,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(20.dp),
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.servers_empty_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.servers_empty_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = {
                        editingServer = null
                        viewModel.resetConnectionTest()
                        showEditorDialog = true
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.server_add))
                }
            }
        } else {
            val resources = androidx.compose.ui.platform.LocalContext.current.resources
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = 88.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(
                    items = servers,
                    key = { it.id },
                ) { server ->
                    val isServerSyncing = server.id in syncingServerIds
                    ServerCard(
                        server = server,
                        isSyncing = isServerSyncing,
                        onToggleActive = { active -> viewModel.setServerActive(server.id, active) },
                        onSyncNow = {
                            viewModel.syncServer(server.id) { result ->
                                result.fold(
                                    onSuccess = { count ->
                                        onShowMessage(
                                            resources.getString(R.string.server_sync_complete, count),
                                        )
                                    },
                                    onFailure = { err ->
                                        onShowMessage(
                                            resources.getString(
                                                R.string.server_sync_error,
                                                err.message ?: err.javaClass.simpleName,
                                            ),
                                        )
                                    },
                                )
                            }
                        },
                        onEdit = {
                            editingServer = server
                            viewModel.resetConnectionTest()
                            showEditorDialog = true
                        },
                        onDelete = { deletingServer = server },
                    )
                }
            }
        }
    }

    if (showEditorDialog) {
        val resources = androidx.compose.ui.platform.LocalContext.current.resources
        ServerEditorDialog(
            editingServer = editingServer,
            testState = testState,
            onTestConnection = { localUrl, remoteUrl, username, password, legacy ->
                viewModel.testConnection(
                    existingServerId = editingServer?.id,
                    localUrl = localUrl,
                    remoteUrl = remoteUrl,
                    username = username,
                    password = password,
                    useLegacyAuth = legacy,
                )
            },
            onDismiss = {
                showEditorDialog = false
                viewModel.resetConnectionTest()
            },
            onSave = { name, localUrl, remoteUrl, username, password, legacy ->
                viewModel.saveServer(
                    editingServerId = editingServer?.id,
                    name = name,
                    localUrl = localUrl,
                    remoteUrl = remoteUrl,
                    username = username,
                    password = password,
                    useLegacyAuth = legacy,
                ) { result ->
                    result.fold(
                        onSuccess = {
                            showEditorDialog = false
                            viewModel.resetConnectionTest()
                            onShowMessage(savedMsg)
                        },
                        onFailure = { err ->
                            onShowMessage(
                                resources.getString(
                                    R.string.server_connection_failed,
                                    err.message ?: err.javaClass.simpleName,
                                ),
                            )
                        },
                    )
                }
            },
        )
    }

    deletingServer?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingServer = null },
            title = { Text(stringResource(R.string.server_delete)) },
            text = { Text(stringResource(R.string.server_delete_confirm, target.name)) },
            confirmButton = {
                Button(
                    onClick = {
                        deletingServer = null
                        viewModel.deleteServer(target.id) {
                            onShowMessage(deletedMsg)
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
                TextButton(onClick = { deletingServer = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun ServerCard(
    server: SubsonicServer,
    isSyncing: Boolean,
    onToggleActive: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = server.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (server.isActive) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                        ) {
                            Text(
                                text = stringResource(
                                    if (server.isActive) R.string.server_active else R.string.server_inactive,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (server.isActive) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    if (!server.localUrl.isNullOrBlank()) {
                        Text(
                            text = server.localUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!server.remoteUrl.isNullOrBlank()) {
                        Text(
                            text = server.remoteUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    val syncLabel = server.lastSyncedEpochMs?.let { ts ->
                        stringResource(R.string.server_last_synced, formatTimestamp(ts))
                    } ?: stringResource(R.string.server_never_synced)
                    Text(
                        text = "${server.username} · $syncLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = server.isActive,
                    onCheckedChange = onToggleActive,
                )
            }

            if (isSyncing) {
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onSyncNow,
                    enabled = !isSyncing && server.isActive,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        stringResource(
                            if (isSyncing) R.string.server_syncing else R.string.server_sync_library,
                        ),
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.server_edit),
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.server_delete),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun ServerEditorDialog(
    editingServer: SubsonicServer?,
    testState: ConnectionTestState,
    onTestConnection: (
        localUrl: String?,
        remoteUrl: String?,
        username: String,
        password: String,
        useLegacyAuth: Boolean,
    ) -> Unit,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        localUrl: String?,
        remoteUrl: String?,
        username: String,
        password: String,
        useLegacyAuth: Boolean,
    ) -> Unit,
) {
    val isEdit = editingServer != null
    var name by remember(editingServer) { mutableStateOf(editingServer?.name.orEmpty()) }
    var localUrl by remember(editingServer) { mutableStateOf(editingServer?.localUrl.orEmpty()) }
    var remoteUrl by remember(editingServer) { mutableStateOf(editingServer?.remoteUrl.orEmpty()) }
    var username by remember(editingServer) { mutableStateOf(editingServer?.username.orEmpty()) }
    var password by remember(editingServer) { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var useLegacyAuth by remember(editingServer) { mutableStateOf(editingServer?.useLegacyAuth ?: false) }

    val hasAnyUrl = localUrl.trim().isNotEmpty() || remoteUrl.trim().isNotEmpty()
    val canTest = hasAnyUrl && username.trim().isNotEmpty() && (isEdit || password.isNotEmpty())
    val canSave = name.trim().isNotEmpty() && hasAnyUrl && username.trim().isNotEmpty() && (isEdit || password.isNotEmpty())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (isEdit) R.string.server_edit else R.string.server_add,
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.server_name_label)) },
                    placeholder = { Text(stringResource(R.string.server_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = localUrl,
                    onValueChange = { localUrl = it },
                    label = { Text(stringResource(R.string.server_local_url_label)) },
                    placeholder = { Text(stringResource(R.string.server_local_url_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = remoteUrl,
                    onValueChange = { remoteUrl = it },
                    label = { Text(stringResource(R.string.server_remote_url_label)) },
                    placeholder = { Text(stringResource(R.string.server_remote_url_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    isError = !hasAnyUrl && (name.isNotEmpty() || username.isNotEmpty()),
                    supportingText = if (!hasAnyUrl && (name.isNotEmpty() || username.isNotEmpty())) {
                        { Text(stringResource(R.string.server_url_required_error)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringResource(R.string.server_username_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.server_password_label)) },
                    placeholder = if (isEdit) {
                        { Text(stringResource(R.string.server_password_keep_hint)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = null,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.server_legacy_auth),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.server_legacy_auth_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = useLegacyAuth,
                        onCheckedChange = { useLegacyAuth = it },
                    )
                }

                OutlinedButton(
                    onClick = {
                        onTestConnection(
                            localUrl.trim().takeIf { it.isNotEmpty() },
                            remoteUrl.trim().takeIf { it.isNotEmpty() },
                            username.trim(),
                            password,
                            useLegacyAuth,
                        )
                    },
                    enabled = canTest && testState !is ConnectionTestState.Testing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (testState is ConnectionTestState.Testing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.server_testing_connection))
                    } else {
                        Text(stringResource(R.string.server_test_connection))
                    }
                }

                when (testState) {
                    ConnectionTestState.Idle,
                    ConnectionTestState.Testing -> Unit

                    is ConnectionTestState.Success -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.server_connection_ok, testState.serverInfo),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }

                    is ConnectionTestState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.server_connection_failed, testState.message),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        name.trim(),
                        localUrl.trim().takeIf { it.isNotEmpty() },
                        remoteUrl.trim().takeIf { it.isNotEmpty() },
                        username.trim(),
                        password,
                        useLegacyAuth,
                    )
                },
                enabled = canSave,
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
