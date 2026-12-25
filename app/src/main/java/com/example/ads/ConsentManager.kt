package com.example.ads

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.example.BuildConfig
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.gms.ads.initialization.AdapterStatus
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages Google User Messaging Platform (UMP) consent collection and safe background
 * initialization of the Google Mobile Ads SDK without blocking app startup.
 */
object ConsentManager {

    private const val TAG = "ZeroXAds"
    private const val CONSENT_IN_FLIGHT_TIMEOUT_MS = 30_000L
    private const val INIT_IN_FLIGHT_TIMEOUT_MS = 30_000L
    private val INIT_RETRY_BACKOFF_MS = longArrayOf(15_000L, 30_000L, 60_000L)
    private val isMobileAdsInitStarted = AtomicBoolean(false)
    private val isMobileAdsInitCompleted = AtomicBoolean(false)
    private val isConsentFlowInFlight = AtomicBoolean(false)
    @Volatile
    private var consentFlowStartedElapsedMs = 0L
    @Volatile
    private var initStartedElapsedMs = 0L
    @Volatile
    private var consecutiveInitFailures = 0
    @Volatile
    private var nextInitRetryAllowedElapsedMs = 0L
    @Volatile
    private var lastReadyAdapters = 0
    @Volatile
    private var lastTotalAdapters = 0
    @Volatile
    private var lastSdkStatusMessage = "AdMob SDK standby"

    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal fun shouldRetryMobileAdsInit(
        canRequestAds: Boolean,
        isSdkInitialized: Boolean,
        isInitInFlight: Boolean
    ): Boolean = canRequestAds && !isSdkInitialized && !isInitInFlight

    internal fun computeInitBackoffMs(failureCount: Int): Long {
        if (failureCount <= 0) return 0L
        return INIT_RETRY_BACKOFF_MS[(failureCount - 1).coerceIn(0, INIT_RETRY_BACKOFF_MS.lastIndex)]
    }

    fun isPrivacyOptionsRequired(context: Context): Boolean {
        return try {
            val info = UserMessagingPlatform.getConsentInformation(context.applicationContext)
            info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        } catch (_: Throwable) {
            false
        }
    }

