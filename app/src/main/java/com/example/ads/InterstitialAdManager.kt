package com.example.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import com.example.data.ProtectionSeverity
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Snapshot of runtime conditions evaluated before loading or showing a pre-session interstitial ad.
 */
data class InterstitialEligibilityContext(
    val isPremium: Boolean = false,
    val isGamingSessionActive: Boolean = false,
    val isAutopilotSessionActive: Boolean = false,
    val isBenchmarking: Boolean = false,
    val isNoHudSessionActive: Boolean = false,
    val isOverlayHudRunning: Boolean = false,
    val isRestoringSession: Boolean = false,
    val isPermissionOrDialogActive: Boolean = false,
    val isAppInForeground: Boolean = true,
    val thermalSeverity: ProtectionSeverity = ProtectionSeverity.SAFE
)

enum class InterstitialBlockReason {
    ELIGIBLE,
    AD_UNIT_NOT_CONFIGURED,
    PRO_ENTITLED,
    CONSENT_NOT_GRANTED,
    SDK_NOT_INITIALIZED,
    OFFLINE,
    APP_NOT_IN_FOREGROUND,
    SESSION_ALREADY_ACTIVE,
    OVERLAY_HUD_RUNNING,
    NO_HUD_SESSION_ACTIVE,
    SESSION_RESTORING,
    PERMISSION_OR_DIALOG_ACTIVE,
    THERMAL_ALERT_ACTIVE,
    FREQUENCY_CAPPED,
    ALREADY_SHOWING,
    NO_AD_READY
}

enum class InterstitialDispatchOutcome {
    SHOWN_AND_AWAITING_DISMISSAL,
    CONTINUED_IMMEDIATELY,
    IGNORED_DUPLICATE_TAP
}

data class InterstitialAdState(
    val loadStatus: AdLoadStatus = AdLoadStatus.IDLE,
    val isAdReady: Boolean = false,
    val isShowing: Boolean = false,
    val isAppInForeground: Boolean = true,
    val lastBlockReason: InterstitialBlockReason? = null,
    val lastErrorCode: Int? = null,
    val lastErrorMessage: String? = null,
    val totalImpressions: Int = 0,
    val totalLoadAttempts: Int = 0,
    val totalLoadFailures: Int = 0,
    val lastShownElapsedMs: Long = 0L
)

/**
 * Minimal handle wrapping a loaded interstitial advertisement so real Google Mobile Ads
 * instances and deterministic unit-test doubles share the exact same presentation pipeline.
 */
interface LoadedInterstitialHandle {
    fun show(
        activity: Activity,
        onShowed: () -> Unit,
        onDismissed: () -> Unit,
        onFailedToShow: (errorCode: Int, message: String) -> Unit
    )
}

/**
 * Asynchronous interstitial ad loader abstraction backed by Google Mobile Ads SDK.
 */
interface InterstitialAdLoader {
    fun load(
        context: Context,
        adUnitId: String,
        adRequest: AdRequest,
        onLoaded: (LoadedInterstitialHandle) -> Unit,
        onFailed: (errorCode: Int, message: String, domain: String) -> Unit
    )
}

/**
 * Real Google Mobile Ads SDK interstitial loader. Never creates fake/simulated ad screens.
 */
object GoogleMobileAdsInterstitialLoader : InterstitialAdLoader {
    override fun load(
        context: Context,
        adUnitId: String,
        adRequest: AdRequest,
        onLoaded: (LoadedInterstitialHandle) -> Unit,
        onFailed: (errorCode: Int, message: String, domain: String) -> Unit
    ) {
        val appContext = context.applicationContext
        val invokeLoad = {
            try {
                InterstitialAd.load(
                    appContext,
                    adUnitId,
                    adRequest,
                    object : InterstitialAdLoadCallback() {
                        override fun onAdLoaded(ad: InterstitialAd) {
                            onLoaded(GoogleInterstitialHandle(ad))
                        }

                        override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                            onFailed(loadAdError.code, loadAdError.message, loadAdError.domain)
                        }
                    }
                )
            } catch (t: Throwable) {
                onFailed(-1, t.message ?: "Interstitial load exception", "local")
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            invokeLoad()
        } else {
            Handler(Looper.getMainLooper()).post(invokeLoad)
        }
    }
}

