package cn.nanoturtle.rootmys9280.manager.rootmy

import android.content.Context
import android.os.Process
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shizuku UserService: run the CVE-2026-98260 (posix-cpu-timers UAF) chain in a shell process.
 *
 * Unlike the previous approach, which launched the process from the app via shellExecutor.exec()
 * (and matching the original SamTimer), the UserService is a **persistent process** and the
 * exploit is its child. Backgrounding the app or opening the manager will not kill it, so the
 * parked libtimer survives session reclamation (which would otherwise release kernel pages
 * prematurely and cause a later hang/reboot).
 *
 * Flow (based on fork v1.3's RootService):
 *  1. Stage libtimer / uhexec / umh_action.sh / ksud(32601) in /data/local/tmp.
 *  2. Increase the tracefs buffer.
 *  3. Run libtimer umhpipe: timer UAF -> pipe I/O -> forge workqueue -> UMH -> uhexec
 *     -> bind-mount KDP-patched ksud -> late-load (KSU starts itself at this step).
 *  4. After success, keep the exploit parked (it holds pages and must not be force-killed);
 *     rebooting is the only cleanup method.
 */
class SamTimerUserService(private val context: Context) : IRootService.Stub() {

    private val running = AtomicBoolean(false)

    /** ksud version used for late-load: 3.3.0 (32601, multi-KMI, restarts the manager) /
     * 3.2.5 (original, most reliable behavior). */
    @Volatile private var ksudAssetName: String = ASSET_KSUD_32601

    /** Issue #35: the 98260 path must also support disabling KSU modules; the action script
     * runs this in the root context. */
    @Volatile private var disableModules: Boolean = false
    @Volatile private var hideSuCompat: Boolean = false
    @Volatile private var uiCallback: IRootCallback? = null

    /** Device build ID; prefer its dedicated payload under samtimer/targets/<tag>/ when available
     * (per issue #40). */
    @Volatile private var targetTag: String = ""

    companion object {
        private const val WORK_DIR = "/data/local/tmp/w"
        private const val KSUD_STAGE_PATH = "/data/local/tmp/.ksud-stage"
        private const val TRACE_BUF = "/sys/kernel/tracing/buffer_size_kb"
        private const val WAIT_SEC = 300L

        private const val ASSET_PREFIX = "samtimer/"
        private const val ASSET_LIBTIMER = ASSET_PREFIX + "libtimer"
        private const val ASSET_UHEXEC = ASSET_PREFIX + "uhexec"
        private const val ASSET_ACTION = ASSET_PREFIX + "umh_action.sh"           // 3.2.5: --ephemeral
        private const val ASSET_ACTION_STOCK = ASSET_PREFIX + "umh_action-stock.sh" // 3.3.0: stock late-load
        private const val ASSET_KSUD_32601 = ASSET_PREFIX + "ksud-32601"
        private const val ASSET_KSUD_32525 = ASSET_PREFIX + "ksud-32525"
    }

    override fun isReady(): Boolean {
        val uid = Process.myUid()
        return uid == 2000 || uid == 0
    }

    override fun isRooted(): Boolean = moduleLive()

    override fun destroy() {}

    override fun setKsudAsset(name: String) {
        // Allow 3.2.5 / 3.3.0 / 3.3.1 KDP; future drivers can be added as long as their names
        // still start with ksud-.
        val base = name.substringAfterLast('/')
        if (base.startsWith("ksud-")) {
            ksudAssetName = name
        }
    }

    private fun moduleLive(): Boolean = try {
        File("/proc/modules").useLines { lines ->
            lines.any { it.startsWith("kernelsu ") }
        }
    } catch (_: Exception) {
        false
    }

    override fun setTargetTag(tag: String) {
        targetTag = tag.trim().uppercase()
    }

    override fun setDisableModules(disable: Boolean) {
        disableModules = disable
    }

    override fun setHideSuCompat(hide: Boolean) {
        hideSuCompat = hide
    }

    /**
     * Soft reboot (load modules): call patched `ksud soft-reboot` to rerun module staging and
     * restart zygote, rather than the kernel's official stop/start path (which performs a full
     * reboot on KDP).
     */
    override fun softReboot() {
        Thread({
            val cb = uiCallback
            fun say(msg: String) {
                cb?.let { runCatching { it.onLog(msg) } }
            }
            say("◆ Soft reboot (ksud soft-reboot): rerunning module stage + restarting zygote...")
            val ok = runCatching {
                val p = ProcessBuilder("/system/bin/sh", "-c", "su -c '/data/adb/ksud soft-reboot'")
                    .redirectErrorStream(true)
                    .start()
                p.inputStream.bufferedReader().forEachLine { line -> say("  $line") }
                p.waitFor() == 0
            }.getOrDefault(false)
            say(if (ok) "✔ Soft-reboot command returned (the framework will restart briefly)" else "✗ Soft-reboot command failed (see output above)")
        }, "rms24-softreboot").start()
    }

    override fun runExploit(callback: IRootCallback?) {
        if (callback == null) return
        uiCallback = callback
        if (!running.compareAndSet(false, true)) {
            callback.onLog("error: another run is already in progress")
            callback.onComplete(1, false)
            return
        }
        Thread({
            var rc = 1
            var ok = false
            try {
                rc = runChain(callback)
                ok = rc == 0
            } catch (e: Exception) {
                runCatching { callback.onLog("error: ${e.message}") }
            } finally {
                runCatching { callback.onComplete(rc, ok) }
                running.set(false)
            }
        }, "samtimer-runner").start()
    }

    private fun log(callback: IRootCallback, line: String) {
        // Persist the log before invoking the callback: if the kernel crashes/reboots during
        // late-load, the app cannot upload it. /data/local/tmp/w/service.log is the only
        // diagnostic evidence available after reboot (/data/local/tmp is not cleared).
        runCatching {
            java.io.File(WORK_DIR, "service.log").appendText(line + "\n")
        }
        runCatching { callback.onLog(line) }
    }

    /**
     * Open an asset: prefer samtimer/targets/<TAG>/<basename> (payload specific to the build ID),
     * falling back to samtimer/<basename> if it does not exist. See issue #40 for the target
     * directory structure for 98260.
     */
    private fun openAsset(name: String): java.io.InputStream {
        val base = name.substringAfterLast('/')
        val tag = targetTag
        if (tag.isNotEmpty() && (base == "libtimer" || base == "uhexec" || base == "ksud" || base.startsWith("ksud-"))) {
            val override = "samtimer/targets/$tag/$base"
            try {
                return context.assets.open(override)
            } catch (_: java.io.FileNotFoundException) {
                // fall through to shared asset
            }
        }
        return context.assets.open(name)
    }

    private fun stageAsset(name: String, dest: File): Boolean = try {
        dest.parentFile?.mkdirs()
        if (dest.exists()) dest.delete()
        openAsset(name).use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        }
        dest.setReadable(true, false)
        dest.setExecutable(true, false)
        true
    } catch (_: Exception) {
        false
    }

    private fun runChain(callback: IRootCallback): Int {
        val uid = Process.myUid()
        if (uid != 2000 && uid != 0) {
            log(callback, "error: not running as shell/root (uid=$uid)")
            return 1
        }
        log(callback, "shell context ok (uid=$uid)")

        if (moduleLive()) {
            log(callback, "KernelSU module already live")
            return 0
        }

        val workDir = File(WORK_DIR)
        if (!(workDir.isDirectory || workDir.mkdirs())) {
            log(callback, "error: cannot create $WORK_DIR")
            return 1
        }
        val timerBin = File(workDir, "libtimer")
        val uhexec = File(workDir, "uhexec")
        val action = File(workDir, "umh_action.sh")
        val ksud = File("/data/local/tmp/ksud-s25u-kdp")
        val stage = File(KSUD_STAGE_PATH)

        // Stock ksud 3.3.0 does not recognize --ephemeral (it may treat it as an unknown
        // argument or run the full flow), so select the action script by driver:
        // 3.2.5 uses the ephemeral version; 3.3.0 uses the original.
        val actionAsset =
            // 3.2.5 uses --ephemeral; 3.3.x (including 3.3.1 KDP) uses stock and runs module staging.
            if (ksudAssetName.endsWith("32525")) ASSET_ACTION else ASSET_ACTION_STOCK
        if (!stageAsset(ASSET_LIBTIMER, timerBin) ||
            !stageAsset(ASSET_UHEXEC, uhexec) ||
            !stageAsset(actionAsset, action) ||
            !stageAsset(ksudAssetName, ksud) ||
            !stageAsset(ksudAssetName, stage)
        ) {
            log(callback, "error: failed to stage embedded files")
            return 1
        }
        log(callback, "staged libtimer=${timerBin.length()} uhexec=${uhexec.length()} action=${action.length()} ksud=${ksud.length()}")
        log(callback, "staged $KSUD_STAGE_PATH")

        try {
            File(TRACE_BUF).writeText("65536\n")
            log(callback, "trace buffer set to 65536kB")
        } catch (e: Exception) {
            log(callback, "warn: trace buffer write failed (${e.message})")
        }

        // Pass the "disable modules" intent to the action script in the root context; it can
        // read and write /data/adb.
        runCatching {
            if (disableModules) {
                java.io.File(WORK_DIR, "disable-modules").writeText("1")
            } else {
                java.io.File(WORK_DIR, "disable-modules").delete()
            }
        }
        log(callback, if (disableModules) "disable-modules: on (action script writes a disable marker for each module)" else "disable-modules: off")

        // Hide the environment: turn off su_compat after completion, removing /system/bin/su as a detection surface.
        runCatching {
            if (hideSuCompat) {
                java.io.File(WORK_DIR, "hide-su-compat").writeText("1")
            } else {
                java.io.File(WORK_DIR, "hide-su-compat").delete()
            }
        }
        log(callback, if (hideSuCompat) "hide-su-compat: on (ksud feature set su_compat 0 after late-load)" else "hide-su-compat: off")

        log(callback, "starting exploit (umhpipe, detached)...")
        // Important: do not launch the child directly with ProcessBuilder. libtimer would then
        // be a child of the UserService, which is itself under Shizuku/adbd (an init service).
        // A soft reboot (stop/start) would kill the entire process chain, release the parked
        // pages, and cause a hard reboot.
        //
        // Use setsid and exit the shell so libtimer is reparented to init(1): init leaves it alone,
        // and a soft reboot (zygote/adbd restart) does not affect it. Testing confirmed that this
        // is how the parked process survives some runs.
        // Logs go to run.log and are tailed by the UserService; the exploit survives even if the
        // UserService exits.
        val logFile = File(workDir, "run.log")
        runCatching { logFile.delete() }
        val launcher = ProcessBuilder(
            "/system/bin/sh",
            "-c",
            "cd ${workDir.absolutePath} && setsid ./libtimer umhpipe > run.log 2>&1 < /dev/null & echo started",
        ).redirectErrorStream(true).start()
        runCatching { launcher.waitFor() }
        log(callback, "exploit detached (reparented to init)")

        val deadline = System.currentTimeMillis() + WAIT_SEC * 1000
        var tailed = 0L
        while (System.currentTimeMillis() < deadline) {
            // Incrementally tail run.log to forward libtimer output to the app (the exploit
            // remains unaffected if the UserService itself exits).
            runCatching {
                if (logFile.isFile) {
                    val len = logFile.length()
                    if (len > tailed) {
                        java.io.RandomAccessFile(logFile, "r").use { rf ->
                            rf.seek(tailed)
                            val buf = ByteArray((len - tailed).toInt().coerceAtMost(64 * 1024))
                            val n = rf.read(buf)
                            if (n > 0) {
                                tailed += n
                                buf.copyOf(n).toString(Charsets.UTF_8)
                                    .lineSequence().filter { it.isNotBlank() }
                                    .forEach { log(callback, it) }
                            }
                        }
                    }
                }
            }
            if (moduleLive()) {
                log(callback, "KERNELSU_LIVE")
                log(callback, "success; exploit left parked (do not force-stop)")
                return 0
            }
            Thread.sleep(1000)
        }

        // Do not kill the exploit: it may hold forged pages and a zombie chain; killing it could
        // panic the kernel. Rebooting is the only cleanup method.
        log(callback, "error: KernelSU did not appear within ${WAIT_SEC}s (exploit left parked)")
        return 4
    }
}
