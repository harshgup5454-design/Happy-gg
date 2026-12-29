package com.example.ads

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.example.data.MembershipManager
import com.example.data.ProtectionSeverity
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Official Google AdMob configuration constants supporting both Production and Development Test modes.
 *
 * Official AdMob Account: pub-9880038173911569
 * Android App ID: ca-app-pub-9880038173911569~6505410503
 * Banner Ad Unit ID: ca-app-pub-9880038173911569/4673454081
 * Native Advanced Ad Unit ID: ca-app-pub-9880038173911569/1855719057
 *
 * Banner and Native Advanced unit IDs are strictly locked and must never be swapped.
 */
object AdMobConfig {
    fun resolveDefaultTestMode(isDebugBuild: Boolean = BuildConfig.DEBUG): Boolean = isDebugBuild

    fun resolveTestModeToggle(currentIsTestMode: Boolean, isDebugBuild: Boolean): Boolean =
        if (!isDebugBuild) false else !currentIsTestMode

    // Defaults to false in release builds (Production IDs) and true in debug builds (Sample Test IDs)
    var IS_TEST_MODE = resolveDefaultTestMode()

    // Official Google Sample Test IDs (preserved for development test verification)
    const val TEST_APP_ID = "ca-app-pub-3940256099942544~3347511713"
    const val TEST_ADAPTIVE_BANNER_UNIT_ID = "ca-app-pub-3940256099942544/9214589741"
    const val TEST_NATIVE_SPONSORED_UNIT_ID = "ca-app-pub-3940256099942544/2247696110"
    const val TEST_INTERSTITIAL_UNIT_ID = "ca-app-pub-3940256099942544/1033173712"

    // Official Production AdMob IDs (Banner = ...4673454081, Native Advanced = ...1855719057)
    const val PROD_APP_ID = "ca-app-pub-9880038173911569~6505410503"
    const val PROD_BANNER_UNIT_ID = "ca-app-pub-9880038173911569/4673454081"
    const val PROD_NATIVE_UNIT_ID = "ca-app-pub-9880038173911569/1855719057"
    // Supply a dedicated AdMob Interstitial Ad Unit ID here before shipping release interstitials.
    // Intentionally blank so release builds never reuse Banner/Native unit IDs or fabricate an ID.
    const val PROD_INTERSTITIAL_UNIT_ID = ""

    val currentAppId: String
        get() = if (IS_TEST_MODE) TEST_APP_ID else PROD_APP_ID

    val currentBannerAdUnitId: String
        get() = if (IS_TEST_MODE) TEST_ADAPTIVE_BANNER_UNIT_ID else PROD_BANNER_UNIT_ID

    val currentNativeAdUnitId: String
        get() = if (IS_TEST_MODE) TEST_NATIVE_SPONSORED_UNIT_ID else PROD_NATIVE_UNIT_ID

    val currentInterstitialAdUnitId: String
        get() = if (IS_TEST_MODE) TEST_INTERSTITIAL_UNIT_ID else PROD_INTERSTITIAL_UNIT_ID
}

enum class AdScreenLocation {
    HOME_DASHBOARD,
    REPORTS_BANNER,
    REPORTS_NATIVE_SPONSORED,
    GAME_SPACE,
    TOOLS_HUB,
    AIM_TRAINER,
    BENCHMARK_LAB,
    DEVICE_DIAGNOSTICS,
    NETWORK_TOOLS,
    FLOATING_OVERLAY,
    SETTINGS_OR_PERMISSIONS,
    LOADING_OR_DIALOG
}

data class AdVisibilityContext(
    val location: AdScreenLocation,
    val isAppInForeground: Boolean = true,
    val isAnotherAppInForeground: Boolean = false,
    val isOverlayOpen: Boolean = false,
    val isGamingSessionActive: Boolean = false,
    val isAutopilotSessionActive: Boolean = false,
    val isBenchmarking: Boolean = false,
    val isScanning: Boolean = false,
    val isLabRunning: Boolean = false,
    val isSpeedTesting: Boolean = false,
    val isAimTrainingActive: Boolean = false,
    val isPermissionOrLoadingActive: Boolean = false,
    val hasWarningOrErrorDialog: Boolean = false,
    val thermalSeverity: ProtectionSeverity = ProtectionSeverity.SAFE
)

fun resolveAdThermalSeverity(
    overallSeverity: ProtectionSeverity,
    isHeavyWorkloadActive: Boolean = false
): ProtectionSeverity = when {
    overallSeverity == ProtectionSeverity.CRITICAL -> ProtectionSeverity.CRITICAL
    isHeavyWorkloadActive && overallSeverity == ProtectionSeverity.WARNING -> ProtectionSeverity.WARNING
    else -> ProtectionSeverity.SAFE
}

enum class AdLoadStatus {
    IDLE,
    LOADING,
    LOADED,
    NO_FILL,
    FAILED,
    SUPPRESSED,
    UNAVAILABLE_OFFLINE
}

enum class AdSdkInitStatus {
    PENDING,
    INITIALIZING,
    INITIALIZED,
    FAILED
}

enum class AdConsentStatus {
    PENDING,
    CHECKING,
    GRANTED,
    NOT_GRANTED,
    ERROR
}

data class AdPlacementDiagnostics(
    val location: AdScreenLocation,
    val status: AdLoadStatus = AdLoadStatus.IDLE,
    val requestsCount: Int = 0,
    val loadedCount: Int = 0,
    val noFillCount: Int = 0,
    val failedCount: Int = 0,
    val refreshFailedCount: Int = 0,
    val lastErrorCode: Int? = null,
    val lastErrorMessage: String? = null,
    val lastErrorIsNoFill: Boolean = false,
    val lastSuccessfulLoadWallTimeMs: Long? = null,
    val lastFailureWallTimeMs: Long? = null,
    val suppressionReason: String? = null
)

