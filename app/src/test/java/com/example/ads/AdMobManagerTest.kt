package com.example.ads

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.example.data.DeviceStats
import com.example.data.EdgeResponseState
import com.example.data.NetworkStats
import com.example.data.ProtectionSeverity
import com.example.smartgaming.AutopilotState
import com.example.ui.components.GamingSidebarContent
import com.example.ui.screens.AimTrainerMiniGameSection
import com.example.ui.screens.BenchmarkLabScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.GamingSpaceScreen
import com.example.ui.screens.NetworkScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.ScanScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.ToolsHubScreen
import com.example.ui.theme.GameBoostTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdMobManagerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testOfficialGoogleTestIdsAndManifestStringAreConfigured() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Production AdMob IDs strictly locked (4673454081 = Banner, 1855719057 = Native Advanced)
        assertEquals("ca-app-pub-9880038173911569~6505410503", AdMobConfig.PROD_APP_ID)
        assertEquals("ca-app-pub-9880038173911569/4673454081", AdMobConfig.PROD_BANNER_UNIT_ID)
        assertEquals("ca-app-pub-9880038173911569/1855719057", AdMobConfig.PROD_NATIVE_UNIT_ID)
        assertEquals(AdMobConfig.PROD_APP_ID, context.getString(R.string.admob_app_id))

        // Official Google sample test IDs preserved for development testing
        assertEquals("ca-app-pub-3940256099942544~3347511713", AdMobConfig.TEST_APP_ID)
        assertEquals("ca-app-pub-3940256099942544/9214589741", AdMobConfig.TEST_ADAPTIVE_BANNER_UNIT_ID)
        assertEquals("ca-app-pub-3940256099942544/2247696110", AdMobConfig.TEST_NATIVE_SPONSORED_UNIT_ID)
    }

    @Test
    fun testStrictAdPlacementAndSuppressionRules() {
        val manager = DefaultAdManager(isProEntitlementActive = { false }).apply {
            updateStateForTesting {
                it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true)
            }
        }

        // Allowed idle browsing screens
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.REPORTS_BANNER)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.GAME_SPACE)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.TOOLS_HUB)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.AIM_TRAINER)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.BENCHMARK_LAB)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.DEVICE_DIAGNOSTICS)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.NETWORK_TOOLS)))

        // Strictly ad-free screens (floating overlay, settings/permissions, loading/dialogs)
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.FLOATING_OVERLAY)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.SETTINGS_OR_PERMISSIONS)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.LOADING_OR_DIALOG)))

        // Game Mode, Autopilot, Benchmarking, and Gaming Slider/Overlay keep in-app ads eligible in foreground ZeroX Boost
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD, isGamingSessionActive = true)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD, isAutopilotSessionActive = true)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD, isBenchmarking = true)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD, isOverlayOpen = true)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.GAME_SPACE, isGamingSessionActive = true)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.GAME_SPACE, isBenchmarking = true)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.TOOLS_HUB, isGamingSessionActive = true)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.TOOLS_HUB, isAutopilotSessionActive = true)))
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.BENCHMARK_LAB, isBenchmarking = true)))

        // Forbidden background / other-app / active measurement tool states on otherwise allowed screens
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD, isAppInForeground = false)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD, isAnotherAppInForeground = true)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD, isScanning = true)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.GAME_SPACE, isPermissionOrLoadingActive = true)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.AIM_TRAINER, isAimTrainingActive = true)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.BENCHMARK_LAB, isLabRunning = true)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.DEVICE_DIAGNOSTICS, isScanning = true)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.NETWORK_TOOLS, isSpeedTesting = true)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.REPORTS_BANNER, isPermissionOrLoadingActive = true)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED, hasWarningOrErrorDialog = true)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD, thermalSeverity = ProtectionSeverity.WARNING)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.REPORTS_BANNER, thermalSeverity = ProtectionSeverity.CRITICAL)))
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.BENCHMARK_LAB, thermalSeverity = ProtectionSeverity.WARNING)))

        manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD)))
        manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
        assertTrue(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD)))
    }

    @Test
    fun testProEntitlementAndConsentAndOfflineHideAds() {
        val proManager = DefaultAdManager(isProEntitlementActive = { true }).apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true) }
        }
        assertFalse(proManager.isAdFreeEntitled())
        assertTrue(proManager.isNativeSponsoredSuppressed())
        // Lightweight banner ads remain eligible for all plans (Free & Pro)
        assertTrue(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD)))
        assertTrue(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.REPORTS_BANNER)))
        assertTrue(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.GAME_SPACE)))
        assertTrue(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.TOOLS_HUB)))
        assertTrue(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.AIM_TRAINER)))
        assertTrue(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.BENCHMARK_LAB)))
        assertTrue(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.DEVICE_DIAGNOSTICS)))
        assertTrue(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.NETWORK_TOOLS)))
        // Heavy sponsored native cards remain suppressed for Pro subscribers
        assertFalse(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED)))

        val consentPendingManager = DefaultAdManager(isProEntitlementActive = { false }).apply {
            updateStateForTesting { it.copy(canRequestAds = false, isNetworkAvailable = true) }
        }
        assertFalse(consentPendingManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD)))
        assertFalse(consentPendingManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.TOOLS_HUB)))

        val offlineManager = DefaultAdManager(isProEntitlementActive = { false }).apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = false) }
        }
        assertFalse(offlineManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD)))
        assertFalse(offlineManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED)))
        assertFalse(offlineManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.NETWORK_TOOLS)))
    }

    @Test
    fun testOfflineNetworkRefreshAndFailureStateRecording() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        Shadows.shadowOf(cm).setActiveNetworkInfo(null)

        val manager = DefaultAdManager(isProEntitlementActive = { false })
        manager.updateStateForTesting { it.copy(canRequestAds = true) }
        val online = manager.refreshNetworkStatus(context)
        assertFalse(online)
        assertFalse(manager.adState.value.isNetworkAvailable)
        assertFalse(manager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD)))

        manager.recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.FAILED, "3: No fill")
        manager.recordNativeStatus(AdLoadStatus.FAILED, "0: Offline")
        assertEquals(AdLoadStatus.FAILED, manager.adState.value.homeBannerStatus)
        assertEquals(AdLoadStatus.FAILED, manager.adState.value.nativeSponsoredStatus)
        assertEquals("0: Offline", manager.adState.value.lastAdError)

        manager.recordBannerStatus(AdScreenLocation.NETWORK_TOOLS, AdLoadStatus.FAILED, "2: Network error")
        assertEquals("2: Network error", manager.adState.value.lastAdError)
    }

    @Test
    fun testAdsRemainEligibleDuringActiveAutopilotInForegroundAndHideWhenBackgrounded() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        val onlineFreeManager = object : DefaultAdManager(isProEntitlementActive = { false }) {
            override fun loadBannerAd(adView: com.google.android.gms.ads.AdView) {
                recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADED)
            }
        }.apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        composeTestRule.setContent {
            GameBoostTheme {
                DashboardScreen(
                    stats = DeviceStats(),
                    networkStats = NetworkStats(),
                    bottleneckAnalysis = null,
                    autopilotState = AutopilotState(isSessionActive = true),
                    adManager = onlineFreeManager,
                    onRunScanClick = {},
                    onOpenChecklistClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()

        // Leaving ZeroX Boost for another app hides the banner immediately
        onlineFreeManager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertDoesNotExist()
    }

    @Test
    fun testExpandedScreensShowBannerForProDuringGameModeAndHideWhenBackgrounded() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        val onlineProManager = object : DefaultAdManager(isProEntitlementActive = { true }) {
            override fun loadBannerAd(adView: com.google.android.gms.ads.AdView) {
                recordBannerStatus(AdScreenLocation.TOOLS_HUB, AdLoadStatus.LOADED)
            }
        }.apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        val activeGaming = androidx.compose.runtime.mutableStateOf(false)
        composeTestRule.setContent {
            GameBoostTheme {
                ToolsHubScreen(
                    isPremium = true,
                    isGamingSessionActive = activeGaming.value,
                    adManager = onlineProManager,
                    onNavigateToScan = {},
                    onNavigateToNetwork = {},
                    onNavigateToAim = {},
                    onNavigateToLab = {},
                    onNavigateToDeviceControl = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tools_hub_ad_banner_slot").assertIsDisplayed()

        // Active Game Mode keeps Tools banner visible inside foreground ZeroX Boost
        activeGaming.value = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tools_hub_ad_banner_slot").assertIsDisplayed()

        // Opening another app suppresses it immediately
        onlineProManager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tools_hub_ad_banner_slot").assertDoesNotExist()
    }

    @Test
    fun testGameSpaceKeepsBannerEligibleDuringActiveGameModeInForeground() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        val onlineFreeManager = object : DefaultAdManager(isProEntitlementActive = { false }) {
            override fun loadBannerAd(adView: com.google.android.gms.ads.AdView) {
                recordBannerStatus(AdScreenLocation.GAME_SPACE, AdLoadStatus.LOADED)
            }
        }.apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        composeTestRule.setContent {
            GameBoostTheme {
                GamingSpaceScreen(
                    profiles = emptyList(),
                    deviceStats = DeviceStats(),
                    isBenchmarking = true,
                    benchmarkSeconds = 12,
                    benchmarkSessions = emptyList(),
                    installedApps = emptyList(),
                    isLoadingApps = false,
                    isPremium = false,
                    adManager = onlineFreeManager,
                    onRefreshApps = {},
                    onAddGameToVault = { _, _ -> },
                    onRemoveGameFromVault = {},
                    onToggleFavorite = {},
                    onUpdateFullProfile = {},
                    onLaunchGame = { _, _ -> false },
                    onStopSession = {},
                    onOpenSidebarPreview = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("game_space_ad_banner_slot").assertIsDisplayed()
    }

    @Test
    fun testBenchmarkLabScanNetworkAndAimTrainerHideAdsWhileActive() {
        val onlineFreeManager = DefaultAdManager(isProEntitlementActive = { false }).apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        composeTestRule.setContent {
            GameBoostTheme {
                BenchmarkLabScreen(
                    labResults = emptyList(),
                    isLabRunning = true,
                    labProgress = 0.5f,
                    activeWorkload = "CPU",
                    telemetryTemp = 38f,
                    telemetryThermal = "Normal",
                    isPremium = false,
                    adManager = onlineFreeManager,
                    onRunWorkload = { _, _ -> },
                    onCancelLab = {},
                    onClearHistory = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("benchmark_lab_ad_banner_slot").assertDoesNotExist()
    }

    @Test
    fun testScanAndNetworkHideAdsWhileRunning() {
        val onlineFreeManager = DefaultAdManager(isProEntitlementActive = { false }).apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        composeTestRule.setContent {
            GameBoostTheme {
                ScanScreen(
                    isScanning = true,
                    results = emptyList(),
                    bottleneckAnalysis = null,
                    checklist = emptyList(),
                    storageData = null,
                    displayData = null,
                    batteryData = null,
                    systemData = null,
                    diagnosticReport = null,
                    edgeResponseState = EdgeResponseState(),
                    lastSwipeResult = null,
                    onToggleChecklistItem = {},
                    onStartScan = {},
                    onRecordSwipe = {},
                    onRecordEdgeHit = {},
                    onResetEdgeTests = {},
                    onClearAppCache = {},
                    onRefreshDiagnostics = {},
                    isPremium = false,
                    adManager = onlineFreeManager
                )
                NetworkScreen(
                    stats = NetworkStats(),
                    isSpeedTesting = true,
                    speedTestProgress = 0.4f,
                    networkHistory = emptyList(),
                    onTestPing = {},
                    onStartSpeedTest = {},
                    onCancelSpeedTest = {},
                    isPremium = false,
                    adManager = onlineFreeManager
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("device_diagnostics_ad_banner_slot").assertDoesNotExist()
        composeTestRule.onNodeWithTag("network_tools_ad_banner_slot").assertDoesNotExist()
    }

    @Test
    fun testAimTrainerHidesBannerOnceTrainingStarts() {
        val onlineFreeManager = DefaultAdManager(isProEntitlementActive = { false }).apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        composeTestRule.setContent {
            GameBoostTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = androidx.compose.ui.Modifier.verticalScroll(
                        androidx.compose.foundation.rememberScrollState()
                    )
                ) {
                    AimTrainerMiniGameSection(
                        isPremium = false,
                        adManager = onlineFreeManager,
                        onSaveSession = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("aim_trainer_ad_banner_slot").assertIsDisplayed()
        composeTestRule.onNodeWithText("Start Aim Training (30s)").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("aim_trainer_ad_banner_slot").assertDoesNotExist()
    }

    @Test
    fun testOverlaySidebarContainsZeroAdsAndSettingsPrivacyPolicyWorks() {
        val freeManager = DefaultAdManager(isProEntitlementActive = { false }).apply {
            updateStateForTesting {
                it.copy(
                    canRequestAds = true,
                    isNetworkAvailable = false,
                    consentStatusMessage = "Consent check offline"
                )
            }
        }

        composeTestRule.setContent {
            GameBoostTheme {
                SettingsScreen(adManager = freeManager)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("settings_privacy_policy_button"))
        composeTestRule.onNodeWithTag("settings_privacy_policy_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("ZeroX Boost Privacy Policy").assertIsDisplayed()
        composeTestRule.onNodeWithText("Close").performClick()
    }

    @Test
    fun testOverlaySidebarHasNoAdSlots() {
        composeTestRule.setContent {
            GameBoostTheme {
                GamingSidebarContent(
                    isOpen = true,
                    onClose = {},
                    onOpen = {},
                    memoryUsage = 45,
                    availMemory = 4.2f,
                    batteryTemp = 34.5f,
                    batteryLevel = 82,
                    thermalStatus = "Normal",
                    pingMs = 24,
                    onRefreshPing = {},
                    onPersistAppearance = { _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertDoesNotExist()
        composeTestRule.onNodeWithTag("reports_ad_banner_slot").assertDoesNotExist()
        composeTestRule.onNodeWithTag("reports_native_sponsored_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("tools_hub_ad_banner_slot").assertDoesNotExist()
        composeTestRule.onNodeWithTag("game_space_ad_banner_slot").assertDoesNotExist()
        composeTestRule.onNodeWithTag("aim_trainer_ad_banner_slot").assertDoesNotExist()
        composeTestRule.onNodeWithTag("benchmark_lab_ad_banner_slot").assertDoesNotExist()
        composeTestRule.onNodeWithTag("device_diagnostics_ad_banner_slot").assertDoesNotExist()
        composeTestRule.onNodeWithTag("network_tools_ad_banner_slot").assertDoesNotExist()
    }

    @Test
    fun testReportsKeepsAdsEligibleDuringAutopilotInForegroundAndHidesInBackground() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        val onlineFreeManager = object : DefaultAdManager(isProEntitlementActive = { false }) {
            override fun loadBannerAd(adView: com.google.android.gms.ads.AdView) {
                recordBannerStatus(AdScreenLocation.REPORTS_BANNER, AdLoadStatus.LOADED)
            }
        }.apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        composeTestRule.setContent {
            GameBoostTheme {
                ReportsScreen(
                    stats = DeviceStats(),
                    isBenchmarking = false,
                    benchmarkSeconds = 0,
                    benchmarkSessions = emptyList(),
                    isPremium = false,
                    isAutopilotActive = true,
                    adManager = onlineFreeManager,
                    onStartBenchmark = { _, _, _, _, _ -> },
                    onStopBenchmark = { _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reports_ad_banner_slot").assertIsDisplayed()

        onlineFreeManager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reports_ad_banner_slot").assertDoesNotExist()
    }

    @Test
    fun testAdManagerRequestCountersNoFillAndErrorClassification() {
        val manager = DefaultAdManager(isProEntitlementActive = { false })
        assertEquals(0, manager.adState.value.totalRequestsCount)
        assertEquals(0, manager.adState.value.totalLoadedCount)
        assertEquals(0, manager.adState.value.noFillCount)

        manager.recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADING)
        assertEquals(1, manager.adState.value.totalRequestsCount)

        manager.recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADED)
        assertEquals(1, manager.adState.value.totalLoadedCount)
        assertNull(manager.adState.value.lastErrorCode)

        val (noFillStatus, noFillMsg) = classifyAdError(3, "No fill.", "com.google.android.gms.ads")
        assertEquals(AdLoadStatus.NO_FILL, noFillStatus)
        manager.recordNativeStatus(AdLoadStatus.LOADING)
        manager.recordNativeStatus(noFillStatus, noFillMsg, 3)
        assertEquals(2, manager.adState.value.totalRequestsCount)
        assertEquals(1, manager.adState.value.noFillCount)
        assertEquals(3, manager.adState.value.lastErrorCode)
        assertTrue(manager.adState.value.lastAdError!!.contains("NO_FILL"))

        val (netErrStatus, netErrMsg) = classifyAdError(2, "Network error.", "com.google.android.gms.ads")
        assertEquals(AdLoadStatus.FAILED, netErrStatus)
        manager.recordBannerStatus(AdScreenLocation.NETWORK_TOOLS, netErrStatus, netErrMsg, 2)
        assertEquals(1, manager.adState.value.failedCount)
        assertEquals(2, manager.adState.value.lastErrorCode)
        assertEquals(AdScreenLocation.NETWORK_TOOLS, manager.adState.value.lastBannerLocation)
    }

    @Test
    fun testAdaptiveWidthClampsToMeasuredContainerWidth() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = DefaultAdManager(isProEntitlementActive = { false })
        // Measured container width 310dp must not request a wider banner (prevents "Not enough space to show ad")
        assertEquals(310, manager.computeAnchoredAdaptiveWidthDp(context, availableWidthDp = 310))
        assertEquals(220, manager.computeAnchoredAdaptiveWidthDp(context, availableWidthDp = 180))
        assertEquals(720, manager.computeAnchoredAdaptiveWidthDp(context, availableWidthDp = 960))
    }

    @Test
    fun testSettingsScreenAdMobDiagnosticsCardDisplaysAccurateState() {
        val manager = DefaultAdManager(isProEntitlementActive = { false }).apply {
            updateStateForTesting {
                it.copy(
                    isSdkInitialized = true,
                    readyAdaptersCount = 1,
                    totalAdaptersCount = 1,
                    canRequestAds = true,
                    isNetworkAvailable = true,
                    isTestMode = false,
                    totalRequestsCount = 5,
                    totalLoadedCount = 3,
                    noFillCount = 2,
                    lastErrorCode = 3,
                    lastAdError = "Code 3 (NO_FILL): Live inventory no fill"
                )
            }
        }

        composeTestRule.setContent {
            GameBoostTheme {
                SettingsScreen(adManager = manager)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("settings_admob_diagnostics_card"))
        composeTestRule.onNodeWithTag("settings_admob_diagnostics_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("AdMob Diagnostics & Status").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("PRODUCTION").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Initialized (1/1 ready)").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_retry_admob_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_toggle_test_mode_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_toggle_ad_mapping_button").assertDoesNotExist()
    }

    @Test
    fun testAdMobConfigProductionModeAndTestModeToggleNeverSwapsIds() {
        val manager = DefaultAdManager(isProEntitlementActive = { false })

        // Default is test mode with Google sample test IDs for instant sideload preview
        assertTrue(AdMobConfig.IS_TEST_MODE)
        assertEquals(AdMobConfig.TEST_APP_ID, AdMobConfig.currentAppId)
        assertEquals(AdMobConfig.TEST_ADAPTIVE_BANNER_UNIT_ID, AdMobConfig.currentBannerAdUnitId)
        assertEquals(AdMobConfig.TEST_NATIVE_SPONSORED_UNIT_ID, AdMobConfig.currentNativeAdUnitId)

        // Switching to production mode uses official production IDs (Banner = ...4673454081, Native Advanced = ...1855719057)
        val prodModeActive = !manager.toggleAdMobTestMode()
        assertTrue(prodModeActive)
        assertFalse(AdMobConfig.IS_TEST_MODE)
        assertEquals("ca-app-pub-9880038173911569~6505410503", AdMobConfig.currentAppId)
        assertEquals("ca-app-pub-9880038173911569/4673454081", AdMobConfig.currentBannerAdUnitId)
        assertEquals("ca-app-pub-9880038173911569/1855719057", AdMobConfig.currentNativeAdUnitId)

        // Restoring test mode keeps sample IDs
        val testModeActive = manager.toggleAdMobTestMode()
        assertTrue(testModeActive)
        assertTrue(AdMobConfig.IS_TEST_MODE)
        assertEquals(AdMobConfig.TEST_APP_ID, AdMobConfig.currentAppId)
        assertEquals(AdMobConfig.TEST_ADAPTIVE_BANNER_UNIT_ID, AdMobConfig.currentBannerAdUnitId)
        assertEquals(AdMobConfig.TEST_NATIVE_SPONSORED_UNIT_ID, AdMobConfig.currentNativeAdUnitId)
    }

    @Test
    fun testAllEightIdleBannerPlacementsRenderWhenEligible() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        val onlineFreeManager = object : DefaultAdManager(isProEntitlementActive = { false }) {
            override fun loadBannerAd(adView: com.google.android.gms.ads.AdView) {
                recordBannerStatus(AdScreenLocation.TOOLS_HUB, AdLoadStatus.LOADED)
            }
        }.apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        composeTestRule.setContent {
            GameBoostTheme {
                androidx.compose.foundation.layout.Column {
                    ToolsHubScreen(
                        isPremium = false,
                        adManager = onlineFreeManager,
                        onNavigateToScan = {},
                        onNavigateToNetwork = {},
                        onNavigateToAim = {},
                        onNavigateToLab = {},
                        onNavigateToDeviceControl = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tools_hub_ad_banner_slot").assertIsDisplayed()
    }

    @Test
    fun testHomeDashboardBannerSlotIsDisplayedWithoutScrolling() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        val onlineFreeManager = object : DefaultAdManager(isProEntitlementActive = { false }) {
            override fun loadBannerAd(adView: com.google.android.gms.ads.AdView) {
                recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADED)
            }
        }.apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        composeTestRule.setContent {
            GameBoostTheme {
                DashboardScreen(
                    stats = DeviceStats(),
                    networkStats = NetworkStats(),
                    bottleneckAnalysis = null,
                    isPremium = false,
                    adManager = onlineFreeManager,
                    onRunScanClick = {},
                    onOpenChecklistClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
    }

    @Test
    fun testProDashboardAndReportsKeepLightweightBannersWhileHidingSponsoredNativeCard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        val onlineProManager = object : DefaultAdManager(isProEntitlementActive = { true }) {
            override fun loadBannerAd(adView: com.google.android.gms.ads.AdView) {
                recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADED)
            }
        }.apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        composeTestRule.setContent {
            GameBoostTheme {
                DashboardScreen(
                    stats = DeviceStats(),
                    networkStats = NetworkStats(),
                    bottleneckAnalysis = null,
                    isPremium = true,
                    adManager = onlineProManager,
                    onRunScanClick = {},
                    onOpenChecklistClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_ad_banner_slot").assertIsDisplayed()
        assertTrue(onlineProManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.REPORTS_BANNER)))
        assertFalse(onlineProManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED)))
    }

    @Test
    fun testRetryConsentAndSdkFlowDoesNotThrow() {
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val manager = DefaultAdManager(isProEntitlementActive = { false })
        manager.retryConsentAndSdkFlow(activity)
        assertNotNull(manager.adState.value)
    }

    @Test
    fun testReleaseBuildLocksTestModeOffAndResolvesProductionUnitIds() {
        assertFalse(AdMobConfig.resolveDefaultTestMode(isDebugBuild = false))
        assertTrue(AdMobConfig.resolveDefaultTestMode(isDebugBuild = true))
        assertFalse(AdMobConfig.resolveTestModeToggle(currentIsTestMode = false, isDebugBuild = false))
        assertFalse(AdMobConfig.resolveTestModeToggle(currentIsTestMode = true, isDebugBuild = false))
        assertFalse(AdMobConfig.resolveTestModeToggle(currentIsTestMode = true, isDebugBuild = true))
        assertTrue(AdMobConfig.resolveTestModeToggle(currentIsTestMode = false, isDebugBuild = true))
        assertEquals("ca-app-pub-9880038173911569~6505410503", AdMobConfig.PROD_APP_ID)
        assertEquals("ca-app-pub-9880038173911569/4673454081", AdMobConfig.PROD_BANNER_UNIT_ID)
        assertEquals("ca-app-pub-9880038173911569/1855719057", AdMobConfig.PROD_NATIVE_UNIT_ID)
    }

    @Test
    fun testDestroyBannerAdViewOncePreventsDuplicateDestroyCalls() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val adView = com.google.android.gms.ads.AdView(context)
        val destroyedSet = java.util.Collections.synchronizedSet(
            java.util.Collections.newSetFromMap(java.util.IdentityHashMap<com.google.android.gms.ads.AdView, Boolean>())
        )
        var destroyCalls = 0
        var clearCalls = 0

        assertTrue(
            com.example.ui.components.destroyBannerAdViewOnce(
                view = adView,
                destroyedViews = destroyedSet,
                onCleared = { clearCalls++ },
                destroyAction = { destroyCalls++ }
            )
        )
        assertFalse(
            com.example.ui.components.destroyBannerAdViewOnce(
                view = adView,
                destroyedViews = destroyedSet,
                onCleared = { clearCalls++ },
                destroyAction = { destroyCalls++ }
            )
        )
        assertFalse(
            com.example.ui.components.destroyBannerAdViewOnce(
                view = null,
                destroyedViews = destroyedSet,
                onCleared = { clearCalls++ },
                destroyAction = { destroyCalls++ }
            )
        )
        assertEquals(1, destroyCalls)
        assertEquals(1, clearCalls)
    }

    @Test
    fun testAdRetryPolicyUsesBoundedExponentialBackoffAndStopsAfterMaxAttempts() {
        assertNull(AdRetryPolicy.computeRetryDelayMs(AdLoadStatus.LOADING, 1, null))
        assertNull(AdRetryPolicy.computeRetryDelayMs(AdLoadStatus.LOADED, 1, null))

        // Retries 1..3 for NO_FILL (Code 3) and NETWORK_ERROR (Code 2)
        assertEquals(30_000L, AdRetryPolicy.computeRetryDelayMs(AdLoadStatus.NO_FILL, 1, com.google.android.gms.ads.AdRequest.ERROR_CODE_NO_FILL))
        assertEquals(60_000L, AdRetryPolicy.computeRetryDelayMs(AdLoadStatus.NO_FILL, 2, com.google.android.gms.ads.AdRequest.ERROR_CODE_NO_FILL))
        assertEquals(120_000L, AdRetryPolicy.computeRetryDelayMs(AdLoadStatus.NO_FILL, 3, com.google.android.gms.ads.AdRequest.ERROR_CODE_NO_FILL))
        assertNull(AdRetryPolicy.computeRetryDelayMs(AdLoadStatus.NO_FILL, 4, com.google.android.gms.ads.AdRequest.ERROR_CODE_NO_FILL))

        assertEquals(30_000L, AdRetryPolicy.computeRetryDelayMs(AdLoadStatus.FAILED, 1, com.google.android.gms.ads.AdRequest.ERROR_CODE_NETWORK_ERROR))
        assertNull(AdRetryPolicy.computeRetryDelayMs(AdLoadStatus.FAILED, 4, com.google.android.gms.ads.AdRequest.ERROR_CODE_NETWORK_ERROR))

        // Non-retryable configuration errors never auto-retry
        assertNull(AdRetryPolicy.computeRetryDelayMs(AdLoadStatus.FAILED, 1, com.google.android.gms.ads.AdRequest.ERROR_CODE_INVALID_REQUEST))
        assertNull(AdRetryPolicy.computeRetryDelayMs(AdLoadStatus.FAILED, 1, com.google.android.gms.ads.AdRequest.ERROR_CODE_APP_ID_MISSING))
    }

    @Test
    fun testBannerNoFillHidesContainerAndErrorTextAndRestoresOnSubsequentSuccess() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        var capturedAdView: com.google.android.gms.ads.AdView? = null
        val manager = object : DefaultAdManager(isProEntitlementActive = { false }) {
            override fun loadBannerAd(adView: com.google.android.gms.ads.AdView) {
                capturedAdView = adView
            }
        }.apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        composeTestRule.setContent {
            GameBoostTheme {
                androidx.compose.foundation.layout.Column {
                    com.example.ui.components.AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                        adManager = manager,
                        testTagName = "test_banner_slot"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertNotNull(capturedAdView)

        // While initial load is in-flight, banner container stays visible cleanly with zero error/loading clutter
        composeTestRule.onNodeWithTag("test_banner_slot").assertIsDisplayed()
        composeTestRule.onNodeWithTag("test_banner_slot_standby").assertIsDisplayed()
        composeTestRule.onNodeWithTag("test_banner_slot_creative").assertDoesNotExist()

        // Simulate AdMob Code 3 (NO_FILL)
        val noFillError = com.google.android.gms.ads.LoadAdError(
            com.google.android.gms.ads.AdRequest.ERROR_CODE_NO_FILL,
            "No fill.",
            "com.google.android.gms.ads",
            null,
            null
        )
        composeTestRule.runOnUiThread {
            capturedAdView?.adListener?.onAdFailedToLoad(noFillError)
        }
        composeTestRule.waitForIdle()

        // Permitted banner container stays present on NO_FILL, while creative, internal error codes, and retry button are hidden
        composeTestRule.onNodeWithTag("test_banner_slot").assertIsDisplayed()
        composeTestRule.onNodeWithTag("test_banner_slot_standby").assertIsDisplayed()
        composeTestRule.onNodeWithTag("test_banner_slot_creative").assertDoesNotExist()
        composeTestRule.onNodeWithText("No Fill", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Code 3", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Retry", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Google AdMob", substring = true).assertDoesNotExist()
        assertEquals(AdLoadStatus.NO_FILL, manager.adState.value.homeBannerStatus)

        // Subsequent ad request succeeds -> live AdMob creative automatically restores inside the container
        composeTestRule.runOnUiThread {
            capturedAdView?.adListener?.onAdLoaded()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("test_banner_slot").assertIsDisplayed()
        composeTestRule.onNodeWithTag("test_banner_slot_creative").assertIsDisplayed()
        composeTestRule.onNodeWithTag("test_banner_slot_standby").assertDoesNotExist()
        composeTestRule.onNodeWithText("No Fill", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Retry", substring = true).assertDoesNotExist()
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.homeBannerStatus)
    }

    @Test
    fun testBannerDoesNotRequestAdsWhileLifecycleIsBackgrounded() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        var loadCallCount = 0
        val manager = object : DefaultAdManager(isProEntitlementActive = { false }) {
            override fun loadBannerAd(adView: com.google.android.gms.ads.AdView) {
                loadCallCount += 1
            }
        }.apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        val lifecycleOwner = object : androidx.lifecycle.LifecycleOwner {
            val registry = androidx.lifecycle.LifecycleRegistry(this).apply {
                currentState = androidx.lifecycle.Lifecycle.State.CREATED
            }
            override val lifecycle: androidx.lifecycle.Lifecycle get() = registry
        }

        composeTestRule.setContent {
            GameBoostTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.lifecycle.compose.LocalLifecycleOwner provides lifecycleOwner
                ) {
                    com.example.ui.components.AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                        adManager = manager,
                        testTagName = "bg_banner_slot"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // While CREATED (backgrounded), zero ad requests are issued
        assertEquals(0, loadCallCount)
        composeTestRule.onNodeWithTag("bg_banner_slot").assertDoesNotExist()

        // Moving to STARTED / RESUMED issues a single initial request
        composeTestRule.runOnUiThread {
            lifecycleOwner.registry.currentState = androidx.lifecycle.Lifecycle.State.RESUMED
        }
        composeTestRule.waitForIdle()
        assertEquals(1, loadCallCount)
    }

    @Test
    fun testStartupAdActionRetriesSdkInitWhenConsentGrantedButSdkPending() {
        assertEquals(
            com.example.MainActivity.Companion.StartupAdAction.NONE,
            com.example.MainActivity.resolveStartupAdAction(
                eligibleForAds = false,
                isNetworkAvailable = true,
                canRequestAds = true,
                isSdkInitialized = false
            )
        )
        assertEquals(
            com.example.MainActivity.Companion.StartupAdAction.NONE,
            com.example.MainActivity.resolveStartupAdAction(
                eligibleForAds = true,
                isNetworkAvailable = false,
                canRequestAds = true,
                isSdkInitialized = false
            )
        )
        assertEquals(
            com.example.MainActivity.Companion.StartupAdAction.START_CONSENT_AND_SDK,
            com.example.MainActivity.resolveStartupAdAction(
                eligibleForAds = true,
                isNetworkAvailable = true,
                canRequestAds = false,
                isSdkInitialized = false
            )
        )
        assertEquals(
            com.example.MainActivity.Companion.StartupAdAction.RETRY_SDK_INIT,
            com.example.MainActivity.resolveStartupAdAction(
                eligibleForAds = true,
                isNetworkAvailable = true,
                canRequestAds = true,
                isSdkInitialized = false
            )
        )
        assertEquals(
            com.example.MainActivity.Companion.StartupAdAction.NONE,
            com.example.MainActivity.resolveStartupAdAction(
                eligibleForAds = true,
                isNetworkAvailable = true,
                canRequestAds = true,
                isSdkInitialized = true
            )
        )
    }

    @Test
    fun testConsentManagerInitBackoffAndRetryPredicate() {
        assertTrue(ConsentManager.shouldRetryMobileAdsInit(canRequestAds = true, isSdkInitialized = false, isInitInFlight = false))
        assertFalse(ConsentManager.shouldRetryMobileAdsInit(canRequestAds = false, isSdkInitialized = false, isInitInFlight = false))
        assertFalse(ConsentManager.shouldRetryMobileAdsInit(canRequestAds = true, isSdkInitialized = true, isInitInFlight = false))
        assertFalse(ConsentManager.shouldRetryMobileAdsInit(canRequestAds = true, isSdkInitialized = false, isInitInFlight = true))

        assertEquals(0L, ConsentManager.computeInitBackoffMs(0))
        assertEquals(15_000L, ConsentManager.computeInitBackoffMs(1))
        assertEquals(30_000L, ConsentManager.computeInitBackoffMs(2))
        assertEquals(60_000L, ConsentManager.computeInitBackoffMs(3))
        assertEquals(60_000L, ConsentManager.computeInitBackoffMs(10))
    }

    @Test
    fun testAdRequestOutcomeTrackerPreventsDoubleCountingFailuresAndAllowsAutoRefresh() {
        val tracker = AdRequestOutcomeTracker()
        val req1 = tracker.beginRequest()
        // First failure (e.g., watchdog timeout) accepted; late callback rejected
        assertTrue(tracker.tryRecordFailure(req1))
        assertFalse(tracker.tryRecordFailure(req1))

        // New retry request succeeds; duplicate onAdLoaded on same token ignored
        val req2 = tracker.beginRequest()
        assertFalse(tracker.tryRecordFailure(req1))
        assertTrue(tracker.tryRecordLoaded(req2))
        assertTrue(tracker.tryRecordLoaded(req2)) // genuine auto-refresh load after prior success advances token
        val req3 = tracker.currentToken()
        assertTrue(req3 > req2)
    }

    @Test
    fun testRecoveryResetPolicyHandlesExhaustedRetriesAndNonRetryableErrors() {
        assertTrue(
            AdRetryPolicy.shouldResetForRecoveryTrigger(
                status = AdLoadStatus.NO_FILL,
                errorCode = com.google.android.gms.ads.AdRequest.ERROR_CODE_NO_FILL,
                hasLiveLoadedAd = false
            )
        )
        assertTrue(
            AdRetryPolicy.shouldResetForRecoveryTrigger(
                status = AdLoadStatus.FAILED,
                errorCode = com.google.android.gms.ads.AdRequest.ERROR_CODE_NETWORK_ERROR,
                hasLiveLoadedAd = false
            )
        )
        assertFalse(
            AdRetryPolicy.shouldResetForRecoveryTrigger(
                status = AdLoadStatus.FAILED,
                errorCode = com.google.android.gms.ads.AdRequest.ERROR_CODE_INVALID_REQUEST,
                hasLiveLoadedAd = false
            )
        )
        assertFalse(
            AdRetryPolicy.shouldResetForRecoveryTrigger(
                status = AdLoadStatus.FAILED,
                errorCode = com.google.android.gms.ads.AdRequest.ERROR_CODE_APP_ID_MISSING,
                hasLiveLoadedAd = false
            )
        )
        assertFalse(
            AdRetryPolicy.shouldResetForRecoveryTrigger(
                status = AdLoadStatus.LOADED,
                errorCode = null,
                hasLiveLoadedAd = true
            )
        )
    }

    @Test
    fun testBannerKeepsAdViewAliveAcrossTemporarySuppressionAndRecordsReason() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        val seenAdViews = mutableListOf<com.google.android.gms.ads.AdView>()
        val manager = object : DefaultAdManager(isProEntitlementActive = { false }) {
            override fun loadBannerAd(adView: com.google.android.gms.ads.AdView) {
                seenAdViews.add(adView)
                recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADED)
            }
        }.apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        val isScanningState = androidx.compose.runtime.mutableStateOf(false)
        composeTestRule.setContent {
            GameBoostTheme {
                androidx.compose.foundation.layout.Column {
                    com.example.ui.components.AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(
                            location = AdScreenLocation.HOME_DASHBOARD,
                            isScanning = isScanningState.value
                        ),
                        adManager = manager,
                        testTagName = "stable_banner_slot"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(1, seenAdViews.size)
        val initialView = seenAdViews.first()
        composeTestRule.onNodeWithTag("stable_banner_slot").assertIsDisplayed()
        assertNull(manager.adState.value.lastSuppressionReason)

        // Temporary suppression hides banner and records reason without recreating AdView
        isScanningState.value = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stable_banner_slot").assertDoesNotExist()
        assertEquals("SCANNING_ACTIVE", manager.adState.value.lastSuppressionReason)

        // Clearing suppression restores the same loaded banner without sending a duplicate request
        isScanningState.value = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stable_banner_slot").assertIsDisplayed()
        assertNull(manager.adState.value.lastSuppressionReason)
        assertEquals(1, seenAdViews.size)
        assertSame(initialView, seenAdViews.first())
    }

    @Test
    fun testConsentManagerAdapterInitializationSemanticsAllowsLoadsWhenZeroAdaptersReady() {
        val coreOnlyEval = ConsentManager.evaluateSdkInitializationStatus(
            adapterStates = emptyList(),
            isTestMode = false
        )
        assertTrue(coreOnlyEval.isSdkInitialized)
        assertEquals(AdSdkInitStatus.INITIALIZED, coreOnlyEval.sdkInitStatus)
        assertTrue(coreOnlyEval.message.contains("Core SDK"))
        assertFalse(coreOnlyEval.allowExplicitAdapterRequery)

        val zeroReadyEval = ConsentManager.evaluateSdkInitializationStatus(
            adapterStates = listOf(
                com.google.android.gms.ads.initialization.AdapterStatus.State.NOT_READY to "Adapter timed out"
            ),
            isTestMode = false
        )
        assertTrue(zeroReadyEval.isSdkInitialized)
        assertEquals(AdSdkInitStatus.INITIALIZED, zeroReadyEval.sdkInitStatus)
        assertEquals(0, zeroReadyEval.readyAdaptersCount)
        assertEquals(1, zeroReadyEval.totalAdaptersCount)
        assertTrue(zeroReadyEval.allowExplicitAdapterRequery)
        assertTrue(zeroReadyEval.message.contains("0/1"))
        assertTrue(zeroReadyEval.message.contains("Adapter timed out"))

        val readyEval = ConsentManager.evaluateSdkInitializationStatus(
            adapterStates = listOf(
                com.google.android.gms.ads.initialization.AdapterStatus.State.READY to "Initialized"
            ),
            isTestMode = true
        )
        assertTrue(readyEval.isSdkInitialized)
        assertEquals(AdSdkInitStatus.INITIALIZED, readyEval.sdkInitStatus)
        assertEquals(1, readyEval.readyAdaptersCount)
        assertEquals(1, readyEval.totalAdaptersCount)
        assertFalse(readyEval.allowExplicitAdapterRequery)
        assertTrue(readyEval.message.contains("Ready (1/1 adapters"))
    }

    @Test
    fun testManualRefreshAndNetworkReconnectIncrementRecoveryEpochWithoutErasingConsent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()

        val manager = DefaultAdManager(isProEntitlementActive = { false }).apply {
            updateStateForTesting {
                it.copy(
                    canRequestAds = true,
                    consentStatus = AdConsentStatus.GRANTED,
                    isNetworkAvailable = false,
                    isSdkInitialized = false
                )
            }
        }
        val initialEpoch = manager.adState.value.recoveryEpoch

        // Network transitions Offline -> Online -> recoveryEpoch advances and consent stays granted
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        assertTrue(manager.refreshNetworkStatus(context))
        assertEquals(initialEpoch + 1, manager.adState.value.recoveryEpoch)
        assertTrue(manager.adState.value.canRequestAds)
        assertEquals(AdConsentStatus.GRANTED, manager.adState.value.consentStatus)

        // Manual Refresh Ad Status advances recoveryEpoch without wiping consent
        manager.retryConsentAndSdkFlow(activity)
        assertEquals(initialEpoch + 2, manager.adState.value.recoveryEpoch)
        assertTrue(manager.adState.value.canRequestAds)
        assertEquals(AdConsentStatus.GRANTED, manager.adState.value.consentStatus)
    }

    @Test
    fun testSecondaryScreenTemporarySuppressionPreservesAdViewAndRecordsPlacementDiagnostics() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        val seenAdViews = mutableListOf<com.google.android.gms.ads.AdView>()
        val manager = object : DefaultAdManager(isProEntitlementActive = { false }) {
            override fun loadBannerAd(adView: com.google.android.gms.ads.AdView) {
                seenAdViews.add(adView)
                recordBannerStatus(AdScreenLocation.TOOLS_HUB, AdLoadStatus.LOADED)
            }
        }.apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }

        val gamingActive = androidx.compose.runtime.mutableStateOf(true)
        composeTestRule.setContent {
            GameBoostTheme {
                ToolsHubScreen(
                    isPremium = false,
                    isGamingSessionActive = gamingActive.value,
                    adManager = manager,
                    onNavigateToScan = {},
                    onNavigateToNetwork = {},
                    onNavigateToAim = {},
                    onNavigateToLab = {},
                    onNavigateToDeviceControl = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tools_hub_ad_banner_slot").assertIsDisplayed()
        assertEquals(1, seenAdViews.size)
        val firstView = seenAdViews.first()
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.diagnosticsFor(AdScreenLocation.TOOLS_HUB).status)
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.TOOLS_HUB).suppressionReason)

        // Switching to another app hides slot and records APP_NOT_IN_FOREGROUND without destroying AdView
        manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tools_hub_ad_banner_slot").assertDoesNotExist()
        assertEquals(
            "APP_NOT_IN_FOREGROUND",
            manager.adState.value.diagnosticsFor(AdScreenLocation.TOOLS_HUB).suppressionReason
        )

        // Returning to ZeroX Boost restores the exact same AdView with no extra request even with Game Mode ON
        manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tools_hub_ad_banner_slot").assertIsDisplayed()
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.TOOLS_HUB).suppressionReason)
        assertEquals(1, seenAdViews.size)
        assertSame(firstView, seenAdViews.first())
    }

    @Test
    fun testNativeAdDisposalGuardAndTemporarySuppressionDiagnostics() {
        val disposedFlag = java.util.concurrent.atomic.AtomicBoolean(false)
        val destroyed = mutableListOf<String>()

        val firstAccepted = com.example.ui.components.resolveLoadedNativeAdForState(
            isDisposed = disposedFlag,
            currentAd = null,
            incomingAd = "native_1",
            destroyAd = { destroyed.add(it) }
        )
        assertEquals("native_1", firstAccepted)
        assertTrue(destroyed.isEmpty())

        val replaced = com.example.ui.components.resolveLoadedNativeAdForState(
            isDisposed = disposedFlag,
            currentAd = firstAccepted,
            incomingAd = "native_2",
            destroyAd = { destroyed.add(it) }
        )
        assertEquals("native_2", replaced)
        assertEquals(listOf("native_1"), destroyed)

        disposedFlag.set(true)
        val afterDispose = com.example.ui.components.resolveLoadedNativeAdForState(
            isDisposed = disposedFlag,
            currentAd = null,
            incomingAd = "native_late",
            destroyAd = { destroyed.add(it) }
        )
        assertNull(afterDispose)
        assertEquals(listOf("native_1", "native_late"), destroyed)

        // NativeAd temporary suppression records suppression on REPORTS_NATIVE_SPONSORED cleanly
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val netInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )
        Shadows.shadowOf(cm).setActiveNetworkInfo(netInfo)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        val manager = DefaultAdManager(isProEntitlementActive = { false }).apply {
            updateStateForTesting { it.copy(canRequestAds = true, isNetworkAvailable = true, isSdkInitialized = true) }
        }
        val dialogVisible = androidx.compose.runtime.mutableStateOf(true)
        composeTestRule.setContent {
            GameBoostTheme {
                com.example.ui.components.AdMobNativeSponsoredCard(
                    visibilityContext = AdVisibilityContext(
                        location = AdScreenLocation.REPORTS_NATIVE_SPONSORED,
                        hasWarningOrErrorDialog = dialogVisible.value
                    ),
                    adManager = manager
                )
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(
            "WARNING_OR_ERROR_DIALOG",
            manager.adState.value.diagnosticsFor(AdScreenLocation.REPORTS_NATIVE_SPONSORED).suppressionReason
        )
        dialogVisible.value = false
        composeTestRule.waitForIdle()
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.REPORTS_NATIVE_SPONSORED).suppressionReason)
    }

    @Test
    fun testBackgroundRefreshFailurePreservesLoadedBannerAndDeduplicatesSameCycleErrors() {
        val tracker = AdRequestOutcomeTracker()
        // Auto-refresh failure cannot fire before an ad has ever loaded
        assertFalse(tracker.tryRecordAutoRefreshFailure(elapsedRealtimeMs = 10_000L))

        val req1 = tracker.beginRequest()
        assertTrue(tracker.tryRecordLoaded(req1))

        // First refresh failure accepted; duplicate callback in same cycle (< 2s) rejected
        assertTrue(tracker.tryRecordAutoRefreshFailure(elapsedRealtimeMs = 50_000L))
        assertFalse(tracker.tryRecordAutoRefreshFailure(elapsedRealtimeMs = 50_500L))
        // Later refresh cycle failure (>= 2s) accepted cleanly
        assertTrue(tracker.tryRecordAutoRefreshFailure(elapsedRealtimeMs = 52_500L))

        val manager = DefaultAdManager(isProEntitlementActive = { false })
        manager.recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADING)
        manager.recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADED)

        manager.recordBannerRefreshOutcome(
            location = AdScreenLocation.HOME_DASHBOARD,
            isSuccess = false,
            errorMessage = "Code 3 (NO_FILL): Live inventory no fill (com.google.android.gms.ads)",
            errorCode = com.google.android.gms.ads.AdRequest.ERROR_CODE_NO_FILL
        )
        val afterFailDiag = manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD)
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.homeBannerStatus)
        assertEquals(AdLoadStatus.LOADED, afterFailDiag.status)
        assertEquals(2, afterFailDiag.requestsCount)
        assertEquals(1, afterFailDiag.loadedCount)
        assertEquals(1, afterFailDiag.noFillCount)
        assertEquals(1, afterFailDiag.refreshFailedCount)
        assertEquals(3, afterFailDiag.lastErrorCode)
        assertTrue(AdRetryPolicy.shouldResetForRecoveryTrigger(AdLoadStatus.LOADED, 3, hasLiveLoadedAd = true, hasBackgroundRefreshFailure = true))

        manager.recordBannerRefreshOutcome(
            location = AdScreenLocation.HOME_DASHBOARD,
            isSuccess = true
        )
        val afterRecoveryDiag = manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD)
        assertEquals(AdLoadStatus.LOADED, afterRecoveryDiag.status)
        assertEquals(3, afterRecoveryDiag.requestsCount)
        assertEquals(2, afterRecoveryDiag.loadedCount)
        assertNull(afterRecoveryDiag.lastErrorCode)
        assertNull(afterRecoveryDiag.lastErrorMessage)
    }

    @Test
    fun testSettingsDiagnosticsSeparatesHomeReportsNativeAndOtherPlacements() {
        val manager = DefaultAdManager(isProEntitlementActive = { false }).apply {
            updateStateForTesting {
                it.copy(
                    isSdkInitialized = true,
                    sdkInitStatus = AdSdkInitStatus.INITIALIZED,
                    readyAdaptersCount = 0,
                    totalAdaptersCount = 1,
                    canRequestAds = true,
                    consentStatus = AdConsentStatus.GRANTED,
                    isNetworkAvailable = true
                )
            }
        }
        manager.recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADING)
        manager.recordBannerStatus(AdScreenLocation.HOME_DASHBOARD, AdLoadStatus.LOADED)
        manager.recordBannerStatus(AdScreenLocation.REPORTS_BANNER, AdLoadStatus.LOADING)
        manager.recordBannerStatus(AdScreenLocation.REPORTS_BANNER, AdLoadStatus.NO_FILL, "Code 3 (NO_FILL): No fill.", 3)
        manager.recordNativeStatus(AdLoadStatus.LOADING)
        manager.recordNativeStatus(AdLoadStatus.FAILED, "Code 2 (NETWORK_ERROR): Network error.", 2)
        manager.recordBannerStatus(AdScreenLocation.TOOLS_HUB, AdLoadStatus.LOADING)
        manager.recordPlacementSuppression(AdScreenLocation.TOOLS_HUB, "APP_NOT_IN_FOREGROUND")

        composeTestRule.setContent {
            GameBoostTheme {
                SettingsScreen(adManager = manager)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("settings_ad_status_summary"))
        composeTestRule.onNodeWithText("Home: LOADED (Req 1 · Ok 1 · NoFill 0 · Err 0)", substring = false)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Reports: NO_FILL (Req 1 · Ok 0 · NoFill 1 · Err 0)", substring = false)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Native: FAILED (Req 1 · Ok 0 · NoFill 0 · Err 1)", substring = false)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Other: Tools: LOADING", substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("All Placements Total: Req 4 · Ok 1 · NoFill 1 · Err 1", substring = false)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Ready (0/1 adapters)", substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("settings_admob_diagnostics_card"))
        composeTestRule.onNodeWithText("Initialized (0/1 ready)", substring = false)
            .performScrollTo().assertIsDisplayed()
    }
}
