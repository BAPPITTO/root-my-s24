package cn.nanoturtle.rootmys9280.manager.rootmy

import android.content.Context
import android.os.Build
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Run-log reporting: POST one Root run's log and device/firmware metadata to the self-hosted collection service.
 *
 * Designed in two layers so the collection endpoint can be changed without modifying code:
 * - [DEFAULT_ENDPOINT] is the default address compiled into the package (empty means unconfigured;
 *   upload is skipped with a prompt).
 * - It can be overridden at runtime with [setEndpoint] (stored in SharedPreferences), making
 *   self-hosting/migration easier.
 *
 * [LogSharing] determines when to upload: ALWAYS uploads automatically, MANUAL requires the
 * caller to ask the user first, and NEVER does not upload.
 * This class does not read preferences or request confirmation; it only sends given content to
 * a given address. The caller handles the decision, preventing reporting logic from being split
 * across multiple places.
 */
object LogUploader {

    /** Fork builds do not send runtime logs or feedback unless a maintainer configures an endpoint. */
    const val DEFAULT_ENDPOINT = ""

    private const val LEGACY_UPSTREAM_ENDPOINT = "https://blog.nanoturtle.cn/rms24_api/api.php"

    /**
     * Collection-service token. It is compiled into the APK and can be retrieved by decompiling
     * it, so it only deters scanners and accidental requests. The real defenses are server-side:
     * rate limiting and abnormal-behavior logging (see the abuse_events table).
     */
    private const val TOKEN = "Rms24Up_7Kq2Xm9Vw4Nz8Bd5Ht3Lp6"

    private const val PREFS = "settings"
    private const val KEY_ENDPOINT = "log_upload_endpoint"
    private const val KEY_INSTALL_ID = "install_id"

