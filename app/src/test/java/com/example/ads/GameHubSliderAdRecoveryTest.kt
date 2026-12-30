package com.example.ads

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.example.data.DeviceStats
import com.example.data.EdgeResponseState
import com.example.data.NetworkStats
import com.example.service.GamingOverlayService
import com.example.smartgaming.AutopilotState
import com.example.ui.components.AdMobAdaptiveBannerSlot
import com.example.ui.components.AdMobNativeSponsoredCard
import com.example.ui.components.LocalAdOverlaySuppressed
import com.example.ui.screens.AimIntelligenceScreen
import com.example.ui.screens.BenchmarkLabScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.GamingSpaceScreen
import com.example.ui.screens.NetworkScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.ScanScreen
import com.example.ui.screens.ToolsHubScreen
import com.example.ui.theme.GameBoostTheme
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GameHubSliderAdRecoveryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        GamingOverlayService.stopOverlay(context)
        GamingOverlayService.forceStandaloneEndSessionForTesting = false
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
        override fun destroy() {
            destroyCount += 1
        }
        override fun isCustomClickGestureEnabled(): Boolean = false
        override fun enableCustomClickGesture() {}
        override fun recordCustomClickGesture() {}
        override fun recordEvent(bundle: Bundle) {}
        override fun getPlacementId(): Long = 0L
        override fun setPlacementId(placementId: Long) {}
        override fun zza(): Any? = null
    }

    private class FakeRecoveryAdManager(
        isPro: Boolean = false
    ) : DefaultAdManager(isProEntitlementActive = { isPro }) {
        val bannerAdViews = mutableListOf<AdView>()
        val bannerLoadLocations = mutableListOf<AdView>()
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
            bannerLoadLocations.add(adView)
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

        fun completeBannerFailed(code: Int, msg: String = "Error $code", index: Int = bannerAdViews.lastIndex) {
            val error = LoadAdError(code, msg, "com.google.android.gms.ads", null, null)
            bannerAdViews[index].adListener?.onAdFailedToLoad(error)
        }

        fun completeNativeLoaded(ad: NativeAd = FakeNativeAd()) {
            pendingNativeOnLoaded?.invoke(ad)
        }

        fun completeNativeFailed(code: Int, msg: String = "Native error $code") {
            val error = LoadAdError(code, msg, "com.google.android.gms.ads", null, null)
            pendingNativeListener?.onAdFailedToLoad(error)
        }
    }

    @Test
    fun scenario1And2_gameModeInForegroundKeepsAdsEligibleWhileOtherAppSuppressesAndReturnRestores() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakeRecoveryAdManager()
        val isGamingActive = mutableStateOf(false)

        composeTestRule.setContent {
            GameBoostTheme {
                Column {
                    AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(
                            location = AdScreenLocation.GAME_SPACE,
                            isGamingSessionActive = isGamingActive.value,
                            isBenchmarking = isGamingActive.value
                        ),
                        adManager = manager,
                        testTagName = "game_hub_banner"
                    )
                    AdMobNativeSponsoredCard(
                        visibilityContext = AdVisibilityContext(
                            location = AdScreenLocation.REPORTS_NATIVE_SPONSORED,
                            isGamingSessionActive = isGamingActive.value,
                            isBenchmarking = isGamingActive.value
                        ),
                        adManager = manager,
                        testTagName = "game_hub_native"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)

        val nativeAd = FakeNativeAd()
        composeTestRule.runOnUiThread {
            manager.completeBannerLoaded()
            manager.completeNativeLoaded(nativeAd)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("game_hub_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("game_hub_native").assertIsDisplayed()

        // Scenario 1: Game Mode ON while ZeroX Boost stays foreground -> Banner and Native remain visible
        isGamingActive.value = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("game_hub_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("game_hub_native").assertIsDisplayed()
        assertEquals(View.VISIBLE, manager.bannerAdViews.single().visibility)

        // Scenario 2a: Switching to another app / game -> both Banner and Native suppressed immediately
        manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("game_hub_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("game_hub_native").assertDoesNotExist()
        assertEquals(View.GONE, manager.bannerAdViews.single().visibility)
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)

        // Scenario 2b: Returning to ZeroX Boost with Game Mode STILL ON -> Banner & Native auto-restore immediately
        manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("game_hub_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("game_hub_native").assertIsDisplayed()
        assertEquals(View.VISIBLE, manager.bannerAdViews.single().visibility)
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.GAME_SPACE).suppressionReason)
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.REPORTS_NATIVE_SPONSORED).suppressionReason)
        assertEquals(0, nativeAd.destroyCount)
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)
    }

    @Test
    fun scenario3And4_gamingSliderOpenInForegroundKeepsAdsEligibleWhileBackgroundSuppressesAndReturnRestores() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakeRecoveryAdManager()
        val sliderActive = mutableStateOf(false)

        composeTestRule.setContent {
            GameBoostTheme {
                val adStateSnapshot = manager.adState.value
                CompositionLocalProvider(
                    LocalAdOverlaySuppressed provides (sliderActive.value && !adStateSnapshot.isAppInForeground)
                ) {
                    Column {
                        AdMobAdaptiveBannerSlot(
                            visibilityContext = AdVisibilityContext(
                                location = AdScreenLocation.HOME_DASHBOARD,
                                isOverlayOpen = sliderActive.value
                            ),
                            adManager = manager,
                            testTagName = "slider_banner"
                        )
                        AdMobNativeSponsoredCard(
                            visibilityContext = AdVisibilityContext(
                                location = AdScreenLocation.REPORTS_NATIVE_SPONSORED,
                                isOverlayOpen = sliderActive.value
                            ),
                            adManager = manager,
                            testTagName = "slider_native"
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread {
            manager.completeBannerLoaded()
            manager.completeNativeLoaded(FakeNativeAd())
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("slider_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("slider_native").assertIsDisplayed()

        // Scenario 3: Gaming Slider ON in foreground ZeroX Boost -> both Banner & Native stay visible
        sliderActive.value = true
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("slider_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("slider_native").assertIsDisplayed()
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.REPORTS_NATIVE_SPONSORED).suppressionReason)
        assertEquals(View.VISIBLE, manager.bannerAdViews.single().visibility)

        // Switching to another app while Slider is ON suppresses in-app ads cleanly
        manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("slider_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("slider_native").assertDoesNotExist()
        assertEquals("APP_NOT_IN_FOREGROUND", manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
        assertEquals(View.GONE, manager.bannerAdViews.single().visibility)

        // Scenario 4: Returning to ZeroX Boost OR turning Slider OFF preserves visible AdView & dimensions
        manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("slider_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("slider_native").assertIsDisplayed()

        sliderActive.value = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("slider_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("slider_native").assertIsDisplayed()
        val adView = manager.bannerAdViews.single()
        assertEquals(View.VISIBLE, adView.visibility)
        assertTrue(adView.minimumHeight > 0)
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).suppressionReason)
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.REPORTS_NATIVE_SPONSORED).suppressionReason)

        // Verify stopOverlayFromUserControl ends session-owned overlay cleanly while requestHideHud & non-session stop preserve session
        var endSessionCallbacks = 0
        var hideHudCallbacks = 0
        val listener = object : GamingOverlayService.Companion.SessionLifecycleListener {
            override fun onOverlayHideHudRequested() {
                hideHudCallbacks += 1
            }

            override fun onOverlayEndSessionRequested() {
                endSessionCallbacks += 1
            }
        }
        GamingOverlayService.registerSessionLifecycleListener(listener)
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        try {
            // 1. Standalone / non-session overlay + requestHideHud preserves session
            GamingOverlayService.requestHideHud(context)
            assertEquals(1, hideHudCallbacks)
            assertEquals(0, endSessionCallbacks)

            // 2. Non-session overlay turned OFF via slider does not trigger end-session
            GamingOverlayService.startOverlay(context, autoStartedBySession = false)
            GamingOverlayService.stopOverlayFromUserControl(context)
            assertEquals(0, endSessionCallbacks)
            assertFalse(GamingOverlayService.isSessionOwnedOverlay.value)

            // 3. Session-owned overlay turned OFF via slider ends session cleanly so ads can recover
            GamingOverlayService.startOverlay(context, autoStartedBySession = true)
            assertTrue(GamingOverlayService.isSessionOwnedOverlay.value)
            GamingOverlayService.stopOverlayFromUserControl(context)
            assertEquals(1, endSessionCallbacks)
            assertFalse(GamingOverlayService.isSessionOwnedOverlay.value)
        } finally {
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
            GamingOverlayService.unregisterSessionLifecycleListener(listener)
        }
    }

    @Test
    fun scenario5_validLoadedBannerAndNativeSurviveBackgroundingWithoutDestroyOrDuplicateRequests() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakeRecoveryAdManager()

        composeTestRule.setContent {
            GameBoostTheme {
                Column {
                    AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                        adManager = manager,
                        testTagName = "preserved_banner"
                    )
                    AdMobNativeSponsoredCard(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED),
                        adManager = manager,
                        testTagName = "preserved_native"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        val loadedNative = FakeNativeAd()
        composeTestRule.runOnUiThread {
            manager.completeBannerLoaded()
            manager.completeNativeLoaded(loadedNative)
        }
        composeTestRule.waitForIdle()

        val initialAdView = manager.bannerAdViews.single()
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)

        // Background to another app and return: exact same AdView and NativeAd retained with 0 new requests
        manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()
        assertEquals(0, loadedNative.destroyCount)
        composeTestRule.onNodeWithTag("preserved_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("preserved_native").assertDoesNotExist()

        manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("preserved_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("preserved_native").assertIsDisplayed()
        assertEquals(1, manager.bannerAdViews.size)
        assertSame(initialAdView, manager.bannerAdViews.single())
        assertEquals(0, loadedNative.destroyCount)
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)
    }

    @Test
    fun scenario6_noFillAndStaleLoadingRecoverWithOneControlledRequestWhenReturningToForeground() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakeRecoveryAdManager()

        composeTestRule.setContent {
            GameBoostTheme {
                Column {
                    AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                        adManager = manager,
                        testTagName = "recovery_banner"
                    )
                    AdMobNativeSponsoredCard(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED),
                        adManager = manager,
                        testTagName = "recovery_native"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)

        // Both placements receive genuine NO_FILL before leaving ZeroX Boost
        composeTestRule.runOnUiThread {
            manager.completeBannerFailed(AdRequest.ERROR_CODE_NO_FILL, "No fill")
            manager.completeNativeFailed(AdRequest.ERROR_CODE_NO_FILL, "No fill")
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("recovery_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("recovery_banner_standby").assertIsDisplayed()
        composeTestRule.onNodeWithTag("recovery_banner_creative").assertDoesNotExist()
        composeTestRule.onNodeWithTag("recovery_native").assertDoesNotExist()

        // Background to another app while in NO_FILL state -> zero requests sent
        manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)

        // Return to ZeroX Boost -> triggers exactly ONE controlled recovery request per placement
        manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
        composeTestRule.waitForIdle()
        assertEquals(2, manager.bannerRequestCount)
        assertEquals(2, manager.nativeRequestCount)

        // While request #2 is actively IN-FLIGHT, toggling foreground/background quickly must NOT duplicate requests
        manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()
        manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
        composeTestRule.waitForIdle()
        assertEquals(2, manager.bannerRequestCount)
        assertEquals(2, manager.nativeRequestCount)

        // Recovery request succeeds -> both Banner and Native display immediately
        composeTestRule.runOnUiThread {
            manager.completeBannerLoaded()
            manager.completeNativeLoaded(FakeNativeAd())
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("recovery_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("recovery_native").assertIsDisplayed()
    }

    @Test
    fun scenario6b_staleTimedOutLoadingWhileBackgroundedRecoversWithOneRequest() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakeRecoveryAdManager()

        composeTestRule.setContent {
            GameBoostTheme {
                Column {
                    AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                        adManager = manager,
                        testTagName = "stale_banner"
                    )
                    AdMobNativeSponsoredCard(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED),
                        adManager = manager,
                        testTagName = "stale_native"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)

        // Background while both requests are still in-flight (never called back)
        manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()

        // Advance Robolectric monotonic clock beyond 25s timeout so paused in-flight request is stale
        org.robolectric.shadows.ShadowSystemClock.advanceBy(
            java.time.Duration.ofMillis(30_000L)
        )

        // Return to foreground -> stale LOADING resets cleanly and triggers exactly one fresh recovery request
        manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
        composeTestRule.waitForIdle()
        assertEquals(2, manager.bannerRequestCount)
        assertEquals(2, manager.nativeRequestCount)

        composeTestRule.runOnUiThread {
            manager.completeBannerLoaded()
            manager.completeNativeLoaded(FakeNativeAd())
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stale_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stale_native").assertIsDisplayed()
    }

    @Test
    fun scenario7_repeatedBackgroundForegroundCyclesRecoverConsistentlyWithSingleAdView() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakeRecoveryAdManager()

        composeTestRule.setContent {
            GameBoostTheme {
                Column {
                    AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                        adManager = manager,
                        testTagName = "cycle_banner"
                    )
                    AdMobNativeSponsoredCard(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED),
                        adManager = manager,
                        testTagName = "cycle_native"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread {
            manager.completeBannerLoaded()
            manager.completeNativeLoaded(FakeNativeAd())
        }
        composeTestRule.waitForIdle()

        repeat(5) {
            manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("cycle_banner").assertDoesNotExist()
            composeTestRule.onNodeWithTag("cycle_native").assertDoesNotExist()

            manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("cycle_banner").assertIsDisplayed()
            composeTestRule.onNodeWithTag("cycle_native").assertIsDisplayed()
        }

        assertEquals(1, manager.bannerAdViews.size)
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)
    }

    @Test
    fun scenario8_offlineConsentAndProEntitlementGatesAreRespectedAfterForegroundRecovery() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakeRecoveryAdManager(isPro = false)

        composeTestRule.setContent {
            GameBoostTheme {
                Column {
                    AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                        adManager = manager,
                        testTagName = "gated_banner"
                    )
                    AdMobNativeSponsoredCard(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED),
                        adManager = manager,
                        testTagName = "gated_native"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread {
            manager.completeBannerFailed(AdRequest.ERROR_CODE_NETWORK_ERROR, "Offline")
            manager.completeNativeFailed(AdRequest.ERROR_CODE_NETWORK_ERROR, "Offline")
        }
        composeTestRule.waitForIdle()

        // Go offline and background -> return while STILL offline -> stays hidden with 0 requests
        setNetworkConnected(context, false)
        manager.refreshNetworkStatus(context)
        manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()

        manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
        composeTestRule.waitForIdle()
        assertEquals(1, manager.bannerRequestCount)
        assertEquals(1, manager.nativeRequestCount)
        composeTestRule.onNodeWithTag("gated_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("gated_banner_standby").assertIsDisplayed()
        composeTestRule.onNodeWithTag("gated_banner_creative").assertDoesNotExist()
        composeTestRule.onNodeWithTag("gated_native").assertDoesNotExist()

        // Network reconnects -> triggers recovery request automatically and restores ads
        setNetworkConnected(context, true)
        manager.refreshNetworkStatus(context)
        composeTestRule.waitForIdle()
        assertEquals(2, manager.bannerRequestCount)
        assertEquals(2, manager.nativeRequestCount)

        composeTestRule.runOnUiThread {
            manager.completeBannerLoaded()
            manager.completeNativeLoaded(FakeNativeAd())
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gated_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("gated_native").assertIsDisplayed()

        // Revoking consent keeps ads hidden even in foreground
        manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()
        manager.updateStateForTesting { it.copy(canRequestAds = false, consentStatus = AdConsentStatus.NOT_GRANTED) }
        manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gated_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("gated_native").assertDoesNotExist()

        // Verify Pro entitlement hides Reports Native Sponsored while keeping lightweight Banners & Overlay-open foreground eligible
        val proManager = FakeRecoveryAdManager(isPro = true)
        assertTrue(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD)))
        assertTrue(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.REPORTS_BANNER)))
        assertFalse(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.REPORTS_NATIVE_SPONSORED)))
        assertTrue(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD, isOverlayOpen = true)))
        assertFalse(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD, isAppInForeground = false, isAnotherAppInForeground = true)))
        assertFalse(proManager.canDisplayAds(AdVisibilityContext(AdScreenLocation.FLOATING_OVERLAY)))
    }

    @Test
    fun scenario9_navigationBetweenScreensAndBackPreservesReliableRecovery() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakeRecoveryAdManager()
        val overlayOpen = mutableStateOf(true)
        val currentTab = mutableIntStateOf(0) // 0 = Home Banner, 1 = Reports (Banner + Native)

        composeTestRule.setContent {
            GameBoostTheme {
                if (currentTab.intValue == 0) {
                    AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(
                            location = AdScreenLocation.HOME_DASHBOARD,
                            isOverlayOpen = overlayOpen.value,
                            isGamingSessionActive = true
                        ),
                        adManager = manager,
                        testTagName = "nav_home_banner"
                    )
                } else {
                    Column {
                        AdMobAdaptiveBannerSlot(
                            visibilityContext = AdVisibilityContext(
                                location = AdScreenLocation.REPORTS_BANNER,
                                isOverlayOpen = overlayOpen.value,
                                isGamingSessionActive = true
                            ),
                            adManager = manager,
                            testTagName = "nav_reports_banner"
                        )
                        AdMobNativeSponsoredCard(
                            visibilityContext = AdVisibilityContext(
                                location = AdScreenLocation.REPORTS_NATIVE_SPONSORED,
                                isOverlayOpen = overlayOpen.value,
                                isGamingSessionActive = true
                            ),
                            adManager = manager,
                            testTagName = "nav_reports_native"
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_home_banner").assertIsDisplayed()

        // Navigate to Reports while Game Mode & Overlay stay active -> Reports Banner & Native load and display
        currentTab.intValue = 1
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread {
            manager.completeBannerLoaded()
            manager.completeNativeLoaded(FakeNativeAd())
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_reports_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_reports_native").assertIsDisplayed()

        // Background to another app during navigation -> return -> both placements recover cleanly
        manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_reports_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("nav_reports_native").assertDoesNotExist()

        manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_reports_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_reports_native").assertIsDisplayed()

        // Navigate back to Home while Game Mode & Overlay active -> Home Banner displays cleanly
        currentTab.intValue = 0
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { manager.completeBannerLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_home_banner").assertIsDisplayed()
    }

    @Test
    fun scenario10_allAdHostingScreensKeepAdsInForegroundSuppressInBackgroundAndRecoverOnReturn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = object : DefaultAdManager(isProEntitlementActive = { false }) {
            override fun loadBannerAd(adView: AdView) {
                val tags = listOf(
                    AdScreenLocation.HOME_DASHBOARD,
                    AdScreenLocation.REPORTS_BANNER,
                    AdScreenLocation.GAME_SPACE,
                    AdScreenLocation.TOOLS_HUB,
                    AdScreenLocation.DEVICE_DIAGNOSTICS,
                    AdScreenLocation.NETWORK_TOOLS,
                    AdScreenLocation.BENCHMARK_LAB,
                    AdScreenLocation.AIM_TRAINER
                )
                tags.forEach { loc ->
                    if (adState.value.diagnosticsFor(loc).suppressionReason == null) {
                        recordBannerStatus(loc, AdLoadStatus.LOADED)
                    }
                }
                adView.adListener?.onAdLoaded()
            }
        }.apply {
            updateStateForTesting {
                it.copy(
                    canRequestAds = true,
                    consentStatus = AdConsentStatus.GRANTED,
                    isNetworkAvailable = true,
                    isSdkInitialized = true,
                    sdkInitStatus = AdSdkInitStatus.INITIALIZED
                )
            }
        }

        val activeScreen = mutableIntStateOf(0)

        composeTestRule.setContent {
            GameBoostTheme {
                when (activeScreen.intValue) {
                    0 -> DashboardScreen(
                        stats = DeviceStats(),
                        networkStats = NetworkStats(),
                        bottleneckAnalysis = null,
                        autopilotState = AutopilotState(isSessionActive = true),
                        adManager = manager,
                        onRunScanClick = {},
                        onOpenChecklistClick = {}
                    )
                    1 -> ReportsScreen(
                        stats = DeviceStats(),
                        isBenchmarking = true,
                        benchmarkSeconds = 0,
                        benchmarkSessions = emptyList(),
                        adManager = manager,
                        onStartBenchmark = { _, _, _, _, _ -> },
                        onStopBenchmark = { _, _ -> }
                    )
                    2 -> GamingSpaceScreen(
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
                    3 -> ToolsHubScreen(
                        isGamingSessionActive = true,
                        adManager = manager,
                        onNavigateToScan = {},
                        onNavigateToNetwork = {},
                        onNavigateToAim = {},
                        onNavigateToLab = {},
                        onNavigateToDeviceControl = {}
                    )
                    4 -> ScanScreen(
                        isScanning = false,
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
                        adManager = manager
                    )
                    5 -> NetworkScreen(
                        stats = NetworkStats(),
                        isSpeedTesting = false,
                        speedTestProgress = 0f,
                        networkHistory = emptyList(),
                        onTestPing = {},
                        onStartSpeedTest = {},
                        onCancelSpeedTest = {},
                        adManager = manager
                    )
                    6 -> BenchmarkLabScreen(
                        labResults = emptyList(),
                        isLabRunning = false,
                        labProgress = 0f,
                        activeWorkload = "",
                        telemetryTemp = 36f,
                        telemetryThermal = "Normal",
                        adManager = manager,
                        onRunWorkload = { _, _ -> },
                        onCancelLab = {},
                        onClearHistory = {}
                    )
                    else -> AimIntelligenceScreen(
                        savedProfiles = emptyList(),
                        trainingHistory = emptyList(),
                        calibrationHistory = emptyList(),
                        onSaveProfile = {},
                        onDeleteProfile = {},
                        onDuplicateProfile = {},
                        onSaveCalibration = {},
                        onSaveTrainingSession = {},
                        initialTab = 3,
                        adManager = manager
                    )
                }
            }
        }

        val expectedTags = listOf(
            "dashboard_ad_banner_slot",
            "reports_ad_banner_slot",
            "game_space_ad_banner_slot",
            "tools_hub_ad_banner_slot",
            "device_diagnostics_ad_banner_slot",
            "network_tools_ad_banner_slot",
            "benchmark_lab_ad_banner_slot",
            "aim_trainer_ad_banner_slot"
        )

        expectedTags.forEachIndexed { index, tag ->
            activeScreen.intValue = index
            manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(tag).assertIsDisplayed()

            manager.setAppForeground(inForeground = false, anotherAppInForeground = true)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(tag).assertDoesNotExist()

            manager.setAppForeground(inForeground = true, anotherAppInForeground = false)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(tag).assertIsDisplayed()
        }
    }
}
