package com.example.data

import android.os.PowerManager
import java.util.Locale

enum class FpsProvenance(val label: String) {
    MEASURED("Measured"),
    USER_REPORTED("User-Reported"),
    ESTIMATED("Estimated"),
    SUPPORTED_LIMIT("Supported / Limit"),
    UNAVAILABLE("Unavailable")
}

enum class FpsAvailability(val label: String) {
    AVAILABLE("Available"),
    PARTIAL("Partial"),
    UNAVAILABLE("Unavailable"),
    UNSUPPORTED("Unsupported")
}

enum class FrameStabilityRisk(val label: String) {
    LOW_RISK("Low Risk"),
    MODERATE_RISK("Moderate Risk"),
    ELEVATED_RISK("Elevated Risk"),
    HIGH_RISK("High Risk"),
    INSUFFICIENT_DATA("Insufficient Data")
}

enum class GameWorkloadClass(val displayName: String) {
    HEAVY_3D_OPEN_WORLD("Heavy 3D / Open World"),
    COMPETITIVE_SHOOTER("Competitive 3D Shooter"),
    ARCADE_RACING("Arcade 3D Racing"),
    SANDBOX_CPU_BOUND("Sandbox / CPU-Sensitive"),
    GENERAL_UNKNOWN("General / Unknown Game")
}

enum class GameFpsSupportStatus(val label: String) {
    KNOWN_CATALOGUED("Known In-Game Options"),
    UNVERIFIED_OR_UNKNOWN_GAME("Unverified / Unknown Game")
}

data class InternalBenchmarkFpsSummary(
    val canvasFps: Float,
    val avgFrameTimeMs: Float,
    val recordedAtMs: Long,
    val deviceModel: String,
    val provenance: FpsProvenance = FpsProvenance.MEASURED,
    val scopeDisclaimer: String =
        "Measures ZeroX Boost internal UI canvas workload only — not third-party game FPS."
)

/**
 * Pillar 1: Actual Measured FPS.
 * Strictly isolated from user-reported FPS, estimated stability, display refresh rate,
 * and internal UI canvas benchmark numbers.
 */
data class MeasuredFpsPillar(
    val provenance: FpsProvenance,
    val availability: FpsAvailability,
    val externalGameFpsAvg: Float?,
    val externalGameFpsMin: Float?,
    val externalFrameTimeMs: Float?,
    val sourceLabel: String,
    val measurementConfidence: String,
    val measurementPeriodLabel: String?,
    val unavailableReason: String,
    val internalBenchmarkFps: InternalBenchmarkFpsSummary?,
    val ambiguousLegacySessionCount: Int = 0,
    val ambiguousLegacyNote: String? = null
)

data class UserReportedFpsEntrySummary(
    val sessionId: String,
    val sessionLabel: String,
    val gameTitle: String,
    val fps: Float,
    val formattedFps: String,
    val recordedAtMs: Long,
    val sourceNote: String = "Manual entry (external overlay / Game Turbo)"
)

/**
 * Pillar 2: User-Reported FPS.
 * Strictly manual user-entered observations validated with [ManualFpsValidator].
 */
data class UserReportedFpsPillar(
    val provenance: FpsProvenance,
    val availability: FpsAvailability,
    val hasEntries: Boolean,
    val latestEntry: UserReportedFpsEntrySummary?,
    val entriesCount: Int,
    val averageReportedFps: Float?,
    val minReportedFps: Float?,
    val maxReportedFps: Float?,
    val honestNote: String
)

/**
 * Pillar 3: Estimated Frame-Stability Risk.
 * Never fabricates numeric FPS predictions; evaluates qualitative frame-pacing stability risk
 * from hardware capability, thermal state, RAM headroom, Battery Saver, and game workload.
 */
data class EstimatedStabilityPillar(
    val provenance: FpsProvenance,
    val risk: FrameStabilityRisk,
    val headline: String,
    val explanation: String,
    val confidencePercent: Int,
    val workloadClass: GameWorkloadClass,
    val contributingFactors: List<String>,
    val deviceLimitations: List<String>,
    val availableEvidence: List<String>,
    val missingTelemetry: List<String>,
    val recommendedActions: List<String>
)

data class KnownGameFpsProfile(
    val canonicalTitle: String,
    val workloadClass: GameWorkloadClass,
    val knownFpsOptions: List<Int>,
    val note: String
)

/**
 * Pillar 4: Game / Device-Supported FPS Limits.
 * Distinguishes panel refresh modes, known game FPS menu tiers, conservative device capability
 * ceilings, and active temporary modifiers (Battery Saver / thermal pressure).
 */
data class SupportedFpsLimitsPillar(
    val provenance: FpsProvenance,
    val availability: FpsAvailability,
    val maxDisplayRefreshHz: Float?,
    val currentDisplayRefreshHz: Float?,
    val supportedRefreshRatesHz: List<Float>,
    val adaptiveDisplayNote: String,
    val gameSupportStatus: GameFpsSupportStatus,
    val knownGameFpsOptions: List<Int>,
    val deviceSupportedCeilingFps: Int?,
    val verifiedOverlapFpsOptions: List<Int>,
    val recommendedTargetFps: Int?,
    val recommendedTargetSummary: String,
    val explicitUnknownsAndLimits: List<String>
)

data class FpsIntelligenceReport(
    val gameTitle: String?,
    val packageName: String?,
    val evaluatedAtMs: Long,
    val measuredPillar: MeasuredFpsPillar,
    val userReportedPillar: UserReportedFpsPillar,
    val stabilityPillar: EstimatedStabilityPillar,
    val supportedLimitsPillar: SupportedFpsLimitsPillar
)

object SupportedFpsLimitsEvaluator {

    private data class CatalogEntry(
        val keywords: List<String>,
        val packageNames: List<String>,
        val profile: KnownGameFpsProfile
    )