data class AdManagerState(
    val isSdkInitialized: Boolean = false,
    val sdkInitStatus: AdSdkInitStatus = AdSdkInitStatus.PENDING,
    val canRequestAds: Boolean = false,
    val consentStatus: AdConsentStatus = AdConsentStatus.PENDING,
    val isPrivacyOptionsRequired: Boolean = false,
    val isNetworkAvailable: Boolean = true,
    val isNetworkValidated: Boolean = true,
    val isTestMode: Boolean = AdMobConfig.IS_TEST_MODE,
    val readyAdaptersCount: Int = 0,
    val totalAdaptersCount: Int = 0,
    val consentStatusMessage: String = "Consent check pending",
    val sdkStatusMessage: String = if (AdMobConfig.IS_TEST_MODE) "AdMob SDK standby (Test Mode)" else "AdMob SDK standby (Production Mode)",
    val homeBannerStatus: AdLoadStatus = AdLoadStatus.IDLE,
    val reportsBannerStatus: AdLoadStatus = AdLoadStatus.IDLE,
    val lastBannerLocation: AdScreenLocation? = null,
    val lastBannerStatus: AdLoadStatus = AdLoadStatus.IDLE,
    val nativeSponsoredStatus: AdLoadStatus = AdLoadStatus.IDLE,
    val totalRequestsCount: Int = 0,
    val totalLoadedCount: Int = 0,
    val noFillCount: Int = 0,
    val failedCount: Int = 0,
    val lastErrorCode: Int? = null,
    val lastAdError: String? = null,
    val lastErrorIsNoFill: Boolean = false,
    val lastSuppressionReason: String? = null,
    val recoveryEpoch: Int = 0,
    val consentRetryAttempt: Int = 0,
    val sdkInitRetryAttempt: Int = 0,
    val isAppInForeground: Boolean = true,
    val isAnotherAppInForeground: Boolean = false,
    val placementDiagnostics: Map<AdScreenLocation, AdPlacementDiagnostics> = emptyMap()
) {
    fun diagnosticsFor(location: AdScreenLocation): AdPlacementDiagnostics {
        placementDiagnostics[location]?.let { return it }
        val fallbackStatus = when (location) {
            AdScreenLocation.HOME_DASHBOARD -> homeBannerStatus
            AdScreenLocation.REPORTS_BANNER -> reportsBannerStatus
            AdScreenLocation.REPORTS_NATIVE_SPONSORED -> nativeSponsoredStatus
            else -> if (lastBannerLocation == location) lastBannerStatus else AdLoadStatus.IDLE
        }
        return AdPlacementDiagnostics(location = location, status = fallbackStatus)
    }

    fun isLastGlobalErrorNoFill(): Boolean =
        lastErrorIsNoFill ||
            lastErrorCode == AdRequest.ERROR_CODE_NO_FILL ||
            (lastAdError?.contains("NO_FILL", ignoreCase = true) == true)

    fun evaluatePlacementEligibility(
        location: AdScreenLocation,
        isProEntitled: Boolean = MembershipManager.isPremium()
    ): String? {
        if (!canRequestAds) return "CONSENT_NOT_READY ($consentStatusMessage)"
        if (!isNetworkAvailable) return "OFFLINE (no active internet network)"
        if (!isAppInForeground) return "APP_NOT_IN_FOREGROUND"
        if (isAnotherAppInForeground) return "OTHER_APP_IN_FOREGROUND"
        if (location == AdScreenLocation.REPORTS_NATIVE_SPONSORED && isProEntitled) {
            return "PRO_ENTITLED (native sponsored hidden)"
        }
        return diagnosticsFor(location).suppressionReason
    }

    fun describePlacementDisplayReason(
        location: AdScreenLocation,
        isProEntitled: Boolean = MembershipManager.isPremium()
    ): String {
        val blocker = evaluatePlacementEligibility(location, isProEntitled)
        if (!blocker.isNullOrBlank()) {
            return "Not displayed: Suppressed ($blocker)"
        }
        val diag = diagnosticsFor(location)
        if (!isSdkInitialized) {
            return if (sdkInitStatus == AdSdkInitStatus.FAILED) {
                "Waiting on SDK: Mobile Ads init failed — auto-retry scheduled"
            } else {
                "Waiting on SDK: Mobile Ads initializing"
            }
        }
        return when (diag.status) {
            AdLoadStatus.LOADED -> "Displayed / Ready: Valid creative loaded"
            AdLoadStatus.NO_FILL -> "Not displayed: AdMob inventory NO_FILL [Code 3] (no ad inventory available, not an app-code error)"
            AdLoadStatus.FAILED -> {
                val codePart = diag.lastErrorCode?.let { " [Code $it]" }.orEmpty()
                val detail = diag.lastErrorMessage ?: "load failed"
                "Not displayed: App/SDK Error$codePart — $detail"
            }
            AdLoadStatus.LOADING -> "Loading: Ad request in flight"
            AdLoadStatus.UNAVAILABLE_OFFLINE -> "Not displayed: Offline (waiting for internet)"
            AdLoadStatus.SUPPRESSED -> "Not displayed: Suppressed (${diag.suppressionReason ?: "policy"})"
            AdLoadStatus.IDLE -> if (diag.requestsCount == 0) {
                "Idle: Open screen to load placement"
            } else {
                "Ready: Preparing next ad request"
            }
        }
    }
}

interface AdManager {
    val adState: StateFlow<AdManagerState>

    fun isAdFreeEntitled(): Boolean

    fun canDisplayAds(visibilityContext: AdVisibilityContext): Boolean

    fun explainCannotDisplayReason(visibilityContext: AdVisibilityContext): String? =
        if (canDisplayAds(visibilityContext)) null else "SUPPRESSED"

    fun startConsentAndSdkFlow(activity: Activity)

    fun retryConsentAndSdkFlow(activity: Activity)

    fun toggleAdMobTestMode(): Boolean

    fun initializeMobileAdsIfPermitted(context: Context, forceRetry: Boolean = false)

    fun showPrivacyOptionsForm(activity: Activity, onDismissed: (String?) -> Unit)

