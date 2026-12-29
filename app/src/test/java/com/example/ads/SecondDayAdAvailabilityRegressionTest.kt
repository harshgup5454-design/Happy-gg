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
        composeTestRule.onNodeWithTag("net_banner").assertDoesNotExist()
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
}
