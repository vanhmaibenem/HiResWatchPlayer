package com.hireswatch.player.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

data class AudioOutputInfo(
    val outputName: String,
    val outputType: String,
    val codecLabel: String,
    val sampleRateHz: Int,
    val supportsLdacNotice: String,
    val isBluetooth: Boolean
)

/**
 * Inspects active audio output device on Samsung Galaxy Watch (Wear OS).
 * Note: Samsung Galaxy Watch firmware does not expose Sony LDAC on standard Bluetooth stacks;
 * typical codecs are SSC (Galaxy Buds), AAC, and SBC.
 */
object AudioOutputInfoProvider {

    fun inspect(context: Context, activeSampleRateHz: Int = 0): AudioOutputInfo {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)

        val btDevice = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
        val usbDevice = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }

        val sr = if (activeSampleRateHz > 0) activeSampleRateHz else {
            val nativeRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
            nativeRate?.toIntOrNull() ?: 48000
        }

        return when {
            usbDevice != null -> AudioOutputInfo(
                outputName = usbDevice.productName?.toString()?.ifBlank { "USB Audio DAC" } ?: "USB Audio DAC",
                outputType = "USB DAC (Hi-Res)",
                codecLabel = "PCM Lossless",
                sampleRateHz = sr,
                supportsLdacNotice = "Đang xuất âm thanh trực tiếp qua USB DAC độ phân giải cao.",
                isBluetooth = false
            )
            btDevice != null -> {
                val devName = btDevice.productName?.toString()?.ifBlank { "Tai nghe Bluetooth" } ?: "Tai nghe Bluetooth"
                val isGalaxyBuds = devName.contains("Buds", ignoreCase = true) ||
                    devName.contains("Galaxy", ignoreCase = true)
                val codecGuess = when {
                    isGalaxyBuds -> "SSC / AAC (Samsung)"
                    Build.VERSION.SDK_INT >= 31 && btDevice.type == AudioDeviceInfo.TYPE_BLE_HEADSET -> "LC3 / LE Audio"
                    else -> "AAC / SBC (Hệ thống)"
                }
                AudioOutputInfo(
                    outputName = devName,
                    outputType = "Bluetooth A2DP",
                    codecLabel = codecGuess,
                    sampleRateHz = sr,
                    supportsLdacNotice = "Galaxy Watch không hỗ trợ LDAC ở tầng ROM. App vẫn giải mã Lossless 24-bit Float DSP trước khi truyền tối đa qua codec Bluetooth của đồng hồ.",
                    isBluetooth = true
                )
            }
            else -> AudioOutputInfo(
                outputName = "Loa đồng hồ",
                outputType = "Loa ngoài",
                codecLabel = "PCM Nội bộ",
                sampleRateHz = sr,
                supportsLdacNotice = "Kết nối tai nghe Bluetooth (Galaxy Buds / Sony / v.v.) để nghe chất lượng tốt nhất.",
                isBluetooth = false
            )
        }
    }
}
