package com.example.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.view.Display
import android.view.WindowManager
import kotlin.math.roundToInt

data class DeviceStats(
    val totalMemoryGb: Float = 0f,
    val availableMemoryGb: Float = 0f,
    val memoryUsagePercent: Int = 0,
    val isLowMemory: Boolean = false,
    val memoryThresholdGb: Float = 0f,
    val batteryLevelPercent: Int = 100,
    val isCharging: Boolean = false,
    val batteryTemperatureC: Float = 0f,
    val batteryHealth: String = "Good",
    val powerSource: String = "Battery",
    val isPowerSaveMode: Boolean = false,
    val totalStorageGb: Float = 0f,
    val availableStorageGb: Float = 0f,
    val storageUsagePercent: Int = 0,
    val cpuModel: String = Build.HARDWARE,
    val cpuBoard: String = Build.BOARD,
    val deviceModel: String = Build.MODEL,
    val androidVersion: String = Build.VERSION.RELEASE,
    val sdkInt: Int = Build.VERSION.SDK_INT,
    val cpuCores: Int = Runtime.getRuntime().availableProcessors(),
    val supportedAbis: String = Build.SUPPORTED_ABIS.joinToString(", "),
    val powerManagerThermalStatus: String = "Normal",
    val powerManagerThermalStatusCode: Int = 0,
    val isThermalStatusSupported: Boolean = false,
    val thermalHeadroom: Float = -1f, // -1f means unsupported / NaN
    val isThermalHeadroomSupported: Boolean = false,
    val displayRefreshRate: Float = 60f,
    val screenResolution: String = "Unavailable",
    val cpuLoadNote: String = "Per-process CPU clock & cross-app CPU load are isolated by Android SELinux on unrooted devices"
)

object DeviceMonitor {

    private val cacheLock = Any()
    @Volatile
    private var cachedStats: DeviceStats? = null
    @Volatile
    private var cachedIncludesHeadroom: Boolean = false
    @Volatile
    private var lastFetchElapsedMs: Long = 0L

    private const val DEFAULT_CACHE_TTL_MS = 5_000L
    private const val STORAGE_CACHE_TTL_MS = 5L * 60L * 1000L
    internal const val THERMAL_HEADROOM_MIN_INTERVAL_MS = 10_000L
    private const val THERMAL_HEADROOM_UNSUPPORTED_NAN_THRESHOLD = 2
    private const val BYTES_PER_GB = 1024f * 1024f * 1024f

    private val BATTERY_INTENT_FILTER = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    private val CACHED_CPU_MODEL: String = Build.HARDWARE.ifEmpty { "ARMv8-A" }
    private val CACHED_CPU_BOARD: String = Build.BOARD.ifEmpty { "Generic Board" }
    private val CACHED_DEVICE_MODEL: String = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
    private val CACHED_SUPPORTED_ABIS: String = Build.SUPPORTED_ABIS.joinToString(", ")
    private val CACHED_CPU_CORES: Int = Runtime.getRuntime().availableProcessors()

    @Volatile
    private var cachedDisplayModeId: Int = Int.MIN_VALUE
    @Volatile
    private var cachedDisplayResolution: String = "Unavailable"

    private fun round1(value: Float): Float =
        if (value.isFinite()) (value * 10f).roundToInt() / 10f else 0f

    private fun round2(value: Float): Float =
        if (value.isFinite()) (value * 100f).roundToInt() / 100f else 0f

    internal enum class ThermalHeadroomSupportState {
        UNKNOWN,
        SUPPORTED,
        UNSUPPORTED_HAL
    }

    private val storageCacheLock = Any()
    @Volatile
    private var lastStorageFetchElapsedMs: Long = 0L
    private var cachedTotalStorageGb: Float = 0f
    private var cachedAvailStorageGb: Float = 0f
    private var cachedStorageUsagePercent: Int = 0

