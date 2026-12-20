package com.au12.bitting.core

import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.crypto.engines.XSalsa20Engine
import org.bouncycastle.crypto.macs.Poly1305
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.ParametersWithIV
import org.bouncycastle.math.ec.rfc7748.X25519
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * libsodium's `crypto_box_seal`, which GitHub requires for secret values: an ephemeral X25519 key, a
 * `crypto_box` (XSalsa20-Poly1305) to the repo's public key, and a nonce of BLAKE2b-192(ephemeral pk ‖ repo pk).
 * Output is ephemeral pk (32) ‖ Poly1305 tag (16) ‖ ciphertext. Built from Bouncy Castle's primitives plus
 * HSalsa20, and checked against libsodium's own output in the tests.
 */
object SealedBox {
    const val OVERHEAD = 48

    fun seal(message: ByteArray, recipientPublicKey: ByteArray, random: SecureRandom = SecureRandom()): ByteArray {
        val ephemeralSecret = ByteArray(32).also(random::nextBytes)
        try {
            return sealWith(message, recipientPublicKey, ephemeralSecret)
        } finally {
            ephemeralSecret.fill(0)
        }
    }

    /** Deterministic form for tests: the caller picks the ephemeral secret key. */
    internal fun sealWith(message: ByteArray, recipientPublicKey: ByteArray, ephemeralSecret: ByteArray): ByteArray {
        require(recipientPublicKey.size == 32) { "A repo public key is 32 bytes, got ${recipientPublicKey.size}." }
        val ephemeralPublic = ByteArray(32)
        X25519.scalarMultBase(ephemeralSecret, 0, ephemeralPublic, 0)
        val nonce = nonce(ephemeralPublic, recipientPublicKey)
        val key = beforeNm(recipientPublicKey, ephemeralSecret)
        try {
            return ephemeralPublic + secretBox(message, nonce, key)
        } finally {
            key.fill(0)
        }
    }

    /** Opens a sealed box with the recipient's secret key; null if it's damaged or not for this key. */
    fun open(sealed: ByteArray, recipientSecret: ByteArray): ByteArray? {
        if (sealed.size < OVERHEAD || recipientSecret.size != 32) return null
        val ephemeralPublic = sealed.copyOfRange(0, 32)
        val recipientPublic = ByteArray(32).also { X25519.scalarMultBase(recipientSecret, 0, it, 0) }
        val nonce = nonce(ephemeralPublic, recipientPublic)
        val key = beforeNm(ephemeralPublic, recipientSecret)
        val engine = XSalsa20Engine().apply { init(true, ParametersWithIV(KeyParameter(key), nonce)) }
        val polyKey = ByteArray(32).also { engine.processBytes(ByteArray(32), 0, 32, it, 0) }
        val tag = sealed.copyOfRange(32, 48)
        val cipher = sealed.copyOfRange(48, sealed.size)
        val expected = poly1305(polyKey, cipher)
        if (!MessageDigest.isEqual(tag, expected)) return null
        val plain = ByteArray(cipher.size)
        if (cipher.isNotEmpty()) engine.processBytes(cipher, 0, cipher.size, plain, 0)
        return plain
    }

    fun publicKey(secret: ByteArray): ByteArray = ByteArray(32).also { X25519.scalarMultBase(secret, 0, it, 0) }

    private fun nonce(ephemeralPublic: ByteArray, recipientPublic: ByteArray): ByteArray {
        val d = Blake2bDigest(192)
        d.update(ephemeralPublic, 0, 32)
        d.update(recipientPublic, 0, 32)
        return ByteArray(24).also { d.doFinal(it, 0) }
    }

    /** crypto_box_beforenm: HSalsa20 of the raw X25519 shared secret with a zero nonce. */
    private fun beforeNm(publicKey: ByteArray, secretKey: ByteArray): ByteArray {
        val shared = ByteArray(32)
        X25519.scalarMult(secretKey, 0, publicKey, 0, shared, 0)
        try {
            require(shared.any { it != 0.toByte() }) { "That public key gives an all-zero shared secret." }
            return hSalsa20(shared, ByteArray(16))
        } finally {
            shared.fill(0)
        }
    }

