package cn.nanoturtle.rootmys9280.manager.rootmy

import android.util.Log
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLSocket
import moe.shizuku.manager.adb.PairingContext
import moe.shizuku.manager.adb.loadAdbLibrary

/**
 * adb pair client, ported from Shizuku (Apache-2.0).
 *
 * Flow (equivalent to `adb pair IP:PORT pairing-code`):
 * 1. Connect over TLS to the pairing port (37xxx, shown by "Pair device with pairing code"
 *    in wireless debugging settings).
 * 2. Export keying material from the TLS session and combine it with the pairing code to form
 *    the SPAKE2 password.
 * 3. Perform the SPAKE2 exchange (native libadb.so) -> derive an AES-128-GCM session key.
 * 4. Exchange encrypted PeerInfo (our RSA public key) -> device adds the key to authorized_keys.
 *
 * After successful pairing, the device remembers the public key: later connections on the
 * connect port (39xxx) do not require approval in the RSA fingerprint dialog.
 *
 * @param pairCode 6-digit pairing code shown in wireless debugging settings
 */
class AdbPairingClient(
    private val host: String,
    private val port: Int,
    private val pairCode: String,
    private val key: AdbKey,
) : Closeable {

    init {
        require(pairCode.length == 6 && pairCode.all { it in '0'..'9' }) {
            "pairing code must be 6 digits"
        }
    }

    /** TCP connect timeout per candidate address: 3 seconds is enough for loopback and allows
     * ::1 / host to be tried. */
    private val CONNECT_TIMEOUT_MS = 3_000

    /** TLS handshake and SPAKE2 I/O timeout: adbd may accept a connection without advancing
     * the handshake when in an abnormal state. */
    private val IO_TIMEOUT_MS = 10_000

    private enum class State {
        Ready, ExchangingMsgs, ExchangingPeerInfo, Stopped
    }

    private var socket: Socket? = null
    private var inputStream: DataInputStream? = null
    private var outputStream: DataOutputStream? = null
    private var pairingContext: PairingContext? = null
    private var state: State = State.Ready

    private val peerInfo: PeerInfo = PeerInfo(PeerInfo.Type.ADB_RSA_PUB_KEY.value, key.adbPublicKey)

    /** Whether pairing succeeded (after success, the device has remembered our public key). */
    @Volatile
    var paired = false
        private set

    fun start(): Boolean {
        setupTlsConnection()

        state = State.ExchangingMsgs
        if (!doExchangeMsgs()) {
            state = State.Stopped
            return false
        }

        state = State.ExchangingPeerInfo
        if (!doExchangePeerInfo()) {
            state = State.Stopped
            return false
        }

        state = State.Stopped
        paired = true
        return true
    }

    private fun setupTlsConnection() {
        if (!loadAdbLibrary()) throw IllegalStateException("libadb.so unavailable")
        // Samsung's adbd pairing service may listen only on the IPv6 wildcard [::] (shown as
        // [::]:port by netstat), rejecting connections to 127.0.0.1 (IPv4 loopback).
        // Try multiple loopback addresses in sequence.
        val raw = openPairingSocket()
        raw.tcpNoDelay = true
        socket = raw

        val sslContext = key.sslContext
        val sslSocket = sslContext.socketFactory.createSocket(raw, host, port, true) as SSLSocket
        // Set timeouts for the handshake and subsequent SPAKE2 reads: on Android, adbd's pairing
        // service may accept a TCP connection without advancing the TLS handshake when in an
        // abnormal state. Without a timeout, this blocks forever, appearing to stall at
        // "Starting SPAKE2 pairing" without further output or error logs.
        sslSocket.soTimeout = IO_TIMEOUT_MS
        sslSocket.startHandshake()

        inputStream = DataInputStream(sslSocket.inputStream)
        outputStream = DataOutputStream(sslSocket.outputStream)

        val pairCodeBytes = pairCode.toByteArray(Charsets.US_ASCII)
        val keyMaterial = exportKeyingMaterial(sslSocket)
        val passwordBytes = ByteArray(pairCodeBytes.size + keyMaterial.size)
        pairCodeBytes.copyInto(passwordBytes)
        keyMaterial.copyInto(passwordBytes, pairCodeBytes.size)

        val ctx = PairingContext.create(passwordBytes)
        checkNotNull(ctx) { "Unable to create PairingContext." }
        pairingContext = ctx
    }

    /** Try 127.0.0.1 / ::1 / mDNS host in sequence and use the first reachable address. */
    private fun openPairingSocket(): Socket {
        val candidates = linkedSetOf<String>()
        candidates += "127.0.0.1"
        candidates += "::1"
        if (host.isNotBlank() && host != "127.0.0.1" && host != "::1") candidates += host
        var lastError: Throwable? = null
        for (candidate in candidates) {
            try {
                // A connect timeout is required: Socket(host, port) defaults to 0 (infinite).
                // If the first candidate is unreachable, it hangs until the kernel exhausts
                // SYN retries (about 2 minutes), and ::1 / host are never tried.
                val sock = Socket()
                sock.connect(InetSocketAddress(candidate, port), CONNECT_TIMEOUT_MS)
                return sock
            } catch (t: Throwable) {
                lastError = t
                Log.w(TAG, "connect $candidate:$port failed: $t")
            }
        }
        throw lastError ?: java.net.ConnectException("no address candidates")
    }

    /**
     * Export RFC 5705 keying material from the TLS session.
     * Conscrypt is built into Android, but exportKeyingMaterial is a hidden API; reflection
     * avoids a compile-time dependency on hidden-api-stub.
     */
    private fun exportKeyingMaterial(sslSocket: SSLSocket): ByteArray {
        val cls = Class.forName("com.android.org.conscrypt.Conscrypt")
        val method = cls.getMethod(
            "exportKeyingMaterial",
            SSLSocket::class.java,
            String::class.java,
            ByteArray::class.java,
            Int::class.javaPrimitiveType,
        )
        return method.invoke(null, sslSocket, kExportedKeyLabel, null, kExportedKeySize) as ByteArray
    }

    private fun createHeader(type: PairingPacketHeader.Type, payloadSize: Int): PairingPacketHeader =
        PairingPacketHeader(kCurrentKeyHeaderVersion, type.value, payloadSize)

    private fun readHeader(): PairingPacketHeader? {
        val bytes = ByteArray(kPairingPacketHeaderSize)
        inputStream!!.readFully(bytes)
        return PairingPacketHeader.readFrom(ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN))
    }

    private fun writeHeader(header: PairingPacketHeader, payload: ByteArray) {
        val buffer = ByteBuffer.allocate(kPairingPacketHeaderSize).order(ByteOrder.BIG_ENDIAN)
        header.writeTo(buffer)
        outputStream!!.write(buffer.array())
        outputStream!!.write(payload)
    }

    private fun doExchangeMsgs(): Boolean {
        val msg = pairingContext!!.msg
        val ourHeader = createHeader(PairingPacketHeader.Type.SPAKE2_MSG, msg.size)
        writeHeader(ourHeader, msg)

        val theirHeader = readHeader() ?: return false
        if (theirHeader.type != PairingPacketHeader.Type.SPAKE2_MSG.value) return false

        val theirMessage = ByteArray(theirHeader.payload)
        inputStream!!.readFully(theirMessage)

        return pairingContext!!.initCipher(theirMessage)
    }

    private fun doExchangePeerInfo(): Boolean {
        val buf = ByteBuffer.allocate(kMaxPeerInfoSize).order(ByteOrder.BIG_ENDIAN)
        peerInfo.writeTo(buf)

        val outbuf = pairingContext!!.encrypt(buf.array()) ?: return false

        val ourHeader = createHeader(PairingPacketHeader.Type.PEER_INFO, outbuf.size)
        writeHeader(ourHeader, outbuf)

        val theirHeader = readHeader() ?: return false
        if (theirHeader.type != PairingPacketHeader.Type.PEER_INFO.value) return false

        val theirMessage = ByteArray(theirHeader.payload)
        inputStream!!.readFully(theirMessage)

        val decrypted = pairingContext!!.decrypt(theirMessage) ?: throw AdbInvalidPairingCodeException()
        return decrypted.size == kMaxPeerInfoSize
    }

    override fun close() {
        try {
            inputStream?.close()
        } catch (_: Throwable) {
        }
        try {
            outputStream?.close()
        } catch (_: Throwable) {
        }
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        if (state != State.Ready) {
            pairingContext?.destroy()
        }
    }

    companion object {
        private const val TAG = "AdbPairingClient"
        private const val kCurrentKeyHeaderVersion = 1.toByte()
        private const val kMinSupportedKeyHeaderVersion = 1.toByte()
        private const val kMaxSupportedKeyHeaderVersion = 1.toByte()
        private const val kMaxPeerInfoSize = 8192
        private const val kMaxPayloadSize = kMaxPeerInfoSize * 2

        private const val kExportedKeyLabel = "adb-label\u0000"
        private const val kExportedKeySize = 64

        private const val kPairingPacketHeaderSize = 6
    }
}