    /**
     * Local identifier: a random UUID generated on first use and kept stable thereafter.
     *
     * Use a random UUID instead of hardware identifiers such as ANDROID_ID or the serial number:
     * logs can still be grouped and rate-limited per device without including hardware data
     * that can be correlated across apps.
     */
    fun installId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_INSTALL_ID, null)?.let { return it }
        val generated = java.util.UUID.randomUUID().toString()
        prefs.edit().putString(KEY_INSTALL_ID, generated).apply()
        return generated
    }

    /** A run log is usually tens of KB, so 10 seconds is enough; do not retry on failure to
     * avoid delaying the UI on a weak network. */
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val JSON = "application/json; charset=utf-8".toMediaType()

    fun endpoint(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val configured = prefs.getString(KEY_ENDPOINT, null) ?: return DEFAULT_ENDPOINT
        val normalized = configured.trim()
        if (normalized == LEGACY_UPSTREAM_ENDPOINT) {
            prefs.edit().putString(KEY_ENDPOINT, "").apply()
            return ""
        }
        return normalized
    }

    fun setEndpoint(context: Context, url: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ENDPOINT, url.trim())
            .apply()
    }

    fun isConfigured(context: Context): Boolean = endpoint(context).isNotBlank()

    /**
     * Upload one run's log.
     *
     * @param log Complete log text (including version information in the header, so the collection
     * service can archive it directly).
     * @param buildTag Device/firmware identifier, e.g. `S9280ZCS6DZF2`, used for per-firmware analysis.
     * @param outcome Brief outcome (success/failure stage), allowing the collection service to filter it.
     * @return null on success; on failure, a reason that can be shown directly to the user.
     */
    suspend fun upload(
        context: Context,
        log: String,
        buildTag: String,
        outcome: String,
        source: String = "auto",
    ): String? {
        val url = endpoint(context)
        if (url.isBlank()) return "not-configured"

        val payload =
            basePayload(context)
                .put("buildTag", buildTag)
                .put("outcome", outcome)
                .put("source", source)
                .put("log", log)
                .toString()

        return post(url, payload)
    }

    /**
     * Submit issue feedback.
     *
     * Uses the same endpoint, token, and rate limits as log reporting, but writes to the separate
     * feedback table. Feedback is entered by the user and includes an issue type and structured
     * environment information, making it easier to diagnose than a log alone.
     *
     * @param info Structured environment information (device/firmware/kernel/authorization method/
     * battery-saver status, etc.); key-value pairs are sent directly to the server.
     * @param log Attached run log; null if the user did not select it.
     * @return null on success; on failure, a reason that can be shown directly to the user.
     */
    /** Feedback submission result: contains id + token (lookup credentials) on success and
     * error on failure. */
    data class FeedbackResult(val error: String?, val id: Int?, val token: String?) {
        companion object {
            fun ok(id: Int, token: String) = FeedbackResult(null, id, token)
            fun err(e: String) = FeedbackResult(e, null, null)
        }
    }

    /**
     * Result of querying feedback details and developer replies.
     *
     * Previously, this returned only `String?`, collapsing **no reply / lookup failure / deleted
     * record** into null, so the UI could show only "No reply yet". Users might think the
     * developer had not replied when the actual problem was a network failure.
     * [Status] now distinguishes four cases and includes kind/note/timestamps returned by the
     * server, so the "My feedback" list can show which issue it is, when it was submitted, and
     * whether it has a reply.
     */
    data class FeedbackReply(
        val status: Status,
        val reply: String = "",
        val kind: String = "",
        val note: String = "",
        val receivedAt: String = "",
        val repliedAt: String = "",
        val error: String = "",
    ) {
        enum class Status {
            /** Developer has replied. */
            REPLIED,

            /** Feedback received; no reply yet. */
            PENDING,

            /** The server has no such record (e.g. it was cleaned up); credentials are no longer valid. */
            NOT_FOUND,

            /** Lookup itself failed (network/server error); can be retried. */
            ERROR,
        }
    }

    /**
     * Submit issue feedback and return [FeedbackResult].
     *
     * On success, the server returns `{ok, id, token}`. The token is the credential the user
     * needs to check later for a developer reply, is returned only once, and must be saved locally.
     */
    suspend fun sendFeedback(
        context: Context,
        kind: String,
        note: String,
        info: Map<String, String>,
        log: String?,
    ): FeedbackResult {
        val url = endpoint(context)
        if (url.isBlank()) return FeedbackResult.err("not-configured")
        val payload = basePayload(context)
            .put("action", "feedback")
            .put("kind", kind)
            .put("note", note)
            .put("info", JSONObject(info as Map<*, *>))
        if (log != null) payload.put("log", log)
        return postBody(url, payload.toString())
    }

    /**
     * Fetch feedback details and developer replies using local credentials.
     *
     * The server's `feedback_get` returns `{ok,id,kind,note,received_at,reply,replied_at}`;
     * invalid credentials return 404 `not_found`.
     *
     * ⚠ **Must use `withContext(Dispatchers.IO)`**: the underlying OkHttp `execute()` call blocks.
     * Previously, this did not switch threads and was called from the UI via
     * `rememberCoroutineScope()` (Main dispatcher), so Android threw NetworkOnMainThreadException.
     * `runCatching` then swallowed it silently, meaning **all feedback always displayed "No reply
     * yet"**—the root cause of replies not appearing.
     */
    suspend fun fetchFeedbackReply(context: Context, token: String): FeedbackReply =
        withContext(Dispatchers.IO) {
            val url = endpoint(context)
            if (url.isBlank()) {
                return@withContext FeedbackReply(FeedbackReply.Status.ERROR, error = "not-configured")
            }
            val payload = basePayload(context)
                .put("action", "feedback_get")
                .put("fb_token", token)
            val resp =
                postBodyRawDetailed(url, payload.toString())
                    ?: return@withContext FeedbackReply(FeedbackReply.Status.ERROR, error = "network")
            val (code, body) = resp
            runCatching {
                    val o = JSONObject(body)
                    if (!o.optBoolean("ok", false)) {
                        val err = o.optString("error")
                        return@runCatching if (code == 404 || err == "not_found") {
                            FeedbackReply(FeedbackReply.Status.NOT_FOUND)
                        } else {
                            FeedbackReply(
                                FeedbackReply.Status.ERROR,
                                error = "HTTP $code" + if (err.isNotBlank()) " ($err)" else "",
                            )
                        }
                    }
                    val reply = o.optString("reply")
                    FeedbackReply(
                        status =
                            if (reply.isNotBlank()) FeedbackReply.Status.REPLIED
                            else FeedbackReply.Status.PENDING,
                        reply = reply,
                        kind = o.optString("kind"),
                        note = o.optString("note"),
                        receivedAt = o.optString("received_at"),
                        repliedAt = o.optString("replied_at"),
                    )
                }
                .getOrElse {
                    FeedbackReply(
                        FeedbackReply.Status.ERROR,
                        error = it.message ?: it.javaClass.simpleName,
                    )
                }
        }

    /** POST and return the HTTP status code and response body (to distinguish 404 from other
     * failures); return null on network errors. */
    private fun postBodyRawDetailed(url: String, payload: String): Pair<Int, String>? =
        runCatching {
            val request =
                Request.Builder()
                    .url(url)
                    .post(payload.toRequestBody(JSON))
                    .header("User-Agent", "RootMyS24-log-uploader")
                    .build()
            client.newCall(request).execute().use { response ->
                response.code to runCatching { response.body?.string().orEmpty() }.getOrDefault("")
            }
        }
            .getOrNull()

    /**
     * Connectivity check: ask the server only to confirm that it can connect to the database;
     * do not write any logs. Used by the debug option in Settings.
     *
     * @return Server-version description on success, or a reason that can be shown directly to the user.
     */
    suspend fun ping(context: Context): String? {
        val url = endpoint(context)
        if (url.isBlank()) return "not-configured"
        val payload = basePayload(context).put("action", "ping").toString()
        return post(url, payload)
    }

    /**
     * Common fields required for every request: token + local ID + device model + **build identity**.
     *
     * `pkg` / `sig` let the server distinguish **official builds** from **third-party self-compiled
     * builds**. This repository is frequently forked and self-released; if those versions keep
     * the official upload endpoint, their runtime statistics are mixed with official data. The
     * server previously saw only device model and version, so it could not distinguish them.
     *
     * Use the APK signing-certificate fingerprint as the criterion, because it is the one thing
     * clients **cannot forge to appear official** (see [BuildOrigin]). The server labels records
     * official / third_party based on it and counts only official records by default.
     */
    private fun basePayload(context: Context): JSONObject =
        JSONObject()
            .put("token", TOKEN)
            .put("installId", installId(context))
            .put("model", Build.MODEL)
            .put("device", Build.DEVICE)
            .put("android", Build.VERSION.RELEASE)
            .put("sdk", Build.VERSION.SDK_INT)
            .put("appVersion", appVersion(context))
            .put("pkg", context.packageName)
            .put("sig", BuildOrigin.signatureSha256(context) ?: "")
            .put("origin", if (BuildOrigin.isOfficial(context)) "official" else "third_party")

    /** Send one POST. Returns null on success or the failure reason (including the server's error field). */
    private fun post(url: String, payload: String): String? =
        runCatching {
                val request =
                    Request.Builder()
                        .url(url)
                        .post(payload.toRequestBody(JSON))
                        .header("User-Agent", "RootMyS24-log-uploader")
                        .build()
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) null
                    else {
                        // On failure, the server includes {ok:false,error:"..."}; show it first,
                        // otherwise the user sees only a bare HTTP code.
                        val body = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
                        val reason =
                            runCatching { JSONObject(body).optString("error") }
                                .getOrNull()
                                ?.takeIf { it.isNotBlank() }
                        "HTTP ${response.code}" + if (reason != null) " ($reason)" else ""
                    }
                }
            }
            .getOrElse { it.message ?: it.javaClass.simpleName }

    /** POST and return the raw response body (string) on success, or null on failure. */
    private fun postBodyRaw(url: String, payload: String): String? =
        runCatching {
            val request =
                Request.Builder()
                    .url(url)
                    .post(payload.toRequestBody(JSON))
                    .header("User-Agent", "RootMyS24-log-uploader")
                    .build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string().orEmpty() else null
            }
        }.getOrNull()

    /** POST and parse the feedback result ({ok,id,token} or {ok:false,error}). */
    private fun postBody(url: String, payload: String): FeedbackResult =
        runCatching {
            val request =
                Request.Builder()
                    .url(url)
                    .post(payload.toRequestBody(JSON))
                    .header("User-Agent", "RootMyS24-log-uploader")
                    .build()
            client.newCall(request).execute().use { response ->
                val body = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
                if (response.isSuccessful) {
                    val o = runCatching { JSONObject(body) }.getOrNull()
                    if (o != null && o.optBoolean("ok", false)) {
                        FeedbackResult.ok(o.optInt("id"), o.optString("token"))
                    } else {
                        FeedbackResult.err("HTTP ${response.code}")
                    }
                } else {
                    val reason =
                        runCatching { JSONObject(body).optString("error") }
                            .getOrNull()
                            ?.takeIf { it.isNotBlank() }
                    FeedbackResult.err("HTTP ${response.code}" + if (reason != null) " ($reason)" else "")
                }
            }
        }.getOrElse { FeedbackResult.err(it.message ?: it.javaClass.simpleName) }

    private fun appVersion(context: Context): String =
        runCatching {
                val info = context.packageManager.getPackageInfo(context.packageName, 0)
                val code =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
                    else @Suppress("DEPRECATION") info.versionCode.toLong()
                "v${info.versionName} (build $code)"
            }
            .getOrDefault("unknown")
}