    private val catalog = listOf(
        CatalogEntry(
            keywords = listOf("genshin"),
            packageNames = listOf("com.miHoYo.GenshinImpact"),
            profile = KnownGameFpsProfile(
                canonicalTitle = "Genshin Impact",
                workloadClass = GameWorkloadClass.HEAVY_3D_OPEN_WORLD,
                knownFpsOptions = listOf(30, 60),
                note = "In-game menu exposes 30 FPS and 60 FPS (selected high-tier devices may show higher options per HoYoverse support)."
            )
        ),
        CatalogEntry(
            keywords = listOf("bgmi", "pubg", "battlegrounds mobile"),
            packageNames = listOf("com.pubg.imobile", "com.tencent.ig"),
            profile = KnownGameFpsProfile(
                canonicalTitle = "BGMI / PUBG Mobile",
                workloadClass = GameWorkloadClass.COMPETITIVE_SHOOTER,
                knownFpsOptions = listOf(30, 40, 60, 90, 120),
                note = "In-game Frame Rate tiers (High/Ultra/Extreme/90/120 FPS) depend on Smooth graphics preset and Krafton/OEM device whitelists."
            )
        ),
        CatalogEntry(
            keywords = listOf("call of duty", "codm", "cod mobile"),
            packageNames = listOf("com.activision.callofduty.shooter"),
            profile = KnownGameFpsProfile(
                canonicalTitle = "Call of Duty: Mobile",
                workloadClass = GameWorkloadClass.COMPETITIVE_SHOOTER,
                knownFpsOptions = listOf(30, 45, 60, 90, 120),
                note = "MP and BR expose different Frame Rate caps (Max/Ultra) controlled by Activision's per-SoC whitelist."
            )
        ),
        CatalogEntry(
            keywords = listOf("free fire"),
            packageNames = listOf("com.dts.freefiremax", "com.dts.freefireth"),
            profile = KnownGameFpsProfile(
                canonicalTitle = "Free Fire / Free Fire MAX",
                workloadClass = GameWorkloadClass.COMPETITIVE_SHOOTER,
                knownFpsOptions = listOf(30, 60),
                note = "In-game Display settings offer Normal (~30 FPS) and High FPS (up to ~60 FPS)."
            )
        ),
        CatalogEntry(
            keywords = listOf("mobile legends", "mlbb"),
            packageNames = listOf("com.mobile.legends"),
            profile = KnownGameFpsProfile(
                canonicalTitle = "Mobile Legends: Bang Bang",
                workloadClass = GameWorkloadClass.COMPETITIVE_SHOOTER,
                knownFpsOptions = listOf(30, 60, 90, 120),
                note = "High/Ultra Frame Rate tiers require Moonton's device whitelist."
            )
        ),
        CatalogEntry(
            keywords = listOf("asphalt 9", "asphalt legends"),
            packageNames = listOf("com.gameloft.android.ANGL.GloftA9"),
            profile = KnownGameFpsProfile(
                canonicalTitle = "Asphalt 9: Legends",
                workloadClass = GameWorkloadClass.ARCADE_RACING,
                knownFpsOptions = listOf(30, 60),
                note = "Supports 30 FPS default and 60 FPS on driver-eligible devices."
            )
        ),
        CatalogEntry(
            keywords = listOf("minecraft"),
            packageNames = listOf("com.mojang.minecraftpe"),
            profile = KnownGameFpsProfile(
                canonicalTitle = "Minecraft",
                workloadClass = GameWorkloadClass.SANDBOX_CPU_BOUND,
                knownFpsOptions = listOf(30, 60, 90, 120),
                note = "Frame pacing depends heavily on Chunk Render Distance and single-core CPU load; slider can target up to display refresh rate."
            )
        )
    )

    fun resolveKnownGameProfile(gameTitle: String?, packageName: String?): KnownGameFpsProfile? {
        val pkg = packageName?.trim().orEmpty()
        val title = gameTitle?.trim()?.lowercase(Locale.US).orEmpty()
        if (pkg.isBlank() && title.isBlank()) return null

        if (pkg.isNotBlank()) {
            catalog.firstOrNull { entry ->
                entry.packageNames.any { it.equals(pkg, ignoreCase = true) }
            }?.let { return it.profile }
        }
        if (title.isNotBlank()) {
            catalog.firstOrNull { entry ->
                entry.keywords.any { kw -> title.contains(kw) }
            }?.let { return it.profile }
        }
        return null
    }

