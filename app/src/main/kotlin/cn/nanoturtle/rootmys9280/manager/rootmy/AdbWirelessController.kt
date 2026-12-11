package cn.nanoturtle.rootmys9280.manager.rootmy

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/**
 * Wireless-debugging command executor: an ADB protocol client implemented entirely in Kotlin.
 *
 * Direct authorization through Android 11+'s "Developer options -> Wireless debugging":
 * 1. The user enables wireless debugging and enters "IP:port" in the app (the connection port
 *    shown in system settings, 39xxx).
 * 2. This class authenticates through the ADB protocol using an RSA key pair (the first
 *    connection prompts the user to approve the RSA fingerprint).
 * 3. After authentication, commands run with shell (uid 2000) permissions—the same level as Shizuku.
 *
 * Based on Shizuku's (Apache-2.0) implementation:
 * - [pair]: adb pair (TLS + SPAKE2 + 6-digit pairing code) pre-authorizes the public key,
 *   so later connections need no prompt.
 * - [authenticate]: supports both STLS (CNXN -> A_STLS -> TLS upgrade) and classic AUTH-token paths.
 * - Public-key format is Android binary RSAPublicKey (matching authorized_keys).
 *
 * Protocol reference: the Android platform tools adb host protocol (CNXN/AUTH/STLS/OPEN/WRTE/CLSE).
 * No mDNS auto-discovery (to keep this lightweight); the user reads and enters the port from system settings.
 */
object AdbWirelessController : ShellExecutor {

    private const val TAG = "AdbWirelessController"

    // ---- ADB protocol constants ----
    private const val CMD_CNXN = 0x4e584e43 // "CNXN"
    private const val CMD_AUTH = 0x48545541 // "AUTH"
    private const val CMD_OPEN = 0x4e45504f // "OPEN"
    private const val CMD_OKAY = 0x59414b4f // "OKAY"
    private const val CMD_CLSE = 0x45534c43 // "CLSE"
    private const val CMD_WRTE = 0x45545257 // "WRTE"
    private const val CMD_READ = 0x44414552 // "READ"
    private const val CMD_STLS = 0x534c5453 // "STLS"

    private const val AUTH_TOKEN = 1
    private const val AUTH_SIGNATURE = 2
    private const val AUTH_RSAPUBLICKEY = 3

    private const val VERSION = 0x01000000
    private const val MAX_PAYLOAD = 4096
    private const val STLS_VERSION = 0x01000000

    /** Maximum wait duration, matching Shizuku shell. */
    private const val CONNECT_TIMEOUT_MS = 8_000
    /** Authentication timeout: allow enough time for the user to approve the RSA fingerprint on first connection. */
    private const val AUTH_TIMEOUT_MS = 30_000

    // ---- State ----
    @Volatile private var socket: Socket? = null
    @Volatile private var input: DataInputStream? = null
    @Volatile private var output: OutputStream? = null
    private var adbKey: AdbKey? = null
    private var nextLocalId = 1

    /** Global reader thread, started after connection; reads all messages and dispatches by remoteId. */
    @Volatile private var readerThread: Thread? = null

    /** Future waiting for OPEN OKAY (completion value: localId -> remoteId). */
    private val pendingOpens = HashMap<Int, java.util.concurrent.CompletableFuture<Int>>()

    /** Active channels (remoteId -> AdbProcess); the reader dispatches WRTE/CLSE through this map. */
    private val activeProcesses = HashMap<Int, AdbProcess>()

    @Volatile private var keyFileDir: File? = null

    /** Key-storage directory injected by RootViewModel at startup (app-private directory). */
    fun init(keyDir: File) {
        keyFileDir = keyDir
        adbKey = AdbKey(loadOrCreateKeyPair(keyDir))
    }

    /** Exposes the key to AdbPairingFlow for notification-based pairing. */
    fun getAdbKey(): AdbKey? = adbKey

    /** Whether notification pairing has a paired key available (remains valid after init). */
    fun isKeyReady(): Boolean = adbKey != null

