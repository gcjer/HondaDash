package com.hondadash.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack

/**
 * 播放 CarLife 手机端发来的 PCM：
 * - MEDIA 9240：0x30001 初始化，0x30006 PCM；
 * - TTS 9241：0x40001 初始化，0x40003 PCM。
 *
 * 车机侧不播放时，CarWith/Car+ 会把媒体音频切到 CarLife 通道，
 * 表现为「投上了但蓝牙音乐没声音」；这里按手机当前音频输出播放
 * （连着车机 A2DP 就走蓝牙，否则走手机扬声器）。
 */
internal class CarLifeAudio(
    context: Context,
    private val log: (String) -> Unit,
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)

    private data class Track(
        val track: AudioTrack,
        val rate: Int,
        val channels: Int,
    )

    private val lock = Any()
    private var media: Track? = null
    private var tts: Track? = null
    private var mediaRate = 48_000
    private var mediaChannels = 2
    private var ttsRate = 16_000
    private var ttsChannels = 1
    private var loggedInit = false
    private var loggedMediaPackets = 0
    private var loggedTtsPackets = 0

    fun onFrame(isTts: Boolean, messageId: Int, body: ByteArray) {
        if (body.isEmpty()) return
        val packetCount = if (isTts) loggedTtsPackets else loggedMediaPackets
        if (packetCount < 6) {
            if (isTts) loggedTtsPackets++ else loggedMediaPackets++
            log(
                "CarLife 音频包 " + (if (isTts) "TTS" else "MEDIA")
                    + " id=0x" + Integer.toHexString(messageId) + " len=" + body.size
                    + " head=" + hex(body, 12),
            )
        }
        when (messageId) {
            MSG_MEDIA_INIT, MSG_TTS_INIT -> {
                val parsed = parseInit(body)
                if (parsed == null) {
                    log("CarLife 音频初始化无法解析 id=0x" + Integer.toHexString(messageId)
                        + " len=" + body.size + " head=" + hex(body, 24))
                    return
                }
                synchronized(lock) {
                    if (isTts || messageId == MSG_TTS_INIT) {
                        ttsRate = parsed.first
                        ttsChannels = parsed.second
                    } else {
                        mediaRate = parsed.first
                        mediaChannels = parsed.second
                    }
                }
                if (!loggedInit) {
                    loggedInit = true
                    log("CarLife 音频：${if (isTts || messageId == MSG_TTS_INIT) "导航" else "媒体"} "
                        + "${parsed.first}Hz ${parsed.second}ch")
                }
            }

            MSG_MEDIA_PCM, MSG_TTS_PCM -> {
                val ttsPacket = isTts || messageId == MSG_TTS_PCM
                synchronized(lock) {
                    val track = ensure(ttsPacket)
                    if (track == null) return
                    try {
                        track.track.write(body, 0, body.size, AudioTrack.WRITE_BLOCKING)
                    } catch (error: Exception) {
                        log("CarLife 音频写入失败：" + (error.message ?: error.javaClass.simpleName))
                        release(ttsPacket)
                    }
                }
            }
        }
    }

    fun close() {
        synchronized(lock) {
            releaseLocked(media)
            releaseLocked(tts)
            media = null
            tts = null
        }
    }

    private fun ensure(ttsPacket: Boolean): Track? {
        val existing = if (ttsPacket) tts else media
        val rate = if (ttsPacket) ttsRate else mediaRate
        val channels = if (ttsPacket) ttsChannels else mediaChannels
        if (existing != null && existing.rate == rate && existing.channels == channels) return existing
        release(ttsPacket)
        val created = create(rate, channels, ttsPacket) ?: return null
        if (ttsPacket) tts = created else media = created
        return created
    }

    private fun create(rate: Int, channels: Int, tts: Boolean): Track? {
        val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val mediaVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
        val mediaMax = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: -1
        // 有些车联会把媒体音量压到 0，但导航音量正常；这时用导航通道兜底，至少能听见声音。
        val fallbackToGuidance = !tts && mediaVolume == 0 &&
            (audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0) == 0
        val device = chooseDevice(tts)
        val usage = if (tts || fallbackToGuidance) {
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
        } else {
            AudioAttributes.USAGE_MEDIA
        }
        val min = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) {
            log("CarLife 音频不支持 ${rate}Hz ${channels}ch")
            return null
        }
        return runCatching {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(usage)
                        .setContentType(
                            if (tts) AudioAttributes.CONTENT_TYPE_SPEECH
                            else AudioAttributes.CONTENT_TYPE_MUSIC,
                        )
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(mask)
                        .build(),
                )
                .setBufferSizeInBytes(min * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            if (device != null) {
                val ok = runCatching { track.setPreferredDevice(device) }.getOrDefault(false)
                if (!ok) log("CarLife 音频：无法选择输出设备 " + typeName(device.type))
            }
            track.play()
            log(
                "CarLife 音频输出：${rate}Hz ${channels}ch · 设备=" +
                    (device?.let { typeName(it.type) } ?: "系统默认") +
                    " · 媒体音量=$mediaVolume/$mediaMax" +
                    if (fallbackToGuidance) "（媒体音量为 0，改用导航通道）" else "",
            )
            Track(track, rate, channels)
        }.onFailure {
            log("CarLife 音频通道打不开：" + (it.message ?: it.javaClass.simpleName))
        }.getOrNull()
    }

    private fun release(ttsPacket: Boolean) {
        if (ttsPacket) {
            releaseLocked(tts)
            tts = null
        } else {
            releaseLocked(media)
            media = null
        }
    }

    private fun chooseDevice(tts: Boolean): AudioDeviceInfo? {
        val manager = audioManager ?: return null
        val outputs = runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }.getOrDefault(emptyList())
        val mode = AudioRoute.get(appContext)
        val preferred = when (mode) {
            AudioRoute.Mode.SPEAKER -> listOf(
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            )
            AudioRoute.Mode.BLUETOOTH -> listOf(
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
            )
            AudioRoute.Mode.AUTO -> listOf(
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            )
        }
        return preferred.firstNotNullOfOrNull { type ->
            outputs.firstOrNull { it.type == type }
        } ?: if (mode == AudioRoute.Mode.BLUETOOTH) {
            log("CarLife 音频：没有可用的蓝牙 A2DP 输出，改用系统默认")
            null
        } else null
    }

    private fun typeName(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "蓝牙 A2DP"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "蓝牙 LE 耳机"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB 耳机"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "有线耳麦"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "有线耳机"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "手机扬声器"
        else -> "音频设备($type)"
    }

    private fun releaseLocked(value: Track?) {
        runCatching { value?.track?.stop() }
        runCatching { value?.track?.release() }
    }

    /** 解析 CarLife 的 protobuf 风格音频初始化：1=采样率，2=声道，3=位深。 */
    private fun parseInit(payload: ByteArray): Pair<Int, Int>? {
        var rate = 0
        var channels = 0
        var bits = 16
        var index = 0
        while (index < payload.size) {
            val tag = payload[index++].toInt() and 0xff
            if (tag and 7 != 0) return null
            var value = 0
            var shift = 0
            while (index < payload.size) {
                val byte = payload[index++].toInt() and 0xff
                value = value or ((byte and 0x7f) shl shift)
                shift += 7
                if (byte and 0x80 == 0) break
            }
            when (tag ushr 3) {
                1 -> rate = value
                2 -> channels = value
                3 -> bits = value
            }
        }
        if (rate !in 8_000..96_000) rate = 48_000
        if (channels <= 0) channels = 2
        if (bits != 8 && bits != 16) bits = 16
        return rate to channels
    }

    private fun hex(bytes: ByteArray, limit: Int): String =
        bytes.take(limit).joinToString("") { "%02x".format(it) }

    private companion object {
        const val MSG_MEDIA_INIT = 0x30001
        const val MSG_MEDIA_PCM = 0x30006
        const val MSG_TTS_INIT = 0x40001
        const val MSG_TTS_PCM = 0x40003
    }
}
