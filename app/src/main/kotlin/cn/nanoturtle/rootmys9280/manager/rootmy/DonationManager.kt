package cn.nanoturtle.rootmys9280.manager.rootmy

import android.content.Context
import android.content.SharedPreferences

/**
 * Donation reminder counter.
 *
 * Track successful root operations and show a donation reminder at milestones
 * (10, 25, 50, 75, 100, etc.). Each milestone is shown only once to avoid repeated
 * interruptions; both the count and previously shown milestones are persisted.
 */
class DonationManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Current cumulative number of successful root operations. */
    val successCount: Int
        get() = prefs.getInt(KEY_SUCCESS_COUNT, 0)

    /** Record a successful root operation; returns whether it crossed a new donation milestone. */
    fun recordSuccess(): Boolean {
        val count = successCount + 1
        prefs.edit().putInt(KEY_SUCCESS_COUNT, count).apply()
        val milestone = currentMilestone(count)
        if (milestone > 0 && !wasMilestoneNotified(milestone)) {
            prefs.edit().putInt(KEY_LAST_NOTIFIED_MILESTONE, milestone).apply()
            return true
        }
        return false
    }

    /** Current milestone (0 means no milestone has been reached). */
    private fun currentMilestone(count: Int): Int {
        if (count >= 100) return 100
        if (count >= 75) return 75
        if (count >= 50) return 50
        if (count >= 25) return 25
        if (count >= 10) return 10
        return 0
    }

    private fun wasMilestoneNotified(milestone: Int): Boolean =
        prefs.getInt(KEY_LAST_NOTIFIED_MILESTONE, 0) >= milestone

    companion object {
        private const val PREFS_NAME = "donation"
        private const val KEY_SUCCESS_COUNT = "root_success_count"
        private const val KEY_LAST_NOTIFIED_MILESTONE = "last_notified_milestone"
    }
}
