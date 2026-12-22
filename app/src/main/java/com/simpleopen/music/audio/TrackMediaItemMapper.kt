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
    const val EXTRA_REPLAY_GAIN_TRACK_DB = "com.simpleopen.music.extra.REPLAY_GAIN_TRACK_DB"
    const val EXTRA_REPLAY_GAIN_ALBUM_DB = "com.simpleopen.music.extra.REPLAY_GAIN_ALBUM_DB"

    fun toMediaItem(track: Track): MediaItem {
        val extras = Bundle().apply {
            putLong(EXTRA_TRACK_ID, track.id)
            track.replayGainTrackDb?.let { putFloat(EXTRA_REPLAY_GAIN_TRACK_DB, it) }
            track.replayGainAlbumDb?.let { putFloat(EXTRA_REPLAY_GAIN_ALBUM_DB, it) }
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
