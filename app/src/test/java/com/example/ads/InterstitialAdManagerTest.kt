package com.example.ads

import android.app.Activity
import android.content.Context
import com.example.data.ProtectionSeverity
import com.google.android.gms.ads.AdRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InterstitialAdManagerTest {

    private lateinit var activity: Activity
    private lateinit var fakeAdManager: DefaultAdManager
    private lateinit var fakeLoader: FakeInterstitialLoader
    private lateinit var fakeScheduler: FakeTimeoutScheduler
    private var fakeClockMs: Long = 1_000_000L
    private var fakeAdUnitId: String = AdMobConfig.TEST_INTERSTITIAL_UNIT_ID
    private lateinit var controller: InterstitialAdController

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).create().start().resume().get()
        fakeAdManager = DefaultAdManager(isProEntitlementActive = { false }).apply {
            updateStateForTesting {
                it.copy(
                    canRequestAds = true,
                    isSdkInitialized = true,
                    isNetworkAvailable = true
                )
            }
        }
        fakeLoader = FakeInterstitialLoader()
        fakeScheduler = FakeTimeoutScheduler()
        fakeClockMs = 1_000_000L
        fakeAdUnitId = AdMobConfig.TEST_INTERSTITIAL_UNIT_ID
        controller = InterstitialAdController(
            adManager = fakeAdManager,
            loader = fakeLoader,
            adUnitIdProvider = { fakeAdUnitId },
            clockMs = { fakeClockMs },
            scheduler = fakeScheduler,
            minIntervalBetweenAdsMs = 180_000L,
            maxAdsPerHour = 4,
            adExpiryMs = 55L * 60L * 1000L,
            loadTimeoutMs = 8_000L,
            loadFailureBackoffMs = 60_000L,
            showCallbackTimeoutMs = 2_500L
        )
    }

    @Test
    fun adAvailableShowsBeforeSessionAndContinuesExactlyOnceOnDismissal() {
        assertTrue(controller.preloadIfEligible(activity))
        val handle = FakeLoadedHandle()
        fakeLoader.completeLastLoadSuccess(handle)
        assertTrue(controller.state.value.isAdReady)

        var sessionStarts = 0
        val outcome = controller.showIfReadyAndContinue(
            activity = activity,
            eligibilityContext = InterstitialEligibilityContext()
        ) {
            sessionStarts++
        }

        assertEquals(InterstitialDispatchOutcome.SHOWN_AND_AWAITING_DISMISSAL, outcome)
        assertEquals(1, handle.showCalls)
        assertEquals("Session must not start until interstitial is dismissed", 0, sessionStarts)
        assertTrue(controller.state.value.isShowing)

        handle.triggerShowed()
        assertEquals(1, controller.state.value.totalImpressions)
        assertEquals(0, sessionStarts)

        handle.triggerDismissed()
        // Duplicate dismissal callback must never double-start the session
        handle.triggerDismissed()

        assertEquals(1, sessionStarts)
        assertFalse(controller.state.value.isShowing)
        assertFalse(controller.state.value.isAdReady)
    }

    @Test
    fun adUnavailableContinuesImmediatelyAndQueuesPreload() {
        var sessionStarts = 0
        val outcome = controller.showIfReadyAndContinue(
            activity = activity,
            eligibilityContext = InterstitialEligibilityContext()
        ) {
            sessionStarts++
        }

        assertEquals(InterstitialDispatchOutcome.CONTINUED_IMMEDIATELY, outcome)
        assertEquals(1, sessionStarts)
        assertEquals(InterstitialBlockReason.NO_AD_READY, controller.state.value.lastBlockReason)
        assertEquals("Should trigger opportunistic preload for future session", 1, fakeLoader.loadCalls)
    }

    @Test
    fun adLoadFailureContinuesImmediatelyAndRespectsBackoff() {
        assertTrue(controller.preloadIfEligible(activity))
        fakeLoader.completeLastLoadFailure(AdRequest.ERROR_CODE_NO_FILL, "No fill", "com.google.android.gms.ads")

        assertEquals(AdLoadStatus.NO_FILL, controller.state.value.loadStatus)
        assertFalse(controller.state.value.isAdReady)
        assertEquals(1, controller.state.value.totalLoadFailures)

        // During backoff window, preload should not spam the SDK
        assertFalse(controller.preloadIfEligible(activity))
        assertEquals(1, fakeLoader.loadCalls)

        var sessionStarts = 0
        val outcome = controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) {
            sessionStarts++
        }
        assertEquals(InterstitialDispatchOutcome.CONTINUED_IMMEDIATELY, outcome)
        assertEquals(1, sessionStarts)

        // Advance past 60s failure backoff -> preload succeeds again
        fakeClockMs += 60_001L
        assertTrue(controller.preloadIfEligible(activity))
        assertEquals(2, fakeLoader.loadCalls)
    }

    @Test
    fun failedToShowAndThrownExceptionStillContinueExactlyOnce() {
        assertTrue(controller.preloadIfEligible(activity))
        val failHandle = FakeLoadedHandle()
        fakeLoader.completeLastLoadSuccess(failHandle)

        var firstStarts = 0
        controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) {
            firstStarts++
        }
        failHandle.triggerFailedToShow(3, "Display error")
        failHandle.triggerDismissed() // late duplicate callback must be ignored
        assertEquals(1, firstStarts)
        assertFalse(controller.state.value.isShowing)

        // Now test throwing handle
        assertTrue(controller.preloadIfEligible(activity))
        val throwingHandle = FakeLoadedHandle(throwOnShow = IllegalStateException("Window error"))
        fakeLoader.completeLastLoadSuccess(throwingHandle)

        var secondStarts = 0
        controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) {
            secondStarts++
        }
        assertEquals(1, secondStarts)
        assertFalse(controller.state.value.isShowing)
    }

    @Test
    fun repeatedStartSessionTapsWhileShowingAreIgnored() {
        assertTrue(controller.preloadIfEligible(activity))
        val handle = FakeLoadedHandle()
        fakeLoader.completeLastLoadSuccess(handle)

        var starts = 0
        val first = controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) { starts++ }
        val second = controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) { starts++ }
        val third = controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) { starts++ }

        assertEquals(InterstitialDispatchOutcome.SHOWN_AND_AWAITING_DISMISSAL, first)
        assertEquals(InterstitialDispatchOutcome.IGNORED_DUPLICATE_TAP, second)
        assertEquals(InterstitialDispatchOutcome.IGNORED_DUPLICATE_TAP, third)
        assertEquals(1, handle.showCalls)
        assertEquals(0, starts)

        handle.triggerShowed()
        handle.triggerDismissed()
        assertEquals(1, starts)
    }

    @Test
    fun frequencyCapEnforcesMinIntervalAndHourlyLimit() {
        // Show 4 ads spaced 3m+1s apart (hits hourly limit of 4)
        for (i in 1..4) {
            assertTrue("Expected preload #$i to start", controller.preloadIfEligible(activity))
            val handle = FakeLoadedHandle()
            fakeLoader.completeLastLoadSuccess(handle)

            var started = 0
            val outcome = controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) { started++ }
            assertEquals("Expected impression #$i to show", InterstitialDispatchOutcome.SHOWN_AND_AWAITING_DISMISSAL, outcome)
            handle.triggerShowed()
            handle.triggerDismissed()
            assertEquals(1, started)

            // Immediately after dismissal (within 3-minute cooldown), next tap is capped
            if (i == 1) {
                assertTrue(controller.preloadIfEligible(activity))
                fakeLoader.completeLastLoadSuccess(FakeLoadedHandle())
                var cappedStart = 0
                val capped = controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) { cappedStart++ }
                assertEquals(InterstitialDispatchOutcome.CONTINUED_IMMEDIATELY, capped)
                assertEquals(InterstitialBlockReason.FREQUENCY_CAPPED, controller.state.value.lastBlockReason)
                assertEquals(1, cappedStart)
                // Clear preloaded ad so loop iteration 2 reloads cleanly after advancing clock
                controller.clearLoadedAd()
            }

            fakeClockMs += 181_000L
        }

        // 5th ad within the same hour must be blocked by rolling hourly cap
        assertTrue(controller.preloadIfEligible(activity))
        fakeLoader.completeLastLoadSuccess(FakeLoadedHandle())
        var fifthStarts = 0
        val fifthOutcome = controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) { fifthStarts++ }
        assertEquals(InterstitialDispatchOutcome.CONTINUED_IMMEDIATELY, fifthOutcome)
        assertEquals(InterstitialBlockReason.FREQUENCY_CAPPED, controller.state.value.lastBlockReason)
        assertEquals(1, fifthStarts)

        // Advance past 1 hour from first impression -> eligible again (re-preload since ad expired)
        fakeClockMs += 3_600_000L
        assertTrue(controller.preloadIfEligible(activity))
        val freshHandle = FakeLoadedHandle()
        fakeLoader.completeLastLoadSuccess(freshHandle)
        var afterHourStarts = 0
        val afterHour = controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) { afterHourStarts++ }
        assertEquals(InterstitialDispatchOutcome.SHOWN_AND_AWAITING_DISMISSAL, afterHour)
        freshHandle.triggerShowed()
        freshHandle.triggerDismissed()
        assertEquals(1, afterHourStarts)
    }

    @Test
    fun appBackgroundedDuringLoadingInvalidatesLateCallback() {
        assertTrue(controller.preloadIfEligible(activity))
        assertEquals(AdLoadStatus.LOADING, controller.state.value.loadStatus)

        controller.onAppBackgrounded()
        assertFalse(controller.state.value.isAppInForeground)

        // Late SDK callback arrives while backgrounded -> must NOT mark ad ready or show
        fakeLoader.completeLastLoadSuccess(FakeLoadedHandle())
        assertFalse(controller.state.value.isAdReady)

        var starts = 0
        val outcome = controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) { starts++ }
        assertEquals(InterstitialDispatchOutcome.CONTINUED_IMMEDIATELY, outcome)
        assertEquals(InterstitialBlockReason.APP_NOT_IN_FOREGROUND, controller.state.value.lastBlockReason)
        assertEquals(1, starts)

        // Returning to foreground allows a fresh preload
        controller.onAppForegrounded()
        assertTrue(controller.preloadIfEligible(activity))
        assertEquals(2, fakeLoader.loadCalls)
    }

    @Test
    fun activeSessionBlocksInterstitialAndContinuesImmediately() {
        assertTrue(controller.preloadIfEligible(activity))
        val handle = FakeLoadedHandle()
        fakeLoader.completeLastLoadSuccess(handle)

        val contexts = listOf(
            InterstitialEligibilityContext(isGamingSessionActive = true),
            InterstitialEligibilityContext(isAutopilotSessionActive = true),
            InterstitialEligibilityContext(isBenchmarking = true)
        )
        for (ctx in contexts) {
            var starts = 0
            val outcome = controller.showIfReadyAndContinue(activity, ctx) { starts++ }
            assertEquals(InterstitialDispatchOutcome.CONTINUED_IMMEDIATELY, outcome)
            assertEquals(InterstitialBlockReason.SESSION_ALREADY_ACTIVE, controller.state.value.lastBlockReason)
            assertEquals(1, starts)
        }
        assertEquals(0, handle.showCalls)
    }

    @Test
    fun hudAndNoHudCompatibilityAndSafetyGuards() {
        assertTrue(controller.preloadIfEligible(activity))
        val handle = FakeLoadedHandle()
        fakeLoader.completeLastLoadSuccess(handle)

        // 1. Never display over Adaptive HUD 2.0
        var starts = 0
        assertEquals(
            InterstitialDispatchOutcome.CONTINUED_IMMEDIATELY,
            controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext(isOverlayHudRunning = true)) { starts++ }
        )
        assertEquals(InterstitialBlockReason.OVERLAY_HUD_RUNNING, controller.state.value.lastBlockReason)
        assertEquals(1, starts)

        // 2. Never interrupt an active No-HUD session
        assertEquals(
            InterstitialDispatchOutcome.CONTINUED_IMMEDIATELY,
            controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext(isNoHudSessionActive = true)) { starts++ }
        )
        assertEquals(InterstitialBlockReason.NO_HUD_SESSION_ACTIVE, controller.state.value.lastBlockReason)
        assertEquals(2, starts)

        // 3. Never show during session restoration
        assertEquals(
            InterstitialDispatchOutcome.CONTINUED_IMMEDIATELY,
            controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext(isRestoringSession = true)) { starts++ }
        )
        assertEquals(InterstitialBlockReason.SESSION_RESTORING, controller.state.value.lastBlockReason)
        assertEquals(3, starts)

        // 4. Never show during permission dialogs or thermal alerts or for Pro users
        assertEquals(
            InterstitialBlockReason.PERMISSION_OR_DIALOG_ACTIVE,
            controller.evaluateEligibility(InterstitialEligibilityContext(isPermissionOrDialogActive = true))
        )
        assertEquals(
            InterstitialBlockReason.THERMAL_ALERT_ACTIVE,
            controller.evaluateEligibility(InterstitialEligibilityContext(thermalSeverity = ProtectionSeverity.WARNING))
        )
        assertEquals(
            InterstitialBlockReason.PRO_ENTITLED,
            controller.evaluateEligibility(InterstitialEligibilityContext(isPremium = true))
        )
        assertEquals(0, handle.showCalls)

        // 5. Starting a fresh No-HUD or HUD session when idle IS compatible and runs continuation once
        var launchedNoHud = false
        val outcome = controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) {
            launchedNoHud = true
        }
        assertEquals(InterstitialDispatchOutcome.SHOWN_AND_AWAITING_DISMISSAL, outcome)
        assertFalse(launchedNoHud)
        handle.triggerShowed()
        handle.triggerDismissed()
        assertTrue(launchedNoHud)
    }

    @Test
    fun loadTimeoutAndShowWatchdogPreventStuckStateWithoutCuttingActiveAd() {
        assertTrue(controller.preloadIfEligible(activity))
        fakeScheduler.fireAllPending()
        assertEquals(AdLoadStatus.FAILED, controller.state.value.loadStatus)
        assertFalse(controller.state.value.isAdReady)

        // Advance past backoff and load a handle that never calls onShowed
        fakeClockMs += 60_001L
        assertTrue(controller.preloadIfEligible(activity))
        val stuckHandle = FakeLoadedHandle()
        fakeLoader.completeLastLoadSuccess(stuckHandle)

        var starts = 0
        controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) { starts++ }
        assertEquals(0, starts)
        fakeScheduler.fireAllPending() // show watchdog fires because onShowed never arrived
        assertEquals(1, starts)
        assertFalse(controller.state.value.isShowing)

        // Late dismissal after watchdog must NOT re-run onContinue
        stuckHandle.triggerDismissed()
        assertEquals(1, starts)
    }

    @Test
    fun blankProductionUnitIdAndExpiredAdContinueImmediately() {
        fakeAdUnitId = ""
        assertFalse(controller.preloadIfEligible(activity))
        assertEquals(
            InterstitialBlockReason.AD_UNIT_NOT_CONFIGURED,
            controller.evaluateEligibility(InterstitialEligibilityContext(), requireLoadedAd = false)
        )

        // Restore unit ID and verify 55-minute expiry purges stale ad
        fakeAdUnitId = AdMobConfig.TEST_INTERSTITIAL_UNIT_ID
        assertTrue(controller.preloadIfEligible(activity))
        fakeLoader.completeLastLoadSuccess(FakeLoadedHandle())
        assertTrue(controller.state.value.isAdReady)

        fakeClockMs += 55L * 60L * 1000L + 1L
        var starts = 0
        val outcome = controller.showIfReadyAndContinue(activity, InterstitialEligibilityContext()) { starts++ }
        assertEquals(InterstitialDispatchOutcome.CONTINUED_IMMEDIATELY, outcome)
        assertEquals(InterstitialBlockReason.NO_AD_READY, controller.state.value.lastBlockReason)
        assertEquals(1, starts)
    }

    @Test
    fun adMobConfigUsesOfficialTestInterstitialAndKeepsProdBlankUntilConfigured() {
        assertEquals("ca-app-pub-3940256099942544/1033173712", AdMobConfig.TEST_INTERSTITIAL_UNIT_ID)
        assertEquals("", AdMobConfig.PROD_INTERSTITIAL_UNIT_ID)
    }

    private class FakeInterstitialLoader : InterstitialAdLoader {
        var loadCalls = 0
        private var lastOnLoaded: ((LoadedInterstitialHandle) -> Unit)? = null
        private var lastOnFailed: ((Int, String, String) -> Unit)? = null

        override fun load(
            context: Context,
            adUnitId: String,
            adRequest: AdRequest,
            onLoaded: (LoadedInterstitialHandle) -> Unit,
            onFailed: (errorCode: Int, message: String, domain: String) -> Unit
        ) {
            loadCalls++
            lastOnLoaded = onLoaded
            lastOnFailed = onFailed
        }

        fun completeLastLoadSuccess(handle: LoadedInterstitialHandle) {
            lastOnLoaded?.invoke(handle)
        }

        fun completeLastLoadFailure(code: Int, message: String, domain: String) {
            lastOnFailed?.invoke(code, message, domain)
        }
    }

    private class FakeLoadedHandle(
        private val throwOnShow: Throwable? = null
    ) : LoadedInterstitialHandle {
        var showCalls = 0
        private var onShowedCb: (() -> Unit)? = null
        private var onDismissedCb: (() -> Unit)? = null
        private var onFailedCb: ((Int, String) -> Unit)? = null

        override fun show(
            activity: Activity,
            onShowed: () -> Unit,
            onDismissed: () -> Unit,
            onFailedToShow: (errorCode: Int, message: String) -> Unit
        ) {
            showCalls++
            onShowedCb = onShowed
            onDismissedCb = onDismissed
            onFailedCb = onFailedToShow
            throwOnShow?.let { throw it }
        }

        fun triggerShowed() {
            onShowedCb?.invoke()
        }

        fun triggerDismissed() {
            onDismissedCb?.invoke()
        }

        fun triggerFailedToShow(code: Int, message: String) {
            onFailedCb?.invoke(code, message)
        }
    }

    private class FakeTimeoutScheduler : InterstitialTimeoutScheduler {
        private val pending = mutableListOf<() -> Unit>()

        override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
            pending.add(action)
            return { pending.remove(action) }
        }

        fun fireAllPending() {
            val snapshot = pending.toList()
            pending.clear()
            snapshot.forEach { it() }
        }
    }
}