private class GoogleInterstitialHandle(
    private val interstitialAd: InterstitialAd
) : LoadedInterstitialHandle {
    override fun show(
        activity: Activity,
        onShowed: () -> Unit,
        onDismissed: () -> Unit,
        onFailedToShow: (errorCode: Int, message: String) -> Unit
    ) {
        interstitialAd.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                onShowed()
            }

            override fun onAdDismissedFullScreenContent() {
                interstitialAd.fullScreenContentCallback = null
                onDismissed()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                interstitialAd.fullScreenContentCallback = null
                onFailedToShow(adError.code, adError.message)
            }
        }
        interstitialAd.show(activity)
    }
}

/**
 * Lightweight timeout scheduler abstraction so load/show watchdog timeouts never block
 * the main thread and can be tested deterministically without sleeping.
 */
interface InterstitialTimeoutScheduler {
    fun schedule(delayMs: Long, action: () -> Unit): () -> Unit
}

object MainLooperTimeoutScheduler : InterstitialTimeoutScheduler {
    private val handler = Handler(Looper.getMainLooper())

    override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
        val runnable = Runnable { action() }
        handler.postDelayed(runnable, delayMs)
        return { handler.removeCallbacks(runnable) }
    }
}

/**
 * Guarantees that the original Start Session continuation executes at most once across
 * dismissal, failure, timeout, exception, and lifecycle callbacks.
 */
internal class OnceContinuation(private val block: () -> Unit) {
    private val executed = AtomicBoolean(false)

    val hasExecuted: Boolean
        get() = executed.get()

    fun invokeOnce(): Boolean {
        if (executed.compareAndSet(false, true)) {
            block()
            return true
        }
        return false
    }
}

/**
 * Centralized, lifecycle-aware manager for pre-session full-screen interstitial ads.
 *
 * Separates:
 * 1. Eligibility evaluation ([evaluateEligibility])
 * 2. Background asynchronous preloading ([preloadIfEligible])
 * 3. Safe full-screen presentation with watchdog timeout ([showIfReadyAndContinue])
 * 4. Atomic exactly-once continuation of the original Start Session action ([OnceContinuation])
 *
 * Strictly uses the existing Google Mobile Ads SDK (`GoogleAdMobManager` consent & network state),
 * never displays fake/simulated ads, never blocks the main thread, and never displays ads during
 * active gameplay, over Adaptive HUD 2.0, inside active No-HUD sessions, during session
 * restoration, or over permission dialogs.
 */
