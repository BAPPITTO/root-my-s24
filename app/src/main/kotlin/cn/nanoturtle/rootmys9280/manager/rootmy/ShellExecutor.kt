package cn.nanoturtle.rootmys9280.manager.rootmy

import java.io.InputStream

/**
 * Shell-privilege executor abstraction: execute commands with uid 2000 (shell) permissions.
 *
 * Two implementations:
 * - [ShizukuController]: through the Shizuku binder (requires the Shizuku app and ADB-authorized startup).
 * - [AdbWirelessController]: through the wireless-debugging ADB channel (direct authorization
 *   via wireless debugging on Android 11+).
 *
 * The root flow depends only on this interface and does not know which authorization method is used.
 */
interface ShellExecutor {
    /** Whether ready (binder connected / ADB channel established). */
    fun isReady(): Boolean

    /** Start a command with shell permissions and return its process (streaming output). */
    fun exec(cmd: Array<String>, env: Array<String>? = null, dir: String? = null): Process

    /** Execute one command and return combined output (empty string on failure). */
    fun capture(cmd: Array<String>): String

    /** Execute a shell script and return (exit code, output). */
    fun shell(cmd: String): Pair<Int, String>

    /** Write a stream to a remote path (remove any old file, then cat, then chmod). */
    fun writeFile(remotePath: String, mode: String, source: InputStream)
}
