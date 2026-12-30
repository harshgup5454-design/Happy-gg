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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.data.DeviceStats
import com.example.data.GamePreparationConfig
import com.example.data.GamePreparationManager
import com.example.data.GameProfile
import com.example.data.GamingProtectionStatus
import com.example.data.NetworkStats
import com.example.data.OverlayConfig
import com.example.data.OverlayPreferences
import com.example.data.PerformanceMode
import com.example.data.ProfileType
import com.example.data.ProtectionSeverity
import com.example.data.SessionLifecycleMarker
import com.example.service.GamingOverlayService
import com.example.smartgaming.AutopilotState
import com.example.smartgaming.SmartGamingManager
import com.example.ui.components.LocalAdOverlaySuppressed
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.GamingSpaceScreen
import com.example.ui.screens.OnboardingPreferences
import com.example.ui.screens.PermissionSetupScreen
import com.example.ui.screens.ReportsScreen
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
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PostSetupAdEligibilityRegressionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        setNetworkConnected(app, true)
        OnboardingPreferences.setCompleted(app, false)
        GamePreparationManager.setIntroCompleted(app, false)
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
        GamePreparationManager.setPreparationActive(app, false)
        GamePreparationManager.setWorkloadSuspended(app, false)
        SmartGamingManager.resetInMemoryStateForProcessDeathTest()
        SmartGamingManager.setAutopilotMasterEnabled(false)
        SmartGamingManager.setTargetProfile(ProfileType.BALANCED)
        SessionLifecycleMarker.resetForTesting(app)
        OverlayPreferences.update(app) { OverlayConfig() }
        OnboardingPreferences.setCompleted(app, false)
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

    private class FakeNativeAd : NativeAd() {
        override fun getHeadline(): String = "ZeroX Gear Boost"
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
        override fun destroy() {}
        override fun isCustomClickGestureEnabled(): Boolean = false
        override fun enableCustomClickGesture() {}
        override fun recordCustomClickGesture() {}
        override fun recordEvent(bundle: Bundle) {}
        override fun getPlacementId(): Long = 0L
        override fun setPlacementId(placementId: Long) {}
        override fun zza(): Any? = null
    }

    private class FakeRegressionAdManager(
        isPro: Boolean = false
    ) : DefaultAdManager(isProEntitlementActive = { isPro }) {
        val bannerAdViews = mutableListOf<AdView>()
        var bannerRequestCount = 0
        var nativeRequestCount = 0
        var pendingNativeOnLoaded: ((NativeAd) -> Unit)? = null
        var pendingNativeListener: AdListener? = null

        init {
            updateStateForTesting {
                it.copy(
                    canRequestAds = true,
                    consentStatus = AdConsentStatus.GRANTED,
                    isNetworkAvailable = true,
                    isNetworkValidated = true,
                    isSdkInitialized = true,
                    sdkInitStatus = AdSdkInitStatus.INITIALIZED
                )
            }
        }

        override fun loadBannerAd(adView: AdView) {
            bannerRequestCount += 1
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

        fun completeBannerLoaded(index: Int = bannerAdViews.lastIndex) {
            bannerAdViews[index].adListener?.onAdLoaded()
        }

        fun completeBannerFailed(
            code: Int,
            msg: String = "AdMob failure $code",
            index: Int = bannerAdViews.lastIndex
        ) {
            val error = LoadAdError(code, msg, "com.google.android.gms.ads", null, null)
            bannerAdViews[index].adListener?.onAdFailedToLoad(error)
        }

        fun completeNativeLoaded(ad: NativeAd = FakeNativeAd()) {
            pendingNativeOnLoaded?.invoke(ad)
        }
    }

    // 1. Fresh launch -> banner visible
    @Test
    fun scenario01_freshLaunchShowsHomeBanner() {
        OnboardingPreferences.setCompleted(app, true)
        val manager = FakeRegressionAdManager()

        composeTestRule.setContent {
            val isOverlayRunning by GamingOverlayService.isServiceRunning.collectAsState()
            val isSidebarExpanded by GamingOverlayService.isSidebarExpanded.collectAsState()
            val isSessionOwned by GamingOverlayService.isSessionOwnedOverlay.collectAsState()
            val suppressed = MainActivity.isSystemOverlaySuppressingAds(
                isServiceRunning = isOverlayRunning,
                isSidebarExpanded = isSidebarExpanded,
                isSessionOwnedOverlay = isSessionOwned
            )
            GameBoostTheme {
                CompositionLocalProvider(LocalAdOverlaySuppressed provides suppressed) {
                    DashboardScreen(
                        stats = DeviceStats(),
                        networkStats = NetworkStats(),
                        bottleneckAnalysis = null,
                        autopilotState = AutopilotState(isSessionActive = false),
                        adManager = manager,
                        onRunScanClick = {},
                        onOpenChecklistClick = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerRequestCount)
        composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.homeBannerStatus)
    }

    // 2. Complete onboarding -> banner remains eligible
    @Test
    fun scenario02_completeOnboardingMakesAndKeepsBannerEligible() {
        val manager = FakeRegressionAdManager()
        val onboardingCompleted = mutableStateOf(false)

        composeTestRule.setContent {
            val isOverlayRunning by GamingOverlayService.isServiceRunning.collectAsState()
            val isSidebarExpanded by GamingOverlayService.isSidebarExpanded.collectAsState()
            val isSessionOwned by GamingOverlayService.isSessionOwnedOverlay.collectAsState()
            val systemOverlaySuppressing = MainActivity.isSystemOverlaySuppressingAds(
                isServiceRunning = isOverlayRunning,
                isSidebarExpanded = isSidebarExpanded,
                isSessionOwnedOverlay = isSessionOwned
            )
            GameBoostTheme {
                if (!onboardingCompleted.value) {
                    PermissionSetupScreen(
                        onFinishSetup = { onboardingCompleted.value = true },
                        isOnboardingMode = true
                    )
                } else {
                    CompositionLocalProvider(LocalAdOverlaySuppressed provides systemOverlaySuppressing) {
                        DashboardScreen(
                            stats = DeviceStats(),
                            networkStats = NetworkStats(),
                            bottleneckAnalysis = null,
                            autopilotState = AutopilotState(isSessionActive = false),
                            adManager = manager,
                            onRunScanClick = {},
                            onOpenChecklistClick = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        assertFalse(
            MainActivity.isAdSdkStartupEligible(
                isOnboardingCompleted = OnboardingPreferences.isCompleted(app),
                showSplash = false,
                isGamingSessionActive = false,
                isOverlayHudRunning = false,
                isNoHudSessionActive = false
            )
        )

        composeTestRule.onNodeWithTag("onboarding_continue_button").performClick()
        composeTestRule.waitForIdle()

        assertTrue(OnboardingPreferences.isCompleted(app))
        assertTrue(
            MainActivity.isAdSdkStartupEligible(
                isOnboardingCompleted = true,
                showSplash = false,
                isGamingSessionActive = false,
                isOverlayHudRunning = false,
                isNoHudSessionActive = false
            )
        )
        assertEquals(1, manager.bannerRequestCount)
        composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
    }

    // 3. Save gaming profile -> banner remains eligible
    @Test
    fun scenario03_saveGamingProfileKeepsHomeBannerEligibleAndVisible() {
        OnboardingPreferences.setCompleted(app, true)
        val viewModel = GameBoostViewModel(app)
        val manager = FakeRegressionAdManager()
        val standbyOverlayService = startStandbySidebarService()

        try {
            composeTestRule.setContent {
                val autopilot by viewModel.autopilotState.collectAsState()
                val isBenchmarking by viewModel.isBenchmarking.collectAsState()
                val isOverlayRunning by GamingOverlayService.isServiceRunning.collectAsState()
                val isSidebarExpanded by GamingOverlayService.isSidebarExpanded.collectAsState()
                val isSessionOwned by GamingOverlayService.isSessionOwnedOverlay.collectAsState()
                val suppressed = MainActivity.isSystemOverlaySuppressingAds(
                    isServiceRunning = isOverlayRunning,
                    isSidebarExpanded = isSidebarExpanded,
                    isSessionOwnedOverlay = isSessionOwned
                )
                GameBoostTheme {
                    CompositionLocalProvider(LocalAdOverlaySuppressed provides suppressed) {
                        DashboardScreen(
                            stats = DeviceStats(),
                            networkStats = NetworkStats(),
                            bottleneckAnalysis = null,
                            autopilotState = autopilot,
                            isBenchmarking = isBenchmarking,
                            adManager = manager,
                            onRunScanClick = {},
                            onOpenChecklistClick = {}
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()

            // Save a custom gaming profile & configure game tuning
            viewModel.addGameToVault(app, "Arena Legends", "com.test.arenalegends")
            viewModel.updateFullGameProfile(
                GameProfile(
                    id = "custom_arena_legends",
                    name = "Arena Legends",
                    packageName = "com.test.arenalegends",
                    performanceMode = PerformanceMode.PERFORMANCE_ASSISTANT,
                    fpsLock = 60,
                    customNotes = "Tuned for smooth frame pacing",
                    isInLibrary = true
                )
            )
            composeTestRule.waitForIdle()

            assertFalse(viewModel.autopilotState.value.isSessionActive)
            assertFalse(viewModel.isBenchmarking.value)
            assertFalse(viewModel.isNoHudSessionActive.value)
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
            assertEquals(View.VISIBLE, manager.bannerAdViews.single().visibility)
        } finally {
            standbyOverlayService.destroy()
        }
    }

    // 4. Change Smooth/Balanced/Stable mode -> banner remains eligible
    @Test
    fun scenario04_changeSmoothBalancedStableModeKeepsBannerEligible() {
        OnboardingPreferences.setCompleted(app, true)
        val viewModel = GameBoostViewModel(app)
        val manager = FakeRegressionAdManager()
        val standbyOverlayService = startStandbySidebarService()

        try {
            composeTestRule.setContent {
                val autopilot by viewModel.autopilotState.collectAsState()
                val isOverlayRunning by GamingOverlayService.isServiceRunning.collectAsState()
                val isSidebarExpanded by GamingOverlayService.isSidebarExpanded.collectAsState()
                val isSessionOwned by GamingOverlayService.isSessionOwnedOverlay.collectAsState()
                val suppressed = MainActivity.isSystemOverlaySuppressingAds(
                    isServiceRunning = isOverlayRunning,
                    isSidebarExpanded = isSidebarExpanded,
                    isSessionOwnedOverlay = isSessionOwned
                )
                GameBoostTheme {
                    CompositionLocalProvider(LocalAdOverlaySuppressed provides suppressed) {
                        DashboardScreen(
                            stats = DeviceStats(),
                            networkStats = NetworkStats(),
                            bottleneckAnalysis = null,
                            autopilotState = autopilot,
                            adManager = manager,
                            onRunScanClick = {},
                            onOpenChecklistClick = {}
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
            composeTestRule.waitForIdle()

            listOf(
                ProfileType.SMOOTHNESS_FOCUS,
                ProfileType.BALANCED,
                ProfileType.BATTERY_FRIENDLY
            ).forEach { targetMode ->
                viewModel.setAutopilotProfile(targetMode)
                Thread.sleep(50L)
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                composeTestRule.waitForIdle()
                assertEquals(targetMode, viewModel.autopilotState.value.activeProfile)
                assertFalse(viewModel.autopilotState.value.isSessionActive)
                composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
                assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
            }
            assertEquals(1, manager.bannerRequestCount)
        } finally {
            standbyOverlayService.destroy()
        }
    }

    // 5. Complete gaming preparation -> banner remains eligible (even with standby Floating Sidebar handle active!)
    @Test
    fun scenario05_completeGamingPreparationWithStandbyFloatingSidebarKeepsBannerEligible() {
        OnboardingPreferences.setCompleted(app, true)
        val viewModel = GameBoostViewModel(app)
        val manager = FakeRegressionAdManager()
        val standbyOverlayService = startStandbySidebarService()

        try {
            assertTrue(GamingOverlayService.isServiceRunning.value)
            assertFalse(GamingOverlayService.isSidebarExpanded.value)
            assertFalse(GamingOverlayService.isSessionOwnedOverlay.value)

            composeTestRule.setContent {
                val autopilot by viewModel.autopilotState.collectAsState()
                val isOverlayRunning by GamingOverlayService.isServiceRunning.collectAsState()
                val isSidebarExpanded by GamingOverlayService.isSidebarExpanded.collectAsState()
                val isSessionOwned by GamingOverlayService.isSessionOwnedOverlay.collectAsState()
                val systemOverlaySuppressing = MainActivity.isSystemOverlaySuppressingAds(
                    isServiceRunning = isOverlayRunning,
                    isSidebarExpanded = isSidebarExpanded,
                    isSessionOwnedOverlay = isSessionOwned
                )
                GameBoostTheme {
                    CompositionLocalProvider(LocalAdOverlaySuppressed provides systemOverlaySuppressing) {
                        DashboardScreen(
                            stats = DeviceStats(),
                            networkStats = NetworkStats(),
                            bottleneckAnalysis = null,
                            autopilotState = autopilot,
                            adManager = manager,
                            onRunScanClick = {},
                            onOpenChecklistClick = {}
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()

            // Complete gaming preparation setup (DND + brightness + timeout + workload prep + no-HUD toggle preference)
            viewModel.updateOverlayConfig(app) { it.copy(noHudModeEnabled = false) }
            viewModel.updateGamePreparationConfig(app) {
                GamePreparationConfig(
                    enableDnd = true,
                    adjustBrightness = true,
                    targetBrightnessLevel = 160,
                    adjustScreenTimeout = true,
                    targetTimeoutMs = 300_000,
                    reduceZeroXBackgroundWorkload = true
                )
            }
            GamePreparationManager.setIntroCompleted(app, true)
            viewModel.applyGamePreparation(app)
            composeTestRule.waitForIdle()

            val eligibleOnResume = MainActivity.isAdSdkStartupEligible(
                isOnboardingCompleted = true,
                showSplash = false,
                isGamingSessionActive = viewModel.isBenchmarking.value || viewModel.autopilotState.value.isSessionActive,
                isOverlayHudRunning = MainActivity.isSystemOverlaySuppressingAds(
                    isServiceRunning = GamingOverlayService.isServiceRunning.value,
                    isSidebarExpanded = GamingOverlayService.isSidebarExpanded.value,
                    isSessionOwnedOverlay = GamingOverlayService.isSessionOwnedOverlay.value
                ),
                isNoHudSessionActive = viewModel.isNoHudSessionActive.value
            )
            assertTrue(eligibleOnResume)
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
            assertEquals(View.VISIBLE, manager.bannerAdViews.single().visibility)
        } finally {
            standbyOverlayService.destroy()
        }
    }

    // 6. Game Mode ON -> in-app ads remain eligible inside foreground ZeroX Boost
    @Test
    fun scenario06_gameModeOnKeepsInAppAdsEligibleInForeground() {
        OnboardingPreferences.setCompleted(app, true)
        val viewModel = GameBoostViewModel(app)
        val manager = FakeRegressionAdManager()

        composeTestRule.setContent {
            val autopilot by viewModel.autopilotState.collectAsState()
            val isBenchmarking by viewModel.isBenchmarking.collectAsState()
            GameBoostTheme {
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
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()

        // Activate No-HUD Game Mode and Benchmark Game Mode while ZeroX Boost remains foreground
        val started = viewModel.startGamingSessionNoHud(
            context = app,
            selectedProfile = null,
            selectedGameTitle = "Free Fire MAX",
            profileType = ProfileType.SMOOTHNESS_FOCUS,
            allowWithoutGameLaunch = true
        )
        assertTrue(started)
        assertTrue(viewModel.isNoHudSessionActive.value)
        viewModel.startBenchmarkSession(app, "Game Mode", "Free Fire MAX")
        assertTrue(viewModel.isBenchmarking.value)
        composeTestRule.waitForIdle()

        assertTrue(
            MainActivity.isAdSdkStartupEligible(
                isOnboardingCompleted = true,
                showSplash = false,
                isGamingSessionActive = true,
                isOverlayHudRunning = false,
                isNoHudSessionActive = true,
                isAppInForeground = true
            )
        )
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
        assertEquals(View.VISIBLE, manager.bannerAdViews.single().visibility)

        viewModel.stopBenchmarkSession(app)
        viewModel.stopAutopilotSession(app)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
    }

    // 7. Gaming Slider ON -> in-app ads remain eligible inside ZeroX Boost; overlay draws zero ads
    @Test
    fun scenario07_gamingSliderOnKeepsInAppAdsEligibleAndOverlayDrawsZeroAds() {
        OnboardingPreferences.setCompleted(app, true)
        val manager = FakeRegressionAdManager()
        val overlayController = startStandbySidebarService()
        val overlayService = overlayController.get()

        try {
            composeTestRule.setContent {
                val isServiceRunning by GamingOverlayService.isServiceRunning.collectAsState()
                val isSidebarExpanded by GamingOverlayService.isSidebarExpanded.collectAsState()
                val isSessionOwned by GamingOverlayService.isSessionOwnedOverlay.collectAsState()
                val systemOverlaySuppressing = MainActivity.isSystemOverlaySuppressingAds(
                    isServiceRunning = isServiceRunning,
                    isSidebarExpanded = isSidebarExpanded,
                    isSessionOwnedOverlay = isSessionOwned,
                    isAppInForeground = manager.adState.value.isAppInForeground
                )
                GameBoostTheme {
                    CompositionLocalProvider(LocalAdOverlaySuppressed provides systemOverlaySuppressing) {
                        DashboardScreen(
                            stats = DeviceStats(),
                            networkStats = NetworkStats(),
                            bottleneckAnalysis = null,
                            autopilotState = AutopilotState(isSessionActive = false),
                            adManager = manager,
                            onRunScanClick = {},
                            onOpenChecklistClick = {}
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()

            // Expand Gaming Slider while ZeroX Boost is foreground -> Home banner stays visible
            composeTestRule.runOnUiThread { overlayService.expandSidebarForTesting() }
            composeTestRule.waitForIdle()
            assertTrue(GamingOverlayService.isSidebarExpanded.value)
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
            assertEquals(View.VISIBLE, manager.bannerAdViews.single().visibility)

            // Floating overlay location itself must never allow ads
            assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.FLOATING_OVERLAY)))

            // Collapse Gaming Slider back to handle -> banner remains visible smoothly
            composeTestRule.runOnUiThread { overlayService.collapseSidebarForTesting() }
            composeTestRule.waitForIdle()
            assertFalse(GamingOverlayService.isSidebarExpanded.value)
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            assertEquals(1, manager.bannerRequestCount)
        } finally {
            overlayController.destroy()
        }
    }

    // 8. Game Mode and Gaming Slider BOTH ON + changing settings -> ads remain eligible in foreground
    @Test
    fun scenario08_gameModeAndGamingSliderBothOnKeepAdsEligibleAcrossSettingChanges() {
        OnboardingPreferences.setCompleted(app, true)
        val viewModel = GameBoostViewModel(app)
        val manager = FakeRegressionAdManager()
        val overlayController = startStandbySidebarService()
        val overlayService = overlayController.get()

        try {
            composeTestRule.setContent {
                val autopilot by viewModel.autopilotState.collectAsState()
                val isBenchmarking by viewModel.isBenchmarking.collectAsState()
                GameBoostTheme {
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
            composeTestRule.waitForIdle()
            composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
            composeTestRule.waitForIdle()

            // Turn BOTH Game Mode ON and Gaming Slider ON simultaneously
            assertTrue(
                viewModel.startGamingSessionNoHud(
                    context = app,
                    selectedProfile = null,
                    selectedGameTitle = "BGMI",
                    profileType = ProfileType.BALANCED,
                    allowWithoutGameLaunch = true
                )
            )
            composeTestRule.runOnUiThread { overlayService.expandSidebarForTesting() }
            composeTestRule.waitForIdle()

            // Change Smart Mode, overlay preferences, and gaming preparation while both are ON
            viewModel.setAutopilotProfile(ProfileType.SMOOTHNESS_FOCUS)
            viewModel.updateOverlayConfig(app) { it.copy(panelOpacity = 0.85f, defaultCompactMode = true) }
            viewModel.updateGamePreparationConfig(app) { it.copy(enableDnd = true, adjustBrightness = true) }
            viewModel.applyGamePreparation(app)
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
            assertEquals(View.VISIBLE, manager.bannerAdViews.single().visibility)

            viewModel.stopBenchmarkSession(app)
        } finally {
            overlayController.destroy()
        }
    }

    // 9a/9b/9c/9d. Opening another app/game, returning to ZeroX Boost, closing overlay, and network recovery
    @Test
    fun scenario09_otherAppGameSuppressesReturnAutoRestoresOverlayCloseSafeAndNetworkRecovers() {
        OnboardingPreferences.setCompleted(app, true)
        val viewModel = GameBoostViewModel(app)
        val manager = FakeRegressionAdManager()
        val overlayController = startStandbySidebarService()
        val overlayService = overlayController.get()

        try {
            val lifecycleOwner = object : androidx.lifecycle.LifecycleOwner {
                val registry = androidx.lifecycle.LifecycleRegistry(this).apply {
                    currentState = androidx.lifecycle.Lifecycle.State.RESUMED
                }
                override val lifecycle: androidx.lifecycle.Lifecycle get() = registry
            }

            composeTestRule.setContent {
                val autopilot by viewModel.autopilotState.collectAsState()
                val isBenchmarking by viewModel.isBenchmarking.collectAsState()
                CompositionLocalProvider(androidx.lifecycle.compose.LocalLifecycleOwner provides lifecycleOwner) {
                    GameBoostTheme {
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
            composeTestRule.waitForIdle()
            composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            val initialAdView = manager.bannerAdViews.single()

            // Turn Game Mode ON & expand Gaming Slider while ZeroX Boost is foreground
            viewModel.startGamingSessionNoHud(
                context = app,
                selectedProfile = null,
                selectedGameTitle = "Free Fire MAX",
                profileType = ProfileType.SMOOTHNESS_FOCUS,
                allowWithoutGameLaunch = true
            )
            composeTestRule.runOnUiThread { overlayService.expandSidebarForTesting() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()

            // 9a. User opens another app / launches an actual game -> ON_PAUSE / ON_STOP
            composeTestRule.runOnUiThread {
                lifecycleOwner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_PAUSE)
                lifecycleOwner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_STOP)
                manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
                GamingOverlayService.setAppForeground(false)
            }
            composeTestRule.waitForIdle()

            // ZeroX Boost draws zero ads over the other app or game; overlay stays active cleanly
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertDoesNotExist()
            assertEquals(View.GONE, initialAdView.visibility)
            assertEquals("APP_NOT_IN_FOREGROUND", manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
            assertTrue(GamingOverlayService.isServiceRunning.value)

            // 9b. User returns to ZeroX Boost -> auto-restores without restart, toggling slider, or reopening Game Mode
            composeTestRule.runOnUiThread {
                GamingOverlayService.setAppForeground(true)
                manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
                lifecycleOwner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_START)
                lifecycleOwner.registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_RESUME)
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            assertEquals(View.VISIBLE, initialAdView.visibility)
            assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
            assertEquals(1, manager.bannerRequestCount)

            // 9c. Closing the Gaming Overlay in foreground keeps ads visible with 0 extra requests
            composeTestRule.runOnUiThread {
                overlayService.collapseSidebarForTesting()
                GamingOverlayService.stopOverlay(app)
                overlayController.destroy()
            }
            composeTestRule.waitForIdle()
            assertFalse(GamingOverlayService.isServiceRunning.value)
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            assertEquals(1, manager.bannerRequestCount)

            // 9d. Temporary network loss hides ad creative cleanly while keeping permitted container in standby, and reconnect recovers automatically
            composeTestRule.runOnUiThread {
                manager.completeBannerFailed(AdRequest.ERROR_CODE_NETWORK_ERROR, "Network lost")
            }
            setNetworkConnected(app, false)
            manager.refreshNetworkStatus(app)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_standby").assertIsDisplayed()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_creative").assertDoesNotExist()

            setNetworkConnected(app, true)
            manager.refreshNetworkStatus(app)
            composeTestRule.waitForIdle()
            assertEquals(2, manager.bannerRequestCount)
            composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot_creative").assertIsDisplayed()

            viewModel.stopBenchmarkSession(app)
        } finally {
            overlayController.destroy()
        }
    }

    // 10. Complete setup, turn Game Mode & Slider ON, and navigate between tabs -> ads remain eligible
    @Test
    fun scenario10_completeSetupAndNavigateBetweenTabsKeepsAdsEligible() {
        OnboardingPreferences.setCompleted(app, true)
        GamePreparationManager.setIntroCompleted(app, true)
        val viewModel = GameBoostViewModel(app)
        val manager = FakeRegressionAdManager()
        val overlayController = startStandbySidebarService()
        val overlayService = overlayController.get()
        val activeTab = mutableIntStateOf(0)

        try {
            viewModel.setAutopilotProfile(ProfileType.SMOOTHNESS_FOCUS)
            viewModel.applyGamePreparation(app)
            viewModel.startGamingSessionNoHud(
                context = app,
                selectedProfile = null,
                selectedGameTitle = "Free Fire MAX",
                profileType = ProfileType.SMOOTHNESS_FOCUS,
                allowWithoutGameLaunch = true
            )

            composeTestRule.setContent {
                val autopilot by viewModel.autopilotState.collectAsState()
                val isBenchmarking by viewModel.isBenchmarking.collectAsState()
                val isOverlayRunning by GamingOverlayService.isServiceRunning.collectAsState()
                val isSidebarExpanded by GamingOverlayService.isSidebarExpanded.collectAsState()
                val isSessionOwned by GamingOverlayService.isSessionOwnedOverlay.collectAsState()
                val suppressed = MainActivity.isSystemOverlaySuppressingAds(
                    isServiceRunning = isOverlayRunning,
                    isSidebarExpanded = isSidebarExpanded,
                    isSessionOwnedOverlay = isSessionOwned,
                    isAppInForeground = manager.adState.value.isAppInForeground
                )
                GameBoostTheme {
                    CompositionLocalProvider(LocalAdOverlaySuppressed provides suppressed) {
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
                            2 -> ToolsHubScreen(
                                isGamingSessionActive = isBenchmarking,
                                isAutopilotActive = autopilot.isSessionActive,
                                adManager = manager,
                                onNavigateToScan = {},
                                onNavigateToNetwork = {},
                                onNavigateToAim = {},
                                onNavigateToLab = {},
                                onNavigateToDeviceControl = {}
                            )
                            else -> ReportsScreen(
                                stats = DeviceStats(),
                                isBenchmarking = isBenchmarking,
                                benchmarkSeconds = 0,
                                benchmarkSessions = emptyList(),
                                isAutopilotActive = autopilot.isSessionActive,
                                adManager = manager,
                                onStartBenchmark = { _, _, _, _, _ -> },
                                onStopBenchmark = { _, _ -> }
                            )
                        }
                    }
                }
            }
            composeTestRule.runOnUiThread { overlayService.expandSidebarForTesting() }

            // Tab 0: Home
            composeTestRule.waitForIdle()
            composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()

            // Tab 1: Games
            activeTab.intValue = 1
            composeTestRule.waitForIdle()
            composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("game_space_ad_banner_slot").assertIsDisplayed()

            // Tab 2: Tools
            activeTab.intValue = 2
            composeTestRule.waitForIdle()
            composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("tools_hub_ad_banner_slot").assertIsDisplayed()

            // Tab 3: Reports (Banner + Native)
            activeTab.intValue = 3
            composeTestRule.waitForIdle()
            composeTestRule.runOnUiThread {
                manager.completeBannerLoaded()
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("reports_ad_banner_slot").assertIsDisplayed()

            // Scroll LazyColumn to index 8 where the in-feed Native Sponsored Card lives
            composeTestRule.onNodeWithTag("reports_lazy_column").performScrollToIndex(8)
            composeTestRule.waitForIdle()
            assertTrue(manager.nativeRequestCount >= 1)
            composeTestRule.runOnUiThread {
                manager.completeNativeLoaded(FakeNativeAd())
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("reports_lazy_column").performScrollToIndex(8)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("reports_native_sponsored_card").assertIsDisplayed()

            // Navigate back to Home
            activeTab.intValue = 0
            composeTestRule.waitForIdle()
            composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
        } finally {
            overlayController.destroy()
        }
    }

    // 11. Thermal WARNING while idle -> Home banner remains eligible
    @Test
    fun scenario11_thermalWarningWhileIdleKeepsHomeBannerEligible() {
        val manager = FakeRegressionAdManager()
        val thermalSeverity = mutableStateOf(ProtectionSeverity.WARNING)

        composeTestRule.setContent {
            GameBoostTheme {
                DashboardScreen(
                    stats = DeviceStats(),
                    networkStats = NetworkStats(),
                    bottleneckAnalysis = null,
                    autopilotState = AutopilotState(isSessionActive = false),
                    isBenchmarking = false,
                    isScanning = false,
                    protectionStatus = GamingProtectionStatus(overallSeverity = thermalSeverity.value),
                    adManager = manager,
                    onRunScanClick = {},
                    onOpenChecklistClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)

        // Genuine CRITICAL thermal severity suppresses
        thermalSeverity.value = ProtectionSeverity.CRITICAL
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertDoesNotExist()
        assertEquals(
            "THERMAL_PROTECTION_CRITICAL",
            manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason
        )
    }

    // 12. Genuine NO_FILL -> valid previous banner is preserved where applicable
    @Test
    fun scenario12_genuineNoFillPreservesValidPreviouslyLoadedBanner() {
        val manager = FakeRegressionAdManager()

        composeTestRule.setContent {
            GameBoostTheme {
                DashboardScreen(
                    stats = DeviceStats(),
                    networkStats = NetworkStats(),
                    bottleneckAnalysis = null,
                    autopilotState = AutopilotState(isSessionActive = false),
                    adManager = manager,
                    onRunScanClick = {},
                    onOpenChecklistClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()

        // Passive auto-refresh fails with genuine NO_FILL -> valid previous banner must stay visible
        composeTestRule.runOnUiThread {
            manager.completeBannerFailed(AdRequest.ERROR_CODE_NO_FILL, "Passive no fill")
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
        assertEquals(View.VISIBLE, manager.bannerAdViews.single().visibility)
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.homeBannerStatus)
    }

    private fun startStandbySidebarService(): org.robolectric.android.controller.ServiceController<GamingOverlayService> {
        ShadowSettings.setCanDrawOverlays(true)
        GamingOverlayService.testWindowManagerOverride = noOpWindowManager()
        val controller = Robolectric.buildService(GamingOverlayService::class.java).create()
        controller.startCommand(0, 0)
        return controller
    }
}
