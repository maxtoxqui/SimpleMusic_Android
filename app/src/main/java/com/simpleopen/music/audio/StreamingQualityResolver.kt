package com.simpleopen.music.audio

import com.simpleopen.music.domain.model.StreamingQuality

/**
 * Pure-Kotlin helper deciding the effective Subsonic [StreamingQuality] based on network transport
 * (unmetered Wi-Fi vs. metered/cellular) and checking local-first playback eligibility.
 */
object StreamingQualityResolver {

    /**
     * Resolves the effective [StreamingQuality] for remote Subsonic streaming:
     * - Unmetered Wi-Fi / Ethernet -> [wifiQuality] (defaults to [StreamingQuality.RAW]).
     * - Metered or Cellular -> [cellularQuality] (defaults to [StreamingQuality.OPUS_192]).
     */
    fun resolve(
        isMeteredOrCellular: Boolean,
        wifiQuality: StreamingQuality = StreamingQuality.RAW,
        cellularQuality: StreamingQuality = StreamingQuality.OPUS_192,
    ): StreamingQuality {
        return if (isMeteredOrCellular) cellularQuality else wifiQuality
    }

    /**
     * Local-first rule: returns `true` whenever a local file/content URI is present, meaning
     * playback must read straight from local storage without hitting the Subsonic server.
     */
    fun shouldPlayLocal(localUri: String?, localPath: String?): Boolean {
        return !localUri.isNullOrBlank() || !localPath.isNullOrBlank()
    }
}
