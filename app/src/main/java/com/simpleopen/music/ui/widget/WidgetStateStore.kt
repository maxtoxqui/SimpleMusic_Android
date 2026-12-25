package com.simpleopen.music.ui.widget

import android.content.Context

data class WidgetPlaybackSnapshot(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val qualityLabel: String = "",
    val isPlaying: Boolean = false,
    val hasTrack: Boolean = false,
    val artworkUri: String? = null,
    val artworkFilePath: String? = null,
)

object WidgetStateStore {
    private const val PREFS_NAME = "simple_music_widget_state"
    private const val KEY_TITLE = "title"
    private const val KEY_ARTIST = "artist"
    private const val KEY_ALBUM = "album"
    private const val KEY_QUALITY = "quality"
    private const val KEY_IS_PLAYING = "is_playing"
    private const val KEY_HAS_TRACK = "has_track"
    private const val KEY_ARTWORK_URI = "artwork_uri"
    private const val KEY_ARTWORK_FILE_PATH = "artwork_file_path"

    fun save(context: Context, snapshot: WidgetPlaybackSnapshot) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TITLE, snapshot.title)
            .putString(KEY_ARTIST, snapshot.artist)
            .putString(KEY_ALBUM, snapshot.album)
            .putString(KEY_QUALITY, snapshot.qualityLabel)
            .putBoolean(KEY_IS_PLAYING, snapshot.isPlaying)
            .putBoolean(KEY_HAS_TRACK, snapshot.hasTrack)
            .putString(KEY_ARTWORK_URI, snapshot.artworkUri)
            .putString(KEY_ARTWORK_FILE_PATH, snapshot.artworkFilePath)
            .apply()
    }

    fun load(context: Context): WidgetPlaybackSnapshot {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return WidgetPlaybackSnapshot(
            title = prefs.getString(KEY_TITLE, "").orEmpty(),
            artist = prefs.getString(KEY_ARTIST, "").orEmpty(),
            album = prefs.getString(KEY_ALBUM, "").orEmpty(),
            qualityLabel = prefs.getString(KEY_QUALITY, "").orEmpty(),
            isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false),
            hasTrack = prefs.getBoolean(KEY_HAS_TRACK, false),
            artworkUri = prefs.getString(KEY_ARTWORK_URI, null)?.takeIf { it.isNotBlank() },
            artworkFilePath = prefs.getString(KEY_ARTWORK_FILE_PATH, null)?.takeIf { it.isNotBlank() },
        )
    }
}
