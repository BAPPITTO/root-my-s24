package cn.nanoturtle.rootmys9280.manager.rootmy

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * **Local archive** for run logs.
 *
 * Previously, logs existed only in the ViewModel's memory buffer and disappeared when the app
 * was killed or restarted, leaving users with nothing to reference in feedback (only we could
 * access the server-side links). Now each run's log is saved to disk when the run finishes, and
 * each log receives a **short ID** (the last 8 digits of the millisecond timestamp in RUN-ID,
 * unique for each run):
 *
 * - Users can see the ID on the "Run logs" page and copy it with one tap; they only need to
 *   include the ID when sending feedback.
 * - We can locate the corresponding server log by ID (the server also records RUN-ID).
 * - Keep the most recent [MAX_FILES] entries and automatically remove the oldest.
 */
object RunLogStore {

    private const val DIR = "runlogs"
    private const val MAX_FILES = 30

    data class Entry(
        val code: String,
        val savedAt: Long,
        val outcome: String,
        val file: File,
    ) {
        fun timeLabel(): String =
            SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(savedAt))
    }

    /**
     * RUN-ID has the form `<first 8 chars of installId>-<epoch millis>`. The short ID must be
     * **unique for every run**: previously, taking the first 8 characters made every run from
     * one installation share an ID; now the last 8 digits of the millisecond timestamp are used.
     */
    fun codeOf(runId: String): String =
        runId.filter { it.isLetterOrDigit() }.takeLast(8).lowercase().ifEmpty { "unknown" }

    private fun dir(context: Context): File =
        File(context.filesDir, DIR).apply { mkdirs() }

    /**
     * Save a run log. The file includes a header (ID / full RUN-ID / time / outcome / version)
     * so it remains understandable even if the user shares only the .log file.
     */
    fun save(context: Context, runId: String, logText: String, outcome: String): Entry? =
        runCatching {
            val code = codeOf(runId)
            val now = System.currentTimeMillis()
            // Keep only one file per ID: saving again manually overwrites the previous one.
            val existing = dir(context).listFiles { f -> f.isFile && f.name.endsWith("_$code.log") }
                ?.maxByOrNull { it.lastModified() }
            val file = existing ?: File(dir(context), "${now}_$code.log")
            val header = buildString {
                appendLine("# RootMyS24 Run Log")
                appendLine("# Log ID: $code")
                appendLine("# RUN-ID: $runId")
                appendLine("# Saved at: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(now))}")
                appendLine("# Outcome: $outcome")
                appendLine("# " + "-".repeat(60))
            }
            file.writeText(header + logText)
            prune(context)
            Entry(code, now, outcome, file)
        }.getOrNull()

    fun list(context: Context): List<Entry> =
        runCatching {
            dir(context)
                .listFiles { f -> f.isFile && f.name.endsWith(".log") }
                .orEmpty()
                .sortedByDescending { it.lastModified() }
                .distinctBy { f -> f.name.substringAfterLast('_').removeSuffix(".log") }
                .mapNotNull { f ->
                    val outcome = f.useLines { lines ->
                        lines.firstNotNullOfOrNull { line ->
                            when {
                                line.startsWith("# Outcome: ") -> line.removePrefix("# Outcome: ")
                                line.startsWith("# \u7ed3\u679c: ") -> line.removePrefix("# \u7ed3\u679c: ")
                                else -> null
                            }
                        }
                    } ?: "?"
                    Entry(f.name.substringAfterLast('_').removeSuffix(".log"), f.lastModified(), outcome, f)
                }
        }.getOrDefault(emptyList())

    fun read(context: Context, code: String): String? =
        runCatching {
            dir(context).listFiles { f -> f.isFile && f.name.endsWith("_$code.log") }
                ?.maxByOrNull { it.lastModified() }
                ?.readText()
        }.getOrNull()

    private fun prune(context: Context) {
        val files = dir(context).listFiles { f -> f.isFile && f.name.endsWith(".log") }.orEmpty()
        if (files.size <= MAX_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_FILES)
            .forEach { runCatching { it.delete() } }
    }
}