    fun refreshNetworkStatus(context: Context): Boolean

    fun computeAnchoredAdaptiveWidthDp(context: Context, availableWidthDp: Int? = null): Int

    fun buildAdRequest(): AdRequest

    fun loadBannerAd(adView: AdView)

    fun loadNativeAd(
        context: Context,
        adUnitId: String,
        onLoaded: (com.google.android.gms.ads.nativead.NativeAd) -> Unit,
        onAdListenerCallbacks: com.google.android.gms.ads.AdListener
    ) {
        val adLoader = com.google.android.gms.ads.AdLoader.Builder(context, adUnitId)
            .forNativeAd(onLoaded)
            .withAdListener(onAdListenerCallbacks)
            .build()
        adLoader.loadAd(buildAdRequest())
    }

    fun recordBannerStatus(
        location: AdScreenLocation,
        status: AdLoadStatus,
        errorMessage: String? = null,
        errorCode: Int? = null
    )

    fun recordBannerRefreshOutcome(
        location: AdScreenLocation,
        isSuccess: Boolean,
        errorMessage: String? = null,
        errorCode: Int? = null,
        collapseLoadedOnFailure: Boolean = false
    ) {}

    fun recordNativeStatus(
        status: AdLoadStatus,
        errorMessage: String? = null,
        errorCode: Int? = null
    )

    fun recordSuppressionReason(reason: String?) {}

    fun recordPlacementSuppression(location: AdScreenLocation, reason: String?) {
        recordSuppressionReason(reason)
    }

    fun setAppForeground(inForeground: Boolean, anotherAppInForeground: Boolean = !inForeground) {}
}

