package cn.nanoturtle.rootmys9280.manager.rootmy

import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Shizuku controller: execute commands with shell permissions through Shizuku.
 * Prerequisite: Shizuku is installed and running on the device (authorized through wireless or wired ADB).
 */
object ShizukuController : ShellExecutor {
    private const val PERMISSION_REQUEST_CODE = 0x5352

    fun isRunning(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    suspend fun pingUntilRunning(timeoutMillis: Long = 5_000): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (SystemClock.elapsedRealtime() < deadline) {
            if (isRunning()) return true
            delay(100)
        }
        return isRunning()
    }

    fun isGranted(): Boolean = try {
        isRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    suspend fun requestPermission(): Boolean {
        if (isGranted()) return true
        if (!isRunning()) return false
        return suspendCancellableCoroutine { continuation ->
            lateinit var listener: Shizuku.OnRequestPermissionResultListener
            listener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
                if (requestCode == PERMISSION_REQUEST_CODE) {
                    Shizuku.removeRequestPermissionResultListener(listener)
                    continuation.resume(grantResult == PackageManager.PERMISSION_GRANTED)
                }
            }
            Shizuku.addRequestPermissionResultListener(listener)
            continuation.invokeOnCancellation {
                Shizuku.removeRequestPermissionResultListener(listener)
            }
            try {
                Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
            } catch (error: Throwable) {
                Shizuku.removeRequestPermissionResultListener(listener)
                continuation.resumeWithException(error)
            }
        }
    }

    // ---- ShellExecutor ----

    override fun isReady(): Boolean = isGranted()

    /** Execute a command with shell permissions and return the process. */
    override fun exec(cmd: Array<String>, env: Array<String>?, dir: String?): Process {
        val binder = Shizuku.getBinder()
            ?: throw IllegalStateException("Shizuku binder unavailable")
        return RemoteProcess(IShizukuService.Stub.asInterface(binder).newProcess(cmd, env, dir))
    }

    /** Execute one command and return combined output (empty string on failure). */
    override fun capture(cmd: Array<String>): String {
        val process = exec(cmd)
        return try {
            val out = readAllStreams(process)
            if (process.waitFor() == 0) out else ""
        } finally {
            if (process.isAlive) process.destroy()
        }
    }

    /** Execute a shell script and return (exit code, output). */
    override fun shell(cmd: String): Pair<Int, String> {
        val process = exec(arrayOf("/system/bin/sh", "-c", cmd))
        return try {
            val out = readAllStreams(process)
            process.waitFor() to out
        } finally {
            if (process.isAlive) process.destroy()
        }
    }

    /**
     * Read stdout and stderr concurrently to avoid a deadlock on either stream:
     * if a command fills the stderr pipe buffer (64 KB) before writing to stdout, sequential
     * reads block forever at stdout's readText() (stderr is not consumed, so the process never exits).
     * Reading both streams on separate threads avoids this entirely.
     */
    private fun readAllStreams(process: Process): String {
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        val t1 = Thread {
            try {
                process.inputStream.bufferedReader().use { stdout.append(it.readText()) }
            } catch (_: Throwable) {
            }
        }
        val t2 = Thread {
            try {
                process.errorStream.bufferedReader().use { stderr.append(it.readText()) }
            } catch (_: Throwable) {
            }
        }
        t1.start()
        t2.start()
        try {
            t1.join()
            t2.join()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return stdout.toString() + stderr.toString()
    }

    override fun writeFile(remotePath: String, mode: String, source: InputStream) {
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
            // Capture stderr for diagnostics.
            val errorReader = process.errorStream.bufferedReader()
            Thread {
                errorReader.forEachLine { err.append(it).append('\n') }
            }.start()
            process.waitFor()
        } finally {
            if (process.isAlive) process.destroy()
        }
        check(exitCode == 0) {
            "Failed to stage $remotePath (exit $exitCode)${if (err.isNotBlank()) ": ${err}" else ""}" +
                stagingDiagnostics(remotePath)
        }
    }

    /**
     * Capture diagnostic evidence when staging fails.
     *
     * In a reported failure, the process stalled at "[2/5] Push" and the only log was
     * `sh: can't create ...: Permission denied`. It was impossible to tell whether the directory
     * was unwritable or the existing file had the wrong owner/label (in the latter case,
     * `rm -f` failed silently because rm's stderr was redirected to /dev/null).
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

    private class RemoteProcess(private val remote: IRemoteProcess) : Process() {
        private val input by lazy { ParcelFileDescriptor.AutoCloseInputStream(remote.getInputStream()) }
        private val output by lazy { ParcelFileDescriptor.AutoCloseOutputStream(remote.getOutputStream()) }
        private val error by lazy { ParcelFileDescriptor.AutoCloseInputStream(remote.getErrorStream()) }

        override fun getInputStream(): InputStream = input
        override fun getOutputStream(): OutputStream = output
        override fun getErrorStream(): InputStream = error
        override fun waitFor(): Int = remote.waitFor()
        override fun exitValue(): Int = remote.exitValue()

        override fun destroy() {
            runCatching { remote.destroy() }
        }

        override fun destroyForcibly(): Process {
            destroy()
            return this
        }

        override fun isAlive(): Boolean = remote.alive()
    }
}
