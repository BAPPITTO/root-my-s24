package cn.nanoturtle.rootmys9280.manager.rootmy.dirtyfrag

import java.io.File

/**
 * Device self-check for the DirtyFrag engine (alpha1).
 *
 * Design principle: **read-only probes; change nothing**. If any check fails, abort rather
 * than risk a partial patch leaving the system in an inconsistent state (page cache/read-only
 * partitions may already have been modified).
 *
 * Uses only Java file APIs. All paths below are readable by a regular app, so the self-check
 * itself **requires neither Shizuku nor root** (a key advantage of DirtyFrag over GhostLock:
 * the entire chain runs with app permissions).
 *
 * Note: checking SELinux labels (vendor_file / crash_dump_exec) requires `ls -Z`, a shell
 * capability, so this class does not check them. The engine can add this check in alpha2
 * using the existing shell channel.
 */
object DfDeviceCheck {

    /** Result of one probe. */
    data class Item(val name: String, val ok: Boolean, val detail: String)

    /** Overall report. */
    data class Report(
        val items: List<Item>,
        val device: String,
        val kernel: String,
    ) {
        val allOk: Boolean get() = items.isNotEmpty() && items.all { it.ok }

        /** Render as text suitable for the run log. */
        fun render(): String = buildString {
            append("DirtyFrag self-check: ").append(if (allOk) "All checks passed ✓" else "Some checks failed ✗")
            append(" (").append(device)
            if (kernel.isNotEmpty()) append(" / ").append(kernel)
            append(")\n")
            for (it in items) {
                append("  ").append(if (it.ok) "✓ " else "✗ ").append(it.name)
                append(" — ").append(it.detail).append('\n')
            }
        }
    }

    /** Required paths -> purpose. This order is also the report order. */
    private val TARGETS = listOf(
        "/vendor/lib64/libstagefrighthw.so" to "KO staging point (vendor_file label, accessible to modprobe)",
        "/apex/com.android.runtime/bin/crash_dump64" to "page-read trampoline (callable by an unprivileged app)",
        "/system/lib64/libc.so" to "libc hook (__libc_init)",
        "/system/lib64/libc++.so" to "libc++ hook (ostream sentry)",
        "/vendor/bin/modprobe" to "KO loading entry point (vendor_modprobe domain)",
        "/system/bin/logcat" to "bind-mount target for DEFEX bypass",
    )

    /**
     * Collect the self-check report.
     *
     * @param deviceModel Device model (provided by the caller from Build.MODEL)
     * @param kernel      Kernel release (provided by the caller from System.getProperty("os.version"))
     */
    fun collect(deviceModel: String, kernel: String): Report {
        val items = TARGETS.map { (path, why) ->
            val f = File(path)
            val exists = runCatching { f.exists() }.getOrDefault(false)
            val detail = if (!exists) {
                "Missing — $why"
            } else {
                // File.length()/canonicalPath follow symlinks, which identifies trampolines
                // such as libc.so -> APEX and modprobe -> toolbox.
                val len = runCatching { f.length() }.getOrDefault(0L)
                val real = runCatching { f.canonicalPath }.getOrNull()
                val body = if (real != null && real != path) "$len B → $real" else "$len B"
                "$body — $why"
            }
            Item(path, exists, detail)
        }
        return Report(items, deviceModel, kernel)
    }
}
