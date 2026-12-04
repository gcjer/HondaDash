package com.hondadash.app

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Test

class CarLifeAudioPayloadTest {
    private val key = ByteArray(16) { it.toByte() }
    private val init = byteArrayOf(8, 0xc4.toByte(), 0xd8.toByte(), 2, 16, 2, 24, 16)
    private fun encrypt(bytes: ByteArray): ByteArray = Cipher.getInstance("AES/ECB/PKCS5Padding").run {
        init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        doFinal(bytes)
    }

    @Test fun plaintextPcmWithValidLookingPaddingMustRemainIntact() {
        val payload = CarLifeAudioPayload(false)
        assertArrayEquals(init, payload.decode(0x30001, init, key))
        // AES ciphertext that successfully unpads to 4095 bytes; a plain INIT forbids decrypting it.
        val packet = encrypt(ByteArray(4095) { (it * 3).toByte() })
        assertEquals(4096, packet.size)
        assertArrayEquals(packet, payload.decode(0x30006, packet, key))
    }

    @Test fun encryptedInitEnablesDecryptionForThatChannel() {
        val payload = CarLifeAudioPayload(false)
        assertArrayEquals(init, payload.decode(0x30001, encrypt(init), key))
        val pcm = ByteArray(4096) { (it * 7).toByte() }
        assertArrayEquals(pcm, payload.decode(0x30006, encrypt(pcm), key))
        assertArrayEquals(byteArrayOf(), payload.decode(0x30003, byteArrayOf(), key))
    }

    @Test fun encryptedTtsIsDetectedWithoutAssumingAllTtsIsPlaintext() {
        val tts = CarLifeAudioPayload(true)
        val format = byteArrayOf(8, 0x80.toByte(), 0x7d, 16, 1, 24, 16)
        assertArrayEquals(format, tts.decode(0x40001, encrypt(format), key))
        assertArrayEquals(ByteArray(1024), tts.decode(0x40003, encrypt(ByteArray(1024)), key))
    }

    @Test fun nextPlainInitClearsPreviousEncryptionMode() {
        val payload = CarLifeAudioPayload(false)
        payload.decode(0x30001, encrypt(init), key)
        payload.decode(0x30001, init, key)
        val pcm = ByteArray(4096)
        assertArrayEquals(pcm, payload.decode(0x30006, pcm, key))
    }

    @Test fun invalidEncryptedPacketsAreNotPlayedAsNoise() {
        val payload = CarLifeAudioPayload(false)
        payload.decode(0x30001, encrypt(init), key)
        assertArrayEquals(byteArrayOf(), payload.decode(0x30006, byteArrayOf(1, 2, 3), key))
    }
}