    fun gatherConsentAndInitializeAds(
        activity: Activity,
        onConsentUpdated: (canRequestAds: Boolean, isPrivacyOptionsRequired: Boolean, statusMessage: String, error: String?) -> Unit,
        onSdkInitialized: (initialized: Boolean, readyCount: Int, totalCount: Int, sdkMessage: String) -> Unit
    ) {
        val appContext = activity.applicationContext
        val now = SystemClock.elapsedRealtime()
        if (isConsentFlowInFlight.get() && consentFlowStartedElapsedMs > 0L &&
            now - consentFlowStartedElapsedMs >= CONSENT_IN_FLIGHT_TIMEOUT_MS
        ) {
            Log.w(TAG, "UMP consent check exceeded ${CONSENT_IN_FLIGHT_TIMEOUT_MS / 1000}s; resetting stale in-flight lock")
            isConsentFlowInFlight.set(false)
        }
        if (!isConsentFlowInFlight.compareAndSet(false, true)) {
            return
        }
        consentFlowStartedElapsedMs = now
        try {
            val consentInformation = UserMessagingPlatform.getConsentInformation(appContext)

            val paramsBuilder = ConsentRequestParameters.Builder()

            if (BuildConfig.DEBUG && AdMobConfig.IS_TEST_MODE) {
                val debugSettings = com.google.android.ump.ConsentDebugSettings.Builder(activity)
                    .addTestDeviceHashedId(com.google.android.gms.ads.AdRequest.DEVICE_ID_EMULATOR)
                    .build()
                paramsBuilder.setConsentDebugSettings(debugSettings)
            }

            val params = paramsBuilder.build()

            Log.w(TAG, "UMP consent check start: priorCanRequest=${safeCanRequestAds(consentInformation)}, testMode=${AdMobConfig.IS_TEST_MODE}")
            consentInformation.requestConsentInfoUpdate(
                activity,
                params,
                {
                    try {
                        UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { loadAndShowError ->
                            isConsentFlowInFlight.set(false)
                            val canRequest = safeCanRequestAds(consentInformation)
                            val privacyRequired = isPrivacyOptionsRequired(appContext)
                            val msg = when {
                                loadAndShowError != null -> "Consent form completed with note: ${loadAndShowError.message}"
                                canRequest -> "Consent status verified via UMP (canRequestAds=true)"
                                else -> "Consent not granted — network ads paused"
                            }
                            if (loadAndShowError != null) {
                                Log.w(TAG, "UMP consent form error (${loadAndShowError.errorCode}): ${loadAndShowError.message}")
                            } else {
                                Log.w(TAG, "UMP consent resolved: canRequestAds=$canRequest, privacyRequired=$privacyRequired")
                            }
                            onConsentUpdated(canRequest, privacyRequired, msg, loadAndShowError?.message)
                            if (canRequest) {
                                initializeMobileAdsInBackground(appContext, onSdkInitialized)
                            }
                        }
                    } catch (t: Throwable) {
                        isConsentFlowInFlight.set(false)
                        val canRequest = safeCanRequestAds(consentInformation)
                        Log.w(TAG, "UMP consent form exception: ${t.message}")
                        onConsentUpdated(
                            canRequest,
                            isPrivacyOptionsRequired(appContext),
                            "Consent form notice: ${t.message ?: "offline / test environment"}",
                            t.message
                        )
                        if (canRequest) {
                            initializeMobileAdsInBackground(appContext, onSdkInitialized)
                        }
                    }
                },
                { requestConsentError ->
                    isConsentFlowInFlight.set(false)
                    val canRequest = safeCanRequestAds(consentInformation)
                    val privacyRequired = isPrivacyOptionsRequired(appContext)
                    val msg = "Consent update failed (${requestConsentError.message}); canRequest=$canRequest"
                    Log.w(TAG, "UMP consent info update failed (${requestConsentError.errorCode}): ${requestConsentError.message}; canRequest=$canRequest")
                    onConsentUpdated(
                        canRequest,
                        privacyRequired,
                        msg,
                        requestConsentError.message
                    )
                    if (canRequest) {
                        initializeMobileAdsInBackground(appContext, onSdkInitialized)
                    }
                }
            )

            // Also honor prior-session consent immediately without duplicating init
            if (safeCanRequestAds(consentInformation)) {
                Log.w(TAG, "UMP prior-session consent active: starting MobileAds init immediately")
                onConsentUpdated(
                    true,
                    isPrivacyOptionsRequired(appContext),
                    "Consent active from prior session",
                    null
                )
                initializeMobileAdsInBackground(appContext, onSdkInitialized)
            }
        } catch (t: Throwable) {
            isConsentFlowInFlight.set(false)
            onConsentUpdated(
                false,
                false,
                "UMP unavailable in current environment",
                t.message
            )
            onSdkInitialized(false, 0, 0, "AdMob SDK unavailable in current environment")
        }
    }

