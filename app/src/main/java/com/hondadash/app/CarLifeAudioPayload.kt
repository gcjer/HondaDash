package com.hondadash.app

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Lock audio encryption to a validated INIT, never to a coincidental PCM padding pattern.
 * Plain PCM can end in 01 (or 02 02, etc.); successful PKCS5 unpadding alone is not evidence
 * that the sender encrypted it. MEDIA and TTS have independent modes.
 */
internal class CarLifeAudioPayload(private val navigation: Boolean) {
    private var encrypted: Boolean? = null

    /** 新的一轮连接从干净的加密状态开始，不能沿用上一轮的判断。 */
    fun reset() {
        encrypted = null
    }

    fun decode(id: Int, body: ByteArray, key: ByteArray?): ByteArray {
        val init = if (navigation) 0x40001 else 0x30001
        if (id == init) {
            encrypted = null
            if (CarLifeAudioFormat.parse(body) != null) {
                encrypted = false
                return body
            }
            val plain = decrypt(body, key)
            if (plain != null && CarLifeAudioFormat.parse(plain) != null) {
                encrypted = true
                return plain
            }
            return body // audio layer reports invalid INIT rather than guessing parameters
        }
        return if (encrypted == true && body.isNotEmpty()) decrypt(body, key) ?: byteArrayOf() else body
    }

    private fun decrypt(body: ByteArray, key: ByteArray?): ByteArray? {
        if (key == null || body.isEmpty() || body.size % 16 != 0) return null
        return runCatching {
            Cipher.getInstance("AES/ECB/PKCS5Padding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
                doFinal(body)
            }
        }.getOrNull()
    }
}
