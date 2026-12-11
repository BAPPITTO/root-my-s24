package cn.nanoturtle.rootmys9280.manager.rootmy

import android.content.Context
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Online payload status ("Tested" badges and the KSU version list on the device-selection page).
 *
 * Data comes from `rms24_api/payloads.php`: the server reads `payloads.json` and combines it
 * with success/failure counts calculated from actual run logs (`run_logs`). The benefits are:
 *
 * 1. **"Tested" is no longer a constant baked into the APK**. When a firmware build is verified,
 *    one server-side JSON change can immediately mark it "Tested" in every installed app without
 *    a release; if a problem is found, the status can be removed just as quickly.
 * 2. **The server provides the KSU version list**. Only the server knows which driver versions
 *    are available for each device (the kernel vermagic must match); the app only displays and
 *    selects them.
 * 3. Fetch failures **never affect the main flow**: if data is unavailable, the app uses the
 *    defaults and drivers built into the APK.
 *
 * Same design rule as announcements ([Announcer]): the server can only "suggest". Everything
 * provided here is used only for display and selection. `asset` must match an asset name that
 * actually exists in the APK (checked by [validate]); otherwise it is discarded. Even if the
 * server is compromised, the app cannot be made to load a nonexistent or external driver.
 */
object PayloadStatus {

    private const val TAG = "PayloadStatus"
    private const val ENDPOINT = "https://blog.nanoturtle.cn/rms24_api/payloads.php"
    private const val PREFS = "payload_status"
    private const val KEY_JSON = "json"
    private const val KEY_AT = "fetched_at"
    private const val KEY_SCHEMA = "schema"

    /**
     * Cache contract version. **Increment it whenever server fields change**; otherwise,
     * installed apps keep using the old cache and new fields (e.g. `version` / `devices`) do
     * not take effect until the TTL expires. This caused an issue on launch day.
     */
    private const val SCHEMA = 3

    /** Cache lifetime: 6 hours. Expiration affects only whether data is fetched again, not availability. */
    const val TTL_MS = 6 * 60 * 60 * 1000L

    /** An optional KSU driver version. */
    data class KsuOption(
        /** Asset name in the APK assets (e.g. `ksud-dzh3-32601`). */
        val asset: String,
        /** Display name (e.g. `3.3.0`); the option row renders as `KSU: 3.3.0`. */
        val label: String,
        /** `stable` / `candidate` / `legacy`, used only for display and sorting. */
        val state: String,
        /**
         * Version number (`3.2.5` / `3.3.0`). The selection is stored **by version**, not asset
         * name: the same version can map to different assets on different firmware (the mainland
         * China variant uses ksud-selected, while CZB2 uses another asset).
         */
        val version: String = "",
        /**
         * Device build IDs supported by this version (e.g. `["*DZH3"]`); empty = unrestricted.
         *
         * A kernel module's vermagic must match the device kernel byte for byte. Only a DZH3
         * build of 3.3.0 is currently available, so the server supplies this restriction instead
         * of hardcoding it in the app.
         */
        val devices: List<String> = emptyList(),
        /**
         * Online download URL. Non-empty means the asset **is not in the APK** and must be
         * downloaded on demand (e.g. an untested asset hosted in a GitHub Release); empty means
         * use the asset bundled in the APK.
         */
        val url: String = "",
        /** SHA-256 checksum after download (lowercase hexadecimal, no prefix). Empty = no verification. */
        val sha256: String = "",
    ) {
        val isStable: Boolean get() = state.equals("stable", ignoreCase = true)

        /** Whether this applies to the current device. Unknown build IDs are treated as compatible
         * (insufficient evidence is not a reason to interrupt the user). */
        fun appliesTo(deviceBuildTag: String): Boolean {
            if (devices.isEmpty()) return true
            val tag = deviceBuildTag.trim().uppercase()
            if (tag.isEmpty() || tag == "UNKNOWN") return true
            return devices.any { raw ->
                val pat = raw.trim().uppercase()
                if (pat.isEmpty()) return@any false
                if (pat.startsWith("*")) {
                    tag.takeLast(pat.removePrefix("*").length) == pat.removePrefix("*")
                } else {
                    tag == pat
                }
            }
        }
    }

    /** Online status for one built-in entry (firmware payload). */
    data class Entry(
        /** Corresponds to [RootViewModel.FirmwareVersion.name]. */
        val key: String,
        /** Server's "tested on device" status; null = no server status, so use the APK's built-in value. */
        val tested: Boolean?,
        /** Additional notes (e.g. "static audit passed; device testing in progress"). */
        val note: String,
        /** Number of successes in the recent window (from run_logs). */
        val ok: Int,
        /** Number of failures in the recent window. */
        val fail: Int,
        /** Most recent success date (`yyyy-MM-dd`); empty string means none. */
        val lastOk: String,
        /** KSU driver versions available for this firmware; **the first is recommended**. */
        val ksu: List<KsuOption>,
    ) {
        val reports: Int get() = ok + fail
        val rateText: String
            get() = if (reports <= 0) "" else "$ok/$reports"
    }

