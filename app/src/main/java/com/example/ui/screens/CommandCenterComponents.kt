package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.commandcenter.*
import com.example.data.AppPermissionType
import com.example.ui.components.GameBoostSurfaceCard
import com.example.ui.components.PrimaryGradientButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.components.ZeroXButtonTone
import com.example.ui.components.ZeroXShadedButton
import com.example.ui.components.ZeroXShadedIconButton
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PowerEfficiencyModeCard(
    evaluation: PowerEfficiencyEvaluation?,
    thermalGuardEnabled: Boolean,
    batteryGuardEnabled: Boolean,
    onSelectMode: (ZeroXOperatingMode) -> Unit,
    onToggleThermalGuard: (Boolean) -> Unit,
    onToggleBatteryGuard: (Boolean) -> Unit
) {
    val selected = evaluation?.selectedMode ?: ZeroXOperatingMode.SMART_ADAPTIVE
    val effective = evaluation?.effectiveMode ?: selected

    GameBoostSurfaceCard(
        modifier = Modifier.testTag("command_center_power_card"),
        borderColor = ZeroXAccent.copy(alpha = 0.45f),
        hudCornerAccent = ZeroXAccentBright,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Power & Efficiency Engine",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (selected == effective) {
                        "Active: ${effective.title}"
                    } else {
                        "Selected: ${selected.title} · Effective: ${effective.title}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MetallicSilverMuted
                )
            }
            StatusPillBadge(
                text = "${(evaluation?.recommendedPollingIntervalMs ?: 20_000L) / 1000}s POLL",
                color = if (evaluation?.lowEndPolicyActive == true || evaluation?.batteryBackoffActive == true) {
                    NeonGreen
                } else {
                    ZeroXAccentBright
                },
                showDot = true
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ZeroXOperatingMode.entries.chunked(2).forEach { rowModes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowModes.forEach { mode ->
                        val isSelected = selected == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) ZeroXLaunchBevel else ZeroXKeycapBevel)
                                .padding(bottom = 2.5.dp)
                        ) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectMode(mode) }
                                    .testTag("mode_chip_${mode.name.lowercase(Locale.US)}"),
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) ZeroXAccent.copy(alpha = 0.24f) else ZeroXKeycapMid,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) ZeroXAccentBright else SurfaceTitaniumBorderBright.copy(alpha = 0.7f)
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = mode.title,
                                        color = if (isSelected) Color.White else TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = mode.shortCode,
                                        color = if (isSelected) ZeroXAccentSoft else MetallicSilverMuted,
                                        fontSize = 9.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = effective.purpose,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            lineHeight = 16.sp
        )

        if (evaluation != null && evaluation.activePolicies.isNotEmpty()) {
            Text(
                text = "Active Policies: ${evaluation.activePolicies.joinToString(" · ")}",
                style = MaterialTheme.typography.labelSmall,
                color = NeonGreen
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GuardToggleChip(
                label = "Thermal Guard",
                checked = thermalGuardEnabled,
                modifier = Modifier
                    .weight(1f)
                    .testTag("command_center_thermal_guard_toggle"),
                onToggle = { onToggleThermalGuard(!thermalGuardEnabled) }
            )
            GuardToggleChip(
                label = "Battery Guard",
                checked = batteryGuardEnabled,
                modifier = Modifier
                    .weight(1f)
                    .testTag("command_center_battery_guard_toggle"),
                onToggle = { onToggleBatteryGuard(!batteryGuardEnabled) }
            )
        }
    }
}