open class InterstitialAdController(
    private val adManager: AdManager = GoogleAdMobManager,
    private val loader: InterstitialAdLoader = GoogleMobileAdsInterstitialLoader,
    private val adUnitIdProvider: () -> String = { AdMobConfig.currentInterstitialAdUnitId },
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val scheduler: InterstitialTimeoutScheduler = MainLooperTimeoutScheduler,
    val minIntervalBetweenAdsMs: Long = DEFAULT_MIN_INTERVAL_MS,
    val maxAdsPerHour: Int = DEFAULT_MAX_PER_HOUR,
    val adExpiryMs: Long = DEFAULT_AD_EXPIRY_MS,
    val loadTimeoutMs: Long = DEFAULT_LOAD_TIMEOUT_MS,
    val loadFailureBackoffMs: Long = DEFAULT_FAILURE_BACKOFF_MS,
    val showCallbackTimeoutMs: Long = DEFAULT_SHOW_CALLBACK_TIMEOUT_MS
) {
    private val lock = Any()
    private val _state = MutableStateFlow(InterstitialAdState())
    val state: StateFlow<InterstitialAdState> = _state.asStateFlow()

    private var loadedAd: LoadedInterstitialHandle? = null
    private var loadedAtElapsedMs: Long = 0L
    private var isLoading: Boolean = false
    private var activeLoadToken: Long = 0L
    private var cancelLoadTimeout: (() -> Unit)? = null
    private var lastLoadFailureElapsedMs: Long = Long.MIN_VALUE

    private var isShowingAd: Boolean = false
    private var hasAdEnteredFullScreen: Boolean = false
    private var activeContinuation: OnceContinuation? = null
    private var cancelShowTimeout: (() -> Unit)? = null

    private var isAppForegrounded: Boolean = true
    private var lastShownElapsedMs: Long = Long.MIN_VALUE
    private val hourlyImpressionTimestamps = ArrayDeque<Long>()

    /**
     * Updates foreground state from Activity lifecycle callbacks.
     * If the app is backgrounded while a load is in flight, the load result is ignored or held
     * safely without ever presenting an ad in the background.
     */
    fun onAppForegrounded() {
        synchronized(lock) {
            isAppForegrounded = true
        }
        _state.update { it.copy(isAppInForeground = true) }
    }

    fun onNetworkRecovered() {
        val lastCode = _state.value.lastErrorCode
        if (lastCode == AdRequest.ERROR_CODE_NETWORK_ERROR || lastCode == -2) {
            synchronized(lock) {
                lastLoadFailureElapsedMs = Long.MIN_VALUE
            }
        }
    }

    fun onAppBackgrounded() {
        synchronized(lock) {
            isAppForegrounded = false
            // If a preload was in progress while leaving the app, invalidate that in-flight token
            // so stale/late background callbacks cannot surface or occupy loading state.
            if (isLoading) {
                activeLoadToken++
                isLoading = false
                cancelLoadTimeout?.invoke()
                cancelLoadTimeout = null
            }
        }
        _state.update {
            it.copy(
                isAppInForeground = false,
                loadStatus = if (loadedAd != null) AdLoadStatus.LOADED else AdLoadStatus.IDLE
            )
        }
    }

    /**
     * Pure eligibility check for whether a pre-session interstitial may be displayed right now.
     * Does NOT check whether an ad is currently loaded when [requireLoadedAd] is false (preload check).
     */
    fun evaluateEligibility(
        context: InterstitialEligibilityContext,
        requireLoadedAd: Boolean = true
    ): InterstitialBlockReason {
        val now = clockMs()
        val sdkState = adManager.adState.value
        val unitId = adUnitIdProvider().trim()

        if (unitId.isEmpty()) return InterstitialBlockReason.AD_UNIT_NOT_CONFIGURED
        if (context.isPremium) return InterstitialBlockReason.PRO_ENTITLED
        if (!sdkState.canRequestAds) return InterstitialBlockReason.CONSENT_NOT_GRANTED
        if (!sdkState.isSdkInitialized) return InterstitialBlockReason.SDK_NOT_INITIALIZED
        if (!sdkState.isNetworkAvailable) return InterstitialBlockReason.OFFLINE

        val foreground = synchronized(lock) { isAppForegrounded } &&
            context.isAppInForeground &&
            sdkState.isAppInForeground &&
            !sdkState.isAnotherAppInForeground
        if (!foreground) return InterstitialBlockReason.APP_NOT_IN_FOREGROUND

        if (context.isOverlayHudRunning) return InterstitialBlockReason.OVERLAY_HUD_RUNNING
        if (context.isNoHudSessionActive) return InterstitialBlockReason.NO_HUD_SESSION_ACTIVE
        if (context.isGamingSessionActive || context.isAutopilotSessionActive || context.isBenchmarking) {
            return InterstitialBlockReason.SESSION_ALREADY_ACTIVE
        }
        if (context.isRestoringSession) return InterstitialBlockReason.SESSION_RESTORING
        if (context.isPermissionOrDialogActive) return InterstitialBlockReason.PERMISSION_OR_DIALOG_ACTIVE
        if (context.thermalSeverity == ProtectionSeverity.WARNING ||
            context.thermalSeverity == ProtectionSeverity.CRITICAL
        ) {
            return InterstitialBlockReason.THERMAL_ALERT_ACTIVE
        }

        synchronized(lock) {
            if (isShowingAd) return InterstitialBlockReason.ALREADY_SHOWING
            if (isFrequencyCappedLocked(now)) return InterstitialBlockReason.FREQUENCY_CAPPED
            if (requireLoadedAd) {
                purgeExpiredAdLocked(now)
                if (loadedAd == null) return InterstitialBlockReason.NO_AD_READY
            }
        }
        return InterstitialBlockReason.ELIGIBLE
    }

    /**
     * Asynchronously preloads a single interstitial ad when eligible, idle, and not in backoff.
     * Never blocks the calling thread.
     */
    fun preloadIfEligible(
        context: Context,
        eligibilityContext: InterstitialEligibilityContext = InterstitialEligibilityContext()
    ): Boolean {
        val reason = evaluateEligibility(eligibilityContext, requireLoadedAd = false)
        if (reason != InterstitialBlockReason.ELIGIBLE && reason != InterstitialBlockReason.FREQUENCY_CAPPED) {
            return false
        }

        val now = clockMs()
        val unitId = adUnitIdProvider().trim()
        val token: Long

        synchronized(lock) {
            purgeExpiredAdLocked(now)
            if (loadedAd != null || isLoading || isShowingAd) return false
            if (lastLoadFailureElapsedMs != Long.MIN_VALUE &&
                now - lastLoadFailureElapsedMs < loadFailureBackoffMs
            ) {
                return false
            }
            isLoading = true
            token = ++activeLoadToken
            cancelLoadTimeout?.invoke()
            cancelLoadTimeout = scheduler.schedule(loadTimeoutMs) {
                handleLoadTimeout(token)
            }
        }

        _state.update {
            it.copy(
                loadStatus = AdLoadStatus.LOADING,
                totalLoadAttempts = it.totalLoadAttempts + 1
            )
        }

        val request = adManager.buildAdRequest()
        loader.load(
            context = context.applicationContext,
            adUnitId = unitId,
            adRequest = request,
            onLoaded = { handle ->
                handleLoadSuccess(token, handle)
            },
            onFailed = { code, message, domain ->
                handleLoadFailure(token, code, message, domain)
            }
        )
        return true
    }

    /**
     * Checks if an eligible interstitial ad is already loaded when the user taps Start Session:
     * - If currently showing an interstitial or waiting on its continuation, ignores the duplicate tap.
     * - If an eligible preloaded ad is ready and [activity] is valid, presents it and invokes
     *   [onContinue] exactly once after dismissal or presentation failure/timeout.
     * - Otherwise invokes [onContinue] immediately once without blocking, and opportunistically
     *   preloads an ad for a future eligible session.
     */
    fun showIfReadyAndContinue(
        activity: Activity,
        eligibilityContext: InterstitialEligibilityContext,
        onContinue: () -> Unit
    ): InterstitialDispatchOutcome {
        val now = clockMs()
        val adToShow: LoadedInterstitialHandle
        val continuation: OnceContinuation

        synchronized(lock) {
            if (isShowingAd) {
                _state.update { it.copy(lastBlockReason = InterstitialBlockReason.ALREADY_SHOWING) }
                return InterstitialDispatchOutcome.IGNORED_DUPLICATE_TAP
            }
        }

        val eligibility = evaluateEligibility(eligibilityContext, requireLoadedAd = true)
        if (eligibility != InterstitialBlockReason.ELIGIBLE ||
            activity.isFinishing ||
            activity.isDestroyed
        ) {
            val effectiveReason = if (eligibility != InterstitialBlockReason.ELIGIBLE) {
                eligibility
            } else {
                InterstitialBlockReason.APP_NOT_IN_FOREGROUND
            }
            _state.update { it.copy(lastBlockReason = effectiveReason) }
            OnceContinuation(onContinue).invokeOnce()
            if (effectiveReason == InterstitialBlockReason.NO_AD_READY) {
                preloadIfEligible(activity.applicationContext, eligibilityContext)
            }
            return InterstitialDispatchOutcome.CONTINUED_IMMEDIATELY
        }

        synchronized(lock) {
            if (isShowingAd) {
                return InterstitialDispatchOutcome.IGNORED_DUPLICATE_TAP
            }
            purgeExpiredAdLocked(now)
            val candidate = loadedAd
            if (candidate == null) {
                _state.update {
                    it.copy(
                        isAdReady = false,
                        loadStatus = AdLoadStatus.IDLE,
                        lastBlockReason = InterstitialBlockReason.NO_AD_READY
                    )
                }
                OnceContinuation(onContinue).invokeOnce()
                return InterstitialDispatchOutcome.CONTINUED_IMMEDIATELY
            }
            adToShow = candidate
            loadedAd = null
            loadedAtElapsedMs = 0L
            isShowingAd = true
            hasAdEnteredFullScreen = false
            continuation = OnceContinuation(onContinue)
            activeContinuation = continuation
            cancelShowTimeout?.invoke()
            cancelShowTimeout = scheduler.schedule(showCallbackTimeoutMs) {
                val shouldAbort = synchronized(lock) {
                    isShowingAd && !hasAdEnteredFullScreen && activeContinuation === continuation
                }
                if (shouldAbort) {
                    finishPresentationAndContinue(
                        continuation = continuation,
                        preloadContext = null,
                        eligibilityForPreload = null,
                        errorCode = -2,
                        errorMessage = "Interstitial show callback timed out"
                    )
                }
            }
        }

        _state.update {
            it.copy(
                isAdReady = false,
                isShowing = true,
                loadStatus = AdLoadStatus.IDLE,
                lastBlockReason = InterstitialBlockReason.ELIGIBLE
            )
        }

        val appContext = activity.applicationContext
        try {
            adToShow.show(
                activity = activity,
                onShowed = {
                    val shownAt = clockMs()
                    synchronized(lock) {
                        if (activeContinuation === continuation) {
                            hasAdEnteredFullScreen = true
                            cancelShowTimeout?.invoke()
                            cancelShowTimeout = null
                            recordImpressionLocked(shownAt)
                        }
                    }
                    _state.update {
                        it.copy(
                            totalImpressions = it.totalImpressions + 1,
                            lastShownElapsedMs = shownAt
                        )
                    }
                },
                onDismissed = {
                    finishPresentationAndContinue(
                        continuation = continuation,
                        preloadContext = appContext,
                        eligibilityForPreload = eligibilityContext,
                        errorCode = null,
                        errorMessage = null
                    )
                },
                onFailedToShow = { code, message ->
                    finishPresentationAndContinue(
                        continuation = continuation,
                        preloadContext = appContext,
                        eligibilityForPreload = eligibilityContext,
                        errorCode = code,
                        errorMessage = message
                    )
                }
            )
        } catch (t: Throwable) {
            finishPresentationAndContinue(
                continuation = continuation,
                preloadContext = null,
                eligibilityForPreload = null,
                errorCode = -1,
                errorMessage = t.message ?: "Interstitial show exception"
            )
        }
        return InterstitialDispatchOutcome.SHOWN_AND_AWAITING_DISMISSAL
    }

    /**
     * Releases a cached interstitial ad (e.g., if user upgrades to Pro or test resets state).
     */
    fun clearLoadedAd() {
        synchronized(lock) {
            loadedAd = null
            loadedAtElapsedMs = 0L
            activeLoadToken++
            isLoading = false
            cancelLoadTimeout?.invoke()
            cancelLoadTimeout = null
        }
        _state.update { it.copy(isAdReady = false, loadStatus = AdLoadStatus.IDLE) }
    }

    @VisibleForTesting
    internal fun resetForTesting() {
        synchronized(lock) {
            loadedAd = null
            loadedAtElapsedMs = 0L
            isLoading = false
            activeLoadToken = 0L
            cancelLoadTimeout?.invoke()
            cancelLoadTimeout = null
            lastLoadFailureElapsedMs = Long.MIN_VALUE
            isShowingAd = false
            hasAdEnteredFullScreen = false
            activeContinuation = null
            cancelShowTimeout?.invoke()
            cancelShowTimeout = null
            isAppForegrounded = true
            lastShownElapsedMs = Long.MIN_VALUE
            hourlyImpressionTimestamps.clear()
        }
        _state.value = InterstitialAdState()
    }

    private fun handleLoadSuccess(token: Long, handle: LoadedInterstitialHandle) {
        val now = clockMs()
        val accepted = synchronized(lock) {
            if (token != activeLoadToken || !isLoading || !isAppForegrounded) {
                false
            } else {
                isLoading = false
                cancelLoadTimeout?.invoke()
                cancelLoadTimeout = null
                loadedAd = handle
                loadedAtElapsedMs = now
                lastLoadFailureElapsedMs = Long.MIN_VALUE
                true
            }
        }
        if (accepted) {
            _state.update {
                it.copy(
                    loadStatus = AdLoadStatus.LOADED,
                    isAdReady = true,
                    lastErrorCode = null,
                    lastErrorMessage = null
                )
            }
        }
    }

    private fun handleLoadFailure(token: Long, code: Int, message: String, domain: String) {
        val now = clockMs()
        val matched = synchronized(lock) {
            if (token != activeLoadToken || !isLoading) {
                false
            } else {
                isLoading = false
                cancelLoadTimeout?.invoke()
                cancelLoadTimeout = null
                lastLoadFailureElapsedMs = now
                true
            }
        }
        if (matched) {
            val (status, classifiedMessage) = classifyAdError(code, message, domain)
            _state.update {
                it.copy(
                    loadStatus = status,
                    isAdReady = false,
                    lastErrorCode = code,
                    lastErrorMessage = classifiedMessage,
                    totalLoadFailures = it.totalLoadFailures + 1
                )
            }
        }
    }

    private fun handleLoadTimeout(token: Long) {
        val now = clockMs()
        val matched = synchronized(lock) {
            if (token != activeLoadToken || !isLoading) {
                false
            } else {
                activeLoadToken++
                isLoading = false
                cancelLoadTimeout = null
                lastLoadFailureElapsedMs = now
                true
            }
        }
        if (matched) {
            _state.update {
                it.copy(
                    loadStatus = AdLoadStatus.FAILED,
                    isAdReady = false,
                    lastErrorCode = -2,
                    lastErrorMessage = "Interstitial preload timed out",
                    totalLoadFailures = it.totalLoadFailures + 1
                )
            }
        }
    }

    private fun finishPresentationAndContinue(
        continuation: OnceContinuation,
        preloadContext: Context?,
        eligibilityForPreload: InterstitialEligibilityContext?,
        errorCode: Int?,
        errorMessage: String?
    ) {
        synchronized(lock) {
            if (activeContinuation === continuation) {
                isShowingAd = false
                hasAdEnteredFullScreen = false
                activeContinuation = null
                cancelShowTimeout?.invoke()
                cancelShowTimeout = null
            }
        }
        _state.update {
            it.copy(
                isShowing = false,
                lastErrorCode = errorCode ?: it.lastErrorCode,
                lastErrorMessage = errorMessage ?: it.lastErrorMessage
            )
        }
        continuation.invokeOnce()
        // Do not preload immediately here: onContinue() has just launched a gaming session,
        // and idle preloading is handled safely on ON_RESUME / SDK-ready when no session is active.
        @Suppress("UNUSED_EXPRESSION")
        preloadContext
        @Suppress("UNUSED_EXPRESSION")
        eligibilityForPreload
    }

    private fun purgeExpiredAdLocked(now: Long) {
        if (loadedAd != null && now - loadedAtElapsedMs >= adExpiryMs) {
            loadedAd = null
            loadedAtElapsedMs = 0L
        }
    }

    private fun isFrequencyCappedLocked(now: Long): Boolean {
        if (lastShownElapsedMs != Long.MIN_VALUE && now - lastShownElapsedMs < minIntervalBetweenAdsMs) {
            return true
        }
        while (hourlyImpressionTimestamps.isNotEmpty()) {
            val oldest = hourlyImpressionTimestamps.peekFirst() ?: break
            if (now - oldest >= ONE_HOUR_MS) {
                hourlyImpressionTimestamps.removeFirst()
            } else {
                break
            }
        }
        return hourlyImpressionTimestamps.size >= maxAdsPerHour
    }

    private fun recordImpressionLocked(now: Long) {
        lastShownElapsedMs = now
        while (hourlyImpressionTimestamps.isNotEmpty()) {
            val oldest = hourlyImpressionTimestamps.peekFirst() ?: break
            if (now - oldest >= ONE_HOUR_MS) {
                hourlyImpressionTimestamps.removeFirst()
            } else {
                break
            }
        }
        hourlyImpressionTimestamps.addLast(now)
    }

    companion object {
        const val DEFAULT_MIN_INTERVAL_MS: Long = 180_000L // 3 minutes between interstitials
        const val DEFAULT_MAX_PER_HOUR: Int = 4
        const val DEFAULT_AD_EXPIRY_MS: Long = 55L * 60L * 1000L // 55 minutes (under AdMob 1h TTL)
        const val DEFAULT_LOAD_TIMEOUT_MS: Long = 8_000L
        const val DEFAULT_FAILURE_BACKOFF_MS: Long = 60_000L
        const val DEFAULT_SHOW_CALLBACK_TIMEOUT_MS: Long = 2_500L
        private const val ONE_HOUR_MS: Long = 60L * 60L * 1000L
    }
}

/**
 * App-wide singleton interstitial manager wired to the existing [GoogleAdMobManager].
 */
object InterstitialAdManager : InterstitialAdController()