    fun evaluate(
        gameTitle: String?,
        packageName: String?,
        deviceIqReport: DeviceIqReport?,
        deviceStats: DeviceStats
    ): SupportedFpsLimitsPillar {
        val displayIntel = deviceIqReport?.display
        val rawCurrentHz = displayIntel?.currentRefreshRateHz?.takeIf { it > 0f }
            ?: deviceStats.displayRefreshRate.takeIf { it > 0f }
        val supportedModes = displayIntel?.supportedRefreshRates
            ?.filter { it > 0f }
            ?.distinct()
            ?.sorted()
            .orEmpty()
        val rawMaxHz = listOfNotNull(
            displayIntel?.maxRefreshRateHz?.takeIf { it > 0f },
            supportedModes.maxOrNull(),
            rawCurrentHz
        ).maxOrNull()

        val adaptiveNote = when {
            supportedModes.size >= 2 ->
                "Multiple display refresh modes reported (${supportedModes.joinToString("/") { "${it.toInt()}" }} Hz). Dynamic switching depends on OS & game policy."
            rawMaxHz != null ->
                "Single refresh mode reported (${rawMaxHz.toInt()} Hz); adaptive LTPO scaling is unconfirmed by standard Display APIs."
            else ->
                "Display refresh rate modes unavailable."
        }

        val knownGame = resolveKnownGameProfile(gameTitle, packageName)
        val gameStatus = if (knownGame != null) {
            GameFpsSupportStatus.KNOWN_CATALOGUED
        } else {
            GameFpsSupportStatus.UNVERIFIED_OR_UNKNOWN_GAME
        }

        val gpuTier = deviceIqReport?.gpu?.gpuTier ?: GpuPerformanceTier.UNKNOWN
        val gpuVerified = deviceIqReport?.gpu?.let {
            it.isProbeSuccess && it.gpuTier != GpuPerformanceTier.UNKNOWN && it.gpuFamily != GpuFamily.EMULATOR_OR_SOFTWARE
        } ?: false
        val deviceTier = deviceIqReport?.tier ?: CapabilityTier.UNKNOWN
        val isLowRam = deviceIqReport?.ram?.isLowRamDevice == true ||
            (deviceIqReport?.ram?.totalRamGb?.let { it in 0.1f..3.6f } == true) ||
            (deviceStats.totalMemoryGb in 0.1f..3.6f)

        val deviceCeilingFps: Int? = computeDeviceSupportedCeilingFps(
            gpuTier = gpuTier,
            gpuVerified = gpuVerified,
            deviceTier = deviceTier,
            isLowRam = isLowRam,
            workloadClass = knownGame?.workloadClass ?: GameWorkloadClass.GENERAL_UNKNOWN
        )

        val displayCeilingInt = rawMaxHz?.toInt()
        val isBatterySaverOn = deviceIqReport?.platformOem?.isPowerSaveMode == true || deviceStats.isPowerSaveMode
        val thermalCode = deviceIqReport?.thermal?.thermalStatusCode ?: deviceStats.powerManagerThermalStatusCode
        val batteryTempC = deviceIqReport?.thermal?.batteryTempC ?: deviceStats.batteryTemperatureC
        val hasThermalPressure = thermalCode >= PowerManager.THERMAL_STATUS_MODERATE ||
            (batteryTempC > 0f && batteryTempC >= 40.0f)

        val verifiedOverlap = if (knownGame != null && deviceCeilingFps != null && displayCeilingInt != null) {
            knownGame.knownFpsOptions.filter { option ->
                option <= displayCeilingInt + 2 && option <= deviceCeilingFps
            }
        } else {
            emptyList()
        }

        val baseRecommendedTarget = when {
            verifiedOverlap.isNotEmpty() -> verifiedOverlap.maxOrNull()
            knownGame != null && displayCeilingInt != null ->
                knownGame.knownFpsOptions.filter { it <= displayCeilingInt + 2 }.minOrNull()
            deviceCeilingFps != null && displayCeilingInt != null ->
                minOf(deviceCeilingFps, displayCeilingInt).let { cap ->
                    when {
                        cap >= 60 -> 60
                        cap >= 45 -> 45
                        else -> 30
                    }
                }
            else -> null
        }

        val effectiveRecommendedTarget = when {
            baseRecommendedTarget == null -> null
            thermalCode >= PowerManager.THERMAL_STATUS_SEVERE -> minOf(baseRecommendedTarget, 30)
            isBatterySaverOn || hasThermalPressure -> minOf(baseRecommendedTarget, 40).let { capped ->
                if (knownGame != null) {
                    knownGame.knownFpsOptions.filter { it <= capped }.maxOrNull() ?: minOf(baseRecommendedTarget, 30)
                } else {
                    30
                }
            }
            else -> baseRecommendedTarget
        }

        val recommendedSummary = buildRecommendedTargetSummary(
            knownGame = knownGame,
            rawMaxHz = rawMaxHz,
            deviceCeilingFps = deviceCeilingFps,
            verifiedOverlap = verifiedOverlap,
            recommendedTarget = effectiveRecommendedTarget,
            isBatterySaverOn = isBatterySaverOn,
            hasThermalPressure = hasThermalPressure,
            gpuVerified = gpuVerified
        )

        val unknowns = buildList {
            add("Display refresh rate (${rawMaxHz?.toInt()?.let { "$it Hz" } ?: "Unknown"}) is the panel scan limit, not guaranteed in-game FPS.")
            if (knownGame == null) {
                add(
                    if (gameTitle.isNullOrBlank()) {
                        "No specific game selected — game FPS menu caps and OEM whitelists cannot be checked."
                    } else {
                        "\"$gameTitle\" is not in ZeroX Boost's verified FPS catalog; check the game's in-app graphics/FPS menu directly."
                    }
                )
            } else {
                add("${knownGame.canonicalTitle}: ${knownGame.note}")
                add("Game publishers control per-device FPS whitelists server-side; third-party apps cannot inspect or unlock hidden FPS tiers.")
            }
            if (!gpuVerified) {
                add("GPU rendering tier could not be verified — hardware FPS capability ceiling remains unconfirmed.")
            }
            if (isBatterySaverOn) {
                add("Temporary modifier: Android Battery Saver is ON, which restricts background/CPU scheduling and favors lower FPS targets until disabled.")
            }
            if (hasThermalPressure) {
                add("Temporary modifier: Elevated OS thermal state or chassis heat reduces sustained clocks until the device cools.")
            }
        }

        val availability = when {
            rawMaxHz == null -> FpsAvailability.UNAVAILABLE
            knownGame == null || !gpuVerified -> FpsAvailability.PARTIAL
            else -> FpsAvailability.AVAILABLE
        }

        return SupportedFpsLimitsPillar(
            provenance = FpsProvenance.SUPPORTED_LIMIT,
            availability = availability,
            maxDisplayRefreshHz = rawMaxHz,
            currentDisplayRefreshHz = rawCurrentHz,
            supportedRefreshRatesHz = supportedModes,
            adaptiveDisplayNote = adaptiveNote,
            gameSupportStatus = gameStatus,
            knownGameFpsOptions = knownGame?.knownFpsOptions.orEmpty(),
            deviceSupportedCeilingFps = deviceCeilingFps,
            verifiedOverlapFpsOptions = verifiedOverlap,
            recommendedTargetFps = effectiveRecommendedTarget,
            recommendedTargetSummary = recommendedSummary,
            explicitUnknownsAndLimits = unknowns
        )
    }

