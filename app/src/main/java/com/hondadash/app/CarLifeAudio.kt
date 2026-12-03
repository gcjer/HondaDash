package com.hondadash.app

import android.media.AudioAttributes
import android.media.AudioFormat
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
internal class CarLifeAudio(private val log: (String) -> Unit) {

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
        val min = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) {
            log("CarLife 音频不支持 ${rate}Hz ${channels}ch")
            return null
        }
        return runCatching {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(
                            if (tts) AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
                            else AudioAttributes.USAGE_MEDIA,
                        )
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
            track.play()
            log("CarLife 音频输出：${rate}Hz ${channels}ch")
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
