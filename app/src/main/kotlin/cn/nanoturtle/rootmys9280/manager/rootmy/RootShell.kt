package cn.nanoturtle.rootmys9280.manager.rootmy

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Invoke the root executor directly from the app process (ported from RootExec GUI's Shell;
 * see the original rootexec-gui project).
 *
 * Channel priority:
 *  1. /system/bin/su, /system/xbin/su — KernelSU / Magisk sucompat.
 *     This app must already be granted root access in the KSU/Magisk manager, or the call
 *     fails (or prompts for authorization).
 *  2. Helper for temporary root on port 43499 (passes commands with -c). This path stops
 *     working after KSU late-load: /data/adb is protected, and the helper delegates to KSU's
 *     su while the ksud daemon is unavailable, resulting in "su: connect daemon".
 *
 * Unlike ShellExecutor (Shizuku / wireless ADB, uid 2000 shell), this runs in the root domain,
 * so operations such as setenforce or writing /sys/fs/selinux/enforce actually take effect.
 */
object RootShell {
    private val SU_CANDIDATES = listOf("/system/bin/su", "/system/xbin/su")

    /** Currently available su path (/system/bin/su injected by KernelSU sucompat is visible to authorized apps). */
    fun suPath(): String? = SU_CANDIDATES.firstOrNull { File(it).exists() }

    /** Execute a root command and return (exit code, combined output); force-kill and return -1
     * if it exceeds timeoutSec. */
    fun run(command: String, fallbackHelper: String? = null, timeoutSec: Long = 8): Pair<Int, String> {
        val attempts = mutableListOf<List<String>>()
        suPath()?.let { attempts.add(listOf(it, "-c", command)) }
        if (fallbackHelper != null && File(fallbackHelper).exists()) {
            attempts.add(listOf(fallbackHelper, "-c", command))
        }
        if (attempts.isEmpty()) return -1 to "No root method is available (su and helper are both missing)"

        var last = -1 to "Command failed"
        for (argv in attempts) {
            try {
                val p = ProcessBuilder(argv).redirectErrorStream(true).start()
                val out = StringBuilder()
                val reader = Thread {
                    try {
                        p.inputStream.bufferedReader().useLines { seq ->
                            for (line in seq) {
                                if (out.length < 32768) out.append(line).append("\n")
                            }
                        }
                    } catch (_: Throwable) {}
                }
                reader.start()
                val finished = p.waitFor(timeoutSec, TimeUnit.SECONDS)
                if (!finished) {
                    p.destroyForcibly()
                    reader.join(500)
                    return -1 to "Timed out after " + timeoutSec + "s"
                }
                reader.join(500)
                val code = p.exitValue()
                last = code to out.toString().trim()
                if (code == 0) return last
            } catch (t: Throwable) {
                last = -1 to (t.message ?: t.toString())
            }
        }
        return last
    }

    /** Toggle SELinux: permissive=true -> setenforce 0; false -> setenforce 1. */
    fun setSelinux(permissive: Boolean, fallbackHelper: String? = null): Pair<Int, String> =
        run("setenforce " + (if (permissive) 0 else 1) + "; getenforce", fallbackHelper)
}