@Composable
private fun GuardToggleChip(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (checked) ZeroXEmeraldBtnBevel else ZeroXKeycapBevel)
            .padding(bottom = 2.dp)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(11.dp))
                .clickable(onClick = onToggle),
            shape = RoundedCornerShape(11.dp),
            color = if (checked) NeonGreen.copy(alpha = 0.16f) else ZeroXKeycapMid,
            border = BorderStroke(1.dp, if (checked) NeonGreen.copy(alpha = 0.65f) else SurfaceTitaniumBorderBright.copy(alpha = 0.6f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    color = if (checked) Color.White else MetallicSilverMuted,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (checked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = "$label ${if (checked) "enabled" else "disabled"}",
                    tint = if (checked) NeonGreen else MetallicSilverMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun ExecutionPlanPreviewCard(
    plan: CommandExecutionPlan,
    isBusy: Boolean,
    onExecuteClick: () -> Unit,
    onCancelClick: () -> Unit,
    onSaveConfigClick: () -> Unit,
    onOpenPermissionSettings: (AppPermissionType) -> Unit
) {
    GameBoostSurfaceCard(
        modifier = Modifier.testTag("command_center_plan_card"),
        borderColor = ZeroXAccentBright.copy(alpha = 0.65f),
        hudCornerAccent = ZeroXAccentBright,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Optimization & Execution Plan",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${plan.targetGameDisplayName} · ${plan.effectiveMode.title}",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZeroXAccentSoft
                )
            }
            StatusPillBadge(
                text = plan.state.label.uppercase(Locale.US),
                color = when (plan.state) {
                    CommandExecutionState.UNSUPPORTED -> NeonRed
                    CommandExecutionState.WAITING_FOR_PERMISSION -> NeonOrange
                    else -> NeonGreen
                },
                showDot = true
            )
        }

        // Hardware & FPS summary
        plan.deviceIqReport?.let { iq ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = GlassSteel,
                border = BorderStroke(1.dp, SurfaceTitaniumBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "Hardware & Telemetry Snapshot",
                        color = MetallicSilver,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${iq.tier.displayName} · ${String.format(Locale.US, "%.1f", iq.ram.availableRamGb)}/${String.format(Locale.US, "%.1f", iq.ram.totalRamGb)} GB RAM free · ${plan.thermalSnapshot?.thermalStatusLabel ?: "Normal Thermal"}",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                    plan.fpsReport?.let { fps ->
                        Text(
                            text = "FPS Intel: ${fps.measuredPillar.provenance.label} · Stability ${fps.stabilityPillar.risk.label}" +
                                (fps.supportedLimitsPillar.recommendedTargetFps?.let { " · Target ~$it FPS" } ?: ""),
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        if (plan.warnings.isNotEmpty()) {
            plan.warnings.forEach { warning ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = NeonOrange.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = warning,
                        color = AmberWarning,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        // Missing Permissions section with explicit explanation & Settings action
        val missingPerms = plan.requiredPermissions.filter { !it.isGranted }
        if (missingPerms.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Permissions Needed For Full Automation",
                    color = NeonOrange,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
                missingPerms.forEach { perm ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = GlassSteel,
                        border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.50f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(perm.title, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text(perm.explanation, color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp)
                            }
                            ZeroXShadedButton(
                                text = "Grant",
                                onClick = { onOpenPermissionSettings(perm.type) },
                                tone = ZeroXButtonTone.CRIMSON_EMBER,
                                fontSize = 11.5.sp,
                                cornerRadius = 10.dp,
                                bevelDepth = 2.dp,
                                horizontalPadding = 12.dp,
                                fullWidth = false
                            )
                        }
                    }
                }
            }
        }

        // Proposed actions categorized clearly
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Planned Actions (${plan.proposedActions.size})",
                color = MetallicSilver,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold
            )
            plan.proposedActions.forEach { action ->
                val accent = when (action.supportLevel) {
                    ActionSupportLevel.SUPPORTED_AUTOMATIC -> NeonGreen
                    ActionSupportLevel.PERMISSION_DEPENDENT -> NeonOrange
                    ActionSupportLevel.MANUAL_ONLY -> ZeroXAccentSoft
                    ActionSupportLevel.UNSUPPORTED -> NeonRed
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = GlassSteel,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.40f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = action.title,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPillBadge(text = action.supportLevel.badgeLabel, color = accent, showDot = false)
                        }
                        Text(
                            text = action.description,
                            color = TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        if (action.isReversible) {
                            Text(
                                text = "Reversible via SessionRestorationCoordinator",
                                color = NeonCyan,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }
        }

        // Consent & Action Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PrimaryGradientButton(
                text = if (isBusy) "Running command…" else "Approve & Execute",
                icon = Icons.Default.PlayArrow,
                enabled = !isBusy && plan.state != CommandExecutionState.UNSUPPORTED,
                onClick = onExecuteClick,
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("command_center_execute_button")
            )
            ZeroXShadedIconButton(
                icon = Icons.Default.BookmarkAdd,
                contentDescription = "Save configuration",
                onClick = { if (!isBusy) onSaveConfigClick() },
                tint = if (isBusy) TextMuted else NeonCyan,
                size = 48.dp,
                modifier = Modifier.testTag("command_center_save_config_button")
            )
            ZeroXShadedButton(
                text = "Cancel",
                onClick = onCancelClick,
                tone = ZeroXButtonTone.STEEL_DARK,
                contentColor = ErrorRedBright,
                fontSize = 12.sp,
                cornerRadius = 12.dp,
                bevelDepth = 3.dp,
                horizontalPadding = 14.dp,
                fullWidth = false,
                modifier = Modifier.testTag("command_center_cancel_button")
            )
        }
    }
}

@Composable
fun ExecutionReportCard(
    report: CommandExecutionReport,
    isBusy: Boolean,
    onRestoreSessionClick: () -> Unit,
    onNavigateRoute: (String) -> Unit
) {
    val stateColor = when (report.executionState) {
        CommandExecutionState.COMPLETED -> NeonGreen
        CommandExecutionState.PARTIALLY_COMPLETED -> AmberWarning
        CommandExecutionState.UNSUPPORTED, CommandExecutionState.FAILED -> NeonRed
        CommandExecutionState.CANCELLED -> MetallicSilverMuted
        else -> ZeroXAccentBright
    }

    GameBoostSurfaceCard(
        modifier = Modifier.testTag("command_center_report_card"),
        borderColor = stateColor.copy(alpha = 0.65f),
        hudCornerAccent = stateColor,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Verification & Execution Report",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${report.targetGameTitle} · ${report.inputLanguage.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MetallicSilverMuted
                )
            }
            StatusPillBadge(text = report.executionState.label.uppercase(Locale.US), color = stateColor, showDot = true)
        }

        Text(
            text = report.verificationSummary,
            style = MaterialTheme.typography.bodySmall,
            color = TextPrimary,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = report.restorationStatus,
            style = MaterialTheme.typography.labelSmall,
            color = NeonCyan
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            report.proposedActions.forEach { action ->
                val vColor = when (action.verificationState) {
                    ActionVerificationState.VERIFIED -> NeonGreen
                    ActionVerificationState.PARTIAL, ActionVerificationState.SKIPPED -> AmberWarning
                    ActionVerificationState.MANUAL_REQUIRED -> ZeroXAccentSoft
                    ActionVerificationState.FAILED, ActionVerificationState.UNSUPPORTED -> NeonRed
                    else -> MetallicSilverMuted
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(GlassSteel)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(action.title, color = TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = action.verificationDetail.ifBlank { action.description },
                            color = TextSecondary,
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp
                        )
                    }
                    StatusPillBadge(text = action.verificationState.label, color = vColor, showDot = false)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ZeroXShadedButton(
                text = "Restore Session Settings",
                icon = Icons.Default.Restore,
                onClick = onRestoreSessionClick,
                enabled = !isBusy,
                tone = ZeroXButtonTone.CYAN_PULSE,
                fontSize = 11.5.sp,
                cornerRadius = 11.dp,
                bevelDepth = 2.5.dp,
                horizontalPadding = 10.dp,
                modifier = Modifier
                    .weight(1f)
                    .testTag("command_center_restore_button")
            )
            if (!report.recommendedNavigationTarget.isNullOrBlank()) {
                val targetLabel = when (report.recommendedNavigationTarget) {
                    "phone_cleanup" -> "Open Cleanup"
                    "reports" -> "Open Reports"
                    "device_iq" -> "Open Device IQ"
                    else -> "Open Screen"
                }
                ZeroXShadedButton(
                    text = targetLabel,
                    onClick = { onNavigateRoute(report.recommendedNavigationTarget) },
                    tone = ZeroXButtonTone.CRIMSON_EMBER,
                    fontSize = 11.5.sp,
                    cornerRadius = 11.dp,
                    bevelDepth = 2.5.dp,
                    horizontalPadding = 12.dp,
                    fullWidth = false,
                    modifier = Modifier.testTag("command_center_nav_suggestion_button")
                )
            }
        }
    }
}