open class DefaultAdManager(
    private val isProEntitlementActive: () -> Boolean = { MembershipManager.isPremium() }
) : AdManager {

    protected val _adState = MutableStateFlow(AdManagerState())
    override val adState: StateFlow<AdManagerState> = _adState.asStateFlow()

    override fun isAdFreeEntitled(): Boolean = false

    fun isNativeSponsoredSuppressed(): Boolean = isProEntitlementActive()

    override fun canDisplayAds(visibilityContext: AdVisibilityContext): Boolean =
        explainCannotDisplayReason(visibilityContext) == null

    override fun setAppForeground(inForeground: Boolean, anotherAppInForeground: Boolean) {
        val prev = _adState.value
        val nextOtherApp = if (inForeground) false else anotherAppInForeground
        if (prev.isAppInForeground == inForeground && prev.isAnotherAppInForeground == nextOtherApp) {
            return
        }
        Log.i(
            "ZeroXAds",
            "App foreground changed: inForeground=$inForeground, anotherAppInForeground=$nextOtherApp"
        )
        _adState.update { current ->
            current.copy(
                isAppInForeground = inForeground,
                isAnotherAppInForeground = nextOtherApp
            )
        }
    }

    override fun explainCannotDisplayReason(visibilityContext: AdVisibilityContext): String? {
        val state = _adState.value
        if (!state.canRequestAds) return "CONSENT_NOT_READY (${state.consentStatusMessage})"
        if (!state.isNetworkAvailable) return "OFFLINE (no active internet network)"
        if (!state.isAppInForeground || !visibilityContext.isAppInForeground) {
            return "APP_NOT_IN_FOREGROUND"
        }
        if (state.isAnotherAppInForeground || visibilityContext.isAnotherAppInForeground) {
            return "OTHER_APP_IN_FOREGROUND"
        }

        if (visibilityContext.location == AdScreenLocation.REPORTS_NATIVE_SPONSORED && isProEntitlementActive()) {
            return "PRO_ENTITLED (native sponsored hidden)"
        }

        val isAllowedLocation = when (visibilityContext.location) {
            AdScreenLocation.HOME_DASHBOARD,
            AdScreenLocation.REPORTS_BANNER,
            AdScreenLocation.REPORTS_NATIVE_SPONSORED,
            AdScreenLocation.GAME_SPACE,
            AdScreenLocation.TOOLS_HUB,
            AdScreenLocation.AIM_TRAINER,
            AdScreenLocation.BENCHMARK_LAB,
            AdScreenLocation.DEVICE_DIAGNOSTICS,
            AdScreenLocation.NETWORK_TOOLS -> true
            AdScreenLocation.FLOATING_OVERLAY,
            AdScreenLocation.SETTINGS_OR_PERMISSIONS,
            AdScreenLocation.LOADING_OR_DIALOG -> false
        }
        if (!isAllowedLocation) return "DISALLOWED_LOCATION (${visibilityContext.location})"

        // Game Mode, Gaming Slider, Floating Overlay handle/HUD, and Smart Mode selection
        // never suppress in-app ads while ZeroX Boost itself is in the foreground.
        if (visibilityContext.isScanning) return "SCANNING_ACTIVE"
        if (visibilityContext.isLabRunning) return "LAB_RUNNING"
        if (visibilityContext.isSpeedTesting) return "SPEED_TEST_ACTIVE"
        if (visibilityContext.isAimTrainingActive) return "AIM_TRAINING_ACTIVE"
        if (visibilityContext.isPermissionOrLoadingActive) return "PERMISSION_OR_LOADING_ACTIVE"
        if (visibilityContext.hasWarningOrErrorDialog) return "WARNING_OR_ERROR_DIALOG"

        if (visibilityContext.thermalSeverity == ProtectionSeverity.WARNING ||
            visibilityContext.thermalSeverity == ProtectionSeverity.CRITICAL
        ) {
            return "THERMAL_PROTECTION_${visibilityContext.thermalSeverity.name}"
        }

        return null
    }

    override fun startConsentAndSdkFlow(activity: Activity) {
        refreshNetworkStatus(activity.applicationContext)
        ConsentManager.gatherConsentAndInitializeAds(
            activity = activity,
            onConsentUpdated = { canRequest, privacyRequired, consentState, statusText, error ->
                _adState.update { current ->
                    val nextAttempt = when {
                        canRequest -> 0
                        consentState == AdConsentStatus.ERROR -> current.consentRetryAttempt + 1
                        else -> current.consentRetryAttempt
                    }
                    val clearedError = if (
                        error == null &&
                        consentState == AdConsentStatus.GRANTED &&
                        current.failedCount == 0 &&
                        current.noFillCount == 0
                    ) {
                        null
                    } else {
                        error ?: current.lastAdError
                    }
                    current.copy(
                        canRequestAds = canRequest,
                        consentStatus = consentState,
                        isPrivacyOptionsRequired = privacyRequired,
                        consentStatusMessage = statusText,
                        consentRetryAttempt = nextAttempt,
                        lastAdError = clearedError,
                        lastErrorIsNoFill = if (clearedError == null) false else current.lastErrorIsNoFill
                    )
                }
                if (canRequest) {
                    initializeMobileAdsIfPermitted(activity.applicationContext)
                }
            },
            onSdkStateChanged = { sdkInitStatus, initialized, readyCount, totalCount, sdkMsg ->
                _adState.update { current ->
                    val nextSdkAttempt = when (sdkInitStatus) {
                        AdSdkInitStatus.INITIALIZED -> 0
                        AdSdkInitStatus.FAILED -> current.sdkInitRetryAttempt + 1
                        else -> current.sdkInitRetryAttempt
                    }
                    val clearedSdkError = if (
                        initialized &&
                        current.failedCount == 0 &&
                        current.noFillCount == 0 &&
                        current.lastErrorCode == null
                    ) {
                        null
                    } else {
                        current.lastAdError
                    }
                    current.copy(
                        isSdkInitialized = initialized,
                        sdkInitStatus = sdkInitStatus,
                        readyAdaptersCount = readyCount,
                        totalAdaptersCount = totalCount,
                        sdkStatusMessage = sdkMsg,
                        sdkInitRetryAttempt = nextSdkAttempt,
                        lastAdError = clearedSdkError
                    )
                }
            }
        )
    }

    override fun retryConsentAndSdkFlow(activity: Activity) {
        refreshNetworkStatus(activity.applicationContext)
        _adState.update {
            it.copy(
                recoveryEpoch = it.recoveryEpoch + 1,
                consentRetryAttempt = 0,
                sdkInitRetryAttempt = 0
            )
        }
        ConsentManager.retryConsentAndSdkFlow(
            activity = activity,
            onConsentUpdated = { canRequest, privacyRequired, consentState, statusText, error ->
                _adState.update { current ->
                    val clearedError = if (
                        error == null &&
                        consentState == AdConsentStatus.GRANTED &&
                        current.failedCount == 0 &&
                        current.noFillCount == 0
                    ) {
                        null
                    } else {
                        error ?: current.lastAdError
                    }
                    current.copy(
                        canRequestAds = canRequest,
                        consentStatus = consentState,
                        isPrivacyOptionsRequired = privacyRequired,
                        consentStatusMessage = statusText,
                        consentRetryAttempt = if (canRequest) 0 else if (consentState == AdConsentStatus.ERROR) current.consentRetryAttempt + 1 else current.consentRetryAttempt,
                        lastAdError = clearedError,
                        lastErrorIsNoFill = if (clearedError == null) false else current.lastErrorIsNoFill
                    )
                }
                if (canRequest) {
                    initializeMobileAdsIfPermitted(activity.applicationContext, forceRetry = true)
                }
            },
            onSdkStateChanged = { sdkInitStatus, initialized, readyCount, totalCount, sdkMsg ->
                _adState.update { current ->
                    val clearedSdkError = if (
                        initialized &&
                        current.failedCount == 0 &&
                        current.noFillCount == 0 &&
                        current.lastErrorCode == null
                    ) {
                        null
                    } else {
                        current.lastAdError
                    }
                    current.copy(
                        isSdkInitialized = initialized,
                        sdkInitStatus = sdkInitStatus,
                        readyAdaptersCount = readyCount,
                        totalAdaptersCount = totalCount,
                        sdkStatusMessage = sdkMsg,
                        sdkInitRetryAttempt = if (initialized) 0 else if (sdkInitStatus == AdSdkInitStatus.FAILED) current.sdkInitRetryAttempt + 1 else current.sdkInitRetryAttempt,
                        lastAdError = clearedSdkError
                    )
                }
            }
        )
    }

    override fun toggleAdMobTestMode(): Boolean {
        val nextMode = AdMobConfig.resolveTestModeToggle(
            currentIsTestMode = AdMobConfig.IS_TEST_MODE,
            isDebugBuild = BuildConfig.DEBUG
        )
        AdMobConfig.IS_TEST_MODE = nextMode
        runCatching {
            val builder = com.google.android.gms.ads.RequestConfiguration.Builder()
            if (BuildConfig.DEBUG && AdMobConfig.IS_TEST_MODE) {
                builder.setTestDeviceIds(listOf(AdRequest.DEVICE_ID_EMULATOR))
            } else {
                builder.setTestDeviceIds(emptyList())
            }
            com.google.android.gms.ads.MobileAds.setRequestConfiguration(builder.build())
        }
        _adState.update {
            val statusMsg = if (AdMobConfig.IS_TEST_MODE) {
                "AdMob Test SDK Ready (Test Units Only)"
            } else {
                "AdMob Production Ready (pub-9880038173911569)"
            }
            it.copy(
                isTestMode = AdMobConfig.IS_TEST_MODE,
                sdkStatusMessage = if (it.isSdkInitialized) statusMsg else it.sdkStatusMessage
            )
        }
        return AdMobConfig.IS_TEST_MODE
    }

    override fun initializeMobileAdsIfPermitted(context: Context, forceRetry: Boolean) {
        if (!_adState.value.canRequestAds) return
        ConsentManager.initializeMobileAdsInBackground(
            context = context.applicationContext,
            forceRetry = forceRetry,
            onSdkStateChanged = { sdkInitStatus, initialized, readyCount, totalCount, sdkMsg ->
                _adState.update { current ->
                    val nextSdkAttempt = when (sdkInitStatus) {
                        AdSdkInitStatus.INITIALIZED -> 0
                        AdSdkInitStatus.FAILED -> current.sdkInitRetryAttempt + 1
                        else -> current.sdkInitRetryAttempt
                    }
                    val clearedSdkError = if (
                        initialized &&
                        current.failedCount == 0 &&
                        current.noFillCount == 0 &&
                        current.lastErrorCode == null
                    ) {
                        null
                    } else {
                        current.lastAdError
                    }
                    current.copy(
                        isSdkInitialized = initialized,
                        sdkInitStatus = sdkInitStatus,
                        readyAdaptersCount = readyCount,
                        totalAdaptersCount = totalCount,
                        sdkStatusMessage = sdkMsg,
                        sdkInitRetryAttempt = nextSdkAttempt,
                        lastAdError = clearedSdkError
                    )
                }
            }
        )
    }

    override fun showPrivacyOptionsForm(activity: Activity, onDismissed: (String?) -> Unit) {
        ConsentManager.showPrivacyOptionsForm(activity) { errorMsg ->
            _adState.update {
                it.copy(
                    isPrivacyOptionsRequired = ConsentManager.isPrivacyOptionsRequired(activity),
                    lastAdError = errorMsg ?: it.lastAdError
                )
            }
            onDismissed(errorMsg)
        }
    }

    override fun refreshNetworkStatus(context: Context): Boolean {
        val (online, validated) = readNetworkStatus(context)
        val prev = _adState.value
        val reconnected = !prev.isNetworkAvailable && online
        if (prev.isNetworkAvailable != online || prev.isNetworkValidated != validated) {
            Log.w("ZeroXAds", "Network status changed: online=$online, validated=$validated")
        }
        _adState.update { current ->
            val readyMsg = if (AdMobConfig.IS_TEST_MODE) {
                "AdMob Test SDK Ready (Test Units Only)"
            } else {
                "AdMob Production Ready (pub-9880038173911569)"
            }
            val nextRecoveryEpoch = if (reconnected) current.recoveryEpoch + 1 else current.recoveryEpoch
            current.copy(
                isNetworkAvailable = online,
                isNetworkValidated = validated,
                isTestMode = AdMobConfig.IS_TEST_MODE,
                recoveryEpoch = nextRecoveryEpoch,
                consentRetryAttempt = if (reconnected) 0 else current.consentRetryAttempt,
                sdkInitRetryAttempt = if (reconnected) 0 else current.sdkInitRetryAttempt,
                sdkStatusMessage = if (!online) {
                    "Offline mode — ads hidden without impact to tools"
                } else if (current.isSdkInitialized) {
                    readyMsg
                } else {
                    current.sdkStatusMessage
                }
            )
        }
        val shouldWarmZeroAdapters = prev.isSdkInitialized && prev.totalAdaptersCount > 0 && prev.readyAdaptersCount == 0
        if (reconnected && prev.canRequestAds && (!prev.isSdkInitialized || shouldWarmZeroAdapters) && prev.isAppInForeground) {
            initializeMobileAdsIfPermitted(context.applicationContext, forceRetry = true)
        }
        return online
    }

    override fun computeAnchoredAdaptiveWidthDp(context: Context, availableWidthDp: Int?): Int {
        if (availableWidthDp != null && availableWidthDp > 0) {
            return availableWidthDp.coerceIn(220, 720)
        }
        return try {
            val metrics = context.resources.displayMetrics
            val widthPx = metrics.widthPixels.coerceAtLeast(320)
            val density = metrics.density.coerceAtLeast(1f)
            ((widthPx / density).toInt() - 48).coerceIn(240, 720)
        } catch (_: Exception) {
            300
        }
    }

    override fun buildAdRequest(): AdRequest = AdRequest.Builder().build()

    override fun loadBannerAd(adView: AdView) {
        adView.loadAd(buildAdRequest())
    }

    override fun recordBannerStatus(
        location: AdScreenLocation,
        status: AdLoadStatus,
        errorMessage: String?,
        errorCode: Int?
    ) {
        val nowWall = System.currentTimeMillis()
        _adState.update { current ->
            val newRequests = if (status == AdLoadStatus.LOADING) current.totalRequestsCount + 1 else current.totalRequestsCount
            val newLoaded = if (status == AdLoadStatus.LOADED) current.totalLoadedCount + 1 else current.totalLoadedCount
            val newNoFill = if (status == AdLoadStatus.NO_FILL) current.noFillCount + 1 else current.noFillCount
            val newFailed = if (status == AdLoadStatus.FAILED) current.failedCount + 1 else current.failedCount
            val isNoFillStatus = status == AdLoadStatus.NO_FILL || errorCode == AdRequest.ERROR_CODE_NO_FILL
            val nextErrorCode = when (status) {
                AdLoadStatus.LOADED -> null
                AdLoadStatus.NO_FILL, AdLoadStatus.FAILED -> errorCode ?: current.lastErrorCode
                else -> current.lastErrorCode
            }
            val nextErrorMsg = when (status) {
                AdLoadStatus.LOADED -> null
                else -> errorMessage ?: current.lastAdError
            }
            val nextGlobalNoFill = when (status) {
                AdLoadStatus.LOADED -> false
                AdLoadStatus.NO_FILL -> true
                AdLoadStatus.FAILED -> errorCode == AdRequest.ERROR_CODE_NO_FILL
                else -> current.lastErrorIsNoFill
            }

            val existingDiag = current.diagnosticsFor(location)
            val updatedDiag = existingDiag.copy(
                status = status,
                requestsCount = if (status == AdLoadStatus.LOADING) existingDiag.requestsCount + 1 else existingDiag.requestsCount,
                loadedCount = if (status == AdLoadStatus.LOADED) existingDiag.loadedCount + 1 else existingDiag.loadedCount,
                noFillCount = if (status == AdLoadStatus.NO_FILL) existingDiag.noFillCount + 1 else existingDiag.noFillCount,
                failedCount = if (status == AdLoadStatus.FAILED) existingDiag.failedCount + 1 else existingDiag.failedCount,
                lastErrorCode = when (status) {
                    AdLoadStatus.LOADED -> null
                    AdLoadStatus.NO_FILL, AdLoadStatus.FAILED -> errorCode ?: existingDiag.lastErrorCode
                    else -> existingDiag.lastErrorCode
                },
                lastErrorMessage = when (status) {
                    AdLoadStatus.LOADED -> null
                    else -> errorMessage ?: existingDiag.lastErrorMessage
                },
                lastErrorIsNoFill = when (status) {
                    AdLoadStatus.LOADED -> false
                    AdLoadStatus.NO_FILL, AdLoadStatus.FAILED -> isNoFillStatus
                    else -> existingDiag.lastErrorIsNoFill
                },
                lastSuccessfulLoadWallTimeMs = if (status == AdLoadStatus.LOADED) {
                    nowWall
                } else {
                    existingDiag.lastSuccessfulLoadWallTimeMs
                },
                lastFailureWallTimeMs = if (status == AdLoadStatus.NO_FILL || status == AdLoadStatus.FAILED) {
                    nowWall
                } else {
                    existingDiag.lastFailureWallTimeMs
                }
            )

            current.copy(
                homeBannerStatus = if (location == AdScreenLocation.HOME_DASHBOARD) status else current.homeBannerStatus,
                reportsBannerStatus = if (location == AdScreenLocation.REPORTS_BANNER) status else current.reportsBannerStatus,
                lastBannerLocation = location,
                lastBannerStatus = status,
                totalRequestsCount = newRequests,
                totalLoadedCount = newLoaded,
                noFillCount = newNoFill,
                failedCount = newFailed,
                lastErrorCode = nextErrorCode,
                lastAdError = nextErrorMsg,
                lastErrorIsNoFill = nextGlobalNoFill,
                placementDiagnostics = current.placementDiagnostics + (location to updatedDiag)
            )
        }
    }

    override fun recordBannerRefreshOutcome(
        location: AdScreenLocation,
        isSuccess: Boolean,
        errorMessage: String?,
        errorCode: Int?,
        collapseLoadedOnFailure: Boolean
    ) {
        val nowWall = System.currentTimeMillis()
        _adState.update { current ->
            val existingDiag = current.diagnosticsFor(location)
            val isNoFill = !isSuccess && errorCode == AdRequest.ERROR_CODE_NO_FILL
            val failedStatus = if (isNoFill) AdLoadStatus.NO_FILL else AdLoadStatus.FAILED
            val updatedDiag = if (isSuccess) {
                existingDiag.copy(
                    status = AdLoadStatus.LOADED,
                    requestsCount = existingDiag.requestsCount + 1,
                    loadedCount = existingDiag.loadedCount + 1,
                    lastErrorCode = null,
                    lastErrorMessage = null,
                    lastErrorIsNoFill = false,
                    lastSuccessfulLoadWallTimeMs = nowWall
                )
            } else {
                existingDiag.copy(
                    // Preserve LOADED status only on passive/proactive NO_FILL or initial passive refresh failure;
                    // collapse to NO_FILL/FAILED when an explicit recovery refresh fails or creative is stale.
                    status = if (!collapseLoadedOnFailure && existingDiag.status == AdLoadStatus.LOADED) {
                        AdLoadStatus.LOADED
                    } else {
                        failedStatus
                    },
                    requestsCount = existingDiag.requestsCount + 1,
                    noFillCount = if (isNoFill) existingDiag.noFillCount + 1 else existingDiag.noFillCount,
                    failedCount = if (!isNoFill) existingDiag.failedCount + 1 else existingDiag.failedCount,
                    refreshFailedCount = existingDiag.refreshFailedCount + 1,
                    lastErrorCode = errorCode ?: existingDiag.lastErrorCode,
                    lastErrorMessage = errorMessage ?: existingDiag.lastErrorMessage,
                    lastErrorIsNoFill = isNoFill,
                    lastFailureWallTimeMs = nowWall
                )
            }

            current.copy(
                homeBannerStatus = if (location == AdScreenLocation.HOME_DASHBOARD && (isSuccess || collapseLoadedOnFailure)) {
                    updatedDiag.status
                } else {
                    current.homeBannerStatus
                },
                reportsBannerStatus = if (location == AdScreenLocation.REPORTS_BANNER && (isSuccess || collapseLoadedOnFailure)) {
                    updatedDiag.status
                } else {
                    current.reportsBannerStatus
                },
                lastBannerLocation = location,
                lastBannerStatus = updatedDiag.status,
                totalRequestsCount = current.totalRequestsCount + 1,
                totalLoadedCount = if (isSuccess) current.totalLoadedCount + 1 else current.totalLoadedCount,
                noFillCount = if (isNoFill) current.noFillCount + 1 else current.noFillCount,
                failedCount = if (!isSuccess && !isNoFill) current.failedCount + 1 else current.failedCount,
                lastErrorCode = if (isSuccess) null else (errorCode ?: current.lastErrorCode),
                lastAdError = if (isSuccess) null else (errorMessage ?: current.lastAdError),
                lastErrorIsNoFill = if (isSuccess) false else isNoFill,
                placementDiagnostics = current.placementDiagnostics + (location to updatedDiag)
            )
        }
    }

    override fun recordNativeStatus(
        status: AdLoadStatus,
        errorMessage: String?,
        errorCode: Int?
    ) {
        val nowWall = System.currentTimeMillis()
        _adState.update { current ->
            val newRequests = if (status == AdLoadStatus.LOADING) current.totalRequestsCount + 1 else current.totalRequestsCount
            val newLoaded = if (status == AdLoadStatus.LOADED) current.totalLoadedCount + 1 else current.totalLoadedCount
            val newNoFill = if (status == AdLoadStatus.NO_FILL) current.noFillCount + 1 else current.noFillCount
            val newFailed = if (status == AdLoadStatus.FAILED) current.failedCount + 1 else current.failedCount
            val isNoFillStatus = status == AdLoadStatus.NO_FILL || errorCode == AdRequest.ERROR_CODE_NO_FILL
            val nextErrorCode = when (status) {
                AdLoadStatus.LOADED -> null
                AdLoadStatus.NO_FILL, AdLoadStatus.FAILED -> errorCode ?: current.lastErrorCode
                else -> current.lastErrorCode
            }
            val nextErrorMsg = when (status) {
                AdLoadStatus.LOADED -> null
                else -> errorMessage ?: current.lastAdError
            }
            val nextGlobalNoFill = when (status) {
                AdLoadStatus.LOADED -> false
                AdLoadStatus.NO_FILL -> true
                AdLoadStatus.FAILED -> errorCode == AdRequest.ERROR_CODE_NO_FILL
                else -> current.lastErrorIsNoFill
            }

            val location = AdScreenLocation.REPORTS_NATIVE_SPONSORED
            val existingDiag = current.diagnosticsFor(location)
            val updatedDiag = existingDiag.copy(
                status = status,
                requestsCount = if (status == AdLoadStatus.LOADING) existingDiag.requestsCount + 1 else existingDiag.requestsCount,
                loadedCount = if (status == AdLoadStatus.LOADED) existingDiag.loadedCount + 1 else existingDiag.loadedCount,
                noFillCount = if (status == AdLoadStatus.NO_FILL) existingDiag.noFillCount + 1 else existingDiag.noFillCount,
                failedCount = if (status == AdLoadStatus.FAILED) existingDiag.failedCount + 1 else existingDiag.failedCount,
                lastErrorCode = when (status) {
                    AdLoadStatus.LOADED -> null
                    AdLoadStatus.NO_FILL, AdLoadStatus.FAILED -> errorCode ?: existingDiag.lastErrorCode
                    else -> existingDiag.lastErrorCode
                },
                lastErrorMessage = when (status) {
                    AdLoadStatus.LOADED -> null
                    else -> errorMessage ?: existingDiag.lastErrorMessage
                },
                lastErrorIsNoFill = when (status) {
                    AdLoadStatus.LOADED -> false
                    AdLoadStatus.NO_FILL, AdLoadStatus.FAILED -> isNoFillStatus
                    else -> existingDiag.lastErrorIsNoFill
                },
                lastSuccessfulLoadWallTimeMs = if (status == AdLoadStatus.LOADED) {
                    nowWall
                } else {
                    existingDiag.lastSuccessfulLoadWallTimeMs
                },
                lastFailureWallTimeMs = if (status == AdLoadStatus.NO_FILL || status == AdLoadStatus.FAILED) {
                    nowWall
                } else {
                    existingDiag.lastFailureWallTimeMs
                }
            )

            current.copy(
                nativeSponsoredStatus = status,
                totalRequestsCount = newRequests,
                totalLoadedCount = newLoaded,
                noFillCount = newNoFill,
                failedCount = newFailed,
                lastErrorCode = nextErrorCode,
                lastAdError = nextErrorMsg,
                lastErrorIsNoFill = nextGlobalNoFill,
                placementDiagnostics = current.placementDiagnostics + (location to updatedDiag)
            )
        }
    }

    override fun recordSuppressionReason(reason: String?) {
        _adState.update { current ->
            if (current.lastSuppressionReason == reason) current
            else current.copy(lastSuppressionReason = reason)
        }
    }

    override fun recordPlacementSuppression(location: AdScreenLocation, reason: String?) {
        _adState.update { current ->
            val existingDiag = current.diagnosticsFor(location)
            val updatedMap = if (existingDiag.suppressionReason == reason && current.placementDiagnostics.containsKey(location)) {
                current.placementDiagnostics
            } else {
                current.placementDiagnostics + (location to existingDiag.copy(suppressionReason = reason))
            }
            val nextGlobalReason = reason ?: updatedMap.values.firstOrNull { !it.suppressionReason.isNullOrBlank() }?.suppressionReason
            if (updatedMap === current.placementDiagnostics && current.lastSuppressionReason == nextGlobalReason) {
                current
            } else {
                current.copy(
                    lastSuppressionReason = nextGlobalReason,
                    placementDiagnostics = updatedMap
                )
            }
        }
    }

    fun updateStateForTesting(transform: (AdManagerState) -> AdManagerState) {
        _adState.update(transform)
    }

    private fun readNetworkStatus(context: Context): Pair<Boolean, Boolean> {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false to false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val activeNetwork = cm.activeNetwork ?: return false to false
                val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false to false
                val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                hasInternet to isValidated
            } else {
                @Suppress("DEPRECATION")
                val connected = cm.activeNetworkInfo?.isConnected == true
                connected to connected
            }
        } catch (_: Exception) {
            false to false
        }
    }
}

