package cn.nanoturtle.rootmys9280.manager.rootmy

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import cn.nanoturtle.rootmys9280.manager.BuildConfig
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Check for and download app updates.
 *
 * Uses the **project's own server** rather than GitHub: GitHub Releases is often inaccessible
 * or very slow in China, and the server already collects run logs, so it is convenient to use it
 * for distribution (`update.php` returns the version manifest; APKs are in `rms24_api/dl/`).
 * GitHub remains as a mirror in the manifest as a fallback if the server is unavailable.
 *
 * ## Two actual bugs fixed in this version (2026-09-27)
 *
 * 1. **A fixed destination filename makes every second download fail**: when
 *    `setDestinationInExternalPublicDir` points to an existing file, DownloadManager ends the
 *    task with `ERROR_FILE_ALREADY_EXISTS`. The caller swallowed the enqueue exception, so the
 *    UI kept showing "Downloading" and users saw no response no matter how many times they tapped.
 *    -> Add a unique suffix to each destination filename.
 * 2. **Completion callback tied to the UI lifecycle**: the `ACTION_DOWNLOAD_COMPLETE` receiver
 *    worked only while that page was composed; leaving Settings meant the callback was missed,
 *    so no install prompt appeared even after a successful download.
 *    -> Persist the download ID and expected SHA-256; on any return to the foreground,
 *    `consumeIfFinished()` checks the actual status and completes the flow.
 *
 * Also added the **SHA-256 verification** already provided in the manifest but never used:
 * verify before installing to detect replacement during download.
 */
object UpdateChecker {

    private const val MANIFEST_URL = "https://blog.nanoturtle.cn/rms24_api/update.php"

    private const val PENDING_PREFS = "update_pending"
    private const val PENDING_ID = "download_id"
    private const val PENDING_SHA = "expected_sha256"

    /** Result of one update check. */
    data class Release(
        val versionName: String,
        val versionCode: Int,
        val size: Long,
        val sha256: String,
        val notes: String,
        val url: String,
        val mirror: String,
        /** Series returned by the server (`all` means it fell back to the full package). */
        val series: String = "",
    )

    /** Download completion result; the caller decides how to notify the user. */
    sealed interface Completion {
        /** Still downloading / no pending completion: nothing to do. */
        object None : Completion

        /** Download completed and verification passed; the installer can be launched
         * ([install] must be called on the main thread). */
        data class Ready(val id: Long, val uri: Uri) : Completion

        /** Download failed. [hint] is a short English marker for the caller to use in localized text. */
        data class Failed(val code: Int, val hint: String) : Completion

        /** Download completed but the SHA-256 did not match—do not install. */
        object ShaMismatch : Completion
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** versionCode of the current installation. */
    fun currentVersionCode(context: Context): Int =
        runCatching {
                val info = context.packageManager.getPackageInfo(context.packageName, 0)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    info.longVersionCode.toInt()
                } else {
                    @Suppress("DEPRECATION") info.versionCode
                }
            }
            .getOrDefault(0)

    /** versionName of the current installation. */
    fun currentVersionName(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull()
            .orEmpty()

    /**
     * Query for the latest version.
     *
     * @return Latest version information; throws on failure, and the caller decides how to notify the user.
     */
    fun fetchLatest(): Release {
        // After splitting packages by series, the server must know which series this build is
        // for; otherwise it returns only the full package (see docs/separate-builds.md).
        // The server falls back to all for an unknown or missing series.
        val series = BuildConfig.SERIES.lowercase()
        val request =
            Request.Builder()
                .url("$MANIFEST_URL?series=$series")
                .header("User-Agent", "RootMyS24-updater")
                .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val body = response.body?.string().orEmpty()
            val json = JSONObject(body)
            if (!json.optBoolean("ok")) error(json.optString("error").ifBlank { "bad_manifest" })
            return Release(
                versionName = json.optString("versionName"),
                versionCode = json.optInt("versionCode"),
                size = json.optLong("size"),
                sha256 = json.optString("sha256"),
                notes = json.optString("notes"),
                url = json.optString("url"),
                mirror = json.optString("mirror"),
                series = json.optString("series"),
            )
        }
    }

    /**
     * Generate a unique destination filename.
     *
     * A fixed filename collides with `ERROR_FILE_ALREADY_EXISTS` on the second download. We do
     * not have permission to delete old files in the public Downloads directory (they were not
     * created by this app), so a new filename is the simplest and most reliable solution.
     */
    private fun uniqueName(fileName: String): String {
        val tag = System.currentTimeMillis().toString(36).takeLast(5)
        return if (fileName.endsWith(".apk", ignoreCase = true)) {
            fileName.dropLast(4) + "-" + tag + ".apk"
        } else {
            "$fileName-$tag"
        }
    }

