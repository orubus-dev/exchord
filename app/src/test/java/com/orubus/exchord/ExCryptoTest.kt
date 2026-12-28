package com.orubus.exchord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

/**
 * Remote-auth crypto self-checks — these run in CI on every push, before any
 * APK ships. The RSA-OAEP parameters here are the handshake's contract with
 * the real gateway (docs.discord.food/remote-authentication/desktop).
 */
class ExCryptoTest {

    @Test
    fun `oaep roundtrip recovers the nonce`() {
        val keys = ExCrypto.generate()
        val nonce = ByteArray(128) { it.toByte() } // server's nonce is ~128 raw bytes
        val encrypted = ExCrypto.encrypt(keys, nonce)
        val decrypted = ExCrypto.decrypt(keys, encrypted)
        assertTrue("decrypted nonce must match", nonce.contentEquals(decrypted))
    }

    @Test
    fun `oaep roundtrip recovers a token-like string`() {
        val keys = ExCrypto.generate()
        val token = "M0ck.T0ken.exchord-selftest-abc123".toByteArray(StandardCharsets.UTF_8)
        val decrypted = ExCrypto.decrypt(keys, ExCrypto.encrypt(keys, token))
        assertEquals(String(token, StandardCharsets.UTF_8), String(decrypted, StandardCharsets.UTF_8))
    }

    @Test
    fun `fingerprint is base64url sha256 of the spki and stable`() {
        val keys = ExCrypto.generate()
        val expected = ExCrypto.base64url(ExCrypto.sha256(keys.spkiDer))
        assertEquals(expected, keys.fingerprint)
        assertTrue("fingerprint must not contain '='", !keys.fingerprint.contains("="))
        assertTrue("fingerprint must not contain '+'", !keys.fingerprint.contains("+"))
        assertTrue("fingerprint must not contain '/'", !keys.fingerprint.contains("/"))
    }

    @Test
    fun `base64url uses the url alphabet without padding`() {
        val data = ByteArray(60) { (it * 7 + 3).toByte() }
        val url = ExCrypto.base64url(data)
        val std = ExCrypto.base64Std(data)
        assertEquals(std.replace("+", "-").replace("/", "_").replace("=", ""), url)
    }

    @Test
    fun `keys are rsa 2048`() {
        val keys = ExCrypto.generate()
        val pub = keys.pair.public as java.security.interfaces.RSAPublicKey
        assertEquals(2048, pub.modulus.bitLength())
    }
}
