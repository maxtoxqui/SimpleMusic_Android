package com.simpleopen.music.audio

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import androidx.annotation.RequiresApi
import javax.inject.Inject
import javax.inject.Singleton

data class UsbDacStatus(
    val isApiSupported: Boolean,
    val connectedDeviceName: String? = null,
    val supportsBitPerfect: Boolean = false,
    val isActive: Boolean = false,
)

data class MixerFormatCandidate(
    val sampleRateHz: Int,
    val encoding: Int,
    val bitPerfect: Boolean,
)

/**
 * Android 14+ (API 34+) helper for routing lossless audio bit-perfectly to connected USB DACs
 * via [AudioManager.getSupportedMixerAttributes] and [AudioManager.setPreferredMixerAttributes].
 */
@Singleton
class UsbLosslessOffloadHelper @Inject constructor() {

    fun findAllConnectedUsbAudioDevices(audioManager: AudioManager): List<AudioDeviceInfo> {
        return runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { device ->
                device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
            }
        }.getOrDefault(emptyList())
    }

    fun findConnectedUsbAudioDevice(audioManager: AudioManager): AudioDeviceInfo? {
        val devices = findAllConnectedUsbAudioDevices(audioManager)
        if (devices.size <= 1) return devices.firstOrNull()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val bitPerfectDevice = devices.firstOrNull { device ->
                runCatching { audioManager.getSupportedMixerAttributes(device) }
                    .getOrDefault(emptyList())
                    .any { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
            }
            if (bitPerfectDevice != null) return bitPerfectDevice
        }
        return devices.firstOrNull()
    }

    fun applyOrClear(
        audioManager: AudioManager,
        audioAttributes: AudioAttributes,
        enabled: Boolean,
        sampleRateHz: Int?,
        bitDepth: Int?,
    ): UsbDacStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return UsbDacStatus(isApiSupported = false)
        }
        return applyOrClearApi34(audioManager, audioAttributes, enabled, sampleRateHz, bitDepth)
    }

    fun queryStatus(
        audioManager: AudioManager,
        audioAttributes: AudioAttributes,
        enabled: Boolean,
    ): UsbDacStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return UsbDacStatus(isApiSupported = false)
        }
        return queryStatusApi34(audioManager, audioAttributes, enabled)
    }

    fun clearAll(
        audioManager: AudioManager,
        audioAttributes: AudioAttributes,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        clearAllApi34(audioManager, audioAttributes)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun queryStatusApi34(
        audioManager: AudioManager,
        audioAttributes: AudioAttributes,
        enabled: Boolean,
    ): UsbDacStatus {
        val device = findConnectedUsbAudioDevice(audioManager)
            ?: return UsbDacStatus(isApiSupported = true)
        val supported = runCatching { audioManager.getSupportedMixerAttributes(device) }
            .getOrDefault(emptyList())
        val supportsBitPerfect = supported.any {
            it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
        }
        val preferred = runCatching { audioManager.getPreferredMixerAttributes(audioAttributes, device) }
            .getOrNull()
        val isActive = enabled &&
            preferred?.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
        return UsbDacStatus(
            isApiSupported = true,
            connectedDeviceName = device.productName?.toString()?.takeIf { it.isNotBlank() },
            supportsBitPerfect = supportsBitPerfect,
            isActive = isActive,
        )
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun applyOrClearApi34(
        audioManager: AudioManager,
        audioAttributes: AudioAttributes,
        enabled: Boolean,
        sampleRateHz: Int?,
        bitDepth: Int?,
    ): UsbDacStatus {
        val device = findConnectedUsbAudioDevice(audioManager)
            ?: return UsbDacStatus(isApiSupported = true)
        val deviceName = device.productName?.toString()?.takeIf { it.isNotBlank() }

        if (!enabled) {
            runCatching { audioManager.clearPreferredMixerAttributes(audioAttributes, device) }
            val supportsBitPerfect = runCatching { audioManager.getSupportedMixerAttributes(device) }
                .getOrDefault(emptyList())
                .any { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
            return UsbDacStatus(
                isApiSupported = true,
                connectedDeviceName = deviceName,
                supportsBitPerfect = supportsBitPerfect,
                isActive = false,
            )
        }

        val supported = runCatching { audioManager.getSupportedMixerAttributes(device) }
            .getOrDefault(emptyList())
        val candidates = supported.map { attr ->
            MixerFormatCandidate(
                sampleRateHz = attr.format.sampleRate,
                encoding = attr.format.encoding,
                bitPerfect = attr.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT,
            )
        }
        val chosenIdx = selectBestMixerFormatIndex(candidates, sampleRateHz, bitDepth)
        if (chosenIdx < 0) {
            runCatching { audioManager.clearPreferredMixerAttributes(audioAttributes, device) }
            return UsbDacStatus(
                isApiSupported = true,
                connectedDeviceName = deviceName,
                supportsBitPerfect = false,
                isActive = false,
            )
        }

        val applied = runCatching {
            audioManager.setPreferredMixerAttributes(audioAttributes, device, supported[chosenIdx])
        }.getOrDefault(false)

        return UsbDacStatus(
            isApiSupported = true,
            connectedDeviceName = deviceName,
            supportsBitPerfect = true,
            isActive = applied,
        )
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun clearAllApi34(
        audioManager: AudioManager,
        audioAttributes: AudioAttributes,
    ) {
        val devices = findAllConnectedUsbAudioDevices(audioManager)
        for (device in devices) {
            runCatching { audioManager.clearPreferredMixerAttributes(audioAttributes, device) }
        }
    }

    companion object {
        /**
         * Pure-Kotlin selector picking the best bit-perfect mixer format matching the track's
         * sample rate and bit depth (or highest supported bit-perfect rate if no exact match).
         */
        fun selectBestMixerFormatIndex(
            candidates: List<MixerFormatCandidate>,
            targetSampleRateHz: Int?,
            targetBitDepth: Int?,
        ): Int {
            val bitPerfectEntries = candidates.mapIndexedNotNull { idx, c ->
                if (c.bitPerfect) idx to c else null
            }
            if (bitPerfectEntries.isEmpty()) return -1

            val exactRate = if (targetSampleRateHz != null && targetSampleRateHz > 0) {
                bitPerfectEntries.filter { it.second.sampleRateHz == targetSampleRateHz }
            } else {
                emptyList()
            }
            val pool = exactRate.ifEmpty { bitPerfectEntries }

            val targetRank = bitDepthRankForBits(targetBitDepth)
            return pool.sortedWith(
                compareByDescending<Pair<Int, MixerFormatCandidate>> {
                    if (exactRate.isNotEmpty()) 1 else it.second.sampleRateHz
                }.thenByDescending { (_, c) ->
                    val r = encodingBitRank(c.encoding)
                    if (targetRank > 0 && r == targetRank) 100 else r
                },
            ).first().first
        }

        private fun bitDepthRankForBits(bitDepth: Int?): Int = when {
            bitDepth == null || bitDepth <= 0 -> 0
            bitDepth <= 16 -> 16
            bitDepth <= 24 -> 24
            else -> 32
        }

        private fun encodingBitRank(encoding: Int): Int = when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> 16
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
            AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 32
            else -> 0
        }
    }
}