    /**
     * Ask the system download manager to download the APK and register it as pending completion,
     * to be finalized on the next return to the foreground.
     *
     * Use DownloadManager instead of implementing a download stream: the system handles resume,
     * notification progress, and background transfers. Its content:// URI launches the installer
     * directly after completion, with no storage permission or FileProvider required.
     *
     * @return Download task ID for tracking completion; throws if enqueue fails (the caller must
     * show the failure to the user).
     */
    fun startDownload(context: Context, url: String, fileName: String, sha256: String): Long {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request =
            DownloadManager.Request(Uri.parse(url))
                .setTitle(fileName)
                .setDescription("RootMyS24")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                .setAllowedOverMetered(true)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, uniqueName(fileName))
        val id = manager.enqueue(request)
        context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(PENDING_ID, id)
            .putString(PENDING_SHA, sha256)
            .apply()
        return id
    }

    /** Whether a download is waiting to be finalized (the UI can show "Downloading"). */
    fun hasPending(context: Context): Boolean =
        context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
            .getLong(PENDING_ID, -1L) > 0L

    private fun clearPending(context: Context) {
        context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    /** Convert a DownloadManager failure reason to a short marker for localized text. */
    private fun hintOf(reason: Int): String = when (reason) {
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "file_exists"
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "no_space"
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "storage_missing"
        DownloadManager.ERROR_FILE_ERROR -> "file_error"
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE,
        DownloadManager.ERROR_HTTP_DATA_ERROR -> "http_data"
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "redirect"
        DownloadManager.ERROR_CANNOT_RESUME -> "cannot_resume"
        DownloadManager.ERROR_UNKNOWN -> "unknown"
        else -> when (reason) {
            in 1000..1009 -> "network"
            in 1010..1099 -> "http_$reason"
            else -> "code_$reason"
        }
    }

    /** SHA-256 of the downloaded file (discarded after reading). */
    private fun sha256Of(context: Context, uri: Uri): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        } ?: return null
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    /**
     * Finalize the previous download: check its actual status (without relying on broadcasts),
     * verify SHA-256 if needed, and return an install Intent.
     *
     * **Must be called while the app is in the foreground** (it launches the installer Activity).
     * The caller can display the result; if installation is needed, this function has already
     * launched the installer.
     *
     * This function performs only I/O (query + read file to calculate SHA-256); **do not call it
     * on the main thread**. After receiving [Completion.Ready], return to the main thread and
     * call [install].
     */
    fun consumeIfFinished(context: Context): Completion {
        val prefs = context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
        val id = prefs.getLong(PENDING_ID, -1L)
        if (id <= 0L) return Completion.None

        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        // Kotlin does not allow definite assignment to a val inside a lambda, so use var with a default value.
        var status = -1
        var reason = 0
        var found = false
        runCatching {
                manager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
                    if (cursor != null && cursor.moveToFirst()) {
                        status = cursor.getInt(
                            cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                        )
                        reason = cursor.getInt(
                            cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)
                        )
                        found = true
                    }
                }
            }
            .getOrElse { return Completion.None }
        if (!found) return Completion.None

        return when (status) {
            DownloadManager.STATUS_SUCCESSFUL -> {
                val expect = prefs.getString(PENDING_SHA, "").orEmpty()
                val uri = manager.getUriForDownloadedFile(id)
                if (uri == null) {
                    clearPending(context)
                    return Completion.Failed(-1, "no_uri")
                }
                if (expect.isNotBlank()) {
                    val actual = sha256Of(context, uri)
                    if (actual == null || !actual.equals(expect, ignoreCase = true)) {
                        clearPending(context)
                        // Verify before installing; never install on mismatch (the file may have
                        // been replaced or the download truncated).
                        runCatching { manager.remove(id) }
                        return Completion.ShaMismatch
                    }
                }
                clearPending(context)
                Completion.Ready(id, uri)
            }

            DownloadManager.STATUS_FAILED -> {
                clearPending(context)
                runCatching { manager.remove(id) }
                Completion.Failed(reason, hintOf(reason))
            }

            else -> Completion.None // Queued / downloading.
        }
    }

    /** Call on the main thread to launch the system installer. */
    fun install(context: Context, downloadId: Long): Boolean {
        val intent = installIntent(context, downloadId) ?: return false
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    /** Abandon the current pending download (e.g. if the user taps "Cancel"). */
    fun cancelPending(context: Context) {
        val prefs = context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
        val id = prefs.getLong(PENDING_ID, -1L)
        if (id > 0L) {
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            runCatching { manager.remove(id) }
        }
        clearPending(context)
    }

    /**
     * Installer Intent for the completed download.
     *
     * @return null if the downloaded file is unavailable.
     */
    fun installIntent(context: Context, downloadId: Long): Intent? {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val uri = manager.getUriForDownloadedFile(downloadId) ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
