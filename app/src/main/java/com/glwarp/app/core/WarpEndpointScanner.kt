package com.glwarp.app.core

import com.glwarp.app.model.WarpScanMode
import com.glwarp.app.model.WarpScanResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * Active UDP Cloudflare WARP endpoint scanner.
 *
 * Probes candidate `IP:Port` pairs in parallel over plain [DatagramSocket]s using real
 * WireGuard Handshake Initiation packets (optionally preceded by AmneziaWG `I1` QUIC mask +
 * junk UDP warmup packets for DPI bypass) and measures exact RTT and packet loss without
 * restarting the system VPN tunnel.
 */
class WarpEndpointScanner(
    private val random: Random = Random.Default,
    private val probeRunner: (suspend (Candidate, ProbeConfig) -> WarpScanResult?)? = null
) {

    data class Candidate(
        val ip: String,
        val port: Int
    ) {
        val endpoint: String get() = "$ip:$port"
    }

    data class ProbeConfig(
        val staticPrivateKeyBase64: String,
        val peerPublicKeyBase64: String = WireGuardHandshakeBuilder.CLOUDFLARE_WARP_PUBLIC_KEY,
        val probesPerEndpoint: Int = 2,
        val timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        val useAwgMask: Boolean = true,
        val i1PacketBytes: ByteArray? = null,
        val junkCount: Int = 4,
        val junkMinSize: Int = 10,
        val junkMaxSize: Int = 50
    )

    data class ScanProgress(
        val scannedCount: Int,
        val totalCount: Int,
        val results: List<WarpScanResult>
    )

    /**
     * Generates a diverse list of unique WARP `IP:Port` candidates, seeding with [seedEndpoints]
     * (e.g. previously successful endpoints or current profile endpoint) followed by balanced
     * sampling across Cloudflare WARP IPv4 prefixes and ports.
     */
    fun buildCandidates(
        mode: WarpScanMode,
        seedEndpoints: List<String> = emptyList()
    ): List<Candidate> {
        val targetCount = mode.candidateCount
        val result = ArrayList<Candidate>(targetCount)
        val seen = HashSet<String>(targetCount * 2)

        fun addIfNew(ip: String, port: Int): Boolean {
            val key = "$ip:$port"
            if (!seen.add(key)) return false
            result.add(Candidate(ip = ip, port = port))
            return true
        }

        // 1. Seed with known-good / current endpoints first (up to 10)
        for (raw in seedEndpoints) {
            if (result.size >= minOf(10, targetCount)) break
            val parsed = parseIpv4Endpoint(raw) ?: continue
            addIfNew(parsed.ip, parsed.port)
        }

        // 2. Round-robin across primary WARP prefixes with resilient + full ports
        val primaryPrefixes = ConfigGenerator.resilientLtePrefixes
        val extendedPrefixes = ConfigGenerator.prefixes.filter { it.endsWith(".") && it !in primaryPrefixes }
        val allPorts = ConfigGenerator.ports
        val resilientPorts = ConfigGenerator.resilientLtePorts

        var attempts = 0
        val maxAttempts = targetCount * 8
        while (result.size < targetCount && attempts < maxAttempts) {
            attempts++
            val usePrimary = extendedPrefixes.isEmpty() || (attempts % 4 != 0)
            val prefixList = if (usePrimary) primaryPrefixes else extendedPrefixes
            val prefix = prefixList[random.nextInt(prefixList.size)]
            val hostOctet = random.nextInt(1, 255)
            val ip = "$prefix$hostOctet"
            val port = if (attempts % 3 != 0) {
                resilientPorts[random.nextInt(resilientPorts.size)]
            } else {
                allPorts[random.nextInt(allPorts.size)]
            }
            addIfNew(ip, port)
        }

        return result
    }

    /**
     * Runs the parallel UDP scan on [Dispatchers.IO] and returns the sorted list of responding
     * endpoints (best first: lowest loss, then lowest average RTT).
     */
    suspend fun scan(
        candidates: List<Candidate>,
        config: ProbeConfig,
        concurrency: Int = DEFAULT_CONCURRENCY,
        onProgress: (ScanProgress) -> Unit = {}
    ): List<WarpScanResult> = withContext(Dispatchers.IO) {
        if (candidates.isEmpty()) return@withContext emptyList()

        val semaphore = Semaphore(concurrency.coerceIn(1, MAX_CONCURRENCY))
        val scanned = AtomicInteger(0)
        val lastEmitMs = AtomicLong(0L)
        val found = Collections.synchronizedList(ArrayList<WarpScanResult>())

        fun snapshotSorted(): List<WarpScanResult> {
            val copy = synchronized(found) { ArrayList(found) }
            copy.sortWith(RESULT_COMPARATOR)
            return copy
        }

        coroutineScope {
            candidates.map { candidate ->
                async {
                    semaphore.withPermit {
                        val hit = try {
                            if (probeRunner != null) {
                                probeRunner.invoke(candidate, config)
                            } else {
                                probeCandidateUdp(candidate, config)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }

                        if (hit != null) {
                            found.add(hit)
                        }
                        val done = scanned.incrementAndGet()
                        val now = System.currentTimeMillis()
                        val shouldEmit = done == candidates.size ||
                            hit != null ||
                            (now - lastEmitMs.get() >= PROGRESS_EMIT_INTERVAL_MS)
                        if (shouldEmit) {
                            lastEmitMs.set(now)
                            onProgress(
                                ScanProgress(
                                    scannedCount = done,
                                    totalCount = candidates.size,
                                    results = snapshotSorted()
                                )
                            )
                        }
                    }
                }
            }.awaitAll()
        }

        val finalSorted = snapshotSorted()
        onProgress(
            ScanProgress(
                scannedCount = candidates.size,
                totalCount = candidates.size,
                results = finalSorted
            )
        )
        finalSorted
    }

    private fun probeCandidateUdp(
        candidate: Candidate,
        config: ProbeConfig
    ): WarpScanResult? {
        val address = InetAddress.getByName(candidate.ip)
        val maxProbes = config.probesPerEndpoint.coerceIn(1, 5)
        var responses = 0
        var probesSent = 0
        var totalRttMs = 0L
        var minRttMs = Long.MAX_VALUE
        var sawCookie = false
        val recvBuffer = ByteArray(256)

        DatagramSocket().use { socket ->
            socket.soTimeout = config.timeoutMs

            for (attempt in 0 until maxProbes) {
                if (config.useAwgMask && attempt == 0) {
                    sendAwgWarmup(socket, address, candidate.port, config)
                }

                val senderIndex = WireGuardHandshakeBuilder.nextSenderIndex()
                val initiationPacket = WireGuardHandshakeBuilder.buildHandshakeInitiation(
                    staticPrivateKeyBase64 = config.staticPrivateKeyBase64,
                    peerPublicKeyBase64 = config.peerPublicKeyBase64,
                    senderIndex = senderIndex
                )

                val sendDatagram = DatagramPacket(
                    initiationPacket,
                    initiationPacket.size,
                    address,
                    candidate.port
                )

                probesSent++
                val startNs = System.nanoTime()
                socket.send(sendDatagram)

                val matched = receiveMatchingResponse(
                    socket = socket,
                    buffer = recvBuffer,
                    expectedSenderIndex = senderIndex,
                    deadlineNs = startNs + config.timeoutMs * 1_000_000L
                )
                val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

                if (matched != WireGuardHandshakeBuilder.ResponseMatch.NONE) {
                    responses++
                    totalRttMs += rttMs
                    if (rttMs < minRttMs) minRttMs = rttMs
                    if (matched == WireGuardHandshakeBuilder.ResponseMatch.COOKIE_REPLY) {
                        sawCookie = true
                    }
                } else if (attempt == 0 && maxProbes <= 2) {
                    // Fast-fail dead endpoints on the first timeout in quick mode.
                    break
                }
            }
        }

        if (responses == 0) return null

        val avgRtt = (totalRttMs / responses).coerceAtLeast(1L)
        val lossPct = (((probesSent - responses) * 100) / probesSent).coerceIn(0, 100)
        return WarpScanResult(
            endpoint = candidate.endpoint,
            ip = candidate.ip,
            port = candidate.port,
            avgRttMs = avgRtt,
            minRttMs = minRttMs,
            lossPercent = lossPct,
            responses = responses,
            probesSent = probesSent,
            respondedWithCookie = sawCookie
        )
    }

    private fun sendAwgWarmup(
        socket: DatagramSocket,
        address: InetAddress,
        port: Int,
        config: ProbeConfig
    ) {
        val i1 = config.i1PacketBytes
        if (i1 != null && i1.isNotEmpty()) {
            socket.send(DatagramPacket(i1, i1.size, address, port))
        }
        val jc = config.junkCount.coerceIn(0, MAX_SCAN_JUNK_PACKETS)
        if (jc > 0) {
            val minLen = config.junkMinSize.coerceIn(8, 200)
            val maxLen = config.junkMaxSize.coerceIn(minLen, 240)
            for (i in 0 until jc) {
                val len = if (minLen == maxLen) minLen else random.nextInt(minLen, maxLen + 1)
                val junk = ByteArray(len)
                random.nextBytes(junk)
                socket.send(DatagramPacket(junk, junk.size, address, port))
            }
        }
    }

    private fun receiveMatchingResponse(
        socket: DatagramSocket,
        buffer: ByteArray,
        expectedSenderIndex: Int,
        deadlineNs: Long
    ): WireGuardHandshakeBuilder.ResponseMatch {
        while (true) {
            val remainingMs = ((deadlineNs - System.nanoTime()) / 1_000_000L).toInt()
            if (remainingMs <= 0) return WireGuardHandshakeBuilder.ResponseMatch.NONE
            socket.soTimeout = remainingMs
            val recv = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(recv)
            } catch (_: SocketTimeoutException) {
                return WireGuardHandshakeBuilder.ResponseMatch.NONE
            }
            val match = WireGuardHandshakeBuilder.matchResponse(
                packet = recv.data,
                length = recv.length,
                expectedSenderIndex = expectedSenderIndex
            )
            if (match != WireGuardHandshakeBuilder.ResponseMatch.NONE) {
                return match
            }
        }
    }

    companion object {
        const val DEFAULT_CONCURRENCY = 24
        const val MAX_CONCURRENCY = 48
        const val DEFAULT_TIMEOUT_MS = 1100
        const val MAX_SCAN_JUNK_PACKETS = 8
        private const val PROGRESS_EMIT_INTERVAL_MS = 180L

        private val IPV4_REGEX = Regex("""^(\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}):(\d{1,5})$""")

        val RESULT_COMPARATOR: Comparator<WarpScanResult> =
            compareBy<WarpScanResult> { it.lossPercent }
                .thenBy { it.avgRttMs }
                .thenBy { it.minRttMs }

        fun parseIpv4Endpoint(raw: String?): Candidate? {
            if (raw.isNullOrBlank()) return null
            val match = IPV4_REGEX.matchEntire(raw.trim()) ?: return null
            val ip = match.groupValues[1]
            val port = match.groupValues[2].toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            val octets = ip.split('.')
            if (octets.size != 4 || octets.any { (it.toIntOrNull() ?: -1) !in 0..255 }) return null
            return Candidate(ip = ip, port = port)
        }

        fun hexToBytes(hex: String): ByteArray {
            val clean = hex.trim()
            if (clean.length % 2 != 0) return ByteArray(0)
            val out = ByteArray(clean.length / 2)
            for (i in out.indices) {
                val hi = Character.digit(clean[i * 2], 16)
                val lo = Character.digit(clean[i * 2 + 1], 16)
                if (hi < 0 || lo < 0) return ByteArray(0)
                out[i] = ((hi shl 4) or lo).toByte()
            }
            return out
        }
    }
}