    private fun computeDeviceSupportedCeilingFps(
        gpuTier: GpuPerformanceTier,
        gpuVerified: Boolean,
        deviceTier: CapabilityTier,
        isLowRam: Boolean,
        workloadClass: GameWorkloadClass
    ): Int? {
        if (!gpuVerified || deviceTier == CapabilityTier.UNKNOWN) return null
        if (isLowRam || gpuTier == GpuPerformanceTier.ENTRY || deviceTier == CapabilityTier.LOW_END) {
            return if (workloadClass == GameWorkloadClass.HEAVY_3D_OPEN_WORLD) 30 else 40
        }
        return when (gpuTier) {
            GpuPerformanceTier.FLAGSHIP -> if (workloadClass == GameWorkloadClass.HEAVY_3D_OPEN_WORLD) 60 else 120
            GpuPerformanceTier.HIGH_END -> if (workloadClass == GameWorkloadClass.HEAVY_3D_OPEN_WORLD) 60 else 90
            GpuPerformanceTier.MID_RANGE -> if (workloadClass == GameWorkloadClass.HEAVY_3D_OPEN_WORLD) 30 else 60
            GpuPerformanceTier.ENTRY -> 30
            GpuPerformanceTier.UNKNOWN -> null
        }
    }

    private fun buildRecommendedTargetSummary(
        knownGame: KnownGameFpsProfile?,
        rawMaxHz: Float?,
        deviceCeilingFps: Int?,
        verifiedOverlap: List<Int>,
        recommendedTarget: Int?,
        isBatterySaverOn: Boolean,
        hasThermalPressure: Boolean,
        gpuVerified: Boolean
    ): String {
        if (rawMaxHz == null) {
            return "Unavailable — display refresh rate could not be read."
        }
        if (knownGame == null) {
            return if (recommendedTarget != null) {
                "Unverified game limits — stay conservative around $recommendedTarget FPS and confirm supported options inside the game menu."
            } else {
                "Unverified game & GPU limits on ${rawMaxHz.toInt()} Hz display — check in-game FPS options directly."
            }
        }
        if (!gpuVerified || deviceCeilingFps == null) {
            return "${knownGame.canonicalTitle} lists ${knownGame.knownFpsOptions.joinToString("/")} FPS in-game, but GPU tier is unverified so safe ceiling cannot be confirmed."
        }
        if (verifiedOverlap.isEmpty()) {
            return "No high-FPS overlap verified for ${knownGame.canonicalTitle} on this hardware/display (${rawMaxHz.toInt()} Hz); favor ${recommendedTarget ?: 30} FPS."
        }
        val modifierNote = when {
            hasThermalPressure && isBatterySaverOn -> " (reduced temporarily due to thermal load & Battery Saver)"
            hasThermalPressure -> " (reduced temporarily due to active thermal pressure)"
            isBatterySaverOn -> " (reduced temporarily while Battery Saver is ON)"
            else -> ""
        }
        return "${recommendedTarget ?: verifiedOverlap.max()} FPS target — panel supports ${rawMaxHz.toInt()} Hz, game options verified up to ${verifiedOverlap.max()} FPS on this GPU tier$modifierNote."
    }
}

/**
 * Pure, deterministic Four-Pillar FPS Intelligence engine for ZeroX Boost 2.0.
 *
 * Enforces strict separation across:
 * 1. Measured FPS (external game FPS Unavailable unless genuinely measured; internal canvas benchmark separated)
 * 2. User-Reported FPS (manual entries stored in `userReportedFps`)
 * 3. Estimated Frame-Stability Risk (qualitative risk + evidence/limitations, never fabricated FPS numbers)
 * 4. Game / Device-Supported FPS Limits (display Hz, catalogued game options, GPU ceiling, temporary modifiers)
 */
object ZeroXFpsIntelligenceEngine {

    private val genuineExternalFpsSourceMarkers = listOf(
        "adb gfxinfo",
        "perfetto"
    )

    private val misleadingOrAmbiguousLegacyMarkers = listOf(
        "powermanager",
        "oem overlay",
        "oem game turbo",
        "local",
        "none (fps unavailable)"
    )

    fun evaluate(
        gameTitle: String? = null,
        packageName: String? = null,
        selectedGameProfile: GameProfile? = null,
        deviceIqReport: DeviceIqReport? = null,
        deviceStats: DeviceStats = DeviceStats(),
        sessions: List<BenchmarkSessionReport> = emptyList(),
        benchmarkLabResults: List<BenchmarkLabRunResult> = emptyList(),
        evaluatedAtMs: Long = System.currentTimeMillis()
    ): FpsIntelligenceReport {
        val resolvedTitle = selectedGameProfile?.name?.takeIf { it.isNotBlank() }
            ?: gameTitle?.takeIf { it.isNotBlank() }
        val resolvedPkg = selectedGameProfile?.packageName?.takeIf { it.isNotBlank() }
            ?: packageName?.takeIf { it.isNotBlank() }

        val relevantSessions = filterSessionsForContext(sessions, resolvedTitle, resolvedPkg)

        val measured = evaluateMeasuredPillar(
            sessions = relevantSessions,
            benchmarkLabResults = benchmarkLabResults
        )
        val userReported = evaluateUserReportedPillar(sessions = relevantSessions)
        val stability = evaluateStabilityPillar(
            gameTitle = resolvedTitle,
            packageName = resolvedPkg,
            deviceIqReport = deviceIqReport,
            deviceStats = deviceStats,
            sessions = relevantSessions
        )
        val supportedLimits = SupportedFpsLimitsEvaluator.evaluate(
            gameTitle = resolvedTitle,
            packageName = resolvedPkg,
            deviceIqReport = deviceIqReport,
            deviceStats = deviceStats
        )

        return FpsIntelligenceReport(
            gameTitle = resolvedTitle,
            packageName = resolvedPkg,
            evaluatedAtMs = evaluatedAtMs,
            measuredPillar = measured,
            userReportedPillar = userReported,
            stabilityPillar = stability,
            supportedLimitsPillar = supportedLimits
        )
    }

