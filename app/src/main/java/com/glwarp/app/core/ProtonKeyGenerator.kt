package com.glwarp.app.core

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Locally generated Proton VPN key material derived from a single 32-byte seed.
 */
data class ProtonKeyMaterial(
    val seed: ByteArray,
    val ed25519PublicKey: ByteArray,
    val publicKeyPem: String,
    val wgPrivateKey: ByteArray,
    val wgPrivateKeyBase64: String
)

/**
 * Derives Proton VPN WireGuard and Ed25519 public keys from a 32-byte seed without relying on
 * JCA Ed25519 (unavailable on Android API 26). The Ed25519 derivation matches tweetnacl
 * `sign.keyPair.fromSeed`: `SHA-512(seed)`, clamp the lower 32 bytes, multiply the Ed25519
 * basepoint, and encode the public key as 32 little-endian bytes with the x parity bit.
 */
class ProtonKeyGenerator(
    private val secureRandom: SecureRandom = SecureRandom()
) {

    fun generate(): ProtonKeyMaterial = deriveFromSeed(randomSeed())

    fun randomSeed(): ByteArray = ByteArray(SEED_SIZE).also { secureRandom.nextBytes(it) }

    fun deriveFromSeed(seed: ByteArray): ProtonKeyMaterial {
        require(seed.size == SEED_SIZE) { "Секретный ключ должен быть 32 байта" }
        val hash = sha512(seed)
        val clamped = hash.copyOf(SEED_SIZE).also(::clampScalar)
        val scalar = BigInteger(1, clamped.reversedArray())
        val edPublicKey = encodePoint(scalarMultiply(scalar, BASE_POINT))
        val wgPrivateKey = clamped.copyOf()
        return ProtonKeyMaterial(
            seed = seed.copyOf(),
            ed25519PublicKey = edPublicKey,
            publicKeyPem = encodePublicKeyPem(edPublicKey),
            wgPrivateKey = wgPrivateKey,
            wgPrivateKeyBase64 = Base64.getEncoder().encodeToString(wgPrivateKey)
        )
    }

    private data class EdPoint(
        val x: BigInteger,
        val y: BigInteger,
        val z: BigInteger,
        val t: BigInteger
    )

    companion object {
        private const val SEED_SIZE = 32
        private const val PEM_HEADER = "-----BEGIN PUBLIC KEY-----\nMCowBQYDK2VwAyEA"
        private const val PEM_FOOTER = "\n-----END PUBLIC KEY-----\n"

        private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
        private val TWO: BigInteger = BigInteger.valueOf(2)
        private val D: BigInteger = BigInteger.valueOf(-121665)
            .multiply(BigInteger.valueOf(121666).modInverse(P))
            .mod(P)
        private val TWO_D: BigInteger = D.multiply(TWO).mod(P)

        private val BASE_POINT: EdPoint = EdPoint(
            x = BigInteger("15112221349535400772501151409588531511454012693041857206046113283949847762202"),
            y = BigInteger("46316835694926478169428394003475163141307993866256225615783033603165251855960"),
            z = BigInteger.ONE,
            t = BigInteger("15112221349535400772501151409588531511454012693041857206046113283949847762202")
                .multiply(BigInteger("46316835694926478169428394003475163141307993866256225615783033603165251855960"))
                .mod(P)
        )
        private val IDENTITY: EdPoint = EdPoint(
            x = BigInteger.ZERO,
            y = BigInteger.ONE,
            z = BigInteger.ONE,
            t = BigInteger.ZERO
        )

        fun deriveEd25519PublicKey(seed: ByteArray): ByteArray {
            require(seed.size == SEED_SIZE) { "Секретный ключ должен быть 32 байта" }
            val hash = sha512(seed)
            val clamped = hash.copyOf(SEED_SIZE).also(::clampScalar)
            val scalar = BigInteger(1, clamped.reversedArray())
            return encodePoint(scalarMultiply(scalar, BASE_POINT))
        }

        fun deriveWgPrivateKey(seed: ByteArray): ByteArray {
            require(seed.size == SEED_SIZE) { "Секретный ключ должен быть 32 байта" }
            val hash = sha512(seed)
            return hash.copyOf(SEED_SIZE).also(::clampScalar)
        }

        fun encodePublicKeyPem(ed25519PublicKey: ByteArray): String =
            PEM_HEADER + Base64.getEncoder().encodeToString(ed25519PublicKey) + PEM_FOOTER

        private fun sha512(data: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-512").digest(data)

        private fun clampScalar(scalar: ByteArray) {
            scalar[0] = (scalar[0].toInt() and 248).toByte()
            scalar[31] = ((scalar[31].toInt() and 127) or 64).toByte()
        }

        private fun scalarMultiply(scalar: BigInteger, point: EdPoint): EdPoint {
            var result = IDENTITY
            var addend = point
            var k = scalar
            while (k.signum() > 0) {
                if (k.testBit(0)) {
                    result = addPoints(result, addend)
                }
                addend = doublePoint(addend)
                k = k.shiftRight(1)
            }
            return result
        }

        private fun addPoints(p1: EdPoint, p2: EdPoint): EdPoint {
            val a = p1.y.subtract(p1.x).multiply(p2.y.subtract(p2.x)).mod(P)
            val b = p1.y.add(p1.x).multiply(p2.y.add(p2.x)).mod(P)
            val c = p1.t.multiply(TWO_D).multiply(p2.t).mod(P)
            val d = p1.z.multiply(TWO).multiply(p2.z).mod(P)
            val e = b.subtract(a).mod(P)
            val f = d.subtract(c).mod(P)
            val g = d.add(c).mod(P)
            val h = b.add(a).mod(P)
            return EdPoint(
                x = e.multiply(f).mod(P),
                y = g.multiply(h).mod(P),
                z = f.multiply(g).mod(P),
                t = e.multiply(h).mod(P)
            )
        }

        private fun doublePoint(point: EdPoint): EdPoint {
            val a = point.x.multiply(point.x).mod(P)
            val b = point.y.multiply(point.y).mod(P)
            val c = point.z.multiply(point.z).multiply(TWO).mod(P)
            val d = P.subtract(a).mod(P)
            val xPlusY = point.x.add(point.y)
            val e = xPlusY.multiply(xPlusY).subtract(a).subtract(b).mod(P)
            val g = b.subtract(a).mod(P)
            val f = g.subtract(c).mod(P)
            val h = P.subtract(a.add(b)).mod(P)
            return EdPoint(
                x = e.multiply(f).mod(P),
                y = g.multiply(h).mod(P),
                z = f.multiply(g).mod(P),
                t = e.multiply(h).mod(P)
            )
        }

        private fun encodePoint(point: EdPoint): ByteArray {
            val zInv = point.z.mod(P).modInverse(P)
            val x = point.x.multiply(zInv).mod(P)
            val y = point.y.multiply(zInv).mod(P)
            val out = ByteArray(SEED_SIZE)
            val yBytes = y.toByteArray()
            // BigInteger.toByteArray() is big-endian; Ed25519 encodes y little-endian.
            val copyCount = minOf(yBytes.size, out.size)
            for (i in 0 until copyCount) {
                out[i] = yBytes[yBytes.size - 1 - i]
            }
            if (x.testBit(0)) {
                out[31] = (out[31].toInt() or 0x80).toByte()
            }
            return out
        }
    }
}
