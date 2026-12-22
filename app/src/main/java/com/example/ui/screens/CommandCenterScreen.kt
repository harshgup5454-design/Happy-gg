package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.commandcenter.*
import com.example.data.AppPermissionType
import com.example.ui.components.GameBoostAppBackground
import com.example.ui.components.GameBoostScreenHeader
import com.example.ui.components.GameBoostSurfaceCard
import com.example.ui.components.PrimaryGradientButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.components.ZeroXArtworkRegistry
import com.example.ui.components.ZeroXButtonTone
import com.example.ui.components.ZeroXLayeredMascotPanel
import com.example.ui.components.ZeroXMascotPlacement
import com.example.ui.components.ZeroXShadedButton
import com.example.ui.components.ZeroXShadedIconButton
import com.example.ui.components.rememberReducedMotionEnabled
import com.example.ui.theme.*
import java.util.Locale

@Composable
fun CommandCenterScreen(
    uiState: CommandCenterUiState,
    onBackClick: () -> Unit,
    onInputChanged: (String) -> Unit,
    onAnalyzeCommand: (String?) -> Unit,
    onExecutePlan: () -> Unit,
    onCancelPlan: () -> Unit,
    onRestoreSessionSettings: () -> Unit,
    onSelectOperatingMode: (ZeroXOperatingMode) -> Unit,
    onToggleThermalGuard: (Boolean) -> Unit,
    onToggleBatteryGuard: (Boolean) -> Unit,
    onSaveConfig: () -> Unit,
    onLoadConfig: (SavedGamingConfig) -> Unit,
    onDeleteConfig: (String) -> Unit,
    onClearHistory: () -> Unit,
    onDismissBanner: () -> Unit,
    onOpenPermissionSettings: (AppPermissionType) -> Unit,
    onNavigateRoute: (String) -> Unit,
    onToggleVoiceFeedback: (Boolean) -> Unit = {}
) {
    val thermalGuardEnabled = uiState.powerEfficiency?.thermalGuardEnabled ?: true
    val batteryGuardEnabled = uiState.powerEfficiency?.batteryGuardEnabled ?: true
    val haptic = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotionEnabled()
    val listState = rememberLazyListState()
    val showBannerSlot = uiState.isBusy || !uiState.statusBanner.isNullOrBlank()
    val bannerOffset = if (showBannerSlot) 1 else 0

    LaunchedEffect(uiState.activePlan?.commandId) {
        if (uiState.activePlan != null) {
            listState.animateScrollToItem(index = 3 + bannerOffset)
        }
    }
    LaunchedEffect(uiState.lastReport?.commandId, uiState.activePlan?.commandId) {
        if (uiState.lastReport != null && uiState.activePlan == null) {
            listState.animateScrollToItem(index = 3 + bannerOffset)
        }
    }

    GameBoostAppBackground {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("command_center_lazy_column"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                GameBoostScreenHeader(
                    title = "Command Center",
                    subtitle = "Plain English, Python, or Java commands",
                    onBackClick = onBackClick,
                    backButtonTestTag = "command_center_back_button",
                    trailingContent = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ZeroXShadedIconButton(
                                icon = if (uiState.voiceFeedbackEnabled) {
                                    Icons.AutoMirrored.Filled.VolumeUp
                                } else {
                                    Icons.AutoMirrored.Filled.VolumeOff
                                },
                                contentDescription = if (uiState.voiceFeedbackEnabled) {
                                    "Mute voice command feedback"
                                } else {
                                    "Enable voice command feedback"
                                },
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleVoiceFeedback(!uiState.voiceFeedbackEnabled)
                                },
                                isActive = uiState.voiceFeedbackEnabled,
                                activeAccent = NeonCyan,
                                tint = TextMuted,
                                size = 48.dp,
                                iconSize = 19.dp,
                                modifier = Modifier.testTag("command_center_voice_toggle")
                            )
                            StatusPillBadge(
                                text = uiState.powerEfficiency?.effectiveMode?.shortCode ?: "ADAPTIVE",
                                color = ZeroXVioletBright,
                                showDot = true
                            )
                        }
                    }
                )
            }

            item {
                ZeroXLayeredMascotPanel(
                    eyebrow = "Command Center",
                    title = "Tell ZeroX what you want",
                    message = "Write a quick request in English, Python, or Java. You'll preview every tweak before anything changes.",
                    placement = ZeroXMascotPlacement.RIGHT_EMERGE,
                    accentColor = ZeroXVioletBright,
                    secondaryAccent = ZeroXAccentBright,
                    backgroundResId = ZeroXArtworkRegistry.HUNTER_PROMO,
                    foregroundChipText = "English · Python · Java",
                    testTagName = "command_center_mascot_banner"
                )
            }

            if (showBannerSlot) {
                item {
                    val isError = !uiState.isBusy && (
                        uiState.executionState == CommandExecutionState.FAILED ||
                            uiState.executionState == CommandExecutionState.UNSUPPORTED
                        )
                    val borderColor = when {
                        uiState.isBusy -> NeonCyan.copy(alpha = 0.78f)
                        isError -> NeonRed.copy(alpha = 0.6f)
                        else -> ZeroXAccentBright.copy(alpha = 0.5f)
                    }
                    val cardBg = when {
                        uiState.isBusy -> Color(0xFF0A1424)
                        isError -> NeonRed.copy(alpha = 0.14f)
                        else -> SurfaceTitaniumElevated
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(if (uiState.isBusy) "command_center_running_card" else "command_center_feedback_card"),
                        shape = RoundedCornerShape(12.dp),
                        color = cardBg,
                        border = BorderStroke(1.dp, borderColor)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (uiState.isBusy) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        StatusPillBadge(
                                            text = "LIVE",
                                            color = NeonCyan,
                                            showDot = true
                                        )
                                        Text(
                                            text = uiState.statusBanner ?: "Running the command…",
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    ZeroXShadedButton(
                                        text = "Cancel",
                                        onClick = onCancelPlan,
                                        tone = ZeroXButtonTone.STEEL_DARK,
                                        contentColor = ErrorRedBright,
                                        fontSize = 11.sp,
                                        cornerRadius = 10.dp,
                                        bevelDepth = 2.dp,
                                        horizontalPadding = 12.dp,
                                        fullWidth = false,
                                        modifier = Modifier.testTag("command_center_running_cancel_button")
                                    )
                                }
                                if (!uiState.runningPhaseText.isNullOrBlank()) {
                                    Text(
                                        text = uiState.runningPhaseText,
                                        color = NeonCyan,
                                        fontSize = 11.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                if (!reducedMotion) {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp),
                                        color = NeonCyan,
                                        trackColor = Color(0xFF1A2538)
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        progress = { 0.65f },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp),
                                        color = NeonCyan,
                                        trackColor = Color(0xFF1A2538)
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = uiState.statusBanner.orEmpty(),
                                        color = if (isError) ErrorRedBright else TextPrimary,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = onDismissBanner,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Dismiss status banner", tint = MetallicSilverMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                                // Clarification quick-apply chips if input was ambiguous
                                val clarifications = uiState.parsedRequest?.clarificationOptions.orEmpty()
                                if (clarifications.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        clarifications.forEachIndexed { idx, opt ->
                                            ZeroXShadedButton(
                                                text = opt,
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onAnalyzeCommand(opt)
                                                },
                                                tone = ZeroXButtonTone.STEEL_DARK,
                                                fontSize = 11.sp,
                                                cornerRadius = 10.dp,
                                                bevelDepth = 2.dp,
                                                horizontalPadding = 12.dp,
                                                fullWidth = false,
                                                contentColor = ZeroXAccentSoft,
                                                modifier = Modifier.testTag("clarification_option_$idx")
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                GameBoostSurfaceCard(
                    modifier = Modifier.testTag("command_center_input_card"),
                    borderColor = SurfaceTitaniumBorderBright,
                    hudCornerAccent = ZeroXAccentBright,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Three-Language Command Input",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        StatusPillBadge(
                            text = uiState.detectedLanguage.label.uppercase(Locale.US),
                            color = when (uiState.detectedLanguage) {
                                CommandInputLanguage.JAVA_SYNTAX -> NeonCyan
                                CommandInputLanguage.PYTHON_SYNTAX -> NeonGreen
                                CommandInputLanguage.ENGLISH_NATURAL -> ZeroXAccentSoft
                                CommandInputLanguage.UNKNOWN -> NeonOrange
                            },
                            showDot = true,
                            modifier = Modifier.testTag("command_center_language_badge")
                        )
                    }

                    OutlinedTextField(
                        value = uiState.rawInput,
                        onValueChange = onInputChanged,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 104.dp)
                            .testTag("command_center_input"),
                        placeholder = {
                            Text(
                                text = "Java: ZeroX.workWithGameBooster(\"Free Fire\");\nPython: zerox.work_with_game_booster(\"Free Fire\")\nEnglish: Prepare my phone for Free Fire with maximum stability",
                                color = TextMuted,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            color = TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        ),
                        maxLines = 8,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ZeroXAccentBright,
                            unfocusedBorderColor = SurfaceTitaniumBorderBright.copy(alpha = 0.7f),
                            focusedContainerColor = Color(0xFF070B14),
                            unfocusedContainerColor = Color(0xFF070B14),
                            cursorColor = NeonCyan
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )

                    // Context-aware suggestion chips
                    if (uiState.suggestions.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            uiState.suggestions.forEachIndexed { idx, suggestion ->
                                Surface(
                                    onClick = { onInputChanged(suggestion.commandText) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("command_suggestion_$idx"),
                                    shape = RoundedCornerShape(10.dp),
                                    color = ZeroXKeycapMid,
                                    border = BorderStroke(1.dp, SurfaceTitaniumBorderBright)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val dotColor = when (suggestion.language) {
                                            CommandInputLanguage.JAVA_SYNTAX -> NeonCyan
                                            CommandInputLanguage.PYTHON_SYNTAX -> NeonGreen
                                            else -> ZeroXAccentSoft
                                        }
                                        Text(
                                            text = "${suggestion.language.label.substringBefore(' ')} · ${suggestion.label}",
                                            color = dotColor,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PrimaryGradientButton(
                            text = if (uiState.isBusy) "Running command…" else "Analyze & Prepare Plan",
                            icon = Icons.Default.AutoFixHigh,
                            enabled = !uiState.isBusy,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onAnalyzeCommand(null)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("command_center_analyze_button")
                        )
                        ZeroXShadedButton(
                            text = "Clear",
                            onClick = { onInputChanged("") },
                            enabled = uiState.rawInput.isNotEmpty() && !uiState.isBusy,
                            tone = ZeroXButtonTone.STEEL_DARK,
                            fontSize = 12.sp,
                            cornerRadius = 12.dp,
                            bevelDepth = 3.dp,
                            horizontalPadding = 16.dp,
                            fullWidth = false,
                            modifier = Modifier.testTag("command_center_clear_input_button")
                        )
                    }
                }
            }

            uiState.activePlan?.let { plan ->
                item {
                    ExecutionPlanPreviewCard(
                        plan = plan,
                        isBusy = uiState.isBusy,
                        onExecuteClick = onExecutePlan,
                        onCancelClick = onCancelPlan,
                        onSaveConfigClick = onSaveConfig,
                        onOpenPermissionSettings = onOpenPermissionSettings
                    )
                }
            }

            uiState.lastReport?.let { report ->
                item {
                    ExecutionReportCard(
                        report = report,
                        isBusy = uiState.isBusy,
                        onRestoreSessionClick = onRestoreSessionSettings,
                        onNavigateRoute = onNavigateRoute
                    )
                }
            }

            item {
                // One-tap Quick Gaming Commands deck sits directly below plan/report slots so
                // it stays visible above the fold when idle without pushing the plan off-screen.
                val quickDeck = remember {
                    listOf(
                        Triple("Device IQ", "Analyze my device capabilities and thermal status", ZeroXButtonTone.CYAN_PULSE),
                        Triple("Live Ping", "Check network ping and jitter stability", ZeroXButtonTone.CYAN_PULSE),
                        Triple("Cool Down", "Cool down phone, enable thermal guard, and reduce background work", ZeroXButtonTone.EMERALD_READY),
                        Triple("Low-RAM", "Switch to Maximum Efficiency and pause background work", ZeroXButtonTone.STEEL_DARK),
                        Triple("Restore", "zerox.restore_settings()", ZeroXButtonTone.STEEL_DARK)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickDeck.forEachIndexed { idx, (label, cmd, tone) ->
                        ZeroXShadedButton(
                            text = label,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onAnalyzeCommand(cmd)
                            },
                            enabled = !uiState.isBusy,
                            tone = tone,
                            fontSize = 11.sp,
                            cornerRadius = 10.dp,
                            bevelDepth = 2.dp,
                            horizontalPadding = 12.dp,
                            fullWidth = false,
                            modifier = Modifier.testTag("command_quick_action_$idx")
                        )
                    }
                }
            }

            item {
                PowerEfficiencyModeCard(
                    evaluation = uiState.powerEfficiency,
                    thermalGuardEnabled = thermalGuardEnabled,
                    batteryGuardEnabled = batteryGuardEnabled,
                    onSelectMode = onSelectOperatingMode,
                    onToggleThermalGuard = onToggleThermalGuard,
                    onToggleBatteryGuard = onToggleBatteryGuard
                )
            }

            item {
                CommandHistoryAndConfigsCard(
                    savedConfigs = uiState.savedConfigs,
                    history = uiState.history,
                    onLoadConfig = onLoadConfig,
                    onDeleteConfig = onDeleteConfig,
                    onRerunCommand = { cmd -> onAnalyzeCommand(cmd) },
                    onClearHistory = onClearHistory
                )
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}