    private val thermalHeadroomLock = Any()
    @Volatile
    private var hasAttemptedThermalHeadroomCall: Boolean = false
    @Volatile
    private var lastThermalHeadroomCallElapsedMs: Long = 0L
    @Volatile
    private var cachedThermalHeadroom: Float = -1f
    @Volatile
    private var cachedIsThermalHeadroomSupported: Boolean = false
    @Volatile
    internal var thermalHeadroomSupportState: ThermalHeadroomSupportState = ThermalHeadroomSupportState.UNKNOWN
    @Volatile
    private var consecutiveUnthrottledNaNCount: Int = 0

    @androidx.annotation.VisibleForTesting
    @Volatile
    internal var elapsedRealtimeProviderForTesting: () -> Long = {
        android.os.SystemClock.elapsedRealtime()
    }

    @androidx.annotation.VisibleForTesting
    @Volatile
    internal var thermalHeadroomProviderForTesting: ((PowerManager, Int) -> Float)? = null

    @androidx.annotation.VisibleForTesting
    @Volatile
    internal var storageFetchCountForTesting: Int = 0

    @androidx.annotation.VisibleForTesting
    @Volatile
    internal var thermalHeadroomFetchCountForTesting: Int = 0

    @androidx.annotation.VisibleForTesting
    @Volatile
    internal var statsFetchCountForTesting: Int = 0

    @androidx.annotation.VisibleForTesting
    internal fun resetThermalHeadroomForTesting() {
        synchronized(thermalHeadroomLock) {
            hasAttemptedThermalHeadroomCall = false
            lastThermalHeadroomCallElapsedMs = 0L
            cachedThermalHeadroom = -1f
            cachedIsThermalHeadroomSupported = false
            thermalHeadroomSupportState = ThermalHeadroomSupportState.UNKNOWN
            consecutiveUnthrottledNaNCount = 0
            thermalHeadroomFetchCountForTesting = 0
            thermalHeadroomProviderForTesting = null
            elapsedRealtimeProviderForTesting = { android.os.SystemClock.elapsedRealtime() }
        }
    }

    /**
     * Returns a fresh telemetry snapshot if [maxAgeMs] has elapsed since the last sample,
     * otherwise reuses the recent sample to prevent duplicate Binder/StatFs/ThermalHeadroom
     * polling when ViewModel benchmark recording and GamingOverlayService both run.
     *
     * When [includeThermalHeadroom] is false, skips [PowerManager.getThermalHeadroom] HAL IPC.
     * A cached snapshot with headroom satisfies both `true` and `false` requests within [maxAgeMs];
     * a cached minimal snapshot satisfies `false` requests and upgrades when `true` is requested.
     * Even when snapshot cache expires or [getDeviceStats] is called directly,
     * [PowerManager.getThermalHeadroom] remains strictly rate-limited to at most once per 10,000 ms.
     */
    fun getDeviceStatsCached(
        context: Context,
        maxAgeMs: Long = DEFAULT_CACHE_TTL_MS,
        includeThermalHeadroom: Boolean = true
    ): DeviceStats {
        val effectiveMaxAgeMs = maxAgeMs.coerceAtLeast(0L)
        val now = elapsedRealtimeProviderForTesting()
        val existing = cachedStats
        val scopeSatisfied = !includeThermalHeadroom || cachedIncludesHeadroom
        if (existing != null && scopeSatisfied && effectiveMaxAgeMs > 0L && (now - lastFetchElapsedMs) in 0..effectiveMaxAgeMs) {
            return existing
        }
        synchronized(cacheLock) {
            val recheckNow = elapsedRealtimeProviderForTesting()
            val lockedExisting = cachedStats
            val lockedScopeSatisfied = !includeThermalHeadroom || cachedIncludesHeadroom
            if (lockedExisting != null && lockedScopeSatisfied && effectiveMaxAgeMs > 0L && (recheckNow - lastFetchElapsedMs) in 0..effectiveMaxAgeMs) {
                return lockedExisting
            }
            val fresh = getDeviceStats(context, includeThermalHeadroom = includeThermalHeadroom)
            cachedStats = fresh
            cachedIncludesHeadroom = includeThermalHeadroom
            lastFetchElapsedMs = elapsedRealtimeProviderForTesting()
            return fresh
        }
    }

