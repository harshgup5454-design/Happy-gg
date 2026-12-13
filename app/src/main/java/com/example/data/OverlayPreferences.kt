package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class OverlayConfig(
    val triggerPosition: String = "Center", // Top, Center, Bottom
    val triggerWidthDp: Int = 24,           // 16, 24, 32
    val panelOpacity: Float = 0.94f,        // 0.50f .. 1.0f
    val accentTheme: String = "Cyan",       // Cyan, Purple, Green, OLED
    val defaultCompactMode: Boolean = false,
    val autoDetectForegroundGame: Boolean = false,
    val longSessionReminderMinutes: Int = 45,
    // Custom Crosshair & Edge-Touch Blocker
    val crosshairEnabled: Boolean = false,
    val crosshairStyle: String = "Cross",   // Dot, Cross, Circle
    val crosshairColor: String = "Crimson", // Crimson, Cyan, Green, White
    val crosshairSizeDp: Int = 22,          // 14 .. 34
    val crosshairOpacity: Float = 0.85f,    // 0.35f .. 1.0f
    val edgeTouchGuardEnabled: Boolean = false,
    val edgeTouchGuardWidthDp: Int = 14,    // 10 .. 24
    val edgeTouchGuardManualConfirmed: Boolean = false,
    // Live Ping & Connection Alert Pill (on-demand by default; automatic probes opt-in >= 60s)
    val livePingAlertsEnabled: Boolean = false,
    // Gate 0 Stage 7: Optional No-HUD gaming launch mode (no overlay, benchmark, or continuous polling)
    val noHudModeEnabled: Boolean = false,
    // Gate 0 Stage 7: Explicit opt-in for SMOOTHNESS_FOCUS 204/255 (~80%) brightness lock (default: Keep Current)
    val smoothnessBrightnessOptIn: Boolean = false,
    // Configurable low-battery threshold for automatic telemetry/probe/Wi-Fi-lock backoff (default: 30%)
    val lowBatteryThresholdPercent: Int = 30
)

object OverlayPreferences {
    private const val PREFS_NAME = "gameboost_overlay_prefs"
    private const val KEY_POS = "trigger_position"
    private const val KEY_WIDTH = "trigger_width_dp"
    private const val KEY_OPACITY = "panel_opacity"
    private const val KEY_ACCENT = "accent_theme"
    private const val KEY_COMPACT = "default_compact_mode"
    private const val KEY_AUTO_DETECT = "auto_detect_foreground_game"
    private const val KEY_SESSION_REMINDER = "long_session_reminder_min"

    private const val KEY_CROSSHAIR_ENABLED = "crosshair_enabled"
    private const val KEY_CROSSHAIR_STYLE = "crosshair_style"
    private const val KEY_CROSSHAIR_COLOR = "crosshair_color"
    private const val KEY_CROSSHAIR_SIZE = "crosshair_size_dp"
    private const val KEY_CROSSHAIR_OPACITY = "crosshair_opacity"
    private const val KEY_EDGE_GUARD_ENABLED = "edge_guard_enabled"
    private const val KEY_EDGE_GUARD_WIDTH = "edge_guard_width_dp"
    private const val KEY_EDGE_GUARD_MANUAL_CONFIRMED = "edge_guard_manual_confirmed"
    private const val KEY_LIVE_PING_ALERTS = "live_ping_alerts_enabled"
    private const val KEY_NO_HUD_MODE = "no_hud_mode_enabled"
    private const val KEY_SMOOTHNESS_BRIGHTNESS_OPT_IN = "smoothness_brightness_opt_in"
    private const val KEY_LOW_BATTERY_THRESHOLD = "low_battery_threshold_percent"

