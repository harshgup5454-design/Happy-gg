package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BenchmarkSessionReport
import com.example.data.DeviceStats
import com.example.data.InsightCompleteness
import com.example.data.InsightDirection
import com.example.data.ManualFpsValidator
import com.example.data.PerformanceInsight
import com.example.data.PerformanceIntelligenceEngine
import com.example.ui.components.GameBoostSurfaceCard
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.GlassSteel
import com.example.ui.theme.MetallicSilver
import com.example.ui.theme.MetallicSilverMuted
import com.example.ui.theme.NeonGreen
import com.example.ui.theme.NeonOrange
import com.example.ui.theme.NeonRed
import com.example.ui.theme.SurfaceTitanium
import com.example.ui.theme.SurfaceTitaniumBorder
import com.example.ui.theme.SurfaceTitaniumBorderBright
import com.example.ui.theme.SurfaceTitaniumElevated
import com.example.ui.theme.TelemetryMonoStyle
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.ZeroXAccentBright
import com.example.ui.theme.ZeroXAccentSoft
import java.util.Locale

enum class DataProvenance(val label: String) {
    MEASURED("Measured"),
    ESTIMATED("Estimated"),
    USER_REPORTED("User-reported"),
    UNAVAILABLE("Unavailable")
}

data class SessionCompatibilityResult(
    val isCompatible: Boolean,
    val reason: String? = null
)

data class CompatibleSessionCandidate(
    val session: BenchmarkSessionReport,
    val compatibility: SessionCompatibilityResult
)

data class ResolvedSessionSelection(
    val primary: BenchmarkSessionReport?,
    val baseline: BenchmarkSessionReport?,
    val candidates: List<CompatibleSessionCandidate>
)

internal fun evaluateSessionCompatibility(
    primary: BenchmarkSessionReport,
    candidate: BenchmarkSessionReport
): SessionCompatibilityResult {
    if (candidate.id == primary.id) {
        return SessionCompatibilityResult(false, "Selected primary session")
    }

    val sameGame = if (primary.packageName.isNotBlank() && candidate.packageName.isNotBlank()) {
        primary.packageName.trim().equals(candidate.packageName.trim(), ignoreCase = true)
    } else {
        primary.gameTitle.trim().equals(candidate.gameTitle.trim(), ignoreCase = true)
    }
    if (!sameGame) {
        return SessionCompatibilityResult(false, "Different game (${candidate.gameTitle})")
    }

    if (primary.durationSeconds <= 0 || candidate.durationSeconds <= 0) {
        return SessionCompatibilityResult(false, "Incomplete duration")
    }

    val primaryHasAnyMetric = hasComparableTelemetry(primary)
    val candidateHasAnyMetric = hasComparableTelemetry(candidate)
    if (!primaryHasAnyMetric || !candidateHasAnyMetric) {
        return SessionCompatibilityResult(false, "Missing comparable metrics")
    }

    return SessionCompatibilityResult(true, null)
}

private fun hasComparableTelemetry(report: BenchmarkSessionReport): Boolean {
    val hasValidBatteryDrain =
        report.startBatteryLevel > 0 &&
            report.endBatteryLevel > 0 &&
            report.startBatteryLevel >= report.endBatteryLevel
    val hasTemp = report.peakTempC > 0f
    val hasNetwork = report.avgPingMs >= 0
    val hasUserFps = (report.userReportedFps ?: 0f) > 0f
    return hasValidBatteryDrain || hasTemp || hasNetwork || hasUserFps
}

internal fun resolveSessionSelection(
    sessions: List<BenchmarkSessionReport>,
    selectedPrimaryId: String?,
    selectedBaselineId: String?
): ResolvedSessionSelection {
    val primary = sessions.firstOrNull { it.id == selectedPrimaryId } ?: sessions.firstOrNull()
    if (primary == null) {
        return ResolvedSessionSelection(primary = null, baseline = null, candidates = emptyList())
    }
    val candidates = sessions.map { candidate ->
        CompatibleSessionCandidate(
            session = candidate,
            compatibility = evaluateSessionCompatibility(primary, candidate)
        )
    }
    val baseline = candidates.firstOrNull {
        it.session.id == selectedBaselineId && it.compatibility.isCompatible
    }?.session ?: candidates.firstOrNull { it.compatibility.isCompatible }?.session

    return ResolvedSessionSelection(
        primary = primary,
        baseline = baseline,
        candidates = candidates
    )
}

