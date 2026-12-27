package com.simpleopen.music.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.data.repository.ServerRepository
import com.simpleopen.music.domain.model.SubsonicServer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ConnectionTestState {
    data object Idle : ConnectionTestState
    data object Testing : ConnectionTestState
    data class Success(val serverInfo: String) : ConnectionTestState
    data class Error(val message: String) : ConnectionTestState
}

@HiltViewModel
class ServersViewModel @Inject constructor(
    private val serverRepository: ServerRepository,
) : ViewModel() {

    val servers: StateFlow<List<SubsonicServer>> = serverRepository.observeServers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val isSyncing: StateFlow<Boolean> = serverRepository.isSyncing

    private val _syncingServerIds = MutableStateFlow<Set<Long>>(emptySet())
    val syncingServerIds: StateFlow<Set<Long>> = _syncingServerIds.asStateFlow()

    private val _connectionTestState = MutableStateFlow<ConnectionTestState>(ConnectionTestState.Idle)
    val connectionTestState: StateFlow<ConnectionTestState> = _connectionTestState.asStateFlow()

    fun resetConnectionTest() {
        _connectionTestState.value = ConnectionTestState.Idle
    }

    fun testConnection(
        existingServerId: Long?,
        localUrl: String?,
        remoteUrl: String?,
        username: String,
        password: String,
        useLegacyAuth: Boolean,
    ) {
        viewModelScope.launch {
            _connectionTestState.value = ConnectionTestState.Testing
            val result = if (existingServerId != null && password.isEmpty()) {
                serverRepository.testExistingServerConnection(
                    serverId = existingServerId,
                    localUrl = localUrl,
                    remoteUrl = remoteUrl,
                    username = username,
                    useLegacyAuth = useLegacyAuth,
                )
            } else {
                serverRepository.testConnection(
                    localUrl = localUrl,
                    remoteUrl = remoteUrl,
                    username = username,
                    password = password,
                    useLegacyAuth = useLegacyAuth,
                )
            }
            _connectionTestState.value = result.fold(
                onSuccess = { info -> ConnectionTestState.Success(info) },
                onFailure = { err ->
                    ConnectionTestState.Error(err.message ?: err.javaClass.simpleName)
                },
            )
        }
    }

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    fun saveServer(
        editingServerId: Long?,
        name: String,
        localUrl: String?,
        remoteUrl: String?,
        username: String,
        password: String,
        useLegacyAuth: Boolean,
        onComplete: (Result<Unit>) -> Unit,
    ) {
        if (_isSaving.value) return
        viewModelScope.launch {
            _isSaving.value = true
            try {
                val result = if (editingServerId == null) {
                    serverRepository.addServer(
                        name = name,
                        localUrl = localUrl,
                        remoteUrl = remoteUrl,
                        username = username,
                        password = password,
                        useLegacyAuth = useLegacyAuth,
                    ).map { Unit }
                } else {
                    serverRepository.updateServer(
                        id = editingServerId,
                        name = name,
                        localUrl = localUrl,
                        remoteUrl = remoteUrl,
                        username = username,
                        newPassword = password.takeIf { it.isNotEmpty() },
                        useLegacyAuth = useLegacyAuth,
                    )
                }
                onComplete(result)
            } finally {
                _isSaving.value = false
            }
        }
    }

    fun setServerActive(serverId: Long, isActive: Boolean) {
        viewModelScope.launch {
            serverRepository.setServerActive(serverId, isActive)
        }
    }

    fun deleteServer(serverId: Long, onDone: () -> Unit) {
        viewModelScope.launch {
            serverRepository.deleteServer(serverId)
            onDone()
        }
    }

    fun syncServer(serverId: Long, onResult: (Result<Int>) -> Unit) {
        viewModelScope.launch {
            _syncingServerIds.value = _syncingServerIds.value + serverId
            try {
                val result = serverRepository.syncServer(serverId)
                onResult(result)
            } finally {
                _syncingServerIds.value = _syncingServerIds.value - serverId
            }
        }
    }
}