    private val _config = MutableStateFlow(OverlayConfig())
    val config: StateFlow<OverlayConfig> = _config.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _config.value = OverlayConfig(
                triggerPosition = prefs.getString(KEY_POS, "Center") ?: "Center",
                triggerWidthDp = prefs.getInt(KEY_WIDTH, 24).coerceIn(16, 36),
                panelOpacity = prefs.getFloat(KEY_OPACITY, 0.94f).coerceIn(0.5f, 1.0f),
                accentTheme = prefs.getString(KEY_ACCENT, "Cyan") ?: "Cyan",
                defaultCompactMode = prefs.getBoolean(KEY_COMPACT, false),
                autoDetectForegroundGame = prefs.getBoolean(KEY_AUTO_DETECT, false),
                longSessionReminderMinutes = prefs.getInt(KEY_SESSION_REMINDER, 45).coerceIn(15, 180),
                crosshairEnabled = prefs.getBoolean(KEY_CROSSHAIR_ENABLED, false),
                crosshairStyle = prefs.getString(KEY_CROSSHAIR_STYLE, "Cross") ?: "Cross",
                crosshairColor = prefs.getString(KEY_CROSSHAIR_COLOR, "Crimson") ?: "Crimson",
                crosshairSizeDp = prefs.getInt(KEY_CROSSHAIR_SIZE, 22).coerceIn(14, 34),
                crosshairOpacity = prefs.getFloat(KEY_CROSSHAIR_OPACITY, 0.85f).coerceIn(0.35f, 1.0f),
                edgeTouchGuardEnabled = false,
                edgeTouchGuardWidthDp = prefs.getInt(KEY_EDGE_GUARD_WIDTH, 14).coerceIn(10, 24),
                edgeTouchGuardManualConfirmed = false,
                livePingAlertsEnabled = prefs.getBoolean(KEY_LIVE_PING_ALERTS, false),
                noHudModeEnabled = prefs.getBoolean(KEY_NO_HUD_MODE, false),
                smoothnessBrightnessOptIn = prefs.getBoolean(KEY_SMOOTHNESS_BRIGHTNESS_OPT_IN, false),
                lowBatteryThresholdPercent = prefs.getInt(KEY_LOW_BATTERY_THRESHOLD, 30).coerceIn(10, 50)
            )
            if (prefs.getBoolean(KEY_EDGE_GUARD_ENABLED, false) || prefs.getBoolean(KEY_EDGE_GUARD_MANUAL_CONFIRMED, false)) {
                prefs.edit()
                    .putBoolean(KEY_EDGE_GUARD_ENABLED, false)
                    .putBoolean(KEY_EDGE_GUARD_MANUAL_CONFIRMED, false)
                    .apply()
            }
            loaded = true
        } catch (_: Exception) {}
    }

    fun update(context: Context, transform: (OverlayConfig) -> OverlayConfig) {
        load(context)
        val updated = transform(_config.value)
        _config.value = updated
        try {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_POS, updated.triggerPosition)
                .putInt(KEY_WIDTH, updated.triggerWidthDp)
                .putFloat(KEY_OPACITY, updated.panelOpacity)
                .putString(KEY_ACCENT, updated.accentTheme)
                .putBoolean(KEY_COMPACT, updated.defaultCompactMode)
                .putBoolean(KEY_AUTO_DETECT, updated.autoDetectForegroundGame)
                .putInt(KEY_SESSION_REMINDER, updated.longSessionReminderMinutes)
                .putBoolean(KEY_CROSSHAIR_ENABLED, updated.crosshairEnabled)
                .putString(KEY_CROSSHAIR_STYLE, updated.crosshairStyle)
                .putString(KEY_CROSSHAIR_COLOR, updated.crosshairColor)
                .putInt(KEY_CROSSHAIR_SIZE, updated.crosshairSizeDp)
                .putFloat(KEY_CROSSHAIR_OPACITY, updated.crosshairOpacity)
                .putBoolean(KEY_EDGE_GUARD_ENABLED, updated.edgeTouchGuardEnabled)
                .putInt(KEY_EDGE_GUARD_WIDTH, updated.edgeTouchGuardWidthDp)
                .putBoolean(KEY_EDGE_GUARD_MANUAL_CONFIRMED, updated.edgeTouchGuardManualConfirmed)
                .putBoolean(KEY_LIVE_PING_ALERTS, updated.livePingAlertsEnabled)
                .putBoolean(KEY_NO_HUD_MODE, updated.noHudModeEnabled)
                .putBoolean(KEY_SMOOTHNESS_BRIGHTNESS_OPT_IN, updated.smoothnessBrightnessOptIn)
                .putInt(KEY_LOW_BATTERY_THRESHOLD, updated.lowBatteryThresholdPercent.coerceIn(10, 50))
                .apply()
        } catch (_: Exception) {}
    }

    fun resetForTesting(context: Context) {
        loaded = false
        _config.value = OverlayConfig()
        try {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
        } catch (_: Exception) {}
    }
}