internal object AdRetryPolicy {
    const val MAX_AUTO_RETRIES = 3
    const val MIN_RECOVERY_RETRY_GAP_MS = 15_000L
    const val COOLDOWN_RECOVERY_DELAY_MS = 300_000L // 5 min calm cooldown recovery after fast retries exhaust
    const val MAX_COOLDOWN_RECOVERIES_PER_CYCLE = 12
    const val AD_CREATIVE_TTL_MS = 55L * 60L * 1000L // 55 min (under AdMob 1h impression TTL)
    private val RETRY_DELAYS_MS = longArrayOf(
        30_000L,
        60_000L,
        120_000L
    )

    fun isRetryableErrorCode(errorCode: Int?): Boolean {
        return when (errorCode) {
            AdRequest.ERROR_CODE_INVALID_REQUEST,
            AdRequest.ERROR_CODE_APP_ID_MISSING -> false
            else -> true
        }
    }

    fun computeRetryDelayMs(
        status: AdLoadStatus,
        consecutiveFailures: Int,
        errorCode: Int?
    ): Long? {
        if (status != AdLoadStatus.NO_FILL && status != AdLoadStatus.FAILED) return null
        if (!isRetryableErrorCode(errorCode)) return null
        if (consecutiveFailures <= 0 || consecutiveFailures > MAX_AUTO_RETRIES) return null
        return RETRY_DELAYS_MS[(consecutiveFailures - 1).coerceIn(0, RETRY_DELAYS_MS.lastIndex)]
    }