    /** crypto_secretbox_xsalsa20poly1305: the first 32 keystream bytes key Poly1305, the rest encrypt. */
    private fun secretBox(message: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray {
        val engine = XSalsa20Engine().apply { init(true, ParametersWithIV(KeyParameter(key), nonce)) }
        val polyKey = ByteArray(32).also { engine.processBytes(ByteArray(32), 0, 32, it, 0) }
        val cipher = ByteArray(message.size)
        if (message.isNotEmpty()) engine.processBytes(message, 0, message.size, cipher, 0)
        return poly1305(polyKey, cipher) + cipher
    }

    private fun poly1305(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Poly1305()
        mac.init(KeyParameter(key))
        mac.update(data, 0, data.size)
        return ByteArray(16).also { mac.doFinal(it, 0) }
    }

    /** HSalsa20 (crypto_core_hsalsa20): Salsa20's 20 rounds without the final addition, 8 words out. */
    internal fun hSalsa20(key: ByteArray, input: ByteArray): ByteArray {
        require(key.size == 32 && input.size == 16)
        fun le(b: ByteArray, o: Int) =
            (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or
                ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)
        val x = IntArray(16)
        x[0] = 0x61707865; x[5] = 0x3320646e; x[10] = 0x79622d32; x[15] = 0x6b206574
        for (i in 0 until 4) {
            x[1 + i] = le(key, 4 * i)
            x[11 + i] = le(key, 16 + 4 * i)
            x[6 + i] = le(input, 4 * i)
        }
        fun r(a: Int, n: Int) = (a shl n) or (a ushr (32 - n))
        repeat(10) {
            x[4] = x[4] xor r(x[0] + x[12], 7); x[8] = x[8] xor r(x[4] + x[0], 9)
            x[12] = x[12] xor r(x[8] + x[4], 13); x[0] = x[0] xor r(x[12] + x[8], 18)
            x[9] = x[9] xor r(x[5] + x[1], 7); x[13] = x[13] xor r(x[9] + x[5], 9)
            x[1] = x[1] xor r(x[13] + x[9], 13); x[5] = x[5] xor r(x[1] + x[13], 18)
            x[14] = x[14] xor r(x[10] + x[6], 7); x[2] = x[2] xor r(x[14] + x[10], 9)
            x[6] = x[6] xor r(x[2] + x[14], 13); x[10] = x[10] xor r(x[6] + x[2], 18)
            x[3] = x[3] xor r(x[15] + x[11], 7); x[7] = x[7] xor r(x[3] + x[15], 9)
            x[11] = x[11] xor r(x[7] + x[3], 13); x[15] = x[15] xor r(x[11] + x[7], 18)
            x[1] = x[1] xor r(x[0] + x[3], 7); x[2] = x[2] xor r(x[1] + x[0], 9)
            x[3] = x[3] xor r(x[2] + x[1], 13); x[0] = x[0] xor r(x[3] + x[2], 18)
            x[6] = x[6] xor r(x[5] + x[4], 7); x[7] = x[7] xor r(x[6] + x[5], 9)
            x[4] = x[4] xor r(x[7] + x[6], 13); x[5] = x[5] xor r(x[4] + x[7], 18)
            x[11] = x[11] xor r(x[10] + x[9], 7); x[8] = x[8] xor r(x[11] + x[10], 9)
            x[9] = x[9] xor r(x[8] + x[11], 13); x[10] = x[10] xor r(x[9] + x[8], 18)
            x[12] = x[12] xor r(x[15] + x[14], 7); x[13] = x[13] xor r(x[12] + x[15], 9)
            x[14] = x[14] xor r(x[13] + x[12], 13); x[15] = x[15] xor r(x[14] + x[13], 18)
        }
        val out = ByteArray(32)
        for ((i, w) in intArrayOf(x[0], x[5], x[10], x[15], x[6], x[7], x[8], x[9]).withIndex()) {
            out[4 * i] = w.toByte(); out[4 * i + 1] = (w ushr 8).toByte()
            out[4 * i + 2] = (w ushr 16).toByte(); out[4 * i + 3] = (w ushr 24).toByte()
        }
        x.fill(0)
        return out
    }
}