    internal fun isGenuineMeasuredExternalSource(fpsMeasurementSource: String): Boolean {
        val normalized = fpsMeasurementSource.trim().lowercase(Locale.US)
        if (normalized.isEmpty()) return false
        if (misleadingOrAmbiguousLegacyMarkers.any { normalized.contains(it) }) return false
        return genuineExternalFpsSourceMarkers.any { normalized.contains(it) }
    }

    internal fun isAmbiguousLegacyMeasuredRow(report: BenchmarkSessionReport): Boolean {
        val avg = report.measuredAvgFps ?: return false
        if (avg.isNaN() || avg.isInfinite() || avg <= 0f) return false
        return !isGenuineMeasuredExternalSource(report.fpsMeasurementSource)
    }

    private fun filterSessionsForContext(
        sessions: List<BenchmarkSessionReport>,
        gameTitle: String?,
        packageName: String?
    ): List<BenchmarkSessionReport> {
        if (gameTitle.isNullOrBlank() && packageName.isNullOrBlank()) {
            return sessions
        }
        return sessions.filter { s ->
            val pkgMatch = !packageName.isNullOrBlank() &&
                s.packageName.isNotBlank() &&
                s.packageName.equals(packageName, ignoreCase = true)
            val titleMatch = !gameTitle.isNullOrBlank() &&
                s.gameTitle.equals(gameTitle, ignoreCase = true)
            pkgMatch || titleMatch
        }
    }

    internal fun evaluateMeasuredPillar(
        sessions: List<BenchmarkSessionReport>,
        benchmarkLabResults: List<BenchmarkLabRunResult>
    ): MeasuredFpsPillar {
        val latestCanvas = benchmarkLabResults
            .filter {
                it.workloadType == WorkloadType.GRAPHICS_CANVAS.displayName &&
                    !it.wasAbortedDueToThermal &&
                    it.scoreOrOpsPerSec > 0.0 &&
                    !it.scoreOrOpsPerSec.isNaN() &&
                    !it.scoreOrOpsPerSec.isInfinite()
            }
            .maxByOrNull { it.timestamp }

        val canvasSummary = latestCanvas?.let { run ->
            val fps = run.scoreOrOpsPerSec.toFloat()
            val frameMs = if (fps > 0f) 1000f / fps else 0f
            InternalBenchmarkFpsSummary(
                canvasFps = fps,
                avgFrameTimeMs = frameMs,
                recordedAtMs = run.timestamp,
                deviceModel = run.deviceModel
            )
        }

        val sortedSessions = sessions.sortedByDescending {
            if (it.endTimeMs > 0L) it.endTimeMs else it.startTimeMs
        }

        val ambiguousRows = sortedSessions.filter { isAmbiguousLegacyMeasuredRow(it) }
        val genuineSession = sortedSessions.firstOrNull { session ->
            val avg = session.measuredAvgFps
            avg != null && !avg.isNaN() && !avg.isInfinite() && avg > 0f &&
                isGenuineMeasuredExternalSource(session.fpsMeasurementSource)
        }

        val ambiguousNote = if (ambiguousRows.isNotEmpty()) {
            "${ambiguousRows.size} historical session(s) contain legacy unverified FPS entries from an earlier build (kept in history, excluded from verified telemetry)."
        } else {
            null
        }

        if (genuineSession != null) {
            val avg = genuineSession.measuredAvgFps!!
            val min = genuineSession.measuredMinFps?.takeIf { !it.isNaN() && !it.isInfinite() && it > 0f }
            val frameMs = genuineSession.measuredFrameTimeMs?.takeIf { !it.isNaN() && !it.isInfinite() && it > 0f }
                ?: (1000f / avg)
            return MeasuredFpsPillar(
                provenance = FpsProvenance.MEASURED,
                availability = FpsAvailability.AVAILABLE,
                externalGameFpsAvg = avg,
                externalGameFpsMin = min,
                externalFrameTimeMs = frameMs,
                sourceLabel = genuineSession.fpsMeasurementSource,
                measurementConfidence = "Verified External Session Source",
                measurementPeriodLabel = "${genuineSession.durationSeconds}s (${genuineSession.sessionLabel})",
                unavailableReason = "",
                internalBenchmarkFps = canvasSummary,
                ambiguousLegacySessionCount = ambiguousRows.size,
                ambiguousLegacyNote = ambiguousNote
            )
        }

        return MeasuredFpsPillar(
            provenance = FpsProvenance.UNAVAILABLE,
            availability = FpsAvailability.UNAVAILABLE,
            externalGameFpsAvg = null,
            externalGameFpsMin = null,
            externalFrameTimeMs = null,
            sourceLabel = "None (Android Sandbox)",
            measurementConfidence = "Unavailable",
            measurementPeriodLabel = null,
            unavailableReason = "Third-party game FPS cannot be measured without root, ADB profiler, or OEM system privileges. Android isolates external app frame buffers.",
            internalBenchmarkFps = canvasSummary,
            ambiguousLegacySessionCount = ambiguousRows.size,
            ambiguousLegacyNote = ambiguousNote
        )
    }