    fun computeCooldownRecoveryDelayMs(
        status: AdLoadStatus,
        consecutiveFailures: Int,
        errorCode: Int?
    ): Long? {
        if (status != AdLoadStatus.NO_FILL && status != AdLoadStatus.FAILED) return null
        if (!isRetryableErrorCode(errorCode)) return null
        if (consecutiveFailures <= MAX_AUTO_RETRIES) return null
        if (consecutiveFailures > MAX_AUTO_RETRIES + MAX_COOLDOWN_RECOVERIES_PER_CYCLE) return null
        return COOLDOWN_RECOVERY_DELAY_MS
    }

    fun shouldResetForRecoveryTrigger(
        status: AdLoadStatus,
        errorCode: Int?,
        hasLiveLoadedAd: Boolean,
        hasBackgroundRefreshFailure: Boolean = false,
        isStaleInFlight: Boolean = false,
        forceRefreshAfterLongPause: Boolean = false
    ): Boolean {
        if (hasLiveLoadedAd) {
            if (isStaleInFlight) return true
            if (forceRefreshAfterLongPause) return true
            return hasBackgroundRefreshFailure && isRetryableErrorCode(errorCode)
        }
        if (status == AdLoadStatus.LOADING) return isStaleInFlight
        if (status != AdLoadStatus.NO_FILL && status != AdLoadStatus.FAILED) return false
        return isRetryableErrorCode(errorCode)
    }
}

