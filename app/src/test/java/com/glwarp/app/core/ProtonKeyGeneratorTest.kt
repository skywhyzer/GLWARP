package com.glwarp.app.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

class ProtonKeyGeneratorTest {

    private val generator = ProtonKeyGenerator()

    private fun hexToBytes(hex: String): ByteArray =
        hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    private val rfc8032Seed = hexToBytes(
        "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60"
    )

    @Test
    fun `deriveFromSeed matches RFC 8032 Ed25519 test vector`() {
        val material = generator.deriveFromSeed(rfc8032Seed)

        assertEquals(
            "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
            bytesToHex(material.ed25519PublicKey)
        )
        assertArrayEquals(rfc8032Seed, material.seed)
        assertArrayEquals(
            material.ed25519PublicKey,
            ProtonKeyGenerator.deriveEd25519PublicKey(rfc8032Seed)
        )
    }

    @Test
    fun `publicKeyPem has exact SPKI header footer and 3 line structure`() {
        val material = generator.deriveFromSeed(rfc8032Seed)
        val pem = material.publicKeyPem

        assertTrue(pem.startsWith("-----BEGIN PUBLIC KEY-----\nMCowBQYDK2VwAyEA"))
        assertTrue(pem.endsWith("\n-----END PUBLIC KEY-----\n"))
        assertEquals(3, pem.trimEnd('\n').lines().size)

        val lines = pem.split("\n")
        assertEquals(4, lines.size)
        assertEquals("-----BEGIN PUBLIC KEY-----", lines[0])
        assertEquals("-----END PUBLIC KEY-----", lines[2])
        assertEquals("", lines[3])

        val middleLine = lines[1]
        assertTrue(middleLine.startsWith("MCowBQYDK2VwAyEA"))
        val der = Base64.getDecoder().decode(middleLine)
        assertEquals(44, der.size)
        assertEquals(12, der.size - material.ed25519PublicKey.size)
        assertArrayEquals(
            material.ed25519PublicKey,
            der.copyOfRange(der.size - 32, der.size)
        )

        val edPubBase64Part = pem
            .removePrefix("-----BEGIN PUBLIC KEY-----\nMCowBQYDK2VwAyEA")
            .removeSuffix("\n-----END PUBLIC KEY-----\n")
        assertArrayEquals(
            material.ed25519PublicKey,
            Base64.getDecoder().decode(edPubBase64Part)
        )
        assertArrayEquals(
            material.ed25519PublicKey,
            Base64.getDecoder().decode(Base64.getEncoder().encodeToString(material.ed25519PublicKey))
        )
        assertEquals(pem, ProtonKeyGenerator.encodePublicKeyPem(material.ed25519PublicKey))
    }

    @Test
    fun `wgPrivateKey matches clamped SHA-512 of seed and valid base64 shape`() {
        val seed = rfc8032Seed
        val material = generator.deriveFromSeed(seed)

        val hash = MessageDigest.getInstance("SHA-512").digest(seed)
        val expected = hash.copyOf(32)
        expected[0] = (expected[0].toInt() and 248).toByte()
        expected[31] = ((expected[31].toInt() and 127) or 64).toByte()

        assertArrayEquals(expected, material.wgPrivateKey)
        assertArrayEquals(expected, ProtonKeyGenerator.deriveWgPrivateKey(seed))

        val wg = material.wgPrivateKey
        assertEquals(32, wg.size)
        assertEquals(0, wg[0].toInt() and 7)
        assertEquals(0, wg[31].toInt() and 128)
        assertTrue((wg[31].toInt() and 64) != 0)

        assertEquals(44, material.wgPrivateKeyBase64.length)
        assertTrue(material.wgPrivateKeyBase64.endsWith("="))
        assertArrayEquals(
            wg,
            Base64.getDecoder().decode(material.wgPrivateKeyBase64)
        )
    }

    @Test
    fun `deriveFromSeed is deterministic and companion helpers match instance derivation`() {
        val first = generator.deriveFromSeed(rfc8032Seed)
        val second = generator.deriveFromSeed(rfc8032Seed)

        assertArrayEquals(first.seed, second.seed)
        assertArrayEquals(first.ed25519PublicKey, second.ed25519PublicKey)
        assertArrayEquals(first.wgPrivateKey, second.wgPrivateKey)
        assertEquals(first.publicKeyPem, second.publicKeyPem)
        assertEquals(first.wgPrivateKeyBase64, second.wgPrivateKeyBase64)

        assertArrayEquals(first.ed25519PublicKey, ProtonKeyGenerator.deriveEd25519PublicKey(rfc8032Seed))
        assertArrayEquals(first.wgPrivateKey, ProtonKeyGenerator.deriveWgPrivateKey(rfc8032Seed))
        assertEquals(first.publicKeyPem, ProtonKeyGenerator.encodePublicKeyPem(first.ed25519PublicKey))
    }

    @Test
    fun `generate produces 32 byte seed and a different key material on subsequent calls`() {
        val first = generator.generate()
        val second = generator.generate()

        assertEquals(32, first.seed.size)
        assertEquals(32, second.seed.size)
        assertEquals(32, first.ed25519PublicKey.size)
        assertEquals(32, first.wgPrivateKey.size)
        assertEquals(44, first.wgPrivateKeyBase64.length)

        assertFalse(first.seed.contentEquals(second.seed))
        assertFalse(first.wgPrivateKeyBase64 == second.wgPrivateKeyBase64)
        assertTrue(first.publicKeyPem.startsWith("-----BEGIN PUBLIC KEY-----\n"))
        assertTrue(first.publicKeyPem.endsWith("\n-----END PUBLIC KEY-----\n"))

        val manual = generator.deriveFromSeed(first.seed)
        assertArrayEquals(first.ed25519PublicKey, manual.ed25519PublicKey)
        assertArrayEquals(first.wgPrivateKey, manual.wgPrivateKey)
        assertEquals(first.publicKeyPem, manual.publicKeyPem)
        assertEquals(first.wgPrivateKeyBase64, manual.wgPrivateKeyBase64)
    }

    @Test
    fun `randomSeed returns 32 random bytes and derives valid material`() {
        val seed = generator.randomSeed()
        assertEquals(32, seed.size)
        val material = generator.deriveFromSeed(seed)
        assertEquals(32, material.ed25519PublicKey.size)
        assertEquals(44, material.wgPrivateKeyBase64.length)
    }

    @Test
    fun `deriveFromSeed rejects seeds that are not 32 bytes`() {
        for (size in listOf(0, 31, 33, 64)) {
            val result = runCatching { generator.deriveFromSeed(ByteArray(size)) }
            assertTrue("Seed size $size should be rejected", result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            val pubResult = runCatching {
                ProtonKeyGenerator.deriveEd25519PublicKey(ByteArray(size))
            }
            assertTrue(pubResult.isFailure)
            assertTrue(pubResult.exceptionOrNull() is IllegalArgumentException)
            val wgResult = runCatching {
                ProtonKeyGenerator.deriveWgPrivateKey(ByteArray(size))
            }
            assertTrue(wgResult.isFailure)
            assertTrue(wgResult.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
