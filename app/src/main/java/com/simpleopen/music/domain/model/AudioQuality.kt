package com.simpleopen.music.domain.model

import java.util.Locale

data class AudioQuality(
    val codec: String?,
    val bitDepth: Int?,
    val sampleRateHz: Int?,
    val bitrateKbps: Int?,
) {
    val normalizedCodec: String?
        get() = codec?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.US)

    val isLossless: Boolean
        get() = normalizedCodec in LOSSLESS_CODECS

    val isHiRes: Boolean
        get() = isLossless && (
            (bitDepth != null && bitDepth >= 24) ||
                (sampleRateHz != null && sampleRateHz > 48_000)
            )

    fun formatBadge(): String = format(
        codec = codec,
        bitDepth = bitDepth,
        sampleRateHz = sampleRateHz,
        bitrateKbps = bitrateKbps,
    )

    companion object {
        private val LOSSLESS_CODECS = setOf(
            "FLAC",
            "ALAC",
            "WAV",
            "APE",
            "AIFF",
            "AIF",
            "WV",
            "WAVPACK",
            "PCM",
            "DSD",
            "DSF",
            "DFF",
        )

        fun fromTrack(track: Track): AudioQuality = AudioQuality(
            codec = track.codec,
            bitDepth = track.bitDepth,
            sampleRateHz = track.sampleRateHz,
            bitrateKbps = track.bitrateKbps,
        )

        fun formatSampleRate(sampleRateHz: Int): String {
            if (sampleRateHz <= 0) return ""
            return if (sampleRateHz % 1000 == 0) {
                "${sampleRateHz / 1000} kHz"
            } else {
                val khz = sampleRateHz / 1000.0
                val formatted = String.format(Locale.US, "%.1f", khz).removeSuffix(".0")
                "$formatted kHz"
            }
        }

        fun format(
            codec: String?,
            bitDepth: Int? = null,
            sampleRateHz: Int? = null,
            bitrateKbps: Int? = null,
        ): String {
            val cleanCodec = codec?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.US)
            val lossless = cleanCodec in LOSSLESS_CODECS
            val parts = mutableListOf<String>()

            if (cleanCodec != null) {
                parts += cleanCodec
            }

            if (lossless || bitDepth != null) {
                if (bitDepth != null && bitDepth > 0) {
                    parts += "$bitDepth-bit"
                }
                if (sampleRateHz != null && sampleRateHz > 0) {
                    parts += formatSampleRate(sampleRateHz)
                }
                if (parts.size <= 1 && bitrateKbps != null && bitrateKbps > 0) {
                    parts += "$bitrateKbps kbps"
                }
            } else {
                if (bitrateKbps != null && bitrateKbps > 0) {
                    parts += "$bitrateKbps kbps"
                }
                if (sampleRateHz != null && sampleRateHz > 0 && (bitrateKbps == null || bitrateKbps <= 0)) {
                    parts += formatSampleRate(sampleRateHz)
                }
            }

            return parts.joinToString(separator = " · ")
        }
    }
}
