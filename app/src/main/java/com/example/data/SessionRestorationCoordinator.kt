package com.example.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.example.service.GamingOverlayService
import com.example.smartgaming.SmartGamingManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Single documented restoration and session-teardown owner for ZeroX Boost.
 *
 * All full-session and recovery restorations route through [restoreAllSessionSettings],
 * which delegates to [DeviceControlEngine.restoreOriginalSettingsDetailed] under
 * [SystemSettingsLock.mutex] so the deterministic order is strictly enforced:
 *
 * 1. Quick Boost reversible overrides (`QuickBoostEngine.restoreIfActive` under `engineLock`)
 * 2. DeviceControlEngine system settings (skipping any setting manually modified by the user)
 * 3. Wi-Fi low-latency lock release
 * 4. Room `SavedSystemStateEntity` baseline cleanup (only after all authorized settings are handled)
 *
 * Lock acquisition order (Stage 5 contract):
 * `SystemSettingsLock.mutex` (outer, suspending) -> `SystemSettingsLock.engineLock` (inner, synchronized).
 */
object SessionRestorationCoordinator {

    @VisibleForTesting
    internal var standaloneDispatcher: CoroutineDispatcher = Dispatchers.IO

    // Detached scope used only when End Session is triggered with no active ViewModel collector
    // (e.g., Activity/ViewModel destroyed while the overlay service remained visible).
    private val standaloneScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Restores all active Quick Boost overrides and Room-persisted [DeviceControlEngine] baseline
     * settings in a single serialized transaction. Idempotent across repeated or concurrent calls.
     */
    suspend fun restoreAllSessionSettings(
        context: Context,
        database: GameBoostDatabase
    ): RestoreResult {
        val appContext = context.applicationContext
        OverlayPreferences.update(appContext) {
            it.copy(edgeTouchGuardEnabled = false, edgeTouchGuardManualConfirmed = false)
        }
        val result = DeviceControlEngine.restoreOriginalSettingsDetailed(appContext, database)
        GamePreparationManager.onSessionRestored(appContext, result)
        return result
    }

    /**
     * Ends an active session and restores all settings when no [com.example.viewmodel.GameBoostViewModel]
     * collector is available to handle the overlay's End Session action, or during cold-start recovery
     * after simulated/actual process or service death.
     */
    suspend fun endSessionStandalone(
        context: Context,
        database: GameBoostDatabase = GameBoostDatabase.getDatabase(context.applicationContext)
    ): RestoreResult {
        val appContext = context.applicationContext
        OverlayPreferences.update(appContext) {
            it.copy(edgeTouchGuardEnabled = false, edgeTouchGuardManualConfirmed = false)
        }
        GamingOverlayService.setViewModelTelemetryActive(false)
        GamingOverlayService.stopOverlay(appContext)
        return if (SmartGamingManager.autopilotState.value.isSessionActive) {
            SmartGamingManager.stopSmartGamingSession(appContext, database)
        } else {
            restoreAllSessionSettings(appContext, database)
        }
    }

    /**
     * Launches [endSessionStandalone] on a detached supervisor scope so service teardown
     * (`serviceScope.cancel()` in `onDestroy()`) cannot abort an in-flight restoration.
     */
    fun launchEndSessionStandalone(
        context: Context,
        database: GameBoostDatabase = GameBoostDatabase.getDatabase(context.applicationContext)
    ): Job {
        val appContext = context.applicationContext
        return standaloneScope.launch(standaloneDispatcher) {
            endSessionStandalone(appContext, database)
        }
    }
}
