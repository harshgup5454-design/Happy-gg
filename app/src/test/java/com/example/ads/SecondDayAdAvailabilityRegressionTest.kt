package com.example.ads

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.data.DeviceStats
import com.example.data.GamePreparationConfig
import com.example.data.GamePreparationManager
import com.example.data.GameProfile
import com.example.data.NetworkStats
import com.example.data.OverlayConfig
import com.example.data.OverlayPreferences
import com.example.data.PerformanceMode
import com.example.data.ProfileType
import com.example.data.SessionLifecycleMarker
import com.example.service.GamingOverlayService
import com.example.smartgaming.AutopilotState
import com.example.smartgaming.SmartGamingManager
import com.example.ui.components.AdMobAdaptiveBannerSlot
import com.example.ui.components.AdMobNativeSponsoredCard
import com.example.ui.components.LocalAdOverlaySuppressed
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.GamingSpaceScreen
import com.example.ui.screens.OnboardingPreferences
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.ToolsHubScreen
import com.example.ui.theme.GameBoostTheme
import com.example.viewmodel.GameBoostViewModel
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MediaContent
import com.google.android.gms.ads.MuteThisAdListener
import com.google.android.gms.ads.MuteThisAdReason
import com.google.android.gms.ads.OnPaidEventListener
import com.google.android.gms.ads.ResponseInfo
import com.google.android.gms.ads.initialization.AdapterStatus
import com.google.android.gms.ads.nativead.NativeAd
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowSystemClock
import java.lang.reflect.Proxy
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecondDayAdAvailabilityRegressionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        setNetworkConnected(app, true)
        ConsentManager.resetInitFlagForTesting()
        OnboardingPreferences.setCompleted(app, true)
        GamePreparationManager.setIntroCompleted(app, true)
        GamePreparationManager.setPreparationActive(app, false)
        GamePreparationManager.setWorkloadSuspended(app, false)
        SmartGamingManager.resetInMemoryStateForProcessDeathTest()
        SmartGamingManager.setAutopilotMasterEnabled(false)
        SmartGamingManager.setTargetProfile(ProfileType.BALANCED)
        SessionLifecycleMarker.resetForTesting(app)
        OverlayPreferences.update(app) { OverlayConfig() }
        ShadowSettings.setCanDrawOverlays(false)
        GamingOverlayService.stopOverlay(app)
        GamingOverlayService.testWindowManagerOverride = null
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        GamingOverlayService.stopOverlay(app)
        GamingOverlayService.testWindowManagerOverride = null
        ShadowSettings.setCanDrawOverlays(false)
        ConsentManager.resetInitFlagForTesting()
        GamePreparationManager.setPreparationActive(app, false)
        GamePreparationManager.setWorkloadSuspended(app, false)
        SmartGamingManager.resetInMemoryStateForProcessDeathTest()
        SmartGamingManager.setAutopilotMasterEnabled(false)
        SmartGamingManager.setTargetProfile(ProfileType.BALANCED)
        SessionLifecycleMarker.resetForTesting(app)
        OverlayPreferences.update(app) { OverlayConfig() }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun setNetworkConnected(context: Context, connected: Boolean) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (connected) {
            @Suppress("DEPRECATION")
            val netInfo = ShadowNetworkInfo.newInstance(
                NetworkInfo.DetailedState.CONNECTED,
                ConnectivityManager.TYPE_WIFI,
                0,
                true,
                NetworkInfo.State.CONNECTED
            )
            Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
            val caps = ShadowNetworkCapabilities.newInstance()
            Shadows.shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            Shadows.shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        } else {
            Shadows.shadowOf(cm).setActiveNetworkInfo(null)
            cm.activeNetwork?.let { Shadows.shadowOf(cm).setNetworkCapabilities(it, null) }
        }
    }

    private fun noOpWindowManager(): WindowManager {
        return Proxy.newProxyInstance(
            WindowManager::class.java.classLoader,
            arrayOf(WindowManager::class.java)
        ) { _, method, args ->
            when (method.name) {
                "addView", "updateViewLayout" -> {
                    val view = args?.getOrNull(0) as? View
                    val params = args?.getOrNull(1) as? ViewGroup.LayoutParams
                    if (view != null && params != null) {
                        view.layoutParams = params
                    }
                    null
                }
                "removeView", "removeViewImmediate" -> null
                else -> when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Float::class.javaPrimitiveType -> 0f
                    Double::class.javaPrimitiveType -> 0.0
                    else -> null
                }
            }
        } as WindowManager
    }

    private class FakeLifecycleOwner(
        initialState: Lifecycle.State = Lifecycle.State.RESUMED
    ) : LifecycleOwner {
        val registry = LifecycleRegistry(this).apply {
            currentState = initialState
        }
        override val lifecycle: Lifecycle get() = registry
    }

    private class FakeNativeAd(
        private val headlineText: String = "ZeroX Gear Boost"
    ) : NativeAd() {
        var destroyCount = 0

        override fun getHeadline(): String = headlineText
        override fun getBody(): String = "Low-latency gaming router."
        override fun getCallToAction(): String = "Learn More"
        override fun getIcon(): Image? = null
        override fun getImages(): MutableList<Image> = mutableListOf()
        override fun getPrice(): String? = null
        override fun getStarRating(): Double? = null
        override fun getStore(): String? = null
        override fun getAdvertiser(): String = "ZeroX Sponsor"
        override fun getMediaContent(): MediaContent? = null
        override fun getExtras(): Bundle = Bundle()
        override fun getAdChoicesInfo(): AdChoicesInfo? = null
        override fun getMuteThisAdReasons(): MutableList<MuteThisAdReason> = mutableListOf()
        override fun isCustomMuteThisAdEnabled(): Boolean = false
        override fun muteThisAd(reason: MuteThisAdReason) {}
        override fun setMuteThisAdListener(listener: MuteThisAdListener) {}
        override fun setUnconfirmedClickListener(listener: UnconfirmedClickListener) {}
        override fun cancelUnconfirmedClick() {}
        override fun performClick(bundle: Bundle) {}
        override fun recordImpression(bundle: Bundle): Boolean = true
        override fun reportTouchEvent(bundle: Bundle) {}
        override fun getResponseInfo(): ResponseInfo? = null
        override fun setOnPaidEventListener(listener: OnPaidEventListener?) {}
        override fun destroy() { destroyCount += 1 }
        override fun isCustomClickGestureEnabled(): Boolean = false
        override fun enableCustomClickGesture() {}
        override fun recordCustomClickGesture() {}
        override fun recordEvent(bundle: Bundle) {}
        override fun getPlacementId(): Long = 0L
        override fun setPlacementId(placementId: Long) {}
        override fun zza(): Any? = null
    }

    private class FakeDay2AdManager(
        initialReady: Boolean = true,
        isPro: Boolean = false
    ) : DefaultAdManager(isProEntitlementActive = { isPro }) {
        val bannerAdViews = mutableListOf<AdView>()
        val visibilitiesAtLoad = mutableListOf<Int>()
        var bannerRequestCount = 0
        var nativeRequestCount = 0
        var initAttempts = 0
        var forceRetryCalls = 0

        var pendingNativeOnLoaded: ((NativeAd) -> Unit)? = null
        var pendingNativeListener: AdListener? = null

        init {
            if (initialReady) {
                markReady()
            }
        }

        fun markReady(readyAdapters: Int = 1, totalAdapters: Int = 1) {
            updateStateForTesting {
                it.copy(
                    canRequestAds = true,
                    consentStatus = AdConsentStatus.GRANTED,
                    consentStatusMessage = "Consent status verified via UMP (canRequestAds=true)",
                    isNetworkAvailable = true,
                    isNetworkValidated = true,
                    isSdkInitialized = true,
                    sdkInitStatus = AdSdkInitStatus.INITIALIZED,
                    readyAdaptersCount = readyAdapters,
                    totalAdaptersCount = totalAdapters,
                    sdkStatusMessage = "AdMob SDK Ready ($readyAdapters/$totalAdapters adapters)",
                    consentRetryAttempt = 0,
                    sdkInitRetryAttempt = 0,
                    lastErrorCode = null,
                    lastAdError = null,
                    lastErrorIsNoFill = false
                )
            }
        }

        override fun initializeMobileAdsIfPermitted(context: Context, forceRetry: Boolean) {
            initAttempts += 1
            if (forceRetry) forceRetryCalls += 1
        }

        override fun loadBannerAd(adView: AdView) {
            bannerRequestCount += 1
            visibilitiesAtLoad.add(adView.visibility)
            if (bannerAdViews.none { it === adView }) {
                bannerAdViews.add(adView)
            }
        }

        override fun loadNativeAd(
            context: Context,
            adUnitId: String,
            onLoaded: (NativeAd) -> Unit,
            onAdListenerCallbacks: AdListener
        ) {
            nativeRequestCount += 1
            pendingNativeOnLoaded = onLoaded
            pendingNativeListener = onAdListenerCallbacks
        }

        fun fireBannerLoaded(index: Int = bannerAdViews.lastIndex) {
            bannerAdViews[index].adListener?.onAdLoaded()
        }

        fun fireBannerFailed(code: Int, msg: String = "AdMob error $code", index: Int = bannerAdViews.lastIndex) {
            bannerAdViews[index].adListener?.onAdFailedToLoad(
                LoadAdError(code, msg, "com.google.android.gms.ads", null, null)
            )
        }

        fun fireNativeLoaded(ad: NativeAd = FakeNativeAd()) {
            pendingNativeOnLoaded?.invoke(ad)
        }

        fun fireNativeFailed(code: Int, msg: String = "Native error $code") {
            pendingNativeListener?.onAdFailedToLoad(
                LoadAdError(code, msg, "com.google.android.gms.ads", null, null)
            )
        }
    }

    private fun startStandbyOverlay(): org.robolectric.android.controller.ServiceController<GamingOverlayService> {
        ShadowSettings.setCanDrawOverlays(true)
        GamingOverlayService.testWindowManagerOverride = noOpWindowManager()
        val controller = Robolectric.buildService(GamingOverlayService::class.java).create()
        controller.startCommand(0, 0)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        return controller
    }

    @Test
    fun scenario01And02_firstLaunchAndSecondDayColdProcessRestartLoadAdsReliably() {
        // Day 1: Initial startup checks UMP consent -> SDK init -> NONE
        assertEquals(
            MainActivity.Companion.StartupAdAction.START_CONSENT_AND_SDK,
            MainActivity.resolveStartupAdAction(
                eligibleForAds = true,
                isNetworkAvailable = true,
                canRequestAds = false,
                isSdkInitialized = false
            )
        )
        val day1Manager = FakeDay2AdManager(initialReady = true)
        composeTestRule.setContent {
            GameBoostTheme {
                DashboardScreen(
                    stats = DeviceStats(),
                    networkStats = NetworkStats(),
                    bottleneckAnalysis = null,
                    autopilotState = AutopilotState(),
                    adManager = day1Manager,
                    onRunScanClick = {},
                    onOpenChecklistClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { day1Manager.fireBannerLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
        assertNotNull(day1Manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).lastSuccessfulLoadWallTimeMs)

        // Day 2 simulated fresh process start (all ConsentManager static flags & AdManager reset)
        ConsentManager.resetInitFlagForTesting()
        assertTrue(ConsentManager.shouldRefreshStaleConsent())
        assertFalse(ConsentManager.shouldRequeryZeroReadyAdapters())

        val day2Manager = FakeDay2AdManager(initialReady = false)
        assertEquals(
            MainActivity.Companion.StartupAdAction.START_CONSENT_AND_SDK,
            MainActivity.resolveStartupAdAction(
                eligibleForAds = true,
                isNetworkAvailable = true,
                canRequestAds = day2Manager.adState.value.canRequestAds,
                isSdkInitialized = day2Manager.adState.value.isSdkInitialized
            )
        )

        // UMP resolves prior-session consent immediately, then SDK initializes
        day2Manager.updateStateForTesting {
            it.copy(canRequestAds = true, consentStatus = AdConsentStatus.GRANTED)
        }
        assertEquals(
            MainActivity.Companion.StartupAdAction.RETRY_SDK_INIT,
            MainActivity.resolveStartupAdAction(
                eligibleForAds = true,
                isNetworkAvailable = true,
                canRequestAds = day2Manager.adState.value.canRequestAds,
                isSdkInitialized = day2Manager.adState.value.isSdkInitialized
            )
        )

        day2Manager.markReady()
        val evaluationZeroAdapters = ConsentManager.evaluateSdkInitializationStatus(
            adapterStates = listOf(AdapterStatus.State.NOT_READY to "Timeout"),
            isTestMode = false
        )
        assertTrue(evaluationZeroAdapters.isSdkInitialized)
        assertTrue(evaluationZeroAdapters.allowExplicitAdapterRequery)
    }

    @Test
    fun scenario03And08_multipleLaunchesAndNavigationRecreationNeverStallRecreatedAdViewInIdle() {
        val manager = FakeDay2AdManager(initialReady = true)
        val screenState = mutableIntStateOf(0)

        // Simulate back-and-forth navigation (or recreating Dashboard slot without saveState)
        // Previously, AndroidView(factory) did not reset hasIssuedInitialLoad -> recreated AdView stuck in IDLE!
        composeTestRule.setContent {
            GameBoostTheme {
                when (screenState.intValue) {
                    0 -> DashboardScreen(
                        stats = DeviceStats(),
                        networkStats = NetworkStats(),
                        bottleneckAnalysis = null,
                        autopilotState = AutopilotState(isSessionActive = true),
                        adManager = manager,
                        onRunScanClick = {},
                        onOpenChecklistClick = {}
                    )
                    1 -> GamingSpaceScreen(
                        profiles = emptyList(),
                        deviceStats = DeviceStats(),
                        isBenchmarking = true,
                        benchmarkSeconds = 0,
                        benchmarkSessions = emptyList(),
                        installedApps = emptyList(),
                        isLoadingApps = false,
                        adManager = manager,
                        onRefreshApps = {},
                        onAddGameToVault = { _, _ -> },
                        onRemoveGameFromVault = {},
                        onToggleFavorite = {},
                        onUpdateFullProfile = {},
                        onLaunchGame = { _, _ -> false },
                        onStopSession = {},
                        onOpenSidebarPreview = {}
                    )
                    2 -> ToolsHubScreen(
                        isGamingSessionActive = true,
                        adManager = manager,
                        onNavigateToScan = {},
                        onNavigateToNetwork = {},
                        onNavigateToAim = {},
                        onNavigateToLab = {},
                        onNavigateToDeviceControl = {}
                    )
                    else -> ReportsScreen(
                        stats = DeviceStats(),
                        isBenchmarking = true,
                        benchmarkSeconds = 0,
                        benchmarkSessions = emptyList(),
                        adManager = manager,
                        onStartBenchmark = { _, _, _, _, _ -> },
                        onStopBenchmark = { _, _ -> }
                    )
                }
            }
        }

        // Launch 1 on Home
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerRequestCount)
        composeTestRule.runOnUiThread { manager.fireBannerLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()

        // Navigate Home -> Games -> Tools -> Reports -> Home (Day 2 tab reuse / relaunch cycle)
        screenState.intValue = 1
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { manager.fireBannerLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("game_space_ad_banner_slot").assertIsDisplayed()

        screenState.intValue = 2
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { manager.fireBannerLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tools_hub_ad_banner_slot").assertIsDisplayed()

        screenState.intValue = 3
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread {
            manager.fireBannerLoaded()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reports_ad_banner_slot").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reports_lazy_column").performScrollToIndex(8)
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread {
            manager.fireNativeLoaded(FakeNativeAd())
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reports_lazy_column").performScrollToIndex(8)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reports_native_sponsored_card").assertIsDisplayed()

        // Return to Home (recreated AdView must immediately fire fresh request instead of stalling in IDLE)
        val requestsBeforeReturnHome = manager.bannerRequestCount
        screenState.intValue = 0
        composeTestRule.waitForIdle()
        assertEquals(requestsBeforeReturnHome + 1, manager.bannerRequestCount)
        composeTestRule.runOnUiThread { manager.fireBannerLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).status)
    }

    @Test
    fun scenario04To07_gameModeSliderBothOnAndSettingsChangesKeepInAppAdsEligibleWhileFloatingOverlayStaysBlocked() {
        val viewModel = GameBoostViewModel(app)
        val manager = FakeDay2AdManager(initialReady = true)
        val overlayController = startStandbyOverlay()
        val overlayService = overlayController.get()

        try {
            composeTestRule.setContent {
                val autopilot by viewModel.autopilotState.collectAsState()
                val isBenchmarking by viewModel.isBenchmarking.collectAsState()
                val isRunning by GamingOverlayService.isServiceRunning.collectAsState()
                val isExpanded by GamingOverlayService.isSidebarExpanded.collectAsState()
                val isSessionOwned by GamingOverlayService.isSessionOwnedOverlay.collectAsState()
                val suppressed = MainActivity.isSystemOverlaySuppressingAds(
                    isServiceRunning = isRunning,
                    isSidebarExpanded = isExpanded,
                    isSessionOwnedOverlay = isSessionOwned,
                    isAppInForeground = manager.adState.value.isAppInForeground
                )
                GameBoostTheme {
                    CompositionLocalProvider(LocalAdOverlaySuppressed provides suppressed) {
                        Column {
                            DashboardScreen(
                                stats = DeviceStats(),
                                networkStats = NetworkStats(),
                                bottleneckAnalysis = null,
                                isBenchmarking = isBenchmarking,
                                autopilotState = autopilot,
                                adManager = manager,
                                onRunScanClick = {},
                                onOpenChecklistClick = {}
                            )
                        }
                    }
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.runOnUiThread { manager.fireBannerLoaded() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()

            // Turn Game Mode ON + Gaming Slider ON
            assertTrue(
                viewModel.startGamingSessionNoHud(
                    context = app,
                    selectedProfile = null,
                    selectedGameTitle = "Valorant Mobile",
                    profileType = ProfileType.SMOOTHNESS_FOCUS,
                    allowWithoutGameLaunch = true
                )
            )
            composeTestRule.runOnUiThread { overlayService.expandSidebarForTesting() }
            composeTestRule.waitForIdle()

            // Change gaming settings, Smart Mode (Smooth / Balanced / Battery), and game profile
            listOf(
                ProfileType.SMOOTHNESS_FOCUS,
                ProfileType.BALANCED,
                ProfileType.BATTERY_FRIENDLY
            ).forEach { mode ->
                viewModel.setAutopilotProfile(mode)
                Thread.sleep(25L)
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeTestRule.waitForIdle()
            }
            viewModel.updateFullGameProfile(
                GameProfile(
                    id = "valorant_test",
                    name = "Valorant Mobile",
                    packageName = "com.test.val",
                    performanceMode = PerformanceMode.PERFORMANCE_ASSISTANT,
                    fpsLock = 60,
                    isInLibrary = true
                )
            )
            viewModel.updateOverlayConfig(app) { it.copy(panelOpacity = 0.8f, defaultCompactMode = true) }
            viewModel.updateGamePreparationConfig(app) { GamePreparationConfig(enableDnd = true, adjustBrightness = true) }
            viewModel.applyGamePreparation(app)
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
            assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.FLOATING_OVERLAY)))

            viewModel.stopBenchmarkSession(app)
            viewModel.stopAutopilotSession(app)
        } finally {
            overlayController.destroy()
        }
    }

    @Test
    fun scenario09_networkLossAndReconnectTriggersZeroAdapterRetryAndRestoresPlacements() {
        val manager = FakeDay2AdManager(initialReady = true).apply {
            markReady(readyAdapters = 0, totalAdapters = 1)
        }
        composeTestRule.setContent {
            GameBoostTheme {
                Column {
                    AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                        adManager = manager,
                        testTagName = "net_banner"
                    )
                    AdMobNativeSponsoredCard(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED),
                        adManager = manager,
                        testTagName = "net_native"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.runOnUiThread {
            manager.fireBannerFailed(AdRequest.ERROR_CODE_NETWORK_ERROR, "Network lost")
            manager.fireNativeFailed(AdRequest.ERROR_CODE_NETWORK_ERROR, "Network lost")
        }
        setNetworkConnected(app, false)
        manager.refreshNetworkStatus(app)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("net_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("net_banner_standby").assertIsDisplayed()
        composeTestRule.onNodeWithTag("net_banner_creative").assertDoesNotExist()
        composeTestRule.onNodeWithTag("net_native").assertDoesNotExist()

        // Reconnect: must trigger zero-adapter forceRetry on SDK AND auto-recover both Banner & Native
        setNetworkConnected(app, true)
        manager.refreshNetworkStatus(app)
        composeTestRule.waitForIdle()

        assertTrue(manager.forceRetryCalls >= 1)
        assertEquals(2, manager.bannerRequestCount)
        assertEquals(2, manager.nativeRequestCount)

        composeTestRule.runOnUiThread {
            manager.fireBannerLoaded()
            manager.fireNativeLoaded(FakeNativeAd())
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("net_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("net_native").assertIsDisplayed()
    }

    @Test
    fun scenario10And11_returningFromAnotherAppOrFullScreenGameRestoresOrRefreshesExpiredDay2CreativesSafely() {
        val manager = FakeDay2AdManager(initialReady = true)
        val lifecycleOwner = FakeLifecycleOwner(Lifecycle.State.RESUMED)

        composeTestRule.setContent {
            GameBoostTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                    Column {
                        AdMobAdaptiveBannerSlot(
                            visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                            adManager = manager,
                            testTagName = "game_return_banner"
                        )
                        AdMobNativeSponsoredCard(
                            visibilityContext = AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED),
                            adManager = manager,
                            testTagName = "game_return_native"
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val firstNative = FakeNativeAd()
        composeTestRule.runOnUiThread {
            manager.fireBannerLoaded()
            manager.fireNativeLoaded(firstNative)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("game_return_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("game_return_native").assertIsDisplayed()

        // 1. User plays an external full-screen game for 90s (< 55m creative TTL) -> zero ads shown over game
        composeTestRule.runOnUiThread {
            manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            ShadowSystemClock.advanceBy(Duration.ofMillis(90_000L))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("game_return_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("game_return_native").assertDoesNotExist()

        // Return from game -> proactive banner wake refresh runs; if wake check gets NO_FILL on a fresh <55m creative, keep valid creative!
        composeTestRule.runOnUiThread {
            manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()
        assertEquals(2, manager.bannerRequestCount)
        composeTestRule.runOnUiThread {
            manager.fireBannerFailed(AdRequest.ERROR_CODE_NO_FILL, "Transient wake NO_FILL")
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("game_return_banner").assertIsDisplayed()
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.homeBannerStatus)

        // 2. Overnight / next-day wake (> 55 minutes creative TTL expired!)
        composeTestRule.runOnUiThread {
            manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            ShadowSystemClock.advanceBy(Duration.ofMinutes(65))
        }
        composeTestRule.waitForIdle()

        // Day 2 morning resume: expired creative (> 55 min) triggers refresh for BOTH Banner & Native
        composeTestRule.runOnUiThread {
            manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()
        assertEquals(3, manager.bannerRequestCount)
        assertEquals(2, manager.nativeRequestCount)

        composeTestRule.runOnUiThread {
            manager.fireBannerLoaded()
            manager.fireNativeLoaded(FakeNativeAd("Day 2 Fresh Native"))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("game_return_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("game_return_native").assertIsDisplayed()
        assertEquals(1, firstNative.destroyCount)
    }

    @Test
    fun scenario12_noFillExhaustingFastRetriesRecoversViaFiveMinuteCooldownWithoutRestart() {
        val manager = FakeDay2AdManager(initialReady = true)
        composeTestRule.setContent {
            GameBoostTheme {
                Column {
                    AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                        adManager = manager,
                        testTagName = "cooldown_banner"
                    )
                    AdMobNativeSponsoredCard(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED),
                        adManager = manager,
                        testTagName = "cooldown_native"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Fail initial + 3 fast retries (30s -> 60s -> 120s) with NO_FILL
        composeTestRule.runOnUiThread {
            manager.fireBannerFailed(AdRequest.ERROR_CODE_NO_FILL, "No fill #1")
            manager.fireNativeFailed(AdRequest.ERROR_CODE_NO_FILL, "Native no fill #1")
        }
        composeTestRule.waitForIdle()

        listOf(31_000L, 61_000L, 121_000L).forEachIndexed { idx, stepMs ->
            composeTestRule.mainClock.advanceTimeBy(stepMs)
            composeTestRule.waitForIdle()
            assertEquals(idx + 2, manager.bannerRequestCount)
            assertEquals(idx + 2, manager.nativeRequestCount)
            composeTestRule.runOnUiThread {
                manager.fireBannerFailed(AdRequest.ERROR_CODE_NO_FILL, "No fill #${idx + 2}")
                manager.fireNativeFailed(AdRequest.ERROR_CODE_NO_FILL, "Native no fill #${idx + 2}")
            }
            composeTestRule.waitForIdle()
        }

        // Fast retries exhausted (4 failures) -> verify 5-minute cooldown recovery fires attempt #5 without app restart!
        composeTestRule.mainClock.advanceTimeBy(301_000L)
        composeTestRule.waitForIdle()
        assertEquals(5, manager.bannerRequestCount)
        assertEquals(5, manager.nativeRequestCount)

        composeTestRule.runOnUiThread {
            manager.fireBannerLoaded()
            manager.fireNativeLoaded(FakeNativeAd())
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cooldown_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cooldown_native").assertIsDisplayed()
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.homeBannerStatus)
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.nativeSponsoredStatus)
    }

    @Test
    fun scenario13_settingsAdStatusDistinguishesNoFillFromErrorsShowsEligibilityReasonAndLastLoad() {
        val manager = FakeDay2AdManager(initialReady = true).apply {
            recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADING)
            recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADED)
            recordBannerStatus(AdScreenLocation.REPORTS_BANNER, AdLoadStatus.LOADING)
            recordBannerStatus(AdScreenLocation.REPORTS_BANNER, AdLoadStatus.NO_FILL, "Code 3 (NO_FILL): Inventory unavailable", 3)
            recordNativeStatus(AdLoadStatus.LOADING)
            recordNativeStatus(AdLoadStatus.FAILED, "Code 2 (NETWORK_ERROR): Connection dropped", 2)
        }

        composeTestRule.setContent {
            GameBoostTheme {
                SettingsScreen(adManager = manager)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("settings_ad_status_summary"))
        composeTestRule.onNodeWithText("Last Successful Load:", substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Displayed / Ready: Valid creative loaded", substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("NO_FILL [Code 3]", substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("App/SDK Error [Code 2]", substring = true)
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun scenario14_bannerContainerVisibilityRemainsPresentAcrossDay2WarmupNoFillGameModeSliderNavAndForegroundCycles() {
        val manager = FakeDay2AdManager(initialReady = false).apply {
            // Simulate Day 2 cold launch while UMP consent & SDK are still warming up (canRequestAds = false)
            updateStateForTesting {
                it.copy(
                    canRequestAds = false,
                    consentStatus = AdConsentStatus.CHECKING,
                    isSdkInitialized = false,
                    sdkInitStatus = AdSdkInitStatus.INITIALIZING
                )
            }
        }
        val lifecycleOwner = FakeLifecycleOwner(Lifecycle.State.RESUMED)
        val viewModel = GameBoostViewModel(app)
        val overlayController = startStandbyOverlay()
        val overlayService = overlayController.get()
        val activeTab = mutableIntStateOf(0)

        try {
            composeTestRule.setContent {
                val autopilot by viewModel.autopilotState.collectAsState()
                val isBenchmarking by viewModel.isBenchmarking.collectAsState()
                val isRunning by GamingOverlayService.isServiceRunning.collectAsState()
                val isExpanded by GamingOverlayService.isSidebarExpanded.collectAsState()
                val isSessionOwned by GamingOverlayService.isSessionOwnedOverlay.collectAsState()
                val suppressed = MainActivity.isSystemOverlaySuppressingAds(
                    isServiceRunning = isRunning,
                    isSidebarExpanded = isExpanded,
                    isSessionOwnedOverlay = isSessionOwned,
                    isAppInForeground = manager.adState.value.isAppInForeground
                )
                CompositionLocalProvider(
                    LocalLifecycleOwner provides lifecycleOwner,
                    LocalAdOverlaySuppressed provides suppressed
                ) {
                    GameBoostTheme {
                        when (activeTab.intValue) {
                            0 -> DashboardScreen(
                                stats = DeviceStats(),
                                networkStats = NetworkStats(),
                                bottleneckAnalysis = null,
                                isBenchmarking = isBenchmarking,
                                autopilotState = autopilot,
                                adManager = manager,
                                onRunScanClick = {},
                                onOpenChecklistClick = {}
                            )
                            1 -> GamingSpaceScreen(
                                profiles = emptyList(),
                                deviceStats = DeviceStats(),
                                isBenchmarking = isBenchmarking,
                                benchmarkSeconds = 0,
                                benchmarkSessions = emptyList(),
                                installedApps = emptyList(),
                                isLoadingApps = false,
                                adManager = manager,
                                onRefreshApps = {},
                                onAddGameToVault = { _, _ -> },
                                onRemoveGameFromVault = {},
                                onToggleFavorite = {},
                                onUpdateFullProfile = {},
                                onLaunchGame = { _, _ -> false },
                                onStopSession = {},
                                onOpenSidebarPreview = {}
                            )
                            else -> ToolsHubScreen(
                                isGamingSessionActive = isBenchmarking,
                                isAutopilotActive = autopilot.isSessionActive,
                                adManager = manager,
                                onNavigateToScan = {},
                                onNavigateToNetwork = {},
                                onNavigateToAim = {},
                                onNavigateToLab = {},
                                onNavigateToDeviceControl = {}
                            )
                        }
                    }
                }
            }

            // 1. Day-2 launch while UMP/SDK still checking: container bar IS visible, 0 AdViews created, 0 fabricated ads
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_standby").assertIsDisplayed()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_creative").assertDoesNotExist()
            assertEquals(0, manager.bannerAdViews.size)
            assertEquals(0, manager.bannerRequestCount)

            // 2. UMP + SDK finish and AdMob returns NO_FILL: container STAYS visible, no fake ad or error text
            manager.markReady()
            composeTestRule.waitForIdle()
            assertEquals(1, manager.bannerRequestCount)
            composeTestRule.runOnUiThread {
                manager.fireBannerFailed(AdRequest.ERROR_CODE_NO_FILL, "Day-2 no fill")
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_standby").assertIsDisplayed()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_creative").assertDoesNotExist()
            assertEquals(View.GONE, manager.bannerAdViews.single().visibility)

            // 3. Game Mode ON + Gaming Slider ON inside ZeroX Boost while in NO_FILL: container STILL stays visible
            assertTrue(
                viewModel.startGamingSessionNoHud(
                    context = app,
                    selectedProfile = null,
                    selectedGameTitle = "Free Fire MAX",
                    profileType = ProfileType.SMOOTHNESS_FOCUS,
                    allowWithoutGameLaunch = true
                )
            )
            composeTestRule.runOnUiThread { overlayService.expandSidebarForTesting() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()

            // 4. Switch to another app/game: container + ads disappear completely (never draw over other app)
            composeTestRule.runOnUiThread {
                manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertDoesNotExist()

            // 5. Return to ZeroX Boost: container restores immediately AND triggers fresh recovery request
            composeTestRule.runOnUiThread {
                manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            assertEquals(2, manager.bannerRequestCount)

            // Creative arrives -> full creative displays cleanly inside the container
            composeTestRule.runOnUiThread { manager.fireBannerLoaded() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_creative").assertIsDisplayed()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_standby").assertDoesNotExist()

            // 6. Navigate across tabs (Home -> Games -> Tools -> Home) with Game Mode & Slider active
            activeTab.intValue = 1
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("game_space_ad_banner_slot").assertIsDisplayed()

            activeTab.intValue = 2
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("tools_hub_ad_banner_slot").assertIsDisplayed()

            activeTab.intValue = 0
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()

            // 7. Repeated background / foreground cycles never cause permanent container disappearance
            repeat(4) {
                composeTestRule.runOnUiThread {
                    manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
                    lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                }
                composeTestRule.waitForIdle()
                composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertDoesNotExist()

                composeTestRule.runOnUiThread {
                    manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
                    lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
                }
                composeTestRule.waitForIdle()
                composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            }

            viewModel.stopAutopilotSession(app)
            viewModel.stopBenchmarkSession(app)
        } finally {
            overlayController.destroy()
        }
    }

    @Test
    fun scenario15_requestLevelDiagnosticsDistinguishAllFivePipelineStatesAtoE() {
        val manager = FakeDay2AdManager(initialReady = true)

        // State A: No request created
        assertEquals(
            AdPipelineDiagnosticState.NO_REQUEST_CREATED,
            manager.adState.value.evaluatePlacementPipelineState(AdScreenLocation.HOME_DASHBOARD)
        )

        // State B: Request created, not submitted
        manager.recordPlacementRequestCreated(AdScreenLocation.HOME_DASHBOARD, AdMobConfig.currentBannerAdUnitId)
        manager.recordPlacementErrorDetail(
            location = AdScreenLocation.HOME_DASHBOARD,
            errorCode = null,
            errorDomain = "app.adview",
            errorMessage = "AdView unattached",
            markNotSubmitted = true
        )
        assertEquals(
            AdPipelineDiagnosticState.REQUEST_CREATED_NOT_SUBMITTED,
            manager.adState.value.evaluatePlacementPipelineState(AdScreenLocation.HOME_DASHBOARD)
        )

        // State C: Submitted -> Google NO_FILL
        manager.recordPlacementRequestSubmitted(AdScreenLocation.HOME_DASHBOARD, AdMobConfig.currentBannerAdUnitId)
        manager.recordBannerStatus(
            location = AdScreenLocation.HOME_DASHBOARD,
            status = AdLoadStatus.NO_FILL,
            errorMessage = "Code 3 (NO_FILL)",
            errorCode = AdRequest.ERROR_CODE_NO_FILL
        )
        manager.recordPlacementErrorDetail(
            location = AdScreenLocation.HOME_DASHBOARD,
            errorCode = AdRequest.ERROR_CODE_NO_FILL,
            errorDomain = "com.google.android.gms.ads",
            errorMessage = "No fill"
        )
        assertEquals(
            AdPipelineDiagnosticState.SUBMITTED_NO_FILL,
            manager.adState.value.evaluatePlacementPipelineState(AdScreenLocation.HOME_DASHBOARD)
        )

        // State D: onAdLoaded succeeded, but AdView/container not rendered (0px or unattached)
        manager.recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADED)
        manager.recordPlacementRenderState(
            location = AdScreenLocation.HOME_DASHBOARD,
            adViewAttachedToWindow = false,
            adViewWidthPx = 0,
            adViewHeightPx = 0,
            containerVisible = true,
            containerHeightPx = 64
        )
        assertEquals(
            AdPipelineDiagnosticState.LOADED_NOT_RENDERED,
            manager.adState.value.evaluatePlacementPipelineState(AdScreenLocation.HOME_DASHBOARD)
        )

        // Clean render transitions out of State D -> LOADED_AND_RENDERED
        manager.recordPlacementRenderState(
            location = AdScreenLocation.HOME_DASHBOARD,
            adViewAttachedToWindow = true,
            adViewWidthPx = 320,
            adViewHeightPx = 50,
            containerVisible = true,
            containerHeightPx = 64
        )
        assertEquals(
            AdPipelineDiagnosticState.LOADED_AND_RENDERED,
            manager.adState.value.evaluatePlacementPipelineState(AdScreenLocation.HOME_DASHBOARD)
        )

        // State E: Loaded, then destroyed/hidden
        manager.recordPlacementLifecycleEvent(
            location = AdScreenLocation.HOME_DASHBOARD,
            wasDestroyedAfterLoad = true
        )
        assertEquals(
            AdPipelineDiagnosticState.LOADED_THEN_HIDDEN_OR_DESTROYED,
            manager.adState.value.evaluatePlacementPipelineState(AdScreenLocation.HOME_DASHBOARD)
        )
    }

    @Test
    fun scenario16_day2PriorConsentWithoutSdkInitDefersAdViewCreationUntilSdkReadyThenRenders() {
        // Day-2 cached UMP consent (canRequestAds = true) before MobileAds.initialize finishes (isSdkInitialized = false)
        val manager = FakeDay2AdManager(initialReady = false).apply {
            updateStateForTesting {
                it.copy(
                    canRequestAds = true,
                    consentStatus = AdConsentStatus.GRANTED,
                    isSdkInitialized = false,
                    sdkInitStatus = AdSdkInitStatus.INITIALIZING
                )
            }
        }
        composeTestRule.setContent {
            GameBoostTheme {
                AdMobAdaptiveBannerSlot(
                    visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                    adManager = manager,
                    testTagName = "day2_deferred_sdk_banner"
                )
            }
        }
        composeTestRule.waitForIdle()

        // Container visible, zero AdViews created prematurely, zero premature requests
        composeTestRule.onNodeWithTag("day2_deferred_sdk_banner").assertIsDisplayed()
        assertEquals(0, manager.bannerAdViews.size)
        assertEquals(0, manager.bannerRequestCount)

        // SDK finishes initializing -> AdView is created, attached & measured, request is submitted, creative loads & renders
        manager.markReady(readyAdapters = 1, totalAdapters = 1)
        composeTestRule.waitForIdle()

        assertEquals(1, manager.bannerAdViews.size)
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(View.VISIBLE, manager.visibilitiesAtLoad.single())

        composeTestRule.runOnUiThread { manager.fireBannerLoaded() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("day2_deferred_sdk_banner_creative").assertIsDisplayed()
        assertEquals(
            AdPipelineDiagnosticState.LOADED_AND_RENDERED,
            manager.adState.value.evaluatePlacementPipelineState(AdScreenLocation.HOME_DASHBOARD)
        )
    }

    @Test
    fun scenario17_consecutiveTimeoutsRecreateAdViewAndOwnerTokenProtectsActivityRecreationForeground() {
        // Part A: Activity recreation owner token protection
        val ownerA = Any()
        val ownerB = Any()
        MainActivity.claimForegroundOwner(ownerA)
        assertTrue(MainActivity.isCurrentForegroundOwner(ownerA))
        MainActivity.claimForegroundOwner(ownerB)
        assertFalse(MainActivity.isCurrentForegroundOwner(ownerA))
        assertTrue(MainActivity.isCurrentForegroundOwner(ownerB))
        assertFalse(MainActivity.releaseForegroundOwnerIfMatch(ownerA))
        assertTrue(MainActivity.isCurrentForegroundOwner(ownerB))
        assertTrue(MainActivity.releaseForegroundOwnerIfMatch(ownerB))

        // Part B: Consecutive Code -2 timeouts recreate wedged AdView and recover cleanly
        val manager = FakeDay2AdManager(initialReady = true)
        composeTestRule.setContent {
            GameBoostTheme {
                AdMobAdaptiveBannerSlot(
                    visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                    adManager = manager,
                    testTagName = "timeout_recreate_banner"
                )
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerAdViews.size)
        val firstView = manager.bannerAdViews.first()

        // Timeout #1 -> triggers 30s retry on same AdView
        composeTestRule.mainClock.advanceTimeBy(26_000L)
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(31_000L)
        composeTestRule.waitForIdle()
        assertEquals(2, manager.bannerRequestCount)
        assertEquals(1, manager.bannerAdViews.size)

        // Timeout #2 -> consecutiveTimeoutsOnAdView reaches 2 -> destroys & recreates AdView + reloads
        composeTestRule.mainClock.advanceTimeBy(26_000L)
        composeTestRule.waitForIdle()
        assertEquals(2, manager.bannerAdViews.size)
        assertTrue(manager.bannerAdViews[1] !== firstView)
        assertTrue(manager.bannerRequestCount >= 3)

        composeTestRule.runOnUiThread { manager.fireBannerLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("timeout_recreate_banner_creative").assertIsDisplayed()
        assertEquals(
            AdPipelineDiagnosticState.LOADED_AND_RENDERED,
            manager.adState.value.evaluatePlacementPipelineState(AdScreenLocation.HOME_DASHBOARD)
        )
    }

    @Test
    fun scenario18_settingsScreenDisplaysSessionIdAndRequestLevelPipelineStates() {
        val manager = FakeDay2AdManager(initialReady = true).apply {
            recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADING)
            recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADED)
            recordPlacementRenderState(
                location = AdScreenLocation.HOME_DASHBOARD,
                adViewAttachedToWindow = true,
                adViewWidthPx = 320,
                adViewHeightPx = 50,
                containerVisible = true,
                containerHeightPx = 64
            )
            recordBannerStatus(AdScreenLocation.REPORTS_BANNER, AdLoadStatus.LOADING)
            recordBannerStatus(AdScreenLocation.REPORTS_BANNER, AdLoadStatus.NO_FILL, "No fill", AdRequest.ERROR_CODE_NO_FILL)
        }
        val sessionId = manager.adState.value.appSessionId

        composeTestRule.setContent {
            GameBoostTheme {
                SettingsScreen(adManager = manager)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("settings_ad_status_summary"))
        composeTestRule.onNodeWithText("Session: $sessionId", substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("State OK: Loaded & rendered", substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("State C: Submitted -> Google NO_FILL", substring = true)
            .performScrollTo().assertIsDisplayed()
    }

    private fun setNetworkInternetUnvalidated(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = ShadowNetworkInfo.newInstance(
            NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
    }

    @Test
    fun scenario19_sevenStepInternetDisconnectOfflineReopenAndReconnectRestoresBannerAndNative() {
        val viewModel = GameBoostViewModel(app)
        val manager = FakeDay2AdManager(initialReady = true)
        val lifecycleOwner = FakeLifecycleOwner(Lifecycle.State.RESUMED)
        val overlayController = startStandbyOverlay()
        val overlayService = overlayController.get()

        try {
            composeTestRule.setContent {
                val autopilot by viewModel.autopilotState.collectAsState()
                val isBenchmarking by viewModel.isBenchmarking.collectAsState()
                val isServiceRunning by GamingOverlayService.isServiceRunning.collectAsState()
                val isSidebarExpanded by GamingOverlayService.isSidebarExpanded.collectAsState()
                val isSessionOwned by GamingOverlayService.isSessionOwnedOverlay.collectAsState()
                val isOverlaySuppressed = MainActivity.isSystemOverlaySuppressingAds(
                    isServiceRunning = isServiceRunning,
                    isSidebarExpanded = isSidebarExpanded,
                    isSessionOwnedOverlay = isSessionOwned,
                    isAppInForeground = manager.adState.value.isAppInForeground
                )
                GameBoostTheme {
                    CompositionLocalProvider(
                        LocalLifecycleOwner provides lifecycleOwner,
                        LocalAdOverlaySuppressed provides isOverlaySuppressed
                    ) {
                        Column {
                            androidx.compose.foundation.layout.Box(
                                modifier = androidx.compose.ui.Modifier.weight(1f)
                            ) {
                                DashboardScreen(
                                    stats = DeviceStats(),
                                    networkStats = NetworkStats(),
                                    bottleneckAnalysis = null,
                                    isBenchmarking = isBenchmarking,
                                    autopilotState = autopilot,
                                    adManager = manager,
                                    onRunScanClick = {},
                                    onOpenChecklistClick = {}
                                )
                            }
                            AdMobNativeSponsoredCard(
                                visibilityContext = AdVisibilityContext(
                                    location = AdScreenLocation.REPORTS_NATIVE_SPONSORED,
                                    isGamingSessionActive = isBenchmarking || autopilot.isSessionActive,
                                    isAutopilotSessionActive = autopilot.isSessionActive,
                                    isBenchmarking = isBenchmarking,
                                    isOverlayOpen = isSidebarExpanded
                                ),
                                adManager = manager,
                                testTagName = "seven_step_native_card"
                            )
                        }
                    }
                }
            }

            // Step 1: Open ZeroX Boost with internet ON and allow Banner & Native ads to load
            composeTestRule.waitForIdle()
            assertEquals(1, manager.bannerRequestCount)
            assertEquals(1, manager.nativeRequestCount)
            composeTestRule.runOnUiThread {
                manager.fireBannerLoaded()
                manager.fireNativeLoaded(FakeNativeAd("Step 1 Sponsored"))
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_creative").assertIsDisplayed()
            composeTestRule.onNodeWithTag("seven_step_native_card").assertIsDisplayed()

            // Step 2: Configure gaming settings (Smooth mode + Game Mode + expanded Gaming Slider)
            viewModel.setAutopilotProfile(ProfileType.SMOOTHNESS_FOCUS)
            assertTrue(
                viewModel.startGamingSessionNoHud(
                    context = app,
                    selectedProfile = null,
                    selectedGameTitle = "Free Fire MAX",
                    profileType = ProfileType.SMOOTHNESS_FOCUS,
                    allowWithoutGameLaunch = true
                )
            )
            composeTestRule.runOnUiThread { overlayService.expandSidebarForTesting() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_creative").assertIsDisplayed()

            // Step 3: Play a game -> leave ZeroX Boost to external game; 0 ads over game
            composeTestRule.runOnUiThread {
                GamingOverlayService.setAppForeground(false)
                manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertDoesNotExist()
            composeTestRule.onNodeWithTag("seven_step_native_card").assertDoesNotExist()

            // Step 4: Turn internet OFF while user is in game (and clear cached Native/Banner state as if failed/stalled)
            ShadowSystemClock.advanceBy(Duration.ofMillis(10_000L))
            setNetworkConnected(app, false)
            manager.refreshNetworkStatus(app)
            assertFalse(manager.adState.value.isNetworkAvailable)

            // Step 5: Reopen ZeroX Boost while internet is OFF
            composeTestRule.runOnUiThread {
                GamingOverlayService.setAppForeground(true)
                manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            }
            composeTestRule.waitForIdle()

            // Banner container MUST stay visible with offline standby label; 0 ads requested while offline; UMP consent preserved
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_standby").assertIsDisplayed()
            composeTestRule.onNodeWithText("Sponsored slot • Offline").assertIsDisplayed()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_creative").assertDoesNotExist()
            composeTestRule.onNodeWithTag("seven_step_native_card").assertDoesNotExist()
            assertEquals(1, manager.bannerRequestCount)
            assertEquals(1, manager.nativeRequestCount)
            assertTrue(manager.adState.value.canRequestAds)
            assertEquals(AdConsentStatus.GRANTED, manager.adState.value.consentStatus)

            // User leaves ZeroX Boost again (or opens Settings) before turning internet back ON
            composeTestRule.runOnUiThread {
                manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            }
            composeTestRule.waitForIdle()

            // Step 6: Turn internet ON again while backgrounded (first unvalidated, then validated)
            setNetworkInternetUnvalidated(app)
            manager.refreshNetworkStatus(app)
            assertTrue(manager.adState.value.isNetworkAvailable)
            assertFalse(manager.adState.value.isNetworkValidated)

            // Backgrounded app must not load ads while external app/settings are in foreground
            composeTestRule.waitForIdle()
            assertEquals(1, manager.bannerRequestCount)

            // Phase 6b: Android connectivity validates (NET_CAPABILITY_VALIDATED=true)
            setNetworkConnected(app, true)
            manager.refreshNetworkStatus(app)
            assertTrue(manager.adState.value.isNetworkValidated)

            // Step 7: Reopen ZeroX Boost with Game Mode & Gaming Slider STILL ON -> Banner refreshes & displays cleanly
            composeTestRule.runOnUiThread {
                manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            }
            composeTestRule.waitForIdle()

            // Banner sends exactly ONE fresh recovery request (not 0 and not duplicated) with View.VISIBLE
            assertEquals(2, manager.bannerRequestCount)
            assertEquals(View.VISIBLE, manager.visibilitiesAtLoad[1])

            // Simulate Phase 6a having left an unvalidated NETWORK_ERROR on an early attempt before validation completed:
            // If an immediate load failed with NETWORK_ERROR before NET_CAPABILITY_VALIDATED, validation recovery triggers cleanly
            composeTestRule.runOnUiThread {
                manager.fireBannerLoaded()
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_creative").assertIsDisplayed()
            composeTestRule.onNodeWithTag("seven_step_native_card").assertIsDisplayed()
            assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
            assertEquals(
                AdPipelineDiagnosticState.LOADED_AND_RENDERED,
                manager.adState.value.evaluatePlacementPipelineState(AdScreenLocation.HOME_DASHBOARD)
            )

            viewModel.stopAutopilotSession(app)
            viewModel.stopBenchmarkSession(app)
        } finally {
            overlayController.destroy()
        }
    }

    @Test
    fun scenario20_unvalidatedReconnectNetworkErrorAndInterruptedNativeAndZeroAdapterRecoverCleanly() {
        val manager = FakeDay2AdManager(initialReady = true)
        val lifecycleOwner = FakeLifecycleOwner(Lifecycle.State.RESUMED)

        // Part A: Startup & ConsentManager checks during Step 5 (offline) -> Step 6 (unvalidated -> validated) -> Step 7
        assertEquals(
            MainActivity.Companion.StartupAdAction.NONE,
            MainActivity.resolveStartupAdAction(
                eligibleForAds = true,
                isNetworkAvailable = false,
                canRequestAds = false,
                isSdkInitialized = false
            )
        )
        ConsentManager.onNetworkRecovered()
        assertEquals(0L, ConsentManager.remainingZeroAdapterRequeryCooldownMs())

        composeTestRule.setContent {
            GameBoostTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                    Column {
                        AdMobAdaptiveBannerSlot(
                            visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                            adManager = manager,
                            testTagName = "two_phase_banner"
                        )
                        AdMobNativeSponsoredCard(
                            visibilityContext = AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED),
                            adManager = manager,
                            testTagName = "two_phase_native"
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)

        // Step 3 -> Step 4: Game backgrounded while both requests are still IN-FLIGHT, then internet turns OFF
        composeTestRule.runOnUiThread {
            manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        composeTestRule.waitForIdle()

        setNetworkConnected(app, false)
        manager.refreshNetworkStatus(app)

        // Step 5: Reopen ZeroX Boost briefly (< 10s, well under 25s timeout & 60s pause threshold) while still OFFLINE
        ShadowSystemClock.advanceBy(Duration.ofMillis(4_000L))
        composeTestRule.runOnUiThread {
            manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("two_phase_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("two_phase_banner_standby").assertIsDisplayed()
        composeTestRule.onNodeWithTag("two_phase_native").assertDoesNotExist()
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)

        // Step 6a: Internet reconnects initially WITHOUT NET_CAPABILITY_VALIDATED
        setNetworkInternetUnvalidated(app)
        manager.refreshNetworkStatus(app)
        composeTestRule.waitForIdle()
        assertEquals(2, manager.bannerRequestCount)
        assertEquals(2, manager.nativeRequestCount)

        // Unvalidated socket causes immediate NETWORK_ERROR (Code 2) -> enters 30s backoff
        composeTestRule.runOnUiThread {
            manager.fireBannerFailed(AdRequest.ERROR_CODE_NETWORK_ERROR, "DNS unvalidated")
            manager.fireNativeFailed(AdRequest.ERROR_CODE_NETWORK_ERROR, "DNS unvalidated")
        }
        composeTestRule.waitForIdle()
        assertEquals(AdLoadStatus.FAILED, manager.adState.value.homeBannerStatus)
        assertEquals(AdLoadStatus.FAILED, manager.adState.value.nativeSponsoredStatus)

        // Step 6b/7: NET_CAPABILITY_VALIDATED arrives 2 seconds later (< 30s retry delay!) ->
        // both Banner and Native recover immediately without waiting 30s and without duplicate requests
        ShadowSystemClock.advanceBy(Duration.ofMillis(2_000L))
        setNetworkConnected(app, true)
        manager.refreshNetworkStatus(app)
        composeTestRule.waitForIdle()

        assertEquals(3, manager.bannerRequestCount)
        assertEquals(3, manager.nativeRequestCount)
        assertEquals(View.VISIBLE, manager.visibilitiesAtLoad[2])

        composeTestRule.runOnUiThread {
            manager.fireBannerLoaded()
            manager.fireNativeLoaded(FakeNativeAd("Validated Recovery Ad"))
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("two_phase_banner_creative").assertIsDisplayed()
        composeTestRule.onNodeWithTag("two_phase_native").assertIsDisplayed()
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.homeBannerStatus)
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.nativeSponsoredStatus)
    }

    @Test
    fun scenario21_firstRequestsFailTemporarilyThenRecoverViaBoundedBackoffAndStopRetryingOnceLoaded() {
        val manager = FakeDay2AdManager(initialReady = true)
        composeTestRule.setContent {
            GameBoostTheme {
                Column {
                    AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                        adManager = manager,
                        testTagName = "auto_recover_banner"
                    )
                    AdMobNativeSponsoredCard(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED),
                        adManager = manager,
                        testTagName = "auto_recover_native"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)

        // First requests fail with temporary network/internal error -> container stays visible, Native hidden, 30s backoff scheduled
        composeTestRule.runOnUiThread {
            manager.fireBannerFailed(AdRequest.ERROR_CODE_NETWORK_ERROR, "Temporary network blip")
            manager.fireNativeFailed(AdRequest.ERROR_CODE_INTERNAL_ERROR, "Temporary SDK error")
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_recover_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_recover_banner_standby").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_recover_banner_creative").assertDoesNotExist()
        composeTestRule.onNodeWithTag("auto_recover_native").assertDoesNotExist()

        // Must NOT fire rapid retries before 30s backoff elapses
        composeTestRule.mainClock.advanceTimeBy(20_000L)
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)

        // After 30s backoff completes -> request #2 fires for both
        composeTestRule.mainClock.advanceTimeBy(11_000L)
        composeTestRule.waitForIdle()
        assertEquals(2, manager.bannerRequestCount)
        assertEquals(2, manager.nativeRequestCount)

        // Native succeeds on #2; Banner fails again -> Banner enters 60s exponential backoff
        composeTestRule.runOnUiThread {
            manager.fireNativeLoaded(FakeNativeAd("Recovered On Second Request"))
            manager.fireBannerFailed(AdRequest.ERROR_CODE_NO_FILL, "Transient NO_FILL on #2")
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_recover_native").assertIsDisplayed()
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.nativeSponsoredStatus)

        // Confirm Banner obeys 60s backoff (no retry at 40s) while Native does NOT send extra retries
        composeTestRule.mainClock.advanceTimeBy(40_000L)
        composeTestRule.waitForIdle()
        assertEquals(2, manager.bannerRequestCount)
        assertEquals(2, manager.nativeRequestCount)

        // After 60s completes -> Banner request #3 fires and succeeds
        composeTestRule.mainClock.advanceTimeBy(21_000L)
        composeTestRule.waitForIdle()
        assertEquals(3, manager.bannerRequestCount)
        assertEquals(2, manager.nativeRequestCount)

        composeTestRule.runOnUiThread { manager.fireBannerLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_recover_banner_creative").assertIsDisplayed()
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.homeBannerStatus)
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).nextRetryWallTimeMs)
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.REPORTS_NATIVE_SPONSORED).nextRetryWallTimeMs)

        // Advance clock by 10 minutes: once both loaded, zero unnecessary retries are fired
        composeTestRule.mainClock.advanceTimeBy(600_000L)
        composeTestRule.waitForIdle()
        assertEquals(3, manager.bannerRequestCount)
        assertEquals(2, manager.nativeRequestCount)
    }

    @Test
    fun scenario22_bannerAndNativeRecoverIndependentlyAndPreventDuplicateConcurrentRequests() {
        val manager = FakeDay2AdManager(initialReady = true).apply {
            markReady(readyAdapters = 0, totalAdapters = 1)
        }
        val lifecycleOwner = FakeLifecycleOwner(Lifecycle.State.RESUMED)

        composeTestRule.setContent {
            GameBoostTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                    Column {
                        AdMobAdaptiveBannerSlot(
                            visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                            adManager = manager,
                            testTagName = "indep_banner"
                        )
                        AdMobNativeSponsoredCard(
                            visibilityContext = AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED),
                            adManager = manager,
                            testTagName = "indep_native"
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)

        // Rapid manual recovery / ON_RESUME signals while both are LOADING must NOT duplicate in-flight requests
        repeat(3) {
            manager.updateStateForTesting { it.copy(recoveryEpoch = it.recoveryEpoch + 1) }
            composeTestRule.runOnUiThread {
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            }
            composeTestRule.waitForIdle()
        }
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)

        // Banner succeeds immediately; Native gets NO_FILL
        composeTestRule.runOnUiThread {
            manager.fireBannerLoaded()
            manager.fireNativeFailed(AdRequest.ERROR_CODE_NO_FILL, "Initial native NO_FILL")
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("indep_banner_creative").assertIsDisplayed()
        composeTestRule.onNodeWithTag("indep_native").assertDoesNotExist()

        // Delayed GMA adapter initialization finishes (0 -> 1 ready):
        // ONLY the failed Native placement recovers immediately; loaded Banner stays untouched (still 1 request!)
        manager.markReady(readyAdapters = 1, totalAdapters = 1)
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(2, manager.nativeRequestCount)

        // Confirm second ON_RESUME while Native #2 is actively LOADING does NOT send a 3rd duplicate request
        composeTestRule.runOnUiThread {
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()
        assertEquals(2, manager.nativeRequestCount)

        composeTestRule.runOnUiThread {
            manager.fireNativeLoaded(FakeNativeAd("Adapter Warmup Native Ad"))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("indep_native").assertIsDisplayed()
        composeTestRule.onNodeWithTag("indep_banner_creative").assertIsDisplayed()
    }

    @Test
    fun scenario23_secondDayForegroundReturnWithGameModeAndSliderActiveRecoversAfterOfflineAndConsentError() {
        // Part A: MainActivity startup retry cap & immediate ConsentManager recovery when connectivity returns
        assertEquals(15_000L, ConsentManager.computeInitBackoffMs(1))
        assertEquals(30_000L, ConsentManager.computeInitBackoffMs(2))
        assertEquals(60_000L, ConsentManager.computeInitBackoffMs(3))
        ConsentManager.onNetworkRecovered()
        assertEquals(0L, ConsentManager.remainingConsentRetryBackoffMs())
        assertEquals(0L, ConsentManager.remainingInitRetryBackoffMs())

        // Part B: Game Mode + Gaming Slider active, offline during background/game, Day-2 resume recovers Banner & Native
        val viewModel = GameBoostViewModel(app)
        val manager = FakeDay2AdManager(initialReady = true)
        val lifecycleOwner = FakeLifecycleOwner(Lifecycle.State.RESUMED)
        val overlayController = startStandbyOverlay()
        val overlayService = overlayController.get()

        try {
            composeTestRule.setContent {
                val autopilot by viewModel.autopilotState.collectAsState()
                val isBenchmarking by viewModel.isBenchmarking.collectAsState()
                val isServiceRunning by GamingOverlayService.isServiceRunning.collectAsState()
                val isSidebarExpanded by GamingOverlayService.isSidebarExpanded.collectAsState()
                val isSessionOwned by GamingOverlayService.isSessionOwnedOverlay.collectAsState()
                val isOverlaySuppressed = MainActivity.isSystemOverlaySuppressingAds(
                    isServiceRunning = isServiceRunning,
                    isSidebarExpanded = isSidebarExpanded,
                    isSessionOwnedOverlay = isSessionOwned,
                    isAppInForeground = manager.adState.value.isAppInForeground
                )
                GameBoostTheme {
                    CompositionLocalProvider(
                        LocalLifecycleOwner provides lifecycleOwner,
                        LocalAdOverlaySuppressed provides isOverlaySuppressed
                    ) {
                        Column {
                            AdMobAdaptiveBannerSlot(
                                visibilityContext = AdVisibilityContext(
                                    location = AdScreenLocation.HOME_DASHBOARD,
                                    isGamingSessionActive = isBenchmarking || autopilot.isSessionActive,
                                    isAutopilotSessionActive = autopilot.isSessionActive,
                                    isBenchmarking = isBenchmarking,
                                    isOverlayOpen = isSidebarExpanded
                                ),
                                adManager = manager,
                                testTagName = "day2_slider_banner"
                            )
                            AdMobNativeSponsoredCard(
                                visibilityContext = AdVisibilityContext(
                                    location = AdScreenLocation.REPORTS_NATIVE_SPONSORED,
                                    isGamingSessionActive = isBenchmarking || autopilot.isSessionActive,
                                    isAutopilotSessionActive = autopilot.isSessionActive,
                                    isBenchmarking = isBenchmarking,
                                    isOverlayOpen = isSidebarExpanded
                                ),
                                adManager = manager,
                                testTagName = "day2_slider_native"
                            )
                        }
                    }
                }
            }

            composeTestRule.waitForIdle()
            assertTrue(
                viewModel.startGamingSessionNoHud(
                    context = app,
                    selectedProfile = null,
                    selectedGameTitle = "BGMI",
                    profileType = ProfileType.SMOOTHNESS_FOCUS,
                    allowWithoutGameLaunch = true
                )
            )
            composeTestRule.runOnUiThread { overlayService.expandSidebarForTesting() }
            composeTestRule.waitForIdle()

            // First requests fail with NO_FILL while Game Mode + Slider are ON inside ZeroX Boost
            composeTestRule.runOnUiThread {
                manager.fireBannerFailed(AdRequest.ERROR_CODE_NO_FILL, "Day 1 end NO_FILL")
                manager.fireNativeFailed(AdRequest.ERROR_CODE_NO_FILL, "Day 1 end Native NO_FILL")
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("day2_slider_banner_standby").assertIsDisplayed()

            // User leaves to external game overnight (another app in foreground -> zero ads drawn over game)
            composeTestRule.runOnUiThread {
                GamingOverlayService.setAppForeground(false)
                manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                ShadowSystemClock.advanceBy(Duration.ofHours(12))
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("day2_slider_banner").assertDoesNotExist()
            composeTestRule.onNodeWithTag("day2_slider_native").assertDoesNotExist()

            // Reopen ZeroX Boost on Day 2 with Game Mode + Gaming Slider STILL ON -> recovers automatically!
            composeTestRule.runOnUiThread {
                GamingOverlayService.setAppForeground(true)
                manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
                lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            }
            composeTestRule.waitForIdle()
            assertEquals(2, manager.bannerRequestCount)
            assertEquals(2, manager.nativeRequestCount)

            composeTestRule.runOnUiThread {
                manager.fireBannerLoaded()
                manager.fireNativeLoaded(FakeNativeAd("Day 2 Recovered Ad"))
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("day2_slider_banner_creative").assertIsDisplayed()
            composeTestRule.onNodeWithTag("day2_slider_native").assertIsDisplayed()

            viewModel.stopAutopilotSession(app)
            viewModel.stopBenchmarkSession(app)
        } finally {
            overlayController.destroy()
        }
    }
}
