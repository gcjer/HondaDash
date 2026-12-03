package com.hondadash.app

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager

/**
 * 车联/投屏结束后，部分机型会把音频通道留在 SCO 或通信模式，导致蓝牙音乐没声音。
 * 这里只做一次手动复位：退出 SCO、回到普通模式，并报告当前有没有 A2DP 输出。
 */
internal object AudioRouteFix {

    fun fix(context: Context): String {
        val audio = context.getSystemService(AudioManager::class.java)
            ?: return "没有 AudioManager，无法检查音频通道"
        val before = describe(audio.mode, audio.isBluetoothScoOn)
        runCatching { audio.stopBluetoothSco() }
        runCatching { audio.isBluetoothScoOn = false }
        runCatching { audio.isSpeakerphoneOn = false }
        if (audio.mode != AudioManager.MODE_NORMAL) {
            runCatching { audio.mode = AudioManager.MODE_NORMAL }
        }
        val a2dp = runCatching {
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
        }.getOrDefault(false)
        val after = describe(audio.mode, audio.isBluetoothScoOn)
        return buildString {
            append("音频通道：$before → $after")
            append(if (a2dp) "，A2DP 已连接" else "，没有 A2DP 输出")
            if (!a2dp) append("；请在系统蓝牙里打开车机的「媒体音频」")
        }
    }

    private fun describe(mode: Int, sco: Boolean): String {
        val name = when (mode) {
            AudioManager.MODE_NORMAL -> "普通"
            AudioManager.MODE_RINGTONE -> "铃声"
            AudioManager.MODE_IN_CALL -> "通话"
            AudioManager.MODE_IN_COMMUNICATION -> "通信"
            else -> "模式$mode"
        }
        return "$name/SCO=${if (sco) "开" else "关"}"
    }
}