    data class Snapshot(
        val entries: Map<String, Entry> = emptyMap(),
        val fetchedAt: Long = 0L,
        /** true = this status is from the local cache (which may be stale or may never have been fetched). */
        val fromCache: Boolean = true,
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val _snapshot = MutableStateFlow(Snapshot())

    /** Current status, collected directly by the UI (empty entries = no online status; use built-in defaults). */
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Parse server JSON.
     *
     * Accept only asset names in `entries.<key>.ksu[].asset` matching `assets/ksud-*`.
     * Missing fields use neutral defaults; a server omitting fields must not crash the client.
     */
    fun parse(body: String): Map<String, Entry> {
        val json = JSONObject(body)
        if (!json.optBoolean("ok", true)) return emptyMap()
        val obj = json.optJSONObject("entries") ?: return emptyMap()
        val out = LinkedHashMap<String, Entry>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val o = obj.optJSONObject(key) ?: continue
            if (key.isBlank()) continue
            val ksu = ArrayList<KsuOption>()
            o.optJSONArray("ksu")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val asset = item.optString("asset").trim()
                    // Validate the asset name against the expected allowlist shape: it must be
                    // this app's ksud asset, preventing a compromised server from making the
                    // client load an arbitrary name.
                    if (!asset.matches(Regex("^ksud-[A-Za-z0-9._-]{1,60}$"))) continue
                    val devices = ArrayList<String>()
                    item.optJSONArray("devices")?.let { arr ->
                        for (j in 0 until arr.length()) {
                            arr.optString(j).trim().takeIf { it.isNotEmpty() }?.let { devices += it }
                        }
                    }
                    ksu += KsuOption(
                        asset = asset,
                        label = item.optString("label").trim().ifBlank { asset },
                        state = item.optString("state").trim().ifBlank { "candidate" },
                        version = item.optString("version").trim(),
                        devices = devices,
                        url = item.optString("url").trim(),
                        sha256 = item.optString("sha256").trim().lowercase(),
                    )
                }
            }
            out[key] = Entry(
                key = key,
                tested = if (o.has("tested")) o.optBoolean("tested") else null,
                note = o.optString("note").trim(),
                ok = o.optInt("ok", 0),
                fail = o.optInt("fail", 0),
                lastOk = o.optString("lastOk").trim(),
                ksu = ksu.distinctBy { it.asset },
            )
        }
        return out
    }

    /** Read the local cache (no network access). */
    fun cached(context: Context): Snapshot {
        val p = prefs(context)
        if (p.getInt(KEY_SCHEMA, 0) != SCHEMA) {
            // Contract changed: fields in the old cache are untrusted; treat it as no cache.
            android.util.Log.i(TAG, "cache schema outdated, will refetch")
            return Snapshot()
        }
        val body = p.getString(KEY_JSON, null) ?: return Snapshot()
        val at = p.getLong(KEY_AT, 0L)
        return runCatching { Snapshot(parse(body), at, fromCache = true) }
            .getOrElse {
                android.util.Log.w(TAG, "cached parse failed: $it")
                Snapshot()
            }
    }

    /** Fetch synchronously and write to the cache; throws on failure, handled by [load]. */
    private fun fetchAndStore(context: Context): Snapshot {
        // Defense in depth: load() already checks this, but check again in case another caller
        // invokes this directly in the future.
        if (!BuildOrigin.isOfficial(context)) error("third_party_build")
        // Include this app's versionCode so the server can filter assets "not yet available in
        // this app". Without it, the server cannot distinguish old and new clients; it once sent
        // a new asset such as ksud-dzf2-32601 to an older app whose assets did not contain it,
        // causing the upload to fail.
        val vc = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P)
                info.longVersionCode
            else @Suppress("DEPRECATION") info.versionCode.toLong()
        }.getOrDefault(0L)

        val request =
            Request.Builder()
                .url("$ENDPOINT?vc=$vc")
                .header("User-Agent", "RootMyS24-payloads")
                .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val body = response.body?.string().orEmpty()
            val parsed = parse(body)
            if (parsed.isEmpty()) error("empty_payloads")
            val now = System.currentTimeMillis()
            prefs(context)
                .edit()
                .putString(KEY_JSON, body)
                .putLong(KEY_AT, now)
                .putInt(KEY_SCHEMA, SCHEMA)
                .apply()
            android.util.Log.i(TAG, "refreshed: ${parsed.size} entries")
            return Snapshot(parsed, now, fromCache = false)
        }
    }

    /**
     * Publish cached status first, then refresh as needed.
     *
     * The caller must run this on an IO thread. Swallow all exceptions so the device page
     * continues to work with built-in defaults.
     */
    fun load(context: Context, force: Boolean = false): Snapshot {
        // Non-official builds do not use the online payload manifest; use only values bundled in the app.
        //
        // There are two reasons:
        //  1. This manifest is written for official built-in assets (ksud-*). A fork may include
        //     custom payloads, and server-provided asset names may not exist in that package.
        //  2. The tested status and KSU assignments in the online manifest are verified on
        //     official devices and do not apply to modified builds.
        //
        // This also prevents forked builds from continuing to send requests to the official server.
        if (!BuildOrigin.isOfficial(context)) return Snapshot()

        val cache = cached(context)
        // Publish the cache first so the UI has content to show immediately.
        if (cache.entries.isNotEmpty()) _snapshot.value = cache
        val stale = System.currentTimeMillis() - cache.fetchedAt > TTL_MS
        if (!force && cache.entries.isNotEmpty() && !stale) return cache
        return runCatching { fetchAndStore(context) }
            .onSuccess { _snapshot.value = it }
            .getOrElse {
                android.util.Log.w(TAG, "refresh failed: $it")
                cache
            }
    }

    /** For testing: clear the cache. */
    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
        _snapshot.value = Snapshot()
    }
}
