package com.example

import android.content.ComponentCallbacks2
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ads.AdConsentStatus
import com.example.ads.AdSdkInitStatus
import com.example.ads.ConsentManager
import com.example.ads.GoogleAdMobManager
import com.example.ads.InterstitialAdManager
import com.example.ads.InterstitialEligibilityContext
import com.example.billing.GooglePlayBillingManager
import com.example.commandcenter.PowerEfficiencyEngine
import com.example.companion.GamingCompanionNotifier
import com.example.companion.GamingCompanionPreferences
import com.example.companion.GamingCompanionScheduler
import com.example.data.*
import com.example.service.GamingOverlayService
import com.example.ui.components.GamingSidebarContainer
import com.example.ui.components.LocalAdOverlaySuppressed
import com.example.ui.components.ZeroXBottomNavItem
import com.example.ui.components.ZeroXPremiumBottomBar
import com.example.ui.components.rememberReducedMotionEnabled
import com.example.ui.screens.*
import com.example.ui.theme.*
import com.example.viewmodel.GameBoostViewModel

sealed class Screen(
    val route: String,
    val title: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon
) {
    object Dashboard : Screen("dashboard", "Home", Icons.Outlined.Home, Icons.Filled.Home)
    object Profiles : Screen("space", "Games", Icons.Outlined.SportsEsports, Icons.Filled.SportsEsports)
    object Tools : Screen("tools", "Tools", Icons.Outlined.Build, Icons.Filled.Build)
    object Reports : Screen("reports", "Insights", Icons.Outlined.Assessment, Icons.Filled.Assessment)
    object Premium : Screen("premium", "Pro", Icons.Outlined.Stars, Icons.Filled.Stars)
    object Settings : Screen("settings", "Settings", Icons.Outlined.Settings, Icons.Filled.Settings)

    // Sub-screens launched from Tools hub, Dashboard, Settings, or Overlay Sidebar
    object Scan : Screen("scan", "Scanner", Icons.Default.Security)
    object Network : Screen("network", "Network", Icons.Default.Wifi)
    object Aim : Screen("aim", "Aim Lab", Icons.Default.GpsFixed)
    object BenchmarkLab : Screen("lab", "Lab", Icons.Default.Speed)
    object DeviceControl : Screen("device_control", "Control Engine", Icons.Default.Tune)
    object SmartGaming : Screen("smart_gaming", "Smart Gaming", Icons.Default.Gamepad)
    object PermissionCenter : Screen("permission_center", "Permissions", Icons.Default.Security)
    object GamingSession : Screen("gaming_session", "Session", Icons.Default.FlashOn)
    object GameDetail : Screen("game_detail/{gameId}", "Game Details", Icons.Default.SportsEsports) {
        fun createRoute(gameId: String): String = "game_detail/${android.net.Uri.encode(gameId)}"
    }
    object GamePreparation : Screen("game_preparation", "Game Preparation", Icons.Default.FlashOn)
    object PhoneCleanup : Screen("phone_cleanup", "Clean Up Your Phone", Icons.Default.CleaningServices)
    object DeviceIq : Screen("device_iq", "Device IQ", Icons.Default.Memory)
    object CommandCenter : Screen("command_center", "Command Center", Icons.Default.Terminal)
    object About : Screen("about", "About", Icons.Default.Info)
    object HelpFaq : Screen("help_faq", "Help", Icons.AutoMirrored.Filled.HelpOutline)
    object Profile : Screen("profile", "Profile", Icons.Default.Person)
}

class MainActivity : ComponentActivity() {
    private val pendingRouteState = mutableStateOf<String?>(null)
    private val pendingAimTabState = mutableIntStateOf(0)
    private val pendingCompanionAckState = mutableStateOf(false)
    private var viewModelRef: GameBoostViewModel? = null

    private fun handleDeepLinkIntent(intent: Intent?) {
        val target = intent?.getStringExtra(GamingOverlayService.EXTRA_TARGET_ROUTE)
        if (!target.isNullOrBlank()) {
            pendingAimTabState.intValue = intent.getIntExtra(GamingOverlayService.EXTRA_AIM_TAB, 0)
            pendingRouteState.value = target
            intent.removeExtra(GamingOverlayService.EXTRA_TARGET_ROUTE)
        }
        if (intent?.getBooleanExtra(GamingCompanionNotifier.EXTRA_COMPANION_OPENED, false) == true) {
            pendingCompanionAckState.value = true
            intent.removeExtra(GamingCompanionNotifier.EXTRA_COMPANION_OPENED)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            val before = GamingCompanionPreferences.getSettings(applicationContext)
            val companion = if (before.awaitingInteractionAck || before.ignoredStreakCount > 0) {
                GamingCompanionPreferences.recordUserInteraction(applicationContext)
            } else {
                before
            }
            GamingCompanionScheduler.syncAllSchedules(applicationContext, companion)
        }
    }

    companion object {
        internal fun shouldTrimTransientCaches(level: Int): Boolean =
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL

        internal fun trimTransientCachesForMemoryLevel(
            level: Int,
            viewModel: GameBoostViewModel? = null
        ): Boolean {
            if (!shouldTrimTransientCaches(level)) return false
            GameSpaceManager.clearIconCache()
            DeviceMonitor.invalidateCache()
            viewModel?.releaseTransientUiCaches(includeDiagnosticCaches = true)
            return true
        }

        private const val ADS_DIAGNOSTIC_TAG = "ZeroXAds"
        private val foregroundOwnerRef = java.util.concurrent.atomic.AtomicReference<Any?>(null)

        internal fun claimForegroundOwner(owner: Any) {
            foregroundOwnerRef.set(owner)
        }

        internal fun isCurrentForegroundOwner(owner: Any): Boolean =
            foregroundOwnerRef.get() === owner

        internal fun releaseForegroundOwnerIfMatch(
            owner: Any,
            inForeground: Boolean = false,
            anotherAppInForeground: Boolean = false
        ): Boolean {
            if (!foregroundOwnerRef.compareAndSet(owner, null)) {
                return false
            }
            GoogleAdMobManager.setAppForeground(
                inForeground = inForeground,
                anotherAppInForeground = anotherAppInForeground
            )
            return true
        }

        internal fun isSystemOverlaySuppressingAds(
            isServiceRunning: Boolean,
            isSidebarExpanded: Boolean,
            isSessionOwnedOverlay: Boolean,
            isAppInForeground: Boolean = true
        ): Boolean = !isAppInForeground && isServiceRunning && (isSidebarExpanded || isSessionOwnedOverlay)

        internal fun isAdSdkStartupEligible(
            isOnboardingCompleted: Boolean,
            showSplash: Boolean,
            isGamingSessionActive: Boolean = false,
            isOverlayHudRunning: Boolean = false,
            isNoHudSessionActive: Boolean = false,
            isAppInForeground: Boolean = true
        ): Boolean =
            isOnboardingCompleted &&
                !showSplash &&
                isAppInForeground

        internal enum class StartupAdAction {
            NONE,
            START_CONSENT_AND_SDK,
            RETRY_SDK_INIT
        }

        internal fun resolveStartupAdAction(
            eligibleForAds: Boolean,
            isNetworkAvailable: Boolean,
            canRequestAds: Boolean,
            isSdkInitialized: Boolean
        ): StartupAdAction = when {
            !eligibleForAds || !isNetworkAvailable -> StartupAdAction.NONE
            !canRequestAds -> StartupAdAction.START_CONSENT_AND_SDK
            !isSdkInitialized -> StartupAdAction.RETRY_SDK_INIT
            else -> StartupAdAction.NONE
        }
    }

    override fun onPause() {
        DeviceControlEngine.clearSustainedPerformanceMode(this)
        super.onPause()
    }

    override fun onStop() {
        viewModelRef?.releaseTransientUiCaches(includeDiagnosticCaches = true)
        super.onStop()
    }