    internal fun evaluateUserReportedPillar(
        sessions: List<BenchmarkSessionReport>
    ): UserReportedFpsPillar {
        val validEntries = sessions
            .sortedByDescending { if (it.endTimeMs > 0L) it.endTimeMs else it.startTimeMs }
            .mapNotNull { report ->
                val raw = report.userReportedFps ?: return@mapNotNull null
                if (ManualFpsValidator.validateNumber(raw) !is ManualFpsValidationResult.Valid) {
                    return@mapNotNull null
                }
                UserReportedFpsEntrySummary(
                    sessionId = report.id,
                    sessionLabel = report.sessionLabel,
                    gameTitle = report.gameTitle,
                    fps = raw,
                    formattedFps = ManualFpsValidator.formatFps(raw),
                    recordedAtMs = if (report.endTimeMs > 0L) report.endTimeMs else report.startTimeMs
                )
            }

        if (validEntries.isEmpty()) {
            return UserReportedFpsPillar(
                provenance = FpsProvenance.UNAVAILABLE,
                availability = FpsAvailability.UNAVAILABLE,
                hasEntries = false,
                latestEntry = null,
                entriesCount = 0,
                averageReportedFps = null,
                minReportedFps = null,
                maxReportedFps = null,
                honestNote = "No user-reported FPS logged yet. Enter FPS observed in Game Turbo or an external overlay during or after a session."
            )
        }

        val fpsValues = validEntries.map { it.fps }
        return UserReportedFpsPillar(
            provenance = FpsProvenance.USER_REPORTED,
            availability = FpsAvailability.AVAILABLE,
            hasEntries = true,
            latestEntry = validEntries.first(),
            entriesCount = validEntries.size,
            averageReportedFps = fpsValues.average().toFloat(),
            minReportedFps = fpsValues.minOrNull(),
            maxReportedFps = fpsValues.maxOrNull(),
            honestNote = "User-entered observation from an external overlay or OEM Game Turbo. Stored separately and never treated as ZeroX hardware telemetry."
        )
    }

