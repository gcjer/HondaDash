package com.hondadash.app

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/** 车机没声音时，允许把 CarLife 音频强制送到手机扬声器或蓝牙耳机。 */
enum class AudioOutput(val key: String, val title: String, val detail: String) {
    AUTO("auto", "自动", "跟随系统（蓝牙优先）"),
    SPEAKER("speaker", "手机扬声器", "强制手机外放"),
    BLUETOOTH("bluetooth", "蓝牙耳机", "优先 A2DP / LE 耳机，没有则用扬声器"),
    ;

    companion object {
        private const val PREF = "audio_output"

        fun read(context: Context): AudioOutput {
            val key = context.getSharedPreferences("projection", Context.MODE_PRIVATE)
                .getString(PREF, AUTO.key)
            return entries.firstOrNull { it.key == key } ?: AUTO
        }

        fun remember(context: Context, mode: AudioOutput) {
            context.getSharedPreferences("projection", Context.MODE_PRIVATE)
                .edit().putString(PREF, mode.key).apply()
        }

        /** 当前模式想要的实际输出设备；null = 交给系统自动路由。 */
        fun preferredDevice(manager: AudioManager?, mode: AudioOutput): AudioDeviceInfo? {
            if (mode == AUTO || manager == null) return null
            val devices = runCatching { manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }
                .getOrDefault(emptyArray())
            val speaker = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            return when (mode) {
                AUTO -> null
                SPEAKER -> speaker
                BLUETOOTH -> devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
                    ?: devices.firstOrNull {
                        Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    }
                    ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                    ?: speaker
            }
        }
    }
}
