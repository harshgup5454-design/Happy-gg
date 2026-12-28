package com.example.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import com.example.data.AdaptivePolicy
import com.example.data.AdaptivePolicyEngine
import com.example.data.DeviceCapabilityProbe
import com.example.data.DeviceControlEngine
import com.example.data.DeviceMonitor
import com.example.data.DeviceStats
import com.example.data.GameBoostDatabase
import com.example.data.GamingProtectionEngine
import com.example.data.LowEndModeManager
import com.example.data.NetworkMonitor
import com.example.data.OverlayConfig
import com.example.data.OverlayPreferences
import com.example.data.ProfileType
import com.example.data.ProtectionSeverity
import com.example.data.SessionRestorationCoordinator
import com.example.data.SystemSettingsLock
import com.example.data.ThermalMonitor
import com.example.data.ThermalSnapshot
import com.example.data.ZeroXWorkloadCounters
import com.example.smartgaming.SmartGamingManager
import com.example.ui.components.GamingSidebarContent
import com.example.ui.theme.GameBoostTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

data class OverlayStartResult(
    val started: Boolean,
    val reason: String
)

data class SafeWindowBounds(
    val widthPx: Int,
    val heightPx: Int,
    val safeLeftPx: Int,
    val safeTopPx: Int,
    val safeRightPx: Int,
    val safeBottomPx: Int
)

internal enum class HudPollingMode {
    SUSPENDED,
    COMPACT_PILL,
    FULL_SIDEBAR
}

private data class HudAutopilotSlice(
    val isSessionActive: Boolean,
    val isAutopilotEnabled: Boolean,
    val activeProfile: ProfileType,
    val targetGameTitle: String,
    val isLowBatteryBackoffActive: Boolean
)