    fun invalidateCache(includeStorageCache: Boolean = false) {
        synchronized(cacheLock) {
            cachedStats = null
            cachedIncludesHeadroom = false
            lastFetchElapsedMs = 0L
        }
        if (includeStorageCache) {
            invalidateStorageCache()
        }
        // Intentionally do NOT reset thermalHeadroomLock here so cache invalidation cannot bypass
        // Android's 10,000 ms PowerManager.getThermalHeadroom() throttling guarantee.
    }

    fun invalidateStorageCache() {
        synchronized(cacheLock) {
            cachedStats = null
            cachedIncludesHeadroom = false
            lastFetchElapsedMs = 0L
            synchronized(storageCacheLock) {
                lastStorageFetchElapsedMs = 0L
                cachedTotalStorageGb = 0f
                cachedAvailStorageGb = 0f
                cachedStorageUsagePercent = 0
            }
        }
    }

    private fun readStorageCached(): Triple<Float, Float, Int> {
        val now = elapsedRealtimeProviderForTesting()
        if (lastStorageFetchElapsedMs > 0L && (now - lastStorageFetchElapsedMs) in 0..STORAGE_CACHE_TTL_MS) {
            return Triple(cachedTotalStorageGb, cachedAvailStorageGb, cachedStorageUsagePercent)
        }
        synchronized(storageCacheLock) {
            val recheck = elapsedRealtimeProviderForTesting()
            if (lastStorageFetchElapsedMs > 0L && (recheck - lastStorageFetchElapsedMs) in 0..STORAGE_CACHE_TTL_MS) {
                return Triple(cachedTotalStorageGb, cachedAvailStorageGb, cachedStorageUsagePercent)
            }
            var totalStorageGb = 0f
            var availStorageGb = 0f
            var storageUsagePercent = 0
            try {
                val stat = StatFs(Environment.getDataDirectory().path)
                val blockSize = stat.blockSizeLong
                val totalBlocks = stat.blockCountLong
                val availableBlocks = stat.availableBlocksLong

                totalStorageGb = (totalBlocks * blockSize) / BYTES_PER_GB
                availStorageGb = (availableBlocks * blockSize) / BYTES_PER_GB
                val usedStorageGb = totalStorageGb - availStorageGb
                storageUsagePercent = if (totalStorageGb > 0f) ((usedStorageGb / totalStorageGb) * 100).toInt() else 0
            } catch (_: Exception) {}
            cachedTotalStorageGb = totalStorageGb
            cachedAvailStorageGb = availStorageGb
            cachedStorageUsagePercent = storageUsagePercent
            lastStorageFetchElapsedMs = elapsedRealtimeProviderForTesting().coerceAtLeast(1L)
            storageFetchCountForTesting++
            return Triple(totalStorageGb, availStorageGb, storageUsagePercent)
        }
    }

