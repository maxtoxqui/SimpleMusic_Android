package com.simpleopen.music.domain.model

data class SubsonicServer(
    val id: Long = 0L,
    val name: String,
    val localUrl: String? = null,
    val remoteUrl: String? = null,
    val username: String,
    val useLegacyAuth: Boolean = false,
    val isActive: Boolean = true,
    val lastSyncedEpochMs: Long? = null,
) {
    val displayUrl: String
        get() = localUrl?.takeIf { it.isNotBlank() }
            ?: remoteUrl?.takeIf { it.isNotBlank() }
            ?: ""
}