@Composable
fun CommandHistoryAndConfigsCard(
    savedConfigs: List<SavedGamingConfig>,
    history: List<CommandHistoryEntry>,
    onLoadConfig: (SavedGamingConfig) -> Unit,
    onDeleteConfig: (String) -> Unit,
    onRerunCommand: (String) -> Unit,
    onClearHistory: () -> Unit
) {
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    GameBoostSurfaceCard(
        modifier = Modifier.testTag("command_center_history_card"),
        borderColor = SurfaceTitaniumBorder,
        contentPadding = PaddingValues(14.dp)
    ) {
        Text(
            text = "Saved Gaming Configurations (${savedConfigs.size})",
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
            fontWeight = FontWeight.Bold
        )
        if (savedConfigs.isEmpty()) {
            Text(
                text = "Save a prepared command plan to validate and reuse it later.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                savedConfigs.forEach { cfg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(GlassSteel)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(cfg.name, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "${cfg.targetGameTitle} · ${cfg.operatingMode.title}",
                                color = TextSecondary,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        ZeroXShadedButton(
                            text = "Load",
                            onClick = { onLoadConfig(cfg) },
                            tone = ZeroXButtonTone.EMERALD_READY,
                            fontSize = 11.5.sp,
                            cornerRadius = 10.dp,
                            bevelDepth = 2.dp,
                            horizontalPadding = 12.dp,
                            fullWidth = false,
                            modifier = Modifier.testTag("load_saved_config_${cfg.id}")
                        )
                        ZeroXShadedIconButton(
                            icon = Icons.Default.DeleteOutline,
                            contentDescription = "Delete configuration",
                            onClick = { onDeleteConfig(cfg.id) },
                            tint = MetallicSilverMuted,
                            size = 48.dp
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = SurfaceTitaniumBorder, modifier = Modifier.padding(vertical = 4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Command History (${history.size})",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
            if (history.isNotEmpty()) {
                TextButton(
                    onClick = onClearHistory,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("command_center_clear_history_button")
                ) {
                    Text("Clear History", color = ErrorRedBright, fontSize = 11.5.sp)
                }
            }
        }

        if (history.isEmpty()) {
            Text(
                text = "No commands executed yet.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                history.take(10).forEach { entry ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onRerunCommand(entry.rawCommand) },
                        shape = RoundedCornerShape(10.dp),
                        color = GlassSteel,
                        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = entry.rawCommand.replace('\n', ' '),
                                    color = TextPrimary,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${entry.language.label} · ${entry.executionState.label} · ${timeFormat.format(Date(entry.timestampMs))}",
                                    color = TextMuted,
                                    fontSize = 10.sp
                                )
                            }
                            Icon(Icons.Default.Replay, contentDescription = "Load command into editor", tint = MetallicSilverMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}
