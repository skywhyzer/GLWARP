package com.glwarp.app.core

import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketImpl
import java.nio.channels.SocketChannel
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.SocketFactory

/**
 * [SocketFactory] that splits the first outbound TLS Handshake `ClientHello` record into two
 * valid TLS Handshake records right inside the `server_name` (SNI, extension `0x0000`) field,
 * sending them in separate TCP segments (`TCP_NODELAY` + short delay).
 *
 * Non-TLS traffic and all subsequent writes pass through untouched.
 */
class TlsSplitSocketFactory(
    private val delegate: SocketFactory = getDefault(),
    private val splitDelayMs: Long = DEFAULT_SPLIT_DELAY_MS
) : SocketFactory() {

    override fun createSocket(): Socket = wrap(delegate.createSocket())

    override fun createSocket(host: String, port: Int): Socket =
        wrap(delegate.createSocket(host, port))

    override fun createSocket(
        host: String,
        port: Int,
        localHost: InetAddress,
        localPort: Int
    ): Socket = wrap(delegate.createSocket(host, port, localHost, localPort))

    override fun createSocket(host: InetAddress, port: Int): Socket =
        wrap(delegate.createSocket(host, port))

    override fun createSocket(
        address: InetAddress,
        port: Int,
        localAddress: InetAddress,
        localPort: Int
    ): Socket = wrap(delegate.createSocket(address, port, localAddress, localPort))

    private fun wrap(raw: Socket): Socket = SplittingSocket(raw, splitDelayMs)

    private class SplittingSocket(
        private val raw: Socket,
        private val splitDelayMs: Long
    ) : Socket(null as SocketImpl?) {

        private val firstWriteHandled = AtomicBoolean(false)

        override fun getOutputStream(): OutputStream =
            TlsSplittingOutputStream(raw, raw.getOutputStream(), firstWriteHandled, splitDelayMs)

        override fun getInputStream(): InputStream = raw.getInputStream()
        override fun connect(endpoint: SocketAddress) = raw.connect(endpoint)
        override fun connect(endpoint: SocketAddress, timeout: Int) = raw.connect(endpoint, timeout)
        override fun bind(bindpoint: SocketAddress?) = raw.bind(bindpoint)
        override fun getInetAddress(): InetAddress? = raw.inetAddress
        override fun getLocalAddress(): InetAddress = raw.localAddress
        override fun getPort(): Int = raw.port
        override fun getLocalPort(): Int = raw.localPort
        override fun getRemoteSocketAddress(): SocketAddress? = raw.remoteSocketAddress
        override fun getLocalSocketAddress(): SocketAddress? = raw.localSocketAddress
        override fun getChannel(): SocketChannel? = raw.channel
        override fun setTcpNoDelay(on: Boolean) { raw.tcpNoDelay = on }
        override fun getTcpNoDelay(): Boolean = raw.tcpNoDelay
        override fun setSoLinger(on: Boolean, linger: Int) = raw.setSoLinger(on, linger)
        override fun getSoLinger(): Int = raw.soLinger
        override fun sendUrgentData(data: Int) = raw.sendUrgentData(data)
        override fun setOOBInline(on: Boolean) { raw.oobInline = on }
        override fun getOOBInline(): Boolean = raw.oobInline
        override fun setSoTimeout(timeout: Int) { raw.soTimeout = timeout }
        override fun getSoTimeout(): Int = raw.soTimeout
        override fun setSendBufferSize(size: Int) { raw.sendBufferSize = size }
        override fun getSendBufferSize(): Int = raw.sendBufferSize
        override fun setReceiveBufferSize(size: Int) { raw.receiveBufferSize = size }
        override fun getReceiveBufferSize(): Int = raw.receiveBufferSize
        override fun setKeepAlive(on: Boolean) { raw.keepAlive = on }
        override fun getKeepAlive(): Boolean = raw.keepAlive
        override fun setTrafficClass(tc: Int) { raw.trafficClass = tc }
        override fun getTrafficClass(): Int = raw.trafficClass
        override fun setReuseAddress(on: Boolean) { raw.reuseAddress = on }
        override fun getReuseAddress(): Boolean = raw.reuseAddress
        override fun close() = raw.close()
        override fun shutdownInput() = raw.shutdownInput()
        override fun shutdownOutput() = raw.shutdownOutput()
        override fun isConnected(): Boolean = raw.isConnected
        override fun isBound(): Boolean = raw.isBound
        override fun isClosed(): Boolean = raw.isClosed
        override fun isInputShutdown(): Boolean = raw.isInputShutdown
        override fun isOutputShutdown(): Boolean = raw.isOutputShutdown
        override fun setPerformancePreferences(connectionTime: Int, latency: Int, bandwidth: Int) =
            raw.setPerformancePreferences(connectionTime, latency, bandwidth)
        override fun toString(): String = "TlsSplittingSocket(${raw})"
    }

    private class TlsSplittingOutputStream(
        private val socket: Socket,
        out: OutputStream,
        private val firstWriteHandled: AtomicBoolean,
        private val splitDelayMs: Long
    ) : FilterOutputStream(out) {

        override fun write(b: Int) {
            firstWriteHandled.set(true)
            out.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len > 0 && firstWriteHandled.compareAndSet(false, true)) {
                val split = splitTlsClientHelloRecord(b, off, len)
                if (split != null) {
                    val (firstRecord, secondRecord) = split
                    runCatching { socket.tcpNoDelay = true }
                    out.write(firstRecord)
                    out.flush()
                    if (splitDelayMs > 0L) {
                        try {
                            Thread.sleep(splitDelayMs)
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                        }
                    }
                    out.write(secondRecord)
                    out.flush()
                    return
                }
            }
            out.write(b, off, len)
        }
    }

    companion object {
        const val DEFAULT_SPLIT_DELAY_MS = 20L
        private const val TLS_HEADER_SIZE = 5
        private const val TLS_CONTENT_HANDSHAKE = 0x16
        private const val TLS_MAJOR_VERSION = 0x03
        private const val TLS_HANDSHAKE_CLIENT_HELLO = 0x01
        private const val TLS_EXT_SERVER_NAME = 0x0000
        private const val SNI_NAME_TYPE_HOST_NAME = 0x00

        /**
         * Splits a single TLS Handshake `ClientHello` record (`0x16 0x03 0x00..0x04`, handshake
         * type `0x01`) starting at [offset] within [data] into two valid TLS Handshake records.
         *
         * The split point is placed in the middle of the `server_name` (`0x0000`) host name per
         * RFC 5246/8446; if no valid SNI extension is present, the record payload is split in half.
         * Any trailing bytes after `5 + recordLen` are appended to the second buffer.
         *
         * Returns `null` if the input is too short, not a TLS Handshake ClientHello, or cannot be
         * split into two non-empty records.
         */
        internal fun splitTlsClientHelloRecord(
            data: ByteArray,
            offset: Int = 0,
            length: Int = data.size - offset
        ): Pair<ByteArray, ByteArray>? {
            if (offset < 0 || length < 10 || offset + length > data.size) return null

            val contentType = data[offset].toInt() and 0xFF
            val versionMajor = data[offset + 1].toInt() and 0xFF
            val versionMinor = data[offset + 2].toInt() and 0xFF
            if (contentType != TLS_CONTENT_HANDSHAKE ||
                versionMajor != TLS_MAJOR_VERSION ||
                versionMinor !in 0x00..0x04
            ) {
                return null
            }

            val recordLen = readU16(data, offset + 3)
            if (recordLen < 4 || TLS_HEADER_SIZE + recordLen > length) return null

            val payloadStart = offset + TLS_HEADER_SIZE
            val handshakeType = data[payloadStart].toInt() and 0xFF
            if (handshakeType != TLS_HANDSHAKE_CLIENT_HELLO) return null

            val splitInPayload = findSniMidpointOffset(data, payloadStart, recordLen)
                ?: (recordLen / 2)
            if (splitInPayload <= 0 || splitInPayload >= recordLen) return null

            val secondPayloadLen = recordLen - splitInPayload
            val trailingOffset = payloadStart + recordLen
            val trailingLen = (offset + length) - trailingOffset

            val firstRecord = ByteArray(TLS_HEADER_SIZE + splitInPayload)
            firstRecord[0] = data[offset]
            firstRecord[1] = data[offset + 1]
            firstRecord[2] = data[offset + 2]
            writeU16(firstRecord, 3, splitInPayload)
            System.arraycopy(data, payloadStart, firstRecord, TLS_HEADER_SIZE, splitInPayload)

            val secondRecord = ByteArray(TLS_HEADER_SIZE + secondPayloadLen + trailingLen)
            secondRecord[0] = data[offset]
            secondRecord[1] = data[offset + 1]
            secondRecord[2] = data[offset + 2]
            writeU16(secondRecord, 3, secondPayloadLen)
            System.arraycopy(
                data,
                payloadStart + splitInPayload,
                secondRecord,
                TLS_HEADER_SIZE,
                secondPayloadLen
            )
            if (trailingLen > 0) {
                System.arraycopy(
                    data,
                    trailingOffset,
                    secondRecord,
                    TLS_HEADER_SIZE + secondPayloadLen,
                    trailingLen
                )
            }

            return firstRecord to secondRecord
        }

        /**
         * Returns the split offset relative to [payloadStart] in the middle of the SNI `host_name`,
         * or `null` when the ClientHello has no parseable `server_name` extension.
         */
        private fun findSniMidpointOffset(
            data: ByteArray,
            payloadStart: Int,
            recordLen: Int
        ): Int? {
            val payloadEnd = payloadStart + recordLen
            // Handshake header: type (1) + length (3) + client_version (2) + random (32) = 38 bytes
            var pos = payloadStart + 1 + 3 + 2 + 32
            if (pos + 1 > payloadEnd) return null

            // Session ID
            val sessionIdLen = data[pos].toInt() and 0xFF
            pos += 1 + sessionIdLen
            if (pos + 2 > payloadEnd) return null

            // Cipher suites
            val cipherSuitesLen = readU16(data, pos)
            pos += 2 + cipherSuitesLen
            if (pos + 1 > payloadEnd) return null

            // Compression methods
            val compressionLen = data[pos].toInt() and 0xFF
            pos += 1 + compressionLen
            if (pos + 2 > payloadEnd) return null

            // Extensions
            val extensionsLen = readU16(data, pos)
            pos += 2
            val extensionsEnd = minOf(pos + extensionsLen, payloadEnd)

            while (pos + 4 <= extensionsEnd) {
                val extType = readU16(data, pos)
                val extLen = readU16(data, pos + 2)
                pos += 4
                if (pos + extLen > extensionsEnd) return null

                if (extType == TLS_EXT_SERVER_NAME) {
                    val extEnd = pos + extLen
                    if (pos + 2 > extEnd) return null
                    val listLen = readU16(data, pos)
                    var sniPos = pos + 2
                    val listEnd = minOf(sniPos + listLen, extEnd)

                    while (sniPos + 3 <= listEnd) {
                        val nameType = data[sniPos].toInt() and 0xFF
                        val nameLen = readU16(data, sniPos + 1)
                        val hostStart = sniPos + 3
                        if (hostStart + nameLen > listEnd) return null
                        if (nameType == SNI_NAME_TYPE_HOST_NAME && nameLen >= 2) {
                            val relHostStart = hostStart - payloadStart
                            return relHostStart + (nameLen / 2)
                        }
                        sniPos = hostStart + nameLen
                    }
                    return null
                }
                pos += extLen
            }
            return null
        }

        private fun readU16(data: ByteArray, index: Int): Int =
            ((data[index].toInt() and 0xFF) shl 8) or (data[index + 1].toInt() and 0xFF)

        private fun writeU16(data: ByteArray, index: Int, value: Int) {
            data[index] = ((value ushr 8) and 0xFF).toByte()
            data[index + 1] = (value and 0xFF).toByte()
        }
    }
}