    fun isConnected(): Boolean {
        val s = socket ?: return false
        return !s.isClosed && s.isConnected
    }

    override fun isReady(): Boolean = isConnected()

    /** Close the connection. */
    fun disconnect() {
        readerThread?.interrupt()
        readerThread = null
        synchronized(pendingOpens) {
            pendingOpens.values.forEach { it.completeExceptionally(IllegalStateException("disconnected")) }
            pendingOpens.clear()
        }
        synchronized(activeProcesses) {
            activeProcesses.values.forEach { it.markClosed() }
            activeProcesses.clear()
        }
        runCatching { socket?.close() }
        socket = null
        input = null
        output = null
    }

    // ================= ADB transport layer =================

    private class AdbMessage(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray) {
        val payloadString: String get() = String(payload, Charsets.UTF_8)
    }

    private fun readMessage(): AdbMessage {
        val din = input ?: throw IllegalStateException("not connected")
        val buf = ByteArray(24)
        var off = 0
        while (off < 24) {
            val n = din.read(buf, off, 24 - off)
            if (n < 0) throw java.io.EOFException("adb connection closed")
            off += n
        }
        // All ADB message headers are little-endian.
        val command = leInt(buf, 0)
        val arg0 = leInt(buf, 4)
        val arg1 = leInt(buf, 8)
        val length = leInt(buf, 12)
        if (length < 0 || length > 64 * 1024 * 1024) throw IllegalStateException("bad adb length $length")
        val payload = ByteArray(length)
        var po = 0
        while (po < length) {
            val n = din.read(payload, po, length - po)
            if (n < 0) throw java.io.EOFException("adb payload truncated")
            po += n
        }
        return AdbMessage(command, arg0, arg1, payload)
    }

    private fun sendMessage(command: Int, arg0: Int, arg1: Int, payload: ByteArray = ByteArray(0)) {
        val out = output ?: throw IllegalStateException("not connected")
        val data = ByteArray(24 + payload.size)
        putLeInt(data, 0, command)
        putLeInt(data, 4, arg0)
        putLeInt(data, 8, arg1)
        putLeInt(data, 12, payload.size)
        putLeInt(data, 16, checksum(payload))
        putLeInt(data, 20, command xor -1)
        payload.copyInto(data, 24)
        synchronized(this) { out.write(data); out.flush() }
    }

    private fun checksum(data: ByteArray): Int {
        var sum = 0
        for (b in data) sum = (sum + (b.toInt() and 0xff)) and 0xffffffff.toInt()
        return sum
    }

    private fun leInt(buf: ByteArray, off: Int): Int =
        (buf[off].toInt() and 0xff) or
            ((buf[off + 1].toInt() and 0xff) shl 8) or
            ((buf[off + 2].toInt() and 0xff) shl 16) or
            ((buf[off + 3].toInt() and 0xff) shl 24)