class AdbInvalidPairingCodeException : Exception("pairing code is wrong")

private class PeerInfo(val type: Byte, data: ByteArray) {
    val data = ByteArray(kMaxPeerInfoSize - 1)

    init {
        data.copyInto(this.data, 0, 0, data.size.coerceAtMost(kMaxPeerInfoSize - 1))
    }

    enum class Type(val value: Byte) {
        ADB_RSA_PUB_KEY(0.toByte()),
        ADB_DEVICE_GUID(0.toByte()),
    }

    fun writeTo(buffer: ByteBuffer) {
        buffer.put(type)
        buffer.put(data)
    }

    companion object {
        private const val kMaxPeerInfoSize = 8192

        fun readFrom(buffer: ByteBuffer): PeerInfo {
            val type = buffer.get()
            val data = ByteArray(kMaxPeerInfoSize - 1)
            buffer.get(data)
            return PeerInfo(type, data)
        }
    }
}

private class PairingPacketHeader(val version: Byte, val type: Byte, val payload: Int) {
    enum class Type(val value: Byte) {
        SPAKE2_MSG(0.toByte()),
        PEER_INFO(1.toByte())
    }

    fun writeTo(buffer: ByteBuffer) {
        buffer.put(version)
        buffer.put(type)
        buffer.putInt(payload)
    }

    companion object {
        private const val kMinSupportedKeyHeaderVersion = 1.toByte()
        private const val kMaxSupportedKeyHeaderVersion = 1.toByte()
        private const val kMaxPayloadSize = 8192 * 2

        fun readFrom(buffer: ByteBuffer): PairingPacketHeader? {
            val version = buffer.get()
            val type = buffer.get()
            val payload = buffer.int

            if (version < kMinSupportedKeyHeaderVersion || version > kMaxSupportedKeyHeaderVersion) return null
            if (type != Type.SPAKE2_MSG.value && type != Type.PEER_INFO.value) return null
            if (payload <= 0 || payload > kMaxPayloadSize) return null

            return PairingPacketHeader(version, type, payload)
        }
    }
}