    override fun onDestroy() {
        DeviceControlEngine.clearSustainedPerformanceMode(this)
        viewModelRef = null
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            LowEndModeManager.setTrimMemoryPressure(applicationContext, true)
            viewModelRef?.refreshPowerEfficiencySnapshot(applicationContext)
        }
        trimTransientCachesForMemoryLevel(level, viewModelRef)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleDeepLinkIntent(intent)
        setContent {
            GameBoostTheme {
                val viewModel: GameBoostViewModel = viewModel()
                SideEffect {
                    viewModelRef = viewModel
                }
                val navController = rememberNavController()

                val lifecycleOwner = LocalLifecycleOwner.current
                val pendingRoute by pendingRouteState
                val pendingAimTab by pendingAimTabState
                var showSplash by rememberSaveable {
                    mutableStateOf(!isRunningUnderRobolectric() && pendingRouteState.value == null)
                }
                var isOnboardingCompleted by remember {
                    mutableStateOf(OnboardingPreferences.isCompleted(applicationContext))
                }
                var showGamePrepIntro by rememberSaveable {
                    mutableStateOf(
                        GamePreparationManager.shouldShowIntroInCurrentEnvironment(
                            context = applicationContext,
                            isRobolectric = isRunningUnderRobolectric()
                        )
                    )
                }
                var openGamePrepConfirmOnEnter by rememberSaveable { mutableStateOf(false) }

                val latestOnboardingCompleted by rememberUpdatedState(isOnboardingCompleted)
                val latestShowSplash by rememberUpdatedState(showSplash)

                var hasPausedSinceInitialStart by remember { mutableStateOf(false) }

                LaunchedEffect(Unit) {
                    viewModel.refreshStats(applicationContext)
                    viewModel.syncInstalledGameStatuses(applicationContext)
                    viewModel.refreshDeviceControlData(applicationContext, force = true)
                    viewModel.refreshUsageAccessStatus(applicationContext)
                    viewModel.checkPendingRecoveryOnResume(applicationContext)
                    launch(kotlinx.coroutines.Dispatchers.IO) {
                        GamingCompanionNotifier.ensureNotificationChannels(applicationContext)
                        val companionSettings = GamingCompanionPreferences.getSettings(applicationContext)
                        GamingCompanionScheduler.syncAllSchedules(applicationContext, companionSettings)
                    }
                    GooglePlayBillingManager.initialize(applicationContext)
                }

                val pendingCompanionAck by pendingCompanionAckState
                LaunchedEffect(pendingCompanionAck) {
                    if (pendingCompanionAck) {
                        pendingCompanionAckState.value = false
                        GamingCompanionPreferences.recordUserInteraction(applicationContext)
                    }
                }

                LaunchedEffect(pendingRoute, isOnboardingCompleted) {
                    if (pendingRoute != null && showSplash) {
                        showSplash = false
                    }
                    if (!isOnboardingCompleted) return@LaunchedEffect
                    val target = pendingRoute ?: return@LaunchedEffect
                    val destination = when (target) {
                        GamingOverlayService.ROUTE_NETWORK -> Screen.Network.route
                        GamingOverlayService.ROUTE_AIM -> Screen.Aim.route
                        else -> target
                    }
                    navController.navigate(destination) {
                        launchSingleTop = true
                    }
                    pendingRouteState.value = null
                }

                DisposableEffect(lifecycleOwner) {
                    val ownerToken = this@MainActivity
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_START -> {
                                claimForegroundOwner(ownerToken)
                                GamingOverlayService.setAppForeground(true)
                                GoogleAdMobManager.setAppForeground(inForeground = true, anotherAppInForeground = false)
                                InterstitialAdManager.onAppForegrounded()
                            }
                            Lifecycle.Event.ON_RESUME -> {
                                claimForegroundOwner(ownerToken)
                                GamingOverlayService.setAppForeground(true)
                                GoogleAdMobManager.setAppForeground(inForeground = true, anotherAppInForeground = false)
                                PowerEfficiencyEngine.onAppLifecycleChanged(applicationContext, isBackgrounded = false)
                                InterstitialAdManager.onAppForegrounded()
                                GooglePlayBillingManager.onAppForegrounded()
                                if (hasPausedSinceInitialStart) {
                                    viewModel.refreshStatsIfStale(applicationContext)
                                    viewModel.refreshDeviceControlData(applicationContext, force = false)
                                    viewModel.refreshPowerEfficiencySnapshot(applicationContext)
                                    viewModel.checkPendingRecoveryOnResume(applicationContext)
                                }
                                val online = GoogleAdMobManager.refreshNetworkStatus(applicationContext)
                                val eligibleForAds = isAdSdkStartupEligible(
                                    isOnboardingCompleted = latestOnboardingCompleted,
                                    showSplash = latestShowSplash,
                                    isGamingSessionActive = viewModel.isBenchmarking.value || viewModel.autopilotState.value.isSessionActive,
                                    isOverlayHudRunning = GamingOverlayService.isServiceRunning.value,
                                    isNoHudSessionActive = viewModel.isNoHudSessionActive.value,
                                    isAppInForeground = true
                                )
                                val resumeAdState = GoogleAdMobManager.adState.value
                                val resumeAdAction = resolveStartupAdAction(
                                    eligibleForAds = eligibleForAds,
                                    isNetworkAvailable = online,
                                    canRequestAds = resumeAdState.canRequestAds,
                                    isSdkInitialized = resumeAdState.isSdkInitialized
                                )
                                when (resumeAdAction) {
                                    StartupAdAction.START_CONSENT_AND_SDK -> {
                                        GoogleAdMobManager.startConsentAndSdkFlow(this@MainActivity)
                                    }
                                    StartupAdAction.RETRY_SDK_INIT -> {
                                        GoogleAdMobManager.initializeMobileAdsIfPermitted(applicationContext)
                                    }
                                    StartupAdAction.NONE -> {
                                        if (eligibleForAds && online && resumeAdState.canRequestAds && resumeAdState.isSdkInitialized) {
                                            if (ConsentManager.shouldRequeryZeroReadyAdapters()) {
                                                GoogleAdMobManager.initializeMobileAdsIfPermitted(
                                                    applicationContext,
                                                    forceRetry = false
                                                )
                                            }
                                            if (ConsentManager.shouldRefreshStaleConsent()) {
                                                GoogleAdMobManager.startConsentAndSdkFlow(this@MainActivity)
                                            }
                                        }
                                    }
                                }
                                if (eligibleForAds && online && resumeAdState.isSdkInitialized) {
                                    InterstitialAdManager.preloadIfEligible(
                                        context = applicationContext,
                                        eligibilityContext = InterstitialEligibilityContext(
                                            isPremium = MembershipManager.isPremium(),
                                            isGamingSessionActive = viewModel.isBenchmarking.value || viewModel.autopilotState.value.isSessionActive,
                                            isAutopilotSessionActive = viewModel.autopilotState.value.isSessionActive,
                                            isBenchmarking = viewModel.isBenchmarking.value,
                                            isNoHudSessionActive = viewModel.isNoHudSessionActive.value,
                                            isOverlayHudRunning = GamingOverlayService.isServiceRunning.value,
                                            isRestoringSession = viewModel.isRestoringSession.value,
                                            isPermissionOrDialogActive = viewModel.sessionLaunchPrompt.value != null || !latestOnboardingCompleted,
                                            isAppInForeground = true,
                                            thermalSeverity = viewModel.protectionStatus.value.overallSeverity
                                        )
                                    )
                                }
                                if (GamingOverlayService.consumePendingAimTrainerOnReturn()) {
                                    pendingAimTabState.intValue = GamingOverlayService.AIM_TAB_TRAINER
                                    pendingRouteState.value = GamingOverlayService.ROUTE_AIM
                                }
                            }
                            Lifecycle.Event.ON_PAUSE -> {
                                hasPausedSinceInitialStart = true
                                if (isCurrentForegroundOwner(ownerToken)) {
                                    GamingOverlayService.setAppForeground(false)
                                    GoogleAdMobManager.setAppForeground(inForeground = false, anotherAppInForeground = true)
                                    PowerEfficiencyEngine.onAppLifecycleChanged(applicationContext, isBackgrounded = true)
                                    InterstitialAdManager.onAppBackgrounded()
                                    viewModel.stopSmartAimSensors()
                                    viewModel.releaseTransientUiCaches()
                                }
                            }
                            Lifecycle.Event.ON_STOP -> {
                                if (isCurrentForegroundOwner(ownerToken)) {
                                    GamingOverlayService.setAppForeground(false)
                                    GoogleAdMobManager.setAppForeground(inForeground = false, anotherAppInForeground = true)
                                    PowerEfficiencyEngine.onAppLifecycleChanged(applicationContext, isBackgrounded = true)
                                    InterstitialAdManager.onAppBackgrounded()
                                }
                            }
                            else -> {}
                        }
                    }
                    if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        claimForegroundOwner(ownerToken)
                        GoogleAdMobManager.setAppForeground(inForeground = true, anotherAppInForeground = false)
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        if (releaseForegroundOwnerIfMatch(ownerToken, inForeground = false, anotherAppInForeground = false)) {
                            GamingOverlayService.setAppForeground(false)
                            PowerEfficiencyEngine.onAppLifecycleChanged(applicationContext, isBackgrounded = true)
                            InterstitialAdManager.onAppBackgrounded()
                            viewModel.stopSmartAimSensors()
                        }
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                // Clean 5-item bottom bar: Home, Games, Tools, Reports, Settings (Pro accessible from Home, Tools & Settings)
                val bottomBarItems = listOf(
                    Screen.Dashboard,
                    Screen.Profiles,
                    Screen.Tools,
                    Screen.Reports,
                    Screen.CommandCenter
                )

                var isSidebarOpen by remember { mutableStateOf(false) }
                // Root-only collectors needed across chrome, sustained mode, ad gating, and sidebar.
                // Route-exclusive collectors live inside their NavHost composable destinations.
                val deviceStats by viewModel.deviceStats.collectAsStateWithLifecycle()
                val networkStats by viewModel.networkStats.collectAsStateWithLifecycle()
                val isBenchmarking by viewModel.isBenchmarking.collectAsStateWithLifecycle()
                val isLabRunning by viewModel.isLabRunning.collectAsStateWithLifecycle()
                val autopilotState by viewModel.autopilotState.collectAsStateWithLifecycle()
                val protectionStatus by viewModel.protectionStatus.collectAsStateWithLifecycle()
                val overlayConfig by viewModel.overlayConfig.collectAsStateWithLifecycle()
                val sessionLaunchPrompt by viewModel.sessionLaunchPrompt.collectAsStateWithLifecycle()
                val isNoHudSessionActive by viewModel.isNoHudSessionActive.collectAsStateWithLifecycle()
                val isRestoringSession by viewModel.isRestoringSession.collectAsStateWithLifecycle()
                val isOverlayHudRunning by GamingOverlayService.isServiceRunning.collectAsStateWithLifecycle()
                val isSystemSidebarExpanded by GamingOverlayService.isSidebarExpanded.collectAsStateWithLifecycle()
                val isSessionOwnedOverlay by GamingOverlayService.isSessionOwnedOverlay.collectAsStateWithLifecycle()
                val entitlement by MembershipManager.entitlement.collectAsStateWithLifecycle()
                val adManagerState by GoogleAdMobManager.adState.collectAsStateWithLifecycle()

                val isGamingSessionActive = isBenchmarking || autopilotState.isSessionActive
                val isAppForeground = adManagerState.isAppInForeground && !adManagerState.isAnotherAppInForeground
                val isAdOverlaySuppressed = !isAppForeground
                val canStartAdsNow = isAdSdkStartupEligible(
                    isOnboardingCompleted = isOnboardingCompleted,
                    showSplash = showSplash,
                    isGamingSessionActive = isGamingSessionActive,
                    isOverlayHudRunning = isOverlayHudRunning,
                    isNoHudSessionActive = isNoHudSessionActive,
                    isAppInForeground = isAppForeground
                )
                LaunchedEffect(
                    isOnboardingCompleted,
                    showSplash,
                    canStartAdsNow,
                    isAppForeground,
                    adManagerState.isAnotherAppInForeground,
                    isOverlayHudRunning,
                    isSystemSidebarExpanded,
                    isSessionOwnedOverlay,
                    isSidebarOpen,
                    isGamingSessionActive,
                    isNoHudSessionActive
                ) {
                    Log.i(
                        ADS_DIAGNOSTIC_TAG,
                        "AdEligibilityState(foreground=$isAppForeground, anotherApp=${adManagerState.isAnotherAppInForeground}, onboarding=$isOnboardingCompleted, splash=$showSplash, canStartAds=$canStartAdsNow, overlayService=$isOverlayHudRunning, systemSidebarOpen=$isSystemSidebarExpanded, sessionOwnedOverlay=$isSessionOwnedOverlay, inAppSidebar=$isSidebarOpen, sessionActive=$isGamingSessionActive, noHud=$isNoHudSessionActive)"
                    )
                }

                DisposableEffect(applicationContext) {
                    val cm = applicationContext.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
                    val callback = object : android.net.ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: android.net.Network) {
                            GoogleAdMobManager.refreshNetworkStatus(applicationContext)
                        }

                        override fun onLost(network: android.net.Network) {
                            GoogleAdMobManager.refreshNetworkStatus(applicationContext)
                        }

                        override fun onCapabilitiesChanged(
                            network: android.net.Network,
                            networkCapabilities: android.net.NetworkCapabilities
                        ) {
                            GoogleAdMobManager.refreshNetworkStatus(applicationContext)
                        }
                    }
                    try {
                        cm?.registerDefaultNetworkCallback(callback)
                    } catch (_: Throwable) {}
                    onDispose {
                        try {
                            cm?.unregisterNetworkCallback(callback)
                        } catch (_: Throwable) {}
                    }
                }

                LaunchedEffect(
                    canStartAdsNow,
                    adManagerState.canRequestAds,
                    adManagerState.isSdkInitialized,
                    adManagerState.isNetworkAvailable,
                    adManagerState.isNetworkValidated,
                    adManagerState.recoveryEpoch,
                    adManagerState.consentStatus,
                    adManagerState.sdkInitStatus,
                    adManagerState.consentRetryAttempt,
                    adManagerState.sdkInitRetryAttempt,
                    adManagerState.readyAdaptersCount,
                    adManagerState.totalAdaptersCount
                ) {
                    when (
                        resolveStartupAdAction(
                            eligibleForAds = canStartAdsNow,
                            isNetworkAvailable = adManagerState.isNetworkAvailable,
                            canRequestAds = adManagerState.canRequestAds,
                            isSdkInitialized = adManagerState.isSdkInitialized
                        )
                    ) {
                        StartupAdAction.START_CONSENT_AND_SDK -> {
                            when (adManagerState.consentStatus) {
                                AdConsentStatus.ERROR -> {
                                    if (adManagerState.consentRetryAttempt <= 15) {
                                        val waitMs = if (adManagerState.consentRetryAttempt > 0) {
                                            ConsentManager.remainingConsentRetryBackoffMs()
                                                .coerceAtLeast(15_000L)
                                        } else {
                                            ConsentManager.remainingConsentRetryBackoffMs()
                                        }
                                        if (waitMs > 0L) delay(waitMs)
                                        if (GoogleAdMobManager.refreshNetworkStatus(applicationContext)) {
                                            GoogleAdMobManager.startConsentAndSdkFlow(this@MainActivity)
                                        }
                                    }
                                }
                                AdConsentStatus.CHECKING,
                                AdConsentStatus.NOT_GRANTED -> Unit
                                AdConsentStatus.PENDING,
                                AdConsentStatus.GRANTED -> {
                                    if (GoogleAdMobManager.refreshNetworkStatus(applicationContext)) {
                                        GoogleAdMobManager.startConsentAndSdkFlow(this@MainActivity)
                                    }
                                }
                            }
                        }
                        StartupAdAction.RETRY_SDK_INIT -> {
                            when (adManagerState.sdkInitStatus) {
                                AdSdkInitStatus.FAILED -> {
                                    if (adManagerState.sdkInitRetryAttempt <= 15) {
                                        val waitMs = if (adManagerState.sdkInitRetryAttempt > 0) {
                                            ConsentManager.remainingInitRetryBackoffMs()
                                                .coerceAtLeast(15_000L)
                                        } else {
                                            ConsentManager.remainingInitRetryBackoffMs()
                                        }
                                        if (waitMs > 0L) delay(waitMs)
                                        if (GoogleAdMobManager.refreshNetworkStatus(applicationContext)) {
                                            GoogleAdMobManager.initializeMobileAdsIfPermitted(applicationContext)
                                        }
                                    }
                                }
                                AdSdkInitStatus.INITIALIZING -> Unit
                                AdSdkInitStatus.PENDING,
                                AdSdkInitStatus.INITIALIZED -> {
                                    if (GoogleAdMobManager.refreshNetworkStatus(applicationContext)) {
                                        GoogleAdMobManager.initializeMobileAdsIfPermitted(applicationContext)
                                    }
                                }
                            }
                        }
                        StartupAdAction.NONE -> {
                            if (canStartAdsNow &&
                                adManagerState.isNetworkAvailable &&
                                adManagerState.canRequestAds &&
                                adManagerState.isSdkInitialized &&
                                adManagerState.totalAdaptersCount > 0 &&
                                adManagerState.readyAdaptersCount == 0
                            ) {
                                if (!ConsentManager.shouldRequeryZeroReadyAdapters()) {
                                    val waitMs = ConsentManager.remainingZeroAdapterRequeryCooldownMs()
                                        .coerceAtLeast(1_000L)
                                    delay(waitMs)
                                }
                                if (ConsentManager.shouldRequeryZeroReadyAdapters() &&
                                    GoogleAdMobManager.refreshNetworkStatus(applicationContext)
                                ) {
                                    GoogleAdMobManager.initializeMobileAdsIfPermitted(
                                        applicationContext,
                                        forceRetry = false
                                    )
                                }
                            }
                        }
                    }
                }

                LaunchedEffect(
                    canStartAdsNow,
                    adManagerState.canRequestAds,
                    adManagerState.isSdkInitialized,
                    adManagerState.isNetworkAvailable,
                    adManagerState.isNetworkValidated,
                    adManagerState.recoveryEpoch,
                    entitlement.isPremium
                ) {
                    if (entitlement.isPremium) {
                        InterstitialAdManager.clearLoadedAd()
                    } else if (canStartAdsNow &&
                        adManagerState.canRequestAds &&
                        adManagerState.isSdkInitialized &&
                        adManagerState.isNetworkAvailable
                    ) {
                        InterstitialAdManager.preloadIfEligible(
                            context = applicationContext,
                            eligibilityContext = InterstitialEligibilityContext(
                                isPremium = false,
                                isGamingSessionActive = isGamingSessionActive,
                                isAutopilotSessionActive = autopilotState.isSessionActive,
                                isBenchmarking = isBenchmarking,
                                isNoHudSessionActive = isNoHudSessionActive,
                                isOverlayHudRunning = isOverlayHudRunning,
                                isRestoringSession = isRestoringSession,
                                isPermissionOrDialogActive = sessionLaunchPrompt != null || !isOnboardingCompleted,
                                isAppInForeground = true,
                                thermalSeverity = protectionStatus.overallSeverity
                            )
                        )
                    }
                }

                fun buildStartSessionInterstitialContext(
                    extraPermissionOrDialogActive: Boolean = false
                ): InterstitialEligibilityContext = InterstitialEligibilityContext(
                    isPremium = entitlement.isPremium,
                    isGamingSessionActive = isBenchmarking || autopilotState.isSessionActive,
                    isAutopilotSessionActive = autopilotState.isSessionActive,
                    isBenchmarking = isBenchmarking,
                    isNoHudSessionActive = isNoHudSessionActive,
                    isOverlayHudRunning = GamingOverlayService.isServiceRunning.value,
                    isRestoringSession = isRestoringSession,
                    isPermissionOrDialogActive = extraPermissionOrDialogActive ||
                        sessionLaunchPrompt != null ||
                        showGamePrepIntro ||
                        !isOnboardingCompleted,
                    isAppInForeground = true,
                    thermalSeverity = protectionStatus.overallSeverity
                )

                val shouldEnableSustained = isBenchmarking || autopilotState.isSessionActive || isLabRunning
                DisposableEffect(lifecycleOwner, shouldEnableSustained) {
                    if (shouldEnableSustained &&
                        lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                    ) {
                        DeviceControlEngine.applySustainedPerformanceMode(this@MainActivity, true)
                    } else if (!shouldEnableSustained) {
                        DeviceControlEngine.clearSustainedPerformanceMode(this@MainActivity)
                    }
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> {
                                if (shouldEnableSustained) {
                                    DeviceControlEngine.applySustainedPerformanceMode(this@MainActivity, true)
                                }
                            }
                            Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                                DeviceControlEngine.clearSustainedPerformanceMode(this@MainActivity)
                            }
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                        DeviceControlEngine.clearSustainedPerformanceMode(this@MainActivity)
                    }
                }

                val activeProfileShort = when (autopilotState.activeProfile) {
                    ProfileType.SMOOTHNESS_FOCUS -> "Stability"
                    ProfileType.BATTERY_FRIENDLY -> "Battery"
                    ProfileType.BALANCED -> "Balanced"
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    if (!isOnboardingCompleted) {
                        PermissionSetupScreen(
                            onFinishSetup = {
                                isOnboardingCompleted = true
                            },
                            isOnboardingMode = true
                        )
                    } else {
                        GamingSidebarContainer(
                            isOpen = isSidebarOpen,
                            onOpen = { isSidebarOpen = true },
                            onClose = { isSidebarOpen = false },
                            deviceStats = deviceStats,
                            networkStats = networkStats,
                            overlayConfig = overlayConfig,
                            autopilotStatusLabel = when {
                                autopilotState.isSessionActive && autopilotState.isLowBatteryBackoffActive ->
                                    "Profile: ${autopilotState.activeProfile.displayName} • Eco Backoff"
                                autopilotState.isSessionActive -> "Profile: ${autopilotState.activeProfile.displayName}"
                                autopilotState.isAutopilotEnabled -> "Profile Armed"
                                else -> "Manual Control"
                            },
                            targetGameTitle = autopilotState.targetGameTitle,
                            activeProfileLabel = activeProfileShort,
                            protectionAlertHeadline = if (protectionStatus.overallSeverity != ProtectionSeverity.SAFE) protectionStatus.headline else null,
                            onSelectProfile = { mode ->
                                val target = when (mode) {
                                    "Stability" -> ProfileType.SMOOTHNESS_FOCUS
                                    "Battery" -> ProfileType.BATTERY_FRIENDLY
                                    else -> ProfileType.BALANCED
                                }
                                viewModel.setAutopilotProfile(target)
                            },
                            onRefreshPing = { viewModel.testNetworkPing() },
                            onOpenNetworkTools = {
                                isSidebarOpen = false
                                navController.navigate(Screen.Network.route) { launchSingleTop = true }
                            },
                            onOpenSensitivityCalc = {
                                isSidebarOpen = false
                                pendingAimTabState.intValue = GamingOverlayService.AIM_TAB_CALCULATOR
                                navController.navigate(Screen.Aim.route) { launchSingleTop = true }
                            },
                            onRequestAimTrainer = {
                                isSidebarOpen = false
                                pendingAimTabState.intValue = GamingOverlayService.AIM_TAB_TRAINER
                                navController.navigate(Screen.Aim.route) { launchSingleTop = true }
                            },
                            onPersistAppearance = { accent, opacity, compact ->
                                viewModel.updateOverlayConfig(applicationContext) {
                                    it.copy(accentTheme = accent, panelOpacity = opacity, defaultCompactMode = compact)
                                }
                            },
                            onUpdateOverlayConfig = { transform ->
                                viewModel.updateOverlayConfig(applicationContext, transform)
                            }
                        ) {
                            val navBackStackEntry by navController.currentBackStackEntryAsState()
                            val currentRoute = navBackStackEntry?.destination?.route

                            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                val useNavRail = maxWidth >= 600.dp

                                Scaffold(
                                    modifier = Modifier.fillMaxSize(),
                                    containerColor = CanvasMidnight,
                                    bottomBar = {
                                        if (!useNavRail) {
                                            val navLeftItems = remember {
                                                listOf(
                                                    ZeroXBottomNavItem(
                                                        route = Screen.Dashboard.route,
                                                        label = "Home",
                                                        icon = Screen.Dashboard.icon,
                                                        selectedIcon = Screen.Dashboard.selectedIcon
                                                    ),
                                                    ZeroXBottomNavItem(
                                                        route = Screen.Profiles.route,
                                                        label = "Games",
                                                        icon = Screen.Profiles.icon,
                                                        selectedIcon = Screen.Profiles.selectedIcon
                                                    )
                                                )
                                            }
                                            val navCenterItem = remember {
                                                ZeroXBottomNavItem(
                                                    route = Screen.Tools.route,
                                                    label = "Tools",
                                                    icon = Screen.Tools.icon,
                                                    selectedIcon = Screen.Tools.selectedIcon
                                                )
                                            }
                                            val navRightItems = remember {
                                                listOf(
                                                    ZeroXBottomNavItem(
                                                        route = Screen.Reports.route,
                                                        label = "Insights",
                                                        icon = Icons.Outlined.BarChart,
                                                        selectedIcon = Icons.Filled.BarChart
                                                    ),
                                                    ZeroXBottomNavItem(
                                                        route = Screen.CommandCenter.route,
                                                        label = "Command",
                                                        icon = Screen.CommandCenter.icon,
                                                        selectedIcon = Screen.CommandCenter.selectedIcon
                                                    )
                                                )
                                            }
                                            ZeroXPremiumBottomBar(
                                                leftItems = navLeftItems,
                                                centerItem = navCenterItem,
                                                rightItems = navRightItems,
                                                currentRoute = currentRoute,
                                                onSelectRoute = { targetRoute ->
                                                    if (currentRoute != targetRoute) {
                                                        navController.navigate(targetRoute) {
                                                            popUpTo(navController.graph.findStartDestination().id) {
                                                                saveState = true
                                                            }
                                                            launchSingleTop = true
                                                            restoreState = true
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                ) { innerPadding ->
                                    val reducedMotion = rememberReducedMotionEnabled()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(CanvasMidnight)
                                            .padding(innerPadding)
                                    ) {
                                        if (useNavRail) {
                                            NavigationRail(
                                                containerColor = CanvasMidnightDeep,
                                                contentColor = ZeroXAccentBright
                                            ) {
                                                bottomBarItems.forEach { screen ->
                                                    val isSelected = currentRoute == screen.route
                                                    NavigationRailItem(
                                                        modifier = Modifier.testTag("nav_tab_${screen.route}"),
                                                        icon = {
                                                            Icon(
                                                                imageVector = if (isSelected) screen.selectedIcon else screen.icon,
                                                                contentDescription = screen.title
                                                            )
                                                        },
                                                        label = {
                                                            Text(
                                                                text = screen.title,
                                                                fontSize = 10.5.sp,
                                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                                maxLines = 1
                                                            )
                                                        },
                                                        selected = isSelected,
                                                        onClick = {
                                                            if (currentRoute != screen.route) {
                                                                navController.navigate(screen.route) {
                                                                    popUpTo(navController.graph.findStartDestination().id) {
                                                                        saveState = true
                                                                    }
                                                                    launchSingleTop = true
                                                                    restoreState = true
                                                                }
                                                            }
                                                        },
                                                        colors = NavigationRailItemDefaults.colors(
                                                            selectedIconColor = ZeroXAccentBright,
                                                            selectedTextColor = TextPrimary,
                                                            unselectedIconColor = TextMuted,
                                                            unselectedTextColor = TextMuted,
                                                            indicatorColor = ZeroXAccent.copy(alpha = 0.20f)
                                                        )
                                                    )
                                                }
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .width(1.dp)
                                                    .background(SurfaceTitaniumBorder)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight(),
                                            contentAlignment = Alignment.TopCenter
                                        ) {
                                            CompositionLocalProvider(
                                                LocalAdOverlaySuppressed provides isAdOverlaySuppressed
                                            ) {
                                            NavHost(
                                                navController = navController,
                                                startDestination = Screen.Dashboard.route,
                                                enterTransition = {
                                                    if (reducedMotion) EnterTransition.None
                                                    else fadeIn(animationSpec = tween(200)) +
                                                        slideInVertically(animationSpec = tween(200)) { (it * 0.03f).toInt() }
                                                },
                                                exitTransition = {
                                                    if (reducedMotion) ExitTransition.None
                                                    else fadeOut(animationSpec = tween(150))
                                                },
                                                popEnterTransition = {
                                                    if (reducedMotion) EnterTransition.None
                                                    else fadeIn(animationSpec = tween(200))
                                                },
                                                popExitTransition = {
                                                    if (reducedMotion) ExitTransition.None
                                                    else fadeOut(animationSpec = tween(150)) +
                                                        slideOutVertically(animationSpec = tween(150)) { (it * 0.03f).toInt() }
                                                },
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .widthIn(max = 720.dp)
                                            ) {
                                    composable(Screen.Dashboard.route) {
                                        val bottleneckAnalysis by viewModel.bottleneckAnalysis.collectAsStateWithLifecycle()
                                        val activeRecommendations by viewModel.activeRecommendations.collectAsStateWithLifecycle()
                                        val gameProfiles by viewModel.gameProfiles.collectAsStateWithLifecycle()
                                        val benchmarkSessions by viewModel.benchmarkSessions.collectAsStateWithLifecycle()
                                        val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
                                        val benchmarkSeconds by viewModel.benchmarkSeconds.collectAsStateWithLifecycle()
                                        val smartAimControlState by viewModel.smartAimControlState.collectAsStateWithLifecycle()
                                        val cpuTelemetry by viewModel.cpuTelemetry.collectAsStateWithLifecycle()
                                        val deviceHealthReport by viewModel.deviceHealthReport.collectAsStateWithLifecycle()
                                        val pendingRecoveryState by viewModel.pendingRecoveryState.collectAsStateWithLifecycle()
                                        DashboardScreen(
                                            stats = deviceStats,
                                            networkStats = networkStats,
                                            bottleneckAnalysis = bottleneckAnalysis,
                                            activeRecommendations = activeRecommendations,
                                            installedGames = gameProfiles,
                                            benchmarkSessions = benchmarkSessions,
                                            isBenchmarking = isBenchmarking,
                                            isScanning = isScanning,
                                            benchmarkSeconds = benchmarkSeconds,
                                            autopilotState = autopilotState,
                                            smartAimControlState = smartAimControlState,
                                            protectionStatus = protectionStatus,
                                            cpuTelemetry = cpuTelemetry,
                                            deviceHealthReport = deviceHealthReport,
                                            sessionLaunchPrompt = sessionLaunchPrompt,
                                            pendingRecoveryState = pendingRecoveryState,
                                            noHudModeEnabled = overlayConfig.noHudModeEnabled,
                                            isNoHudSessionActive = isNoHudSessionActive,
                                            isPremium = entitlement.isPremium,
                                            onToggleAutopilot = { enabled ->
                                                viewModel.setAutopilotMasterEnabled(enabled)
                                            },
                                            onSelectAutopilotProfile = { profile ->
                                                viewModel.setAutopilotProfile(profile)
                                            },
                                            onSetSmartAimMode = { mode ->
                                                viewModel.setSmartAimMode(mode)
                                            },
                                            onLaunchGame = { game ->
                                                viewModel.launchGame(applicationContext, game, true)
                                            },
                                            onOpenGameDetails = { game ->
                                                navController.navigate(Screen.GameDetail.createRoute(game.id)) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onToggleGameFavorite = { game ->
                                                viewModel.toggleGameFavorite(game.id)
                                            },
                                            onStartGamingSession = { selectedProfile, gameTitle, profileType, allowWithoutOverlay, allowWithoutLaunch ->
                                                val hasOverlayPerm = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M ||
                                                    android.provider.Settings.canDrawOverlays(applicationContext)
                                                val willShowPermissionPrompt = !overlayConfig.noHudModeEnabled &&
                                                    !allowWithoutOverlay &&
                                                    !hasOverlayPerm
                                                val fromPromptDialog = allowWithoutOverlay || allowWithoutLaunch
                                                InterstitialAdManager.showIfReadyAndContinue(
                                                    activity = this@MainActivity,
                                                    eligibilityContext = buildStartSessionInterstitialContext(
                                                        extraPermissionOrDialogActive = fromPromptDialog || willShowPermissionPrompt
                                                    )
                                                ) {
                                                    viewModel.startGamingSessionWithOverlay(
                                                        context = applicationContext,
                                                        selectedProfile = selectedProfile,
                                                        selectedGameTitle = gameTitle,
                                                        profileType = profileType,
                                                        allowWithoutOverlay = allowWithoutOverlay,
                                                        allowWithoutGameLaunch = allowWithoutLaunch
                                                    )
                                                }
                                            },
                                            onToggleNoHudMode = { enabled ->
                                                viewModel.updateOverlayConfig(applicationContext) {
                                                    it.copy(noHudModeEnabled = enabled)
                                                }
                                            },
                                            onEndActiveSession = {
                                                viewModel.endSession(applicationContext)
                                            },
                                            onRestorePendingRecovery = {
                                                viewModel.restorePendingRecovery(applicationContext)
                                            },
                                            onDismissSessionPrompt = {
                                                viewModel.dismissSessionLaunchPrompt()
                                            },
                                            onOpenPermissionCenter = {
                                                navController.navigate(Screen.PermissionCenter.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onStartBenchmark = { label, game, graphics, fpsSource, notes ->
                                                viewModel.startBenchmarkSession(
                                                    context = applicationContext,
                                                    label = label,
                                                    gameTitle = game,
                                                    graphicsSettings = graphics,
                                                    fpsSource = fpsSource,
                                                    testNotes = notes
                                                )
                                            },
                                            onStopBenchmark = { avgFps, minFps ->
                                                viewModel.stopBenchmarkSession(applicationContext, avgFps, minFps)
                                            },
                                            onDismissRecommendation = { ruleId -> viewModel.dismissAdvisorRecommendation(ruleId) },
                                            onResetDismissedRules = { viewModel.resetDismissedAdvisorRules() },
                                            onRunScanClick = {
                                                navController.navigate(Screen.Scan.route)
                                                viewModel.runDiagnosticScan(applicationContext)
                                            },
                                            onOpenChecklistClick = {
                                                navController.navigate(Screen.Scan.route)
                                            },
                                            onNavigateToGamingSpace = {
                                                navController.navigate(Screen.Profiles.route) {
                                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            },
                                            onNavigateToOverlay = {
                                                isSidebarOpen = true
                                            },
                                            onNavigateToOverlaySettings = {
                                                navController.navigate(Screen.Settings.route) {
                                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            },
                                            onNavigateToNetwork = {
                                                navController.navigate(Screen.Network.route)
                                            },
                                            onNavigateToBenchmark = {
                                                navController.navigate(Screen.BenchmarkLab.route)
                                            },
                                            onNavigateToAim = {
                                                pendingAimTabState.intValue = 0
                                                navController.navigate(Screen.Aim.route)
                                            },
                                            onNavigateToReports = {
                                                navController.navigate(Screen.Reports.route) {
                                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            },
                                            onNavigateToPremium = {
                                                navController.navigate(Screen.Premium.route)
                                            },
                                            onNavigateToSmartGaming = {
                                                navController.navigate(Screen.SmartGaming.route)
                                            },
                                            onNavigateToSessionHud = {
                                                navController.navigate(Screen.GamingSession.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onNavigateToProfile = {
                                                navController.navigate(Screen.Profile.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onNavigateToDeviceIq = {
                                                navController.navigate(Screen.DeviceIq.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onNavigateToCommandCenter = {
                                                navController.navigate(Screen.CommandCenter.route) {
                                                    launchSingleTop = true
                                                }
                                            }
                                        )
                                    }
                                    composable(Screen.GamingSession.route) {
                                        val benchmarkSeconds by viewModel.benchmarkSeconds.collectAsStateWithLifecycle()
                                        GamingSessionScreen(
                                            stats = deviceStats,
                                            networkStats = networkStats,
                                            autopilotState = autopilotState,
                                            protectionStatus = protectionStatus,
                                            isBenchmarking = isBenchmarking,
                                            benchmarkSeconds = benchmarkSeconds,
                                            onSelectProfile = { profile ->
                                                viewModel.setAutopilotProfile(profile)
                                            },
                                            onStartSession = {
                                                InterstitialAdManager.showIfReadyAndContinue(
                                                    activity = this@MainActivity,
                                                    eligibilityContext = buildStartSessionInterstitialContext()
                                                ) {
                                                    viewModel.startBenchmarkSession(
                                                        context = applicationContext,
                                                        label = "Live Session",
                                                        gameTitle = autopilotState.targetGameTitle.ifBlank { "Global Gaming Mode" },
                                                        graphicsSettings = autopilotState.activeProfile.displayName,
                                                        fpsSource = "None (FPS Unavailable)",
                                                        testNotes = "Started from Gaming Session HUD"
                                                    )
                                                }
                                            },
                                            onStopAndSaveSession = { avgFps, minFps ->
                                                viewModel.stopBenchmarkSession(applicationContext, avgFps, minFps)
                                            },
                                            onRefreshPing = { viewModel.testNetworkPing() },
                                            onOpenOverlayPreview = { isSidebarOpen = true },
                                            onBackClick = { navController.popBackStack() }
                                        )
                                    }
                                    composable(Screen.Tools.route) {
                                        ToolsHubScreen(
                                            isPremium = entitlement.isPremium,
                                            isGamingSessionActive = isBenchmarking || autopilotState.isSessionActive,
                                            isAutopilotActive = autopilotState.isSessionActive,
                                            thermalSeverity = protectionStatus.overallSeverity,
                                            onNavigateToScan = { navController.navigate(Screen.Scan.route) },
                                            onNavigateToNetwork = { navController.navigate(Screen.Network.route) },
                                            onNavigateToAim = {
                                                pendingAimTabState.intValue = 0
                                                navController.navigate(Screen.Aim.route)
                                            },
                                            onNavigateToLab = { navController.navigate(Screen.BenchmarkLab.route) },
                                            onNavigateToDeviceControl = { navController.navigate(Screen.DeviceControl.route) },
                                            onNavigateToSmartGaming = { navController.navigate(Screen.SmartGaming.route) },
                                            onNavigateToGamePreparation = {
                                                openGamePrepConfirmOnEnter = false
                                                navController.navigate(Screen.GamePreparation.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onNavigateToPhoneCleanup = {
                                                navController.navigate(Screen.PhoneCleanup.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onNavigateToPremium = { navController.navigate(Screen.Premium.route) },
                                            onNavigateToDeviceIq = {
                                                navController.navigate(Screen.DeviceIq.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onNavigateToCommandCenter = {
                                                navController.navigate(Screen.CommandCenter.route) {
                                                    launchSingleTop = true
                                                }
                                            }
                                        )
                                    }
                                    composable(Screen.DeviceControl.route) {
                                        val deviceCapabilities by viewModel.deviceCapabilities.collectAsStateWithLifecycle()
                                        val deviceCapabilityProfile by viewModel.deviceCapabilityProfile.collectAsStateWithLifecycle()
                                        val currentControlState by viewModel.currentControlState.collectAsStateWithLifecycle()
                                        val savedSystemState by viewModel.savedSystemState.collectAsStateWithLifecycle()
                                        val profileApplyMessage by viewModel.profileApplyMessage.collectAsStateWithLifecycle()
                                        DeviceControlScreen(
                                            capabilities = deviceCapabilities,
                                            capabilityProfile = deviceCapabilityProfile,
                                            controlState = currentControlState,
                                            savedSystemState = savedSystemState,
                                            profileApplyMessage = profileApplyMessage,
                                            onRefreshCapabilities = { ctx -> viewModel.refreshDeviceControlData(ctx) },
                                            onProbeCapabilities = { ctx -> viewModel.probeDeviceCapabilities(ctx, false) },
                                            onApplyProfile = { ctx, profileType, onPermReq ->
                                                viewModel.applyOptimizationProfile(ctx, profileType, onPermReq)
                                            },
                                            onRestoreOriginals = { ctx -> viewModel.restoreOriginalSystemSettings(ctx) },
                                            onUpdateBrightness = { ctx, mode, level -> viewModel.updateBrightness(ctx, mode, level) },
                                            onUpdateTimeout = { ctx, timeoutMs -> viewModel.updateScreenTimeout(ctx, timeoutMs) },
                                            onUpdateAutoRotate = { ctx, rotate -> viewModel.updateAutoRotate(ctx, rotate) },
                                            onUpdateDndFilter = { ctx, filter -> viewModel.updateDndFilter(ctx, filter) },
                                            onLaunchOemGamingSpace = { ctx -> viewModel.launchOemGamingSpace(ctx) },
                                            onClearMessage = { viewModel.clearProfileApplyMessage() },
                                            onBackClick = { navController.popBackStack() },
                                            onNavigateToDeviceIq = {
                                                navController.navigate(Screen.DeviceIq.route) {
                                                    launchSingleTop = true
                                                }
                                            }
                                        )
                                    }
                                    composable(Screen.Premium.route) {
                                        PremiumScreen(
                                            billingManager = GooglePlayBillingManager,
                                            onBackClick = { navController.popBackStack() }
                                        )
                                    }
                                    composable(Screen.SmartGaming.route) {
                                        var autopilotPermFeedback by remember { mutableStateOf<String?>(null) }
                                        val backgroundApps by viewModel.backgroundApps.collectAsStateWithLifecycle()
                                        val gameProfiles by viewModel.gameProfiles.collectAsStateWithLifecycle()
                                        SmartGamingDashboard(
                                            deviceStats = deviceStats,
                                            autopilotState = autopilotState,
                                            protectionStatus = protectionStatus,
                                            backgroundApps = backgroundApps,
                                            gameProfiles = gameProfiles,
                                            permissionActionBanner = autopilotPermFeedback,
                                            onDismissPermissionBanner = { autopilotPermFeedback = null },
                                            onToggleAutopilotMaster = { enabled ->
                                                viewModel.setAutopilotMasterEnabled(enabled)
                                            },
                                            onSelectProfile = { profile ->
                                                viewModel.setAutopilotProfile(profile)
                                            },
                                            onSelectTargetGame = { game ->
                                                viewModel.selectAutopilotGame(game)
                                            },
                                            onStartSession = { profile ->
                                                InterstitialAdManager.showIfReadyAndContinue(
                                                    activity = this@MainActivity,
                                                    eligibilityContext = buildStartSessionInterstitialContext()
                                                ) {
                                                    autopilotPermFeedback = null
                                                    viewModel.startAutopilotSession(applicationContext, profile) { missingPerm ->
                                                        val friendly = when (missingPerm) {
                                                            "android.permission.WRITE_SETTINGS" -> "Modify System Settings"
                                                            "android.permission.ACCESS_NOTIFICATION_POLICY" -> "Do Not Disturb Access"
                                                            else -> missingPerm
                                                        }
                                                        autopilotPermFeedback = "Optional permission '$friendly' not granted — remaining authorized adjustments applied. Expand Official Android Permissions Status below to enable."
                                                    }
                                                }
                                            },
                                            onStopSession = {
                                                autopilotPermFeedback = null
                                                viewModel.stopAutopilotSession(applicationContext)
                                            },
                                            onRefreshBackgroundApps = { ctx ->
                                                viewModel.refreshBackgroundApps(ctx)
                                            },
                                            onRefreshUsageStatus = { ctx ->
                                                viewModel.refreshUsageAccessStatus(ctx)
                                            },
                                            onOpenAppSettings = { ctx, pkg ->
                                                viewModel.openAppDetailsSettings(ctx, pkg)
                                            },
                                            onBackClick = { navController.popBackStack() }
                                        )
                                    }
                                    composable(Screen.Scan.route) {
                                        val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
                                        val diagnosticResults by viewModel.diagnosticResults.collectAsStateWithLifecycle()
                                        val bottleneckAnalysis by viewModel.bottleneckAnalysis.collectAsStateWithLifecycle()
                                        val preGameChecklist by viewModel.preGameChecklist.collectAsStateWithLifecycle()
                                        val storageData by viewModel.storageData.collectAsStateWithLifecycle()
                                        val isStorageAnalyzing by viewModel.isStorageAnalyzing.collectAsStateWithLifecycle()
                                        val storageAnalysisError by viewModel.storageAnalysisError.collectAsStateWithLifecycle()
                                        val displayData by viewModel.displayData.collectAsStateWithLifecycle()
                                        val batteryData by viewModel.batteryData.collectAsStateWithLifecycle()
                                        val systemData by viewModel.systemData.collectAsStateWithLifecycle()
                                        val diagnosticReport by viewModel.diagnosticReport.collectAsStateWithLifecycle()
                                        val edgeResponseState by viewModel.edgeResponseState.collectAsStateWithLifecycle()
                                        val lastSwipeResult by viewModel.lastSwipeResult.collectAsStateWithLifecycle()
                                        ScanScreen(
                                            isScanning = isScanning,
                                            results = diagnosticResults,
                                            bottleneckAnalysis = bottleneckAnalysis,
                                            checklist = preGameChecklist,
                                            storageData = storageData,
                                            isStorageAnalyzing = isStorageAnalyzing,
                                            storageAnalysisError = storageAnalysisError,
                                            displayData = displayData,
                                            batteryData = batteryData,
                                            systemData = systemData,
                                            diagnosticReport = diagnosticReport,
                                            edgeResponseState = edgeResponseState,
                                            lastSwipeResult = lastSwipeResult,
                                            onToggleChecklistItem = { id -> viewModel.toggleChecklistItem(id) },
                                            onStartScan = { viewModel.runDiagnosticScan(applicationContext) },
                                            onRecordSwipe = { swipe -> viewModel.recordSwipeMetric(swipe) },
                                            onRecordEdgeHit = { edge -> viewModel.recordEdgeHit(edge) },
                                            onResetEdgeTests = { viewModel.resetEdgeTests() },
                                            onClearAppCache = { viewModel.clearAppCache(applicationContext) },
                                            onRefreshDiagnostics = { viewModel.refreshDiagnostics(applicationContext) },
                                            onRefreshStorageAnalysis = { viewModel.refreshStorageAnalysis(applicationContext) },
                                            isPremium = entitlement.isPremium,
                                            isAutopilotActive = autopilotState.isSessionActive,
                                            isBenchmarking = isBenchmarking,
                                            thermalSeverity = protectionStatus.overallSeverity,
                                            onBackClick = { navController.popBackStack() }
                                        )
                                    }
                                    composable(Screen.Network.route) {
                                        val isSpeedTesting by viewModel.isSpeedTesting.collectAsStateWithLifecycle()
                                        val speedTestProgress by viewModel.speedTestProgress.collectAsStateWithLifecycle()
                                        val networkHistory by viewModel.networkHistory.collectAsStateWithLifecycle()
                                        NetworkScreen(
                                            stats = networkStats,
                                            isSpeedTesting = isSpeedTesting,
                                            speedTestProgress = speedTestProgress,
                                            networkHistory = networkHistory,
                                            onTestPing = { viewModel.testNetworkPing() },
                                            onStartSpeedTest = { viewModel.startSpeedTest() },
                                            onCancelSpeedTest = { viewModel.cancelSpeedTest() },
                                            onClearHistory = { viewModel.clearNetworkHistory() },
                                            isPremium = entitlement.isPremium,
                                            isAutopilotActive = autopilotState.isSessionActive,
                                            isBenchmarking = isBenchmarking,
                                            thermalSeverity = protectionStatus.overallSeverity,
                                            onBackClick = { navController.popBackStack() }
                                        )
                                    }
                                    composable(Screen.Profiles.route) {
                                        val gameProfiles by viewModel.gameProfiles.collectAsStateWithLifecycle()
                                        val benchmarkSeconds by viewModel.benchmarkSeconds.collectAsStateWithLifecycle()
                                        val benchmarkSessions by viewModel.benchmarkSessions.collectAsStateWithLifecycle()
                                        val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
                                        val isLoadingApps by viewModel.isLoadingApps.collectAsStateWithLifecycle()
                                        GamingSpaceScreen(
                                            profiles = gameProfiles,
                                            deviceStats = deviceStats,
                                            isBenchmarking = isBenchmarking,
                                            benchmarkSeconds = benchmarkSeconds,
                                            benchmarkSessions = benchmarkSessions,
                                            installedApps = installedApps,
                                            isLoadingApps = isLoadingApps,
                                            isPremium = entitlement.isPremium,
                                            isAutopilotActive = autopilotState.isSessionActive,
                                            thermalSeverity = protectionStatus.overallSeverity,
                                            onRefreshApps = { viewModel.loadInstalledApps(applicationContext) },
                                            onAddGameToVault = { name, pkg -> viewModel.addGameToVault(applicationContext, name, pkg) },
                                            onRemoveGameFromVault = { id -> viewModel.removeGameFromVault(id) },
                                            onToggleFavorite = { id -> viewModel.toggleGameFavorite(id) },
                                            onUpdateFullProfile = { updated -> viewModel.updateFullGameProfile(updated) },
                                            onRestorePreviousProfile = { id -> viewModel.restorePreviousGameProfile(id) },
                                            onDeleteProfilePermanently = { id -> viewModel.deleteGameProfilePermanently(id) },
                                            onLaunchGame = { profile, autoTrack -> viewModel.launchGame(applicationContext, profile, autoTrack) },
                                            onStopSession = { viewModel.stopBenchmarkSession(applicationContext) },
                                            onOpenSidebarPreview = { isSidebarOpen = true }
                                        )
                                    }
                                    composable(Screen.Aim.route) {
                                        val savedProfiles by viewModel.savedProfiles.collectAsStateWithLifecycle()
                                        val trainingHistory by viewModel.trainingHistory.collectAsStateWithLifecycle()
                                        val calibrationHistory by viewModel.calibrationHistory.collectAsStateWithLifecycle()
                                        val smartAimControlState by viewModel.smartAimControlState.collectAsStateWithLifecycle()
                                        val gyroscopeState by viewModel.gyroscopeState.collectAsStateWithLifecycle()
                                        val aimDeviceSpecs by viewModel.aimDeviceSpecs.collectAsStateWithLifecycle()
                                        DisposableEffect(Unit) {
                                            viewModel.initSmartAimEngine(applicationContext)
                                            onDispose {
                                                viewModel.stopSmartAimSensors()
                                            }
                                        }
                                        AimIntelligenceScreen(
                                            savedProfiles = savedProfiles,
                                            trainingHistory = trainingHistory,
                                            calibrationHistory = calibrationHistory,
                                            onSaveProfile = { profile -> viewModel.saveSensitivityProfile(profile) },
                                            onDeleteProfile = { id -> viewModel.deleteSensitivityProfile(id) },
                                            onDuplicateProfile = { profile -> viewModel.duplicateSensitivityProfile(profile) },
                                            onSaveCalibration = { attempt -> viewModel.saveCalibrationAttempt(attempt) },
                                            onSaveTrainingSession = { stats -> viewModel.saveTrainingSession(stats) },
                                            smartAimControlState = smartAimControlState,
                                            gyroscopeState = gyroscopeState,
                                            deviceSpecs = aimDeviceSpecs,
                                            onMasterSwitchChanged = { enabled -> viewModel.setSmartAimMasterEnabled(enabled) },
                                            onModeSelected = { mode -> viewModel.setSmartAimMode(mode) },
                                            onGameSelected = { game -> viewModel.setSmartAimGame(game) },
                                            onApplyPreset = { game, mode -> viewModel.applyAimPreset(game, mode) },
                                            onCalibrateGyro = { viewModel.startGyroCalibration() },
                                            onSelectSavedProfile = { profile -> viewModel.selectSensitivityProfile(profile) },
                                            onExportProfilesJson = { viewModel.exportSensitivityProfilesJson() },
                                            onImportProfilesJson = { raw -> viewModel.importSensitivityProfilesJson(raw) },
                                            isPremium = entitlement.isPremium,
                                            isAutopilotActive = autopilotState.isSessionActive,
                                            isBenchmarking = isBenchmarking,
                                            thermalSeverity = protectionStatus.overallSeverity,
                                            initialTab = pendingAimTab,
                                            onBackClick = { navController.popBackStack() }
                                        )
                                    }
                                    composable(Screen.BenchmarkLab.route) {
                                        val benchmarkLabResults by viewModel.benchmarkLabResults.collectAsStateWithLifecycle()
                                        val labProgress by viewModel.labProgress.collectAsStateWithLifecycle()
                                        val activeLabWorkload by viewModel.activeLabWorkload.collectAsStateWithLifecycle()
                                        val labTelemetryTemp by viewModel.labTelemetryTemp.collectAsStateWithLifecycle()
                                        val labTelemetryThermal by viewModel.labTelemetryThermal.collectAsStateWithLifecycle()
                                        BenchmarkLabScreen(
                                            labResults = benchmarkLabResults,
                                            isLabRunning = isLabRunning,
                                            labProgress = labProgress,
                                            activeWorkload = activeLabWorkload,
                                            telemetryTemp = labTelemetryTemp,
                                            telemetryThermal = labTelemetryThermal,
                                            isPremium = entitlement.isPremium,
                                            isAutopilotActive = autopilotState.isSessionActive,
                                            isBenchmarking = isBenchmarking,
                                            thermalSeverity = protectionStatus.overallSeverity,
                                            onRunWorkload = { ctx, workload -> viewModel.runBenchmarkLabWorkload(ctx, workload) },
                                            onCancelLab = { viewModel.cancelBenchmarkLab() },
                                            onClearHistory = { viewModel.clearBenchmarkLabHistory() },
                                            onBackClick = { navController.popBackStack() }
                                        )
                                    }
                                    composable(Screen.Reports.route) {
                                        val benchmarkSeconds by viewModel.benchmarkSeconds.collectAsStateWithLifecycle()
                                        val benchmarkSessions by viewModel.benchmarkSessions.collectAsStateWithLifecycle()
                                        val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
                                        val deviceIqReport by viewModel.deviceIqReport.collectAsStateWithLifecycle()
                                        val benchmarkLabResults by viewModel.benchmarkLabResults.collectAsStateWithLifecycle()
                                        val gameProfiles by viewModel.gameProfiles.collectAsStateWithLifecycle()
                                        ReportsScreen(
                                            stats = deviceStats,
                                            isBenchmarking = isBenchmarking,
                                            benchmarkSeconds = benchmarkSeconds,
                                            benchmarkSessions = benchmarkSessions,
                                            isPremium = entitlement.isPremium,
                                            isAutopilotActive = autopilotState.isSessionActive,
                                            isScanning = isScanning,
                                            protectionStatus = protectionStatus,
                                            deviceIqReport = deviceIqReport,
                                            benchmarkLabResults = benchmarkLabResults,
                                            gameProfiles = gameProfiles,
                                            onNavigateToDeviceIq = {
                                                navController.navigate(Screen.DeviceIq.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onEnsureDeviceIq = {
                                                viewModel.ensureDeviceIqLoaded(applicationContext)
                                            },
                                            onStartBenchmark = { label, game, graphics, fpsSource, notes ->
                                                viewModel.startBenchmarkSession(
                                                    context = applicationContext,
                                                    label = label,
                                                    gameTitle = game,
                                                    graphicsSettings = graphics,
                                                    fpsSource = fpsSource,
                                                    testNotes = notes
                                                )
                                            },
                                            onStopBenchmark = { avgFps, minFps ->
                                                viewModel.stopBenchmarkSession(applicationContext, avgFps, minFps)
                                            },
                                            onUpdateUserReportedFps = { sessionId, userFps ->
                                                viewModel.updateSessionUserReportedFps(sessionId, userFps)
                                            },
                                            onNavigateToPremium = {
                                                navController.navigate(Screen.Premium.route)
                                            }
                                        )
                                    }
                                    composable(Screen.Settings.route) {
                                        val lowEndModeState by viewModel.lowEndModeState.collectAsStateWithLifecycle()
                                        val selfBenchmarkReport by viewModel.selfBenchmarkReport.collectAsStateWithLifecycle()
                                        SettingsScreen(
                                            overlayConfig = overlayConfig,
                                            lowEndModeState = lowEndModeState,
                                            selfBenchmarkReport = selfBenchmarkReport,
                                            onUpdateOverlayConfig = { transform ->
                                                viewModel.updateOverlayConfig(applicationContext, transform)
                                            },
                                            onSelectLowEndPreference = { pref ->
                                                viewModel.setLowEndModePreference(applicationContext, pref)
                                            },
                                            onRunSelfBenchmark = {
                                                viewModel.runSelfOverheadBenchmark(applicationContext)
                                            },
                                            onNavigateToPremium = {
                                                navController.navigate(Screen.Premium.route)
                                            },
                                            onOpenPermissionCenter = {
                                                navController.navigate(Screen.PermissionCenter.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onOpenAbout = {
                                                navController.navigate(Screen.About.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onOpenHelpFaq = {
                                                navController.navigate(Screen.HelpFaq.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onOpenProfile = {
                                                navController.navigate(Screen.Profile.route) {
                                                    launchSingleTop = true
                                                }
                                            }
                                        )
                                    }
                                    composable(Screen.Profile.route) {
                                        val gameProfiles by viewModel.gameProfiles.collectAsStateWithLifecycle()
                                        val benchmarkSessions by viewModel.benchmarkSessions.collectAsStateWithLifecycle()
                                        ProfileScreen(
                                            deviceStats = deviceStats,
                                            activeProfile = autopilotState.activeProfile,
                                            savedGamesCount = gameProfiles.count { it.isInLibrary },
                                            recordedSessionsCount = benchmarkSessions.size,
                                            isPremium = entitlement.isPremium,
                                            onBackClick = { navController.popBackStack() },
                                            onOpenPremium = {
                                                navController.navigate(Screen.Premium.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onOpenSettings = {
                                                navController.popBackStack(Screen.Settings.route, inclusive = false)
                                            }
                                        )
                                    }
                                    composable(Screen.PermissionCenter.route) {
                                        PermissionSetupScreen(
                                            onFinishSetup = { navController.popBackStack() },
                                            isOnboardingMode = false
                                        )
                                    }
                                    composable(Screen.About.route) {
                                        AboutGameBoostScreen(
                                            onBackClick = { navController.popBackStack() },
                                            onOpenHelpFaq = {
                                                navController.navigate(Screen.HelpFaq.route) { launchSingleTop = true }
                                            },
                                            onOpenPermissionCenter = {
                                                navController.navigate(Screen.PermissionCenter.route) { launchSingleTop = true }
                                            }
                                        )
                                    }
                                    composable(Screen.HelpFaq.route) {
                                        HelpFaqScreen(
                                            onBackClick = { navController.popBackStack() },
                                            onOpenPermissionCenter = {
                                                navController.navigate(Screen.PermissionCenter.route) { launchSingleTop = true }
                                            }
                                        )
                                    }
                                    composable(Screen.GameDetail.route) { backStackEntry ->
                                        val gameProfiles by viewModel.gameProfiles.collectAsStateWithLifecycle()
                                        val benchmarkSessions by viewModel.benchmarkSessions.collectAsStateWithLifecycle()
                                        val deviceIqReport by viewModel.deviceIqReport.collectAsStateWithLifecycle()
                                        val benchmarkLabResults by viewModel.benchmarkLabResults.collectAsStateWithLifecycle()
                                        val encodedId = backStackEntry.arguments?.getString("gameId").orEmpty()
                                        val gameId = android.net.Uri.decode(encodedId)
                                        val selectedGame = gameProfiles.firstOrNull { it.id == gameId }
                                        GameDetailScreen(
                                            game = selectedGame,
                                            recordedSessions = benchmarkSessions,
                                            noHudModeEnabled = overlayConfig.noHudModeEnabled,
                                            isHudRunning = isOverlayHudRunning,
                                            deviceStats = deviceStats,
                                            deviceIqReport = deviceIqReport,
                                            benchmarkLabResults = benchmarkLabResults,
                                            onUpdateUserReportedFps = { sessionId, userFps ->
                                                viewModel.updateSessionUserReportedFps(sessionId, userFps)
                                            },
                                            onNavigateToDeviceIq = {
                                                navController.navigate(Screen.DeviceIq.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onEnsureDeviceIq = {
                                                viewModel.ensureDeviceIqLoaded(applicationContext)
                                            },
                                            onLaunchGame = { target ->
                                                InterstitialAdManager.showIfReadyAndContinue(
                                                    activity = this@MainActivity,
                                                    eligibilityContext = buildStartSessionInterstitialContext()
                                                ) {
                                                    viewModel.launchGame(applicationContext, target, true)
                                                }
                                            },
                                            onToggleFavorite = { target ->
                                                viewModel.toggleGameFavorite(target.id)
                                            },
                                            onSelectPerformanceMode = { target, mode ->
                                                viewModel.updateGameProfile(target.id, mode, target.fpsLock)
                                            },
                                            onOpenHudSettings = {
                                                navController.navigate(Screen.Settings.route) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onRemoveFromLibrary = { target ->
                                                viewModel.deleteGameProfilePermanently(target.id)
                                                navController.popBackStack()
                                            },
                                            onBackClick = { navController.popBackStack() }
                                        )
                                    }
                                    composable(Screen.GamePreparation.route) {
                                        val gamePreparationState by viewModel.gamePreparationState.collectAsStateWithLifecycle()
                                        val gameProfiles by viewModel.gameProfiles.collectAsStateWithLifecycle()
                                        val openConfirmNow = openGamePrepConfirmOnEnter
                                        LaunchedEffect(openConfirmNow) {
                                            if (openConfirmNow) {
                                                openGamePrepConfirmOnEnter = false
                                            }
                                        }
                                        GamePreparationScreen(
                                            uiState = gamePreparationState,
                                            availableGames = gameProfiles,
                                            noHudModeEnabled = overlayConfig.noHudModeEnabled,
                                            openConfirmationInitially = openConfirmNow,
                                            onRefreshSnapshot = {
                                                viewModel.refreshGamePreparationSnapshot(applicationContext)
                                            },
                                            onUpdateConfig = { transform ->
                                                viewModel.updateGamePreparationConfig(applicationContext, transform)
                                            },
                                            onConfirmApply = {
                                                viewModel.applyGamePreparation(applicationContext)
                                            },
                                            onRestoreSettings = {
                                                viewModel.restoreGamePreparation(applicationContext)
                                            },
                                            onLaunchGame = { target ->
                                                InterstitialAdManager.showIfReadyAndContinue(
                                                    activity = this@MainActivity,
                                                    eligibilityContext = buildStartSessionInterstitialContext()
                                                ) {
                                                    viewModel.launchGame(applicationContext, target, true)
                                                }
                                            },
                                            onOpenDndSettings = {
                                                GamePreparationManager.openDndAccessSettings(this@MainActivity)
                                            },
                                            onOpenWriteSettings = {
                                                GamePreparationManager.openWriteSettingsScreen(this@MainActivity)
                                            },
                                            onOpenDeveloperOptions = {
                                                GamePreparationManager.openDeveloperOptions(this@MainActivity)
                                            },
                                            onBackClick = { navController.popBackStack() }
                                        )
                                    }
                                    composable(Screen.DeviceIq.route) {
                                        val deviceIqReport by viewModel.deviceIqReport.collectAsStateWithLifecycle()
                                        val isDeviceIqRefreshing by viewModel.isDeviceIqRefreshing.collectAsStateWithLifecycle()
                                        DeviceIqScreen(
                                            report = deviceIqReport,
                                            isRefreshing = isDeviceIqRefreshing,
                                            onRefresh = { force -> viewModel.refreshDeviceIq(applicationContext, force) },
                                            onBackClick = { navController.popBackStack() }
                                        )
                                    }
                                    composable(Screen.PhoneCleanup.route) {
                                        PhoneCleanupScreen(
                                            onBackClick = { navController.popBackStack() }
                                        )
                                    }
                                    composable(Screen.CommandCenter.route) {
                                        val commandCenterState by viewModel.commandCenterState.collectAsStateWithLifecycle()
                                        LaunchedEffect(Unit) {
                                            viewModel.ensureCommandCenterLoaded(applicationContext)
                                        }
                                        CommandCenterScreen(
                                            uiState = commandCenterState,
                                            onBackClick = { navController.popBackStack() },
                                            onInputChanged = { text -> viewModel.updateCommandCenterInput(applicationContext, text) },
                                            onAnalyzeCommand = { overrideText ->
                                                viewModel.analyzeCommandCenterInput(
                                                    context = applicationContext,
                                                    inputOverride = overrideText,
                                                    activity = this@MainActivity
                                                )
                                            },
                                            onExecutePlan = {
                                                viewModel.executeActiveCommandCenterPlan(
                                                    context = applicationContext,
                                                    activity = this@MainActivity
                                                )
                                            },
                                            onCancelPlan = { viewModel.cancelCommandCenterExecution(applicationContext) },
                                            onRestoreSessionSettings = { viewModel.restoreFromCommandCenter(applicationContext) },
                                            onSelectOperatingMode = { mode -> viewModel.selectCommandCenterMode(applicationContext, mode) },
                                            onToggleThermalGuard = { enabled -> viewModel.setCommandCenterThermalGuard(applicationContext, enabled) },
                                            onToggleBatteryGuard = { enabled -> viewModel.setCommandCenterBatteryGuard(applicationContext, enabled) },
                                            onSaveConfig = { viewModel.saveCommandCenterConfig(applicationContext) },
                                            onLoadConfig = { cfg ->
                                                viewModel.loadSavedCommandCenterConfig(
                                                    context = applicationContext,
                                                    config = cfg,
                                                    activity = this@MainActivity
                                                )
                                            },
                                            onDeleteConfig = { cfgId -> viewModel.deleteSavedCommandCenterConfig(applicationContext, cfgId) },
                                            onClearHistory = { viewModel.clearCommandCenterHistory(applicationContext) },
                                            onDismissBanner = { viewModel.clearCommandCenterBanner() },
                                            onToggleVoiceFeedback = { enabled ->
                                                viewModel.setCommandCenterVoiceFeedback(applicationContext, enabled)
                                            },
                                            onOpenPermissionSettings = { permType ->
                                                if (!PermissionManager.openPermissionSettings(this@MainActivity, permType)) {
                                                    navController.navigate(Screen.PermissionCenter.route) {
                                                        launchSingleTop = true
                                                    }
                                                }
                                            },
                                            onNavigateRoute = { target ->
                                                when (target) {
                                                    "phone_cleanup" -> navController.navigate(Screen.PhoneCleanup.route) { launchSingleTop = true }
                                                    "reports" -> navController.navigate(Screen.Reports.route) { launchSingleTop = true }
                                                    "device_iq" -> navController.navigate(Screen.DeviceIq.route) { launchSingleTop = true }
                                                    else -> Unit
                                                }
                                            }
                                        )
                                    }
                                            }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isOnboardingCompleted && !showSplash && showGamePrepIntro) {
                        GamePreparationIntroDialog(
                            onPrepareMyPhone = {
                                GamePreparationManager.setIntroCompleted(applicationContext, true)
                                showGamePrepIntro = false
                                openGamePrepConfirmOnEnter = true
                                navController.navigate(Screen.GamePreparation.route) {
                                    launchSingleTop = true
                                }
                            },
                            onCustomizeSettings = {
                                GamePreparationManager.setIntroCompleted(applicationContext, true)
                                showGamePrepIntro = false
                                openGamePrepConfirmOnEnter = false
                                navController.navigate(Screen.GamePreparation.route) {
                                    launchSingleTop = true
                                }
                            },
                            onSkipForNow = {
                                GamePreparationManager.setIntroCompleted(applicationContext, true)
                                showGamePrepIntro = false
                            }
                        )
                    }

                    SplashTransitionOverlay(
                        visible = showSplash,
                        onDismiss = { showSplash = false }
                    )
                }
            }
        }
    }
}