    fun initializeMobileAdsInBackground(
        context: Context,
        onSdkInitialized: (initialized: Boolean, readyCount: Int, totalCount: Int, sdkMessage: String) -> Unit,
        forceRetry: Boolean = false
    ) {
        if (isMobileAdsInitCompleted.get()) {
            onSdkInitialized(true, lastReadyAdapters, lastTotalAdapters, lastSdkStatusMessage)
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (isMobileAdsInitStarted.get() && initStartedElapsedMs > 0L &&
            now - initStartedElapsedMs >= INIT_IN_FLIGHT_TIMEOUT_MS
        ) {
            Log.w(TAG, "MobileAds init exceeded ${INIT_IN_FLIGHT_TIMEOUT_MS / 1000}s; resetting stale init lock")
            isMobileAdsInitStarted.set(false)
        }
        if (!forceRetry && nextInitRetryAllowedElapsedMs > 0L && now < nextInitRetryAllowedElapsedMs) {
            val remainingSec = ((nextInitRetryAllowedElapsedMs - now) / 1000L).coerceAtLeast(1L)
            Log.w(TAG, "MobileAds init retry deferred (${remainingSec}s backoff remaining)")
            return
        }
        if (!isMobileAdsInitStarted.compareAndSet(false, true)) {
            Log.w(TAG, "MobileAds init already in progress; waiting for active callback")
            return
        }
        initStartedElapsedMs = now

        val appContext = context.applicationContext
        initScope.launch {
            try {
                if (BuildConfig.DEBUG && AdMobConfig.IS_TEST_MODE) {
                    val requestConfig = RequestConfiguration.Builder()
                        .setTestDeviceIds(listOf(com.google.android.gms.ads.AdRequest.DEVICE_ID_EMULATOR))
                        .build()
                    MobileAds.setRequestConfiguration(requestConfig)
                }
                MobileAds.initialize(appContext) { initStatus ->
                    val statusMap = initStatus.adapterStatusMap
                    val totalCount = statusMap.size
                    val readyCount = statusMap.values.count { it.initializationState == AdapterStatus.State.READY }
                    val modeText = if (AdMobConfig.IS_TEST_MODE) "Test Mode" else "Production Mode"
                    val msg = "AdMob SDK Ready ($readyCount/$totalCount adapters, $modeText)"
                    lastReadyAdapters = readyCount
                    lastTotalAdapters = totalCount
                    lastSdkStatusMessage = msg
                    consecutiveInitFailures = 0
                    nextInitRetryAllowedElapsedMs = 0L
                    initStartedElapsedMs = 0L
                    isMobileAdsInitCompleted.set(true)
                    Log.w(TAG, msg)
                    onSdkInitialized(true, readyCount, totalCount, msg)
                }
            } catch (t: Throwable) {
                isMobileAdsInitStarted.set(false)
                isMobileAdsInitCompleted.set(false)
                initStartedElapsedMs = 0L
                consecutiveInitFailures += 1
                val backoffMs = computeInitBackoffMs(consecutiveInitFailures)
                nextInitRetryAllowedElapsedMs = SystemClock.elapsedRealtime() + backoffMs
                val msg = "AdMob SDK init failed (attempt $consecutiveInitFailures, retry in ${backoffMs / 1000}s): ${t.message ?: "unavailable"}"
                lastSdkStatusMessage = msg
                Log.e(TAG, msg, t)
                onSdkInitialized(false, 0, 0, msg)
            }
        }
    }

    fun showPrivacyOptionsForm(
        activity: Activity,
        onDismissed: (String?) -> Unit
    ) {
        try {
            UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
                onDismissed(formError?.message)
            }
        } catch (t: Throwable) {
            onDismissed(t.message ?: "Privacy options form unavailable offline")
        }
    }

    private fun safeCanRequestAds(info: ConsentInformation): Boolean {
        return try {
            info.canRequestAds()
        } catch (_: Throwable) {
            false
        }
    }

    fun resetInitFlag() {
        isMobileAdsInitStarted.set(false)
        isMobileAdsInitCompleted.set(false)
        isConsentFlowInFlight.set(false)
        consentFlowStartedElapsedMs = 0L
        initStartedElapsedMs = 0L
        consecutiveInitFailures = 0
        nextInitRetryAllowedElapsedMs = 0L
        lastReadyAdapters = 0
        lastTotalAdapters = 0
    }

    fun resetInitFlagForTesting() {
        resetInitFlag()
    }

    fun retryConsentAndSdkFlow(
        activity: Activity,
        onConsentUpdated: (canRequestAds: Boolean, isPrivacyOptionsRequired: Boolean, statusMessage: String, error: String?) -> Unit,
        onSdkInitialized: (initialized: Boolean, readyCount: Int, totalCount: Int, sdkMessage: String) -> Unit
    ) {
        resetInitFlag()
        try {
            val consentInformation = UserMessagingPlatform.getConsentInformation(activity.applicationContext)
            consentInformation.reset()
        } catch (_: Throwable) {}
        gatherConsentAndInitializeAds(activity, onConsentUpdated, onSdkInitialized)
    }
}
