package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.EstimatedStabilityPillar
import com.example.data.FpsAvailability
import com.example.data.FpsIntelligenceReport
import com.example.data.FpsProvenance
import com.example.data.FrameStabilityRisk
import com.example.data.GameFpsSupportStatus
import com.example.data.ManualFpsValidator
import com.example.data.MeasuredFpsPillar
import com.example.data.SupportedFpsLimitsPillar
import com.example.data.UserReportedFpsPillar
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZeroXFpsIntelligenceCard(
    report: FpsIntelligenceReport,
    modifier: Modifier = Modifier,
    isWideLayout: Boolean = false,
    canEditUserReportedFps: Boolean = false,
    onAddOrEditUserReportedFps: (() -> Unit)? = null,
    onOpenDeviceIq: (() -> Unit)? = null
) {
    GameBoostSurfaceCard(
        modifier = modifier.testTag("fps_intelligence_card"),
        containerColor = SurfaceTitanium,
        borderColor = SurfaceTitaniumBorder,
        hudCornerAccent = ZeroXAccentBright
    ) {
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
                    imageVector = Icons.Default.Speed,
                    contentDescription = null,
                    tint = ZeroXAccentBright,
                    modifier = Modifier.size(19.dp)
                )
                Column {
                    Text(
                        text = stringResource(R.string.fps_intel_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = report.gameTitle?.let { "$it · ${stringResource(R.string.fps_intel_subtitle)}" }
                            ?: stringResource(R.string.fps_intel_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }

            if (onOpenDeviceIq != null) {
                OutlinedButton(
                    onClick = onOpenDeviceIq,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("fps_intel_open_device_iq_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SurfaceTitaniumBorderBright)
                ) {
                    Icon(
                        imageVector = Icons.Default.Memory,
                        contentDescription = null,
                        tint = MetallicSilver,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.device_iq_open_action),
                        color = MetallicSilver,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (isWideLayout) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MeasuredFpsPillarTile(
                        pillar = report.measuredPillar,
                        modifier = Modifier.weight(1f)
                    )
                    UserReportedFpsPillarTile(
                        pillar = report.userReportedPillar,
                        canEdit = canEditUserReportedFps && onAddOrEditUserReportedFps != null,
                        onActionClick = onAddOrEditUserReportedFps,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    EstimatedStabilityPillarTile(
                        pillar = report.stabilityPillar,
                        modifier = Modifier.weight(1f)
                    )
                    SupportedLimitsPillarTile(
                        pillar = report.supportedLimitsPillar,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MeasuredFpsPillarTile(
                    pillar = report.measuredPillar,
                    modifier = Modifier.fillMaxWidth()
                )
                UserReportedFpsPillarTile(
                    pillar = report.userReportedPillar,
                    canEdit = canEditUserReportedFps && onAddOrEditUserReportedFps != null,
                    onActionClick = onAddOrEditUserReportedFps,
                    modifier = Modifier.fillMaxWidth()
                )
                EstimatedStabilityPillarTile(
                    pillar = report.stabilityPillar,
                    modifier = Modifier.fillMaxWidth()
                )
                SupportedLimitsPillarTile(
                    pillar = report.supportedLimitsPillar,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MeasuredFpsPillarTile(
    pillar: MeasuredFpsPillar,
    modifier: Modifier = Modifier
) {
    val isAvailable = pillar.availability == FpsAvailability.AVAILABLE && pillar.externalGameFpsAvg != null
    val badgeColor = provenanceTint(pillar.provenance)

    PillarContainer(
        modifier = modifier.testTag("fps_pillar_measured"),
        borderColor = if (isAvailable) MetallicSilver.copy(alpha = 0.45f) else SurfaceTitaniumBorder
    ) {
        PillarHeaderRow(
            title = stringResource(R.string.fps_pillar_measured_title),
            provenanceLabel = pillar.provenance.label,
            provenanceColor = badgeColor
        )

        if (isAvailable) {
            val avg = pillar.externalGameFpsAvg!!
            Text(
                text = "${ManualFpsValidator.formatFps(avg)} FPS",
                style = TelemetryMonoStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            val details = buildString {
                pillar.externalGameFpsMin?.let {
                    append("Min ${ManualFpsValidator.formatFps(it)} FPS · ")
                }
                pillar.externalFrameTimeMs?.let {
                    append(String.format(Locale.US, "%.1f ms/frame · ", it))
                }
                append("Source: ${pillar.sourceLabel}")
            }
            Text(
                text = details,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            pillar.measurementPeriodLabel?.let { period ->
                Text(
                    text = "Period: $period · ${pillar.measurementConfidence}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
        } else {
            Text(
                text = "Unavailable",
                style = TelemetryMonoStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                color = TextSecondary,
                modifier = Modifier.testTag("fps_pillar_measured_unavailable_value")
            )
            Text(
                text = pillar.unavailableReason,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Text(
                text = "Source: ${pillar.sourceLabel} · Confidence: ${pillar.measurementConfidence}",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }

        if (!pillar.ambiguousLegacyNote.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("fps_pillar_measured_legacy_note"),
                shape = RoundedCornerShape(8.dp),
                color = AmberWarning.copy(alpha = 0.08f),
                border = BorderStroke(0.8.dp, AmberWarning.copy(alpha = 0.38f))
            ) {
                Text(
                    text = pillar.ambiguousLegacyNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberWarning,
                    modifier = Modifier.padding(8.dp)
                )
            }
        }

        pillar.internalBenchmarkFps?.let { canvas ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("fps_pillar_internal_canvas_box"),
                shape = RoundedCornerShape(10.dp),
                color = GlassSteel,
                border = BorderStroke(0.8.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.65f))
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "INTERNAL APP CANVAS RENDER BENCHMARK",
                            style = MaterialTheme.typography.labelSmall,
                            color = MetallicSilver,
                            fontWeight = FontWeight.Bold
                        )
                        StatusPillBadge(
                            text = "APP UI ONLY",
                            color = MetallicSilver,
                            showDot = false
                        )
                    }
                    Text(
                        text = String.format(
                            Locale.US,
                            "~%.1f FPS (%.2f ms/frame)",
                            canvas.canvasFps,
                            canvas.avgFrameTimeMs
                        ),
                        style = TelemetryMonoStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = TextPrimary
                    )
                    Text(
                        text = canvas.scopeDisclaimer,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserReportedFpsPillarTile(
    pillar: UserReportedFpsPillar,
    canEdit: Boolean,
    onActionClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val hasEntries = pillar.hasEntries && pillar.latestEntry != null
    val badgeColor = provenanceTint(pillar.provenance)

    PillarContainer(
        modifier = modifier.testTag("fps_pillar_user_reported"),
        borderColor = if (hasEntries) ZeroXAccentBright.copy(alpha = 0.48f) else SurfaceTitaniumBorder
    ) {
        PillarHeaderRow(
            title = stringResource(R.string.fps_pillar_user_reported_title),
            provenanceLabel = if (hasEntries) pillar.provenance.label else "Not Logged",
            provenanceColor = badgeColor
        )

        if (hasEntries) {
            val latest = pillar.latestEntry!!
            Text(
                text = "${latest.formattedFps} FPS",
                style = TelemetryMonoStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                color = ZeroXAccentSoft,
                modifier = Modifier.testTag("fps_pillar_user_reported_value")
            )
            Text(
                text = "Latest: ${latest.sessionLabel} (${latest.gameTitle}) · ${latest.sourceNote}",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            if (pillar.entriesCount > 1 && pillar.averageReportedFps != null) {
                Text(
                    text = String.format(
                        Locale.US,
                        "%d entries logged · Avg %.1f FPS (Range %.0f–%.0f FPS)",
                        pillar.entriesCount,
                        pillar.averageReportedFps,
                        pillar.minReportedFps ?: latest.fps,
                        pillar.maxReportedFps ?: latest.fps
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MetallicSilver
                )
            }
        } else {
            Text(
                text = "Not Provided",
                style = TelemetryMonoStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                color = TextSecondary
            )
        }

        Text(
            text = pillar.honestNote,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )

        if (canEdit && onActionClick != null) {
            OutlinedButton(
                onClick = onActionClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("fps_pillar_user_fps_action_button"),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.55f))
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    tint = ZeroXAccentSoft,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (hasEntries) "Edit / Remove User-Reported FPS" else "Log User-Reported FPS",
                    color = ZeroXAccentSoft,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EstimatedStabilityPillarTile(
    pillar: EstimatedStabilityPillar,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val riskColor = when (pillar.risk) {
        FrameStabilityRisk.LOW_RISK -> NeonGreen
        FrameStabilityRisk.MODERATE_RISK -> AmberWarning
        FrameStabilityRisk.ELEVATED_RISK -> NeonOrange
        FrameStabilityRisk.HIGH_RISK -> NeonRed
        FrameStabilityRisk.INSUFFICIENT_DATA -> TextMuted
    }

    PillarContainer(
        modifier = modifier.testTag("fps_pillar_stability"),
        borderColor = riskColor.copy(alpha = 0.42f)
    ) {
        PillarHeaderRow(
            title = stringResource(R.string.fps_pillar_stability_title),
            provenanceLabel = pillar.provenance.label,
            provenanceColor = provenanceTint(pillar.provenance)
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null,
                    tint = riskColor,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    text = pillar.risk.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = riskColor,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("fps_pillar_stability_risk_label")
                )
            }
            StatusPillBadge(
                text = "CONF ${pillar.confidencePercent}%",
                color = MetallicSilver,
                showDot = false
            )
        }

        Text(
            text = "${pillar.headline} · ${pillar.workloadClass.displayName}",
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = pillar.explanation,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )

        pillar.contributingFactors.take(2).forEach { factor ->
            Text(
                text = "• $factor",
                style = MaterialTheme.typography.labelSmall,
                color = MetallicSilver
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded }
                .testTag("fps_pillar_stability_toggle_details"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (expanded) "Hide evidence & limits" else "View evidence, missing telemetry & tips",
                style = MaterialTheme.typography.labelSmall,
                color = ZeroXAccentSoft,
                fontWeight = FontWeight.SemiBold
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse stability details" else "Expand stability details",
                tint = ZeroXAccentSoft,
                modifier = Modifier.size(18.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HorizontalDivider(color = SurfaceTitaniumBorder.copy(alpha = 0.7f))
                if (pillar.availableEvidence.isNotEmpty()) {
                    DetailBulletBlock("Available Evidence", pillar.availableEvidence, TextSecondary)
                }
                if (pillar.missingTelemetry.isNotEmpty()) {
                    DetailBulletBlock("Missing Telemetry", pillar.missingTelemetry, AmberWarning)
                }
                if (pillar.deviceLimitations.isNotEmpty()) {
                    DetailBulletBlock("Hardware & Sandbox Limits", pillar.deviceLimitations, TextMuted)
                }
                if (pillar.recommendedActions.isNotEmpty()) {
                    DetailBulletBlock("Recommended Actions", pillar.recommendedActions, NeonGreen)
                }
            }
        }
    }
}

@Composable
private fun SupportedLimitsPillarTile(
    pillar: SupportedFpsLimitsPillar,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    PillarContainer(
        modifier = modifier.testTag("fps_pillar_supported_limits"),
        borderColor = SurfaceTitaniumBorderBright.copy(alpha = 0.65f)
    ) {
        PillarHeaderRow(
            title = stringResource(R.string.fps_pillar_supported_title),
            provenanceLabel = pillar.provenance.label,
            provenanceColor = provenanceTint(pillar.provenance)
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = null,
                tint = MetallicSilver,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = pillar.recommendedTargetSummary,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag("fps_pillar_supported_summary")
            )
        }

        HorizontalDivider(color = SurfaceTitaniumBorder.copy(alpha = 0.7f))

        KeyValueCompactRow(
            label = "Display Max Refresh",
            value = pillar.maxDisplayRefreshHz?.let { "${it.toInt()} Hz (panel ceiling)" } ?: "Unavailable"
        )
        KeyValueCompactRow(
            label = "Game Menu Options",
            value = if (pillar.gameSupportStatus == GameFpsSupportStatus.KNOWN_CATALOGUED &&
                pillar.knownGameFpsOptions.isNotEmpty()
            ) {
                pillar.knownGameFpsOptions.joinToString(" / ") { "$it FPS" }
            } else {
                "Unverified (check game menu)"
            }
        )
        KeyValueCompactRow(
            label = "Device Capability Ceiling",
            value = pillar.deviceSupportedCeilingFps?.let { "Up to $it FPS" } ?: "Unverified GPU"
        )
        KeyValueCompactRow(
            label = "Verified Overlap",
            value = if (pillar.verifiedOverlapFpsOptions.isNotEmpty()) {
                pillar.verifiedOverlapFpsOptions.joinToString(" / ") { "$it FPS" }
            } else {
                "Unverified"
            }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded }
                .testTag("fps_pillar_supported_toggle_details"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (expanded) "Hide display & whitelist notes" else "View display modes & explicit unknowns",
                style = MaterialTheme.typography.labelSmall,
                color = ZeroXAccentSoft,
                fontWeight = FontWeight.SemiBold
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse limits details" else "Expand limits details",
                tint = ZeroXAccentSoft,
                modifier = Modifier.size(18.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = pillar.adaptiveDisplayNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                DetailBulletBlock(
                    heading = "Explicit Limits & Unknowns",
                    bullets = pillar.explicitUnknownsAndLimits,
                    textColor = TextMuted
                )
            }
        }
    }
}

@Composable
private fun PillarContainer(
    modifier: Modifier = Modifier,
    borderColor: Color,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = SurfaceTitaniumElevated,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PillarHeaderRow(
    title: String,
    provenanceLabel: String,
    provenanceColor: Color
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title.uppercase(Locale.US),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
            color = MetallicSilver,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.CenterVertically)
        )
        StatusPillBadge(
            text = provenanceLabel,
            color = provenanceColor,
            showDot = false
        )
    }
}

@Composable
private fun KeyValueCompactRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            modifier = Modifier.weight(0.45f)
        )
        Text(
            text = value,
            style = TelemetryMonoStyle.copy(fontSize = 11.5.sp),
            color = TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.55f)
        )
    }
}

@Composable
private fun DetailBulletBlock(
    heading: String,
    bullets: List<String>,
    textColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = heading.uppercase(Locale.US),
            style = MaterialTheme.typography.labelSmall,
            color = MetallicSilver,
            fontWeight = FontWeight.Bold
        )
        bullets.forEach { item ->
            Text(
                text = "• $item",
                style = MaterialTheme.typography.labelSmall,
                color = textColor
            )
        }
    }
}

private fun provenanceTint(provenance: FpsProvenance): Color = when (provenance) {
    FpsProvenance.MEASURED -> MetallicSilver
    FpsProvenance.USER_REPORTED -> ZeroXAccentSoft
    FpsProvenance.ESTIMATED -> AmberWarning
    FpsProvenance.SUPPORTED_LIMIT -> NeonGreen
    FpsProvenance.UNAVAILABLE -> TextMuted
}
