package com.example.commandcenter

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.example.data.DeviceCapabilityProfile
import com.example.data.GameProfile
import com.example.data.ProtectionSeverity
import com.example.data.ThermalSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class SavedConfigValidationResult(
    val isCompatible: Boolean,
    val warnings: List<String>,
    val adjustedMode: ZeroXOperatingMode,
    val requiresPermissions: List<String>
)

/**
 * Bounded, lightweight persistence for Command Center history, saved gaming configurations,
 * recent execution reports, and context-aware suggestions.
 */
object CommandCenterHistoryStore {

    private const val PREFS_NAME = "zerox_command_center_store"
    private const val KEY_HISTORY = "command_history_json"
    private const val KEY_CONFIGS = "saved_configs_json"
    private const val KEY_REPORTS = "recent_reports_json"

    internal const val MAX_HISTORY_ENTRIES = 25
    internal const val MAX_SAVED_CONFIGS = 12
    internal const val MAX_RECENT_REPORTS = 15

    private val lock = Any()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadHistory(context: Context): List<CommandHistoryEntry> = synchronized(lock) {
        try {
            val raw = prefs(context).getString(KEY_HISTORY, null) ?: return emptyList()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val lang = CommandInputLanguage.entries.firstOrNull {
                        it.name == obj.optString("language")
                    } ?: CommandInputLanguage.ENGLISH_NATURAL
                    val intent = CommandIntentType.entries.firstOrNull {
                        it.name == obj.optString("primaryIntent")
                    } ?: CommandIntentType.WORK_WITH_GAME_BOOSTER
                    val state = CommandExecutionState.entries.firstOrNull {
                        it.name == obj.optString("executionState")
                    } ?: CommandExecutionState.READY
                    add(
                        CommandHistoryEntry(
                            commandId = obj.optString("commandId"),
                            rawCommand = obj.optString("rawCommand"),
                            language = lang,
                            primaryIntent = intent,
                            targetGameTitle = obj.optString("targetGameTitle").takeIf { it.isNotBlank() },
                            executionState = state,
                            timestampMs = obj.optLong("timestampMs", 0L)
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun recordHistory(context: Context, entry: CommandHistoryEntry): List<CommandHistoryEntry> = synchronized(lock) {
        val current = loadHistory(context).toMutableList()
        current.removeAll { it.rawCommand.trim().equals(entry.rawCommand.trim(), ignoreCase = true) }
        current.add(0, entry)
        val bounded = current.take(MAX_HISTORY_ENTRIES)
        try {
            val arr = JSONArray()
            bounded.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("commandId", item.commandId)
                        put("rawCommand", item.rawCommand)
                        put("language", item.language.name)
                        put("primaryIntent", item.primaryIntent.name)
                        put("targetGameTitle", item.targetGameTitle ?: "")
                        put("executionState", item.executionState.name)
                        put("timestampMs", item.timestampMs)
                    }
                )
            }
            prefs(context).edit().putString(KEY_HISTORY, arr.toString()).apply()
        } catch (_: Throwable) {}
        bounded
    }

    fun clearHistory(context: Context) = synchronized(lock) {
        try {
            prefs(context).edit().remove(KEY_HISTORY).remove(KEY_REPORTS).apply()
        } catch (_: Throwable) {}
    }

    fun loadSavedConfigs(context: Context): List<SavedGamingConfig> = synchronized(lock) {
        try {
            val raw = prefs(context).getString(KEY_CONFIGS, null) ?: return emptyList()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val mode = ZeroXOperatingMode.entries.firstOrNull {
                        it.name == obj.optString("operatingMode")
                    } ?: ZeroXOperatingMode.SMART_ADAPTIVE
                    add(
                        SavedGamingConfig(
                            id = obj.optString("id"),
                            name = obj.optString("name"),
                            targetGameTitle = obj.optString("targetGameTitle"),
                            targetPackageName = obj.optString("targetPackageName").takeIf { it.isNotBlank() },
                            operatingMode = mode,
                            enableThermalGuard = obj.optBoolean("enableThermalGuard", true),
                            enableBatteryGuard = obj.optBoolean("enableBatteryGuard", true),
                            enableDnd = obj.optBoolean("enableDnd", false),
                            adjustScreenTimeoutSec = obj.optInt("adjustScreenTimeoutSec", -1).takeIf { it > 0 },
                            adjustBrightness = obj.optInt("adjustBrightness", -1).takeIf { it in 1..255 },
                            lockAutoRotate = when (obj.optInt("lockAutoRotate", -1)) {
                                1 -> true
                                0 -> false
                                else -> null
                            },
                            preferNoHudMode = obj.optBoolean("preferNoHudMode", false),
                            reduceBackgroundWorkload = obj.optBoolean("reduceBackgroundWorkload", true),
                            createdAtMs = obj.optLong("createdAtMs", 0L)
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun saveConfig(context: Context, config: SavedGamingConfig): List<SavedGamingConfig> = synchronized(lock) {
        val current = loadSavedConfigs(context).toMutableList()
        current.removeAll { it.id == config.id || it.name.equals(config.name, ignoreCase = true) }
        current.add(0, config)
        val bounded = current.take(MAX_SAVED_CONFIGS)
        try {
            val arr = JSONArray()
            bounded.forEach { cfg ->
                arr.put(
                    JSONObject().apply {
                        put("id", cfg.id)
                        put("name", cfg.name)
                        put("targetGameTitle", cfg.targetGameTitle)
                        put("targetPackageName", cfg.targetPackageName ?: "")
                        put("operatingMode", cfg.operatingMode.name)
                        put("enableThermalGuard", cfg.enableThermalGuard)
                        put("enableBatteryGuard", cfg.enableBatteryGuard)
                        put("enableDnd", cfg.enableDnd)
                        put("adjustScreenTimeoutSec", cfg.adjustScreenTimeoutSec ?: -1)
                        put("adjustBrightness", cfg.adjustBrightness ?: -1)
                        put(
                            "lockAutoRotate",
                            when (cfg.lockAutoRotate) {
                                true -> 1
                                false -> 0
                                null -> -1
                            }
                        )
                        put("preferNoHudMode", cfg.preferNoHudMode)
                        put("reduceBackgroundWorkload", cfg.reduceBackgroundWorkload)
                        put("createdAtMs", cfg.createdAtMs)
                    }
                )
            }
            prefs(context).edit().putString(KEY_CONFIGS, arr.toString()).apply()
        } catch (_: Throwable) {}
        bounded
    }

    fun deleteSavedConfig(context: Context, id: String): List<SavedGamingConfig> = synchronized(lock) {
        val updated = loadSavedConfigs(context).filterNot { it.id == id }
        try {
            if (updated.isEmpty()) {
                prefs(context).edit().remove(KEY_CONFIGS).apply()
            } else {
                val arr = JSONArray()
                updated.forEach { cfg ->
                    arr.put(
                        JSONObject().apply {
                            put("id", cfg.id)
                            put("name", cfg.name)
                            put("targetGameTitle", cfg.targetGameTitle)
                            put("targetPackageName", cfg.targetPackageName ?: "")
                            put("operatingMode", cfg.operatingMode.name)
                            put("enableThermalGuard", cfg.enableThermalGuard)
                            put("enableBatteryGuard", cfg.enableBatteryGuard)
                            put("enableDnd", cfg.enableDnd)
                            put("adjustScreenTimeoutSec", cfg.adjustScreenTimeoutSec ?: -1)
                            put("adjustBrightness", cfg.adjustBrightness ?: -1)
                            put("lockAutoRotate", when (cfg.lockAutoRotate) { true -> 1; false -> 0; null -> -1 })
                            put("preferNoHudMode", cfg.preferNoHudMode)
                            put("reduceBackgroundWorkload", cfg.reduceBackgroundWorkload)
                            put("createdAtMs", cfg.createdAtMs)
                        }
                    )
                }
                prefs(context).edit().putString(KEY_CONFIGS, arr.toString()).apply()
            }
        } catch (_: Throwable) {}
        updated
    }

    fun validateSavedConfig(
        config: SavedGamingConfig,
        capabilityProfile: DeviceCapabilityProfile?,
        thermalSnapshot: ThermalSnapshot?,
        lowEndActive: Boolean,
        canWriteSettings: Boolean,
        canAccessDnd: Boolean
    ): SavedConfigValidationResult {
        val warnings = mutableListOf<String>()
        val missingPerms = mutableListOf<String>()
        var adjustedMode = config.operatingMode

        if ((lowEndActive || capabilityProfile?.ram?.isLowRamDevice == true) &&
            !config.preferNoHudMode
        ) {
            warnings.add("Low-RAM hardware detected: consider enabling No-HUD mode to reduce overlay memory overhead.")
        }
        val severeThermal = (thermalSnapshot?.thermalStatusCode ?: 0) >= 3 ||
            (thermalSnapshot?.batteryTemperatureC ?: 0f) >= 42.0f
        if (severeThermal && config.operatingMode == ZeroXOperatingMode.MAXIMUM_STABILITY) {
            adjustedMode = ZeroXOperatingMode.MAXIMUM_EFFICIENCY
            warnings.add("Device is under high thermal pressure; Maximum Stability automatically backs off to Maximum Efficiency for ZeroX workload.")
        }
        if (config.enableDnd && !canAccessDnd) {
            missingPerms.add("Do Not Disturb Access")
        }
        if ((config.adjustBrightness != null || config.adjustScreenTimeoutSec != null || config.lockAutoRotate != null) &&
            !canWriteSettings
        ) {
            missingPerms.add("Modify System Settings")
        }
        val compatible = missingPerms.isEmpty() && !severeThermal
        return SavedConfigValidationResult(
            isCompatible = compatible,
            warnings = warnings,
            adjustedMode = adjustedMode,
            requiresPermissions = missingPerms
        )
    }

    fun loadRecentReports(context: Context): List<CommandExecutionReport> = synchronized(lock) {
        try {
            val raw = prefs(context).getString(KEY_REPORTS, null) ?: return emptyList()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val lang = CommandInputLanguage.entries.firstOrNull {
                        it.name == obj.optString("inputLanguage")
                    } ?: CommandInputLanguage.ENGLISH_NATURAL
                    val intent = CommandIntentType.entries.firstOrNull {
                        it.name == obj.optString("parsedIntent")
                    } ?: CommandIntentType.WORK_WITH_GAME_BOOSTER
                    val selectedMode = ZeroXOperatingMode.entries.firstOrNull {
                        it.name == obj.optString("selectedMode")
                    } ?: ZeroXOperatingMode.SMART_ADAPTIVE
                    val effectiveMode = ZeroXOperatingMode.entries.firstOrNull {
                        it.name == obj.optString("effectiveMode")
                    } ?: selectedMode
                    val state = CommandExecutionState.entries.firstOrNull {
                        it.name == obj.optString("executionState")
                    } ?: CommandExecutionState.COMPLETED

                    add(
                        CommandExecutionReport(
                            commandId = obj.optString("commandId"),
                            inputLanguage = lang,
                            rawInput = obj.optString("rawInput"),
                            parsedIntent = intent,
                            targetGameTitle = obj.optString("targetGameTitle"),
                            targetPackageName = obj.optString("targetPackageName").takeIf { it.isNotBlank() },
                            selectedMode = selectedMode,
                            effectiveMode = effectiveMode,
                            executionState = state,
                            requiredCapabilities = emptyList(),
                            requiredPermissions = emptyList(),
                            proposedActions = emptyList(),
                            appliedCount = obj.optInt("appliedCount", 0),
                            verifiedCount = obj.optInt("verifiedCount", 0),
                            skippedCount = obj.optInt("skippedCount", 0),
                            manualOnlyCount = obj.optInt("manualOnlyCount", 0),
                            unsupportedCount = obj.optInt("unsupportedCount", 0),
                            failedCount = obj.optInt("failedCount", 0),
                            verificationSummary = obj.optString("verificationSummary"),
                            restorationStatus = obj.optString("restorationStatus"),
                            unsupportedExplanations = emptyList(),
                            warnings = emptyList(),
                            summaryText = obj.optString("summaryText"),
                            recommendedNavigationTarget = obj.optString("recommendedNavigationTarget").takeIf { it.isNotBlank() },
                            executedAtMs = obj.optLong("executedAtMs", 0L)
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun recordReport(context: Context, report: CommandExecutionReport): List<CommandExecutionReport> = synchronized(lock) {
        val current = loadRecentReports(context).toMutableList()
        current.removeAll { it.commandId == report.commandId }
        current.add(0, report)
        val bounded = current.take(MAX_RECENT_REPORTS)
        try {
            val arr = JSONArray()
            bounded.forEach { r ->
                arr.put(
                    JSONObject().apply {
                        put("commandId", r.commandId)
                        put("inputLanguage", r.inputLanguage.name)
                        put("rawInput", r.rawInput)
                        put("parsedIntent", r.parsedIntent.name)
                        put("targetGameTitle", r.targetGameTitle)
                        put("targetPackageName", r.targetPackageName ?: "")
                        put("selectedMode", r.selectedMode.name)
                        put("effectiveMode", r.effectiveMode.name)
                        put("executionState", r.executionState.name)
                        put("appliedCount", r.appliedCount)
                        put("verifiedCount", r.verifiedCount)
                        put("skippedCount", r.skippedCount)
                        put("manualOnlyCount", r.manualOnlyCount)
                        put("unsupportedCount", r.unsupportedCount)
                        put("failedCount", r.failedCount)
                        put("verificationSummary", r.verificationSummary)
                        put("restorationStatus", r.restorationStatus)
                        put("summaryText", r.summaryText)
                        put("recommendedNavigationTarget", r.recommendedNavigationTarget ?: "")
                        put("executedAtMs", r.executedAtMs)
                    }
                )
            }
            prefs(context).edit().putString(KEY_REPORTS, arr.toString()).apply()
        } catch (_: Throwable) {}
        bounded
    }

    fun buildSuggestions(
        query: String,
        history: List<CommandHistoryEntry>,
        knownGames: List<GameProfile>,
        thermalSeverity: ProtectionSeverity,
        lowEndActive: Boolean
    ): List<CommandSuggestion> {
        val q = query.trim().lowercase(Locale.US)
        val firstGame = knownGames.firstOrNull { it.isInLibrary }?.name ?: "Free Fire MAX"

        val presets = mutableListOf(
            CommandSuggestion(
                label = "Python Master Booster",
                commandText = "zerox.work_with_game_booster(\"$firstGame\")\nzerox.set_mode(\"balanced\")\nzerox.enable_thermal_guard(True)\nzerox.execute()",
                language = CommandInputLanguage.PYTHON_SYNTAX,
                description = "Full device check + reversible preparation for $firstGame"
            ),
            CommandSuggestion(
                label = "Java Master Booster",
                commandText = "ZeroX.workWithGameBooster(\"$firstGame\");\nZeroX.setMode(\"MAXIMUM_STABILITY\");\nZeroX.enableThermalGuard(true);\nZeroX.execute();",
                language = CommandInputLanguage.JAVA_SYNTAX,
                description = "Maximum stability session orchestration with DND & thermal guard"
            ),
            CommandSuggestion(
                label = "English Thermal & Stability",
                commandText = "Prepare my phone for $firstGame. Prioritize stable performance, reduce unnecessary background work and protect my phone from overheating.",
                language = CommandInputLanguage.ENGLISH_NATURAL,
                description = "Multi-goal natural English preparation"
            ),
            CommandSuggestion(
                label = "Analyze & Recommend",
                commandText = "Analyze my device, check its gaming capabilities, inspect thermal conditions and prepare the best compatible gaming configuration.",
                language = CommandInputLanguage.ENGLISH_NATURAL,
                description = "Device IQ, FPS intelligence, and Smart Adaptive setup"
            ),
            CommandSuggestion(
                label = "Live Ping & Jitter",
                commandText = "Check network ping and jitter stability",
                language = CommandInputLanguage.ENGLISH_NATURAL,
                description = "Runs real TCP latency & stability check"
            ),
            CommandSuggestion(
                label = "Restore & End Session",
                commandText = "zerox.restore_settings()",
                language = CommandInputLanguage.PYTHON_SYNTAX,
                description = "Restore original DND, brightness, timeout, and rotation via SessionRestorationCoordinator"
            )
        )

        if (lowEndActive || thermalSeverity != ProtectionSeverity.SAFE) {
            presets.add(
                0,
                CommandSuggestion(
                    label = if (thermalSeverity != ProtectionSeverity.SAFE) "Thermal Safe Low-Resource" else "2–4 GB Low-Resource Prep",
                    commandText = "Prepare a low-resource gaming session for $firstGame while keeping thermal protection active.",
                    language = CommandInputLanguage.ENGLISH_NATURAL,
                    description = "Contextual suggestion for current RAM/thermal state"
                )
            )
        }

        val historySuggestions = history.take(4).map { h ->
            CommandSuggestion(
                label = "Recent: ${h.primaryIntent.label}",
                commandText = h.rawCommand,
                language = h.language,
                description = h.targetGameTitle?.let { "Target: $it" } ?: "Previously executed"
            )
        }

        val all = (historySuggestions + presets).distinctBy { it.commandText.trim() }
        if (q.isEmpty()) return all.take(6)

        val filtered = all.filter {
            it.label.lowercase(Locale.US).contains(q) ||
                it.commandText.lowercase(Locale.US).contains(q) ||
                it.description.lowercase(Locale.US).contains(q)
        }
        return if (filtered.isNotEmpty()) filtered.take(6) else presets.take(4)
    }

    @VisibleForTesting
    internal fun resetForTesting(context: Context) {
        synchronized(lock) {
            try {
                prefs(context).edit().clear().commit()
            } catch (_: Throwable) {}
        }
    }
}
