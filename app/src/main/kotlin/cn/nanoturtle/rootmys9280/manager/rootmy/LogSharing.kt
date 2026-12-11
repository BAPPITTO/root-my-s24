package cn.nanoturtle.rootmys9280.manager.rootmy

import android.content.Context

/**
 * Run-log sharing preference. Asked on first launch and can be changed anytime under
 * "Settings -> Privacy".
 *
 * The three options correspond to three upload timings:
 * - [ALWAYS]: upload automatically after each run, without asking the user.
 * - [MANUAL]: prompt the user after each run and let them decide whether to upload that log.
 * - [NEVER]: keep logs on the device; never connect to the network.
 */
enum class LogSharing {
    ALWAYS,
    MANUAL,
    NEVER,
    ;

    companion object {
        /** Existing installations (users upgrading from an older version) default to manual,
         * avoiding silent uploads before the user has made a choice. */
        val DEFAULT = MANUAL

        fun parse(raw: String?): LogSharing =
            entries.firstOrNull { it.name == raw } ?: DEFAULT
    }
}

/**
 * Persisted state for the first-launch guide (required guide / notification permission / log sharing).
 *
 * All state is stored in `SharedPreferences("settings")`, the same file as the app's other
 * preferences, so data clearing and backups behave consistently.
 */
object OnboardingPrefs {

    private const val PREFS = "settings"
    private const val KEY_ONBOARDING_DONE = "onboarding_done"
    private const val KEY_WIKI_ACCEPTED = "wiki_accepted"
    private const val KEY_LOG_SHARING = "log_sharing"
    private const val KEY_NOTIF_ASKED = "notif_permission_asked"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Whether onboarding has been completed (if so, it is not shown automatically again). */
    fun isDone(context: Context): Boolean = prefs(context).getBoolean(KEY_ONBOARDING_DONE, false)

    fun markDone(context: Context) {
        prefs(context).edit().putBoolean(KEY_ONBOARDING_DONE, true).apply()
    }

    /** Whether the user confirmed reading the required guide (used by the About/Settings pages
     * to decide whether to show another reminder). */
    fun isWikiAccepted(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WIKI_ACCEPTED, false)

    fun markWikiAccepted(context: Context) {
        prefs(context).edit().putBoolean(KEY_WIKI_ACCEPTED, true).apply()
    }

    fun logSharing(context: Context): LogSharing =
        LogSharing.parse(prefs(context).getString(KEY_LOG_SHARING, null))

    fun setLogSharing(context: Context, mode: LogSharing) {
        prefs(context).edit().putString(KEY_LOG_SHARING, mode.name).apply()
    }

    /** Whether notification permission has already been requested (the system dialog appears
     * only once, so do not launch it automatically again). */
    fun isNotificationAsked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIF_ASKED, false)

    fun markNotificationAsked(context: Context) {
        prefs(context).edit().putBoolean(KEY_NOTIF_ASKED, true).apply()
    }

    /**
     * Show first-launch onboarding again (for testing the guide or if the user wants to see it again).
     * Clear only the "completed" flag; retain the guide-read, notification-requested, and
     * log-sharing preferences.
     */
    fun resetOnboarding(context: Context) {
        prefs(context).edit().putBoolean(KEY_ONBOARDING_DONE, false).apply()
    }
}
