package com.simpleopen.music.audio

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.simpleopen.music.domain.model.Track
import java.io.File

/**
 * Converts domain [Track] instances into Media3 [MediaItem]s with full metadata and ReplayGain
 * extras so [SimpleMusicPlaybackService] can update [ReplayGainAudioProcessor] on track changes.
 */
internal object TrackMediaItemMapper {

    const val EXTRA_TRACK_ID = "com.simpleopen.music.extra.TRACK_ID"
    const val EXTRA_ALBUM_ID = "com.simpleopen.music.extra.ALBUM_ID"
    const val EXTRA_SAMPLE_RATE_HZ = "com.simpleopen.music.extra.SAMPLE_RATE_HZ"
    const val EXTRA_BIT_DEPTH = "com.simpleopen.music.extra.BIT_DEPTH"
    const val EXTRA_AUDIO_QUALITY_LABEL = "com.simpleopen.music.extra.AUDIO_QUALITY_LABEL"
    const val EXTRA_REPLAY_GAIN_TRACK_DB = "com.simpleopen.music.extra.REPLAY_GAIN_TRACK_DB"
    const val EXTRA_REPLAY_GAIN_ALBUM_DB = "com.simpleopen.music.extra.REPLAY_GAIN_ALBUM_DB"
    const val EXTRA_SUBSONIC_SERVER_ID = "com.simpleopen.music.extra.SUBSONIC_SERVER_ID"
    const val EXTRA_SUBSONIC_SONG_ID = "com.simpleopen.music.extra.SUBSONIC_SONG_ID"

    fun toMediaItem(track: Track): MediaItem {
        val extras = Bundle().apply {
            putLong(EXTRA_TRACK_ID, track.id)
            putLong(EXTRA_ALBUM_ID, track.albumId)
            track.sampleRateHz?.takeIf { it > 0 }?.let { putInt(EXTRA_SAMPLE_RATE_HZ, it) }
            track.bitDepth?.takeIf { it > 0 }?.let { putInt(EXTRA_BIT_DEPTH, it) }
            track.audioQuality.formatBadge().takeIf { it.isNotBlank() }?.let {
                putString(EXTRA_AUDIO_QUALITY_LABEL, it)
            }
            track.replayGainTrackDb?.let { putFloat(EXTRA_REPLAY_GAIN_TRACK_DB, it) }
            track.replayGainAlbumDb?.let { putFloat(EXTRA_REPLAY_GAIN_ALBUM_DB, it) }
            track.subsonicServerId?.let { putLong(EXTRA_SUBSONIC_SERVER_ID, it) }
            track.subsonicSongId?.takeIf { it.isNotBlank() }?.let {
                putString(EXTRA_SUBSONIC_SONG_ID, it)
            }
        }

        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artistName)
            .setAlbumTitle(track.albumTitle)
            .setAlbumArtist(track.albumArtist ?: track.artistName)
            .setGenre(track.genre)
            .setTrackNumber(track.trackNumber)
            .setDiscNumber(track.discNumber)
            .setRecordingYear(track.year)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setExtras(extras)

        track.artworkUri?.takeIf { it.isNotBlank() }?.let { artUri ->
            metadataBuilder.setArtworkUri(Uri.parse(artUri))
        }

        val uri = resolvePlayableUri(track)
        val itemBuilder = MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setMediaMetadata(metadataBuilder.build())

        if (uri != null) {
            itemBuilder
                .setUri(uri)
                .setRequestMetadata(
                    MediaItem.RequestMetadata.Builder()
                        .setMediaUri(uri)
                        .build(),
                )
        }

        return itemBuilder.build()
    }

    fun extractTrackId(mediaItem: MediaItem?): Long? {
        if (mediaItem == null) return null
        val extras = mediaItem.mediaMetadata.extras
        if (extras != null && extras.containsKey(EXTRA_TRACK_ID)) {
            return extras.getLong(EXTRA_TRACK_ID)
        }
        return mediaItem.mediaId.toLongOrNull()
    }

    fun extractAlbumId(mediaItem: MediaItem?): Long? {
        val extras = mediaItem?.mediaMetadata?.extras ?: return null
        return if (extras.containsKey(EXTRA_ALBUM_ID)) {
            extras.getLong(EXTRA_ALBUM_ID)
        } else {
            null
        }
    }

    fun extractSampleRateHz(mediaItem: MediaItem?): Int? {
        val extras = mediaItem?.mediaMetadata?.extras ?: return null
        return if (extras.containsKey(EXTRA_SAMPLE_RATE_HZ)) {
            extras.getInt(EXTRA_SAMPLE_RATE_HZ).takeIf { it > 0 }
        } else {
            null
        }
    }

    fun extractBitDepth(mediaItem: MediaItem?): Int? {
        val extras = mediaItem?.mediaMetadata?.extras ?: return null
        return if (extras.containsKey(EXTRA_BIT_DEPTH)) {
            extras.getInt(EXTRA_BIT_DEPTH).takeIf { it > 0 }
        } else {
            null
        }
    }

    fun extractAudioQualityLabel(mediaItem: MediaItem?): String? {
        val extras = mediaItem?.mediaMetadata?.extras ?: return null
        return extras.getString(EXTRA_AUDIO_QUALITY_LABEL)?.takeIf { it.isNotBlank() }
    }

    fun extractReplayGainTrackDb(mediaItem: MediaItem?): Float? {
        val extras = mediaItem?.mediaMetadata?.extras ?: return null
        return if (extras.containsKey(EXTRA_REPLAY_GAIN_TRACK_DB)) {
            extras.getFloat(EXTRA_REPLAY_GAIN_TRACK_DB)
        } else {
            null
        }
    }

    fun extractReplayGainAlbumDb(mediaItem: MediaItem?): Float? {
        val extras = mediaItem?.mediaMetadata?.extras ?: return null
        return if (extras.containsKey(EXTRA_REPLAY_GAIN_ALBUM_DB)) {
            extras.getFloat(EXTRA_REPLAY_GAIN_ALBUM_DB)
        } else {
            null
        }
    }

    fun extractSubsonicServerId(mediaItem: MediaItem?): Long? {
        val extras = mediaItem?.mediaMetadata?.extras ?: return null
        return if (extras.containsKey(EXTRA_SUBSONIC_SERVER_ID)) {
            extras.getLong(EXTRA_SUBSONIC_SERVER_ID)
        } else {
            null
        }
    }

    fun extractSubsonicSongId(mediaItem: MediaItem?): String? {
        val extras = mediaItem?.mediaMetadata?.extras ?: return null
        return extras.getString(EXTRA_SUBSONIC_SONG_ID)?.takeIf { it.isNotBlank() }
    }

    private fun resolvePlayableUri(track: Track): Uri? {
        val localUri = track.localUri?.takeIf { it.isNotBlank() }
        if (localUri != null) {
            return Uri.parse(localUri)
        }
        val localPath = track.localPath?.takeIf { it.isNotBlank() }
        if (localPath != null) {
            return Uri.fromFile(File(localPath))
        }
        return null
    }
}
