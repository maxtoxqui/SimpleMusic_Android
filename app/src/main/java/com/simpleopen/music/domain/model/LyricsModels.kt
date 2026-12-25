package com.simpleopen.music.domain.model

enum class LyricsSource {
    SIDECAR_LRC,
    EMBEDDED,
    SUBSONIC,
    LRCLIB,
    NONE,
}

data class LyricWord(
    val timestampMs: Long,
    val text: String,
)

data class LyricLine(
    val timestampMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
)

data class ParsedLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val offsetMs: Long = 0L,
)

data class LyricsResult(
    val source: LyricsSource,
    val parsed: ParsedLyrics,
    val rawLrc: String?,
    val isInstrumental: Boolean = false,
    val fromCache: Boolean = false,
    val offlineBlocked: Boolean = false,
) {
    val hasLyrics: Boolean
        get() = parsed.lines.isNotEmpty()
}

sealed interface SidecarWriteResult {
    data class Success(val locationLabel: String) : SidecarWriteResult
    data object RequiresSafPicker : SidecarWriteResult
    data class Error(val message: String) : SidecarWriteResult
}
