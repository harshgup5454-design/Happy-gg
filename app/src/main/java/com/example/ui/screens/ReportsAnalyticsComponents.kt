package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BenchmarkSessionReport
import com.example.data.SessionAggregateSummary
import com.example.ui.components.GameBoostSurfaceCard
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.*
import java.util.Locale

@Composable
fun SessionAnalyticsOverviewCard(
    summary: SessionAggregateSummary
) {
    GameBoostSurfaceCard(
        modifier = Modifier.testTag("reports_analytics_overview_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Insights,
                    contentDescription = null,
                    tint = ZeroXAccentBright,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Analytics",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            StatusPillBadge(text = "SUMMARY", color = ZeroXAccentSoft, showDot = false)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnalyticsMetricBox(
                modifier = Modifier.weight(1f),
                label = "Last 24h",
                value = "${summary.dailySessionCount} runs",
                subvalue = formatDurationShort(summary.dailyTotalDurationSec),
                accentColor = TextPrimary
            )
            AnalyticsMetricBox(
                modifier = Modifier.weight(1f),
                label = "Last 7 Days",
                value = "${summary.weeklySessionCount} runs",
                subvalue = formatDurationShort(summary.weeklyTotalDurationSec),
                accentColor = MetallicSilver
            )
            AnalyticsMetricBox(
                modifier = Modifier.weight(1f),
                label = "Avg Length",
                value = formatDurationShort(summary.averageDurationSec),
                subvalue = "Per run",
                accentColor = NeonGreen
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnalyticsMetricBox(
                modifier = Modifier.weight(1f),
                label = "Avg Est. Battery Drain",
                value = summary.averageEstimatedDrainPercent?.let {
                    String.format(Locale.US, "%.1f%%", it)
                } ?: if (summary.weeklySessionCount == 0 && summary.dailySessionCount == 0) "N/A" else "N/A (Charged)",
                subvalue = if (summary.weeklySessionCount == 0 && summary.dailySessionCount == 0) "No sessions yet" else "Discharging runs",
                accentColor = NeonOrange
            )
            AnalyticsMetricBox(
                modifier = Modifier.weight(1f),
                label = "Avg Peak Temp",
                value = summary.averagePeakTempC?.let {
                    String.format(Locale.US, "%.1f°C", it)
                } ?: "N/A",
                subvalue = "Battery sensor",
                accentColor = if ((summary.averagePeakTempC ?: 0f) >= 40f) NeonRed else NeonGreen
            )
        }
    }
}