class GamingOverlayService : Service(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    private var windowManager: WindowManager? = null
    private var rootContainer: OverlayTouchContainer? = null
    private var composeView: ComposeView? = null
    private var crosshairView: CrosshairOverlayView? = null
    private var leftEdgeGuardView: EdgeGuardStripView? = null
    private var rightEdgeGuardView: EdgeGuardStripView? = null
    private var isForegroundStarted = false
    private var collapseWindowJob: Job? = null
    private var telemetryPollingJob: Job? = null
    private var sessionTimerJob: Job? = null
    private var brightnessWriteJob: Job? = null
    private var screenStateReceiver: BroadcastReceiver? = null
    private var thermalCallback: ((Int, String) -> Unit)? = null
    private var currentAdaptivePolicy: AdaptivePolicy? = null
    private var lastNotifiedThermalSeverity: ProtectionSeverity = ProtectionSeverity.SAFE
    private var lastNotificationAssistKey: Boolean? = null
    private val sessionTimer = ElapsedSessionTimer()

    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        val detail = "${throwable.javaClass.simpleName}: ${throwable.message ?: "Unexpected overlay error"}"
        logEvent("Handled overlay coroutine exception: $detail")
        _lastOverlayError.value = "Floating sidebar stopped due to an error ($detail)."
        _isServiceRunning.value = false
        _isSessionOwnedOverlay.value = false
        _isSidebarExpanded.value = false
        val cleanBlock = Runnable {
            detachOverlayViewsSafely()
            stopForegroundSafely()
            stopSelf()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanBlock.run()
        } else {
            Handler(Looper.getMainLooper()).post(cleanBlock)
        }
    }

    private val serviceScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob() + coroutineExceptionHandler)

    private var isSidebarOpen by mutableStateOf(false)
    private var isCompactMode by mutableStateOf(false)
    private var isScreenInteractive by mutableStateOf(true)
    private var isLowBatteryBackoff by mutableStateOf(false)
    private var isSystemLowMemory by mutableStateOf(false)
    private var savedHandleYOffsetPx = 0
    private var sessionSeconds by mutableStateOf(0L)
    private var isTimerRunning by mutableStateOf(true)
    private var isAimTrainerQueued by mutableStateOf(false)
    private var aimTrainerStatusHint by mutableStateOf<String?>(null)
    private var canWriteSettings by mutableStateOf(false)
    private var currentBrightnessLevel by mutableStateOf(128)

    private var memoryUsage by mutableStateOf(0)
    private var availMemory by mutableStateOf(0f)
    private var batteryTemp by mutableStateOf(0f)
    private var batteryLevel by mutableStateOf(100)
    private var isCharging by mutableStateOf(false)
    private var thermalStatus by mutableStateOf("Normal")
    private var thermalHeadroom by mutableStateOf(-1f)
    private var pingMs by mutableStateOf(-1)
    private var jitterMs by mutableStateOf(0)
    private var packetLossPercent by mutableStateOf(0)
    private var isNetworkConnected by mutableStateOf(true)
    private var connectionType by mutableStateOf("Wi-Fi")
    private var wifiBandLabel by mutableStateOf<String?>(null)
    private var refreshRateHz by mutableStateOf(60f)
    private var protectionAlertHeadline by mutableStateOf<String?>(null)

    companion object {
        const val TAG = "GameBoostOverlay"
        const val NOTIFICATION_CHANNEL_ID = "gameboost_overlay_service_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START_OVERLAY = "com.example.action.START_OVERLAY"
        const val ACTION_DISABLE_ASSIST_TOOLS = "com.example.action.DISABLE_ASSIST_TOOLS"
        const val EXTRA_AUTO_STARTED_BY_SESSION = "extra_auto_started_by_session"

        const val EXTRA_TARGET_ROUTE = "extra_target_route"
        const val EXTRA_AIM_TAB = "extra_aim_tab"
        const val ROUTE_NETWORK = "network"
        const val ROUTE_AIM = "aim"
        const val AIM_TAB_CALCULATOR = 1
        const val AIM_TAB_TRAINER = 3
        internal const val AUTO_PING_MIN_INTERVAL_MS = 60_000L

        internal fun resolvePollingMode(
            isSidebarOpen: Boolean,
            isCompactMode: Boolean,
            isLifecycleResumed: Boolean,
            isScreenInteractive: Boolean
        ): HudPollingMode {
            if (!isSidebarOpen || !isLifecycleResumed || !isScreenInteractive) {
                return HudPollingMode.SUSPENDED
            }
            return if (isCompactMode) HudPollingMode.COMPACT_PILL else HudPollingMode.FULL_SIDEBAR
        }

        internal fun shouldRunAutoPingProbe(
            alertsEnabled: Boolean,
            isSidebarOpen: Boolean,
            lastRefreshElapsedMs: Long,
            nowElapsedMs: Long,
            isScreenInteractive: Boolean = true,
            isLowBatteryBackoff: Boolean = false
        ): Boolean {
            if (!alertsEnabled || !isSidebarOpen || !isScreenInteractive || isLowBatteryBackoff) return false
            if (lastRefreshElapsedMs <= 0L) return true
            return (nowElapsedMs - lastRefreshElapsedMs) >= AUTO_PING_MIN_INTERVAL_MS
        }

        /**
         * Resolves HUD telemetry polling delay while honoring the active profile's configured
         * monitoring interval (20s / 30s / 45s) and applying automatic backoff during Battery Saver
         * or low battery.
         */
        internal fun resolvePollingDelayMs(
            mode: HudPollingMode,
            profileIntervalMs: Long,
            isLowBatteryBackoff: Boolean
        ): Long {
            val profileBounded = profileIntervalMs.coerceIn(15_000L, 60_000L)
            if (isLowBatteryBackoff) {
                return when (mode) {
                    HudPollingMode.COMPACT_PILL -> maxOf(profileBounded, 60_000L).coerceAtMost(90_000L)
                    else -> maxOf(profileBounded, 45_000L).coerceAtMost(90_000L)
                }
            }
            return when (mode) {
                HudPollingMode.COMPACT_PILL -> maxOf(profileBounded, 20_000L)
                else -> profileBounded
            }
        }

        /**
         * Reduces Compose overlay redraws caused by 1 Hz timer updates when displaying the compact
         * pill or while low-battery backoff is active.
         */
        internal fun resolveSessionTimerTickMs(
            mode: HudPollingMode,
            isLowBatteryBackoff: Boolean
        ): Long = when {
            mode == HudPollingMode.COMPACT_PILL && isLowBatteryBackoff -> 10_000L
            mode == HudPollingMode.COMPACT_PILL -> 5_000L
            isLowBatteryBackoff -> 5_000L
            else -> 1_000L
        }

        private val _isServiceRunning = MutableStateFlow(false)
        val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

        private val _isSessionOwnedOverlay = MutableStateFlow(false)
        val isSessionOwnedOverlay: StateFlow<Boolean> = _isSessionOwnedOverlay.asStateFlow()

        private val _isSidebarExpanded = MutableStateFlow(false)
        val isSidebarExpanded: StateFlow<Boolean> = _isSidebarExpanded.asStateFlow()

        private val _lastOverlayError = MutableStateFlow<String?>(null)
        val lastOverlayError: StateFlow<String?> = _lastOverlayError.asStateFlow()

        private val _isAppInForeground = MutableStateFlow(false)
        val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

        private val _verifiedForegroundPackage = MutableStateFlow<String?>(null)
        val verifiedForegroundPackage: StateFlow<String?> = _verifiedForegroundPackage.asStateFlow()

        private val _pendingAimTrainerOnReturn = MutableStateFlow(false)
        val pendingAimTrainerOnReturn: StateFlow<Boolean> = _pendingAimTrainerOnReturn.asStateFlow()

        private val _isViewModelTelemetryActive = MutableStateFlow(false)
        val isViewModelTelemetryActive: StateFlow<Boolean> = _isViewModelTelemetryActive.asStateFlow()

        interface SessionLifecycleListener {
            fun onOverlayHideHudRequested()
            fun onOverlayEndSessionRequested()
        }

        private val listenerLock = Any()
        private var sessionLifecycleListenerRef: WeakReference<SessionLifecycleListener>? = null

        fun registerSessionLifecycleListener(listener: SessionLifecycleListener) {
            synchronized(listenerLock) {
                sessionLifecycleListenerRef = WeakReference(listener)
            }
        }

        fun unregisterSessionLifecycleListener(listener: SessionLifecycleListener) {
            synchronized(listenerLock) {
                if (sessionLifecycleListenerRef?.get() === listener) {
                    sessionLifecycleListenerRef = null
                }
            }
        }

        private fun currentSessionLifecycleListener(): SessionLifecycleListener? =
            synchronized(listenerLock) { sessionLifecycleListenerRef?.get() }

        @androidx.annotation.VisibleForTesting
        internal var forceStandaloneEndSessionForTesting: Boolean = false

        fun setViewModelTelemetryActive(active: Boolean) {
            _isViewModelTelemetryActive.value = active
        }

        private const val MAX_DIAGNOSTIC_LOG_ENTRIES = 35
        private val diagnosticLogLock = Any()
        private val diagnosticLogBuffer = ArrayDeque<String>(MAX_DIAGNOSTIC_LOG_ENTRIES)
        private val _diagnosticLogs = MutableStateFlow<List<String>>(emptyList())
        val diagnosticLogs: StateFlow<List<String>> = _diagnosticLogs.asStateFlow()

        private val timeFormatThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
        }

        fun logEvent(message: String) {
            if (BuildConfig.DEBUG) {
                Log.d(TAG, message)
            }
            val stamp = timeFormatThreadLocal.get()?.format(Date()).orEmpty()
            val entry = "[$stamp] $message"
            val snapshot = synchronized(diagnosticLogLock) {
                diagnosticLogBuffer.addFirst(entry)
                while (diagnosticLogBuffer.size > MAX_DIAGNOSTIC_LOG_ENTRIES) {
                    diagnosticLogBuffer.removeLast()
                }
                diagnosticLogBuffer.toList()
            }
            _diagnosticLogs.value = snapshot
        }

        fun setAppForeground(inForeground: Boolean) {
            _isAppInForeground.value = inForeground
            if (inForeground) {
                _verifiedForegroundPackage.value = null
            }
        }

        fun setVerifiedForegroundPackage(packageName: String?) {
            _verifiedForegroundPackage.value = packageName?.trim()?.takeIf { it.isNotEmpty() }
        }

        fun disableAssistToolsQuick(context: Context) {
            val appContext = context.applicationContext
            OverlayPreferences.update(appContext) {
                it.copy(
                    edgeTouchGuardEnabled = false,
                    edgeTouchGuardManualConfirmed = false,
                    crosshairEnabled = false
                )
            }
            logEvent("Assist tools (Edge Guard & Crosshair) quick-disabled")
        }

        fun clearLastOverlayError() {
            _lastOverlayError.value = null
        }

        fun consumePendingAimTrainerOnReturn(): Boolean {
            val wasPending = _pendingAimTrainerOnReturn.value
            _pendingAimTrainerOnReturn.value = false
            return wasPending
        }

        fun startOverlay(
            context: Context,
            autoStartedBySession: Boolean = false
        ): OverlayStartResult {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                val msg = "Allow Display Over Other Apps permission to show the floating sidebar."
                logEvent("Overlay start blocked: SYSTEM_ALERT_WINDOW permission denied")
                _lastOverlayError.value = msg
                return OverlayStartResult(false, msg)
            }

            // Prevent duplicate service start calls if overlay is already active
            if (_isServiceRunning.value) {
                logEvent("Overlay start skipped duplicate request (already running, sessionAuto=$autoStartedBySession)")
                _lastOverlayError.value = null
                return OverlayStartResult(true, "Floating sidebar is already active")
            }

            _lastOverlayError.value = null
            if (autoStartedBySession) {
                _isSessionOwnedOverlay.value = true
            }

            val intent = Intent(context, GamingOverlayService::class.java).apply {
                action = ACTION_START_OVERLAY
                putExtra(EXTRA_AUTO_STARTED_BY_SESSION, autoStartedBySession)
            }

            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                logEvent("Overlay foreground service start requested (sessionAuto=$autoStartedBySession)")
                OverlayStartResult(true, "Overlay start requested")
            } catch (t: Throwable) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && t is ForegroundServiceStartNotAllowedException) {
                    val msg = "Android blocked starting the overlay from the background. Open ZeroX Boost to start the floating sidebar."
                    logEvent("ForegroundServiceStartNotAllowedException: ${t.message}")
                    _isSessionOwnedOverlay.value = false
                    _lastOverlayError.value = msg
                    return OverlayStartResult(false, msg)
                }
                if (_isAppInForeground.value || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    try {
                        context.startService(intent)
                        logEvent("Overlay started via standard startService fallback")
                        OverlayStartResult(true, "Overlay started as foreground-bound service")
                    } catch (t2: Throwable) {
                        val msg = "Failed to start overlay service: ${t2.javaClass.simpleName}: ${t2.message}"
                        logEvent(msg)
                        _isSessionOwnedOverlay.value = false
                        _lastOverlayError.value = msg
                        OverlayStartResult(false, msg)
                    }
                } else {
                    val msg = "Failed to start overlay service: ${t.javaClass.simpleName}: ${t.message}"
                    logEvent(msg)
                    _isSessionOwnedOverlay.value = false
                    _lastOverlayError.value = msg
                    OverlayStartResult(false, msg)
                }
            }
        }

        fun stopAutoStartedOverlay(context: Context) {
            if (_isSessionOwnedOverlay.value) {
                logEvent("Stopping session-started overlay service cleanly")
                stopOverlay(context)
            }
        }

        fun stopOverlay(context: Context) {
            _isSessionOwnedOverlay.value = false
            _isSidebarExpanded.value = false
            try {
                context.stopService(Intent(context, GamingOverlayService::class.java))
            } catch (t: Throwable) {
                logEvent("Failed to stop overlay service: ${t.message}")
            }
        }

        /**
         * Called when the user explicitly turns OFF the floating sidebar switch/stop button
         * inside Settings, Dashboard, or Gaming Session screens. If the overlay was auto-started
         * by an active gaming session, ends that session cleanly so ads and system settings
         * recover instead of remaining orphaned; otherwise stops only the overlay service.
         */
        fun stopOverlayFromUserControl(context: Context): Job? {
            val appContext = context.applicationContext
            clearLastOverlayError()
            return if (_isSessionOwnedOverlay.value) {
                requestEndSession(appContext)
            } else {
                stopOverlay(appContext)
                null
            }
        }

        /**
         * Hides the floating HUD and pauses unnecessary polling without ending the active gaming
         * session or restoring Quick Boost / DeviceControlEngine system settings.
         */
        fun requestHideHud(context: Context) {
            logEvent("Hide HUD requested -> stopping overlay while preserving active session & settings")
            currentSessionLifecycleListener()?.onOverlayHideHudRequested()
            stopOverlay(context.applicationContext)
        }

        /**
         * Requests a full End Session from the overlay. Routes to the active ViewModel listener
         * when available (so the final benchmark report is saved); otherwise executes restoration
         * via [SessionRestorationCoordinator.launchEndSessionStandalone] on a detached scope so
         * service teardown cannot abort settings recovery.
         */
        fun requestEndSession(context: Context): Job? {
            val appContext = context.applicationContext
            logEvent("End Session requested from overlay")
            stopOverlay(appContext)
            val listener = if (forceStandaloneEndSessionForTesting) null else currentSessionLifecycleListener()
            return if (listener != null) {
                listener.onOverlayEndSessionRequested()
                null
            } else {
                logEvent("No active ViewModel listener -> running standalone restoration")
                SessionRestorationCoordinator.launchEndSessionStandalone(appContext)
            }
        }

        internal fun clampHandleY(desiredY: Int, bounds: SafeWindowBounds, handleHeightPx: Int): Int {
            val usableHalf = ((bounds.heightPx - bounds.safeTopPx - bounds.safeBottomPx - handleHeightPx) / 2)
                .coerceAtLeast(100)
            return desiredY.coerceIn(-usableHalf, usableHalf)
        }

        internal fun isBlockedSystemOrLauncherPackage(packageName: String?, selfPkg: String): Boolean {
            if (packageName.isNullOrBlank()) return true
            val pkg = packageName.trim()
            if (pkg == selfPkg || pkg == "com.example" || pkg == "com.aistudio.gameboost.gmqxw") return true
            if (pkg == "com.android.systemui" || pkg.startsWith("com.android.systemui.")) return true
            if (pkg == "com.android.settings" ||
                pkg.endsWith(".settings", ignoreCase = true) ||
                pkg.contains("packageinstaller", ignoreCase = true) ||
                pkg.contains("permissioncontroller", ignoreCase = true)
            ) return true
            if (pkg.contains("launcher", ignoreCase = true) ||
                pkg == "com.miui.home" ||
                pkg == "com.oppo.launcher" ||
                pkg == "com.sec.android.app.launcher" ||
                pkg == "com.huawei.android.launcher" ||
                pkg == "com.android.launcher3"
            ) return true
            return false
        }

        internal fun isKnownGameOrExternalApp(foregroundPkg: String?, selfPkg: String): Boolean {
            return !isBlockedSystemOrLauncherPackage(foregroundPkg, selfPkg)
        }

        internal fun shouldAttachCrosshairWindow(
            config: OverlayConfig,
            isAppInForeground: Boolean,
            isSessionActive: Boolean,
            targetGamePackage: String,
            verifiedForegroundPackage: String?,
            selfPackage: String
        ): Boolean {
            if (!config.crosshairEnabled) return false
            if (isAppInForeground) return false
            if (!isSessionActive) return false
            if (isBlockedSystemOrLauncherPackage(targetGamePackage, selfPackage)) return false
            if (!verifiedForegroundPackage.isNullOrBlank() &&
                isBlockedSystemOrLauncherPackage(verifiedForegroundPackage, selfPackage)
            ) return false
            return true
        }

        internal fun shouldAttachEdgeGuardWindows(
            config: OverlayConfig,
            isAppInForeground: Boolean,
            isSessionActive: Boolean,
            targetGamePackage: String,
            verifiedForegroundPackage: String?,
            selfPackage: String
        ): Boolean {
            if (!config.edgeTouchGuardEnabled) return false
            if (isAppInForeground) return false
            if (!isSessionActive) return false
            if (isBlockedSystemOrLauncherPackage(targetGamePackage, selfPackage)) return false

            // Blocked system/launcher packages never get Edge Guard
            if (!verifiedForegroundPackage.isNullOrBlank() &&
                isBlockedSystemOrLauncherPackage(verifiedForegroundPackage, selfPackage)
            ) {
                return false
            }

            // Case A: Verified foreground package matches target game
            if (!verifiedForegroundPackage.isNullOrBlank() && verifiedForegroundPackage == targetGamePackage) {
                return true
            }

            // Case B: Explicit manual user-controlled activation during an active game session
            // (Used when foreground package verification is unavailable without privileged permissions)
            if (config.edgeTouchGuardManualConfirmed) {
                return true
            }

            // If manual activation is not explicitly confirmed and foreground is not verified, keep off
            return false
        }

        @androidx.annotation.VisibleForTesting
        internal var testWindowManagerOverride: WindowManager? = null
    }

    @androidx.annotation.VisibleForTesting
    internal fun attachedRootForTesting(): android.view.View? = rootContainer

    @androidx.annotation.VisibleForTesting
    internal fun hasCrosshairWindowForTesting(): Boolean = crosshairView != null

    @androidx.annotation.VisibleForTesting
    internal fun hasEdgeGuardWindowsForTesting(): Boolean = leftEdgeGuardView != null || rightEdgeGuardView != null

    @androidx.annotation.VisibleForTesting
    internal fun crosshairLayoutParamsForTesting(): WindowManager.LayoutParams? =
        crosshairView?.layoutParams as? WindowManager.LayoutParams

    @androidx.annotation.VisibleForTesting
    internal fun isSessionTimerTickActiveForTesting(): Boolean = sessionTimerJob?.isActive == true

    @androidx.annotation.VisibleForTesting
    internal fun isTelemetryPollingActiveForTesting(): Boolean = telemetryPollingJob?.isActive == true

    @androidx.annotation.VisibleForTesting
    internal fun sessionSecondsForTesting(): Long = sessionSeconds

    @androidx.annotation.VisibleForTesting
    internal fun expandSidebarForTesting() = openSidebar()

    @androidx.annotation.VisibleForTesting
    internal fun collapseSidebarForTesting() = closeSidebar()

    @androidx.annotation.VisibleForTesting
    internal fun currentPollingModeForTesting(): HudPollingMode = currentPollingMode()

    @androidx.annotation.VisibleForTesting
    internal fun onScreenInteractiveChangedForTesting(interactive: Boolean) =
        handleScreenInteractiveChanged(interactive)

    @androidx.annotation.VisibleForTesting
    internal fun setCompactModeForTesting(compact: Boolean) {
        isCompactMode = compact
        reconcileAdaptivePolling()
    }

    @androidx.annotation.VisibleForTesting
    internal fun isSystemLowMemoryForTesting(): Boolean = isSystemLowMemory

    @androidx.annotation.VisibleForTesting
    internal fun currentAdaptivePolicyForTesting(): AdaptivePolicy? = currentAdaptivePolicy

    override fun onCreate() {
        super.onCreate()
        ThermalMonitor.registerThermalListener(applicationContext)
        OverlayPreferences.load(applicationContext)
        isCompactMode = OverlayPreferences.config.value.defaultCompactMode
        logEvent("OverlayService onCreate() started (SDK ${Build.VERSION.SDK_INT}, OEM ${Build.MANUFACTURER})")

        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        // Start foreground notification first to satisfy Android 8..15 FGS startup contract
        if (!createNotificationChannelAndStartForeground()) {
            logEvent("Foreground service start failed; stopping overlay safely.")
            _lastOverlayError.value = "Could not start the floating sidebar notification."
            _isServiceRunning.value = false
            _isSessionOwnedOverlay.value = false
            _isSidebarExpanded.value = false
            stopSelf()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            logEvent("Overlay permission missing in onCreate -> stopping safely.")
            _lastOverlayError.value = "Display Over Other Apps permission is off."
            _isServiceRunning.value = false
            _isSessionOwnedOverlay.value = false
            _isSidebarExpanded.value = false
            stopForegroundSafely()
            stopSelf()
            return
        }

        if (!showOverlayTrigger()) {
            _isServiceRunning.value = false
            _isSessionOwnedOverlay.value = false
            _isSidebarExpanded.value = false
            stopForegroundSafely()
            stopSelf()
            return
        }

        _isSidebarExpanded.value = false
        _isServiceRunning.value = true
        _lastOverlayError.value = null
        if (DeviceCapabilityProbe.getCachedProfile() == null) {
            serviceScope.launch(Dispatchers.IO) {
                try {
                    DeviceCapabilityProbe.probe(applicationContext)
                } catch (_: Throwable) {}
            }
        }
        syncAssistOverlayWindows(OverlayPreferences.config.value)
        serviceScope.launch {
            combine(
                OverlayPreferences.config,
                _isAppInForeground,
                SmartGamingManager.autopilotState
                    .map { it.isSessionActive to it.targetGamePackage }
                    .distinctUntilChanged(),
                _verifiedForegroundPackage
            ) { config, _, _, _ -> config }
                .collect { config ->
                    syncAssistOverlayWindows(config)
                    updateForegroundNotification(config)
                }
        }
        serviceScope.launch {
            _isAppInForeground.collect { inForeground ->
                if (inForeground && isAimTrainerQueued) {
                    isAimTrainerQueued = false
                    aimTrainerStatusHint = null
                    _pendingAimTrainerOnReturn.value = false
                    launchMainDestination(ROUTE_AIM, AIM_TAB_TRAINER)
                }
            }
        }
        isScreenInteractive = (getSystemService(POWER_SERVICE) as? PowerManager)?.isInteractive ?: true
        registerScreenStateReceiver()

        sessionTimer.start()
        syncSessionTimerDisplay()
        // Adaptive HUD 2.0: timer ticks & telemetry polling start only when HUD is visible and screen is interactive
        reconcileAdaptivePolling()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISABLE_ASSIST_TOOLS) {
            disableAssistToolsQuick(applicationContext)
            syncAssistOverlayWindows(OverlayPreferences.config.value)
            updateForegroundNotification(OverlayPreferences.config.value)
            return START_NOT_STICKY
        }

        // Ensure foreground contract is fulfilled if onStartCommand fires after service reset or restart
        if (!isForegroundStarted) {
            if (!createNotificationChannelAndStartForeground()) {
                logEvent("Foreground start failed in onStartCommand -> stopping safely.")
                _lastOverlayError.value = "Unable to keep the floating sidebar active."
                _isServiceRunning.value = false
                _isSessionOwnedOverlay.value = false
                _isSidebarExpanded.value = false
                stopSelf()
                return START_NOT_STICKY
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            logEvent("SYSTEM_ALERT_WINDOW missing in onStartCommand -> stopping.")
            _isServiceRunning.value = false
            _isSessionOwnedOverlay.value = false
            _isSidebarExpanded.value = false
            detachOverlayViewsSafely()
            stopForegroundSafely()
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.hasExtra(EXTRA_AUTO_STARTED_BY_SESSION) == true &&
            intent.getBooleanExtra(EXTRA_AUTO_STARTED_BY_SESSION, false) &&
            !_isServiceRunning.value
        ) {
            _isSessionOwnedOverlay.value = true
        }

        if (rootContainer == null) {
            if (!showOverlayTrigger()) {
                _isServiceRunning.value = false
                _isSessionOwnedOverlay.value = false
                _isSidebarExpanded.value = false
                stopForegroundSafely()
                stopSelf()
                return START_NOT_STICKY
            }
            _isSidebarExpanded.value = false
            _isServiceRunning.value = true
        }

        return START_NOT_STICKY
    }

    private fun resolveOverlayUiContext(): Context {
        val visualContext: Context = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val displayManager = getSystemService(DisplayManager::class.java)
                val defaultDisplay = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && defaultDisplay != null) {
                    createWindowContext(
                        defaultDisplay,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        null
                    )
                } else {
                    val displayCtx = if (defaultDisplay != null) createDisplayContext(defaultDisplay) else this
                    displayCtx.createWindowContext(
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        null
                    )
                }
            } catch (t: Throwable) {
                logEvent("WindowContext fallback triggered: ${t.javaClass.simpleName}: ${t.message}")
                this
            }
        } else {
            this
        }
        return ContextThemeWrapper(visualContext, R.style.Theme_MyApplication)
    }

    private fun buildOverlayNotification(config: OverlayConfig): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("ZeroX Boost Sidebar")
            .setContentText("Tap or swipe the edge handle in-game to open controls.")
            .setSmallIcon(R.drawable.ic_notification_gamepad)
            .setContentIntent(pendingIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (config.edgeTouchGuardEnabled || config.crosshairEnabled) {
            val disableIntent = Intent(this, GamingOverlayService::class.java).apply {
                action = ACTION_DISABLE_ASSIST_TOOLS
            }
            val disablePendingIntent = PendingIntent.getService(
                this,
                1,
                disableIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(
                R.drawable.ic_notification_gamepad,
                "Turn off Edge & Aim",
                disablePendingIntent
            )
        }
        return builder.build()
    }

    private fun updateForegroundNotification(config: OverlayConfig) {
        if (!isForegroundStarted) return
        val assistKey = config.edgeTouchGuardEnabled || config.crosshairEnabled
        if (lastNotificationAssistKey == assistKey) {
            ZeroXWorkloadCounters.overlayNotificationSkips.incrementAndGet()
            return
        }
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, buildOverlayNotification(config))
            lastNotificationAssistKey = assistKey
            ZeroXWorkloadCounters.overlayNotificationUpdates.incrementAndGet()
        } catch (_: Throwable) {}
    }

    private fun createNotificationChannelAndStartForeground(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    "Gaming Sidebar",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps the floating gaming sidebar active during sessions"
                    setShowBadge(false)
                }
                val manager = getSystemService(NotificationManager::class.java)
                manager?.createNotificationChannel(channel)
            }

            val config = OverlayPreferences.config.value
            val notification = buildOverlayNotification(config)

            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            isForegroundStarted = true
            lastNotificationAssistKey = config.edgeTouchGuardEnabled || config.crosshairEnabled
            ZeroXWorkloadCounters.overlayNotificationUpdates.incrementAndGet()
            logEvent("Foreground notification started cleanly (type=$fgsType)")
            true
        } catch (t: Throwable) {
            isForegroundStarted = false
            lastNotificationAssistKey = null
            logEvent("Foreground start exception: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    private fun stopForegroundSafely() {
        lastNotificationAssistKey = null
        if (!isForegroundStarted) return
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        } finally {
            isForegroundStarted = false
        }
    }

    private fun syncSessionTimerDisplay() {
        val elapsed = sessionTimer.elapsedSeconds()
        if (sessionSeconds != elapsed) {
            sessionSeconds = elapsed
        }
    }

    private fun stopSessionTimerTick() {
        sessionTimerJob?.cancel()
        sessionTimerJob = null
    }

    private fun currentPollingMode(): HudPollingMode = resolvePollingMode(
        isSidebarOpen = isSidebarOpen,
        isCompactMode = isCompactMode,
        isLifecycleResumed = lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED),
        isScreenInteractive = isScreenInteractive
    )

    private fun registerScreenStateReceiver() {
        if (screenStateReceiver == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    when (intent?.action) {
                        Intent.ACTION_SCREEN_OFF -> handleScreenInteractiveChanged(false)
                        Intent.ACTION_SCREEN_ON -> handleScreenInteractiveChanged(true)
                        PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> handlePowerSaveModeChanged()
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            try {
                ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                screenStateReceiver = receiver
            } catch (t: Throwable) {
                logEvent("Screen-state receiver registration skipped: ${t.javaClass.simpleName}")
            }
        }
        registerThermalStatusListenerSafely()
    }

    private fun handlePowerSaveModeChanged() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val powerSave = try { pm?.isPowerSaveMode == true } catch (_: Throwable) { false }
        val backoff = SmartGamingManager.evaluateLowBatteryBackoff(
            batteryLevelPercent = batteryLevel,
            isPowerSaveMode = powerSave
        )
        if (isLowBatteryBackoff != backoff.isActive) {
            isLowBatteryBackoff = backoff.isActive
            if (backoff.isActive && DeviceControlEngine.releaseWifiLockIfHeld()) {
                logEvent("Released ZeroX Wi-Fi low-latency lock due to low-battery / Battery Saver backoff")
            }
        }
    }

    private fun registerThermalStatusListenerSafely() {
        if (thermalCallback != null) return
        val cb: (Int, String) -> Unit = { _, label ->
            if (thermalStatus != label) {
                thermalStatus = label
            }
        }
        thermalCallback = cb
        ThermalMonitor.addThermalListenerCallback(cb)
        ThermalMonitor.registerThermalListener(applicationContext)
    }

    private fun unregisterScreenStateReceiverSafely() {
        val receiver = screenStateReceiver
        if (receiver != null) {
            screenStateReceiver = null
            try {
                unregisterReceiver(receiver)
            } catch (_: Throwable) {}
        }
        val cb = thermalCallback
        if (cb != null) {
            thermalCallback = null
            ThermalMonitor.removeThermalListenerCallback(cb)
        }
        ThermalMonitor.unregisterThermalListener(applicationContext)
    }

    private fun handleScreenInteractiveChanged(interactive: Boolean) {
        if (isScreenInteractive == interactive) return
        isScreenInteractive = interactive
        logEvent("Screen interactivity changed: interactive=$interactive")
        reconcileAdaptivePolling()
    }

    private fun reconcileAdaptivePolling() {
        val mode = currentPollingMode()
        if (mode == HudPollingMode.SUSPENDED) {
            stopSessionTimerTick()
            stopTelemetryPolling()
            return
        }
        syncSessionTimerDisplay()
        if (isTimerRunning) {
            startSessionTimerTick()
        } else {
            stopSessionTimerTick()
        }
        if (mode == HudPollingMode.FULL_SIDEBAR) {
            refreshBrightnessStateAsync()
        }
        startTelemetryPolling()
    }

    private fun refreshBrightnessStateAsync() {
        serviceScope.launch {
            try {
                val (allowed, level) = withContext(Dispatchers.IO) {
                    val writable = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                        Settings.System.canWrite(applicationContext)
                    val current = if (writable) {
                        Settings.System.getInt(
                            applicationContext.contentResolver,
                            Settings.System.SCREEN_BRIGHTNESS,
                            currentBrightnessLevel
                        ).coerceIn(1, 255)
                    } else {
                        currentBrightnessLevel
                    }
                    writable to current
                }
                if (canWriteSettings != allowed) canWriteSettings = allowed
                if (allowed && currentBrightnessLevel != level) currentBrightnessLevel = level
            } catch (_: Throwable) {}
        }
    }

    private fun applyUserBrightnessLevel(level: Int) {
        val clamped = level.coerceIn(1, 255)
        if (!canWriteSettings) return
        currentBrightnessLevel = clamped
        brightnessWriteJob?.cancel()
        brightnessWriteJob = serviceScope.launch {
            val writable = withContext(Dispatchers.IO) {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                    Settings.System.canWrite(applicationContext)
            }
            if (!writable) {
                canWriteSettings = false
                return@launch
            }
            DeviceControlEngine.applyManualBrightnessAdjustment(
                context = applicationContext,
                database = GameBoostDatabase.getDatabase(applicationContext),
                mode = Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                level = clamped
            )
        }
    }

    private fun startSessionTimerTick() {
        if (currentPollingMode() == HudPollingMode.SUSPENDED || !isTimerRunning) return
        if (sessionTimerJob?.isActive == true) return
        sessionTimerJob = serviceScope.launch {
            syncSessionTimerDisplay()
            while (isActive && isTimerRunning) {
                val activeMode = currentPollingMode()
                if (activeMode == HudPollingMode.SUSPENDED) break
                delay(resolveSessionTimerTickMs(activeMode, isLowBatteryBackoff))
                syncSessionTimerDisplay()
            }
        }
    }

    @Volatile
    private var lastPingRefreshElapsedMs: Long = 0L

    private fun refreshPingNow(force: Boolean = false) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && lastPingRefreshElapsedMs > 0L && (now - lastPingRefreshElapsedMs) < AUTO_PING_MIN_INTERVAL_MS) {
            return
        }
        lastPingRefreshElapsedMs = now
        serviceScope.launch {
            try {
                val netStats = withContext(Dispatchers.IO) {
                    NetworkMonitor.getNetworkStats(applicationContext)
                }
                isNetworkConnected = netStats.isConnected
                connectionType = netStats.connectionType
                wifiBandLabel = netStats.wifiBandLabel
                if (netStats.isConnected) {
                    val burst = withContext(Dispatchers.IO) { NetworkMonitor.measurePingStability() }
                    pingMs = burst.avgPing
                    jitterMs = burst.jitter
                    packetLossPercent = burst.packetLossPercent
                } else {
                    pingMs = -1
                    jitterMs = 0
                    packetLossPercent = 0
                }
            } catch (_: Exception) {}
        }
    }

    private fun stopTelemetryPolling() {
        telemetryPollingJob?.cancel()
        telemetryPollingJob = null
    }

    private fun startTelemetryPolling() {
        if (currentPollingMode() == HudPollingMode.SUSPENDED) return
        if (telemetryPollingJob?.isActive == true) return
        telemetryPollingJob = serviceScope.launch {
            logEvent("Adaptive HUD telemetry polling started (mode=${currentPollingMode()})")
            while (isActive) {
                val mode = currentPollingMode()
                if (mode == HudPollingMode.SUSPENDED) break
                ZeroXWorkloadCounters.overlayPollIterations.incrementAndGet()
                var loopStats: DeviceStats? = null
                try {
                    val vmOwnsSessionTelemetry = _isViewModelTelemetryActive.value
                    val needsFullSidebar = mode == HudPollingMode.FULL_SIDEBAR
                    val cacheMaxAgeMs = if (vmOwnsSessionTelemetry) 10_000L else 5_000L
                    val stats = withContext(Dispatchers.IO) {
                        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                            Settings.canDrawOverlays(this@GamingOverlayService)
                        if (allowed) {
                            DeviceMonitor.getDeviceStatsCached(
                                context = applicationContext,
                                maxAgeMs = cacheMaxAgeMs,
                                includeThermalHeadroom = needsFullSidebar
                            )
                        } else {
                            null
                        }
                    }
                    if (stats == null) {
                        logEvent("Overlay permission revoked by user. Stopping service safely.")
                        _lastOverlayError.value = "Display Over Other Apps permission was turned off."
                        _isServiceRunning.value = false
                        _isSessionOwnedOverlay.value = false
                        _isSidebarExpanded.value = false
                        detachOverlayViewsSafely()
                        stopForegroundSafely()
                        stopSelf()
                        break
                    }
                    loopStats = stats
                    // Always visible in both Compact Pill and Full Sidebar (update only on change)
                    if (batteryTemp != stats.batteryTemperatureC) batteryTemp = stats.batteryTemperatureC
                    if (batteryLevel != stats.batteryLevelPercent) batteryLevel = stats.batteryLevelPercent
                    if (isCharging != stats.isCharging) isCharging = stats.isCharging
                    if (thermalStatus != stats.powerManagerThermalStatus) thermalStatus = stats.powerManagerThermalStatus

                    // Heavy / sidebar-only telemetry skipped while in Compact Pill mode
                    if (needsFullSidebar) {
                        if (memoryUsage != stats.memoryUsagePercent) memoryUsage = stats.memoryUsagePercent
                        if (availMemory != stats.availableMemoryGb) availMemory = stats.availableMemoryGb
                        if (thermalHeadroom != stats.thermalHeadroom) thermalHeadroom = stats.thermalHeadroom
                        if (refreshRateHz != stats.displayRefreshRate) refreshRateHz = stats.displayRefreshRate

                        val reminderMins = OverlayPreferences.config.value.longSessionReminderMinutes
                        val autopilot = SmartGamingManager.autopilotState.value
                        val elapsedSec = if (autopilot.isSessionActive && !vmOwnsSessionTelemetry) {
                            when {
                                autopilot.sessionStartElapsedMs > 0L ->
                                    ((android.os.SystemClock.elapsedRealtime() - autopilot.sessionStartElapsedMs) / 1000L).toInt().coerceAtLeast(0)
                                autopilot.sessionStartTimeMs > 0L ->
                                    ((System.currentTimeMillis() - autopilot.sessionStartTimeMs) / 1000L).toInt().coerceAtLeast(0)
                                else -> autopilot.sessionDurationSeconds
                            }
                        } else {
                            0
                        }
                        val protection = if (vmOwnsSessionTelemetry) {
                            autopilot.protectionStatus
                        } else {
                            GamingProtectionEngine.evaluate(
                                stats = stats,
                                sessionSeconds = elapsedSec,
                                longSessionThresholdMinutes = reminderMins
                            )
                        }
                        val nextAlert = if (protection.overallSeverity != ProtectionSeverity.SAFE) {
                            protection.alerts.firstOrNull()?.title ?: protection.headline
                        } else null
                        if (protectionAlertHeadline != nextAlert) protectionAlertHeadline = nextAlert

                        if (autopilot.isSessionActive && !vmOwnsSessionTelemetry) {
                            SmartGamingManager.updateSessionTelemetry(
                                stats = stats,
                                sessionSeconds = elapsedSec,
                                longSessionReminderMinutes = reminderMins,
                                precomputedProtection = protection
                            )
                        }

                        val (writable, level) = withContext(Dispatchers.IO) {
                            val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                                Settings.System.canWrite(applicationContext)
                            val readLevel = if (allowed) {
                                Settings.System.getInt(
                                    applicationContext.contentResolver,
                                    Settings.System.SCREEN_BRIGHTNESS,
                                    currentBrightnessLevel
                                ).coerceIn(1, 255)
                            } else {
                                currentBrightnessLevel
                            }
                            allowed to readLevel
                        }
                        if (canWriteSettings != writable) canWriteSettings = writable
                        if (writable && brightnessWriteJob?.isActive != true && currentBrightnessLevel != level) {
                            currentBrightnessLevel = level
                        }
                    }

                    val backoffStatus = SmartGamingManager.evaluateLowBatteryBackoff(
                        batteryLevelPercent = stats.batteryLevelPercent,
                        isPowerSaveMode = stats.isPowerSaveMode
                    )
                    if (isLowBatteryBackoff != backoffStatus.isActive) {
                        isLowBatteryBackoff = backoffStatus.isActive
                    }
                    if (backoffStatus.isActive && DeviceControlEngine.releaseWifiLockIfHeld()) {
                        logEvent("Released ZeroX Wi-Fi low-latency lock during low-battery backoff")
                    }

                    // Skip nonessential network polling in compact pill during low-battery backoff
                    val shouldReadNetwork = needsFullSidebar || !backoffStatus.isActive
                    val netStats = if (shouldReadNetwork) {
                        withContext(Dispatchers.IO) {
                            NetworkMonitor.getNetworkStats(applicationContext)
                        }
                    } else {
                        null
                    }
                    if (netStats != null) {
                        if (isNetworkConnected != netStats.isConnected) isNetworkConnected = netStats.isConnected
                        if (connectionType != netStats.connectionType) connectionType = netStats.connectionType
                        if (wifiBandLabel != netStats.wifiBandLabel) wifiBandLabel = netStats.wifiBandLabel
                    }

                    val nowElapsed = android.os.SystemClock.elapsedRealtime()
                    val autoAlertDue = shouldRunAutoPingProbe(
                        alertsEnabled = OverlayPreferences.config.value.livePingAlertsEnabled,
                        isSidebarOpen = isSidebarOpen,
                        lastRefreshElapsedMs = lastPingRefreshElapsedMs,
                        nowElapsedMs = nowElapsed,
                        isScreenInteractive = isScreenInteractive,
                        isLowBatteryBackoff = backoffStatus.isActive
                    )

                    if (autoAlertDue && netStats != null) {
                        lastPingRefreshElapsedMs = nowElapsed
                        if (netStats.isConnected) {
                            val burst = withContext(Dispatchers.IO) { NetworkMonitor.measurePingStability() }
                            if (pingMs != burst.avgPing) pingMs = burst.avgPing
                            if (jitterMs != burst.jitter) jitterMs = burst.jitter
                            if (packetLossPercent != burst.packetLossPercent) packetLossPercent = burst.packetLossPercent
                        } else {
                            if (pingMs != -1) pingMs = -1
                            if (jitterMs != 0) jitterMs = 0
                            if (packetLossPercent != 0) packetLossPercent = 0
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    logEvent("Telemetry polling warning: ${t.javaClass.simpleName}: ${t.message}")
                }
                val profile = DeviceCapabilityProbe.getCachedProfile()
                if (isSystemLowMemory && availMemory >= 1.0f && !isLowBatteryBackoff) {
                    isSystemLowMemory = false
                    LowEndModeManager.setTrimMemoryPressure(
                        context = applicationContext,
                        active = false,
                        capabilityProfile = profile,
                        deviceStats = loopStats
                    )
                }
                val baseCadence = SmartGamingManager.autopilotState.value.monitoringIntervalMs
                val standardDelay = resolvePollingDelayMs(
                    mode = mode,
                    profileIntervalMs = baseCadence,
                    isLowBatteryBackoff = isLowBatteryBackoff
                )
                val snapshot = ThermalMonitor.getThermalSnapshot(
                    context = applicationContext,
                    preFetchedStats = loopStats
                )
                val lowEndState = LowEndModeManager.refresh(
                    context = applicationContext,
                    capabilityProfile = profile,
                    deviceStats = loopStats
                )
                val isExpanded = mode == HudPollingMode.FULL_SIDEBAR
                val isReduced = com.example.ui.components.isReducedMotionOrBatterySaverActive(applicationContext) ||
                    lowEndState.reduceAnimations
                val policy = AdaptivePolicyEngine.evaluate(
                    capabilityProfile = profile,
                    thermalSnapshot = snapshot,
                    isLowMemory = isLowBatteryBackoff || isSystemLowMemory || lowEndState.activeMemoryPressure,
                    availableRamGb = availMemory.toDouble(),
                    isSessionActive = true,
                    isHudExpanded = isExpanded,
                    isReducedMotionActive = isReduced,
                    lowEndModeActive = lowEndState.isActive
                )
                if (currentAdaptivePolicy != policy) {
                    currentAdaptivePolicy = policy
                    if (policy.thermalSeverity >= ProtectionSeverity.WARNING && lastNotifiedThermalSeverity < ProtectionSeverity.WARNING) {
                        logEvent("Adaptive Policy: elevated thermal severity (${policy.thermalSeverity.name}) -> relaxed telemetry & animations to preserve device stability")
                        lastNotifiedThermalSeverity = policy.thermalSeverity
                    } else if (policy.thermalSeverity == ProtectionSeverity.SAFE && lastNotifiedThermalSeverity >= ProtectionSeverity.WARNING) {
                        logEvent("Adaptive Policy: thermal condition recovered to SAFE -> restored standard telemetry and visuals")
                        lastNotifiedThermalSeverity = ProtectionSeverity.SAFE
                    }
                }
                val pollDelay = maxOf(standardDelay, policy.telemetryPollIntervalMs)
                delay(pollDelay)
            }
        }
    }

    private fun getSafeWindowBounds(): SafeWindowBounds {
        val dm = resources.displayMetrics
        val wm = windowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            return try {
                val metrics = wm.currentWindowMetrics
                val rect = metrics.bounds
                val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                SafeWindowBounds(
                    widthPx = rect.width().coerceAtLeast(dm.widthPixels),
                    heightPx = rect.height().coerceAtLeast(dm.heightPixels),
                    safeLeftPx = insets.left,
                    safeTopPx = insets.top,
                    safeRightPx = insets.right,
                    safeBottomPx = insets.bottom
                )
            } catch (_: Throwable) {
                SafeWindowBounds(dm.widthPixels, dm.heightPixels, 0, 0, 0, 0)
            }
        }
        val statusBarFallback = (24 * dm.density).toInt()
        return SafeWindowBounds(dm.widthPixels, dm.heightPixels, 0, statusBarFallback, 0, statusBarFallback)
    }

    private fun buildLayoutParams(open: Boolean, compact: Boolean): WindowManager.LayoutParams {
        val bounds = getSafeWindowBounds()
        val density = resources.displayMetrics.density
        val isLandscape = bounds.widthPx > bounds.heightPx
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        if (!open) {
            val triggerGrav = when (OverlayPreferences.config.value.triggerPosition) {
                "Top" -> Gravity.TOP
                "Bottom" -> Gravity.BOTTOM
                else -> Gravity.CENTER_VERTICAL
            }
            val handleHeightPx = (88 * density).toInt()
            savedHandleYOffsetPx = clampHandleY(savedHandleYOffsetPx, bounds, handleHeightPx)
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            params.gravity = Gravity.END or triggerGrav
            params.x = bounds.safeRightPx
            params.y = savedHandleYOffsetPx
        } else if (compact) {
            val maxW = ((bounds.widthPx - bounds.safeLeftPx - bounds.safeRightPx) * 0.60f).toInt()
            params.width = (176 * density).toInt().coerceAtMost(maxW.coerceAtLeast((156 * density).toInt()))
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            params.gravity = Gravity.END or Gravity.TOP
            params.x = bounds.safeRightPx + (4 * density).toInt()
            params.y = bounds.safeTopPx + (16 * density).toInt()
        } else if (isLandscape) {
            val availW = (bounds.widthPx - bounds.safeLeftPx - bounds.safeRightPx).coerceAtLeast(300)
            val availH = (bounds.heightPx - bounds.safeTopPx - bounds.safeBottomPx).coerceAtLeast(240)

            params.width = availW
            params.height = availH
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            params.gravity = Gravity.TOP or Gravity.START
            params.x = bounds.safeLeftPx
            params.y = bounds.safeTopPx
        } else {
            val availW = (bounds.widthPx - bounds.safeLeftPx - bounds.safeRightPx).coerceAtLeast(300)
            val targetWidth = (324 * density).toInt().coerceAtMost((availW * 0.90f).toInt())

            params.width = targetWidth
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            params.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            params.x = bounds.safeRightPx
            params.y = 0
        }
        return params
    }

    private fun openSidebar() {
        collapseWindowJob?.cancel()
        collapseWindowJob = null
        if (isSidebarOpen) return
        logEvent("Handle activated -> Expanding gaming sidebar")
        // Resize WindowManager bounds first so Compose lays out inside full panel dimensions immediately
        updateOverlayWindowParams(open = true, compact = isCompactMode)
        isSidebarOpen = true
        _isSidebarExpanded.value = true
        rootContainer?.updateTouchMode(open = true)
        reconcileAdaptivePolling()
    }

    private fun closeSidebar() {
        if (!isSidebarOpen) {
            _isSidebarExpanded.value = false
            return
        }
        logEvent("Sidebar minimized -> Collapsing to edge handle")
        isSidebarOpen = false
        _isSidebarExpanded.value = false
        reconcileAdaptivePolling()
        rootContainer?.updateTouchMode(open = false)
        collapseWindowJob?.cancel()
        collapseWindowJob = serviceScope.launch {
            delay(170L)
            if (!isSidebarOpen) {
                updateOverlayWindowParams(open = false, compact = isCompactMode)
            }
        }
    }

    private fun handleRequestAimTrainer() {
        if (!_isAppInForeground.value) {
            isAimTrainerQueued = true
            _pendingAimTrainerOnReturn.value = true
            aimTrainerStatusHint = "Aim Trainer will open when you return to ZeroX Boost."
            logEvent("Aim Trainer deferred while external game is active")
        } else {
            isAimTrainerQueued = false
            aimTrainerStatusHint = null
            _pendingAimTrainerOnReturn.value = false
            launchMainDestination(ROUTE_AIM, AIM_TAB_TRAINER)
        }
    }

    private fun launchMainDestination(route: String, aimTab: Int = 0) {
        closeSidebar()
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_TARGET_ROUTE, route)
            putExtra(EXTRA_AIM_TAB, aimTab)
        }
        try {
            startActivity(intent)
        } catch (t: Throwable) {
            logEvent("Failed to launch destination $route: ${t.message}")
        }
    }

    private fun showOverlayTrigger(): Boolean {
        if (rootContainer != null) {
            logEvent("Overlay view already attached")
            return true
        }

        return try {
            val uiContext = resolveOverlayUiContext()
            val resolvedWm = testWindowManagerOverride
                ?: (uiContext.getSystemService(WINDOW_SERVICE) as? WindowManager)
                ?: (getSystemService(WINDOW_SERVICE) as? WindowManager)
                ?: throw IllegalStateException("WindowManager unavailable")
            windowManager = resolvedWm

            val initialParams = buildLayoutParams(open = false, compact = false)

            val container = OverlayTouchContainer(
                context = uiContext,
                onTapOpen = { openSidebar() },
                onSwipeOpen = { openSidebar() },
                onOutsideTap = { closeSidebar() },
                onDragY = { startY, deltaY ->
                    val bounds = getSafeWindowBounds()
                    val handleHeightPx = (88 * resources.displayMetrics.density).toInt()
                    val clamped = clampHandleY(startY + deltaY, bounds, handleHeightPx)
                    savedHandleYOffsetPx = clamped
                    val view = rootContainer ?: return@OverlayTouchContainer
                    val lp = (view.layoutParams as? WindowManager.LayoutParams) ?: return@OverlayTouchContainer
                    lp.y = clamped
                    try {
                        windowManager?.updateViewLayout(view, lp)
                    } catch (_: Throwable) {}
                },
                getCurrentParamY = {
                    (rootContainer?.layoutParams as? WindowManager.LayoutParams)?.y ?: savedHandleYOffsetPx
                }
            ).apply {
                // Attach ViewTree*Owners to the root window view BEFORE ComposeView composition
                setViewTreeLifecycleOwner(this@GamingOverlayService)
                setViewTreeViewModelStoreOwner(this@GamingOverlayService)
                setViewTreeSavedStateRegistryOwner(this@GamingOverlayService)
            }

            val cv = ComposeView(uiContext).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setViewTreeLifecycleOwner(this@GamingOverlayService)
                setViewTreeViewModelStoreOwner(this@GamingOverlayService)
                setViewTreeSavedStateRegistryOwner(this@GamingOverlayService)

                setContent {
                    val overlayConfig by OverlayPreferences.config.collectAsState()
                    val initialAutopilot = remember {
                        val s = SmartGamingManager.autopilotState.value
                        HudAutopilotSlice(
                            isSessionActive = s.isSessionActive,
                            isAutopilotEnabled = s.isAutopilotEnabled,
                            activeProfile = s.activeProfile,
                            targetGameTitle = s.targetGameTitle,
                            isLowBatteryBackoffActive = s.isLowBatteryBackoffActive
                        )
                    }
                    val autopilotFlow = remember {
                        SmartGamingManager.autopilotState
                            .map { s ->
                                HudAutopilotSlice(
                                    isSessionActive = s.isSessionActive,
                                    isAutopilotEnabled = s.isAutopilotEnabled,
                                    activeProfile = s.activeProfile,
                                    targetGameTitle = s.targetGameTitle,
                                    isLowBatteryBackoffActive = s.isLowBatteryBackoffActive
                                )
                            }
                            .distinctUntilChanged()
                    }
                    val autopilot by autopilotFlow.collectAsState(initial = initialAutopilot)
                    val autopilotLabel = when {
                        autopilot.isSessionActive && autopilot.isLowBatteryBackoffActive ->
                            "Profile: ${autopilot.activeProfile.displayName} • Eco Backoff"
                        autopilot.isSessionActive -> "Profile: ${autopilot.activeProfile.displayName}"
                        autopilot.isAutopilotEnabled -> "Profile Armed"
                        else -> "Manual Control"
                    }
                    val activeProfileShort = when (autopilot.activeProfile) {
                        ProfileType.SMOOTHNESS_FOCUS -> "Stability"
                        ProfileType.BATTERY_FRIENDLY -> "Battery"
                        ProfileType.BALANCED -> "Balanced"
                    }

                    GameBoostTheme {
                        GamingSidebarContent(
                            isOpen = isSidebarOpen,
                            onOpen = { openSidebar() },
                            onClose = { closeSidebar() },
                            onModeChange = { compact ->
                                logEvent("Overlay layout switched: compact=$compact")
                                isCompactMode = compact
                                OverlayPreferences.update(applicationContext) { it.copy(defaultCompactMode = compact) }
                                updateOverlayWindowParams(open = true, compact = compact)
                                if (!compact) {
                                    refreshBrightnessStateAsync()
                                }
                            },
                            onStopService = {
                                logEvent("Hide HUD requested from overlay sidebar")
                                currentSessionLifecycleListener()?.onOverlayHideHudRequested()
                                _isSessionOwnedOverlay.value = false
                                _isSidebarExpanded.value = false
                                stopSelf()
                            },
                            onEndSession = {
                                _isSidebarExpanded.value = false
                                requestEndSession(applicationContext)
                                stopSelf()
                            },
                            memoryUsage = memoryUsage,
                            availMemory = availMemory,
                            batteryTemp = batteryTemp,
                            batteryLevel = batteryLevel,
                            thermalStatus = thermalStatus,
                            thermalHeadroom = thermalHeadroom,
                            pingMs = pingMs,
                            jitterMs = jitterMs,
                            isNetworkConnected = isNetworkConnected,
                            connectionType = connectionType,
                            wifiBandLabel = wifiBandLabel,
                            packetLossPercent = packetLossPercent,
                            refreshRateHz = refreshRateHz,
                            isCharging = isCharging,
                            triggerPosition = overlayConfig.triggerPosition,
                            triggerWidthDp = overlayConfig.triggerWidthDp,
                            initialCompactMode = isCompactMode,
                            initialAccentTheme = overlayConfig.accentTheme,
                            initialPanelOpacity = overlayConfig.panelOpacity,
                            autopilotStatusLabel = autopilotLabel,
                            targetGameTitle = autopilot.targetGameTitle,
                            activeProfileLabel = activeProfileShort,
                            protectionAlertHeadline = protectionAlertHeadline,
                            sessionSeconds = sessionSeconds,
                            isTimerRunning = isTimerRunning,
                            onToggleTimer = {
                                isTimerRunning = sessionTimer.toggle()
                                syncSessionTimerDisplay()
                                if (isTimerRunning && isSidebarOpen) {
                                    startSessionTimerTick()
                                } else {
                                    stopSessionTimerTick()
                                }
                            },
                            onResetTimer = {
                                sessionTimer.reset()
                                syncSessionTimerDisplay()
                            },
                            onSelectProfile = { mode ->
                                val target = when (mode) {
                                    "Stability" -> ProfileType.SMOOTHNESS_FOCUS
                                    "Battery" -> ProfileType.BATTERY_FRIENDLY
                                    else -> ProfileType.BALANCED
                                }
                                SmartGamingManager.setTargetProfile(target)
                                serviceScope.launch {
                                    val applyResult = SmartGamingManager.switchActiveProfile(
                                        context = applicationContext,
                                        profileType = target,
                                        database = GameBoostDatabase.getDatabase(applicationContext)
                                    )
                                    val detail = buildString {
                                        append("Overlay profile switched to ${target.displayName}")
                                        if (applyResult.missingPermissions.isNotEmpty()) {
                                            append(" (missing: ${applyResult.missingPermissions.joinToString()})")
                                        } else if (applyResult.failedOperations.isNotEmpty()) {
                                            append(" (declined: ${applyResult.failedOperations.joinToString()})")
                                        } else {
                                            append(" (DeviceControlEngine applied)")
                                        }
                                    }
                                    logEvent(detail)
                                }
                            },
                            onRefreshPing = { refreshPingNow(force = true) },
                            onOpenNetworkTools = { launchMainDestination(ROUTE_NETWORK) },
                            onOpenSensitivityCalc = { launchMainDestination(ROUTE_AIM, AIM_TAB_CALCULATOR) },
                            onRequestAimTrainer = { handleRequestAimTrainer() },
                            isAimTrainerQueued = isAimTrainerQueued,
                            aimTrainerStatusHint = aimTrainerStatusHint,
                            onCancelAimTrainerQueue = {
                                isAimTrainerQueued = false
                                aimTrainerStatusHint = null
                                _pendingAimTrainerOnReturn.value = false
                            },
                            onPersistAppearance = { accent, opacity, compact ->
                                OverlayPreferences.update(applicationContext) {
                                    it.copy(accentTheme = accent, panelOpacity = opacity, defaultCompactMode = compact)
                                }
                            },
                            onUpdateOverlayConfig = { transform ->
                                OverlayPreferences.update(applicationContext, transform)
                            },
                            canWriteBrightnessOverride = canWriteSettings,
                            brightnessLevelOverride = currentBrightnessLevel,
                            onAdjustBrightness = { level -> applyUserBrightnessLevel(level) },
                            isSystemOverlay = true
                        )
                    }
                }
            }

            container.addView(
                cv,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )

            resolvedWm.addView(container, initialParams)
            rootContainer = container
            composeView = cv
            logEvent("WindowManager.addView succeeded (type=${initialParams.type}, ctx=${uiContext.javaClass.simpleName})")
            true
        } catch (t: Throwable) {
            val errMsg = "Overlay attach failed (${t.javaClass.simpleName}): ${t.message ?: "WindowManager rejected overlay"}"
            logEvent(errMsg)
            _lastOverlayError.value = errMsg
            detachOverlayViewsSafely()
            false
        }
    }

    private fun handleOverlayPermissionRevokedSafely() {
        logEvent("Overlay permission revoked -> detaching windows and stopping service safely.")
        _lastOverlayError.value = "Display Over Other Apps permission was turned off."
        _isServiceRunning.value = false
        _isSessionOwnedOverlay.value = false
        _isSidebarExpanded.value = false
        detachOverlayViewsSafely()
        stopForegroundSafely()
        stopSelf()
    }

    private fun updateOverlayWindowParams(open: Boolean, compact: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            handleOverlayPermissionRevokedSafely()
            return
        }
        val view = rootContainer ?: return
        val wm = windowManager ?: return
        try {
            val updated = buildLayoutParams(open = open, compact = compact)
            val isLandscapeDualWing = open && !compact && updated.gravity == (Gravity.TOP or Gravity.START)
            composeView?.layoutParams = FrameLayout.LayoutParams(
                if (isLandscapeDualWing) FrameLayout.LayoutParams.MATCH_PARENT else FrameLayout.LayoutParams.WRAP_CONTENT,
                if (isLandscapeDualWing) FrameLayout.LayoutParams.MATCH_PARENT else FrameLayout.LayoutParams.WRAP_CONTENT
            )
            wm.updateViewLayout(view, updated)
            logEvent("Window params updated: open=$open, compact=$compact, w=${updated.width}, h=${updated.height}")
        } catch (t: Throwable) {
            logEvent("WindowManager.updateViewLayout failed: ${t.javaClass.simpleName}: ${t.message}")
            _lastOverlayError.value = "Overlay layout update failed (${t.javaClass.simpleName})."
        }
    }

    private fun syncAssistOverlayWindows(config: OverlayConfig) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            handleOverlayPermissionRevokedSafely()
            return
        }
        val wm = windowManager ?: return
        if (rootContainer == null) return

        val uiContext = rootContainer?.context ?: resolveOverlayUiContext()
        val density = resources.displayMetrics.density
        val bounds = getSafeWindowBounds()
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val autopilot = SmartGamingManager.autopilotState.value
        val showCrosshair = shouldAttachCrosshairWindow(
            config = config,
            isAppInForeground = _isAppInForeground.value,
            isSessionActive = autopilot.isSessionActive,
            targetGamePackage = autopilot.targetGamePackage,
            verifiedForegroundPackage = _verifiedForegroundPackage.value,
            selfPackage = packageName
        )
        val showEdgeGuard = shouldAttachEdgeGuardWindows(
            config = config,
            isAppInForeground = _isAppInForeground.value,
            isSessionActive = autopilot.isSessionActive,
            targetGamePackage = autopilot.targetGamePackage,
            verifiedForegroundPackage = _verifiedForegroundPackage.value,
            selfPackage = packageName
        )

        // 1. Touch-Passthrough Centered Crosshair (scoped strictly to selected game sessions)
        if (showCrosshair) {
            val sizePx = (config.crosshairSizeDp.coerceIn(14, 34) * density).toInt()
            val lp = WindowManager.LayoutParams(
                sizePx,
                sizePx,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }

            val view = crosshairView ?: CrosshairOverlayView(uiContext)
            view.reticleStyle = config.crosshairStyle
            view.reticleColorName = config.crosshairColor
            view.reticleOpacity = config.crosshairOpacity

            try {
                if (crosshairView == null) {
                    wm.addView(view, lp)
                    crosshairView = view
                } else {
                    wm.updateViewLayout(view, lp)
                }
            } catch (t: Throwable) {
                logEvent("Crosshair window update failed: ${t.javaClass.simpleName}")
                removeAssistViewSafely(wm, crosshairView)
                crosshairView = null
            }
        } else {
            removeAssistViewSafely(wm, crosshairView)
            crosshairView = null
        }

        // 2. Outer Bezel Edge-Touch Blocker (active ONLY over verified selected target game; keeps sidebar handle unblocked)
        if (showEdgeGuard) {
            val stripWidthPx = (config.edgeTouchGuardWidthDp.coerceIn(10, 24) * density).toInt()
            val usableH = (bounds.heightPx - bounds.safeTopPx - bounds.safeBottomPx).coerceAtLeast((160 * density).toInt())
            val leftHeightPx = (usableH * 0.70f).toInt().coerceAtLeast((120 * density).toInt())
            val rightHeightPx = (usableH * 0.30f).toInt().coerceAtLeast((80 * density).toInt())

            val leftParams = WindowManager.LayoutParams(
                stripWidthPx,
                leftHeightPx,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                x = bounds.safeLeftPx
                y = 0
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }

            val placeRightAtTop = config.triggerPosition == "Bottom"
            val rightParams = WindowManager.LayoutParams(
                stripWidthPx,
                rightHeightPx,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.END or (if (placeRightAtTop) Gravity.TOP else Gravity.BOTTOM)
                x = bounds.safeRightPx
                y = (if (placeRightAtTop) bounds.safeTopPx else bounds.safeBottomPx) + (12 * density).toInt()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }

            val leftView = leftEdgeGuardView ?: EdgeGuardStripView(uiContext, isRightEdge = false)
            val rightView = rightEdgeGuardView ?: EdgeGuardStripView(uiContext, isRightEdge = true)

            try {
                if (leftEdgeGuardView == null) {
                    wm.addView(leftView, leftParams)
                    leftEdgeGuardView = leftView
                } else {
                    wm.updateViewLayout(leftView, leftParams)
                }
                if (rightEdgeGuardView == null) {
                    wm.addView(rightView, rightParams)
                    rightEdgeGuardView = rightView
                } else {
                    wm.updateViewLayout(rightView, rightParams)
                }
            } catch (t: Throwable) {
                logEvent("Edge Guard window update failed: ${t.javaClass.simpleName}")
                removeAssistViewSafely(wm, leftEdgeGuardView)
                removeAssistViewSafely(wm, rightEdgeGuardView)
                leftEdgeGuardView = null
                rightEdgeGuardView = null
            }
        } else {
            removeAssistViewSafely(wm, leftEdgeGuardView)
            removeAssistViewSafely(wm, rightEdgeGuardView)
            leftEdgeGuardView = null
            rightEdgeGuardView = null
        }
    }

    private fun removeAssistViewSafely(wm: WindowManager?, view: android.view.View?) {
        if (wm == null || view == null) return
        try {
            wm.removeViewImmediate(view)
        } catch (_: Throwable) {
            try {
                wm.removeView(view)
            } catch (_: Throwable) {}
        }
    }

    private fun detachOverlayViewsSafely() {
        removeAssistViewSafely(windowManager, crosshairView)
        removeAssistViewSafely(windowManager, leftEdgeGuardView)
        removeAssistViewSafely(windowManager, rightEdgeGuardView)
        crosshairView = null
        leftEdgeGuardView = null
        rightEdgeGuardView = null
        try {
            composeView?.disposeComposition()
        } catch (_: Throwable) {}
        rootContainer?.let { container ->
            try {
                windowManager?.removeViewImmediate(container)
            } catch (_: Throwable) {
                try {
                    windowManager?.removeView(container)
                } catch (_: Throwable) {}
            }
            try {
                container.removeAllViews()
            } catch (_: Throwable) {}
        }
        composeView = null
        rootContainer = null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            handleOverlayPermissionRevokedSafely()
            return
        }
        val orientationLabel = if (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE) "Landscape" else "Portrait"
        logEvent("Screen rotation detected ($orientationLabel) -> Re-anchoring overlay safely")
        updateOverlayWindowParams(open = isSidebarOpen, compact = isCompactMode)
        syncAssistOverlayWindows(OverlayPreferences.config.value)
        reconcileAdaptivePolling()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            LowEndModeManager.setTrimMemoryPressure(applicationContext, true)
            if (!isSystemLowMemory) {
                isSystemLowMemory = true
                com.example.ui.components.setThermalOrLowMemoryMotionSuppression(true)
                logEvent("OS TrimMemory (level=$level) -> suppressing overlay animations and extending telemetry interval")
                reconcileAdaptivePolling()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        ThermalMonitor.unregisterThermalListener(applicationContext)
        _isServiceRunning.value = false
        _isSessionOwnedOverlay.value = false
        _isSidebarExpanded.value = false
        _verifiedForegroundPackage.value = null
        _pendingAimTrainerOnReturn.value = false
        isAimTrainerQueued = false
        lastNotificationAssistKey = null
        collapseWindowJob?.cancel()
        collapseWindowJob = null
        brightnessWriteJob?.cancel()
        brightnessWriteJob = null
        unregisterScreenStateReceiverSafely()
        stopSessionTimerTick()
        stopTelemetryPolling()
        // Do NOT restore Quick Boost or system settings in onDestroy():
        // Hide HUD and OS service restarts must preserve active session settings,
        // while End Session and recovery route exclusively through SessionRestorationCoordinator.
        logEvent("OverlayService onDestroy() -> Cleaning up WindowManager & resources")
        serviceScope.cancel()
        // Detach WindowManager & ComposeView while LifecycleRegistry is still valid
        detachOverlayViewsSafely()
        windowManager = null
        stopForegroundSafely()
        try {
            if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            }
            if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            }
            if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED &&
                lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.CREATED)
            ) {
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            }
        } catch (_: Throwable) {}
        store.clear()
        super.onDestroy()
    }

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry
}

