package com.example.ui.components

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button as AndroidButton
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ads.*
import com.example.ui.theme.*
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.nativead.AdChoicesView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean

private const val ZEROX_ADS_TAG = "ZeroXAds"
private const val AD_LOAD_TIMEOUT_MS = 25_000L
private const val BACKGROUND_REFRESH_RESUME_THRESHOLD_MS = 60_000L

/**
 * Propagates active gaming slider / floating overlay state to all Banner and Native placements
 * without modifying screen signatures or creating a competing ad suppression system.
 */
val LocalAdOverlaySuppressed = compositionLocalOf { false }

private class BannerTouchGateContainer(
    context: Context,
    val adView: AdView
) : FrameLayout(context) {
    var allowTouches: Boolean = false

    init {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        addView(
            adView,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        )
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        return if (allowTouches) super.dispatchTouchEvent(ev) else false
    }
}

internal fun <T> resolveLoadedNativeAdForState(
    isDisposed: AtomicBoolean,
    currentAd: T?,
    incomingAd: T,
    destroyAd: (T) -> Unit
): T? {
    if (isDisposed.get()) {
        try {
            destroyAd(incomingAd)
        } catch (_: Throwable) {}
        return null
    }
    if (currentAd != null) {
        try {
            destroyAd(currentAd)
        } catch (_: Throwable) {}
    }
    return incomingAd
}

internal fun destroyBannerAdViewOnce(
    view: AdView?,
    destroyedViews: MutableSet<AdView>,
    onCleared: (AdView) -> Unit = {},
    destroyAction: (AdView) -> Unit = { it.destroy() }
): Boolean {
    if (view == null) return false
    if (!destroyedViews.add(view)) return false
    onCleared(view)
    try {
        destroyAction(view)
    } catch (_: Throwable) {}
    return true
}

/**
 * Anchored adaptive Google AdMob banner slot.
 * Computes adaptive width directly from measured BoxWithConstraints container bounds so AdView
 * never overflows padded containers, ties pause/resume/destroy to lifecycle, keeps lightweight
 * banners active across Free and Pro plans, and stays hidden for offline state, unconsented
 * state, overlays, active gameplay, and active tools.
 */
