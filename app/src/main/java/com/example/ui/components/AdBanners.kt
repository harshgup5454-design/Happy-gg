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
import androidx.compose.ui.layout.onGloballyPositioned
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

private const val ZEROX_ADS_TAG = "ZeroXAds"
private const val AD_LOAD_TIMEOUT_MS = 25_000L
private const val ADVIEW_ATTACH_AWAIT_MS = 250L
private const val MAX_CONSECUTIVE_TIMEOUTS_BEFORE_RECREATE = 2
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

private suspend fun awaitBannerViewReadyForRequest(
    view: AdView,
    isInvalidated: () -> Boolean
): Boolean {
    if (isInvalidated()) return false
    if (view.isAttachedToWindow && view.width > 0) return true
    val attachedReady = withTimeoutOrNull(ADVIEW_ATTACH_AWAIT_MS) {
        suspendCancellableCoroutine<Boolean> { cont ->
            var attachListener: View.OnAttachStateChangeListener? = null
            var layoutListener: View.OnLayoutChangeListener? = null

            fun cleanup() {
                attachListener?.let { view.removeOnAttachStateChangeListener(it) }
                layoutListener?.let { view.removeOnLayoutChangeListener(it) }
                attachListener = null
                layoutListener = null
            }

            fun checkReady() {
                if (isInvalidated()) {
                    cleanup()
                    if (cont.isActive) cont.resume(false)
                    return
                }
                if (view.isAttachedToWindow && view.width > 0) {
                    cleanup()
                    if (cont.isActive) cont.resume(true)
                }
            }

            attachListener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    checkReady()
                }

                override fun onViewDetachedFromWindow(v: View) {}
            }
            layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                checkReady()
            }
            view.addOnAttachStateChangeListener(attachListener)
            view.addOnLayoutChangeListener(layoutListener)
            cont.invokeOnCancellation { cleanup() }
            view.post { checkReady() }
        }
    }
    return (attachedReady == true || (view.isAttachedToWindow && view.width > 0)) && !isInvalidated()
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
    val isParentOverlaySuppressed = LocalAdOverlaySuppressed.current
    var previousNetworkAvailable by remember { mutableStateOf(adState.isNetworkAvailable) }
    var previousNetworkValidated by remember { mutableStateOf(adState.isNetworkValidated) }
    val effectiveVisibilityContext = remember(visibilityContext, isLifecycleStarted, isParentOverlaySuppressed) {
        if ((!isLifecycleStarted || isParentOverlaySuppressed) && visibilityContext.isAppInForeground) {
            visibilityContext.copy(
                isAppInForeground = false,
                isAnotherAppInForeground = isParentOverlaySuppressed || visibilityContext.isAnotherAppInForeground
            )
        } else {
            visibilityContext
        }
    }

    val containerHiddenReason = remember(adState, effectiveVisibilityContext) {
        adManager.explainContainerHiddenReason(effectiveVisibilityContext)
    }
    val isContainerVisible = containerHiddenReason == null

    val suppressionReason = remember(adState, effectiveVisibilityContext) {
        adManager.explainCannotDisplayReason(effectiveVisibilityContext)
    }
    val canShow = suppressionReason == null

    LaunchedEffect(suppressionReason, containerHiddenReason, visibilityContext.location) {
        if (!isInspectionMode) {
            adManager.recordPlacementSuppression(visibilityContext.location, suppressionReason)
            when {
                containerHiddenReason != null -> {
                    Log.w(ZEROX_ADS_TAG, "Banner container & ads hidden: location=${visibilityContext.location}, reason=$containerHiddenReason")
                }
                suppressionReason != null -> {
                    Log.w(ZEROX_ADS_TAG, "Banner content standby (container visible): location=${visibilityContext.location}, reason=$suppressionReason")
                }
                else -> {
                    Log.i(ZEROX_ADS_TAG, "Banner eligible: location=${visibilityContext.location}")
                }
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
    var sawOfflineSinceLastLoad by remember(adUnitId, visibilityContext.location) {
        mutableStateOf(!adState.isNetworkAvailable)
    }
    var hadOfflineDuringInFlight by remember(adUnitId, visibilityContext.location) {
        mutableStateOf(false)
    }
    var layoutSyncEpoch by remember(adUnitId, visibilityContext.location) {
        mutableIntStateOf(0)
    }
    var adViewRecreationEpoch by remember(adUnitId, visibilityContext.location) {
        mutableIntStateOf(0)
    }
    var consecutiveTimeoutsOnAdView by remember(adUnitId, visibilityContext.location) {
        mutableIntStateOf(0)
    }
    var activeAdView by remember(adUnitId, visibilityContext.location) { mutableStateOf<AdView?>(null) }
    var isAdViewAttached by remember(adUnitId, visibilityContext.location) { mutableStateOf(false) }
    var adViewWidthPx by remember(adUnitId, visibilityContext.location) { mutableIntStateOf(0) }
    var adViewHeightPx by remember(adUnitId, visibilityContext.location) { mutableIntStateOf(0) }
    var containerHeightPx by remember(adUnitId, visibilityContext.location) { mutableIntStateOf(0) }
    var previousCanShow by remember { mutableStateOf(canShow) }
    var previousRecoveryEpoch by remember { mutableIntStateOf(adState.recoveryEpoch) }
    var previousReadyAdaptersCount by remember { mutableIntStateOf(adState.readyAdaptersCount) }
    var bannerReloadTrigger by remember(adUnitId, visibilityContext.location) { mutableIntStateOf(0) }
    var pendingScheduledRetry by remember(adUnitId, visibilityContext.location) { mutableStateOf(false) }
    var activeBannerRequestToken by remember(adUnitId, visibilityContext.location) { mutableLongStateOf(0L) }
    val requestTracker = remember(adUnitId, visibilityContext.location) { AdRequestOutcomeTracker() }
    val destroyedBannerViews = remember(adUnitId, visibilityContext.location) {
        java.util.Collections.synchronizedSet(
            java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AdView, Boolean>())
        )
    }

    fun destroyBannerOnce(view: AdView?, recordLifecycleDestroyAfterLoad: Boolean = true) {
        val destroyed = destroyBannerAdViewOnce(
            view = view,
            destroyedViews = destroyedBannerViews,
            onCleared = { cleared ->
                if (activeAdView === cleared) {
                    activeAdView = null
                    isAdViewAttached = false
                    adViewWidthPx = 0
                    adViewHeightPx = 0
                }
            }
        )
        if (destroyed && recordLifecycleDestroyAfterLoad && hasEverLoadedAd && localLoadStatus == AdLoadStatus.LOADED) {
            adManager.recordPlacementLifecycleEvent(
                location = visibilityContext.location,
                wasDestroyedAfterLoad = true
            )
        }
    }

    fun prepareBannerViewForRequest(view: AdView) {
        try {
            (view.parent as? View)?.let { parentHost ->
                if (parentHost.visibility != View.VISIBLE) {
                    parentHost.visibility = View.VISIBLE
                }
                parentHost.requestLayout()
            }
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
        forceRefreshIfStaleLoaded: Boolean = false,
        forceResetInFlight: Boolean = false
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
        if (hasLiveLoadedAd && (pendingInPlaceRefresh || (isRefreshInFlight && !isStaleInFlight && !forceResetInFlight))) {
            return
        }
        val isStuckIdle = !hasLiveLoadedAd &&
            localLoadStatus == AdLoadStatus.IDLE &&
            hasIssuedInitialLoad
        val viewUnattachedAfterWake = (effectiveForceRefresh || !hasLiveLoadedAd) &&
            activeAdView != null &&
            !isAdViewAttached &&
            !destroyedBannerViews.contains(activeAdView)
        if (!isStuckIdle && !viewUnattachedAfterWake && !AdRetryPolicy.shouldResetForRecoveryTrigger(
                status = localLoadStatus,
                errorCode = lastErrorCode,
                hasLiveLoadedAd = hasLiveLoadedAd,
                hasBackgroundRefreshFailure = hasBackgroundRefreshFailure,
                isStaleInFlight = isStaleInFlight,
                forceRefreshAfterLongPause = effectiveForceRefresh,
                forceResetInFlight = forceResetInFlight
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
        sawOfflineSinceLastLoad = false
        hadOfflineDuringInFlight = false
        Log.w(
            ZEROX_ADS_TAG,
            "Banner $triggerName retry reset: location=${visibilityContext.location}, liveLoaded=$hasLiveLoadedAd, stale=$isStaleInFlight, forceInFlight=$forceResetInFlight, bgFailure=$hasBackgroundRefreshFailure, longPause=$effectiveForceRefresh, expired=$isCreativeExpired, unattached=$viewUnattachedAfterWake"
        )
        if (viewUnattachedAfterWake && adState.isSdkInitialized) {
            destroyBannerOnce(activeAdView, recordLifecycleDestroyAfterLoad = false)
            consecutiveTimeoutsOnAdView = 0
            adViewRecreationEpoch += 1
        }
        if (hasLiveLoadedAd && !viewUnattachedAfterWake) {
            if (isRefreshInFlight) {
                requestTracker.invalidatePending()
                activeBannerRequestToken = 0L
                isRefreshInFlight = false
            }
            pendingScheduledRetry = false
            isProactiveWakeRefresh = !hasBackgroundRefreshFailure && effectiveForceRefresh
            consecutiveFailures = 0
            hasBackgroundRefreshFailure = false
            pendingInPlaceRefresh = true
            bannerReloadTrigger += 1
        } else {
            if (localLoadStatus == AdLoadStatus.LOADING || isRefreshInFlight) {
                requestTracker.invalidatePending()
                activeBannerRequestToken = 0L
            }
            hasEverLoadedAd = false
            isProactiveWakeRefresh = false
            consecutiveFailures = 0
            hasIssuedInitialLoad = false
            pendingScheduledRetry = false
            inFlightStartedElapsedMs = 0L
            isRefreshInFlight = false
            pendingInPlaceRefresh = false
            localLoadStatus = AdLoadStatus.IDLE
            bannerReloadTrigger += 1
        }
    }

    DisposableEffect(adUnitId, visibilityContext.location) {
        onDispose {
            onBannerVisibleChanged?.invoke(false)
            destroyBannerOnce(activeAdView, recordLifecycleDestroyAfterLoad = true)
        }
    }

    // Pause/resume existing AdView during temporary suppression or background; destroy only if consent is revoked
    LaunchedEffect(canShow, adState.canRequestAds, activeAdView, isLifecycleStarted) {
        val adView = activeAdView
        if (!adState.canRequestAds) {
            if (adView != null) {
                destroyBannerOnce(adView, recordLifecycleDestroyAfterLoad = false)
            }
            hasEverLoadedAd = false
            hasIssuedInitialLoad = false
            hasBackgroundRefreshFailure = false
            isProactiveWakeRefresh = false
            pendingInPlaceRefresh = false
            pendingScheduledRetry = false
            isRefreshInFlight = false
            inFlightStartedElapsedMs = 0L
            suppressedOrPausedAtElapsedMs = 0L
            backgroundPausedAtElapsedMs = 0L
            lastLoadedElapsedMs = 0L
            pendingLongPauseRefreshOnResume = false
            sawOfflineSinceLastLoad = false
            hadOfflineDuringInFlight = false
            consecutiveFailures = 0
            consecutiveTimeoutsOnAdView = 0
            lastErrorCode = null
            layoutSyncEpoch = 0
            activeBannerRequestToken = 0L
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
            if (!adState.isNetworkAvailable) {
                sawOfflineSinceLastLoad = true
                if (localLoadStatus == AdLoadStatus.LOADING || isRefreshInFlight) {
                    hadOfflineDuringInFlight = true
                }
            }
            if (adView != null && !destroyedBannerViews.contains(adView)) {
                try { adView.pause() } catch (_: Throwable) {}
            }
        } else {
            val pausedAt = suppressedOrPausedAtElapsedMs
            suppressedOrPausedAtElapsedMs = 0L
            if (pausedAt > 0L &&
                !hadOfflineDuringInFlight &&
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
            val hadOffline = sawOfflineSinceLastLoad
            val offlineInFlight = hadOfflineDuringInFlight
            pendingLongPauseRefreshOnResume = false
            hadOfflineDuringInFlight = false
            tryResetRetryForRecovery(
                triggerName = "suppression cleared",
                bypassCooldown = true,
                forceRefreshIfStaleLoaded = forceLongPause || hadOffline,
                forceResetInFlight = offlineInFlight
            )
        }
    }

    val latestCanShow by rememberUpdatedState(canShow)
    val latestActiveAdView by rememberUpdatedState(activeAdView)
    val latestTryReset by rememberUpdatedState { trigger: String, bypass: Boolean, longPause: Boolean, forceInFlight: Boolean ->
        tryResetRetryForRecovery(
            triggerName = trigger,
            bypassCooldown = bypass,
            forceRefreshIfStaleLoaded = longPause,
            forceResetInFlight = forceInFlight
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
                    adManager.refreshNetworkStatus(context)
                    val now = android.os.SystemClock.elapsedRealtime()
                    val pausedAt = backgroundPausedAtElapsedMs
                    val wasPaused = pausedAt > 0L
                    val isLongBackgroundPause =
                        wasPaused && (now - pausedAt) >= BACKGROUND_REFRESH_RESUME_THRESHOLD_MS
                    val isCurrentlyOnline = adManager.adState.value.isNetworkAvailable
                    val effectiveCanShow = latestCanShow && isCurrentlyOnline
                    if (effectiveCanShow) {
                        backgroundPausedAtElapsedMs = 0L
                        if (adView != null && !destroyedBannerViews.contains(adView)) {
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
                        pendingLongPauseRefreshOnResume = false
                        val hadOffline = sawOfflineSinceLastLoad
                        val offlineInFlight = hadOfflineDuringInFlight
                        hadOfflineDuringInFlight = false
                        latestTryReset(
                            "ON_RESUME",
                            wasPaused || hadOffline || offlineInFlight,
                            isLongBackgroundPause || hadOffline,
                            offlineInFlight
                        )
                    } else {
                        if (!isCurrentlyOnline) {
                            sawOfflineSinceLastLoad = true
                            if (localLoadStatus == AdLoadStatus.LOADING || isRefreshInFlight) {
                                hadOfflineDuringInFlight = true
                            }
                            // Preserve backgroundPausedAtElapsedMs across offline visits so cumulative pause isn't lost
                        } else {
                            backgroundPausedAtElapsedMs = 0L
                        }
                        if (isLongBackgroundPause || sawOfflineSinceLastLoad) {
                            pendingLongPauseRefreshOnResume = true
                        }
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
                    destroyBannerOnce(adView, recordLifecycleDestroyAfterLoad = true)
                }
                else -> {}
            }
        }
        isLifecycleStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Automatically retry when connectivity returns or validates after prior failure
    LaunchedEffect(adState.isNetworkAvailable, adState.isNetworkValidated) {
        val reconnected = !previousNetworkAvailable && adState.isNetworkAvailable
        val becameValidated = adState.isNetworkAvailable && !previousNetworkValidated && adState.isNetworkValidated
        previousNetworkAvailable = adState.isNetworkAvailable
        previousNetworkValidated = adState.isNetworkValidated
        if (!adState.isNetworkAvailable) {
            sawOfflineSinceLastLoad = true
            if (localLoadStatus == AdLoadStatus.LOADING || isRefreshInFlight) {
                hadOfflineDuringInFlight = true
            }
        }
        if (reconnected || becameValidated) {
            val hadOffline = sawOfflineSinceLastLoad
            val offlineInFlight = hadOfflineDuringInFlight
            hadOfflineDuringInFlight = false
            tryResetRetryForRecovery(
                triggerName = if (reconnected) "network reconnect" else "network validated",
                bypassCooldown = true,
                forceRefreshIfStaleLoaded = hadOffline,
                forceResetInFlight = offlineInFlight
            )
        }
    }

    // Respond to manual Refresh Ad Status / SDK recovery signals
    LaunchedEffect(adState.recoveryEpoch) {
        if (adState.recoveryEpoch != previousRecoveryEpoch) {
            previousRecoveryEpoch = adState.recoveryEpoch
            val hadOffline = sawOfflineSinceLastLoad
            val offlineInFlight = hadOfflineDuringInFlight
            hadOfflineDuringInFlight = false
            tryResetRetryForRecovery(
                triggerName = "manual refresh",
                bypassCooldown = true,
                forceRefreshIfStaleLoaded = hadOffline,
                forceResetInFlight = offlineInFlight
            )
        }
    }

    // Recover immediately when delayed GMA SDK mediation/adapters finish initializing (0 -> >0 ready)
    LaunchedEffect(adState.readyAdaptersCount) {
        val becameReady = previousReadyAdaptersCount == 0 && adState.readyAdaptersCount > 0
        previousReadyAdaptersCount = adState.readyAdaptersCount
        if (becameReady) {
            tryResetRetryForRecovery(
                triggerName = "adapters ready",
                bypassCooldown = true
            )
        }
    }

    // Recover immediately if an earlier -3 unattached/unmeasured failure now has attached non-zero layout bounds
    LaunchedEffect(isAdViewAttached, adViewWidthPx) {
        if (isAdViewAttached && adViewWidthPx > 0 && lastErrorCode == -3 && localLoadStatus == AdLoadStatus.FAILED) {
            tryResetRetryForRecovery(
                triggerName = "adview layout ready",
                bypassCooldown = true
            )
        }
    }

    suspend fun submitBannerLoadSafely(
        targetView: AdView,
        token: Long,
        isRefresh: Boolean
    ): Boolean {
        adManager.recordPlacementRequestCreated(visibilityContext.location, adUnitId)
        prepareBannerViewForRequest(targetView)
        val ready = awaitBannerViewReadyForRequest(targetView) {
            destroyedBannerViews.contains(targetView) || !canShow || !isLifecycleStarted || !adState.isNetworkAvailable
        }
        if (!ready || destroyedBannerViews.contains(targetView)) {
            val reason = "AdView not attached or measured (attached=${targetView.isAttachedToWindow}, size=${targetView.width}x${targetView.height}) — load skipped"
            Log.w(ZEROX_ADS_TAG, "$reason: location=${visibilityContext.location}")
            requestTracker.tryRecordFailure(token)
            activeBannerRequestToken = 0L
            inFlightStartedElapsedMs = 0L
            isRefreshInFlight = false
            adManager.recordPlacementErrorDetail(
                location = visibilityContext.location,
                errorCode = -3,
                errorDomain = "app.adview",
                errorMessage = reason,
                markNotSubmitted = true
            )
            val pausedOrDestroyed = destroyedBannerViews.contains(targetView) ||
                !canShow ||
                !isLifecycleStarted ||
                !adState.isNetworkAvailable
            if (pausedOrDestroyed) {
                if (!isRefresh && !hasEverLoadedAd) {
                    hasIssuedInitialLoad = false
                    localLoadStatus = AdLoadStatus.IDLE
                } else if (isRefresh && hasEverLoadedAd && localLoadStatus == AdLoadStatus.LOADED) {
                    pendingInPlaceRefresh = true
                }
            } else {
                consecutiveFailures += 1
                lastErrorCode = -3
                if (!isRefresh && !hasEverLoadedAd) {
                    localLoadStatus = AdLoadStatus.FAILED
                    adManager.recordBannerStatus(
                        location = visibilityContext.location,
                        status = AdLoadStatus.FAILED,
                        errorMessage = reason,
                        errorCode = -3
                    )
                } else if (isRefresh && hasEverLoadedAd && localLoadStatus == AdLoadStatus.LOADED) {
                    hasBackgroundRefreshFailure = true
                }
            }
            return false
        }
        activeBannerRequestToken = token
        adManager.recordPlacementRequestSubmitted(visibilityContext.location, adUnitId)
        if (!isRefresh) {
            adManager.recordBannerStatus(
                location = visibilityContext.location,
                status = AdLoadStatus.LOADING
            )
        }
        return try {
            adManager.loadBannerAd(targetView)
            true
        } catch (t: Throwable) {
            activeBannerRequestToken = 0L
            inFlightStartedElapsedMs = 0L
            isRefreshInFlight = false
            val errStr = "AdView.loadAd threw: ${t.message ?: "unknown error"}"
            Log.e(ZEROX_ADS_TAG, "$errStr: location=${visibilityContext.location}", t)
            requestTracker.tryRecordFailure(token)
            consecutiveFailures += 1
            adManager.recordPlacementErrorDetail(
                location = visibilityContext.location,
                errorCode = null,
                errorDomain = "app.loadAd",
                errorMessage = errStr,
                markNotSubmitted = true
            )
            if (!isRefresh && !hasEverLoadedAd) {
                localLoadStatus = AdLoadStatus.FAILED
                adManager.recordBannerStatus(
                    location = visibilityContext.location,
                    status = AdLoadStatus.FAILED,
                    errorMessage = errStr
                )
            } else {
                hasBackgroundRefreshFailure = true
            }
            false
        }
    }

    // Request executor: intentionally NOT keyed on localLoadStatus / isRefreshInFlight / pendingInPlaceRefresh
    // so Snapshot mutations while awaiting AdView attach/measure never self-cancel the suspended coroutine.
    LaunchedEffect(
        canShow,
        isLifecycleStarted,
        adState.isNetworkAvailable,
        adState.isSdkInitialized,
        activeAdView,
        adUnitId,
        bannerReloadTrigger
    ) {
        if (!canShow || !isLifecycleStarted || !adState.isNetworkAvailable || !adState.isSdkInitialized) {
            return@LaunchedEffect
        }
        val currentView = activeAdView ?: return@LaunchedEffect
        if (destroyedBannerViews.contains(currentView)) {
            return@LaunchedEffect
        }

        if (pendingInPlaceRefresh) {
            if (isRefreshInFlight || (!hasEverLoadedAd && localLoadStatus == AdLoadStatus.LOADING)) {
                return@LaunchedEffect
            }
            pendingInPlaceRefresh = false
            pendingScheduledRetry = false
            hasBackgroundRefreshFailure = false
            sawOfflineSinceLastLoad = false
            hadOfflineDuringInFlight = false
            isRefreshInFlight = true
            inFlightStartedElapsedMs = android.os.SystemClock.elapsedRealtime()
            val token = requestTracker.beginRequest()
            var loadAttemptFinished = false
            try {
                Log.w(ZEROX_ADS_TAG, "Banner recovery refresh start: location=${visibilityContext.location}, unit=$adUnitId")
                submitBannerLoadSafely(currentView, token, isRefresh = true)
                loadAttemptFinished = true
            } finally {
                if (!loadAttemptFinished && !destroyedBannerViews.contains(currentView)) {
                    activeBannerRequestToken = 0L
                    isRefreshInFlight = false
                    inFlightStartedElapsedMs = 0L
                    pendingInPlaceRefresh = true
                }
            }
            return@LaunchedEffect
        }

        val shouldRunInitial = !hasIssuedInitialLoad && localLoadStatus == AdLoadStatus.IDLE
        val shouldRunScheduledRetry = pendingScheduledRetry
        if (!shouldRunInitial && !shouldRunScheduledRetry) {
            return@LaunchedEffect
        }
        if (isRefreshInFlight || (!hasEverLoadedAd && localLoadStatus == AdLoadStatus.LOADING)) {
            pendingScheduledRetry = false
            return@LaunchedEffect
        }

        val isBackgroundRefreshRetry = shouldRunScheduledRetry && hasEverLoadedAd && localLoadStatus == AdLoadStatus.LOADED
        if (shouldRunScheduledRetry && hasEverLoadedAd && localLoadStatus == AdLoadStatus.LOADED && !hasBackgroundRefreshFailure) {
            pendingScheduledRetry = false
            return@LaunchedEffect
        }

        if (isBackgroundRefreshRetry) {
            pendingScheduledRetry = false
            hasBackgroundRefreshFailure = false
            isProactiveWakeRefresh = false
            isRefreshInFlight = true
            inFlightStartedElapsedMs = android.os.SystemClock.elapsedRealtime()
            val token = requestTracker.beginRequest()
            var loadAttemptFinished = false
            try {
                Log.w(ZEROX_ADS_TAG, "Banner background refresh retry #$consecutiveFailures: location=${visibilityContext.location}, unit=$adUnitId")
                submitBannerLoadSafely(currentView, token, isRefresh = true)
                loadAttemptFinished = true
            } finally {
                if (!loadAttemptFinished && !destroyedBannerViews.contains(currentView)) {
                    activeBannerRequestToken = 0L
                    isRefreshInFlight = false
                    inFlightStartedElapsedMs = 0L
                    hasBackgroundRefreshFailure = true
                }
            }
            return@LaunchedEffect
        }

        val prevStatusBeforeLoad = localLoadStatus
        val prevHasIssuedInitial = hasIssuedInitialLoad
        pendingScheduledRetry = false
        hasIssuedInitialLoad = true
        isProactiveWakeRefresh = false
        sawOfflineSinceLastLoad = false
        hadOfflineDuringInFlight = false
        inFlightStartedElapsedMs = android.os.SystemClock.elapsedRealtime()
        localLoadStatus = AdLoadStatus.LOADING
        val token = requestTracker.beginRequest()
        var loadAttemptFinished = false
        try {
            if (shouldRunInitial) {
                Log.w(ZEROX_ADS_TAG, "Banner request start: location=${visibilityContext.location}, unit=$adUnitId, testMode=${AdMobConfig.IS_TEST_MODE}")
            } else {
                Log.w(ZEROX_ADS_TAG, "Banner retry #$consecutiveFailures: location=${visibilityContext.location}, unit=$adUnitId")
            }
            val submitted = submitBannerLoadSafely(currentView, token, isRefresh = false)
            loadAttemptFinished = true
            if (submitted) {
                val postLoadState = adManager.adState.value
                val postDiag = postLoadState.diagnosticsFor(visibilityContext.location)
                if (localLoadStatus == AdLoadStatus.LOADING && postDiag.status != AdLoadStatus.LOADING && postDiag.status != AdLoadStatus.IDLE) {
                    activeBannerRequestToken = 0L
                    inFlightStartedElapsedMs = 0L
                    if (postDiag.status == AdLoadStatus.LOADED) {
                        hasEverLoadedAd = true
                        hasBackgroundRefreshFailure = false
                        consecutiveFailures = 0
                        lastErrorCode = null
                        lastLoadedElapsedMs = android.os.SystemClock.elapsedRealtime()
                        layoutSyncEpoch += 1
                    } else {
                        if (consecutiveFailures == 0) {
                            consecutiveFailures = 1
                        }
                        if (lastErrorCode == null) {
                            lastErrorCode = postDiag.lastErrorCode
                        }
                    }
                    localLoadStatus = postDiag.status
                }
            }
        } finally {
            if (!loadAttemptFinished && !destroyedBannerViews.contains(currentView)) {
                activeBannerRequestToken = 0L
                inFlightStartedElapsedMs = 0L
                hasIssuedInitialLoad = prevHasIssuedInitial
                localLoadStatus = prevStatusBeforeLoad
            }
        }
    }

    // Bounded exponential backoff & calm cooldown scheduler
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
        pendingInPlaceRefresh,
        pendingScheduledRetry
    ) {
        if (!canShow || !isLifecycleStarted || !adState.isNetworkAvailable || !adState.isSdkInitialized) {
            adManager.recordPlacementRetrySchedule(visibilityContext.location, consecutiveFailures, null)
            return@LaunchedEffect
        }
        val currentView = activeAdView ?: return@LaunchedEffect
        if (destroyedBannerViews.contains(currentView) || pendingInPlaceRefresh || pendingScheduledRetry || isRefreshInFlight) {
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
            adManager.recordPlacementRetrySchedule(visibilityContext.location, consecutiveFailures, null)
            if ((effectiveRetryStatus == AdLoadStatus.NO_FILL || effectiveRetryStatus == AdLoadStatus.FAILED) &&
                consecutiveFailures > AdRetryPolicy.MAX_AUTO_RETRIES
            ) {
                Log.w(ZEROX_ADS_TAG, "Banner recovery cycle cap reached ($consecutiveFailures failures): location=${visibilityContext.location}, lastCode=$lastErrorCode")
            }
            return@LaunchedEffect
        }

        adManager.recordPlacementRetrySchedule(
            location = visibilityContext.location,
            retryAttempt = consecutiveFailures,
            nextRetryWallTimeMs = System.currentTimeMillis() + retryDelayMs
        )
        delay(retryDelayMs)

        val viewToReload = activeAdView
        if (canShow &&
            isLifecycleStarted &&
            adState.isSdkInitialized &&
            adManager.refreshNetworkStatus(context) &&
            viewToReload != null &&
            !destroyedBannerViews.contains(viewToReload) &&
            !isRefreshInFlight &&
            (!hasEverLoadedAd || hasBackgroundRefreshFailure || localLoadStatus != AdLoadStatus.LOADED)
        ) {
            pendingScheduledRetry = true
            bannerReloadTrigger += 1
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
            activeBannerRequestToken = 0L
            inFlightStartedElapsedMs = 0L
            isRefreshInFlight = false
            isProactiveWakeRefresh = false
            hasBackgroundRefreshFailure = false
            val timeoutMsg = "Code -2 (TIMEOUT): Banner load callback timed out after ${AD_LOAD_TIMEOUT_MS / 1000}s"
            Log.e(ZEROX_ADS_TAG, "$timeoutMsg: location=${visibilityContext.location}, unit=$adUnitId, refreshTimeout=$watchingRefresh")
            lastErrorCode = -2
            consecutiveFailures += 1
            consecutiveTimeoutsOnAdView += 1
            adManager.recordPlacementErrorDetail(
                location = visibilityContext.location,
                errorCode = -2,
                errorDomain = "app.timeout",
                errorMessage = timeoutMsg
            )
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
            if (consecutiveTimeoutsOnAdView >= MAX_CONSECUTIVE_TIMEOUTS_BEFORE_RECREATE) {
                Log.w(ZEROX_ADS_TAG, "Recreating wedged AdView after $consecutiveTimeoutsOnAdView timeouts: location=${visibilityContext.location}")
                destroyBannerOnce(activeAdView, recordLifecycleDestroyAfterLoad = false)
                consecutiveTimeoutsOnAdView = 0
                hasIssuedInitialLoad = false
                localLoadStatus = AdLoadStatus.IDLE
                adViewRecreationEpoch += 1
            }
        }
    }

    // State A: Permitted banner container visibility (independent of AdMob creative delivery)
    // State B: Live AdMob ad creative visibility (strictly requires real loaded AdMob creative)
    val isAdContentVisible = isContainerVisible &&
        canShow &&
        adState.canRequestAds &&
        localLoadStatus == AdLoadStatus.LOADED
    // Keep AdView measured & VISIBLE while eligible and IDLE/LOADING so AdMob WebView/ActiveView
    // renders into non-zero dimensions, while keeping alpha = 0f and touches blocked until LOADED.
    val shouldMeasureAdView = isContainerVisible &&
        canShow &&
        adState.canRequestAds &&
        (isAdContentVisible ||
            localLoadStatus == AdLoadStatus.IDLE ||
            localLoadStatus == AdLoadStatus.LOADING)

    LaunchedEffect(isContainerVisible) {
        onBannerVisibleChanged?.invoke(isContainerVisible)
    }

    LaunchedEffect(
        visibilityContext.location,
        isAdViewAttached,
        adViewWidthPx,
        adViewHeightPx,
        isContainerVisible,
        containerHeightPx
    ) {
        adManager.recordPlacementRenderState(
            location = visibilityContext.location,
            adViewAttachedToWindow = isAdViewAttached,
            adViewWidthPx = adViewWidthPx,
            adViewHeightPx = adViewHeightPx,
            containerVisible = isContainerVisible,
            containerHeightPx = containerHeightPx
        )
    }

    Box(
        modifier = (if (isContainerVisible) {
            modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 64.dp)
                .clip(RoundedCornerShape(12.dp))
                .clipToBounds()
                .border(
                    1.dp,
                    SurfaceTitaniumBorderBright.copy(alpha = if (isAdContentVisible) 0.65f else 0.42f),
                    RoundedCornerShape(12.dp)
                )
                .background(Color(0xFF060A14))
                .onGloballyPositioned { coords ->
                    val h = coords.size.height
                    if (containerHeightPx != h) {
                        containerHeightPx = h
                    }
                }
                .testTag(testTagName)
        } else {
            Modifier
                .fillMaxWidth()
                .clipToBounds()
        }).layout { measurable, constraints ->
            val measureConstraints = if (isContainerVisible) {
                constraints
            } else {
                constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
            }
            val placeable = measurable.measure(measureConstraints)
            if (isContainerVisible) {
                layout(placeable.width, placeable.height) {
                    placeable.placeRelative(0, 0)
                }
            } else {
                layout(placeable.width, 0) {
                    // Collapsed to 0px only when placement container itself is disallowed or another app is active
                    placeable.placeRelative(0, 0)
                }
            }
        },
        contentAlignment = Alignment.CenterStart
    ) {
        if (isContainerVisible && !isAdContentVisible) {
            // Honest, non-interactive standby slot preserving container geometry on NO_FILL / LOADING / warmup
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("${testTagName}_standby"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = SurfaceTitaniumBorder.copy(alpha = 0.45f)
                    ) {
                        Text(
                            text = "AD SPACE",
                            color = TextMuted,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = if (adState.isNetworkAvailable) {
                            "Sponsored slot ready"
                        } else {
                            "Sponsored slot • Offline"
                        },
                        color = TextMuted,
                        fontSize = 10.5.sp
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isContainerVisible || !shouldMeasureAdView) Modifier.clipToBounds() else Modifier)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (isAdContentVisible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp)
                        .testTag("${testTagName}_creative"),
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

            // Never instantiate an AdView before both UMP consent AND MobileAds SDK initialization finish
            if (adState.canRequestAds && adState.isSdkInitialized) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isContainerVisible || !shouldMeasureAdView) Modifier.clipToBounds() else Modifier)
                ) {
                    if (maxWidth.value < 1f) {
                        return@BoxWithConstraints
                    }
                    val measuredWidthDp = maxWidth.value.toInt().takeIf { it > 0 }
                    val adaptiveWidthDp = adManager.computeAnchoredAdaptiveWidthDp(context, measuredWidthDp)

                    key(adUnitId, adViewRecreationEpoch) {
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
                                        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                                            override fun onViewAttachedToWindow(v: View) {
                                                if (activeAdView === this@apply) {
                                                    isAdViewAttached = true
                                                }
                                            }

                                            override fun onViewDetachedFromWindow(v: View) {
                                                if (activeAdView === this@apply) {
                                                    isAdViewAttached = false
                                                }
                                            }
                                        })
                                        addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                                            if (activeAdView === this@apply) {
                                                val w = (right - left).coerceAtLeast(0)
                                                val h = (bottom - top).coerceAtLeast(0)
                                                if (adViewWidthPx != w) adViewWidthPx = w
                                                if (adViewHeightPx != h) adViewHeightPx = h
                                                if (isAttachedToWindow && !isAdViewAttached) isAdViewAttached = true
                                            }
                                        }
                                        adListener = object : AdListener() {
                                            override fun onAdLoaded() {
                                                if (destroyedBannerViews.contains(this@apply)) return
                                                inFlightStartedElapsedMs = 0L
                                                isRefreshInFlight = false
                                                pendingInPlaceRefresh = false
                                                pendingScheduledRetry = false
                                                isProactiveWakeRefresh = false
                                                consecutiveTimeoutsOnAdView = 0
                                                val wasAlreadyLoaded = hasEverLoadedAd && localLoadStatus == AdLoadStatus.LOADED
                                                val token = activeBannerRequestToken.takeIf { it > 0L } ?: requestTracker.currentToken()
                                                activeBannerRequestToken = 0L
                                                val shouldCountLoaded = requestTracker.tryRecordLoaded(token)
                                                val respId = try { this@apply.responseInfo?.responseId } catch (_: Throwable) { null }
                                                Log.w(ZEROX_ADS_TAG, "Banner LOADED: location=${visibilityContext.location}, unit=$adUnitId, widthDp=$adaptiveWidthDp, responseId=$respId, counted=$shouldCountLoaded, refresh=$wasAlreadyLoaded")
                                                hasEverLoadedAd = true
                                                hasBackgroundRefreshFailure = false
                                                sawOfflineSinceLastLoad = false
                                                hadOfflineDuringInFlight = false
                                                lastLoadedElapsedMs = android.os.SystemClock.elapsedRealtime()
                                                localLoadStatus = AdLoadStatus.LOADED
                                                lastErrorCode = null
                                                consecutiveFailures = 0
                                                layoutSyncEpoch += 1
                                                this@apply.post {
                                                    if (!destroyedBannerViews.contains(this@apply)) {
                                                        if (latestCanShow) {
                                                            (parent as? View)?.visibility = View.VISIBLE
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
                                                consecutiveTimeoutsOnAdView = 0
                                                val isPassiveAutoRefreshFailure =
                                                    hasEverLoadedAd &&
                                                        localLoadStatus == AdLoadStatus.LOADED &&
                                                        !wasExplicitRefreshInFlight
                                                if (isPassiveAutoRefreshFailure) {
                                                    if (!requestTracker.tryRecordAutoRefreshFailure(android.os.SystemClock.elapsedRealtime())) {
                                                        Log.w(ZEROX_ADS_TAG, "Banner duplicate background refresh failure ignored: location=${visibilityContext.location}, code=${adError.code}")
                                                        return
                                                    }
                                                } else {
                                                    val tokenToFail = activeBannerRequestToken.takeIf { it > 0L } ?: requestTracker.currentToken()
                                                    if (!requestTracker.tryRecordFailure(tokenToFail)) {
                                                        Log.w(ZEROX_ADS_TAG, "Banner duplicate failure ignored after timeout/prior failure: location=${visibilityContext.location}, code=${adError.code}")
                                                        return
                                                    }
                                                    activeBannerRequestToken = 0L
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
                                                adManager.recordPlacementErrorDetail(
                                                    location = visibilityContext.location,
                                                    errorCode = adError.code,
                                                    errorDomain = adError.domain,
                                                    errorMessage = errStr
                                                )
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
                                                        // Explicit recovery refresh failed -> hide stale creative view while keeping permitted container ready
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
                                        activeBannerRequestToken = 0L
                                        inFlightStartedElapsedMs = 0L
                                        isRefreshInFlight = false
                                        pendingInPlaceRefresh = false
                                        pendingScheduledRetry = false
                                        isProactiveWakeRefresh = false
                                        hasBackgroundRefreshFailure = false
                                        hasEverLoadedAd = false
                                        hasIssuedInitialLoad = false
                                        lastLoadedElapsedMs = 0L
                                        lastErrorCode = null
                                        consecutiveFailures = 0
                                        localLoadStatus = AdLoadStatus.IDLE
                                        isAdViewAttached = isAttachedToWindow
                                        activeAdView = this
                                        if (!canShow || !isLifecycleStarted) {
                                            try { pause() } catch (_: Throwable) {}
                                        }
                                    }
                                    BannerTouchGateContainer(ctx, bannerAdView).apply {
                                        visibility = if (shouldMeasureAdView) View.VISIBLE else View.GONE
                                        alpha = if (isAdContentVisible) 1f else 0f
                                        allowTouches = isAdContentVisible
                                    }
                                } catch (t: Throwable) {
                                    inFlightStartedElapsedMs = 0L
                                    isRefreshInFlight = false
                                    val errStr = "Env note: ${t.message ?: "AdView unavailable"}"
                                    Log.e(ZEROX_ADS_TAG, "Banner AdView creation error: $errStr", t)
                                    localLoadStatus = AdLoadStatus.FAILED
                                    lastErrorCode = null
                                    consecutiveFailures += 1
                                    adManager.recordPlacementErrorDetail(
                                        location = visibilityContext.location,
                                        errorCode = null,
                                        errorDomain = "app.adview.create",
                                        errorMessage = errStr,
                                        markNotSubmitted = true
                                    )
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
                                val targetAlpha = if (isAdContentVisible) 1f else 0f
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
                                    host.allowTouches = isAdContentVisible
                                }
                                host.isClickable = isAdContentVisible
                                host.isFocusable = isAdContentVisible
                                host.descendantFocusability = if (isAdContentVisible) {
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
                                    adView.isClickable = isAdContentVisible
                                    adView.isFocusable = isAdContentVisible
                                    adView.descendantFocusability = if (isAdContentVisible) {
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
                                    destroyBannerOnce(viewToDestroy, recordLifecycleDestroyAfterLoad = true)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .wrapContentHeight()
                                .then(if (isContainerVisible || !shouldMeasureAdView) Modifier.clipToBounds() else Modifier)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dedicated opaque, clipped bottom advertisement dock placed OUTSIDE scrollable content
 * so test and live AdMob banners can never overlap game artwork, titles, buttons, or bottom nav.
 * Container visibility follows [AdManager.explainContainerHiddenReason] independently of AdMob fill status.
 */
@Composable
fun ZeroXAdBannerDock(
    visibilityContext: AdVisibilityContext,
    adManager: AdManager = GoogleAdMobManager,
    testTagName: String = "admob_banner_dock",
    modifier: Modifier = Modifier
) {
    var isContainerVisible by remember { mutableStateOf(false) }

    Surface(
        color = if (isContainerVisible) Color(0xFF050811) else Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .then(if (isContainerVisible) Modifier.clipToBounds() else Modifier)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (isContainerVisible) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = SurfaceTitaniumBorder.copy(alpha = 0.72f)
                )
            }
            AdMobAdaptiveBannerSlot(
                visibilityContext = visibilityContext,
                adManager = adManager,
                testTagName = testTagName,
                onBannerVisibleChanged = { visible -> isContainerVisible = visible },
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
    var previousNetworkValidated by remember { mutableStateOf(adState.isNetworkValidated) }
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
    var previousReadyAdaptersCount by remember { mutableIntStateOf(adState.readyAdaptersCount) }
    var sawOfflineSinceLastLoad by remember(adUnitId) { mutableStateOf(!adState.isNetworkAvailable) }
    var hadOfflineDuringInFlight by remember(adUnitId) { mutableStateOf(false) }
    val nativeRequestTracker = remember(adUnitId) { AdRequestOutcomeTracker() }

    var nativeViewAttached by remember(adUnitId) { mutableStateOf(false) }
    var nativeViewWidthPx by remember(adUnitId) { mutableIntStateOf(0) }
    var nativeViewHeightPx by remember(adUnitId) { mutableIntStateOf(0) }
    var nativeContainerHeightPx by remember(adUnitId) { mutableIntStateOf(0) }

    val isDisposed = remember(adUnitId) { AtomicBoolean(false) }

    fun tryResetNativeRetryForRecovery(
        triggerName: String,
        bypassCooldown: Boolean = false,
        forceResetInFlight: Boolean = false
    ) {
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
                forceRefreshAfterLongPause = isCreativeExpired,
                forceResetInFlight = forceResetInFlight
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
        sawOfflineSinceLastLoad = false
        hadOfflineDuringInFlight = false
        Log.w(ZEROX_ADS_TAG, "Native ad $triggerName retry reset: unit=$adUnitId, stale=$isStaleInFlight, forceInFlight=$forceResetInFlight, expired=$isCreativeExpired")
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
            if (loadedNativeAd != null && nativeStatus == AdLoadStatus.LOADED) {
                adManager.recordPlacementLifecycleEvent(
                    location = visibilityContext.location,
                    wasDestroyedAfterLoad = true
                )
            }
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
            sawOfflineSinceLastLoad = false
            hadOfflineDuringInFlight = false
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
            if (!adState.isNetworkAvailable) {
                sawOfflineSinceLastLoad = true
                if (nativeStatus == AdLoadStatus.LOADING) {
                    hadOfflineDuringInFlight = true
                }
            }
        } else {
            val pausedAt = suppressedOrPausedAtElapsedMs
            suppressedOrPausedAtElapsedMs = 0L
            if (pausedAt > 0L &&
                !hadOfflineDuringInFlight &&
                nativeStatus == AdLoadStatus.LOADING &&
                inFlightStartedElapsedMs > 0L
            ) {
                val totalSinceStart = now - inFlightStartedElapsedMs
                if (totalSinceStart < AD_LOAD_TIMEOUT_MS) {
                    inFlightStartedElapsedMs += (now - pausedAt).coerceAtLeast(0L)
                }
            }
        }
        val becameEligible = !previousCanShow && canShow
        previousCanShow = canShow
        if (becameEligible) {
            val offlineInFlight = hadOfflineDuringInFlight
            hadOfflineDuringInFlight = false
            tryResetNativeRetryForRecovery(
                triggerName = "suppression cleared",
                bypassCooldown = true,
                forceResetInFlight = offlineInFlight
            )
        }
    }

    var nativePausedAtElapsedMs by remember(adUnitId) { mutableLongStateOf(0L) }
    val latestNativeCanShow by rememberUpdatedState(canShow)
    val latestNativeResumeReset by rememberUpdatedState { bypassCooldown: Boolean, forceInFlight: Boolean ->
        tryResetNativeRetryForRecovery(
            triggerName = "ON_RESUME",
            bypassCooldown = bypassCooldown,
            forceResetInFlight = forceInFlight
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isLifecycleStarted = true
                Lifecycle.Event.ON_RESUME -> {
                    isLifecycleStarted = true
                    adManager.refreshNetworkStatus(context)
                    val wasPaused = nativePausedAtElapsedMs > 0L
                    val isCurrentlyOnline = adManager.adState.value.isNetworkAvailable
                    if (!isCurrentlyOnline) {
                        sawOfflineSinceLastLoad = true
                        if (nativeStatus == AdLoadStatus.LOADING) {
                            hadOfflineDuringInFlight = true
                        }
                    } else if (latestNativeCanShow) {
                        nativePausedAtElapsedMs = 0L
                        val offlineInFlight = hadOfflineDuringInFlight
                        hadOfflineDuringInFlight = false
                        latestNativeResumeReset(wasPaused || offlineInFlight, offlineInFlight)
                    } else {
                        nativePausedAtElapsedMs = 0L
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
                    if (loadedNativeAd != null && nativeStatus == AdLoadStatus.LOADED) {
                        adManager.recordPlacementLifecycleEvent(
                            location = visibilityContext.location,
                            wasDestroyedAfterLoad = true
                        )
                    }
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

    // Automatically recover native ads when network reconnects or validates after failure/exhaustion
    LaunchedEffect(adState.isNetworkAvailable, adState.isNetworkValidated) {
        val reconnected = !previousNetworkAvailable && adState.isNetworkAvailable
        val becameValidated = adState.isNetworkAvailable && !previousNetworkValidated && adState.isNetworkValidated
        previousNetworkAvailable = adState.isNetworkAvailable
        previousNetworkValidated = adState.isNetworkValidated
        if (!adState.isNetworkAvailable) {
            sawOfflineSinceLastLoad = true
            if (nativeStatus == AdLoadStatus.LOADING) {
                hadOfflineDuringInFlight = true
            }
        }
        if (reconnected || becameValidated) {
            val offlineInFlight = hadOfflineDuringInFlight
            hadOfflineDuringInFlight = false
            tryResetNativeRetryForRecovery(
                triggerName = if (reconnected) "network reconnect" else "network validated",
                bypassCooldown = true,
                forceResetInFlight = offlineInFlight
            )
        }
    }

    // Respond to manual Refresh Ad Status / recovery signals
    LaunchedEffect(adState.recoveryEpoch) {
        if (adState.recoveryEpoch != previousRecoveryEpoch) {
            previousRecoveryEpoch = adState.recoveryEpoch
            val offlineInFlight = hadOfflineDuringInFlight
            hadOfflineDuringInFlight = false
            tryResetNativeRetryForRecovery(
                triggerName = "manual refresh",
                bypassCooldown = true,
                forceResetInFlight = offlineInFlight
            )
        }
    }

    // Recover immediately when delayed GMA SDK mediation/adapters finish initializing (0 -> >0 ready)
    LaunchedEffect(adState.readyAdaptersCount) {
        val becameReady = previousReadyAdaptersCount == 0 && adState.readyAdaptersCount > 0
        previousReadyAdaptersCount = adState.readyAdaptersCount
        if (becameReady) {
            tryResetNativeRetryForRecovery(
                triggerName = "adapters ready",
                bypassCooldown = true
            )
        }
    }

    LaunchedEffect(canShow, isLifecycleStarted, adState.isNetworkAvailable, adState.isSdkInitialized, adUnitId, reloadTrigger) {
        if (!canShow || !isLifecycleStarted || !adState.isNetworkAvailable || !adState.isSdkInitialized) {
            adManager.recordPlacementRetrySchedule(visibilityContext.location, consecutiveFailures, null)
            return@LaunchedEffect
        }
        // Keep previously loaded NativeAd across temporary suppression or lifecycle pause without issuing a duplicate request
        if (loadedNativeAd != null && nativeStatus == AdLoadStatus.LOADED) {
            return@LaunchedEffect
        }

        // Never issue a duplicate concurrent Native ad request if one is already actively LOADING
        if (inFlightKey != null && nativeStatus == AdLoadStatus.LOADING) {
            return@LaunchedEffect
        }
        val requestKey = "$adUnitId#$reloadTrigger"
        inFlightKey = requestKey

        try {
            sawOfflineSinceLastLoad = false
            hadOfflineDuringInFlight = false
            inFlightStartedElapsedMs = android.os.SystemClock.elapsedRealtime()
            nativeStatus = AdLoadStatus.LOADING
            val requestToken = nativeRequestTracker.beginRequest()
            Log.w(ZEROX_ADS_TAG, "Native ad request start: unit=$adUnitId, testMode=${AdMobConfig.IS_TEST_MODE}")
            adManager.recordPlacementRequestCreated(visibilityContext.location, adUnitId)
            adManager.recordPlacementRequestSubmitted(visibilityContext.location, adUnitId)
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
                    sawOfflineSinceLastLoad = false
                    hadOfflineDuringInFlight = false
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
                        adManager.recordPlacementErrorDetail(
                            location = visibilityContext.location,
                            errorCode = adError.code,
                            errorDomain = adError.domain,
                            errorMessage = msg
                        )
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
            adManager.recordPlacementErrorDetail(
                location = visibilityContext.location,
                errorCode = null,
                errorDomain = "app.loadNative",
                errorMessage = msg,
                markNotSubmitted = true
            )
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
            adManager.recordPlacementRetrySchedule(visibilityContext.location, consecutiveFailures, null)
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
            adManager.recordPlacementRetrySchedule(visibilityContext.location, consecutiveFailures, null)
            if ((nativeStatus == AdLoadStatus.NO_FILL || nativeStatus == AdLoadStatus.FAILED) &&
                consecutiveFailures > AdRetryPolicy.MAX_AUTO_RETRIES
            ) {
                Log.w(ZEROX_ADS_TAG, "Native ad recovery cycle cap reached ($consecutiveFailures failures): unit=$adUnitId, lastCode=$lastErrorCode")
            }
            return@LaunchedEffect
        }

        adManager.recordPlacementRetrySchedule(
            location = visibilityContext.location,
            retryAttempt = consecutiveFailures,
            nextRetryWallTimeMs = System.currentTimeMillis() + retryDelayMs
        )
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
            adManager.recordPlacementErrorDetail(
                location = visibilityContext.location,
                errorCode = -2,
                errorDomain = "app.timeout",
                errorMessage = timeoutMsg
            )
            adManager.recordNativeStatus(
                status = AdLoadStatus.FAILED,
                errorMessage = timeoutMsg,
                errorCode = -2
            )
        }
    }

    val isNativeRenderedVisible = canShow && loadedNativeAd != null && nativeStatus == AdLoadStatus.LOADED
    LaunchedEffect(
        visibilityContext.location,
        nativeViewAttached,
        nativeViewWidthPx,
        nativeViewHeightPx,
        isNativeRenderedVisible,
        nativeContainerHeightPx
    ) {
        adManager.recordPlacementRenderState(
            location = visibilityContext.location,
            adViewAttachedToWindow = nativeViewAttached,
            adViewWidthPx = nativeViewWidthPx,
            adViewHeightPx = nativeViewHeightPx,
            containerVisible = isNativeRenderedVisible,
            containerHeightPx = if (isNativeRenderedVisible) nativeContainerHeightPx else 0
        )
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
            .onGloballyPositioned { coords ->
                val h = coords.size.height
                if (nativeContainerHeightPx != h) {
                    nativeContainerHeightPx = h
                }
            }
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
                factory = { ctx ->
                    buildNativeAdView(ctx).apply {
                        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                            override fun onViewAttachedToWindow(v: View) {
                                nativeViewAttached = true
                            }

                            override fun onViewDetachedFromWindow(v: View) {
                                nativeViewAttached = false
                            }
                        })
                        addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                            nativeViewWidthPx = (right - left).coerceAtLeast(0)
                            nativeViewHeightPx = (bottom - top).coerceAtLeast(0)
                            if (isAttachedToWindow && !nativeViewAttached) nativeViewAttached = true
                        }
                    }
                },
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