/**
 * Ensures each explicit ad request records at most one failure outcome (so a watchdog
 * timeout and a late onAdFailedToLoad callback never double-count the same request)
 * and prevents duplicate onAdLoaded / background refresh error increments while still
 * allowing genuine AdMob auto-refresh cycles after a successful load.
 */
internal class AdRequestOutcomeTracker {
    private var currentToken: Long = 0L
    private var failureRecordedForToken: Long = -1L
    private var loadedRecordedForToken: Long = -1L
    private var lastAutoRefreshFailureElapsedMs: Long = Long.MIN_VALUE

    fun beginRequest(): Long {
        currentToken += 1L
        return currentToken
    }

    fun invalidatePending(): Long {
        currentToken += 1L
        return currentToken
    }

    fun currentToken(): Long = currentToken

    fun tryRecordFailure(token: Long = currentToken): Boolean {
        if (token <= 0L || token != currentToken) return false
        if (failureRecordedForToken == token) return false
        failureRecordedForToken = token
        return true
    }

    fun tryRecordLoaded(token: Long = currentToken): Boolean {
        if (token < currentToken) return false
        if (token > 0L && loadedRecordedForToken == token && failureRecordedForToken != token) {
            // Allow genuine subsequent auto-refresh loads after a prior successful load
            currentToken += 1L
            loadedRecordedForToken = currentToken
            lastAutoRefreshFailureElapsedMs = Long.MIN_VALUE
            return true
        }
        if (token == currentToken && loadedRecordedForToken == token) return false
        loadedRecordedForToken = token
        lastAutoRefreshFailureElapsedMs = Long.MIN_VALUE
        return true
    }

