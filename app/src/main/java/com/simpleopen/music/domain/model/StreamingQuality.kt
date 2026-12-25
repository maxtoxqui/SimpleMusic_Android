package com.simpleopen.music.domain.model

enum class StreamingQuality(
    val formatParam: String,
    val maxBitRateKbps: Int?,
) {
    RAW(formatParam = "raw", maxBitRateKbps = null),
    OPUS_320(formatParam = "opus", maxBitRateKbps = 320),
    OPUS_192(formatParam = "opus", maxBitRateKbps = 192),
    OPUS_128(formatParam = "opus", maxBitRateKbps = 128),
    MP3_320(formatParam = "mp3", maxBitRateKbps = 320),
    MP3_192(formatParam = "mp3", maxBitRateKbps = 192),
}