    private fun putLeInt(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v and 0xff).toByte()
        buf[off + 1] = ((v ushr 8) and 0xff).toByte()
        buf[off + 2] = ((v ushr 16) and 0xff).toByte()
        buf[off + 3] = ((v ushr 24) and 0xff).toByte()
    }

    // ================= Authentication =================

    /**
     * Connect and authenticate. On the first connection, the device shows an RSA fingerprint
     * confirmation dialog; authentication completes when the user taps "Allow" (as with the
     * first prompt from desktop adb connect). If already paired with [pair], the device trusts
     * the public key and no prompt appears.
     * @return Success/failure; on failure, message explains the reason (e.g. user approval is needed).
     */
    fun connect(host: String, port: Int): Pair<Boolean, String> {
        disconnect()
        return try {
            val s = Socket()
            s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            s.tcpNoDelay = true
            socket = s
            input = DataInputStream(s.getInputStream())
            output = s.getOutputStream()
            val key = adbKey ?: throw IllegalStateException("key not initialized")
            authenticate(key, host, port)
            // Authentication complete; start the global reader for subsequent messages (OKAY/WRTE/CLSE).
            startGlobalReader()
            Pair(true, "connected")
        } catch (t: Throwable) {
            disconnect()
            Pair(false, t.message ?: t.javaClass.simpleName)
        }
    }

    /**
     * adb pair: use TLS + SPAKE2 + a 6-digit pairing code to pre-authorize this device's RSA public key.
     *
     * Equivalent to `adb pair IP:pairing-port pairing-code`:
     * after successful pairing, the device adds the public key to authorized_keys, so [connect]
     * on port 39xxx no longer requires an RSA prompt.
     *
     * @param host Device IP
     * @param pairPort Port shown by "Pair device with pairing code" in wireless debugging settings (37xxx)
     * @param pairCode 6-digit pairing code shown on the device
     * @return null on success; otherwise, an error message
     */
    fun pair(host: String, pairPort: Int, pairCode: String): String? {
        val key = adbKey ?: return "key not initialized"
        return try {
            AdbPairingClient(host, pairPort, pairCode.trim(), key).use { client ->
                if (!client.start()) {
                    "pair failed"
                } else {
                    null
                }
            }
        } catch (t: Throwable) {
            t.message ?: t.javaClass.simpleName
        }
    }

    /**
     * Authentication supports two paths (matching the adb client):
     * 1. STLS: receive A_STLS after CNXN -> upgrade to TLS (client certificate) -> authenticated.
     * 2. Classic AUTH: CNXN -> AUTH(token) -> sign -> (send public key if needed) -> CNXN.
     */
    private fun authenticate(key: AdbKey, host: String, port: Int) {
        // 1. Send CNXN handshake.
        sendMessage(CMD_CNXN, VERSION, MAX_PAYLOAD, "host::\u0000".toByteArray(Charsets.UTF_8))

        // 2. Read the first response: STLS or AUTH.
        val first = readMessage()
        if (first.command == CMD_STLS) {
            // 3. STLS upgrade: reply with version -> TLS handshake (client certificate is our self-signed X.509).
            sendMessage(CMD_STLS, STLS_VERSION, 0)
            val keySslContext = key.sslContext
            val raw = socket ?: throw IllegalStateException("socket closed")
            val tls = keySslContext.socketFactory.createSocket(raw, host, port, true) as SSLSocket
            tls.startHandshake()
            input = DataInputStream(tls.getInputStream())
            output = tls.getOutputStream()
            // After the TLS upgrade, the device checks whether the client certificate's public key
            // is authorized: paired -> direct CNXN; not paired -> continue with AUTH (send public key
            // and wait for the user prompt).
            val afterTls = readMessage()
            if (afterTls.command == CMD_CNXN) return
            if (afterTls.command != CMD_AUTH) {
                throw IllegalStateException("unexpected post-STLS reply 0x${afterTls.command.toString(16)}")
            }
            handleAuthChallenge(afterTls, key)
            return
        }
        if (first.command == CMD_CNXN) return
        if (first.command != CMD_AUTH) {
            throw IllegalStateException("unexpected auth reply 0x${first.command.toString(16)}")
        }
        handleAuthChallenge(first, key)
    }

    /** Handle the AUTH challenge loop (the device may request a signature/public key more than once). */
    private fun handleAuthChallenge(first: AdbMessage, key: AdbKey) {
        var msg = first
        val deadline = System.currentTimeMillis() + AUTH_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            when (msg.command) {
                CMD_AUTH -> when (msg.arg0) {
                    AUTH_TOKEN -> {
                        // Sign the token with the private key.
                        val signed = key.sign(msg.payload)
                        sendMessage(CMD_AUTH, AUTH_SIGNATURE, 0, signed)
                    }
                    AUTH_RSAPUBLICKEY -> {
                        // Device requests the public key (first connection; shows RSA fingerprint prompt).
                        sendMessage(CMD_AUTH, AUTH_RSAPUBLICKEY, 0, key.adbPublicKey)
                    }
                    else -> throw IllegalStateException("unknown auth type ${msg.arg0}")
                }
                CMD_CNXN -> return // Authentication complete.
                else -> throw IllegalStateException("unexpected auth reply 0x${msg.command.toString(16)}")
            }
            msg = readMessage()
        }
        throw IllegalStateException("auth timeout")
    }

    // ================= Shell channel =================

    override fun exec(cmd: Array<String>, env: Array<String>?, dir: String?): Process {
        // adb's shell/exec service essentially runs `sh -c <entire command>` and cannot pass argv
        // directly, so quote each argument with single-quote shell escaping (matching adb behavior).
        val shellCmd = buildString {
            if (dir != null) append("cd ${escape(dir)} && ")
            if (env != null && env.isNotEmpty()) {
                append("env ")
                env.forEach { append(escape(it)).append(' ') }
            }
            append(cmd.joinToString(" ") { escape(it) })
        }
        // shell: service -- adbd runs `/system/bin/sh -c <entire command>`,
        // supporting shell syntax such as cd/env/&& (exec: service uses execve argument parsing and does not).
        val (localId, remoteId) = openShell("shell:$shellCmd")
        return AdbProcess(this, remoteId, localId).also { registerProcess(remoteId, it) }
    }

    /** Single-quote shell escaping: ' -> '\'' */
    private fun escape(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    private fun openShell(service: String): Pair<Int, Int> {
        val localId = nextLocalId++
        val future = java.util.concurrent.CompletableFuture<Int>()
        synchronized(pendingOpens) { pendingOpens[localId] = future }
        android.util.Log.i(TAG, "CMD_OPEN localId=$localId service=$service")
        sendMessage(CMD_OPEN, localId, 0, "$service\u0000".toByteArray(Charsets.UTF_8))
        // The global reader completes the future after receiving OKAY.
        return try {
            val remoteId = future.get(15, java.util.concurrent.TimeUnit.SECONDS)
            Pair(localId, remoteId)
        } catch (t: Throwable) {
            synchronized(pendingOpens) { pendingOpens.remove(localId) }
            android.util.Log.w(TAG, "open shell timeout: $service, socket=${socket?.isClosed}", t)
            throw IllegalStateException("open shell timeout: $service", t)
        }
    }

    /**
     * Start the global reader once connection authentication is complete.
     * Read all messages centrally: OKAY completes the pending future, WRTE is dispatched to its
     * channel, and CLSE marks a channel as closed.
     */
    private fun startGlobalReader() {
        if (readerThread != null) return
        val t = thread(name = "adb-global-reader", isDaemon = true) {
            try {
                while (true) {
                    val msg = readMessage()
                    android.util.Log.v(TAG, "reader got 0x${msg.command.toString(16)} arg0=${msg.arg0} arg1=${msg.arg1} len=${msg.payload.size}")
                    when (msg.command) {
                        CMD_OKAY -> {
                            // arg0 = remote id, arg1 = local id
                            val remoteId = msg.arg0
                            val localId = msg.arg1
                            synchronized(pendingOpens) {
                                pendingOpens.remove(localId)?.complete(remoteId)
                            }
                        }
                        CMD_WRTE, CMD_READ -> {
                            // Server WRTE: arg0 = remote ID.
                            val remoteId = msg.arg0
                            synchronized(activeProcesses) {
                                activeProcesses[remoteId]?.enqueueData(msg.payload)
                            }
                        }
                        CMD_CLSE -> {
                            // Server closes the channel: arg0 = remoteId, arg1 = localId.
                            // ADB requires a bidirectional close: reply with CLSE(localId, remoteId)
                            // as acknowledgement, or adbd may consider the channel open and reject
                            // subsequent OPEN requests.
                            val remoteId = msg.arg0
                            val localId = msg.arg1
                            synchronized(activeProcesses) {
                                activeProcesses.remove(remoteId)?.markClosed()
                            }
                            runCatching { sendMessage(CMD_CLSE, localId, remoteId) }
                        }
                        CMD_CNXN -> { /* Ignore. */ }
                        else -> { /* Ignore unknown messages. */ }
                    }
                }
            } catch (t: Throwable) {
                android.util.Log.w(TAG, "reader thread died: $t", t)
                // Connection lost/error: end all waits and active channels.
                synchronized(pendingOpens) {
                    val it = pendingOpens.values.iterator()
                    while (it.hasNext()) it.next().completeExceptionally(IllegalStateException("adb disconnected", t))
                    pendingOpens.clear()
                }
                synchronized(activeProcesses) {
                    val it = activeProcesses.values.iterator()
                    while (it.hasNext()) it.next().markClosed()
                    activeProcesses.clear()
                }
            }
        }
        readerThread = t
    }

    override fun capture(cmd: Array<String>): String {
        val process = exec(cmd)
        return try {
            val stdout = process.inputStream.bufferedReader().use { it.readText() }
            val stderr = process.errorStream.bufferedReader().use { it.readText() }
            if (process.waitFor() == 0) stdout + stderr else ""
        } finally {
            if (process.isAlive) process.destroy()
        }
    }

    override fun shell(cmd: String): Pair<Int, String> {
        val process = exec(arrayOf("/system/bin/sh", "-c", cmd))
        return try {
            val out = process.inputStream.bufferedReader().use { it.readText() } +
                process.errorStream.bufferedReader().use { it.readText() }
            process.waitFor() to out
        } finally {
            if (process.isAlive) process.destroy()
        }
    }

    override fun writeFile(remotePath: String, mode: String, source: InputStream) {
        // Start sh -c with exec and write source to its stdin (remove the old file to avoid
        // overwrite failure due to root ownership).
        val process = exec(
            arrayOf(
                "sh", "-c",
                "rm -f '$remotePath' 2>/dev/null; cat > '$remotePath' && chmod $mode '$remotePath'"
            )
        )
        val err = StringBuilder()
        val exitCode = try {
            process.outputStream.use { output ->
                source.use { input -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
            }
            val errorReader = process.errorStream.bufferedReader()
            thread(name = "adb-writefile-err", isDaemon = true) {
                errorReader.forEachLine { err.append(it).append('\n') }
            }
            process.waitFor()
        } finally {
            if (process.isAlive) process.destroy()
        }
        check(exitCode == 0) {
            "Failed to stage $remotePath (exit $exitCode)${if (err.isNotBlank()) ": $err" else ""}" +
                stagingDiagnostics(remotePath)
        }
    }

    /**
     * Capture diagnostic evidence when staging fails.
     *
     * A reported failure stalled at "[2/5] Push" with only
     * `sh: can't create ...: Permission denied` in the logs. It was impossible to tell whether
     * the directory was unwritable or the existing file had the wrong owner/label (in the latter
     * case, `rm -f` failed silently because rm's stderr was redirected to /dev/null).
     * Include the UID/SELinux context, directory permissions, and target-file owner in the uploaded log.
     */
    private fun stagingDiagnostics(remotePath: String): String {
        return try {
            val dir = remotePath.substringBeforeLast('/')
            val (_, out) = shell("id 2>&1; ls -ld '$dir' 2>&1; ls -l '$remotePath' 2>&1")
            if (out.isBlank()) "" else " | Diagnostics: " + out.trim().replace('\n', ';')
        } catch (_: Throwable) {
            ""
        }
    }

    // ================= Key management =================

    private fun loadOrCreateKeyPair(dir: File): KeyPair {
        val privFile = File(dir, "adb_key")
        val pubFile = File(dir, "adb_key.pub")
        if (privFile.exists()) {
            try {
                val privBytes = privFile.readBytes()
                val pubBytes = pubFile.readBytes()
                val kf = KeyFactory.getInstance("RSA")
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
                val pub = kf.generatePublic(X509EncodedKeySpec(pubBytes))
                return KeyPair(pub, priv)
            } catch (_: Throwable) {
                // Recreate a corrupted key.
            }
        }
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(2048)
        val kp = gen.generateKeyPair()
        dir.mkdirs()
        writePrivateAtomically(privFile, kp.private.encoded)
        writePrivateAtomically(pubFile, kp.public.encoded)
        return kp
    }

    private fun writePrivateAtomically(target: File, bytes: ByteArray) {
        val parent = target.parentFile ?: throw IOException("ADB key has no parent directory")
        if (!parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
            throw IOException("Could not create ADB key directory: ${parent.path}")
        }

        var temp: File? = null
        try {
            var descriptor: java.io.FileDescriptor? = null
            for (attempt in 1..10) {
                val candidate = File(parent, "${target.name}.$attempt.${UUID.randomUUID()}.tmp")
                try {
                    descriptor = Os.open(
                        candidate.absolutePath,
                        OsConstants.O_WRONLY or OsConstants.O_CREAT or OsConstants.O_EXCL,
                        OsConstants.S_IRUSR or OsConstants.S_IWUSR,
                    )
                    temp = candidate
                    break
                } catch (e: ErrnoException) {
                    if (e.errno != OsConstants.EEXIST) {
                        throw IOException("Could not create ADB key staging file", e)
                    }
                }
            }
            val stagingFile = temp ?: throw IOException("Could not allocate ADB key staging file")
            val stagingDescriptor = descriptor
                ?: throw IOException("Could not open ADB key staging file")
            FileOutputStream(stagingDescriptor).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            Os.rename(stagingFile.absolutePath, target.absolutePath)
        } catch (e: ErrnoException) {
            throw IOException("Could not atomically write ADB key: ${target.path}", e)
        } finally {
            temp?.delete()
        }
    }

    // ================= Process wrapper =================

    /**
     * Wrap an ADB shell channel as a [Process].
     *
     * Data is dispatched by the global reader thread to this channel's queue by remoteId:
     * - inputStream reads server output; errorStream shares the channel (adb shell merges stderr)
     * - outputStream writes to server stdin
     * - [available] reports unread bytes in the queue (RootViewModel's drainProcessOutput polls it)
     */
    private class AdbProcess(
        private val controller: AdbWirelessController,
        private val remoteId: Int,
        private val localId: Int,
    ) : Process() {
        /**
         * Buffer in **blocks**, not byte by byte.
         *
         * The old implementation inserted bytes individually into `LinkedBlockingDeque<Byte>`.
         * Sending a 5 MB ksud created millions of boxed Byte objects and queue nodes (hundreds
         * of MB of memory), with millions of lock operations on both sides. In testing, payload
         * uploads stalled. Block buffering reduces memory and lock overhead to the number of blocks.
         */
        private val readChunks = java.util.concurrent.LinkedBlockingDeque<ByteArray>()
        @Volatile private var currentChunk: ByteArray? = null
        private var currentPos = 0
        private val writeLock = Any()
        private val sharedStream by lazy { AdbInputStream() }
        private val inputStreamImpl: InputStream by lazy { sharedStream }
        private val outputStreamImpl: OutputStream by lazy { AdbOutputStream() }
        // The adb shell service merges stderr into the same channel, so errorStream and inputStream
        // share one buffer. This prevents two independent streams from competing for data
        // (drainProcessOutput reads input first, then error, without losing output).
        private val errorStreamImpl: InputStream by lazy { sharedStream }
        @Volatile private var exitCode: Int? = null
        private val exitLock = Object()

        /** Called by the global reader to write data from the server (filtering pty's \r). */
        fun enqueueData(payload: ByteArray) {
            if (payload.isEmpty()) return
            val hasCr = payload.any { it.toInt() == '\r'.code }
            val chunk =
                if (!hasCr) payload
                else {
                    val out = java.io.ByteArrayOutputStream(payload.size)
                    for (b in payload) {
                        if (b.toInt() == '\r'.code) continue
                        out.write(b.toInt())
                    }
                    out.toByteArray()
                }
            if (chunk.isNotEmpty()) readChunks.put(chunk)
        }

        /** Called by the global reader on server CLSE or disconnect. Wakes blocked reads
         * (EOF is determined by exitCode). */
        fun markClosed() {
            // Do not use put(null) as an EOF sentinel: LinkedBlockingDeque forbids null elements,
            // which would throw NPE and kill the reader thread. EOF is detected in
            // AdbInputStream.read() by `exitCode != null && buffer empty`.
            synchronized(exitLock) {
                exitCode = exitCode ?: 0
                exitLock.notifyAll()
            }
        }

        override fun getInputStream(): InputStream = inputStreamImpl
        override fun getOutputStream(): OutputStream = outputStreamImpl
        override fun getErrorStream(): InputStream = errorStreamImpl

        override fun waitFor(): Int {
            synchronized(exitLock) {
                while (exitCode == null) {
                    try {
                        exitLock.wait()
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                }
            }
            return exitCode ?: 0
        }

        override fun exitValue(): Int = exitCode ?: throw IllegalThreadStateException("process has not exited")

        override fun destroy() {
            // Client-initiated close: CLSE(localId, remoteId).
            runCatching { controller.sendMessage(CMD_CLSE, localId, remoteId) }
            controller.unregisterProcess(remoteId)
            synchronized(exitLock) {
                exitCode = exitCode ?: 0
                exitLock.notifyAll()
            }
        }

        override fun destroyForcibly(): Process {
            destroy()
            return this
        }

        override fun isAlive(): Boolean = exitCode == null

        private inner class AdbInputStream : InputStream() {

            /** Move to the next block when this one is exhausted; return null for EOF if
             * there is no next block and the process has ended. */
            private fun nextChunk(): ByteArray? {
                while (true) {
                    val c = currentChunk
                    if (c != null && currentPos < c.size) return c
                    currentChunk = null
                    currentPos = 0
                    val nxt = readChunks.pollFirst()
                    if (nxt != null) {
                        currentChunk = nxt
                        currentPos = 0
                        continue
                    }
                    if (exitCode != null && readChunks.isEmpty()) return null
                    // Queue temporarily empty: wait briefly before retrying (avoid busy-waiting).
                    try {
                        Thread.sleep(5)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return null
                    }
                }
            }

            override fun available(): Int {
                val c = currentChunk
                return (if (c != null) c.size - currentPos else 0) +
                    readChunks.sumOf { it.size }
            }

            override fun read(): Int {
                val c = nextChunk() ?: return -1
                return c[currentPos++].toInt() and 0xff
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                val c = nextChunk() ?: return -1
                val n = minOf(len, c.size - currentPos)
                System.arraycopy(c, currentPos, b, off, n)
                currentPos += n
                return n
            }
        }

        private inner class AdbOutputStream : OutputStream() {
            @Volatile private var closed = false

            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

            override fun write(b: ByteArray, off: Int, len: Int) {
                if (closed) throw java.io.IOException("stream closed")
                synchronized(writeLock) {
                    controller.sendMessage(CMD_WRTE, remoteId, 0, b.copyOfRange(off, off + len))
                }
            }

            /**
             * Close the write direction—this step **is required**.
             *
             * The default `OutputStream.close()` is a no-op, while the caller (writeFile) uses
             * `process.outputStream.use { ... }` to signal that input is complete. Without sending
             * CLSE here, the remote `cat > /data/local/tmp/ksud` waits forever for EOF, and
             * `process.waitFor()` then blocks indefinitely. To the user, the payload fails to upload
             * after starting root and the flow hangs.
             *
             * ADB channels have no TCP-style half-close semantics. CLSE means "this side will send
             * no more data"; the server ends the shell and replies with CLSE, which wakes waitFor().
             */
            override fun close() {
                if (closed) return
                closed = true
                runCatching { controller.sendMessage(CMD_CLSE, localId, remoteId) }
                controller.unregisterProcess(remoteId)
                markClosed()
            }
        }
    }

    /** Register a channel before the global reader dispatches WRTE. */
    private fun registerProcess(remoteId: Int, process: AdbProcess) {
        synchronized(activeProcesses) { activeProcesses[remoteId] = process }
    }

    /** Remove a channel on destroy / CLSE. */
    private fun unregisterProcess(remoteId: Int) {
        synchronized(activeProcesses) { activeProcesses.remove(remoteId) }
    }
}
