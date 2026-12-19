package com.hondadash.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.nio.ByteBuffer
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

/**
 * MEDIA and TTS each have one worker owning their decoder and AudioTrack.
 * Network callbacks only enqueue messages; format changes and stop/pause cannot release a track
 * while another thread is writing it. Device changes follow Android's selected media output.
 */
internal class CarLifeAudio(
    private val context: Context,
    private val excludeFromCapture: Boolean = false,
    private val mediaUsage: Int = AudioAttributes.USAGE_MEDIA,
    private val physicalOutput: (() -> AudioDeviceInfo?)? = null,
    private val log: (String) -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    @Volatile private var outputMode = AudioOutput.read(appContext)
    @Volatile private var closed = false
    @Volatile private var routeVersion = 0L
    private val media = ChannelPlayer(false)
    private val tts = ChannelPlayer(true)
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) { refreshRoute() }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) { refreshRoute() }
    }
    private val observing = runCatching {
        audioManager?.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
    }.isSuccess

    /** 切换「自动 / 手机扬声器 / 蓝牙耳机」，正在播的音轨会立即改路由。 */
    fun setOutput(mode: AudioOutput) {
        if (mode == outputMode) return
        outputMode = mode
        routeVersion++
        media.refreshRoute()
        tts.refreshRoute()
        log("CarLife 音频输出切换：" + mode.title)
    }

    /** 蓝牙/有线设备插拔或系统路由变化时，上游同款做法：立刻重绑当前音轨。 */
    private fun refreshRoute() {
        routeVersion++
        if (physicalOutput == null) return
        media.refreshRoute()
        tts.refreshRoute()
    }

    fun onFrame(isTts: Boolean, messageId: Int, body: ByteArray) {
        if (closed) return
        // Channel identity wins: malformed ids cannot change the other channel's format.
        val channel = if (isTts) tts else media
        when (messageId) {
            if (isTts) TTS_INIT else MEDIA_INIT -> {
                val format = CarLifeAudioFormat.parse(body)
                if (format == null) {
                    log("CarLife 音频初始化无效：通道=${if (isTts) "TTS" else "MEDIA"} 长度=${body.size} 前缀=" +
                        body.take(24).joinToString("") { "%02x".format(it.toInt() and 255) })
                }
                channel.configure(format)
            }
            if (isTts) TTS_PCM else MEDIA_PCM -> channel.offer(body, false)
            if (isTts) TTS_AAC else MEDIA_AAC -> channel.offer(body, true)
            if (isTts) TTS_STOP else MEDIA_STOP -> {
                log("CarLife 音频 " + (if (isTts) "TTS" else "MEDIA") + "：收到停止包")
                // TTS 停止包常紧跟最后一个 PCM/AAC 包：先排空尾音；显式暂停仍会立即打断。
                if (isTts) channel.endPrompt() else channel.stop()
            }
            MEDIA_PAUSE -> if (!isTts) {
                log("CarLife 音频 MEDIA：收到暂停包")
                channel.stop()
            }
        }
    }

    /** A reconnect must not play the previous session's pending sound. */
    fun reset() {
        media.configure(null)
        tts.configure(null)
    }

    fun diagnostics(): String = media.diagnostics() + "\n" + tts.diagnostics()

    fun close() {
        if (closed) return
        closed = true
        if (observing) runCatching { audioManager?.unregisterAudioDeviceCallback(deviceCallback) }
        media.close()
        tts.close()
    }

    private data class Packet(
        val bytes: ByteArray,
        val aac: Boolean,
        val generation: Long,
        val endPrompt: Boolean = false,
    )

    private inner class ChannelPlayer(private val navigation: Boolean) {
        private val label = if (navigation) "TTS" else "MEDIA"
        private val lock = Object()
        private val queue = ArrayDeque<Packet>()
        private var queuedBytes = 0
        @Volatile private var running = true
        @Volatile private var generation = 0L
        // A stop/pause releases playback resources but retains the last negotiated format.
        // Some senders resume with data immediately, without another INIT.
        private var configured: CarLifeAudioFormat? = null
        @Volatile private var publishedTrack: AudioTrack? = null
        private var nextWarning = 0L
        private val receivedPackets = AtomicLong()
        private val playedBytes = AtomicLong()
        @Volatile private var routeDescription = "尚未输出"
        @Volatile private var lastProblem = "无"
        private val worker = Thread(::playLoop, "carlife-audio-$label").apply { isDaemon = true; start() }

        fun configure(format: CarLifeAudioFormat?) {
            var changed = false
            synchronized(lock) {
                if (!running) return
                if (format == configured) return
                configured = format
                invalidateLocked()
                changed = true
            }
            if (format == null) {
                if (changed) warn("等待有效的音频初始化（格式不支持或会话已重置）")
            } else log("CarLife 音频 $label 初始化：${format.rate}Hz ${format.channels}ch ${format.bits}bit")
        }

        fun stop() {
            val track = synchronized(lock) {
                invalidateLocked()
                publishedTrack
            }
            // Pausing unblocks a pending WRITE_BLOCKING before the worker rebuilds/releases.
            runCatching { track?.pause() }
        }

        /** 导航提示音结束：把已入队的尾音播完再释放音轨/解码器；显式暂停仍可立即打断。 */
        fun endPrompt() {
            if (!navigation) return
            synchronized(lock) {
                if (!running) return
                queue.addLast(Packet(ByteArray(0), false, generation, endPrompt = true))
                lock.notifyAll()
            }
        }

        private fun invalidateLocked() {
            generation++
            queue.clear()
            queuedBytes = 0
            lock.notifyAll()
        }

        fun diagnostics(): String = "音频 $label：收到=${receivedPackets.get()} 包，已写入=${playedBytes.get()} 字节" +
            "，实际输出=$routeDescription，最近提示=$lastProblem"

        fun offer(bytes: ByteArray, aac: Boolean) {
            if (bytes.isEmpty()) return
            receivedPackets.incrementAndGet()
            if (bytes.size > MAX_PACKET) { warn("音频包过大，忽略"); return }
            synchronized(lock) {
                if (!running) return
                val format = configured
                if (format == null) { warn("收到音频，但尚无有效初始化"); return }
                // Bound both packet count and PCM duration: avoid seconds of stale music.
                val limit = if (aac) MAX_QUEUED_BYTES else
                    maxOf(bytes.size, format.rate * format.frameBytes / 4).coerceAtMost(MAX_QUEUED_BYTES)
                var dropped = false
                while (queue.isNotEmpty() && (queue.size >= 24 || queuedBytes + bytes.size > limit)) {
                    queuedBytes -= queue.removeFirst().bytes.size
                    dropped = true
                }
                queue.addLast(Packet(bytes, aac, generation))
                queuedBytes += bytes.size
                if (dropped) warn("音频队列积压，丢弃旧包")
                lock.notifyAll()
            }
        }

        fun close() {
            synchronized(lock) {
                running = false
                invalidateLocked()
            }
            // Pause only to unblock WRITE_BLOCKING. The worker is the sole owner of release().
            runCatching { publishedTrack?.pause() }
            worker.interrupt()
        }

        fun refreshRoute() {
            val track = publishedTrack ?: return
            applyOutput(track)
        }

        @Synchronized private fun warn(message: String) {
            lastProblem = message
            val now = SystemClock.elapsedRealtime()
            if (now < nextWarning) return
            nextWarning = now + 5_000
            log("CarLife 音频 $label：$message")
        }

        private fun playLoop() {
            var seenGeneration = -1L
            var activeFormat: CarLifeAudioFormat? = null
            var trackFormat: CarLifeAudioFormat? = null
            var track: AudioTrack? = null
            var codec: MediaCodec? = null
            var aacAdts: Boolean? = null
            var decodedFormat: CarLifeAudioFormat? = null
            var lastRouteVersion = -1L
            var lastRouteId = Int.MIN_VALUE
            var submixFallbackTried = false
            var nextReport = 0L
            var writtenBytes = 0L
            var lastUnderruns = 0
            var playing = false
            var lastWriteAt = 0L
            var promptEnd = false

            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
            fun current(epoch: Long) = running && generation == epoch
            fun releaseTrack() {
                val previous = track
                track = null
                publishedTrack = null
                trackFormat = null
                playing = false
                lastWriteAt = 0L
                runCatching { previous?.pause() }
                runCatching { previous?.flush() }
                runCatching { previous?.release() }
                lastRouteId = Int.MIN_VALUE
                lastUnderruns = 0
            }
            fun releaseCodec() {
                val previous = codec
                codec = null
                aacAdts = null
                decodedFormat = null
                runCatching { previous?.stop() }
                runCatching { previous?.release() }
            }
            fun play(pcm: ByteArray, format: CarLifeAudioFormat, epoch: Long) {
                if (!current(epoch) || pcm.isEmpty()) return
                if (pcm.size % format.frameBytes != 0) { warn("PCM 长度未按声道/位深对齐"); return }
                if (track == null || trackFormat != format) {
                    releaseTrack()
                    track = createTrack(format, navigation)
                    publishedTrack = track
                    trackFormat = format
                    lastRouteVersion = routeVersion
                    submixFallbackTried = false
                }
                val output = track ?: return
                if (lastRouteVersion != routeVersion) {
                    applyOutput(output)
                    lastRouteVersion = routeVersion
                    submixFallbackTried = false
                }
                if (!playing) {
                    if (runCatching { output.play() }.isFailure) {
                        warn("音轨启动失败")
                        releaseTrack()
                        return
                    }
                    playing = true
                }
                var failure = 0
                val complete = writeCarLifeAudio(pcm, { current(epoch) }) { offset, count ->
                    output.write(pcm, offset, count, AudioTrack.WRITE_BLOCKING).also { failure = it }
                }
                if (!complete) {
                    if (current(epoch)) warn("写入未完成，返回=$failure，重建音轨")
                    releaseTrack()
                    return
                }
                lastWriteAt = SystemClock.elapsedRealtime()
                writtenBytes += pcm.size
                playedBytes.addAndGet(pcm.size.toLong())
                val now = SystemClock.elapsedRealtime()
                val route = output.routedDevice
                routeDescription = route?.let { typeName(it.type) } ?: "路由尚未确认"
                // 车机/投屏模式会把媒体音频塞进 REMOTE_SUBMIX（虚拟混音），实体喇叭没有声音。
                // AUTO 模式下检测到就自动改走手机扬声器；用户也可以在设置里固定扬声器/蓝牙耳机。
                if (outputMode == AudioOutput.AUTO && !submixFallbackTried
                    && route?.type == AudioDeviceInfo.TYPE_REMOTE_SUBMIX) {
                    submixFallbackTried = true
                    val speaker = AudioOutput.preferredDevice(audioManager, AudioOutput.SPEAKER)
                    val switched = speaker != null &&
                        runCatching { output.setPreferredDevice(speaker) }.getOrDefault(false)
                    if (switched) {
                        log("CarLife 音频 $label：输出是系统虚拟混音（无声），已自动切到手机扬声器；" +
                            "要耳机请在设置 → 声音输出里选蓝牙耳机")
                    } else {
                        warn("输出是系统虚拟混音（无声），且无法切到手机扬声器")
                    }
                }
                if ((route?.id ?: -1) != lastRouteId || now >= nextReport) {
                    nextReport = now + 10_000
                    lastRouteId = route?.id ?: -1
                    val volume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
                    val maximum = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: -1
                    val muted = audioManager?.isStreamMute(AudioManager.STREAM_MUSIC) == true
                    log("CarLife 音频 $label 实际输出=${route?.let { typeName(it.type) } ?: "路由尚未确认"}" +
                        " · ${format.rate}Hz ${format.channels}ch ${format.bits}bit" +
                        " · 媒体音量=$volume/$maximum 静音=$muted · 累计写入=$writtenBytes")
                }
                val underruns = output.underrunCount
                if (underruns > lastUnderruns) { lastUnderruns = underruns; warn("播放欠载 $underruns 次") }
            }
            fun drainAac(decoder: MediaCodec, epoch: Long, fallback: CarLifeAudioFormat) {
                val info = MediaCodec.BufferInfo()
                while (current(epoch)) {
                    val index = decoder.dequeueOutputBuffer(info, 0)
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val output = decoder.outputFormat
                        val rate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        val channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        val encoding = if (output.containsKey(MediaFormat.KEY_PCM_ENCODING))
                            output.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                        check(rate in 7_350..96_000 && channels in 1..2 && encoding == AudioFormat.ENCODING_PCM_16BIT) {
                            "AAC 输出格式不支持：$rate/$channels/$encoding"
                        }
                        decodedFormat = CarLifeAudioFormat(rate, channels)
                        log("CarLife AAC $label 实际格式：${rate}Hz ${channels}ch")
                        continue
                    }
                    if (index < 0) break
                    try {
                        if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            val buffer = checkNotNull(decoder.getOutputBuffer(index))
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val pcm = ByteArray(info.size).also { buffer.get(it) }
                            play(pcm, decodedFormat ?: fallback.copy(bits = 16), epoch)
                        }
                    } finally { decoder.releaseOutputBuffer(index, false) }
                }
            }
            try {
                while (running) {
                    var packet: Packet? = null
                    var reset = false
                    synchronized(lock) {
                        if (queue.isEmpty() && seenGeneration == generation && running) lock.wait(50)
                        if (seenGeneration != generation) {
                            seenGeneration = generation
                            activeFormat = configured
                            reset = true
                        }
                        if (queue.isNotEmpty()) {
                            packet = queue.removeFirst()
                            queuedBytes -= checkNotNull(packet).bytes.size
                        }
                    }
                    // Platform release/stop calls must never hold the socket producer's lock.
                    if (reset) { releaseTrack(); releaseCodec(); promptEnd = false }
                    val next = packet
                    if (next == null) {
                        val decoder = codec
                        val format = activeFormat
                        if (decoder != null && format != null && current(seenGeneration)) {
                            try { drainAac(decoder, seenGeneration, format) }
                            catch (error: Exception) {
                                warn("AAC 输出失败：" + (error.message ?: error.javaClass.simpleName))
                                releaseTrack(); releaseCodec()
                            }
                        }
                        // When packets stop arriving, let the AudioTrack buffer drain before pausing.
                        // This keeps a trailing navigation prompt audible and avoids ACTIVE underruns.
                        val idle = lastWriteAt > 0 && SystemClock.elapsedRealtime() - lastWriteAt >= 250
                        if (track != null) {
                            if (playing && idle) {
                                val output = track
                                runCatching { output?.pause() }
                                playing = false
                            }
                            if (promptEnd && !playing && idle) {
                                releaseTrack()
                                releaseCodec()
                                promptEnd = false
                            }
                        } else if (promptEnd) {
                            releaseCodec()
                            promptEnd = false
                        }
                        continue
                    }
                    val epoch = next.generation
                    if (!current(epoch)) continue
                    if (next.endPrompt) {
                        promptEnd = true
                        continue
                    }
                    val format = activeFormat ?: continue
                    try {
                        if (!next.aac) {
                            if (codec != null) releaseCodec()
                            play(next.bytes, format, epoch)
                            continue
                        }
                        val adts = next.bytes.size >= 2 && (next.bytes[0].toInt() and 255) == 255 &&
                            (next.bytes[1].toInt() and 0xf6) == 0xf0
                        if (codec == null || aacAdts != adts) {
                            releaseCodec()
                            releaseTrack()
                            val index = RATES.indexOf(format.rate)
                            check(index >= 0) { "不支持 AAC 采样率 ${format.rate}" }
                            val description = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,
                                format.rate, format.channels)
                            description.setInteger(MediaFormat.KEY_IS_ADTS, if (adts) 1 else 0)
                            description.setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf(
                                (16 or (index shr 1)).toByte(),
                                (((index and 1) shl 7) or (format.channels shl 3)).toByte())))
                            val created = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                            codec = created // release on configure/start failure too
                            created.configure(description, null, null, 0)
                            created.start()
                            aacAdts = adts
                            log("CarLife AAC $label：${if (adts) "ADTS" else "raw AAC-LC"}")
                        }
                        val decoder = checkNotNull(codec)
                        var input = -1
                        repeat(4) {
                            if (input < 0 && current(epoch)) {
                                drainAac(decoder, epoch, format)
                                input = decoder.dequeueInputBuffer(5_000)
                            }
                        }
                        if (!current(epoch)) continue
                        if (input < 0) { warn("AAC 输入积压，重建解码器"); releaseCodec(); continue }
                        val buffer = checkNotNull(decoder.getInputBuffer(input))
                        buffer.clear()
                        // Do not truncate an AAC access unit: one partial packet corrupts later output.
                        check(buffer.remaining() >= next.bytes.size) { "AAC 包超过解码器输入容量" }
                        buffer.put(next.bytes)
                        decoder.queueInputBuffer(input, 0, next.bytes.size, System.nanoTime() / 1000, 0)
                        drainAac(decoder, epoch, format)
                    } catch (error: Exception) {
                        if (current(epoch)) warn("播放失败：${error.message ?: error.javaClass.simpleName}")
                        releaseTrack()
                        releaseCodec()
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                releaseTrack()
                releaseCodec()
            }
        }
    }

    private fun createTrack(format: CarLifeAudioFormat, navigation: Boolean): AudioTrack {
        val mask = if (format.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val encoding = if (format.bits == 8) AudioFormat.ENCODING_PCM_8BIT else AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioTrack.getMinBufferSize(format.rate, mask, encoding)
        check(minimum > 0) { "音频格式不支持：$format" }
        val usage = if (navigation) AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE else mediaUsage
        val attributes = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(if (navigation) AudioAttributes.CONTENT_TYPE_SPEECH else AudioAttributes.CONTENT_TYPE_MUSIC)
        // 小米 CarWith 会把 USAGE_MEDIA 再次采集回本机混音；禁止采集可避免回声/无声。
        if (excludeFromCapture && Build.VERSION.SDK_INT >= 29) {
            attributes.setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
        }
        val output = AudioTrack.Builder()
            .setAudioAttributes(attributes.build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(encoding).setSampleRate(format.rate).setChannelMask(mask).build())
            .setBufferSizeInBytes(maxOf(minimum * 4, format.rate * format.frameBytes / 5))
            .setTransferMode(AudioTrack.MODE_STREAM).build()
        try {
            check(output.state == AudioTrack.STATE_INITIALIZED) { "AudioTrack 未初始化" }
            if (Build.VERSION.SDK_INT >= 31) {
                // 短促导航提示音不必等系统再攒满半秒缓冲。
                runCatching { output.setStartThresholdInFrames(1) }
            }
            applyOutput(output)
            return output
        } catch (error: Exception) {
            output.release()
            throw error
        }
    }

    /**
     * 按用户选择或宿主策略强制输出设备；AUTO 时 OPPO/vivo 走实体输出，其余交回系统。
     * 对应上游 CarLifeAudio.createOutput() + refreshRoute() 的 preferredDevice 逻辑。
     */
    @Synchronized
    private fun applyOutput(track: AudioTrack) {
        val mode = outputMode
        if (mode == AudioOutput.AUTO && physicalOutput == null) {
            runCatching { track.setPreferredDevice(null) }
            return
        }
        val device = if (mode == AudioOutput.AUTO) {
            runCatching { physicalOutput?.invoke() }.getOrNull()
        } else {
            AudioOutput.preferredDevice(audioManager, mode)
        }
        if (device == null) {
            if (mode != AudioOutput.AUTO) log("CarLife 音频：没有找到" + mode.title + "，暂用系统默认输出")
            runCatching { track.setPreferredDevice(null) }
            return
        }
        val label = if (mode == AudioOutput.AUTO) "实体输出（" + typeName(device.type) + "）" else mode.title
        val ok = runCatching { track.setPreferredDevice(device) }.getOrDefault(false)
        if (!ok) {
            log("CarLife 音频：切换到" + label + "失败，继续用系统默认输出")
        } else if (mode == AudioOutput.BLUETOOTH && device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
            log("CarLife 音频：没有连接蓝牙耳机，改用手机扬声器")
        }
    }

    private fun typeName(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "蓝牙 A2DP"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "蓝牙 LE 耳机"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB 耳机"
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "有线耳机"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "手机扬声器"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "蓝牙通话通道"
        AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> "系统虚拟混音输出（非实体耳机）"
        else -> "音频设备($type)"
    }

    private companion object {
        const val MEDIA_INIT = 0x30001
        const val MEDIA_STOP = 0x30002
        const val MEDIA_PAUSE = 0x30003
        const val MEDIA_PCM = 0x30006
        const val MEDIA_AAC = 0x30007
        const val TTS_INIT = 0x40001
        const val TTS_STOP = 0x40002
        const val TTS_PCM = 0x40003
        const val TTS_AAC = 0x40004
        const val MAX_PACKET = 65_536
        const val MAX_QUEUED_BYTES = 128 * 1024
        val RATES = listOf(96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350)
    }
}
