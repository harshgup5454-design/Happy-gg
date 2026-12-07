package com.example.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import java.util.UUID

/**
 * Classifies who created the currently persisted system-settings baseline so cold-start
 * recovery can distinguish genuine abandoned gaming sessions (e.g., after process death or
 * a failed restore) from intentional manual profile changes or live in-process sessions.
 */
enum class BaselineOwner {
    /** Unknown / legacy baseline with no recorded owner metadata (treated as recoverable). */
    NONE,
    /** Explicit manual profile applied by the user from Device Control Screen. */
    MANUAL_PROFILE,
    /** Active gaming session with HUD / benchmark tracking. */
    GAMING_SESSION,
    /** Active gaming session launched in lightweight No-HUD mode. */
    NO_HUD_SESSION,
    /** Active standalone Autopilot gaming session. */
    AUTOPILOT_SESSION,
    /** Reversible settings applied via ZeroX Game Preparation — One-Tap Gaming Setup. */
    GAME_PREPARATION
}

/**
 * Durable, non-PID session-ownership marker backed by [android.content.SharedPreferences].
 *
 * Uses a fresh random UUID per application process load ([currentInstanceToken]) instead of
 * Linux PIDs (which can be recycled across reboots/process deaths) together with explicit
 * [BaselineOwner] classification.
 */
object SessionLifecycleMarker {
    private const val PREFS_NAME = "gameboost_session_lifecycle"
    private const val KEY_BASELINE_OWNER = "baseline_owner"
    private const val KEY_BASELINE_INSTANCE_TOKEN = "baseline_instance_token"
    private const val KEY_QB_INSTANCE_TOKEN = "qb_instance_token"

    @Volatile
    var currentInstanceToken: String = UUID.randomUUID().toString()
        private set

    fun recordProfileBaselineOwner(context: Context, owner: BaselineOwner) {
        try {
            prefs(context).edit()
                .putString(KEY_BASELINE_OWNER, owner.name)
                .putString(KEY_BASELINE_INSTANCE_TOKEN, currentInstanceToken)
                .apply()
        } catch (_: Exception) {}
    }

    fun getProfileBaselineOwner(context: Context): BaselineOwner {
        return try {
            val raw = prefs(context).getString(KEY_BASELINE_OWNER, null)
            if (raw.isNullOrBlank()) BaselineOwner.NONE else BaselineOwner.valueOf(raw)
        } catch (_: Exception) {
            BaselineOwner.NONE
        }
    }

    fun isProfileBaselineFromPreviousProcess(context: Context): Boolean {
        return try {
            val savedToken = prefs(context).getString(KEY_BASELINE_INSTANCE_TOKEN, null)
            savedToken != null && savedToken != currentInstanceToken
        } catch (_: Exception) {
            false
        }
    }

    fun clearProfileBaselineOwner(context: Context) {
        try {
            prefs(context).edit()
                .remove(KEY_BASELINE_OWNER)
                .remove(KEY_BASELINE_INSTANCE_TOKEN)
                .apply()
        } catch (_: Exception) {}
    }

    fun recordQuickBoostAppliedInCurrentProcess(context: Context) {
        try {
            prefs(context).edit()
                .putString(KEY_QB_INSTANCE_TOKEN, currentInstanceToken)
                .apply()
        } catch (_: Exception) {}
    }

    fun isQuickBoostFromPreviousProcess(context: Context): Boolean {
        return try {
            val savedToken = prefs(context).getString(KEY_QB_INSTANCE_TOKEN, null)
            // Missing token (e.g., legacy/pre-marker Quick Boost pref) or different token => prior process
            savedToken == null || savedToken != currentInstanceToken
        } catch (_: Exception) {
            true
        }
    }

    fun clearQuickBoostMarker(context: Context) {
        try {
            prefs(context).edit()
                .remove(KEY_QB_INSTANCE_TOKEN)
                .apply()
        } catch (_: Exception) {}
    }

    /**
     * Rotates [currentInstanceToken] to deterministically simulate genuine Android process
     * death and recreation in JVM/Robolectric tests without mutating persisted markers.
     */
    @VisibleForTesting
    internal fun simulateProcessRecreationForTesting() {
        currentInstanceToken = UUID.randomUUID().toString()
    }

    @VisibleForTesting
    internal fun resetForTesting(context: Context) {
        currentInstanceToken = UUID.randomUUID().toString()
        try {
            prefs(context).edit().clear().commit()
        } catch (_: Exception) {}
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
