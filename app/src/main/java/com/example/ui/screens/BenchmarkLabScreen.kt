package com.example.ui.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ads.*
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun BenchmarkLabScreen(
    labResults: List<BenchmarkLabRunResult>,
    isLabRunning: Boolean,
    labProgress: Float,
    activeWorkload: String,
    telemetryTemp: Float,
    telemetryThermal: String,
    isPremium: Boolean = false,
    isAutopilotActive: Boolean = false,
    thermalSeverity: ProtectionSeverity = ProtectionSeverity.SAFE,
    adManager: AdManager = GoogleAdMobManager,
    onRunWorkload: (Context, WorkloadType) -> Unit,
    onCancelLab: () -> Unit,
    onClearHistory: () -> Unit,
    onBackClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val dateFormat = remember { SimpleDateFormat("MMM dd, HH:mm:ss", Locale.getDefault()) }

    if (onBackClick != null) {
        BackHandler { onBackClick() }
    }

    val adState by adManager.adState.collectAsState()
    val labVisibility = AdVisibilityContext(
        location = AdScreenLocation.BENCHMARK_LAB,
        isGamingSessionActive = isAutopilotActive || isLabRunning,
        isAutopilotSessionActive = isAutopilotActive,
        isBenchmarking = isLabRunning,
        isLabRunning = isLabRunning,
        thermalSeverity = thermalSeverity
    )
    val shouldShowLabBanner = remember(adState, labVisibility) {
        adManager.canDisplayAds(labVisibility)
    }

    GameBoostAppBackground {
        Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .testTag("benchmark_lab_lazy_column"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {

            item {
                GameBoostScreenHeader(
                    title = "Benchmark Lab",
                    subtitle = "CPU, memory & thermal stress checks",
                    icon = Icons.Default.Speed,
                    iconTint = ZeroXEmeraldBright,
                    onBackClick = onBackClick,
                    backButtonTestTag = "benchmark_lab_back_button"
                )
            }

            item {
                ZeroXMascotGuidanceCard(
                    screenKey = ZeroXGuidanceTips.KEY_BENCHMARK,
                    title = "Measure Before You Tweak",
                    message = "Run a quick stress test while watching real thermal headroom so you know how your device handles long matches.",
                    accentColor = ZeroXEmeraldBright
                )
            }

            // Scientific Integrity Card
            item {
                GameBoostHeroCard(
                    accentStart = ZeroXEmeraldBright,
                    accentEnd = ZeroXCyan,
                    backgroundResId = ZeroXArtworkRegistry.BATTLE_CYAN,
                    rightAlignedArtwork = true,
                    artworkAspectRatio = 1f,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = ZeroXAccentSoft, modifier = Modifier.size(18.dp))
                        Text(
                            text = "CPU, memory & render stress tests with thermal monitoring.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            // Active Lab Run Progress Card
            if (isLabRunning) {
                item {
                    GameBoostHeroCard(
                        accentStart = ZeroXAccentBright,
                        accentEnd = MetallicSilver,
                        backgroundResId = R.drawable.img_esports_pro_vip,
                        rightAlignedArtwork = true,
                        artworkAspectRatio = 16f / 9f,
                        contentPadding = PaddingValues(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                StatusPillBadge(text = "WORKLOAD ACTIVE", color = ZeroXAccentBright)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = activeWorkload,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                            }
                            Button(
                                onClick = onCancelLab,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = NeonRed.copy(alpha = 0.2f)),
                                border = BorderStroke(1.dp, NeonRed.copy(alpha = 0.45f)),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Cancel", color = NeonRed, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp), fontWeight = FontWeight.SemiBold)
                            }
                        }

                        LinearProgressIndicator(
                            progress = { labProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = ZeroXAccentBright,
                            trackColor = SurfaceTitaniumBorder
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Battery Temp: ${if (telemetryTemp > 0f) "${telemetryTemp}°C" else "N/A"}",
                                style = TelemetryMonoStyle.copy(fontSize = 11.5.sp),
                                color = TextSecondary
                            )
                            Text(
                                text = "Thermal: $telemetryThermal",
                                style = TelemetryMonoStyle.copy(fontSize = 11.5.sp),
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            // Workload Selectors
            item {
                SectionLabel(text = "Workloads", accentColor = ZeroXAccentBright)
            }

            items(WorkloadType.values()) { workload ->
                GameBoostSurfaceCard(
                    containerColor = SurfaceTitanium,
                    borderColor = SurfaceTitaniumBorder,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(text = workload.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(text = workload.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Button(
                            onClick = { onRunWorkload(context, workload) },
                            enabled = !isLabRunning,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (!isLabRunning) ZeroXAccentBright.copy(alpha = 0.50f) else SurfaceTitaniumBorder),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ZeroXAccent,
                                disabledContainerColor = SurfaceTitaniumVariant
                            ),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = if (!isLabRunning) Color.White else TextMuted,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                "Run",
                                color = if (!isLabRunning) Color.White else TextMuted,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // History Section Header
            item {
                SectionLabel(
                    text = "History (${labResults.size})",
                    accentColor = ZeroXAccentBright,
                    trailingAction = if (labResults.isNotEmpty()) {
                        {
                            TextButton(onClick = onClearHistory, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Clear", color = NeonRed, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    } else null
                )
            }

            if (labResults.isEmpty()) {
                item {
                    GameBoostEmptyState(
                        icon = Icons.Default.Speed,
                        title = "No Results Yet",
                        description = "Run a workload above to measure throughput.",
                        accentColor = ZeroXAccentBright
                    )
                }
            } else {
                items(labResults, key = { it.id }) { result ->
                    GameBoostSurfaceCard(
                        containerColor = SurfaceTitanium,
                        borderColor = SurfaceTitaniumBorder,
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = result.workloadType, style = MaterialTheme.typography.titleSmall, color = ZeroXAccentSoft)
                            Text(
                                text = dateFormat.format(Date(result.timestamp)),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (result.workloadType.contains("CPU")) "${String.format(Locale.US, "%.1f", result.scoreOrOpsPerSec / 1000.0)}k ops/s"
                                else if (result.workloadType.contains("Memory")) "${String.format(Locale.US, "%.1f", result.scoreOrOpsPerSec)} MB/s"
                                else "~${String.format(Locale.US, "%.1f", result.scoreOrOpsPerSec)} FPS",
                                style = TelemetryMonoStyle.copy(fontSize = 13.sp),
                                color = TextPrimary
                            )
                            StatusPillBadge(text = "${result.durationMs} ms", color = MetallicSilver, showDot = false)
                        }

                        HorizontalDivider(color = SurfaceTitaniumBorder)

                        Text(text = result.detailsSummary, style = MaterialTheme.typography.bodySmall, color = TextSecondary)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val tempLabel = if (result.startBatteryTempC > 0f && result.peakBatteryTempC > 0f) {
                                "${result.startBatteryTempC}°C → ${result.peakBatteryTempC}°C"
                            } else {
                                "N/A"
                            }
                            Text(text = "Temp: $tempLabel", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            Text(text = result.deviceModel, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
            if (shouldShowLabBanner) {
                ZeroXAdBannerDock(
                    visibilityContext = labVisibility,
                    adManager = adManager,
                    testTagName = "benchmark_lab_ad_banner_slot"
                )
            }
        }
    }
}