internal fun resolveInsightProvenance(insight: PerformanceInsight): DataProvenance {
    if (insight.completeness == InsightCompleteness.INSUFFICIENT_DATA) {
        return DataProvenance.UNAVAILABLE
    }
    return when (insight.metricName) {
        "Battery Consumption" -> DataProvenance.ESTIMATED
        "User-Reported FPS" -> DataProvenance.USER_REPORTED
        else -> DataProvenance.MEASURED
    }
}

internal fun isSessionCharging(report: BenchmarkSessionReport): Boolean =
    report.endBatteryLevel > report.startBatteryLevel

internal fun hasUserReportedFps(report: BenchmarkSessionReport): Boolean =
    report.userReportedFps != null && report.userReportedFps > 0f

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PerformanceIntelligenceDashboardCard(
    sessions: List<BenchmarkSessionReport>,
    primarySession: BenchmarkSessionReport?,
    baselineSession: BenchmarkSessionReport?,
    candidates: List<CompatibleSessionCandidate>,
    deviceStats: DeviceStats,
    modifier: Modifier = Modifier,
    onEditUserReportedFps: ((BenchmarkSessionReport) -> Unit)? = null
) {
    GameBoostSurfaceCard(
        modifier = modifier.testTag("performance_intelligence_dashboard_card"),
        containerColor = SurfaceTitanium,
        borderColor = SurfaceTitaniumBorder,
        hudCornerAccent = ZeroXAccentBright
    ) {
        // Header row
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Analytics,
                    contentDescription = null,
                    tint = ZeroXAccentBright,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = "Performance Intelligence",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            }

            val modeBadgeText: String
            val modeBadgeColor: Color
            when {
                primarySession == null -> {
                    modeBadgeText = "AWAITING DATA"
                    modeBadgeColor = TextSecondary
                }
                baselineSession != null -> {
                    modeBadgeText = "VS BASELINE"
                    modeBadgeColor = ZeroXAccentSoft
                }
                sessions.size <= 1 -> {
                    modeBadgeText = "SINGLE SESSION"
                    modeBadgeColor = MetallicSilver
                }
                else -> {
                    modeBadgeText = "NO COMPATIBLE BASELINE"
                    modeBadgeColor = AmberWarning
                }
            }
            StatusPillBadge(
                text = modeBadgeText,
                color = modeBadgeColor,
                showDot = false
            )
        }

        if (primarySession == null || sessions.isEmpty()) {
            PerformanceIntelligenceEmptyState(deviceStats = deviceStats)
            return@GameBoostSurfaceCard
        }

        val compatibleCount = remember(candidates) {
            candidates.count { it.compatibility.isCompatible }
        }
        val incompatibleCount = remember(candidates) {
            candidates.count { !it.compatibility.isCompatible && it.session.id != primarySession.id }
        }
        val hasChargingSession = isSessionCharging(primarySession) ||
            (baselineSession != null && isSessionCharging(baselineSession))

        // Session context summary strip
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = GlassSteel,
            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.65f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = primarySession.sessionLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = MetallicSilver,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "• ${primarySession.gameTitle}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "• ${formatIntelDuration(primarySession.durationSeconds)}",
                        style = TelemetryMonoStyle.copy(fontSize = 11.5.sp),
                        color = TextSecondary
                    )
                }

                if (baselineSession != null) {
                    Text(
                        text = "Comparing against ${baselineSession.sessionLabel} (${formatIntelDuration(baselineSession.durationSeconds)})",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZeroXAccentSoft
                    )
                } else if (sessions.size > 1 && compatibleCount == 0) {
                    Text(
                        text = "No compatible baseline found for ${primarySession.gameTitle}. $incompatibleCount session(s) excluded (different game or incomplete data).",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberWarning
                    )
                } else {
                    Text(
                        text = "Single-session breakdown. Record another ${primarySession.gameTitle} session to compare before and after.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                if (hasChargingSession) {
                    Text(
                        text = "Charging detected during run — battery discharge comparison is omitted.",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonOrange
                    )
                }

                Text(
                    text = if (deviceStats.isThermalHeadroomSupported) {
                        val pct = (deviceStats.thermalHeadroom * 100).toInt().coerceIn(0, 100)
                        "Thermal margin source: OS Thermal Status + Headroom API ($pct%, 10s cached)"
                    } else {
                        "Thermal margin source: OS Thermal Status (Thermal Headroom API unsupported on device)"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )

                if (onEditUserReportedFps != null) {
                    HorizontalDivider(color = SurfaceTitaniumBorder.copy(alpha = 0.7f))
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dashboard_user_fps_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(
                            modifier = Modifier.align(Alignment.CenterVertically),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = if (hasUserReportedFps(primarySession)) {
                                    "User-Reported FPS: ${ManualFpsValidator.formatFps(primarySession.userReportedFps!!)} FPS"
                                } else {
                                    "User-Reported FPS: Not provided"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (hasUserReportedFps(primarySession)) ZeroXAccentSoft else TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Entered manually from an external overlay (not measured by ZeroX Boost)",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        OutlinedButton(
                            onClick = { onEditUserReportedFps(primarySession) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("dashboard_edit_user_fps_button"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.55f))
                        ) {
                            Text(
                                text = if (hasUserReportedFps(primarySession)) "Edit FPS" else "Add FPS",
                                color = ZeroXAccentSoft,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // Data provenance key
        val showUserFps = hasUserReportedFps(primarySession)
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("intelligence_provenance_legend"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ProvenanceLegendChip(DataProvenance.MEASURED)
            ProvenanceLegendChip(DataProvenance.ESTIMATED)
            if (showUserFps) {
                ProvenanceLegendChip(DataProvenance.USER_REPORTED)
            }
            ProvenanceLegendChip(DataProvenance.UNAVAILABLE)
        }

        val rawInsights = remember(primarySession, baselineSession) {
            PerformanceIntelligenceEngine.analyzeSession(primarySession, baselineSession)
        }
        val visibleInsights = remember(rawInsights, showUserFps) {
            rawInsights.filter { insight ->
                insight.metricName != "User-Reported FPS" || showUserFps
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            visibleInsights.forEach { insight ->
                PerformanceInsightRow(insight = insight)
            }
        }
    }
}

@Composable
private fun PerformanceIntelligenceEmptyState(deviceStats: DeviceStats) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("performance_intelligence_empty_state"),
        shape = RoundedCornerShape(12.dp),
        color = GlassSteel,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MetallicSilverMuted,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Not enough data for insights yet",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = "Run and save a session above to view battery temperature, thermal status, estimated drain, network latency, and optional FPS notes.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            HorizontalDivider(color = SurfaceTitaniumBorder)
            Text(
                text = if (deviceStats.isThermalHeadroomSupported) {
                    "Thermal Headroom API: Supported • OS Thermal Status: ${if (deviceStats.isThermalStatusSupported) "Supported" else "Unsupported"}"
                } else {
                    "Thermal Headroom API: Unsupported • OS Thermal Status: ${if (deviceStats.isThermalStatusSupported) "Supported" else "Unsupported"}"
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PerformanceInsightRow(insight: PerformanceInsight) {
    val provenance = resolveInsightProvenance(insight)
    val directionColor = when (insight.direction) {
        InsightDirection.IMPROVEMENT -> NeonGreen
        InsightDirection.DECLINE -> NeonRed
        InsightDirection.STABLE -> MetallicSilver
        InsightDirection.UNKNOWN -> TextSecondary
    }
    val directionLabel = when (insight.direction) {
        InsightDirection.IMPROVEMENT -> "Improved"
        InsightDirection.DECLINE -> "Declined"
        InsightDirection.STABLE -> "Stable"
        InsightDirection.UNKNOWN -> "Unknown"
    }
    val directionIcon = when (insight.direction) {
        InsightDirection.IMPROVEMENT -> Icons.Default.CheckCircleOutline
        InsightDirection.DECLINE -> Icons.Default.WarningAmber
        InsightDirection.STABLE -> Icons.Default.HorizontalRule
        InsightDirection.UNKNOWN -> Icons.AutoMirrored.Filled.HelpOutline
    }
    val completenessLabel = when (insight.completeness) {
        InsightCompleteness.COMPLETE -> "Complete"
        InsightCompleteness.PARTIAL -> "Partial"
        InsightCompleteness.INSUFFICIENT_DATA -> "Insufficient"
    }
    val completenessColor = when (insight.completeness) {
        InsightCompleteness.COMPLETE -> MetallicSilverMuted
        InsightCompleteness.PARTIAL -> AmberWarning
        InsightCompleteness.INSUFFICIENT_DATA -> TextMuted
    }
    val rowBorderColor = when (insight.direction) {
        InsightDirection.DECLINE -> NeonRed.copy(alpha = 0.35f)
        InsightDirection.IMPROVEMENT -> NeonGreen.copy(alpha = 0.32f)
        else -> SurfaceTitaniumBorder
    }
    val insightTag = "insight_card_${insight.metricName.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_')}"

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(insightTag),
        shape = RoundedCornerShape(12.dp),
        color = SurfaceTitaniumElevated,
        border = BorderStroke(1.dp, rowBorderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = insight.metricName.uppercase(Locale.US),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
                    color = ZeroXAccentSoft,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                InlineTagBadge(
                    text = provenance.label,
                    color = provenanceColor(provenance)
                )
                DirectionTagBadge(
                    text = directionLabel,
                    icon = directionIcon,
                    color = directionColor
                )
                InlineTagBadge(
                    text = completenessLabel,
                    color = completenessColor
                )
            }

            Text(
                text = insight.title,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = insight.explanation,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            HorizontalDivider(color = SurfaceTitaniumBorder.copy(alpha = 0.7f))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Current:",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Text(
                        text = insight.measuredValueSummary,
                        style = TelemetryMonoStyle.copy(fontSize = 11.5.sp),
                        color = directionColor
                    )
                }

                if (!insight.baselineValueSummary.isNullOrBlank()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Baseline:",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        Text(
                            text = insight.baselineValueSummary,
                            style = TelemetryMonoStyle.copy(fontSize = 11.5.sp),
                            color = MetallicSilver
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProvenanceLegendChip(provenance: DataProvenance) {
    val color = provenanceColor(provenance)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .background(color.copy(alpha = 0.09f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(color, RoundedCornerShape(3.dp))
        )
        Text(
            text = provenance.label,
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
}

@Composable
private fun InlineTagBadge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(0.8.dp, color.copy(alpha = 0.35f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DirectionTagBadge(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(0.8.dp, color.copy(alpha = 0.42f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = text,
                tint = color,
                modifier = Modifier.size(11.dp)
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

private fun provenanceColor(provenance: DataProvenance): Color = when (provenance) {
    DataProvenance.MEASURED -> MetallicSilver
    DataProvenance.ESTIMATED -> AmberWarning
    DataProvenance.USER_REPORTED -> ZeroXAccentSoft
    DataProvenance.UNAVAILABLE -> TextMuted
}

private fun formatIntelDuration(totalSeconds: Int): String {
    if (totalSeconds <= 0) return "0s"
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return if (mins >= 60) {
        "${mins / 60}h ${mins % 60}m"
    } else if (mins > 0) {
        "${mins}m ${secs}s"
    } else {
        "${secs}s"
    }
}
