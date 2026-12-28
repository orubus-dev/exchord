package com.orubus.exchord

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/**
 * Remote-auth cryptography — RSA-2048 OAEP-SHA256, exactly the parameters
 * Discord's remote-auth v2 gateway uses (verified against docs.discord.food/
 * remote-authentication/desktop and the live gateway):
 *
 *   init          → base64(SPKI DER of the public key)
 *   nonce_proof   → decrypt OAEP-SHA256/MGF1-SHA256, answer base64url(raw nonce)
 *   fingerprint   → base64url(SHA-256 of the SPKI DER bytes)
 *   ticket/token  → OAEP-SHA256/MGF1-SHA256 decrypts
 *
 * The explicit OAEPParameterSpec forces MGF1-SHA256 — some JCE providers
 * silently pair SHA-256 OAEP with MGF1-SHA1, which fails the handshake.
 * Base64 encoding is hand-rolled (pure kotlin) so the JVM unit tests run
 * without the android runtime; decoding lives with the callers.
 */
object ExCrypto {

    class Keys(val pair: KeyPair) {
        /** SPKI DER — what Discord calls "encoded_public_key". */
        val spkiDer: ByteArray = pair.public.encoded

        val spkiBase64: String = base64Std(spkiDer)

        /** base64url(SHA-256(SPKI DER)) — the expected login fingerprint. */
        val fingerprint: String = base64url(
            MessageDigest.getInstance("SHA-256").digest(spkiDer)
        )
    }

    fun generate(): Keys = Keys(
        KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048, SecureRandom())
        }.generateKeyPair()
    )

    /** RSA-OAEP-SHA256 (MGF1-SHA256) decrypt — nonce, user payload, token. */
    fun decrypt(keys: Keys, encrypted: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            keys.pair.private,
            OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT)
        )
        return cipher.doFinal(encrypted)
    }

    /** Matching encrypt — used by the unit test to produce self-check vectors. */
    fun encrypt(keys: Keys, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            keys.pair.public,
            OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT)
        )
        return cipher.doFinal(plain)
    }

    fun sha256(data: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(data)

    // ----- base64 (pure kotlin, JVM-testable) -----

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val URL_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun base64Std(data: ByteArray): String {
        val out = StringBuilder(((data.size + 2) / 3) * 4)
        for (i in data.indices step 3) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else 0
            val n = (b0 shl 16) or (b1 shl 8) or b2
            out.append(ALPHABET[(n shr 18) and 63])
            out.append(ALPHABET[(n shr 12) and 63])
            out.append(if (i + 1 < data.size) ALPHABET[(n shr 6) and 63] else '=')
            out.append(if (i + 2 < data.size) ALPHABET[n and 63] else '=')
        }
        return out.toString()
    }

    fun base64url(data: ByteArray): String {
        val out = StringBuilder(((data.size + 2) / 3) * 4)
        for (i in data.indices step 3) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else 0
            val n = (b0 shl 16) or (b1 shl 8) or b2
            out.append(URL_ALPHABET[(n shr 18) and 63])
            out.append(URL_ALPHABET[(n shr 12) and 63])
            if (i + 1 < data.size) out.append(URL_ALPHABET[(n shr 6) and 63])
            if (i + 2 < data.size) out.append(URL_ALPHABET[n and 63])
        }
        return out.toString()
    }
}
