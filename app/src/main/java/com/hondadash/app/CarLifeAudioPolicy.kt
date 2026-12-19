package com.hondadash.app

import android.media.AudioDeviceInfo

/**
 * 与上游 CarWithin 1.1.4+ 对齐的本机音频通道策略。
 *
 * CarLife 侧仍然是 MEDIA / TTS 两条音频通道，这里只决定回放时 Android 的
 * AudioTrack 如何路由、是否允许被车联 App 的「互联通道」再次采集：
 *  - CarWith：媒体改用导航 usage，禁止采集，跟随系统输出；
 *  - OPPO Car+ / vivo：禁止采集，AUTO 时优先固定到实体扬声器或蓝牙/有线设备；
 *  - 其它宿主保持系统默认媒体路由。
 */
internal data class CarLifeAudioPolicy(
    val excludeFromCapture: Boolean = false,
    val navigationUsageForMedia: Boolean = false,
    val preferPhysicalOutput: Boolean = false,
) {
    companion object {
        fun forSender(sender: Sender?): CarLifeAudioPolicy = when (sender?.id) {
            CarWithSender.id -> CarLifeAudioPolicy(
                excludeFromCapture = true,
                navigationUsageForMedia = true,
                preferPhysicalOutput = false,
            )
            CarPlusSender.id, VivoSender.id -> CarLifeAudioPolicy(
                excludeFromCapture = true,
                navigationUsageForMedia = false,
                preferPhysicalOutput = true,
            )
            else -> CarLifeAudioPolicy()
        }
    }
}

private val EXTERNAL_AUDIO_TYPES = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_USB_HEADSET,
)

/**
 * 与上游 carWithPhysicalOutput() 相同的选择规则：
 * 只有唯一一个外部实体输出时选它；没有外部设备时选手机扬声器；
 * 同时存在多个外部设备时不猜顺序，返回 null 交回系统当前路由。
 */
internal fun pickPhysicalAudioOutputType(types: List<Int>): Int? {
    val external = types.filter { it in EXTERNAL_AUDIO_TYPES }
    return if (external.isEmpty()) {
        types.firstOrNull { it == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
    } else {
        external.singleOrNull()
    }
}
