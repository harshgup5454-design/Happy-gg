package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.example.ui.components.ZeroXLayeredMascotPanel
import com.example.ui.components.ZeroXMascotPlacement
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
    onNavigateRoute: (String) -> Unit
) {
    val thermalGuardEnabled = uiState.powerEfficiency?.activePolicies
        ?.any { it.contains("Thermal Guard", ignoreCase = true) } ?: true
    val batteryGuardEnabled = uiState.powerEfficiency?.activePolicies
        ?.any { it.contains("Battery Guard", ignoreCase = true) } ?: true

    GameBoostAppBackground {
        LazyColumn(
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
                        StatusPillBadge(
                            text = uiState.powerEfficiency?.effectiveMode?.shortCode ?: "ADAPTIVE",
                            color = ZeroXVioletBright,
                            showDot = true
                        )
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

            if (!uiState.statusBanner.isNullOrBlank()) {
                item {
                    val isError = uiState.executionState == CommandExecutionState.FAILED ||
                        uiState.executionState == CommandExecutionState.UNSUPPORTED
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("command_center_feedback_card"),
                        shape = RoundedCornerShape(12.dp),
                        color = if (isError) NeonRed.copy(alpha = 0.14f) else SurfaceTitaniumElevated,
                        border = BorderStroke(1.dp, if (isError) NeonRed.copy(alpha = 0.6f) else ZeroXAccentBright.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = uiState.statusBanner,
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
                                        OutlinedButton(
                                            onClick = { onAnalyzeCommand(opt) },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("clarification_option_$idx"),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.65f))
                                        ) {
                                            Text(opt, color = ZeroXAccentSoft, fontSize = 11.sp, maxLines = 1)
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
                            unfocusedBorderColor = SurfaceTitaniumBorder,
                            focusedContainerColor = GlassSteel,
                            unfocusedContainerColor = GlassSteel,
                            cursorColor = ZeroXAccentBright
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
                                OutlinedButton(
                                    onClick = { onInputChanged(suggestion.commandText) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("command_suggestion_$idx"),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "${suggestion.language.label.substringBefore(' ')}: ${suggestion.label}",
                                        color = MetallicSilver,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PrimaryGradientButton(
                            text = if (uiState.isBusy) "Analyzing…" else "Analyze & Prepare Plan",
                            icon = Icons.Default.AutoFixHigh,
                            enabled = !uiState.isBusy,
                            onClick = { onAnalyzeCommand(null) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("command_center_analyze_button")
                        )
                        OutlinedButton(
                            onClick = { onInputChanged("") },
                            enabled = uiState.rawInput.isNotEmpty() && !uiState.isBusy,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("command_center_clear_input_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MetallicSilverBorder)
                        ) {
                            Text("Clear", color = MetallicSilver, fontSize = 12.sp)
                        }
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