    fun tryRecordAutoRefreshFailure(
        elapsedRealtimeMs: Long,
        minDistinctRefreshGapMs: Long = MIN_AUTO_REFRESH_FAILURE_GAP_MS
    ): Boolean {
        if (loadedRecordedForToken <= 0L) return false
        if (lastAutoRefreshFailureElapsedMs != Long.MIN_VALUE &&
            elapsedRealtimeMs - lastAutoRefreshFailureElapsedMs < minDistinctRefreshGapMs
        ) {
            return false
        }
        lastAutoRefreshFailureElapsedMs = elapsedRealtimeMs
        return true
    }

    fun reset() {
        currentToken = 0L
        failureRecordedForToken = -1L
        loadedRecordedForToken = -1L
        lastAutoRefreshFailureElapsedMs = Long.MIN_VALUE
    }

    companion object {
        const val MIN_AUTO_REFRESH_FAILURE_GAP_MS: Long = 2_000L
    }
}

internal fun classifyAdError(errorCode: Int, message: String, domain: String): Pair<AdLoadStatus, String> {
    val cleanMsg = message.ifBlank { "No message provided" }
    val cleanDomain = domain.ifBlank { "unknown" }
    return when (errorCode) {
        AdRequest.ERROR_CODE_NO_FILL -> {
            AdLoadStatus.NO_FILL to "Code 3 (NO_FILL): $cleanMsg ($cleanDomain)"
        }
        AdRequest.ERROR_CODE_NETWORK_ERROR -> {
            AdLoadStatus.FAILED to "Code 2 (NETWORK_ERROR): $cleanMsg ($cleanDomain)"
        }
        AdRequest.ERROR_CODE_INVALID_REQUEST -> {
            AdLoadStatus.FAILED to "Code 1 (INVALID_REQUEST): $cleanMsg ($cleanDomain)"
        }
        AdRequest.ERROR_CODE_INTERNAL_ERROR -> {
            AdLoadStatus.FAILED to "Code 0 (INTERNAL_ERROR): $cleanMsg ($cleanDomain)"
        }
        AdRequest.ERROR_CODE_APP_ID_MISSING -> {
            AdLoadStatus.FAILED to "Code 8 (APP_ID_MISSING): $cleanMsg ($cleanDomain)"
        }
        else -> {
            AdLoadStatus.FAILED to "Code $errorCode: $cleanMsg ($cleanDomain)"
        }
    }
}

object GoogleAdMobManager : DefaultAdManager()