    private fun readThermalHeadroomThrottled(powerManager: PowerManager): Pair<Float, Boolean> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return -1f to false
        }
        synchronized(thermalHeadroomLock) {
            if (thermalHeadroomSupportState == ThermalHeadroomSupportState.UNSUPPORTED_HAL) {
                return -1f to false
            }
            val now = elapsedRealtimeProviderForTesting()
            val elapsed = now - lastThermalHeadroomCallElapsedMs
            if (hasAttemptedThermalHeadroomCall && elapsed in 0 until THERMAL_HEADROOM_MIN_INTERVAL_MS) {
                return cachedThermalHeadroom to cachedIsThermalHeadroomSupported
            }
            hasAttemptedThermalHeadroomCall = true
            lastThermalHeadroomCallElapsedMs = now
            thermalHeadroomFetchCountForTesting++
            return try {
                val headroom = thermalHeadroomProviderForTesting?.invoke(powerManager, 30)
                    ?: powerManager.getThermalHeadroom(30)
                if (!headroom.isNaN() && headroom.isFinite() && headroom >= 0f) {
                    val rounded = round2(headroom)
                    consecutiveUnthrottledNaNCount = 0
                    thermalHeadroomSupportState = ThermalHeadroomSupportState.SUPPORTED
                    cachedThermalHeadroom = rounded
                    cachedIsThermalHeadroomSupported = true
                    rounded to true
                } else {
                    if (thermalHeadroomSupportState == ThermalHeadroomSupportState.UNKNOWN) {
                        consecutiveUnthrottledNaNCount++
                        if (consecutiveUnthrottledNaNCount >= THERMAL_HEADROOM_UNSUPPORTED_NAN_THRESHOLD) {
                            thermalHeadroomSupportState = ThermalHeadroomSupportState.UNSUPPORTED_HAL
                        }
                    }
                    // Transient or initial NaN never fabricates thermal headroom values.
                    cachedThermalHeadroom = -1f
                    cachedIsThermalHeadroomSupported = false
                    -1f to false
                }
            } catch (_: UnsupportedOperationException) {
                thermalHeadroomSupportState = ThermalHeadroomSupportState.UNSUPPORTED_HAL
                cachedThermalHeadroom = -1f
                cachedIsThermalHeadroomSupported = false
                -1f to false
            } catch (_: SecurityException) {
                thermalHeadroomSupportState = ThermalHeadroomSupportState.UNSUPPORTED_HAL
                cachedThermalHeadroom = -1f
                cachedIsThermalHeadroomSupported = false
                -1f to false
            } catch (_: Exception) {
                cachedThermalHeadroom = -1f
                cachedIsThermalHeadroomSupported = false
                -1f to false
            }
        }
    }

    fun getDeviceStats(
        context: Context,
        includeThermalHeadroom: Boolean = true
    ): DeviceStats {
        statsFetchCountForTesting++
        // Memory Monitoring via ActivityManager
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        var totalMemGb = 0f
        var availMemGb = 0f
        var thresholdMemGb = 0f
        var isLowMem = false
        if (activityManager != null) {
            try {
                activityManager.getMemoryInfo(memInfo)
                totalMemGb = memInfo.totalMem / BYTES_PER_GB
                availMemGb = memInfo.availMem / BYTES_PER_GB
                thresholdMemGb = memInfo.threshold / BYTES_PER_GB
                isLowMem = memInfo.lowMemory
            } catch (_: Exception) {}
        }
        val usedMemGb = totalMemGb - availMemGb
        val memUsagePercent = if (totalMemGb > 0f) ((usedMemGb / totalMemGb) * 100).toInt() else 0

        // Battery Monitoring via BatteryManager (sticky system broadcast)
        val batteryIntent = try {
            context.registerReceiver(null, BATTERY_INTENT_FILTER)
        } catch (_: Exception) {
            null
        }

        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: 100
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: 100
        val batteryPct = if (scale > 0 && level >= 0) (level * 100) / scale else 100

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val pluggedInt = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) ?: 0
        val powerSource = when (pluggedInt) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC Charger"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> if (isCharging) "Plugged" else "On Battery"
        }

        val healthInt = batteryIntent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
        val batteryHealth = when (healthInt) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
            else -> "Unknown"
        }

        val tempInt = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val batteryTemp = if (tempInt > 0) tempInt / 10f else 0f

        // Storage Monitoring via StatFs (cached for 5 minutes; changes slowly during sessions)
        val (totalStorageGb, availStorageGb, storageUsagePercent) = readStorageCached()

        // Android PowerManager Thermal Status & Battery Saver
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isPowerSaveMode = try {
            powerManager?.isPowerSaveMode == true
        } catch (_: Exception) {
            false
        }
        var thermalStatusCode = -1
        var thermalStatusDesc = "Unavailable (Requires Android 10+)"
        var isThermalStatusSupported = false
        var thermalHeadroom = -1f
        var isThermalHeadroomSupported = false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
            try {
                thermalStatusCode = powerManager.currentThermalStatus
                isThermalStatusSupported = true
                thermalStatusDesc = when (thermalStatusCode) {
                    PowerManager.THERMAL_STATUS_NONE -> "Normal (No throttling reported by OS)"
                    PowerManager.THERMAL_STATUS_LIGHT -> "Light (Minor throttling risk reported by OS)"
                    PowerManager.THERMAL_STATUS_MODERATE -> "Moderate (Throttling may begin depending on OEM)"
                    PowerManager.THERMAL_STATUS_SEVERE -> "Severe (OS reports thermal throttling active)"
                    PowerManager.THERMAL_STATUS_CRITICAL -> "Critical (Heavy thermal throttling active)"
                    PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency (Emergency thermal state)"
                    PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown (Thermal shutdown triggered)"
                    else -> "Unknown status ($thermalStatusCode)"
                }

                // Thermal Headroom API (Android 11+ / API 30+) — strictly throttled >= 10,000 ms across all callers
                if (includeThermalHeadroom && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val (headroom, supported) = readThermalHeadroomThrottled(powerManager)
                    thermalHeadroom = headroom
                    isThermalHeadroomSupported = supported
                }
            } catch (_: Exception) {
                isThermalStatusSupported = false
                thermalStatusDesc = "Error reading PowerManager thermal status"
            }
        }

        // Display Refresh Rate & Resolution via DisplayManager (works safely with Application context)
        var refreshRate = 60f
        var resolution = "Unavailable"
        try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            if (display != null) {
                val mode = display.mode
                refreshRate = mode?.refreshRate ?: display.refreshRate
                if (mode != null && mode.physicalWidth > 0 && mode.physicalHeight > 0) {
                    if (mode.modeId == cachedDisplayModeId && cachedDisplayResolution != "Unavailable") {
                        resolution = cachedDisplayResolution
                    } else {
                        resolution = "${mode.physicalWidth}x${mode.physicalHeight}"
                        cachedDisplayModeId = mode.modeId
                        cachedDisplayResolution = resolution
                    }
                }
            } else {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                @Suppress("DEPRECATION")
                refreshRate = wm?.defaultDisplay?.refreshRate ?: 60f
            }
        } catch (_: Exception) {}

        if (resolution == "Unavailable") {
            try {
                val m = context.resources.displayMetrics
                if (m.widthPixels > 0 && m.heightPixels > 0) {
                    resolution = "${m.widthPixels}x${m.heightPixels}"
                }
            } catch (_: Exception) {}
        }

        return DeviceStats(
            totalMemoryGb = round1(totalMemGb),
            availableMemoryGb = round1(availMemGb),
            memoryUsagePercent = memUsagePercent,
            isLowMemory = isLowMem,
            memoryThresholdGb = round1(thresholdMemGb),
            batteryLevelPercent = batteryPct,
            isCharging = isCharging,
            batteryTemperatureC = if (batteryTemp > 0f) batteryTemp else 0f,
            batteryHealth = batteryHealth,
            powerSource = powerSource,
            isPowerSaveMode = isPowerSaveMode,
            totalStorageGb = round1(totalStorageGb),
            availableStorageGb = round1(availStorageGb),
            storageUsagePercent = storageUsagePercent,
            cpuModel = CACHED_CPU_MODEL,
            cpuBoard = CACHED_CPU_BOARD,
            deviceModel = CACHED_DEVICE_MODEL,
            androidVersion = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            cpuCores = CACHED_CPU_CORES,
            supportedAbis = CACHED_SUPPORTED_ABIS,
            powerManagerThermalStatus = thermalStatusDesc,
            powerManagerThermalStatusCode = thermalStatusCode,
            isThermalStatusSupported = isThermalStatusSupported,
            thermalHeadroom = thermalHeadroom,
            isThermalHeadroomSupported = isThermalHeadroomSupported,
            displayRefreshRate = if (refreshRate.isFinite()) refreshRate.roundToInt().toFloat() else 60f,
            screenResolution = resolution
        )
    }
}
