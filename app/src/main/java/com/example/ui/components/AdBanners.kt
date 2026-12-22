package com.example.ui.components

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button as AndroidButton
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
import com.google.android.gms.ads.AdLoader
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isInspectionMode = LocalInspectionMode.current
    val adState by adManager.adState.collectAsState()

    LaunchedEffect(context) {
        adManager.refreshNetworkStatus(context)
    }

    val canShow = remember(adState, visibilityContext) {
        adManager.canDisplayAds(visibilityContext)
    }

    if (!canShow || isInspectionMode) {
        return
    }

    var localLoadStatus by remember(adUnitId, visibilityContext.location) {
        mutableStateOf(AdLoadStatus.LOADING)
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
    var activeAdView by remember(adUnitId) { mutableStateOf<AdView?>(null) }
    var isLifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    val destroyedBannerViews = remember {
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

    DisposableEffect(adUnitId) {
        onDispose {
            destroyBannerOnce(activeAdView)
        }
    }

    DisposableEffect(lifecycleOwner, activeAdView) {
        val adView = activeAdView
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    isLifecycleStarted = true
                }
                Lifecycle.Event.ON_RESUME -> {
                    isLifecycleStarted = true
                    if (adView != null && !destroyedBannerViews.contains(adView)) {
                        try { adView.resume() } catch (_: Throwable) {}
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isLifecycleStarted = false
                    if (adView != null && !destroyedBannerViews.contains(adView)) {
                        try { adView.pause() } catch (_: Throwable) {}
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    isLifecycleStarted = false
                }
                Lifecycle.Event.ON_DESTROY -> {
                    isLifecycleStarted = false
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

    LaunchedEffect(
        localLoadStatus,
        consecutiveFailures,
        lastErrorCode,
        isLifecycleStarted,
        canShow,
        adState.isNetworkAvailable,
        adState.isSdkInitialized,
        activeAdView,
        adUnitId
    ) {
        if (!canShow || !isLifecycleStarted || !adState.isNetworkAvailable || !adState.isSdkInitialized) {
            return@LaunchedEffect
        }
        val currentView = activeAdView ?: return@LaunchedEffect
        if (destroyedBannerViews.contains(currentView)) {
            return@LaunchedEffect
        }

        if (!hasIssuedInitialLoad && localLoadStatus == AdLoadStatus.IDLE) {
            hasIssuedInitialLoad = true
            localLoadStatus = AdLoadStatus.LOADING
            Log.w(ZEROX_ADS_TAG, "Banner request start: location=${visibilityContext.location}, unit=$adUnitId, testMode=${AdMobConfig.IS_TEST_MODE}")
            adManager.recordBannerStatus(
                location = visibilityContext.location,
                status = AdLoadStatus.LOADING
            )
            adManager.loadBannerAd(currentView)
            val postLoadState = adManager.adState.value
            if (localLoadStatus == AdLoadStatus.LOADING &&
                postLoadState.lastBannerLocation == visibilityContext.location &&
                postLoadState.lastBannerStatus != AdLoadStatus.LOADING
            ) {
                localLoadStatus = postLoadState.lastBannerStatus
            }
            return@LaunchedEffect
        }

        val retryDelayMs = AdRetryPolicy.computeRetryDelayMs(
            status = localLoadStatus,
            consecutiveFailures = consecutiveFailures,
            errorCode = lastErrorCode
        ) ?: return@LaunchedEffect

        delay(retryDelayMs)

        val viewToReload = activeAdView
        if (canShow &&
            isLifecycleStarted &&
            adState.isSdkInitialized &&
            adManager.refreshNetworkStatus(context) &&
            viewToReload != null &&
            !destroyedBannerViews.contains(viewToReload)
        ) {
            localLoadStatus = AdLoadStatus.LOADING
            Log.w(ZEROX_ADS_TAG, "Banner retry #$consecutiveFailures: location=${visibilityContext.location}, unit=$adUnitId")
            adManager.recordBannerStatus(
                location = visibilityContext.location,
                status = AdLoadStatus.LOADING
            )
            adManager.loadBannerAd(viewToReload)
            val postLoadState = adManager.adState.value
            if (localLoadStatus == AdLoadStatus.LOADING &&
                postLoadState.lastBannerLocation == visibilityContext.location &&
                postLoadState.lastBannerStatus != AdLoadStatus.LOADING
            ) {
                localLoadStatus = postLoadState.lastBannerStatus
            }
        }
    }

    val isBannerVisible = localLoadStatus == AdLoadStatus.LOADED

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
        } else {
            Modifier
                .fillMaxWidth()
                .clipToBounds()
        }).layout { measurable, constraints ->
            val measureConstraints = if (isBannerVisible) {
                constraints
            } else {
                constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
            }
            val placeable = measurable.measure(measureConstraints)
            if (isBannerVisible) {
                layout(placeable.width, placeable.height) {
                    placeable.placeRelative(0, 0)
                }
            } else {
                layout(placeable.width, 0) {
                    // Collapsed to 0px height when loading/no-fill/failed so layout stays clean.
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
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
                    .clipToBounds()
            ) {
                val measuredWidthDp = maxWidth.value.toInt().takeIf { it >= 220 }
                val adaptiveWidthDp = adManager.computeAnchoredAdaptiveWidthDp(context, measuredWidthDp)

                key(adUnitId) {
                    AndroidView(
                        factory = { ctx ->
                            try {
                                val adaptiveSize = AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(ctx, adaptiveWidthDp)
                                AdView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.WRAP_CONTENT
                                    )
                                    clipToOutline = true
                                    setBackgroundColor(AndroidColor.TRANSPARENT)
                                    minimumHeight = adaptiveSize.getHeightInPixels(ctx).coerceAtLeast(1)
                                    this.adUnitId = adUnitId
                                    setAdSize(adaptiveSize)
                                    visibility = View.INVISIBLE
                                    adListener = object : AdListener() {
                                        override fun onAdLoaded() {
                                            if (destroyedBannerViews.contains(this@apply)) return
                                            val respId = try { this@apply.responseInfo?.responseId } catch (_: Throwable) { null }
                                            Log.w(ZEROX_ADS_TAG, "Banner LOADED: location=${visibilityContext.location}, unit=$adUnitId, widthDp=$adaptiveWidthDp, responseId=$respId")
                                            localLoadStatus = AdLoadStatus.LOADED
                                            lastErrorCode = null
                                            consecutiveFailures = 0
                                            adManager.recordBannerStatus(
                                                location = visibilityContext.location,
                                                status = AdLoadStatus.LOADED
                                            )
                                        }

                                        override fun onAdFailedToLoad(adError: LoadAdError) {
                                            if (destroyedBannerViews.contains(this@apply)) return
                                            val (classifiedStatus, errStr) = classifyAdError(
                                                adError.code,
                                                adError.message,
                                                adError.domain
                                            )
                                            Log.e(
                                                ZEROX_ADS_TAG,
                                                "Banner FAILED: location=${visibilityContext.location}, unit=$adUnitId, code=${adError.code}, domain=${adError.domain}, msg=${adError.message}, resp=${adError.responseInfo}"
                                            )
                                            localLoadStatus = classifiedStatus
                                            lastErrorCode = adError.code
                                            consecutiveFailures += 1
                                            if (adError.code == AdRequest.ERROR_CODE_NETWORK_ERROR) {
                                                adManager.refreshNetworkStatus(context)
                                            }
                                            adManager.recordBannerStatus(
                                                location = visibilityContext.location,
                                                status = classifiedStatus,
                                                errorMessage = errStr,
                                                errorCode = adError.code
                                            )
                                        }
                                    }
                                    activeAdView = this
                                    if (isLifecycleStarted && canShow && adState.isSdkInitialized) {
                                        hasIssuedInitialLoad = true
                                        localLoadStatus = AdLoadStatus.LOADING
                                        Log.w(ZEROX_ADS_TAG, "Banner initial load: location=${visibilityContext.location}, unit=$adUnitId, widthDp=$adaptiveWidthDp, testMode=${AdMobConfig.IS_TEST_MODE}")
                                        adManager.recordBannerStatus(
                                            location = visibilityContext.location,
                                            status = AdLoadStatus.LOADING
                                        )
                                        adManager.loadBannerAd(this)
                                        val postLoadState = adManager.adState.value
                                        if (localLoadStatus == AdLoadStatus.LOADING &&
                                            postLoadState.lastBannerLocation == visibilityContext.location &&
                                            postLoadState.lastBannerStatus != AdLoadStatus.LOADING
                                        ) {
                                            localLoadStatus = postLoadState.lastBannerStatus
                                        }
                                    } else {
                                        localLoadStatus = AdLoadStatus.IDLE
                                        if (!adState.isSdkInitialized) {
                                            Log.w(ZEROX_ADS_TAG, "Banner waiting for MobileAds init: location=${visibilityContext.location}")
                                        }
                                    }
                                }
                            } catch (t: Throwable) {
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
                                android.widget.FrameLayout(ctx)
                            }
                        },
                        update = { view ->
                            view.visibility = if (isBannerVisible) View.VISIBLE else View.INVISIBLE
                        },
                        onRelease = { view ->
                            if (view is AdView) {
                                destroyBannerOnce(view)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight()
                            .clipToBounds()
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
    Surface(
        color = Color(0xFF050811),
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = 1.dp,
                color = SurfaceTitaniumBorder.copy(alpha = 0.72f)
            )
            AdMobAdaptiveBannerSlot(
                visibilityContext = visibilityContext,
                adManager = adManager,
                testTagName = testTagName,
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
    val adState by adManager.adState.collectAsState()

    val canShow = remember(adState, visibilityContext) {
        adManager.canDisplayAds(visibilityContext)
    }

    if (!canShow || isInspectionMode) {
        return
    }

    var loadedNativeAd by remember(adUnitId) { mutableStateOf<NativeAd?>(null) }
    var nativeStatus by remember(adUnitId) { mutableStateOf(AdLoadStatus.IDLE) }
    var lastErrorCode by remember(adUnitId) { mutableStateOf<Int?>(null) }
    var consecutiveFailures by remember(adUnitId) { mutableIntStateOf(0) }
    var reloadTrigger by remember { mutableIntStateOf(0) }
    var inFlightKey by remember(adUnitId) { mutableStateOf<String?>(null) }
    var isLifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    val isDisposed = remember(adUnitId) { AtomicBoolean(false) }
    DisposableEffect(adUnitId) {
        onDispose {
            isDisposed.set(true)
            try {
                loadedNativeAd?.destroy()
            } catch (_: Throwable) {}
            loadedNativeAd = null
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START,
                Lifecycle.Event.ON_RESUME -> isLifecycleStarted = true
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY -> isLifecycleStarted = false
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(canShow, isLifecycleStarted, adState.isSdkInitialized, adUnitId, reloadTrigger) {
        if (!canShow || isInspectionMode) {
            try {
                loadedNativeAd?.destroy()
            } catch (_: Throwable) {}
            loadedNativeAd = null
            return@LaunchedEffect
        }
        if (!isLifecycleStarted || !adState.isSdkInitialized) {
            return@LaunchedEffect
        }

        val requestKey = "$adUnitId#$reloadTrigger"
        if (inFlightKey == requestKey && nativeStatus == AdLoadStatus.LOADING) {
            return@LaunchedEffect
        }
        inFlightKey = requestKey

        try {
            nativeStatus = AdLoadStatus.LOADING
            Log.w(ZEROX_ADS_TAG, "Native ad request start: unit=$adUnitId, testMode=${AdMobConfig.IS_TEST_MODE}")
            adManager.recordNativeStatus(AdLoadStatus.LOADING)
            val adLoader = AdLoader.Builder(context, adUnitId)
                .forNativeAd { nativeAd ->
                    val accepted = resolveLoadedNativeAdForState(
                        isDisposed = isDisposed,
                        currentAd = loadedNativeAd,
                        incomingAd = nativeAd,
                        destroyAd = { it.destroy() }
                    ) ?: return@forNativeAd
                    loadedNativeAd = accepted
                    nativeStatus = AdLoadStatus.LOADED
                    lastErrorCode = null
                    consecutiveFailures = 0
                    Log.w(ZEROX_ADS_TAG, "Native ad LOADED: unit=$adUnitId")
                    adManager.recordNativeStatus(AdLoadStatus.LOADED)
                }
                .withAdListener(object : AdListener() {
                    override fun onAdFailedToLoad(adError: LoadAdError) {
                        if (isDisposed.get()) return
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
                })
                .build()
            adLoader.loadAd(adManager.buildAdRequest())
        } catch (t: Throwable) {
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
        ) ?: return@LaunchedEffect

        delay(retryDelayMs)

        if (canShow && isLifecycleStarted && adState.isSdkInitialized && !isDisposed.get() && adManager.refreshNetworkStatus(context)) {
            reloadTrigger += 1
        }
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
    nativeAdView.setNativeAd(nativeAd)
}