@Composable
fun AdMobAdaptiveBannerSlot(
    visibilityContext: AdVisibilityContext,
    adUnitId: String = AdMobConfig.currentBannerAdUnitId,
    adManager: AdManager = GoogleAdMobManager,
    testTagName: String = "admob_banner_slot",
    onBannerVisibleChanged: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isInspectionMode = LocalInspectionMode.current
    val adState by adManager.adState.collectAsState()

    LaunchedEffect(context) {
        adManager.refreshNetworkStatus(context)
    }

    var isLifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var previousNetworkAvailable by remember { mutableStateOf(adState.isNetworkAvailable) }
    val effectiveVisibilityContext = remember(visibilityContext, isLifecycleStarted) {
        if (!isLifecycleStarted && visibilityContext.isAppInForeground) {
            visibilityContext.copy(isAppInForeground = false)
        } else {
            visibilityContext
        }
    }

    val suppressionReason = remember(adState, effectiveVisibilityContext) {
        adManager.explainCannotDisplayReason(effectiveVisibilityContext)
    }
    val canShow = suppressionReason == null

    LaunchedEffect(suppressionReason, visibilityContext.location) {
        if (!isInspectionMode) {
            adManager.recordPlacementSuppression(visibilityContext.location, suppressionReason)
            if (suppressionReason != null) {
                Log.w(ZEROX_ADS_TAG, "Banner suppressed: location=${visibilityContext.location}, reason=$suppressionReason")
            } else {
                Log.i(ZEROX_ADS_TAG, "Banner eligible: location=${visibilityContext.location}")
            }
        }
    }

    if (isInspectionMode) {
        LaunchedEffect(Unit) { onBannerVisibleChanged?.invoke(false) }
        return
    }

    var localLoadStatus by remember(adUnitId, visibilityContext.location) {
        mutableStateOf(AdLoadStatus.IDLE)
    }
    var lastErrorCode by remember(adUnitId, visibilityContext.location) {
        mutableStateOf<Int?>(null)
    }
    var consecutiveFailures by remember(adUnitId, visibilityContext.location) {
        mutableIntStateOf(0)
    }
    var hasIssuedInitialLoad by remember(adUnitId, visibilityContext.location) {
        mutableStateOf(false)
    }
    var hasEverLoadedAd by remember(adUnitId, visibilityContext.location) {
        mutableStateOf(false)
    }
    var hasBackgroundRefreshFailure by remember(adUnitId, visibilityContext.location) {
        mutableStateOf(false)
    }
    var pendingInPlaceRefresh by remember(adUnitId, visibilityContext.location) {
        mutableStateOf(false)
    }
    var isRefreshInFlight by remember(adUnitId, visibilityContext.location) {
        mutableStateOf(false)
    }
    var inFlightStartedElapsedMs by remember(adUnitId, visibilityContext.location) {
        mutableLongStateOf(0L)
    }
    var suppressedOrPausedAtElapsedMs by remember(adUnitId, visibilityContext.location) {
        mutableLongStateOf(0L)
    }
    var backgroundPausedAtElapsedMs by remember(adUnitId, visibilityContext.location) {
        mutableLongStateOf(0L)
    }
    var lastRecoveryResetElapsedMs by remember(adUnitId, visibilityContext.location) {
        mutableLongStateOf(0L)
    }
    var lastLoadedElapsedMs by remember(adUnitId, visibilityContext.location) {
        mutableLongStateOf(0L)
    }
    var isProactiveWakeRefresh by remember(adUnitId, visibilityContext.location) {
        mutableStateOf(false)
    }
    var pendingLongPauseRefreshOnResume by remember(adUnitId, visibilityContext.location) {
        mutableStateOf(false)
    }
    var layoutSyncEpoch by remember(adUnitId, visibilityContext.location) {
        mutableIntStateOf(0)
    }
    var activeAdView by remember(adUnitId, visibilityContext.location) { mutableStateOf<AdView?>(null) }
    var previousCanShow by remember { mutableStateOf(canShow) }
    var previousRecoveryEpoch by remember { mutableIntStateOf(adState.recoveryEpoch) }
    val requestTracker = remember(adUnitId, visibilityContext.location) { AdRequestOutcomeTracker() }
    val destroyedBannerViews = remember(adUnitId, visibilityContext.location) {
        java.util.Collections.synchronizedSet(
            java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AdView, Boolean>())
        )
    }

    fun destroyBannerOnce(view: AdView?) {
        destroyBannerAdViewOnce(
            view = view,
            destroyedViews = destroyedBannerViews,
            onCleared = { cleared -> if (activeAdView === cleared) activeAdView = null }
        )
    }

    fun prepareBannerViewForRequest(view: AdView) {
        try {
            if (view.visibility != View.VISIBLE) {
                view.visibility = View.VISIBLE
            }
            if (isLifecycleStarted && canShow) {
                view.resume()
            }
            layoutSyncEpoch += 1
            view.requestLayout()
            view.invalidate()
        } catch (_: Throwable) {}
    }

    fun tryResetRetryForRecovery(
        triggerName: String,
        bypassCooldown: Boolean = false,
        forceRefreshIfStaleLoaded: Boolean = false
    ) {
        val now = android.os.SystemClock.elapsedRealtime()
        val hasLiveLoadedAd = hasEverLoadedAd && localLoadStatus == AdLoadStatus.LOADED
        val isCreativeExpired = hasLiveLoadedAd &&
            lastLoadedElapsedMs > 0L &&
            (now - lastLoadedElapsedMs) >= AdRetryPolicy.AD_CREATIVE_TTL_MS
        val effectiveForceRefresh = forceRefreshIfStaleLoaded || isCreativeExpired
        val isStaleInFlight = ((!hasLiveLoadedAd && localLoadStatus == AdLoadStatus.LOADING) || isRefreshInFlight) &&
            inFlightStartedElapsedMs > 0L &&
            (now - inFlightStartedElapsedMs) >= AD_LOAD_TIMEOUT_MS
        if (hasLiveLoadedAd && (pendingInPlaceRefresh || (isRefreshInFlight && !isStaleInFlight))) {
            return
        }
        val isStuckIdle = !hasLiveLoadedAd &&
            localLoadStatus == AdLoadStatus.IDLE &&
            hasIssuedInitialLoad
        if (!isStuckIdle && !AdRetryPolicy.shouldResetForRecoveryTrigger(
                status = localLoadStatus,
                errorCode = lastErrorCode,
                hasLiveLoadedAd = hasLiveLoadedAd,
                hasBackgroundRefreshFailure = hasBackgroundRefreshFailure,
                isStaleInFlight = isStaleInFlight,
                forceRefreshAfterLongPause = effectiveForceRefresh
            )
        ) {
            return
        }
        if (!bypassCooldown && lastRecoveryResetElapsedMs > 0L &&
            now - lastRecoveryResetElapsedMs < AdRetryPolicy.MIN_RECOVERY_RETRY_GAP_MS
        ) {
            return
        }
        lastRecoveryResetElapsedMs = now
        Log.w(
            ZEROX_ADS_TAG,
            "Banner $triggerName retry reset: location=${visibilityContext.location}, liveLoaded=$hasLiveLoadedAd, stale=$isStaleInFlight, bgFailure=$hasBackgroundRefreshFailure, longPause=$effectiveForceRefresh, expired=$isCreativeExpired"
        )
        if (hasLiveLoadedAd) {
            if (isRefreshInFlight) {
                requestTracker.invalidatePending()
                isRefreshInFlight = false
            }
            isProactiveWakeRefresh = !hasBackgroundRefreshFailure && effectiveForceRefresh
            consecutiveFailures = 0
            hasBackgroundRefreshFailure = false
            pendingInPlaceRefresh = true
        } else {
            if (localLoadStatus == AdLoadStatus.LOADING) {
                requestTracker.invalidatePending()
            }
            isProactiveWakeRefresh = false
            consecutiveFailures = 0
            hasIssuedInitialLoad = false
            inFlightStartedElapsedMs = 0L
            isRefreshInFlight = false
            pendingInPlaceRefresh = false
            localLoadStatus = AdLoadStatus.IDLE
        }
    }

    DisposableEffect(adUnitId, visibilityContext.location) {
        onDispose {
            onBannerVisibleChanged?.invoke(false)
            destroyBannerOnce(activeAdView)
        }
    }

    // Pause/resume existing AdView during temporary suppression or background; destroy only if consent is revoked
    LaunchedEffect(canShow, adState.canRequestAds, activeAdView, isLifecycleStarted) {
        val adView = activeAdView
        if (!adState.canRequestAds) {
            if (adView != null) {
                destroyBannerOnce(adView)
            }
            hasEverLoadedAd = false
            hasIssuedInitialLoad = false
            hasBackgroundRefreshFailure = false
            isProactiveWakeRefresh = false
            pendingInPlaceRefresh = false
            isRefreshInFlight = false
            inFlightStartedElapsedMs = 0L
            suppressedOrPausedAtElapsedMs = 0L
            backgroundPausedAtElapsedMs = 0L
            lastLoadedElapsedMs = 0L
            consecutiveFailures = 0
            lastErrorCode = null
            layoutSyncEpoch = 0
            requestTracker.reset()
            localLoadStatus = AdLoadStatus.IDLE
            previousCanShow = false
            return@LaunchedEffect
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (!canShow || !isLifecycleStarted) {
            if (suppressedOrPausedAtElapsedMs == 0L) {
                suppressedOrPausedAtElapsedMs = now
            }
            if (adView != null && !destroyedBannerViews.contains(adView)) {
                try { adView.pause() } catch (_: Throwable) {}
            }
        } else {
            val pausedAt = suppressedOrPausedAtElapsedMs
            suppressedOrPausedAtElapsedMs = 0L
            if (pausedAt > 0L &&
                (localLoadStatus == AdLoadStatus.LOADING || isRefreshInFlight) &&
                inFlightStartedElapsedMs > 0L
            ) {
                val totalSinceStart = now - inFlightStartedElapsedMs
                if (totalSinceStart < AD_LOAD_TIMEOUT_MS) {
                    inFlightStartedElapsedMs += (now - pausedAt).coerceAtLeast(0L)
                }
            }
            if (adView != null && !destroyedBannerViews.contains(adView)) {
                try {
                    val desiredVisibility = if (
                        localLoadStatus == AdLoadStatus.LOADED ||
                        localLoadStatus == AdLoadStatus.IDLE ||
                        localLoadStatus == AdLoadStatus.LOADING
                    ) View.VISIBLE else View.GONE
                    if (adView.visibility != desiredVisibility) {
                        adView.visibility = desiredVisibility
                    }
                    adView.resume()
                    layoutSyncEpoch += 1
                    adView.requestLayout()
                    adView.invalidate()
                } catch (_: Throwable) {}
            }
        }
        val becameEligible = !previousCanShow && canShow
        previousCanShow = canShow
        if (becameEligible) {
            val forceLongPause = pendingLongPauseRefreshOnResume
            pendingLongPauseRefreshOnResume = false
            tryResetRetryForRecovery(
                triggerName = "suppression cleared",
                bypassCooldown = true,
                forceRefreshIfStaleLoaded = forceLongPause
            )
        }
    }

    val latestCanShow by rememberUpdatedState(canShow)
    val latestActiveAdView by rememberUpdatedState(activeAdView)
    val latestTryReset by rememberUpdatedState { trigger: String, bypass: Boolean, longPause: Boolean ->
        tryResetRetryForRecovery(
            triggerName = trigger,
            bypassCooldown = bypass,
            forceRefreshIfStaleLoaded = longPause
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            val adView = latestActiveAdView
            when (event) {
                Lifecycle.Event.ON_START -> {
                    isLifecycleStarted = true
                }
                Lifecycle.Event.ON_RESUME -> {
                    isLifecycleStarted = true
                    val now = android.os.SystemClock.elapsedRealtime()
                    val pausedAt = backgroundPausedAtElapsedMs
                    backgroundPausedAtElapsedMs = 0L
                    val wasPaused = pausedAt > 0L
                    val isLongBackgroundPause =
                        wasPaused && (now - pausedAt) >= BACKGROUND_REFRESH_RESUME_THRESHOLD_MS
                    if (latestCanShow && adView != null && !destroyedBannerViews.contains(adView)) {
                        try {
                            if (localLoadStatus == AdLoadStatus.LOADED) {
                                adView.visibility = View.VISIBLE
                            }
                            adView.resume()
                            layoutSyncEpoch += 1
                            adView.requestLayout()
                            adView.invalidate()
                        } catch (_: Throwable) {}
                    }
                    if (latestCanShow) {
                        pendingLongPauseRefreshOnResume = false
                        latestTryReset("ON_RESUME", wasPaused, isLongBackgroundPause)
                    } else if (isLongBackgroundPause) {
                        pendingLongPauseRefreshOnResume = true
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isLifecycleStarted = false
                    if (backgroundPausedAtElapsedMs == 0L) {
                        backgroundPausedAtElapsedMs = android.os.SystemClock.elapsedRealtime()
                    }
                    if (adView != null && !destroyedBannerViews.contains(adView)) {
                        try { adView.pause() } catch (_: Throwable) {}
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    isLifecycleStarted = false
                    if (backgroundPausedAtElapsedMs == 0L) {
                        backgroundPausedAtElapsedMs = android.os.SystemClock.elapsedRealtime()
                    }
                }
                Lifecycle.Event.ON_DESTROY -> {
                    isLifecycleStarted = false
                    isRefreshInFlight = false
                    pendingInPlaceRefresh = false
                    backgroundPausedAtElapsedMs = 0L
                    destroyBannerOnce(adView)
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Automatically retry when connectivity returns after prior failure
    LaunchedEffect(adState.isNetworkAvailable) {
        val reconnected = !previousNetworkAvailable && adState.isNetworkAvailable
        previousNetworkAvailable = adState.isNetworkAvailable
        if (reconnected) {
            tryResetRetryForRecovery("network reconnect", bypassCooldown = true)
        }
    }

    // Respond to manual Refresh Ad Status / SDK recovery signals
    LaunchedEffect(adState.recoveryEpoch) {
        if (adState.recoveryEpoch != previousRecoveryEpoch) {
            previousRecoveryEpoch = adState.recoveryEpoch
            tryResetRetryForRecovery("manual refresh", bypassCooldown = true)
        }
    }

    LaunchedEffect(
        localLoadStatus,
        consecutiveFailures,
        lastErrorCode,
        hasBackgroundRefreshFailure,
        isRefreshInFlight,
        isLifecycleStarted,
        canShow,
        adState.isNetworkAvailable,
        adState.isSdkInitialized,
        activeAdView,
        adUnitId,
        pendingInPlaceRefresh
    ) {
        if (!canShow || !isLifecycleStarted || !adState.isNetworkAvailable || !adState.isSdkInitialized) {
            return@LaunchedEffect
        }
        val currentView = activeAdView ?: return@LaunchedEffect
        if (destroyedBannerViews.contains(currentView)) {
            return@LaunchedEffect
        }

        if (pendingInPlaceRefresh) {
            pendingInPlaceRefresh = false
            hasBackgroundRefreshFailure = false
            isRefreshInFlight = true
            inFlightStartedElapsedMs = android.os.SystemClock.elapsedRealtime()
            requestTracker.beginRequest()
            prepareBannerViewForRequest(currentView)
            Log.w(ZEROX_ADS_TAG, "Banner recovery refresh start: location=${visibilityContext.location}, unit=$adUnitId")
            adManager.loadBannerAd(currentView)
            return@LaunchedEffect
        }

        if (!hasIssuedInitialLoad && localLoadStatus == AdLoadStatus.IDLE) {
            hasIssuedInitialLoad = true
            inFlightStartedElapsedMs = android.os.SystemClock.elapsedRealtime()
            localLoadStatus = AdLoadStatus.LOADING
            requestTracker.beginRequest()
            prepareBannerViewForRequest(currentView)
            Log.w(ZEROX_ADS_TAG, "Banner request start: location=${visibilityContext.location}, unit=$adUnitId, testMode=${AdMobConfig.IS_TEST_MODE}")
            adManager.recordBannerStatus(
                location = visibilityContext.location,
                status = AdLoadStatus.LOADING
            )
            adManager.loadBannerAd(currentView)
            val postLoadState = adManager.adState.value
            val postDiag = postLoadState.diagnosticsFor(visibilityContext.location)
            if (localLoadStatus == AdLoadStatus.LOADING && postDiag.status != AdLoadStatus.LOADING && postDiag.status != AdLoadStatus.IDLE) {
                inFlightStartedElapsedMs = 0L
                if (postDiag.status == AdLoadStatus.LOADED) {
                    hasEverLoadedAd = true
                    hasBackgroundRefreshFailure = false
                    lastLoadedElapsedMs = android.os.SystemClock.elapsedRealtime()
                    layoutSyncEpoch += 1
                }
                localLoadStatus = postDiag.status
            }
            return@LaunchedEffect
        }

        if (isRefreshInFlight) {
            return@LaunchedEffect
        }

        val isRetryingLiveRefreshFailure =
            hasEverLoadedAd && localLoadStatus == AdLoadStatus.LOADED && hasBackgroundRefreshFailure
        val effectiveRetryStatus = if (isRetryingLiveRefreshFailure) {
            if (lastErrorCode == AdRequest.ERROR_CODE_NO_FILL) AdLoadStatus.NO_FILL else AdLoadStatus.FAILED
        } else {
            localLoadStatus
        }

        val retryDelayMs = AdRetryPolicy.computeRetryDelayMs(
            status = effectiveRetryStatus,
            consecutiveFailures = consecutiveFailures,
            errorCode = lastErrorCode
        ) ?: AdRetryPolicy.computeCooldownRecoveryDelayMs(
            status = effectiveRetryStatus,
            consecutiveFailures = consecutiveFailures,
            errorCode = lastErrorCode
        )
        if (retryDelayMs == null) {
            if ((effectiveRetryStatus == AdLoadStatus.NO_FILL || effectiveRetryStatus == AdLoadStatus.FAILED) &&
                consecutiveFailures > AdRetryPolicy.MAX_AUTO_RETRIES
            ) {
                Log.w(ZEROX_ADS_TAG, "Banner recovery cycle cap reached ($consecutiveFailures failures): location=${visibilityContext.location}, lastCode=$lastErrorCode")
            }
            return@LaunchedEffect
        }

        delay(retryDelayMs)

        val viewToReload = activeAdView
        if (canShow &&
            isLifecycleStarted &&
            adState.isSdkInitialized &&
            adManager.refreshNetworkStatus(context) &&
            viewToReload != null &&
            !destroyedBannerViews.contains(viewToReload)
        ) {
            if (hasEverLoadedAd && localLoadStatus == AdLoadStatus.LOADED) {
                hasBackgroundRefreshFailure = false
                isProactiveWakeRefresh = false
                isRefreshInFlight = true
                inFlightStartedElapsedMs = android.os.SystemClock.elapsedRealtime()
                requestTracker.beginRequest()
                prepareBannerViewForRequest(viewToReload)
                Log.w(ZEROX_ADS_TAG, "Banner background refresh retry #$consecutiveFailures: location=${visibilityContext.location}, unit=$adUnitId")
                adManager.loadBannerAd(viewToReload)
            } else {
                isProactiveWakeRefresh = false
                inFlightStartedElapsedMs = android.os.SystemClock.elapsedRealtime()
                localLoadStatus = AdLoadStatus.LOADING
                requestTracker.beginRequest()
                prepareBannerViewForRequest(viewToReload)
                Log.w(ZEROX_ADS_TAG, "Banner retry #$consecutiveFailures: location=${visibilityContext.location}, unit=$adUnitId")
                adManager.recordBannerStatus(
                    location = visibilityContext.location,
                    status = AdLoadStatus.LOADING
                )
                adManager.loadBannerAd(viewToReload)
                val postLoadState = adManager.adState.value
                val postDiag = postLoadState.diagnosticsFor(visibilityContext.location)
                if (localLoadStatus == AdLoadStatus.LOADING && postDiag.status != AdLoadStatus.LOADING && postDiag.status != AdLoadStatus.IDLE) {
                    inFlightStartedElapsedMs = 0L
                    if (postDiag.status == AdLoadStatus.LOADED) {
                        hasEverLoadedAd = true
                        hasBackgroundRefreshFailure = false
                        lastLoadedElapsedMs = android.os.SystemClock.elapsedRealtime()
                        layoutSyncEpoch += 1
                    }
                    localLoadStatus = postDiag.status
                }
            }
        }
    }

    LaunchedEffect(localLoadStatus, isRefreshInFlight, activeAdView, isLifecycleStarted, canShow, inFlightStartedElapsedMs) {
        val watchingRefresh = isRefreshInFlight
        val watchingInitialOrRetry = localLoadStatus == AdLoadStatus.LOADING
        if ((!watchingRefresh && !watchingInitialOrRetry) || activeAdView == null || !isLifecycleStarted || !canShow) {
            return@LaunchedEffect
        }
        val watchedToken = requestTracker.currentToken()
        val startedAt = inFlightStartedElapsedMs
        val elapsed = if (startedAt > 0L) (android.os.SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L) else 0L
        val remainingMs = (AD_LOAD_TIMEOUT_MS - elapsed).coerceAtLeast(0L)
        if (remainingMs > 0L) {
            delay(remainingMs)
        }
        val stillWaiting = (watchingRefresh && isRefreshInFlight) || (watchingInitialOrRetry && localLoadStatus == AdLoadStatus.LOADING)
        if (stillWaiting && requestTracker.tryRecordFailure(watchedToken)) {
            inFlightStartedElapsedMs = 0L
            isRefreshInFlight = false
            isProactiveWakeRefresh = false
            hasBackgroundRefreshFailure = false
            val timeoutMsg = "Code -2 (TIMEOUT): Banner load callback timed out after ${AD_LOAD_TIMEOUT_MS / 1000}s"
            Log.e(ZEROX_ADS_TAG, "$timeoutMsg: location=${visibilityContext.location}, unit=$adUnitId, refreshTimeout=$watchingRefresh")
            lastErrorCode = -2
            consecutiveFailures += 1
            if (watchingRefresh) {
                hasEverLoadedAd = false
                localLoadStatus = AdLoadStatus.FAILED
                adManager.recordBannerRefreshOutcome(
                    location = visibilityContext.location,
                    isSuccess = false,
                    errorMessage = timeoutMsg,
                    errorCode = -2,
                    collapseLoadedOnFailure = true
                )
            } else if (!hasEverLoadedAd) {
                localLoadStatus = AdLoadStatus.FAILED
                adManager.recordBannerStatus(
                    location = visibilityContext.location,
                    status = AdLoadStatus.FAILED,
                    errorMessage = timeoutMsg,
                    errorCode = -2
                )
            } else {
                hasBackgroundRefreshFailure = true
                adManager.recordBannerRefreshOutcome(
                    location = visibilityContext.location,
                    isSuccess = false,
                    errorMessage = timeoutMsg,
                    errorCode = -2
                )
            }
        }
    }

    val isBannerVisible = canShow && localLoadStatus == AdLoadStatus.LOADED
    // Keep AdView measured & VISIBLE while eligible and IDLE/LOADING so AdMob WebView/ActiveView
    // never sees a 0px-high INVISIBLE container during load or retry, while collapsing the
    // visible Compose slot height to 0px until an actual loaded creative is ready.
    val shouldMeasureAdView = canShow && (
        isBannerVisible ||
            localLoadStatus == AdLoadStatus.IDLE ||
            localLoadStatus == AdLoadStatus.LOADING
        )
    val shouldOccupyAdSlotHeight = isBannerVisible

    LaunchedEffect(isBannerVisible) {
        onBannerVisibleChanged?.invoke(isBannerVisible)
    }

    // Never instantiate an AdView before UMP consent allows requesting ads
    if (!adState.canRequestAds) {
        return
    }

    Box(
        modifier = (if (isBannerVisible) {
            modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 64.dp)
                .clip(RoundedCornerShape(12.dp))
                .clipToBounds()
                .border(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                .background(Color(0xFF060A14))
                .testTag(testTagName)
        } else if (shouldMeasureAdView) {
            // Keep pre-load RenderNode unclipped so Chromium/AdMob WebView finishes layout & paint
            // while remaining visually invisible (alpha = 0f) and occupying 0dp height.
            Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = 0f }
        } else {
            Modifier
                .fillMaxWidth()
                .clipToBounds()
        }).layout { measurable, constraints ->
            val measureConstraints = if (shouldOccupyAdSlotHeight) {
                constraints
            } else {
                constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
            }
            val placeable = measurable.measure(measureConstraints)
            if (shouldOccupyAdSlotHeight) {
                layout(placeable.width, placeable.height) {
                    placeable.placeRelative(0, 0)
                }
            } else {
                layout(placeable.width, 0) {
                    // Collapsed to 0px while loading, suppressed, or failed with no live creative
                    placeable.placeRelative(0, 0)
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isBannerVisible || !shouldMeasureAdView) Modifier.clipToBounds() else Modifier)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (isBannerVisible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = SurfaceTitaniumBorderBright.copy(alpha = 0.45f)
                        ) {
                            Text(
                                text = "AD",
                                color = TextSecondary,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            text = "Sponsored · Google AdMob",
                            color = TextMuted,
                            fontSize = 9.5.sp
                        )
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (isBannerVisible || !shouldMeasureAdView) Modifier.clipToBounds() else Modifier)
            ) {
                val measuredWidthDp = maxWidth.value.toInt().takeIf { it >= 220 }
                val adaptiveWidthDp = adManager.computeAnchoredAdaptiveWidthDp(context, measuredWidthDp)

                key(adUnitId) {
                    val appliedLayoutEpoch = remember { intArrayOf(-1) }
                    AndroidView(
                        factory = { ctx ->
                            try {
                                val adaptiveSize = AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(ctx, adaptiveWidthDp)
                                val bannerAdView = AdView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.WRAP_CONTENT
                                    )
                                    clipToOutline = true
                                    setBackgroundColor(AndroidColor.TRANSPARENT)
                                    minimumHeight = adaptiveSize.getHeightInPixels(ctx).coerceAtLeast(1)
                                    this.adUnitId = adUnitId
                                    setAdSize(adaptiveSize)
                                    visibility = if (shouldMeasureAdView) View.VISIBLE else View.GONE
                                    adListener = object : AdListener() {
                                        override fun onAdLoaded() {
                                            if (destroyedBannerViews.contains(this@apply)) return
                                            inFlightStartedElapsedMs = 0L
                                            isRefreshInFlight = false
                                            pendingInPlaceRefresh = false
                                            isProactiveWakeRefresh = false
                                            val wasAlreadyLoaded = hasEverLoadedAd && localLoadStatus == AdLoadStatus.LOADED
                                            val token = requestTracker.currentToken()
                                            val shouldCountLoaded = requestTracker.tryRecordLoaded(token)
                                            val respId = try { this@apply.responseInfo?.responseId } catch (_: Throwable) { null }
                                            Log.w(ZEROX_ADS_TAG, "Banner LOADED: location=${visibilityContext.location}, unit=$adUnitId, widthDp=$adaptiveWidthDp, responseId=$respId, counted=$shouldCountLoaded, refresh=$wasAlreadyLoaded")
                                            hasEverLoadedAd = true
                                            hasBackgroundRefreshFailure = false
                                            lastLoadedElapsedMs = android.os.SystemClock.elapsedRealtime()
                                            localLoadStatus = AdLoadStatus.LOADED
                                            lastErrorCode = null
                                            consecutiveFailures = 0
                                            layoutSyncEpoch += 1
                                            this@apply.post {
                                                if (!destroyedBannerViews.contains(this@apply)) {
                                                    if (latestCanShow) {
                                                        visibility = View.VISIBLE
                                                    }
                                                    requestLayout()
                                                    invalidate()
                                                }
                                            }
                                            if (shouldCountLoaded) {
                                                if (wasAlreadyLoaded) {
                                                    adManager.recordBannerRefreshOutcome(
                                                        location = visibilityContext.location,
                                                        isSuccess = true
                                                    )
                                                } else {
                                                    adManager.recordBannerStatus(
                                                        location = visibilityContext.location,
                                                        status = AdLoadStatus.LOADED
                                                    )
                                                }
                                            }
                                        }

                                        override fun onAdFailedToLoad(adError: LoadAdError) {
                                            if (destroyedBannerViews.contains(this@apply)) return
                                            inFlightStartedElapsedMs = 0L
                                            val wasExplicitRefreshInFlight = isRefreshInFlight
                                            isRefreshInFlight = false
                                            val isPassiveAutoRefreshFailure =
                                                hasEverLoadedAd &&
                                                    localLoadStatus == AdLoadStatus.LOADED &&
                                                    !wasExplicitRefreshInFlight
                                            if (isPassiveAutoRefreshFailure) {
                                                if (!requestTracker.tryRecordAutoRefreshFailure(android.os.SystemClock.elapsedRealtime())) {
                                                    Log.w(ZEROX_ADS_TAG, "Banner duplicate background refresh failure ignored: location=${visibilityContext.location}, code=${adError.code}")
                                                    return
                                                }
                                            } else if (!requestTracker.tryRecordFailure(requestTracker.currentToken())) {
                                                Log.w(ZEROX_ADS_TAG, "Banner duplicate failure ignored after timeout/prior failure: location=${visibilityContext.location}, code=${adError.code}")
                                                return
                                            }
                                            val (classifiedStatus, errStr) = classifyAdError(
                                                adError.code,
                                                adError.message,
                                                adError.domain
                                            )
                                            Log.e(
                                                ZEROX_ADS_TAG,
                                                "Banner FAILED: location=${visibilityContext.location}, unit=$adUnitId, code=${adError.code}, domain=${adError.domain}, msg=${adError.message}, resp=${adError.responseInfo}, passiveAutoRefresh=$isPassiveAutoRefreshFailure, explicitRefresh=$wasExplicitRefreshInFlight"
                                            )
                                            lastErrorCode = adError.code
                                            if (adError.code == AdRequest.ERROR_CODE_NETWORK_ERROR) {
                                                adManager.refreshNetworkStatus(context)
                                            }
                                            if (isPassiveAutoRefreshFailure) {
                                                isProactiveWakeRefresh = false
                                                // Passive NO_FILL from GMA SDK's own auto-refresh preserves the live banner
                                                // and GMA will auto-refresh again naturally (~60s) without burning our manual retry budget.
                                                val isPassiveNoFill = adError.code == AdRequest.ERROR_CODE_NO_FILL
                                                if (!isPassiveNoFill) {
                                                    consecutiveFailures += 1
                                                    hasBackgroundRefreshFailure = true
                                                }
                                                adManager.recordBannerRefreshOutcome(
                                                    location = visibilityContext.location,
                                                    isSuccess = false,
                                                    errorMessage = errStr,
                                                    errorCode = adError.code
                                                )
                                            } else if (wasExplicitRefreshInFlight) {
                                                val nowElapsed = android.os.SystemClock.elapsedRealtime()
                                                val preserveNonExpiredCreativeOnWakeNoFill =
                                                    isProactiveWakeRefresh &&
                                                        adError.code == AdRequest.ERROR_CODE_NO_FILL &&
                                                        hasEverLoadedAd &&
                                                        lastLoadedElapsedMs > 0L &&
                                                        (nowElapsed - lastLoadedElapsedMs) < AdRetryPolicy.AD_CREATIVE_TTL_MS
                                                isProactiveWakeRefresh = false
                                                if (preserveNonExpiredCreativeOnWakeNoFill) {
                                                    localLoadStatus = AdLoadStatus.LOADED
                                                    hasBackgroundRefreshFailure = false
                                                    adManager.recordBannerRefreshOutcome(
                                                        location = visibilityContext.location,
                                                        isSuccess = false,
                                                        errorMessage = errStr,
                                                        errorCode = adError.code,
                                                        collapseLoadedOnFailure = false
                                                    )
                                                } else {
                                                    // Explicit recovery refresh failed -> collapse container so a stale/empty view never stays on screen
                                                    consecutiveFailures += 1
                                                    hasEverLoadedAd = false
                                                    hasBackgroundRefreshFailure = false
                                                    localLoadStatus = classifiedStatus
                                                    adManager.recordBannerRefreshOutcome(
                                                        location = visibilityContext.location,
                                                        isSuccess = false,
                                                        errorMessage = errStr,
                                                        errorCode = adError.code,
                                                        collapseLoadedOnFailure = true
                                                    )
                                                }
                                            } else {
                                                isProactiveWakeRefresh = false
                                                consecutiveFailures += 1
                                                localLoadStatus = classifiedStatus
                                                adManager.recordBannerStatus(
                                                    location = visibilityContext.location,
                                                    status = classifiedStatus,
                                                    errorMessage = errStr,
                                                    errorCode = adError.code
                                                )
                                            }
                                        }
                                        override fun onAdImpression() {
                                            Log.w(ZEROX_ADS_TAG, "Banner IMPRESSION: location=${visibilityContext.location}, unit=$adUnitId")
                                        }

                                        override fun onAdOpened() {
                                            Log.w(ZEROX_ADS_TAG, "Banner OPENED: location=${visibilityContext.location}")
                                        }

                                        override fun onAdClosed() {
                                            Log.w(ZEROX_ADS_TAG, "Banner CLOSED: location=${visibilityContext.location}")
                                        }

                                        override fun onAdClicked() {
                                            Log.w(ZEROX_ADS_TAG, "Banner CLICKED: location=${visibilityContext.location}")
                                        }
                                    }
                                    requestTracker.reset()
                                    inFlightStartedElapsedMs = 0L
                                    isRefreshInFlight = false
                                    pendingInPlaceRefresh = false
                                    isProactiveWakeRefresh = false
                                    hasBackgroundRefreshFailure = false
                                    hasEverLoadedAd = false
                                    hasIssuedInitialLoad = false
                                    lastLoadedElapsedMs = 0L
                                    lastErrorCode = null
                                    consecutiveFailures = 0
                                    localLoadStatus = AdLoadStatus.IDLE
                                    activeAdView = this
                                    if (!canShow || !isLifecycleStarted) {
                                        try { pause() } catch (_: Throwable) {}
                                    }
                                    if (!adState.isSdkInitialized) {
                                        Log.w(ZEROX_ADS_TAG, "Banner waiting for MobileAds init: location=${visibilityContext.location}")
                                    }
                                }
                                BannerTouchGateContainer(ctx, bannerAdView).apply {
                                    visibility = if (shouldMeasureAdView) View.VISIBLE else View.GONE
                                    alpha = if (isBannerVisible) 1f else 0f
                                    allowTouches = isBannerVisible
                                }
                            } catch (t: Throwable) {
                                inFlightStartedElapsedMs = 0L
                                isRefreshInFlight = false
                                val errStr = "Env note: ${t.message ?: "AdView unavailable"}"
                                Log.e(ZEROX_ADS_TAG, "Banner AdView creation error: $errStr", t)
                                localLoadStatus = AdLoadStatus.FAILED
                                lastErrorCode = null
                                consecutiveFailures += 1
                                adManager.recordBannerStatus(
                                    location = visibilityContext.location,
                                    status = AdLoadStatus.FAILED,
                                    errorMessage = errStr
                                )
                                FrameLayout(ctx)
                            }
                        },
                        update = { host ->
                            val targetVisibility = if (shouldMeasureAdView) View.VISIBLE else View.GONE
                            val targetAlpha = if (isBannerVisible) 1f else 0f
                            val currentEpoch = layoutSyncEpoch
                            val innerAdView = (host as? BannerTouchGateContainer)?.adView
                            val visibilityChanged = host.visibility != targetVisibility ||
                                (innerAdView != null && innerAdView.visibility != targetVisibility)
                            if (host.visibility != targetVisibility) {
                                host.visibility = targetVisibility
                            }
                            if (host.alpha != targetAlpha) {
                                host.alpha = targetAlpha
                            }
                            if (host is BannerTouchGateContainer) {
                                host.allowTouches = isBannerVisible
                            }
                            host.isClickable = isBannerVisible
                            host.isFocusable = isBannerVisible
                            host.descendantFocusability = if (isBannerVisible) {
                                ViewGroup.FOCUS_AFTER_DESCENDANTS
                            } else {
                                ViewGroup.FOCUS_BLOCK_DESCENDANTS
                            }
                            innerAdView?.let { adView ->
                                if (adView.visibility != targetVisibility) {
                                    adView.visibility = targetVisibility
                                }
                                if (adView.alpha != targetAlpha) {
                                    adView.alpha = targetAlpha
                                }
                                adView.isClickable = isBannerVisible
                                adView.isFocusable = isBannerVisible
                                adView.descendantFocusability = if (isBannerVisible) {
                                    ViewGroup.FOCUS_AFTER_DESCENDANTS
                                } else {
                                    ViewGroup.FOCUS_BLOCK_DESCENDANTS
                                }
                            }
                            if (targetVisibility == View.VISIBLE &&
                                (visibilityChanged || currentEpoch != appliedLayoutEpoch[0])
                            ) {
                                appliedLayoutEpoch[0] = currentEpoch
                                host.requestLayout()
                                host.invalidate()
                                innerAdView?.requestLayout()
                                innerAdView?.invalidate()
                            }
                        },
                        onRelease = { host ->
                            val viewToDestroy = (host as? BannerTouchGateContainer)?.adView ?: (host as? AdView)
                            if (viewToDestroy != null) {
                                destroyBannerOnce(viewToDestroy)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight()
                            .then(if (isBannerVisible || !shouldMeasureAdView) Modifier.clipToBounds() else Modifier)
                    )
                }
            }
        }
    }
}

/**
 * Dedicated opaque, clipped bottom advertisement dock placed OUTSIDE scrollable content
 * so test and live AdMob banners can never overlap game artwork, titles, buttons, or bottom nav.
 */
@Composable
fun ZeroXAdBannerDock(
    visibilityContext: AdVisibilityContext,
    adManager: AdManager = GoogleAdMobManager,
    testTagName: String = "admob_banner_dock",
    modifier: Modifier = Modifier
) {
    var isSlotVisible by remember { mutableStateOf(false) }

    Surface(
        color = if (isSlotVisible) Color(0xFF050811) else Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .then(if (isSlotVisible) Modifier.clipToBounds() else Modifier)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (isSlotVisible) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = SurfaceTitaniumBorder.copy(alpha = 0.72f)
                )
            }
            AdMobAdaptiveBannerSlot(
                visibilityContext = visibilityContext,
                adManager = adManager,
                testTagName = testTagName,
                onBannerVisibleChanged = { visible -> isSlotVisible = visible },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

/**
 * Real Google AdMob Native Advanced Sponsored Content placement for the Reports screen.
 * Strictly renders only when a genuine NativeAd object is loaded from Google AdMob and stays
 * completely hidden on No Fill or load failure with zero error text or retry buttons.
 */
@Composable
fun AdMobNativeSponsoredCard(
    visibilityContext: AdVisibilityContext,
    adUnitId: String = AdMobConfig.currentNativeAdUnitId,
    adManager: AdManager = GoogleAdMobManager,
    testTagName: String = "reports_native_sponsored_card",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isInspectionMode = LocalInspectionMode.current
    if (isInspectionMode) {
        return
    }

    val adState by adManager.adState.collectAsState()

    LaunchedEffect(context) {
        adManager.refreshNetworkStatus(context)
    }

    var isLifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var previousNetworkAvailable by remember { mutableStateOf(adState.isNetworkAvailable) }
    val effectiveVisibilityContext = remember(visibilityContext, isLifecycleStarted) {
        if (!isLifecycleStarted && visibilityContext.isAppInForeground) {
            visibilityContext.copy(isAppInForeground = false)
        } else {
            visibilityContext
        }
    }

    val suppressionReason = remember(adState, effectiveVisibilityContext) {
        adManager.explainCannotDisplayReason(effectiveVisibilityContext)
    }
    val canShow = suppressionReason == null

    LaunchedEffect(suppressionReason, visibilityContext.location) {
        adManager.recordPlacementSuppression(visibilityContext.location, suppressionReason)
        if (suppressionReason != null) {
            Log.w(ZEROX_ADS_TAG, "Native ad suppressed: reason=$suppressionReason")
        } else {
            Log.i(ZEROX_ADS_TAG, "Native ad eligible: location=${visibilityContext.location}")
        }
    }

    var loadedNativeAd by remember(adUnitId) { mutableStateOf<NativeAd?>(null) }
    var nativeStatus by remember(adUnitId) { mutableStateOf(AdLoadStatus.IDLE) }
    var lastErrorCode by remember(adUnitId) { mutableStateOf<Int?>(null) }
    var consecutiveFailures by remember(adUnitId) { mutableIntStateOf(0) }
    var reloadTrigger by remember { mutableIntStateOf(0) }
    var inFlightKey by remember(adUnitId) { mutableStateOf<String?>(null) }
    var inFlightStartedElapsedMs by remember(adUnitId) { mutableLongStateOf(0L) }
    var suppressedOrPausedAtElapsedMs by remember(adUnitId) { mutableLongStateOf(0L) }
    var lastRecoveryResetElapsedMs by remember(adUnitId) { mutableLongStateOf(0L) }
    var lastLoadedElapsedMs by remember(adUnitId) { mutableLongStateOf(0L) }
    var previousCanShow by remember { mutableStateOf(canShow) }
    var previousRecoveryEpoch by remember { mutableIntStateOf(adState.recoveryEpoch) }
    val nativeRequestTracker = remember(adUnitId) { AdRequestOutcomeTracker() }

    val isDisposed = remember(adUnitId) { AtomicBoolean(false) }

    fun tryResetNativeRetryForRecovery(triggerName: String, bypassCooldown: Boolean = false) {
        val now = android.os.SystemClock.elapsedRealtime()
        val hasLiveAd = loadedNativeAd != null && nativeStatus == AdLoadStatus.LOADED
        val isCreativeExpired = hasLiveAd &&
            lastLoadedElapsedMs > 0L &&
            (now - lastLoadedElapsedMs) >= AdRetryPolicy.AD_CREATIVE_TTL_MS
        val isStaleInFlight = !hasLiveAd &&
            nativeStatus == AdLoadStatus.LOADING &&
            inFlightStartedElapsedMs > 0L &&
            (now - inFlightStartedElapsedMs) >= AD_LOAD_TIMEOUT_MS
        val isMissingAdAfterLoad = loadedNativeAd == null && nativeStatus == AdLoadStatus.LOADED
        if (!isMissingAdAfterLoad && !isCreativeExpired && !AdRetryPolicy.shouldResetForRecoveryTrigger(
                status = nativeStatus,
                errorCode = lastErrorCode,
                hasLiveLoadedAd = hasLiveAd,
                isStaleInFlight = isStaleInFlight,
                forceRefreshAfterLongPause = isCreativeExpired
            )
        ) {
            return
        }
        if (!bypassCooldown && lastRecoveryResetElapsedMs > 0L &&
            now - lastRecoveryResetElapsedMs < AdRetryPolicy.MIN_RECOVERY_RETRY_GAP_MS
        ) {
            return
        }
        lastRecoveryResetElapsedMs = now
        Log.w(ZEROX_ADS_TAG, "Native ad $triggerName retry reset: unit=$adUnitId, stale=$isStaleInFlight, expired=$isCreativeExpired")
        if (nativeStatus == AdLoadStatus.LOADING) {
            nativeRequestTracker.invalidatePending()
        }
        if (isCreativeExpired) {
            try {
                loadedNativeAd?.destroy()
            } catch (_: Throwable) {}
            loadedNativeAd = null
            lastLoadedElapsedMs = 0L
        }
        nativeStatus = AdLoadStatus.IDLE
        consecutiveFailures = 0
        inFlightKey = null
        inFlightStartedElapsedMs = 0L
        reloadTrigger += 1
    }

    DisposableEffect(adUnitId) {
        onDispose {
            isDisposed.set(true)
            nativeRequestTracker.reset()
            lastLoadedElapsedMs = 0L
            try {
                loadedNativeAd?.destroy()
            } catch (_: Throwable) {}
            loadedNativeAd = null
        }
    }

    // Preserve loaded NativeAd during temporary suppression (scan, dialog, slider/overlay, offline blip);
    // destroy only if UMP consent is revoked or user is Pro-entitled.
    LaunchedEffect(canShow, adState.canRequestAds, suppressionReason, isLifecycleStarted) {
        val isProSuppressed = suppressionReason?.startsWith("PRO_ENTITLED") == true
        if (!adState.canRequestAds || isProSuppressed) {
            try {
                loadedNativeAd?.destroy()
            } catch (_: Throwable) {}
            loadedNativeAd = null
            inFlightKey = null
            inFlightStartedElapsedMs = 0L
            suppressedOrPausedAtElapsedMs = 0L
            lastLoadedElapsedMs = 0L
            consecutiveFailures = 0
            lastErrorCode = null
            nativeRequestTracker.reset()
            nativeStatus = AdLoadStatus.IDLE
            previousCanShow = false
            return@LaunchedEffect
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (!canShow || !isLifecycleStarted) {
            if (suppressedOrPausedAtElapsedMs == 0L) {
                suppressedOrPausedAtElapsedMs = now
            }
        } else {
            val pausedAt = suppressedOrPausedAtElapsedMs
            suppressedOrPausedAtElapsedMs = 0L
            if (pausedAt > 0L && nativeStatus == AdLoadStatus.LOADING && inFlightStartedElapsedMs > 0L) {
                val totalSinceStart = now - inFlightStartedElapsedMs
                if (totalSinceStart < AD_LOAD_TIMEOUT_MS) {
                    inFlightStartedElapsedMs += (now - pausedAt).coerceAtLeast(0L)
                }
            }
        }
        val becameEligible = !previousCanShow && canShow
        previousCanShow = canShow
        if (becameEligible) {
            tryResetNativeRetryForRecovery("suppression cleared", bypassCooldown = true)
        }
    }

    var nativePausedAtElapsedMs by remember(adUnitId) { mutableLongStateOf(0L) }
    val latestNativeCanShow by rememberUpdatedState(canShow)
    val latestNativeResumeReset by rememberUpdatedState { bypassCooldown: Boolean ->
        tryResetNativeRetryForRecovery("ON_RESUME", bypassCooldown = bypassCooldown)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isLifecycleStarted = true
                Lifecycle.Event.ON_RESUME -> {
                    isLifecycleStarted = true
                    val wasPaused = nativePausedAtElapsedMs > 0L
                    nativePausedAtElapsedMs = 0L
                    if (latestNativeCanShow) {
                        latestNativeResumeReset(wasPaused)
                    }
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    isLifecycleStarted = false
                    if (nativePausedAtElapsedMs == 0L) {
                        nativePausedAtElapsedMs = android.os.SystemClock.elapsedRealtime()
                    }
                }
                Lifecycle.Event.ON_DESTROY -> {
                    isLifecycleStarted = false
                    nativePausedAtElapsedMs = 0L
                    isDisposed.set(true)
                    try {
                        loadedNativeAd?.destroy()
                    } catch (_: Throwable) {}
                    loadedNativeAd = null
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Automatically recover native ads when network reconnects after failure/exhaustion
    LaunchedEffect(adState.isNetworkAvailable) {
        val reconnected = !previousNetworkAvailable && adState.isNetworkAvailable
        previousNetworkAvailable = adState.isNetworkAvailable
        if (reconnected) {
            tryResetNativeRetryForRecovery("network reconnect", bypassCooldown = true)
        }
    }

    // Respond to manual Refresh Ad Status / recovery signals
    LaunchedEffect(adState.recoveryEpoch) {
        if (adState.recoveryEpoch != previousRecoveryEpoch) {
            previousRecoveryEpoch = adState.recoveryEpoch
            tryResetNativeRetryForRecovery("manual refresh", bypassCooldown = true)
        }
    }

    LaunchedEffect(canShow, isLifecycleStarted, adState.isNetworkAvailable, adState.isSdkInitialized, adUnitId, reloadTrigger) {
        if (!canShow || !isLifecycleStarted || !adState.isNetworkAvailable || !adState.isSdkInitialized) {
            return@LaunchedEffect
        }
        // Keep previously loaded NativeAd across temporary suppression or lifecycle pause without issuing a duplicate request
        if (loadedNativeAd != null && nativeStatus == AdLoadStatus.LOADED) {
            return@LaunchedEffect
        }

        val requestKey = "$adUnitId#$reloadTrigger"
        if (inFlightKey == requestKey && nativeStatus == AdLoadStatus.LOADING) {
            return@LaunchedEffect
        }
        inFlightKey = requestKey

        try {
            inFlightStartedElapsedMs = android.os.SystemClock.elapsedRealtime()
            nativeStatus = AdLoadStatus.LOADING
            val requestToken = nativeRequestTracker.beginRequest()
            Log.w(ZEROX_ADS_TAG, "Native ad request start: unit=$adUnitId, testMode=${AdMobConfig.IS_TEST_MODE}")
            adManager.recordNativeStatus(AdLoadStatus.LOADING)
            adManager.loadNativeAd(
                context = context,
                adUnitId = adUnitId,
                onLoaded = { nativeAd ->
                    inFlightStartedElapsedMs = 0L
                    inFlightKey = null
                    val accepted = resolveLoadedNativeAdForState(
                        isDisposed = isDisposed,
                        currentAd = loadedNativeAd,
                        incomingAd = nativeAd,
                        destroyAd = { it.destroy() }
                    ) ?: return@loadNativeAd
                    val shouldCountLoaded = nativeRequestTracker.tryRecordLoaded(requestToken)
                    loadedNativeAd = accepted
                    lastLoadedElapsedMs = android.os.SystemClock.elapsedRealtime()
                    nativeStatus = AdLoadStatus.LOADED
                    lastErrorCode = null
                    consecutiveFailures = 0
                    Log.w(ZEROX_ADS_TAG, "Native ad LOADED: unit=$adUnitId, counted=$shouldCountLoaded")
                    if (shouldCountLoaded) {
                        adManager.recordNativeStatus(AdLoadStatus.LOADED)
                    }
                },
                onAdListenerCallbacks = object : AdListener() {
                    override fun onAdFailedToLoad(adError: LoadAdError) {
                        if (isDisposed.get()) return
                        inFlightStartedElapsedMs = 0L
                        inFlightKey = null
                        if (!nativeRequestTracker.tryRecordFailure(requestToken)) {
                            Log.w(ZEROX_ADS_TAG, "Native ad duplicate failure ignored: unit=$adUnitId, code=${adError.code}")
                            return
                        }
                        val (classifiedStatus, msg) = classifyAdError(
                            adError.code,
                            adError.message,
                            adError.domain
                        )
                        Log.e(
                            ZEROX_ADS_TAG,
                            "Native ad FAILED: unit=$adUnitId, code=${adError.code}, domain=${adError.domain}, msg=${adError.message}, resp=${adError.responseInfo}"
                        )
                        nativeStatus = classifiedStatus
                        lastErrorCode = adError.code
                        consecutiveFailures += 1
                        if (adError.code == AdRequest.ERROR_CODE_NETWORK_ERROR) {
                            adManager.refreshNetworkStatus(context)
                        }
                        adManager.recordNativeStatus(
                            status = classifiedStatus,
                            errorMessage = msg,
                            errorCode = adError.code
                        )
                    }

                    override fun onAdImpression() {
                        Log.w(ZEROX_ADS_TAG, "Native ad IMPRESSION: unit=$adUnitId")
                    }

                    override fun onAdOpened() {
                        Log.w(ZEROX_ADS_TAG, "Native ad OPENED: unit=$adUnitId")
                    }

                    override fun onAdClosed() {
                        Log.w(ZEROX_ADS_TAG, "Native ad CLOSED: unit=$adUnitId")
                    }

                    override fun onAdClicked() {
                        Log.w(ZEROX_ADS_TAG, "Native ad CLICKED: unit=$adUnitId")
                    }
                }
            )
        } catch (t: Throwable) {
            inFlightStartedElapsedMs = 0L
            inFlightKey = null
            val msg = "Env note: ${t.message ?: "Native AdLoader unavailable"}"
            Log.e(ZEROX_ADS_TAG, "Native ad load error: $msg", t)
            nativeStatus = AdLoadStatus.FAILED
            lastErrorCode = null
            consecutiveFailures += 1
            adManager.recordNativeStatus(AdLoadStatus.FAILED, msg)
        }
    }

    LaunchedEffect(
        nativeStatus,
        consecutiveFailures,
        lastErrorCode,
        isLifecycleStarted,
        canShow,
        adState.isNetworkAvailable,
        adState.isSdkInitialized,
        adUnitId
    ) {
        if (!canShow || !isLifecycleStarted || !adState.isNetworkAvailable || !adState.isSdkInitialized || isDisposed.get()) {
            return@LaunchedEffect
        }
        val retryDelayMs = AdRetryPolicy.computeRetryDelayMs(
            status = nativeStatus,
            consecutiveFailures = consecutiveFailures,
            errorCode = lastErrorCode
        ) ?: AdRetryPolicy.computeCooldownRecoveryDelayMs(
            status = nativeStatus,
            consecutiveFailures = consecutiveFailures,
            errorCode = lastErrorCode
        )
        if (retryDelayMs == null) {
            if ((nativeStatus == AdLoadStatus.NO_FILL || nativeStatus == AdLoadStatus.FAILED) &&
                consecutiveFailures > AdRetryPolicy.MAX_AUTO_RETRIES
            ) {
                Log.w(ZEROX_ADS_TAG, "Native ad recovery cycle cap reached ($consecutiveFailures failures): unit=$adUnitId, lastCode=$lastErrorCode")
            }
            return@LaunchedEffect
        }

        delay(retryDelayMs)

        if (canShow && isLifecycleStarted && adState.isSdkInitialized && !isDisposed.get() && adManager.refreshNetworkStatus(context)) {
            reloadTrigger += 1
        }
    }

    LaunchedEffect(nativeStatus, isLifecycleStarted, canShow, inFlightKey, inFlightStartedElapsedMs) {
        if (nativeStatus != AdLoadStatus.LOADING || !isLifecycleStarted || !canShow || isDisposed.get()) {
            return@LaunchedEffect
        }
        val watchedToken = nativeRequestTracker.currentToken()
        val startedAt = inFlightStartedElapsedMs
        val elapsed = if (startedAt > 0L) (android.os.SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L) else 0L
        val remainingMs = (AD_LOAD_TIMEOUT_MS - elapsed).coerceAtLeast(0L)
        if (remainingMs > 0L) {
            delay(remainingMs)
        }
        if (nativeStatus == AdLoadStatus.LOADING && !isDisposed.get() && nativeRequestTracker.tryRecordFailure(watchedToken)) {
            inFlightStartedElapsedMs = 0L
            val timeoutMsg = "Code -2 (TIMEOUT): Native ad load callback timed out after ${AD_LOAD_TIMEOUT_MS / 1000}s"
            Log.e(ZEROX_ADS_TAG, "$timeoutMsg: unit=$adUnitId")
            nativeStatus = AdLoadStatus.FAILED
            lastErrorCode = -2
            consecutiveFailures += 1
            inFlightKey = null
            adManager.recordNativeStatus(
                status = AdLoadStatus.FAILED,
                errorMessage = timeoutMsg,
                errorCode = -2
            )
        }
    }

    if (!canShow) {
        return
    }
    val activeNativeAd = loadedNativeAd ?: return

    Card(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 80.dp)
            .border(1.dp, SurfaceTitaniumBorder, RoundedCornerShape(18.dp))
            .testTag(testTagName),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceTitaniumElevated)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = ZeroXAccent.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "SPONSORED",
                        color = ZeroXAccentSoft,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = "Google AdMob",
                    color = TextMuted,
                    fontSize = 10.sp
                )
            }

            AndroidView(
                factory = { ctx -> buildNativeAdView(ctx) },
                update = { nativeAdView -> bindNativeAd(nativeAdView, activeNativeAd) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

private fun buildNativeAdView(context: Context): NativeAdView {
    val root = NativeAdView(context)
    val density = context.resources.displayMetrics.density
    val pad = (8 * density).toInt()

    val container = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad, pad, pad)
    }

    val headerRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    val iconSize = (40 * density).toInt()
    val iconView = ImageView(context).apply {
        id = View.generateViewId()
        layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
            marginEnd = (10 * density).toInt()
        }
        scaleType = ImageView.ScaleType.CENTER_CROP
    }

    val titleCol = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }

    val headlineView = TextView(context).apply {
        id = View.generateViewId()
        setTextColor(AndroidColor.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, Typeface.BOLD)
    }

    val advertiserView = TextView(context).apply {
        id = View.generateViewId()
        setTextColor(AndroidColor.LTGRAY)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
    }

    val adChoicesView = AdChoicesView(context).apply {
        id = View.generateViewId()
    }

    titleCol.addView(headlineView)
    titleCol.addView(advertiserView)
    headerRow.addView(iconView)
    headerRow.addView(titleCol)
    headerRow.addView(adChoicesView)

    val mediaView = com.google.android.gms.ads.nativead.MediaView(context).apply {
        id = View.generateViewId()
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            (130 * density).toInt()
        ).apply {
            topMargin = (6 * density).toInt()
        }
    }

    val bodyView = TextView(context).apply {
        id = View.generateViewId()
        setTextColor(AndroidColor.LTGRAY)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setPadding(0, (6 * density).toInt(), 0, (8 * density).toInt())
    }

    val ctaView = AndroidButton(context).apply {
        id = View.generateViewId()
        setTextColor(AndroidColor.BLACK)
        setBackgroundColor(AndroidColor.CYAN)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        isAllCaps = false
    }

    container.addView(headerRow)
    container.addView(mediaView)
    container.addView(bodyView)
    container.addView(ctaView)
    root.addView(container)

    root.iconView = iconView
    root.headlineView = headlineView
    root.advertiserView = advertiserView
    root.adChoicesView = adChoicesView
    root.mediaView = mediaView
    root.bodyView = bodyView
    root.callToActionView = ctaView
    return root
}

private fun bindNativeAd(nativeAdView: NativeAdView, nativeAd: NativeAd) {
    (nativeAdView.headlineView as? TextView)?.apply {
        text = nativeAd.headline.orEmpty()
        visibility = if (nativeAd.headline.isNullOrBlank()) View.GONE else View.VISIBLE
    }
    (nativeAdView.advertiserView as? TextView)?.apply {
        text = nativeAd.advertiser.orEmpty()
        visibility = if (nativeAd.advertiser.isNullOrBlank()) View.GONE else View.VISIBLE
    }
    nativeAdView.mediaView?.apply {
        val content = nativeAd.mediaContent
        if (content != null && (content.hasVideoContent() || content.mainImage != null)) {
            mediaContent = content
            visibility = View.VISIBLE
        } else {
            visibility = View.GONE
        }
    }
    (nativeAdView.bodyView as? TextView)?.apply {
        text = nativeAd.body.orEmpty()
        visibility = if (nativeAd.body.isNullOrBlank()) View.GONE else View.VISIBLE
    }
    (nativeAdView.iconView as? ImageView)?.apply {
        val drawable = nativeAd.icon?.drawable
        if (drawable != null) {
            setImageDrawable(drawable)
            visibility = View.VISIBLE
        } else {
            visibility = View.GONE
        }
    }
    (nativeAdView.callToActionView as? AndroidButton)?.apply {
        text = nativeAd.callToAction.orEmpty()
        visibility = if (nativeAd.callToAction.isNullOrBlank()) View.GONE else View.VISIBLE
    }
    try {
        nativeAdView.setNativeAd(nativeAd)
    } catch (t: Throwable) {
        Log.w(ZEROX_ADS_TAG, "NativeAdView setNativeAd skipped: ${t.message}")
    }
}
