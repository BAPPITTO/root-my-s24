package cn.nanoturtle.rootmys9280.manager.rootmy

import android.content.Context
import java.util.concurrent.TimeUnit
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Forum entry point (web version).
 *
 * ## Design: no secrets are stored on the client
 *
 * The app is open source, so **the password must not be included in the APK** (nor should
 * any offline-verifiable material, which would give attackers something to brute-force).
 * The client does only three things:
 *
 *  1. Store the password entered by the user locally (in the app's private directory, on their device only).
 *  2. Exchange the password with the server for a **short-lived ticket** (HMAC signature + expiration).
 *  3. Open the web forum using a ticket-bearing URL (through the existing WebScreen).
 *
 * Thus, the password stays on the server and can be changed at any time, invalidating the old
 * password immediately; the client cannot forge a ticket.
 */
object Forum {

    private const val GATE = "https://blog.nanoturtle.cn/rms24_api/forum_gate.php"
    private const val PREFS = "forum"
    private const val KEY_TOKEN = "token"

    /** Map server error codes to user-facing text. Unknown codes are passed through for diagnosis. */
    fun describe(code: String): String = when (code.trim()) {
        "bad_token" -> "Incorrect password"
        "rate_limited" -> "Too many attempts. Please try again later."
        "no_secret" -> "The forum password has not been configured on the server."
        "no_ticket", "bad_ticket" -> "Invalid ticket. Please enter the password again."
        "expired" -> "Ticket expired. Please enter the password again."
        else -> code
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun savedToken(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TOKEN, "")
            .orEmpty()

    fun saveToken(context: Context, token: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TOKEN, token.trim())
            .apply()
    }

    fun clearToken(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_TOKEN).apply()
    }

    /**
     * Exchange the password for a ticket URL. Throws on failure; the message can be
     * interpreted by [describe].
     *
     * @param installId Installation identifier, used only for server-side rate limiting and auditing
     */
    fun requestTicket(context: Context, token: String, installId: String): String {
        val body =
            FormBody.Builder()
                .add("token", token.trim())
                .add("install", installId)
                .build()
        val request =
            Request.Builder()
                .url(GATE)
                .post(body)
                .header("User-Agent", "RootMyS24-forum")
                .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
                ?: error("HTTP ${response.code}")
            if (!json.optBoolean("ok")) {
                error(json.optString("error").ifBlank { "HTTP ${response.code}" })
            }
            return json.optString("url").ifBlank { error("bad_response") }
        }
    }
}
