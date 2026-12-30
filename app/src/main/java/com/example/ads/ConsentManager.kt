package com.example.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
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
    private const val CONSENT_CALLBACK_WATCHDOG_MS = 20_000L
    private const val INIT_IN_FLIGHT_TIMEOUT_MS = 30_000L
    private const val ZERO_ADAPTER_REQUERY_COOLDOWN_MS = 60_000L
    private const val CONSENT_STALE_REFRESH_MS = 6L * 60L * 60L * 1000L // 6 hours
    private val INIT_RETRY_BACKOFF_MS = longArrayOf(15_000L, 30_000L, 60_000L)
    private val isMobileAdsInitStarted = AtomicBoolean(false)
    private val isMobileAdsInitCompleted = AtomicBoolean(false)
    private val isConsentFlowInFlight = AtomicBoolean(false)
    @Volatile
    private var consentFlowStartedElapsedMs = 0L
    @Volatile
    private var activeConsentAttemptToken = 0L
    @Volatile
    private var lastConsentCheckCompletedElapsedMs = 0L
    @Volatile
    private var consecutiveConsentFailures = 0
    @Volatile
    private var nextConsentRetryAllowedElapsedMs = 0L
    @Volatile
    private var initStartedElapsedMs = 0L
    @Volatile
    private var activeInitAttemptToken = 0L
    @Volatile
    private var consecutiveInitFailures = 0
    @Volatile
    private var nextInitRetryAllowedElapsedMs = 0L
    @Volatile
    private var lastZeroAdapterQueryElapsedMs = 0L
    @Volatile
    private var lastReadyAdapters = 0
    @Volatile
    private var lastTotalAdapters = 0
    @Volatile
    private var hasZeroReadyAdapters = false
    @Volatile
    private var lastSdkStatusMessage = "AdMob SDK standby"

    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal data class SdkInitEvaluation(
        val isSdkInitialized: Boolean,
        val sdkInitStatus: AdSdkInitStatus,
        val readyAdaptersCount: Int,
        val totalAdaptersCount: Int,
        val message: String,
        val allowExplicitAdapterRequery: Boolean
    )

    internal fun evaluateSdkInitializationStatus(
        adapterStates: List<Pair<AdapterStatus.State, String>>,
        isTestMode: Boolean
    ): SdkInitEvaluation {
        val totalCount = adapterStates.size
        val readyCount = adapterStates.count { it.first == AdapterStatus.State.READY }
        val modeText = if (isTestMode) "Test Mode" else "Production Mode"
        val firstNotReadyDesc = adapterStates.firstOrNull {
            it.first != AdapterStatus.State.READY && it.second.isNotBlank()
        }?.second

        // Per Google Mobile Ads SDK semantics, OnInitializationCompleteListener completion means
        // the core SDK finished its initialization phase and ad requests (AdView/AdLoader) are
        // allowed to proceed; NOT_READY adapters (readyCount == 0) must not permanently block ad loads.
        val msg = when {
            totalCount == 0 -> "AdMob SDK Ready (Core SDK, $modeText)"
            readyCount == 0 -> {
                val detail = firstNotReadyDesc?.let { "; $it" }.orEmpty()
                "AdMob SDK Initialized (0/$totalCount adapters ready — ad loads allowed$detail, $modeText)"
            }
            readyCount < totalCount -> {
                "AdMob SDK Ready ($readyCount/$totalCount adapters, $modeText)"
            }
            else -> {
                "AdMob SDK Ready ($readyCount/$totalCount adapters, $modeText)"
            }
        }
        return SdkInitEvaluation(
            isSdkInitialized = true,
            sdkInitStatus = AdSdkInitStatus.INITIALIZED,
            readyAdaptersCount = readyCount,
            totalAdaptersCount = totalCount,
            message = msg,
            allowExplicitAdapterRequery = totalCount > 0 && readyCount < totalCount
        )
    }

    internal fun shouldRetryMobileAdsInit(
        canRequestAds: Boolean,
        isSdkInitialized: Boolean,
        isInitInFlight: Boolean
    ): Boolean = canRequestAds && !isSdkInitialized && !isInitInFlight

    internal fun computeInitBackoffMs(failureCount: Int): Long {
        if (failureCount <= 0) return 0L
        return INIT_RETRY_BACKOFF_MS[(failureCount - 1).coerceIn(0, INIT_RETRY_BACKOFF_MS.lastIndex)]
    }

    internal fun remainingInitRetryBackoffMs(nowMs: Long = SystemClock.elapsedRealtime()): Long {
        val target = nextInitRetryAllowedElapsedMs
        return if (target > nowMs) target - nowMs else 0L
    }

    internal fun remainingConsentRetryBackoffMs(nowMs: Long = SystemClock.elapsedRealtime()): Long {
        val target = nextConsentRetryAllowedElapsedMs
        return if (target > nowMs) target - nowMs else 0L
    }

    internal fun shouldRequeryZeroReadyAdapters(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        if (!isMobileAdsInitCompleted.get() || !hasZeroReadyAdapters || isMobileAdsInitStarted.get()) {
            return false
        }
        val lastQuery = lastZeroAdapterQueryElapsedMs
        return lastQuery == 0L || (nowMs - lastQuery) >= ZERO_ADAPTER_REQUERY_COOLDOWN_MS
    }

    internal fun remainingZeroAdapterRequeryCooldownMs(nowMs: Long = SystemClock.elapsedRealtime()): Long {
        if (!isMobileAdsInitCompleted.get() || !hasZeroReadyAdapters || isMobileAdsInitStarted.get()) {
            return 0L
        }
        val lastQuery = lastZeroAdapterQueryElapsedMs
        if (lastQuery == 0L) return 0L
        val target = lastQuery + ZERO_ADAPTER_REQUERY_COOLDOWN_MS
        return if (target > nowMs) target - nowMs else 0L
    }

    /**
     * Clears transient offline/unvalidated-network retry backoffs and zero-adapter requery cooldown
     * upon connectivity restoration without ever calling consentInformation.reset().
     */
    internal fun onNetworkRecovered() {
        nextInitRetryAllowedElapsedMs = 0L
        consecutiveInitFailures = 0
        nextConsentRetryAllowedElapsedMs = 0L
        consecutiveConsentFailures = 0
        if (hasZeroReadyAdapters) {
            lastZeroAdapterQueryElapsedMs = 0L
        }
    }

    internal fun shouldRefreshStaleConsent(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        if (isConsentFlowInFlight.get()) return false
        val lastCheck = lastConsentCheckCompletedElapsedMs
        return lastCheck == 0L || (nowMs - lastCheck) >= CONSENT_STALE_REFRESH_MS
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
        onConsentUpdated: (canRequestAds: Boolean, isPrivacyOptionsRequired: Boolean, consentStatus: AdConsentStatus, statusMessage: String, error: String?) -> Unit,
        onSdkStateChanged: (sdkInitStatus: AdSdkInitStatus, initialized: Boolean, readyCount: Int, totalCount: Int, sdkMessage: String) -> Unit,
        forceSdkRetry: Boolean = false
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
            if (forceSdkRetry) {
                val consentInformation = runCatching {
                    UserMessagingPlatform.getConsentInformation(appContext)
                }.getOrNull()
                if (consentInformation != null && safeCanRequestAds(consentInformation)) {
                    initializeMobileAdsInBackground(appContext, onSdkStateChanged, forceRetry = true)
                }
            }
            return
        }
        consentFlowStartedElapsedMs = now
        val consentAttemptToken = ++activeConsentAttemptToken
        initScope.launch {
            kotlinx.coroutines.delay(CONSENT_CALLBACK_WATCHDOG_MS)
            if (activeConsentAttemptToken == consentAttemptToken &&
                isConsentFlowInFlight.compareAndSet(true, false)
            ) {
                consentFlowStartedElapsedMs = 0L
                val timedOutAt = SystemClock.elapsedRealtime()
                val info = runCatching { UserMessagingPlatform.getConsentInformation(appContext) }.getOrNull()
                val canRequest = info != null && safeCanRequestAds(info)
                val privacyRequired = isPrivacyOptionsRequired(appContext)
                if (canRequest) {
                    consecutiveConsentFailures = 0
                    nextConsentRetryAllowedElapsedMs = 0L
                    lastConsentCheckCompletedElapsedMs = timedOutAt
                    Log.w(TAG, "UMP callback timed out after ${CONSENT_CALLBACK_WATCHDOG_MS / 1000}s; retaining prior-session consent")
                    onConsentUpdated(
                        true,
                        privacyRequired,
                        AdConsentStatus.GRANTED,
                        "Consent active (UMP refresh timed out; prior consent kept)",
                        null
                    )
                    initializeMobileAdsInBackground(appContext, onSdkStateChanged, forceRetry = forceSdkRetry)
                } else {
                    consecutiveConsentFailures += 1
                    val backoffMs = computeInitBackoffMs(consecutiveConsentFailures)
                    nextConsentRetryAllowedElapsedMs = timedOutAt + backoffMs
                    val msg = "Consent check timed out after ${CONSENT_CALLBACK_WATCHDOG_MS / 1000}s (retry in ${backoffMs / 1000}s)"
                    Log.w(TAG, msg)
                    onConsentUpdated(false, privacyRequired, AdConsentStatus.ERROR, msg, "UMP consent callback timed out")
                }
            }
        }
        try {
            val consentInformation = UserMessagingPlatform.getConsentInformation(appContext)
            val priorCanRequest = safeCanRequestAds(consentInformation)

            val paramsBuilder = ConsentRequestParameters.Builder()

            if (BuildConfig.DEBUG && AdMobConfig.IS_TEST_MODE) {
                val debugSettings = com.google.android.ump.ConsentDebugSettings.Builder(activity)
                    .addTestDeviceHashedId(com.google.android.gms.ads.AdRequest.DEVICE_ID_EMULATOR)
                    .build()
                paramsBuilder.setConsentDebugSettings(debugSettings)
            }

            val params = paramsBuilder.build()

            Log.w(TAG, "UMP consent check start: priorCanRequest=$priorCanRequest, testMode=${AdMobConfig.IS_TEST_MODE}")
            if (priorCanRequest) {
                Log.w(TAG, "UMP prior-session consent active: starting MobileAds init immediately")
                onConsentUpdated(
                    true,
                    isPrivacyOptionsRequired(appContext),
                    AdConsentStatus.GRANTED,
                    "Consent active from prior session",
                    null
                )
                initializeMobileAdsInBackground(appContext, onSdkStateChanged, forceRetry = forceSdkRetry)
            } else {
                onConsentUpdated(
                    false,
                    isPrivacyOptionsRequired(appContext),
                    AdConsentStatus.CHECKING,
                    "Checking UMP consent status",
                    null
                )
            }

            consentInformation.requestConsentInfoUpdate(
                activity,
                params,
                {
                    try {
                        if (activity.isFinishing || activity.isDestroyed) {
                            activeConsentAttemptToken += 1
                            isConsentFlowInFlight.set(false)
                            consentFlowStartedElapsedMs = 0L
                            val canRequest = safeCanRequestAds(consentInformation)
                            onConsentUpdated(
                                canRequest,
                                isPrivacyOptionsRequired(appContext),
                                if (canRequest) AdConsentStatus.GRANTED else AdConsentStatus.PENDING,
                                if (canRequest) "Consent status verified via UMP (canRequestAds=true)" else "Consent check deferred (activity closing)",
                                null
                            )
                            return@requestConsentInfoUpdate
                        }
                        UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { loadAndShowError ->
                            activeConsentAttemptToken += 1
                            isConsentFlowInFlight.set(false)
                            consentFlowStartedElapsedMs = 0L
                            val completedAt = SystemClock.elapsedRealtime()
                            val canRequest = safeCanRequestAds(consentInformation)
                            val privacyRequired = isPrivacyOptionsRequired(appContext)
                            val consentState = when {
                                canRequest -> AdConsentStatus.GRANTED
                                loadAndShowError != null -> AdConsentStatus.ERROR
                                else -> AdConsentStatus.NOT_GRANTED
                            }
                            if (canRequest) {
                                consecutiveConsentFailures = 0
                                nextConsentRetryAllowedElapsedMs = 0L
                                lastConsentCheckCompletedElapsedMs = completedAt
                            } else if (loadAndShowError != null) {
                                consecutiveConsentFailures += 1
                                nextConsentRetryAllowedElapsedMs =
                                    completedAt + computeInitBackoffMs(consecutiveConsentFailures)
                            } else {
                                lastConsentCheckCompletedElapsedMs = completedAt
                            }
                            val msg = when {
                                loadAndShowError != null && canRequest ->
                                    "Consent active (form note ${loadAndShowError.errorCode}: ${loadAndShowError.message})"
                                loadAndShowError != null ->
                                    "Consent form error (${loadAndShowError.errorCode}): ${loadAndShowError.message}"
                                canRequest -> "Consent status verified via UMP (canRequestAds=true)"
                                else -> "Consent not granted — network ads paused"
                            }
                            if (loadAndShowError != null) {
                                Log.w(TAG, "UMP consent form error (${loadAndShowError.errorCode}): ${loadAndShowError.message}")
                            } else {
                                Log.w(TAG, "UMP consent resolved: canRequestAds=$canRequest, privacyRequired=$privacyRequired")
                            }
                            onConsentUpdated(canRequest, privacyRequired, consentState, msg, loadAndShowError?.message)
                            if (canRequest) {
                                initializeMobileAdsInBackground(appContext, onSdkStateChanged, forceRetry = forceSdkRetry)
                            }
                        }
                    } catch (t: Throwable) {
                        activeConsentAttemptToken += 1
                        isConsentFlowInFlight.set(false)
                        consentFlowStartedElapsedMs = 0L
                        val completedAt = SystemClock.elapsedRealtime()
                        val canRequest = safeCanRequestAds(consentInformation)
                        if (canRequest) {
                            consecutiveConsentFailures = 0
                            nextConsentRetryAllowedElapsedMs = 0L
                            lastConsentCheckCompletedElapsedMs = completedAt
                        } else {
                            consecutiveConsentFailures += 1
                            nextConsentRetryAllowedElapsedMs =
                                completedAt + computeInitBackoffMs(consecutiveConsentFailures)
                        }
                        Log.w(TAG, "UMP consent form exception: ${t.message}")
                        onConsentUpdated(
                            canRequest,
                            isPrivacyOptionsRequired(appContext),
                            if (canRequest) AdConsentStatus.GRANTED else AdConsentStatus.ERROR,
                            "Consent form notice: ${t.message ?: "unavailable"}",
                            t.message
                        )
                        if (canRequest) {
                            initializeMobileAdsInBackground(appContext, onSdkStateChanged, forceRetry = forceSdkRetry)
                        }
                    }
                },
                { requestConsentError ->
                    activeConsentAttemptToken += 1
                    isConsentFlowInFlight.set(false)
                    consentFlowStartedElapsedMs = 0L
                    val completedAt = SystemClock.elapsedRealtime()
                    val canRequest = safeCanRequestAds(consentInformation)
                    if (canRequest) {
                        consecutiveConsentFailures = 0
                        nextConsentRetryAllowedElapsedMs = 0L
                        lastConsentCheckCompletedElapsedMs = completedAt
                    } else {
                        consecutiveConsentFailures += 1
                        nextConsentRetryAllowedElapsedMs =
                            completedAt + computeInitBackoffMs(consecutiveConsentFailures)
                    }
                    val privacyRequired = isPrivacyOptionsRequired(appContext)
                    val msg = "Consent update failed (${requestConsentError.errorCode}: ${requestConsentError.message}); canRequest=$canRequest"
                    Log.w(TAG, "UMP consent info update failed (${requestConsentError.errorCode}): ${requestConsentError.message}; canRequest=$canRequest")
                    onConsentUpdated(
                        canRequest,
                        privacyRequired,
                        if (canRequest) AdConsentStatus.GRANTED else AdConsentStatus.ERROR,
                        msg,
                        requestConsentError.message
                    )
                    if (canRequest) {
                        initializeMobileAdsInBackground(appContext, onSdkStateChanged, forceRetry = forceSdkRetry)
                    }
                }
            )
        } catch (t: Throwable) {
            activeConsentAttemptToken += 1
            isConsentFlowInFlight.set(false)
            consentFlowStartedElapsedMs = 0L
            val failedAt = SystemClock.elapsedRealtime()
            consecutiveConsentFailures += 1
            nextConsentRetryAllowedElapsedMs = failedAt + computeInitBackoffMs(consecutiveConsentFailures)
            onConsentUpdated(
                false,
                false,
                AdConsentStatus.ERROR,
                "UMP unavailable: ${t.message ?: "unknown error"}",
                t.message
            )
            onSdkStateChanged(
                AdSdkInitStatus.FAILED,
                false,
                0,
                0,
                "AdMob SDK unavailable: ${t.message ?: "UMP unavailable"}"
            )
        }
    }

    fun initializeMobileAdsInBackground(
        context: Context,
        onSdkStateChanged: (sdkInitStatus: AdSdkInitStatus, initialized: Boolean, readyCount: Int, totalCount: Int, sdkMessage: String) -> Unit,
        forceRetry: Boolean = false
    ) {
        val now = SystemClock.elapsedRealtime()
        val completed = isMobileAdsInitCompleted.get()
        val shouldRequeryAdapters = completed && hasZeroReadyAdapters && (
            forceRetry ||
                lastZeroAdapterQueryElapsedMs == 0L ||
                now - lastZeroAdapterQueryElapsedMs >= ZERO_ADAPTER_REQUERY_COOLDOWN_MS
            )
        if (completed && !shouldRequeryAdapters) {
            onSdkStateChanged(
                AdSdkInitStatus.INITIALIZED,
                true,
                lastReadyAdapters,
                lastTotalAdapters,
                lastSdkStatusMessage
            )
            return
        }
        if (isMobileAdsInitStarted.get() && initStartedElapsedMs > 0L &&
            now - initStartedElapsedMs >= INIT_IN_FLIGHT_TIMEOUT_MS
        ) {
            Log.w(TAG, "MobileAds init exceeded ${INIT_IN_FLIGHT_TIMEOUT_MS / 1000}s; resetting stale init lock")
            isMobileAdsInitStarted.set(false)
            initStartedElapsedMs = 0L
        }
        if (!forceRetry && !completed && nextInitRetryAllowedElapsedMs > 0L && now < nextInitRetryAllowedElapsedMs) {
            val remainingSec = ((nextInitRetryAllowedElapsedMs - now) / 1000L).coerceAtLeast(1L)
            Log.w(TAG, "MobileAds init retry deferred (${remainingSec}s backoff remaining)")
            return
        }
        if (!isMobileAdsInitStarted.compareAndSet(false, true)) {
            Log.w(TAG, "MobileAds init already in progress; waiting for active callback")
            return
        }
        if (completed) {
            lastZeroAdapterQueryElapsedMs = now
        }
        initStartedElapsedMs = now
        val attemptToken = ++activeInitAttemptToken

        if (!completed) {
            val initializingMsg = if (AdMobConfig.IS_TEST_MODE) {
                "Initializing Google Mobile Ads SDK (Test Mode)"
            } else {
                "Initializing Google Mobile Ads SDK (Production Mode)"
            }
            lastSdkStatusMessage = initializingMsg
            onSdkStateChanged(AdSdkInitStatus.INITIALIZING, false, lastReadyAdapters, lastTotalAdapters, initializingMsg)
        }

        val appContext = context.applicationContext
        initScope.launch {
            // Non-blocking watchdog in case Google Play Services drops the init callback
            launch {
                kotlinx.coroutines.delay(INIT_IN_FLIGHT_TIMEOUT_MS)
                if (activeInitAttemptToken == attemptToken &&
                    isMobileAdsInitStarted.compareAndSet(true, false)
                ) {
                    initStartedElapsedMs = 0L
                    if (!isMobileAdsInitCompleted.get()) {
                        consecutiveInitFailures += 1
                        val backoffMs = computeInitBackoffMs(consecutiveInitFailures)
                        nextInitRetryAllowedElapsedMs = SystemClock.elapsedRealtime() + backoffMs
                        val timeoutMsg = "AdMob SDK init timed out after ${INIT_IN_FLIGHT_TIMEOUT_MS / 1000}s (attempt $consecutiveInitFailures, retry in ${backoffMs / 1000}s)"
                        lastSdkStatusMessage = timeoutMsg
                        Log.e(TAG, timeoutMsg)
                        onSdkStateChanged(AdSdkInitStatus.FAILED, false, 0, 0, timeoutMsg)
                    }
                }
            }

            val invokeMobileAdsInit: () -> Unit = {
                try {
                    if (BuildConfig.DEBUG && AdMobConfig.IS_TEST_MODE) {
                        val requestConfig = RequestConfiguration.Builder()
                            .setTestDeviceIds(listOf(com.google.android.gms.ads.AdRequest.DEVICE_ID_EMULATOR))
                            .build()
                        MobileAds.setRequestConfiguration(requestConfig)
                    }
                    MobileAds.initialize(appContext) { initStatus ->
                        val statusMap = initStatus.adapterStatusMap
                        val adapterStates = statusMap.values.map {
                            it.initializationState to it.description.orEmpty()
                        }
                        val evaluation = evaluateSdkInitializationStatus(
                            adapterStates = adapterStates,
                            isTestMode = AdMobConfig.IS_TEST_MODE
                        )
                        lastReadyAdapters = evaluation.readyAdaptersCount
                        lastTotalAdapters = evaluation.totalAdaptersCount
                        hasZeroReadyAdapters = evaluation.allowExplicitAdapterRequery
                        lastZeroAdapterQueryElapsedMs = if (evaluation.allowExplicitAdapterRequery) {
                            SystemClock.elapsedRealtime()
                        } else {
                            0L
                        }
                        lastSdkStatusMessage = evaluation.message
                        consecutiveInitFailures = 0
                        nextInitRetryAllowedElapsedMs = 0L
                        initStartedElapsedMs = 0L
                        isMobileAdsInitCompleted.set(true)
                        isMobileAdsInitStarted.set(false)
                        Log.w(TAG, evaluation.message)
                        onSdkStateChanged(
                            evaluation.sdkInitStatus,
                            evaluation.isSdkInitialized,
                            evaluation.readyAdaptersCount,
                            evaluation.totalAdaptersCount,
                            evaluation.message
                        )
                    }
                } catch (t: Throwable) {
                    isMobileAdsInitStarted.set(false)
                    initStartedElapsedMs = 0L
                    if (!isMobileAdsInitCompleted.get()) {
                        consecutiveInitFailures += 1
                        val backoffMs = computeInitBackoffMs(consecutiveInitFailures)
                        nextInitRetryAllowedElapsedMs = SystemClock.elapsedRealtime() + backoffMs
                        val msg = "AdMob SDK init failed (attempt $consecutiveInitFailures, retry in ${backoffMs / 1000}s): ${t.message ?: "unavailable"}"
                        lastSdkStatusMessage = msg
                        Log.e(TAG, msg, t)
                        onSdkStateChanged(AdSdkInitStatus.FAILED, false, 0, 0, msg)
                    } else {
                        Log.w(TAG, "AdMob SDK adapter re-query skipped after error: ${t.message}")
                    }
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                invokeMobileAdsInit()
            } else {
                Handler(Looper.getMainLooper()).post(invokeMobileAdsInit)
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
        activeConsentAttemptToken += 1
        lastConsentCheckCompletedElapsedMs = 0L
        consecutiveConsentFailures = 0
        nextConsentRetryAllowedElapsedMs = 0L
        initStartedElapsedMs = 0L
        activeInitAttemptToken += 1
        consecutiveInitFailures = 0
        nextInitRetryAllowedElapsedMs = 0L
        lastZeroAdapterQueryElapsedMs = 0L
        lastReadyAdapters = 0
        lastTotalAdapters = 0
        hasZeroReadyAdapters = false
    }

    fun resetInitFlagForTesting() {
        resetInitFlag()
    }

    /**
     * Ordinary manual "Refresh Ad Status" flow: clears transient retry backoffs and refreshes UMP
     * consent + MobileAds SDK initialization WITHOUT calling consentInformation.reset(), so valid
     * user consent from Google's UMP SDK is preserved.
     */
    fun retryConsentAndSdkFlow(
        activity: Activity,
        onConsentUpdated: (canRequestAds: Boolean, isPrivacyOptionsRequired: Boolean, consentStatus: AdConsentStatus, statusMessage: String, error: String?) -> Unit,
        onSdkStateChanged: (sdkInitStatus: AdSdkInitStatus, initialized: Boolean, readyCount: Int, totalCount: Int, sdkMessage: String) -> Unit
    ) {
        nextInitRetryAllowedElapsedMs = 0L
        consecutiveInitFailures = 0
        nextConsentRetryAllowedElapsedMs = 0L
        consecutiveConsentFailures = 0
        lastZeroAdapterQueryElapsedMs = 0L
        if (isConsentFlowInFlight.get()) {
            isConsentFlowInFlight.set(false)
            consentFlowStartedElapsedMs = 0L
        }
        gatherConsentAndInitializeAds(
            activity = activity,
            onConsentUpdated = onConsentUpdated,
            onSdkStateChanged = onSdkStateChanged,
            forceSdkRetry = true
        )
    }
}
