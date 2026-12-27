package com.example.ads

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.example.ui.components.AdMobAdaptiveBannerSlot
import com.example.ui.components.ZeroXAdBannerDock
import com.example.ui.theme.GameBoostTheme
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BannerPostLoadRecoveryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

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

    private class FakeBannerLifecycleOwner(
        initialState: Lifecycle.State = Lifecycle.State.RESUMED
    ) : LifecycleOwner {
        val registry = LifecycleRegistry(this).apply {
            currentState = initialState
        }
        override val lifecycle: Lifecycle get() = registry
    }

    private class FakePostLoadAdManager : DefaultAdManager(isProEntitlementActive = { false }) {
        val seenAdViews = mutableListOf<AdView>()
        var loadRequestsCount = 0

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
            loadRequestsCount += 1
            if (seenAdViews.none { it === adView }) {
                seenAdViews.add(adView)
            }
        }

        fun fireLoaded(index: Int = seenAdViews.lastIndex) {
            seenAdViews[index].adListener?.onAdLoaded()
        }

        fun fireFailed(
            code: Int,
            msg: String = "AdMob failure $code",
            index: Int = seenAdViews.lastIndex
        ) {
            val error = LoadAdError(code, msg, "com.google.android.gms.ads", null, null)
            seenAdViews[index].adListener?.onAdFailedToLoad(error)
        }
    }

    @Test
    fun initialLoadingKeepsVisualContainerCollapsedAndAdViewMeasuredUntilLoaded() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakePostLoadAdManager()
        val visibilityHistory = mutableListOf<Boolean>()

        composeTestRule.setContent {
            GameBoostTheme {
                AdMobAdaptiveBannerSlot(
                    visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                    adManager = manager,
                    testTagName = "home_banner",
                    onBannerVisibleChanged = { visibilityHistory.add(it) }
                )
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(1, manager.loadRequestsCount)
        assertEquals(1, manager.seenAdViews.size)
        val adView = manager.seenAdViews.single()
        // AdView stays VISIBLE & sized for GMA SDK load, while Compose hides visual box & dock
        assertEquals(View.VISIBLE, adView.visibility)
        assertTrue(adView.minimumHeight > 0)
        assertEquals(listOf(false), visibilityHistory)
        composeTestRule.onNodeWithTag("home_banner").assertDoesNotExist()

        composeTestRule.runOnUiThread { manager.fireLoaded() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_banner").assertIsDisplayed()
        assertEquals(listOf(false, true), visibilityHistory)
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.homeBannerStatus)
    }

    @Test
    fun passiveAutoRefreshFailureTriggersBoundedRetryAndExplicitFailureCollapsesBlackContainer() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakePostLoadAdManager()

        composeTestRule.setContent {
            GameBoostTheme {
                ZeroXAdBannerDock(
                    visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                    adManager = manager,
                    testTagName = "home_dock_banner"
                )
            }
        }
        composeTestRule.waitForIdle()

        // Initial load succeeds cleanly
        composeTestRule.runOnUiThread { manager.fireLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_dock_banner").assertIsDisplayed()
        val initialAdView = manager.seenAdViews.single()

        // 1. Passive GMA auto-refresh fails with NO_FILL -> keeps initial creative & schedules 30s retry
        composeTestRule.runOnUiThread {
            manager.fireFailed(AdRequest.ERROR_CODE_NO_FILL, "Live refresh no fill")
        }
        composeTestRule.waitForIdle()

        val afterPassiveFail = manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD)
        assertEquals(AdLoadStatus.LOADED, afterPassiveFail.status)
        assertEquals(1, afterPassiveFail.refreshFailedCount)
        assertEquals(AdRequest.ERROR_CODE_NO_FILL, afterPassiveFail.lastErrorCode)

        // Advance Robolectric + Compose test clock past 30s backoff -> recovery refresh runs automatically
        composeTestRule.mainClock.advanceTimeBy(31_000L)
        composeTestRule.waitForIdle()
        assertEquals(2, manager.loadRequestsCount)
        assertSame(initialAdView, manager.seenAdViews.single())

        // 2. If the explicit recovery retry ALSO fails -> collapse the empty/black container immediately
        composeTestRule.runOnUiThread {
            manager.fireFailed(AdRequest.ERROR_CODE_INTERNAL_ERROR, "Internal error during refresh")
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_dock_banner").assertDoesNotExist()
        assertEquals(View.GONE, initialAdView.visibility)
        assertEquals(AdLoadStatus.FAILED, manager.adState.value.homeBannerStatus)
        val collapsedDiag = manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD)
        assertEquals(2, collapsedDiag.refreshFailedCount)
        assertEquals(AdRequest.ERROR_CODE_INTERNAL_ERROR, collapsedDiag.lastErrorCode)

        // 3. Subsequent scheduled retry (60s backoff) succeeds -> same AdView restores cleanly
        composeTestRule.mainClock.advanceTimeBy(61_000L)
        composeTestRule.waitForIdle()
        assertEquals(3, manager.loadRequestsCount)

        composeTestRule.runOnUiThread { manager.fireLoaded() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_dock_banner").assertIsDisplayed()
        assertEquals(View.VISIBLE, initialAdView.visibility)
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.homeBannerStatus)
        assertNull(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).lastErrorCode)
        assertSame(initialAdView, manager.seenAdViews.single())
    }

    @Test
    fun recoveryRefreshTimeoutCollapsesStaleBannerAndAllowsSubsequentRecovery() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakePostLoadAdManager()

        composeTestRule.setContent {
            GameBoostTheme {
                AdMobAdaptiveBannerSlot(
                    visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                    adManager = manager,
                    testTagName = "timeout_banner"
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { manager.fireLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("timeout_banner").assertIsDisplayed()

        // Passive auto-refresh fails -> 30s retry fires an explicit recovery refresh
        composeTestRule.runOnUiThread {
            manager.fireFailed(AdRequest.ERROR_CODE_NO_FILL, "Refresh no fill")
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(31_000L)
        composeTestRule.waitForIdle()
        assertEquals(2, manager.loadRequestsCount)

        // Explicit recovery refresh never invokes callback -> 25s watchdog triggers & collapses black container
        ShadowSystemClock.advanceBy(Duration.ofMillis(26_000L))
        composeTestRule.mainClock.advanceTimeBy(26_000L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("timeout_banner").assertDoesNotExist()
        assertEquals(AdLoadStatus.FAILED, manager.adState.value.homeBannerStatus)
        assertEquals(-2, manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).lastErrorCode)

        // Manual refresh triggers clean recovery request and restores banner
        manager.updateStateForTesting { it.copy(recoveryEpoch = it.recoveryEpoch + 1) }
        composeTestRule.waitForIdle()
        assertEquals(3, manager.loadRequestsCount)

        composeTestRule.runOnUiThread { manager.fireLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("timeout_banner").assertIsDisplayed()
        assertEquals(AdLoadStatus.LOADED, manager.adState.value.homeBannerStatus)
    }

    @Test
    fun reopeningAppOnResumeAfterNoFillOrInternalRefreshErrorImmediatelyTriggersRecovery() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakePostLoadAdManager()
        val lifecycleOwner = FakeBannerLifecycleOwner(Lifecycle.State.RESUMED)

        composeTestRule.setContent {
            GameBoostTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                    AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                        adManager = manager,
                        testTagName = "resume_recover_banner"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { manager.fireLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("resume_recover_banner").assertIsDisplayed()

        // Passive auto-refresh fails with NO_FILL (Code 3) — previously blocked on ON_RESUME!
        composeTestRule.runOnUiThread {
            manager.fireFailed(AdRequest.ERROR_CODE_NO_FILL, "Transient no fill")
        }
        composeTestRule.waitForIdle()
        assertEquals(1, manager.loadRequestsCount)

        // Reopen app shortly after (< 15s cooldown) -> bypasses cooldown on real ON_PAUSE->ON_RESUME
        composeTestRule.runOnUiThread {
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            ShadowSystemClock.advanceBy(Duration.ofMillis(2_000L))
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()

        assertEquals(2, manager.loadRequestsCount)
        composeTestRule.runOnUiThread { manager.fireLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("resume_recover_banner").assertIsDisplayed()
        assertEquals(1, manager.seenAdViews.size)
    }

    @Test
    fun longBackgroundPauseOnResumeRefreshesPotentiallyReclaimedBannerWithoutDuplicatingShortPauses() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setNetworkConnected(context, true)
        val manager = FakePostLoadAdManager()
        val lifecycleOwner = FakeBannerLifecycleOwner(Lifecycle.State.RESUMED)

        composeTestRule.setContent {
            GameBoostTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                    AdMobAdaptiveBannerSlot(
                        visibilityContext = AdVisibilityContext(AdScreenLocation.HOME_DASHBOARD),
                        adManager = manager,
                        testTagName = "long_pause_banner"
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { manager.fireLoaded() }
        composeTestRule.waitForIdle()
        assertEquals(1, manager.loadRequestsCount)

        // Short pause (5s) preserves healthy loaded ad with 0 unnecessary refreshes
        composeTestRule.runOnUiThread {
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            ShadowSystemClock.advanceBy(Duration.ofMillis(5_000L))
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()
        assertEquals(1, manager.loadRequestsCount)

        // Long background pause (>= 60s) refreshes stale/reclaimed creative cleanly on ON_RESUME
        composeTestRule.runOnUiThread {
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            ShadowSystemClock.advanceBy(Duration.ofMillis(65_000L))
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()

        assertEquals(2, manager.loadRequestsCount)
        assertEquals(1, manager.seenAdViews.size)

        // Toggling pause/resume again immediately while recovery refresh is already in-flight does not duplicate requests
        composeTestRule.runOnUiThread {
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()
        assertEquals(2, manager.loadRequestsCount)

        composeTestRule.runOnUiThread { manager.fireLoaded() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("long_pause_banner").assertIsDisplayed()
        assertFalse(manager.adState.value.diagnosticsFor(AdScreenLocation.HOME_DASHBOARD).status != AdLoadStatus.LOADED)
    }
}
