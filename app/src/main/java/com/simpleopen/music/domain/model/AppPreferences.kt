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
    val offlineOnlyMode: Boolean = false,
    val wifiStreamQuality: StreamingQuality = StreamingQuality.RAW,
    val cellularStreamQuality: StreamingQuality = StreamingQuality.OPUS_192,
    val streamCacheLimitMb: Int = DEFAULT_STREAM_CACHE_LIMIT_MB,
    val customDownloadFolderUri: String? = null,
    val dynamicColor: Boolean = false,
    val albumArtTheme: Boolean = false,
    val crossfadeSeconds: Int = 0,
    val usbBitPerfectEnabled: Boolean = false,
    val tagEditorRootUri: String? = null,
) {
    companion object {
        const val DEFAULT_MIN_DURATION_SECONDS = 30
        const val DEFAULT_STREAM_CACHE_LIMIT_MB = 1024
        const val MAX_CROSSFADE_SECONDS = 12
        val STREAM_CACHE_LIMIT_OPTIONS_MB = listOf(512, 1024, 2048)
    }
}