/**
 * Raw-coordinate touch router for the floating edge handle and outside-tap dismissal.
 * Eliminates WindowManager drag coordinate feedback loops and Android system edge-gesture hijacking.
 */
internal class OverlayTouchContainer(
    context: Context,
    private val onTapOpen: () -> Unit,
    private val onSwipeOpen: () -> Unit,
    private val onOutsideTap: () -> Unit,
    private val onDragY: (startParamY: Int, deltaYPx: Int) -> Unit,
    private val getCurrentParamY: () -> Int
) : FrameLayout(context) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val swipeOpenThresholdPx = (24f * context.resources.displayMetrics.density)

    private var isOpenMode = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var startParamY = 0
    private var isDragging = false
    private var openedBySwipe = false

    fun updateTouchMode(open: Boolean) {
        isOpenMode = open
        isDragging = false
        openedBySwipe = false
        updateSystemGestureExclusion(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateSystemGestureExclusion(right - left, bottom - top)
    }

    private fun updateSystemGestureExclusion(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        try {
            val rects = if (!isOpenMode) listOf(Rect(0, 0, w, h)) else emptyList()
            ViewCompat.setSystemGestureExclusionRects(this, rects)
        } catch (_: Throwable) {}
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (isOpenMode) {
            // Let Compose handle every tap inside the expanded sidebar; outside taps arrive via ACTION_OUTSIDE
            return false
        }
        // When collapsed to the edge handle, handle tap / horizontal swipe / vertical drag directly via raw screen coords
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            if (isOpenMode) {
                onOutsideTap()
            }
            return true
        }
        if (isOpenMode) {
            return super.onTouchEvent(event)
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                startParamY = getCurrentParamY()
                isDragging = false
                openedBySwipe = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (openedBySwipe) return true
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!isDragging && hypot(dx, dy) > touchSlop) {
                    if (abs(dx) > swipeOpenThresholdPx && abs(dx) > abs(dy) * 1.15f) {
                        openedBySwipe = true
                        onSwipeOpen()
                        return true
                    } else {
                        isDragging = true
                    }
                }
                if (isDragging) {
                    onDragY(startParamY, dy.toInt())
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val wasDragging = isDragging
                val wasSwipe = openedBySwipe
                isDragging = false
                openedBySwipe = false
                if (!wasDragging && !wasSwipe) {
                    performClick()
                    onTapOpen()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                openedBySwipe = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }
}

/**
 * Monotonic session stopwatch backed by SystemClock.elapsedRealtime() so elapsed duration
 * remains accurate across HUD collapse/expand without requiring background 1-second ticks.
 */
internal class ElapsedSessionTimer(
    private val nowMs: () -> Long = { android.os.SystemClock.elapsedRealtime() }
) {
    private var accumulatedMs: Long = 0L
    private var runningSinceMs: Long? = null

    val isRunning: Boolean
        get() = runningSinceMs != null

    fun start() {
        if (runningSinceMs == null) {
            runningSinceMs = nowMs()
        }
    }

    fun pause() {
        val started = runningSinceMs ?: return
        accumulatedMs += (nowMs() - started).coerceAtLeast(0L)
        runningSinceMs = null
    }

    fun toggle(): Boolean {
        if (isRunning) pause() else start()
        return isRunning
    }

    fun reset() {
        accumulatedMs = 0L
        runningSinceMs = if (runningSinceMs != null) nowMs() else null
    }

    fun elapsedSeconds(): Long {
        val activeMs = runningSinceMs?.let { (nowMs() - it).coerceAtLeast(0L) } ?: 0L
        return (accumulatedMs + activeMs) / 1000L
    }
}
