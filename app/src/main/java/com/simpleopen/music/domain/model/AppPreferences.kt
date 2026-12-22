package com.simpleopen.music.domain.model

import com.simpleopen.music.simpleopen.theme.ThemeMode

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val languageTag: String = "",
    val minDurationSeconds: Int = DEFAULT_MIN_DURATION_SECONDS,
    val whitelistedFolders: Set<String> = emptySet(),
    val blacklistedFolders: Set<String> = emptySet(),
    val replayGainMode: ReplayGainMode = ReplayGainMode.OFF,
    val audioFocusPolicy: AudioFocusPolicy = AudioFocusPolicy.PAUSE,
    val autoResumeOnBluetooth: Boolean = false,
) {
    companion object {
        const val DEFAULT_MIN_DURATION_SECONDS = 30
    }
}