    internal fun evaluateStabilityPillar(
        gameTitle: String?,
        packageName: String?,
        deviceIqReport: DeviceIqReport?,
        deviceStats: DeviceStats,
        sessions: List<BenchmarkSessionReport>
    ): EstimatedStabilityPillar {
        val knownGame = SupportedFpsLimitsEvaluator.resolveKnownGameProfile(gameTitle, packageName)
        val workloadClass = knownGame?.workloadClass ?: GameWorkloadClass.GENERAL_UNKNOWN

        val gpuIntel = deviceIqReport?.gpu
        val gpuVerified = gpuIntel != null &&
            gpuIntel.isProbeSuccess &&
            gpuIntel.gpuTier != GpuPerformanceTier.UNKNOWN &&
            gpuIntel.gpuFamily != GpuFamily.EMULATOR_OR_SOFTWARE
        val gpuTier = gpuIntel?.gpuTier ?: GpuPerformanceTier.UNKNOWN

        val totalRamGb = deviceIqReport?.ram?.totalRamGb?.takeIf { it > 0f }
            ?: deviceStats.totalMemoryGb.takeIf { it > 0f } ?: 0f
        val availRamGb = deviceIqReport?.ram?.availableRamGb?.takeIf { it > 0f }
            ?: deviceStats.availableMemoryGb.takeIf { it > 0f } ?: 0f
        val isLowRamDevice = deviceIqReport?.ram?.isLowRamDevice == true ||
            (totalRamGb in 0.1f..3.6f)
        val isLowMemoryNow = deviceIqReport?.ram?.isLowMemory == true ||
            deviceStats.isLowMemory ||
            (availRamGb in 0.01f..1.0f)

        val thermalCode = deviceIqReport?.thermal?.thermalStatusCode
            ?: deviceStats.powerManagerThermalStatusCode
        val thermalLabel = deviceIqReport?.thermal?.thermalStatusLabel?.takeIf { it.isNotBlank() }
            ?: deviceStats.powerManagerThermalStatus
        val batteryTempC = deviceIqReport?.thermal?.batteryTempC?.takeIf { it > 0f }
            ?: deviceStats.batteryTemperatureC.takeIf { it > 0f } ?: 0f
        val isThermalSupported = deviceIqReport?.thermal?.isEventDrivenSupported == true ||
            deviceStats.isThermalStatusSupported || thermalCode >= 0
        val thermalHeadroom = deviceIqReport?.thermal?.thermalHeadroom?.takeIf {
            deviceIqReport.thermal.isThermalHeadroomSupported && it >= 0f
        } ?: deviceStats.thermalHeadroom.takeIf { deviceStats.isThermalHeadroomSupported && it >= 0f }

        val isBatterySaverOn = deviceIqReport?.platformOem?.isPowerSaveMode == true ||
            deviceStats.isPowerSaveMode

        val recentThrottledCount = sessions.take(5).count { it.throttlingObserved }

        val availableEvidence = mutableListOf<String>()
        val missingTelemetry = mutableListOf<String>()

        if (gpuVerified) {
            availableEvidence.add("GPU tier: ${gpuTier.displayName} (${gpuIntel?.glRenderer ?: gpuIntel?.gpuFamily?.displayName})")
        } else {
            missingTelemetry.add("Verified GPU hardware tier (probe incomplete or unmapped renderer)")
        }

        if (totalRamGb > 0f) {
            availableEvidence.add(
                String.format(
                    Locale.US,
                    "Memory: %.1f GB free / %.1f GB total",
                    availRamGb,
                    totalRamGb
                )
            )
        } else {
            missingTelemetry.add("System RAM capacity telemetry")
        }

        if (isThermalSupported || batteryTempC > 0f) {
            val tempPart = if (batteryTempC > 0f) String.format(Locale.US, "%.1f°C battery", batteryTempC) else "battery temp unavailable"
            val headroomPart = thermalHeadroom?.let { String.format(Locale.US, ", headroom %.0f%%", it * 100f) }.orEmpty()
            availableEvidence.add("Thermals: $thermalLabel ($tempPart$headroomPart)")
        } else {
            missingTelemetry.add("OS thermal status & battery temperature sensors")
        }

        availableEvidence.add("Battery Saver: ${if (isBatterySaverOn) "ON" else "OFF"}")
        if (sessions.isNotEmpty()) {
            availableEvidence.add("Session history: ${sessions.size} recorded session(s), $recentThrottledCount throttled recently")
        } else {
            missingTelemetry.add("Recorded session thermal trend for this device/game")
        }

        // Strict safeguard: if Device IQ is absent AND neither verified GPU nor thermal/RAM data exists -> Insufficient Data
        if (deviceIqReport == null && !gpuVerified && totalRamGb <= 0f && batteryTempC <= 0f && thermalCode <= 0) {
            return EstimatedStabilityPillar(
                provenance = FpsProvenance.UNAVAILABLE,
                risk = FrameStabilityRisk.INSUFFICIENT_DATA,
                headline = "Insufficient Hardware Telemetry",
                explanation = "Device IQ hardware probe and live thermal/memory telemetry have not been collected yet, so frame-stability risk cannot be reliably evaluated.",
                confidencePercent = 15,
                workloadClass = workloadClass,
                contributingFactors = listOf("Hardware profile and thermal sensors have not been evaluated yet."),
                deviceLimitations = listOf("Cannot estimate frame pacing stability without GPU tier, memory headroom, and thermal signals."),
                availableEvidence = availableEvidence,
                missingTelemetry = missingTelemetry,
                recommendedActions = listOf("Run Device IQ hardware inspection or start a tracked session to gather thermal and memory telemetry.")
            )
        }

        if (!gpuVerified && !isThermalSupported && batteryTempC <= 0f) {
            return EstimatedStabilityPillar(
                provenance = FpsProvenance.UNAVAILABLE,
                risk = FrameStabilityRisk.INSUFFICIENT_DATA,
                headline = "Insufficient GPU & Thermal Telemetry",
                explanation = "Both GPU hardware classification and thermal sensor telemetry are unavailable on this environment.",
                confidencePercent = 20,
                workloadClass = workloadClass,
                contributingFactors = listOf("GPU capability probe and thermal sensors unavailable."),
                deviceLimitations = listOf("RAM capacity alone cannot predict rendering stability or thermal throttling risk."),
                availableEvidence = availableEvidence,
                missingTelemetry = missingTelemetry,
                recommendedActions = listOf("Refresh Device IQ on a physical device or record a short session to capture battery & OS thermal status.")
            )
        }

        val factors = mutableListOf<String>()
        val limitations = mutableListOf<String>()
        val actions = mutableListOf<String>()
        var riskScore = 10

        // 1. Thermal pressure (highest priority runtime signal — overrides optimistic hardware)
        val severeThermal = thermalCode >= PowerManager.THERMAL_STATUS_SEVERE || batteryTempC >= 42.0f
        val moderateThermal = thermalCode == PowerManager.THERMAL_STATUS_MODERATE ||
            batteryTempC in 39.5f..41.9f ||
            (thermalHeadroom != null && thermalHeadroom >= 0.85f)
        val lightThermal = thermalCode == PowerManager.THERMAL_STATUS_LIGHT ||
            batteryTempC in 38.0f..39.4f ||
            (thermalHeadroom != null && thermalHeadroom in 0.70f..0.849f)

        when {
            severeThermal -> {
                riskScore += 50
                factors.add("Active severe thermal throttling (${thermalLabel}${if (batteryTempC > 0f) ", ${String.format(Locale.US, "%.1f", batteryTempC)}°C" else ""}) is actively downclocking CPU/GPU.")
                actions.add("Pause heavy gameplay, unplug any fast charger, and let the device cool before sustained matches.")
            }
            moderateThermal -> {
                riskScore += 32
                factors.add("Elevated thermal load (${thermalLabel}${if (batteryTempC > 0f) ", ${String.format(Locale.US, "%.1f", batteryTempC)}°C" else ""}) approaches sustained throttling thresholds.")
                actions.add("Lower graphics/shadow presets or remove thick cases to keep clock speeds steady.")
            }
            lightThermal -> {
                riskScore += 14
                factors.add("Light thermal warmth observed (${thermalLabel}); longer sessions may drift hotter.")
            }
            else -> {
                factors.add("Current thermal state is Normal with steady thermal headroom.")
            }
        }

        // 2. Battery Saver (system throttling conflict even on flagship hardware)
        if (isBatterySaverOn) {
            riskScore += 28
            factors.add("Android Battery Saver is active, capping background & CPU scheduling headroom and increasing frame-time variance risk.")
            actions.add("Disable Battery Saver before launching demanding games.")
        }

        // 3. GPU tier & game workload interaction (RAM alone never compensates for weak/unknown GPU)
        when (gpuTier) {
            GpuPerformanceTier.ENTRY -> {
                riskScore += when (workloadClass) {
                    GameWorkloadClass.HEAVY_3D_OPEN_WORLD -> 34
                    GameWorkloadClass.COMPETITIVE_SHOOTER, GameWorkloadClass.ARCADE_RACING -> 24
                    else -> 18
                }
                factors.add("Entry-tier GPU limits complex shaders and high frame rates regardless of system RAM.")
                limitations.add("High RAM capacity cannot offset Entry-level GPU shader throughput.")
                actions.add("Use Smooth/Low graphics preset and cap target FPS conservatively (30–40 FPS).")
            }
            GpuPerformanceTier.MID_RANGE -> {
                riskScore += when (workloadClass) {
                    GameWorkloadClass.HEAVY_3D_OPEN_WORLD -> 22
                    GameWorkloadClass.COMPETITIVE_SHOOTER -> 12
                    else -> 10
                }
                factors.add("Mid-range GPU favors balanced/low presets over ultra textures on ${workloadClass.displayName} titles.")
            }
            GpuPerformanceTier.HIGH_END, GpuPerformanceTier.FLAGSHIP -> {
                if (workloadClass == GameWorkloadClass.HEAVY_3D_OPEN_WORLD) {
                    riskScore += 12
                    factors.add("${gpuTier.displayName} GPU handles peak loads well, though heavy open-world rendering still generates sustained heat.")
                } else {
                    factors.add("${gpuTier.displayName} GPU provides strong rendering headroom for ${workloadClass.displayName}.")
                }
            }
            GpuPerformanceTier.UNKNOWN -> {
                riskScore += 22
                factors.add("GPU rendering tier is unverified (${gpuIntel?.glRenderer ?: "unknown"}); stability estimate remains conservative.")
                limitations.add("RAM and display Hz alone cannot verify GPU shader performance.")
            }
        }

        // 4. Memory pressure
        if (isLowRamDevice) {
            riskScore += 18
            factors.add("Low-RAM hardware (${String.format(Locale.US, "%.1f", totalRamGb)} GB) increases asset streaming & OS reclaim stutter risk.")
            actions.add("Use No-HUD mode and close background browsers or media apps before launch.")
        } else if (isLowMemoryNow) {
            riskScore += 18
            factors.add("High current memory pressure (${String.format(Locale.US, "%.1f", availRamGb)} GB free) may trigger Android Low Memory Killer background paging.")
            actions.add("Close unused background apps before starting the match.")
        }

        // 5. Historical throttling evidence
        if (recentThrottledCount > 0) {
            riskScore += (recentThrottledCount * 8).coerceAtMost(16)
            factors.add("Recent recorded sessions observed thermal throttling ($recentThrottledCount of last ${sessions.take(5).size}).")
        }

        // Always clarify standard sandbox limitations
        limitations.add("Stability risk estimates frame-pacing pressure from hardware & thermal signals; it is not an FPS meter or FPS prediction.")

        var risk = when {
            riskScore >= 65 -> FrameStabilityRisk.HIGH_RISK
            riskScore >= 42 -> FrameStabilityRisk.ELEVATED_RISK
            riskScore >= 24 -> FrameStabilityRisk.MODERATE_RISK
            else -> FrameStabilityRisk.LOW_RISK
        }

        // Hard conservative guards
        if (!gpuVerified && risk == FrameStabilityRisk.LOW_RISK) {
            risk = FrameStabilityRisk.MODERATE_RISK
        }
        if ((severeThermal || (isBatterySaverOn && moderateThermal)) &&
            (risk == FrameStabilityRisk.LOW_RISK || risk == FrameStabilityRisk.MODERATE_RISK)
        ) {
            risk = FrameStabilityRisk.ELEVATED_RISK
        }
        if ((gpuTier == GpuPerformanceTier.ENTRY || isLowRamDevice) &&
            workloadClass == GameWorkloadClass.HEAVY_3D_OPEN_WORLD &&
            risk == FrameStabilityRisk.LOW_RISK
        ) {
            risk = FrameStabilityRisk.ELEVATED_RISK
        }
        if (isBatterySaverOn && risk == FrameStabilityRisk.LOW_RISK) {
            risk = FrameStabilityRisk.MODERATE_RISK
        }

        if (actions.isEmpty()) {
            actions.add("Conditions look steady — monitor thermal status during extended sessions and avoid charging while playing.")
        }

        val headline = when (risk) {
            FrameStabilityRisk.LOW_RISK -> "Low Frame-Drop Risk"
            FrameStabilityRisk.MODERATE_RISK -> "Moderate Frame-Stability Caution"
            FrameStabilityRisk.ELEVATED_RISK -> "Elevated Stutter / Throttling Risk"
            FrameStabilityRisk.HIGH_RISK -> "High Frame-Drop & Thermal Risk"
            FrameStabilityRisk.INSUFFICIENT_DATA -> "Insufficient Data"
        }

        val explanation = when (risk) {
            FrameStabilityRisk.LOW_RISK ->
                "Current hardware tier, memory headroom, and thermal signals support steady frame pacing without active throttling pressure."
            FrameStabilityRisk.MODERATE_RISK ->
                "One or more constraints (workload intensity, Battery Saver, unverified GPU, or light warmth) may cause occasional frame pacing dips."
            FrameStabilityRisk.ELEVATED_RISK ->
                "Active thermal warmth, system power limits, or GPU/memory constraints make sustained high frame rates unstable over long play."
            FrameStabilityRisk.HIGH_RISK ->
                "Severe thermal throttling or compounding power/memory/GPU bottlenecks create a high likelihood of noticeable frame drops."
            FrameStabilityRisk.INSUFFICIENT_DATA ->
                "Insufficient telemetry to assess frame-stability risk."
        }

        val signalCount = (if (gpuVerified) 1 else 0) +
            (if (totalRamGb > 0f) 1 else 0) +
            (if (isThermalSupported || batteryTempC > 0f) 1 else 0) +
            1 // Battery Saver boolean
        val confidence = when {
            deviceIqReport != null && signalCount >= 4 -> 84
            signalCount >= 3 -> 68
            else -> 48
        }

        return EstimatedStabilityPillar(
            provenance = FpsProvenance.ESTIMATED,
            risk = risk,
            headline = headline,
            explanation = explanation,
            confidencePercent = confidence,
            workloadClass = workloadClass,
            contributingFactors = factors.distinct(),
            deviceLimitations = limitations.distinct(),
            availableEvidence = availableEvidence,
            missingTelemetry = missingTelemetry,
            recommendedActions = actions.distinct()
        )
    }
}
