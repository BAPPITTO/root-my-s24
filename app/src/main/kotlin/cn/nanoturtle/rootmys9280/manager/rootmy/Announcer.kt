package cn.nanoturtle.rootmys9280.manager.rootmy

import android.content.Context
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Server announcements.
 *
 * Data comes from `rms24_api/announce.php` (the server-side `announcements.json` is edited
 * manually, allowing text and availability to change without an app release). Two design
 * constraints apply:
 *
 * 1. **The server can only suggest; execution stays on the client**: `link` values in
 *    announcements are restricted to http/https; `action` must match the [Action] allowlist,
 *    and unknown actions are never executed. Never execute arbitrary instructions from the
 *    server—if the announcement endpoint is compromised, that would give an attacker a
 *    redirection/triggering foothold.
 * 2. **Fetch failures must not affect core flows**: network errors, invalid JSON, or server
 *    downtime are all treated as "no announcements"; the home screen remains available.
 *
 * Dismissed announcements are recorded by ID in local preferences. A new ID from the server
 * makes an announcement appear again, so to show it again just change its ID (or control its
 * validity period with from/until).
 */
object Announcer {

    private const val TAG = "Announcer"
    private const val ENDPOINT = "https://blog.nanoturtle.cn/rms24_api/announce.php"
    private const val PREFS = "announcer"
    private const val KEY_DISMISSED = "dismissed_ids"

    /** In-app actions supported by the client (allowlist). */
    enum class Action {
        DISMISS,
        OPEN_ABOUT,
        NONE;

        companion object {
            /** Unknown actions return [NONE]; doing nothing is safer than triggering the wrong action. */
            fun of(raw: String): Action = when (raw.trim().lowercase()) {
                "dismiss" -> DISMISS
                "open_about" -> OPEN_ABOUT
                else -> NONE
            }
        }
    }

    /** Announcement color/severity level; unknown server values are treated as INFO. */
    enum class Level {
        INFO, WARN, CRITICAL, UPDATE;

        companion object {
            fun of(raw: String): Level = when (raw.trim().lowercase()) {
                "warn", "warning" -> WARN
                "critical", "error" -> CRITICAL
                "update" -> UPDATE
                else -> INFO
            }
        }
    }

    data class Item(
        val id: String,
        val level: Level,
        val title: String,
        val body: String,
        val link: String?,
        val linkText: String,
        val action: Action,
        val actionText: String,
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /** Allow only http/https; discard all other schemes (intent:, file:, market:, etc.). */
    private fun safeLink(raw: String): String? {
        val t = raw.trim()
        return t.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }
    }

    /** Fetch the announcement list. Throws on failure; [visible] handles it. */
    private fun fetch(): List<Item> {
        val request =
            Request.Builder()
                .url(ENDPOINT)
                .header("User-Agent", "RootMyS24-announcer")
                .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val json = JSONObject(response.body?.string().orEmpty())
            if (!json.optBoolean("ok")) error("bad_response")
            val array = json.optJSONArray("items") ?: return emptyList()
            val out = ArrayList<Item>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val title = o.optString("title").trim()
                if (id.isEmpty() || title.isEmpty()) continue
                out += Item(
                    id = id,
                    level = Level.of(o.optString("level")),
                    title = title,
                    body = o.optString("body"),
                    link = safeLink(o.optString("link")),
                    linkText = o.optString("linkText").ifBlank { "View details" },
                    action = Action.of(o.optString("action")),
                    actionText = o.optString("actionText").ifBlank { "Got it" },
                )
            }
            return out
        }
    }

    /** Record dismissed announcement IDs locally. */
    fun dismissedIds(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DISMISSED, "")
            .orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    /** Dismiss an announcement locally; it reappears if the server gives it a new ID. */
    fun dismiss(context: Context, id: String) {
        val now = dismissedIds(context) + id
        // Keep only the 50 most recent entries to prevent unbounded preference growth.
        val kept = now.toList().takeLast(50).joinToString(",")
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DISMISSED, kept)
            .apply()
    }

    /**
     * Fetch announcements and filter out those dismissed locally.
     *
     * Swallow all exceptions and return an empty list: announcements are supplemental and must
     * never affect the home screen. Call this from an IO thread.
     */
    /**
     * Two views of one fetched result.
     *
     * These must remain separate: the home screen shows only undismissed entries, but **the
     * entry point itself must depend on whether the server has any announcements**. Otherwise,
     * after dismissing them all, "View all" also disappears and the announcements cannot be
     * found again (observed on 2026-09-27: fetched=3 dismissed=3 -> the entire home section was blank).
     */
    data class Feed(val all: List<Item>, val fresh: List<Item>)

    fun feed(context: Context): Feed = runCatching {
        val dismissed = dismissedIds(context)
        val all = fetch()
        android.util.Log.i(TAG, "fetched=${all.size} dismissed=${dismissed.size}")
        Feed(all = all, fresh = all.filterNot { it.id in dismissed })
    }.getOrElse {
        android.util.Log.w(TAG, "fetch failed: ${it}")
        Feed(emptyList(), emptyList())
    }

    /** Backward-compatible accessor: only the undismissed entries. */
    fun visible(context: Context): List<Item> = feed(context).fresh

    /** Clear local dismissal records so all announcements reappear ("Restore all" on the list page). */
    fun clearDismissed(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