@Composable
private fun AnalyticsMetricBox(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    subvalue: String,
    accentColor: Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = GlassSteel,
        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.72f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(accentColor.copy(alpha = 0.8f))
            )
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = label.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, letterSpacing = 0.5.sp),
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = value,
                    style = TelemetryMonoStyle.copy(fontSize = 15.sp),
                    color = accentColor,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subvalue,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun SessionComparisonAndChartCard(
    sessions: List<BenchmarkSessionReport>,
    maxSessionsCount: Int = 10,
    selectedPrimaryId: String? = null,
    selectedBaselineId: String? = null,
    onSelectPrimaryId: ((String) -> Unit)? = null,
    onSelectBaselineId: ((String) -> Unit)? = null
) {
    val limitedSessions = remember(sessions, maxSessionsCount) {
        sessions.take(maxSessionsCount)
    }
    if (limitedSessions.isEmpty()) return

    var localPrimaryId by remember(limitedSessions) { mutableStateOf(limitedSessions.first().id) }
    var localBaselineId by remember(limitedSessions) { mutableStateOf<String?>(null) }

    val effectivePrimaryId = selectedPrimaryId ?: localPrimaryId
    val effectiveBaselineId = selectedBaselineId ?: localBaselineId

    val selection = remember(limitedSessions, effectivePrimaryId, effectiveBaselineId) {
        resolveSessionSelection(limitedSessions, effectivePrimaryId, effectiveBaselineId)
    }
    val safePrimary = selection.primary ?: return
    val safeCompare = selection.baseline
    val compatibleCandidates = remember(selection.candidates) {
        selection.candidates.filter { it.compatibility.isCompatible }
    }
    val incompatibleCandidates = remember(selection.candidates, safePrimary) {
        selection.candidates.filter { !it.compatibility.isCompatible && it.session.id != safePrimary.id }
    }

    GameBoostSurfaceCard(
        modifier = Modifier.testTag("reports_comparison_chart_card")
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ShowChart,
                contentDescription = null,
                tint = ZeroXAccentBright,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Temp Curve & Compare",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold
            )
        }

        // Session A selector
        Text(
            text = "Primary Session",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            fontWeight = FontWeight.Medium
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            limitedSessions.forEach { session ->
                FilterChip(
                    selected = session.id == safePrimary.id,
                    onClick = {
                        localPrimaryId = session.id
                        onSelectPrimaryId?.invoke(session.id)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("primary_session_chip_${session.id}"),
                    label = {
                        Text(
                            text = session.sessionLabel.take(22),
                            fontSize = 11.5.sp,
                            maxLines = 1
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ZeroXAccent.copy(alpha = 0.22f),
                        selectedLabelColor = ZeroXAccentSoft
                    )
                )
            }
        }

        // Temperature Curve Canvas
        val snapshots = safePrimary.snapshots
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = SurfaceTitaniumElevated,
            border = BorderStroke(1.dp, SurfaceTitaniumBorder)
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
                    Text(
                        text = "${safePrimary.gameTitle} • Temp Telemetry",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    val hasPrimaryTemp = safePrimary.startTempC > 0f && safePrimary.peakTempC > 0f
                    Text(
                        text = if (hasPrimaryTemp) "${safePrimary.startTempC}°C → ${safePrimary.peakTempC}°C" else "N/A",
                        style = TelemetryMonoStyle.copy(fontSize = 11.5.sp),
                        color = if (!hasPrimaryTemp) TextSecondary else if (safePrimary.peakTempC >= 40f) NeonOrange else NeonGreen,
                        fontWeight = FontWeight.Bold
                    )
                }

                val validTempSnapshots = remember(snapshots) {
                    snapshots.filter { it.batteryTempC > 0f }
                }
                if (validTempSnapshots.size >= 2) {
                    val minT = (validTempSnapshots.minOf { it.batteryTempC } - 1f).coerceAtLeast(20f)
                    val maxT = (validTempSnapshots.maxOf { it.batteryTempC } + 1f).coerceAtLeast(minT + 4f)
                    val gridColor = SurfaceTitaniumBorder
                    val lineColor = ZeroXAccentBright
                    val warnColor = NeonRed

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                    ) {
                        val w = size.width
                        val h = size.height
                        for (i in 0..2) {
                            val y = h * (i / 2f)
                            drawLine(
                                color = gridColor,
                                start = Offset(0f, y),
                                end = Offset(w, y),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        val linePath = Path()
                        val fillPath = Path()
                        val points = validTempSnapshots.mapIndexed { index, snap ->
                            val x = (index.toFloat() / (validTempSnapshots.size - 1).coerceAtLeast(1)) * w
                            val norm = ((snap.batteryTempC - minT) / (maxT - minT)).coerceIn(0f, 1f)
                            val y = h - (norm * (h - 16f)) - 8f
                            Offset(x, y) to snap
                        }

                        points.forEachIndexed { idx, (pt, _) ->
                            if (idx == 0) {
                                linePath.moveTo(pt.x, pt.y)
                                fillPath.moveTo(pt.x, h)
                                fillPath.lineTo(pt.x, pt.y)
                            } else {
                                linePath.lineTo(pt.x, pt.y)
                                fillPath.lineTo(pt.x, pt.y)
                            }
                        }
                        if (points.isNotEmpty()) {
                            fillPath.lineTo(points.last().first.x, h)
                            fillPath.close()
                        }

                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(lineColor.copy(alpha = 0.25f), Color.Transparent),
                                startY = 0f,
                                endY = h
                            )
                        )
                        drawPath(
                            path = linePath,
                            color = lineColor,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                        )

                        points.forEach { (pt, snap) ->
                            val dotColor = if (snap.batteryTempC >= 41f) warnColor else lineColor
                            drawCircle(color = dotColor, radius = 3.5.dp.toPx(), center = pt)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "0s (${validTempSnapshots.first().batteryTempC}°C)",
                            style = TelemetryMonoStyle.copy(fontSize = 10.sp),
                            color = TextMuted
                        )
                        Text(
                            text = "${validTempSnapshots.size} samples",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        Text(
                            text = "${validTempSnapshots.last().elapsedSeconds}s (${validTempSnapshots.last().batteryTempC}°C)",
                            style = TelemetryMonoStyle.copy(fontSize = 10.sp),
                            color = TextMuted
                        )
                    }
                } else {
                    Text(
                        text = "Start a live benchmark to record a temp curve.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // Compatible 2-Session Comparison Section
        HorizontalDivider(color = SurfaceTitaniumBorder)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.CompareArrows,
                    contentDescription = null,
                    tint = MetallicSilver,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Compare Compatible Baseline",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            StatusPillBadge(
                text = if (compatibleCandidates.isNotEmpty()) "${compatibleCandidates.size} READY" else "UNAVAILABLE",
                color = if (compatibleCandidates.isNotEmpty()) MetallicSilver else AmberWarning,
                showDot = false
            )
        }

        if (compatibleCandidates.isEmpty() || safeCompare == null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("comparison_empty_state"),
                shape = RoundedCornerShape(12.dp),
                color = GlassSteel,
                border = BorderStroke(1.dp, SurfaceTitaniumBorder)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (limitedSessions.size < 2) {
                            "Record at least 2 sessions for ${safePrimary.gameTitle} to compare before/after telemetry."
                        } else {
                            "No compatible baseline session exists for ${safePrimary.sessionLabel} (${safePrimary.gameTitle})."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                    if (incompatibleCandidates.isNotEmpty()) {
                        Text(
                            text = "${incompatibleCandidates.size} session(s) excluded: ${
                                incompatibleCandidates.joinToString("; ") {
                                    "${it.session.sessionLabel} (${it.compatibility.reason})"
                                }
                            }",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            modifier = Modifier.testTag("incompatible_sessions_notice")
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                compatibleCandidates.forEach { candidate ->
                    val session = candidate.session
                    FilterChip(
                        selected = session.id == safeCompare.id,
                        onClick = {
                            localBaselineId = session.id
                            onSelectBaselineId?.invoke(session.id)
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("compare_session_chip_${session.id}"),
                        label = {
                            val labelSuffix = if (isSessionCharging(session)) " (Charging)" else ""
                            Text(
                                text = "${session.sessionLabel.take(18)}$labelSuffix",
                                fontSize = 11.5.sp,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MetallicSilver.copy(alpha = 0.20f),
                            selectedLabelColor = TextPrimary
                        )
                    )
                }
            }

            if (incompatibleCandidates.isNotEmpty()) {
                Text(
                    text = "${incompatibleCandidates.size} incompatible session(s) excluded (${
                        incompatibleCandidates.joinToString(", ") {
                            "${it.session.sessionLabel}: ${it.compatibility.reason}"
                        }
                    })",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("incompatible_sessions_notice")
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SurfaceTitaniumElevated,
                border = BorderStroke(1.dp, SurfaceTitaniumBorder)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ComparisonHeaderRow(
                        leftTitle = safePrimary.sessionLabel.take(16),
                        rightTitle = safeCompare.sessionLabel.take(16)
                    )
                    HorizontalDivider(color = SurfaceTitaniumBorder)
                    ComparisonMetricRow(
                        metric = "Duration",
                        leftVal = formatDurationShort(safePrimary.durationSeconds),
                        rightVal = formatDurationShort(safeCompare.durationSeconds)
                    )
                    ComparisonMetricRow(
                        metric = "Peak Temp",
                        leftVal = if (safePrimary.peakTempC > 0f) "${safePrimary.peakTempC}°C" else "N/A",
                        rightVal = if (safeCompare.peakTempC > 0f) "${safeCompare.peakTempC}°C" else "N/A"
                    )
                    ComparisonMetricRow(
                        metric = "Temp Rise",
                        leftVal = if (safePrimary.startTempC > 0f && safePrimary.peakTempC > 0f) formatTempDelta(safePrimary.peakTempC - safePrimary.startTempC) else "N/A",
                        rightVal = if (safeCompare.startTempC > 0f && safeCompare.peakTempC > 0f) formatTempDelta(safeCompare.peakTempC - safeCompare.startTempC) else "N/A"
                    )
                    ComparisonMetricRow(
                        metric = "Est. Bat. Drain",
                        leftVal = formatBatteryDrainDisplay(safePrimary),
                        rightVal = formatBatteryDrainDisplay(safeCompare)
                    )
                    ComparisonMetricRow(
                        metric = "OS Thermal",
                        leftVal = safePrimary.peakThermalStatus,
                        rightVal = safeCompare.peakThermalStatus
                    )
                    ComparisonMetricRow(
                        metric = "Min Free RAM",
                        leftVal = if (safePrimary.minAvailRamGb > 0f) "${safePrimary.minAvailRamGb} GB" else "N/A",
                        rightVal = if (safeCompare.minAvailRamGb > 0f) "${safeCompare.minAvailRamGb} GB" else "N/A"
                    )
                    ComparisonMetricRow(
                        metric = "Ping / Jitter",
                        leftVal = if (safePrimary.avgPingMs >= 0) "${safePrimary.avgPingMs}ms / ${safePrimary.avgJitterMs.coerceAtLeast(0)}ms" else "Offline",
                        rightVal = if (safeCompare.avgPingMs >= 0) "${safeCompare.avgPingMs}ms / ${safeCompare.avgJitterMs.coerceAtLeast(0)}ms" else "Offline"
                    )
                    if (hasUserReportedFps(safePrimary) || hasUserReportedFps(safeCompare)) {
                        ComparisonMetricRow(
                            metric = "User FPS",
                            leftVal = if (hasUserReportedFps(safePrimary)) String.format(Locale.US, "%.1f", safePrimary.userReportedFps) else "N/A",
                            rightVal = if (hasUserReportedFps(safeCompare)) String.format(Locale.US, "%.1f", safeCompare.userReportedFps) else "N/A"
                        )
                    }
                }
            }
        }
    }
}

private fun formatBatteryDrainDisplay(report: BenchmarkSessionReport): String {
    if (report.startBatteryLevel <= 0 || report.endBatteryLevel <= 0) return "N/A"
    if (report.endBatteryLevel > report.startBatteryLevel) {
        return "Charging (+${report.endBatteryLevel - report.startBatteryLevel}%)"
    }
    val drain = report.startBatteryLevel - report.endBatteryLevel
    return if (drain == 0) "0%" else "-$drain%"
}

@Composable
private fun ComparisonHeaderRow(leftTitle: String, rightTitle: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text("Metric", style = MaterialTheme.typography.labelSmall, color = TextMuted, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(leftTitle, style = MaterialTheme.typography.labelSmall, color = TextPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(rightTitle, style = MaterialTheme.typography.labelSmall, color = ZeroXAccentSoft, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ComparisonMetricRow(metric: String, leftVal: String, rightVal: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(metric, style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.weight(1f))
        Text(leftVal, style = TelemetryMonoStyle.copy(fontSize = 11.sp), color = TextPrimary, modifier = Modifier.weight(1f))
        Text(rightVal, style = TelemetryMonoStyle.copy(fontSize = 11.sp), color = TextPrimary, modifier = Modifier.weight(1f))
    }
}

private fun formatDurationShort(totalSeconds: Int): String {
    if (totalSeconds <= 0) return "0m"
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return if (mins >= 60) {
        val hrs = mins / 60
        val remMins = mins % 60
        "${hrs}h ${remMins}m"
    } else if (mins > 0) {
        "${mins}m ${secs}s"
    } else {
        "${secs}s"
    }
}

private fun formatTempDelta(delta: Float): String {
    val sign = if (delta >= 0f) "+" else ""
    return "$sign${String.format(Locale.US, "%.1f", delta)}°C"
}
