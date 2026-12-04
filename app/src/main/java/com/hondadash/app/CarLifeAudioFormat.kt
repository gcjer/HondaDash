package com.hondadash.app

/** Validated CarLife PCM description. Also supplies the AAC decoder's initial rate/channels. */
internal data class CarLifeAudioFormat(val rate: Int, val channels: Int, val bits: Int = 16) {
    val frameBytes get() = channels * bits / 8

    companion object {
        fun parse(payload: ByteArray): CarLifeAudioFormat? {
            var index = 0
            fun varint(): Long? {
                var value = 0L
                for (shift in 0..63 step 7) {
                    if (index >= payload.size) return null
                    val byte = payload[index++].toInt() and 255
                    if (shift == 63 && byte > 1) return null
                    value = value or ((byte and 127).toLong() shl shift)
                    if (byte and 128 == 0) return value
                }
                return null
            }
            var rate = 0L
            var channels = 0L
            var bits = 16L
            while (index < payload.size) {
                val tag = varint() ?: return null
                if (tag <= 0) return null
                when ((tag and 7).toInt()) {
                    0 -> {
                        val value = varint() ?: return null
                        when (tag ushr 3) {
                            1L -> rate = value
                            2L -> channels = value
                            3L -> bits = value
                        }
                    }
                    1 -> { if (payload.size - index < 8) return null; index += 8 }
                    2 -> {
                        val length = varint() ?: return null
                        if (length < 0 || length > payload.size - index) return null
                        index += length.toInt()
                    }
                    5 -> { if (payload.size - index < 4) return null; index += 4 }
                    else -> return null
                }
            }
            if (rate !in 7_350L..96_000L) return null
            val count = when (channels) { 1L, 4L -> 1; 2L, 12L -> 2; else -> return null }
            val depth = when (bits) { 16L, 2L -> 16; 8L, 3L -> 8; else -> return null }
            return CarLifeAudioFormat(rate.toInt(), count, depth)
        }
    }
}

/** AudioTrack can consume part of a packet without throwing. Never discard the unwritten tail. */
internal fun writeCarLifeAudio(bytes: ByteArray, active: () -> Boolean, write: (Int, Int) -> Int): Boolean {
    var offset = 0
    while (offset < bytes.size && active()) {
        val count = write(offset, bytes.size - offset)
        if (count <= 0 || count > bytes.size - offset) return false
        offset += count
    }
    return offset == bytes.size
}
