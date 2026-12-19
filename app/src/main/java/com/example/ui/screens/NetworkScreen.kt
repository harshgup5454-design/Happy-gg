package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ads.*
import com.example.data.NetworkHistoryRecord
import com.example.data.NetworkStats
import com.example.data.ProtectionSeverity
import com.example.ui.components.*
import com.example.ui.theme.*

@Composable
fun NetworkScreen(
    stats: NetworkStats,
    isSpeedTesting: Boolean,
    speedTestProgress: Float,
    networkHistory: List<NetworkHistoryRecord>,
    onTestPing: () -> Unit,
    onStartSpeedTest: () -> Unit,
    onCancelSpeedTest: () -> Unit,
    onClearHistory: () -> Unit = {},
    isPremium: Boolean = false,
    isAutopilotActive: Boolean = false,
    thermalSeverity: ProtectionSeverity = ProtectionSeverity.SAFE,
    adManager: AdManager = GoogleAdMobManager,
    onBackClick: (() -> Unit)? = null
) {
    if (onBackClick != null) {
        BackHandler { onBackClick() }
    }

    val adState by adManager.adState.collectAsState()
    val networkVisibility = AdVisibilityContext(
        location = AdScreenLocation.NETWORK_TOOLS,
        isGamingSessionActive = isAutopilotActive,
        isAutopilotSessionActive = isAutopilotActive,
        isSpeedTesting = isSpeedTesting,
        thermalSeverity = thermalSeverity
    )
    val shouldShowNetworkBanner = remember(adState, networkVisibility) {
        adManager.canDisplayAds(networkVisibility)
    }

    GameBoostAppBackground {
        Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .testTag("network_screen_lazy_column"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {

            item {
                GameBoostScreenHeader(
                    title = "Network Lab",
                    subtitle = "Live connection stability & ping diagnostics",
                    icon = Icons.Default.Wifi,
                    iconTint = ZeroXSkyBlue,
                    onBackClick = onBackClick,
                    backButtonTestTag = "network_back_button"
                )
            }

            item {
                ZeroXMascotGuidanceCard(
                    screenKey = ZeroXGuidanceTips.KEY_NETWORK,
                    title = "Stable Ping Wins Matches",
                    message = "Check gateway latency and jitter before ranked games. Switch to 5GHz Wi-Fi when spikes appear.",
                    accentColor = ZeroXSkyBlue
                )
            }

            // Connection Status & Diagnostics Hero Card
            item {
                GameBoostHeroCard(
                    accentStart = if (stats.isConnected) ZeroXCyan else NeonRed,
                    accentEnd = if (stats.isConnected) ZeroXBlue else AmberWarning,
                    backgroundResId = ZeroXArtworkRegistry.BATTLE_CYAN,
                    rightAlignedArtwork = true,
                    artworkAspectRatio = 1f,
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = (if (stats.isConnected) ZeroXAccentBright else NeonRed).copy(alpha = 0.14f),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = when (stats.connectionType) {
                                            "Wi-Fi" -> Icons.Default.Wifi
                                            "Ethernet" -> Icons.Default.SettingsEthernet
                                            "Offline" -> Icons.Default.CloudOff
                                            else -> Icons.Default.SignalCellularAlt
                                        },
                                        contentDescription = null,
                                        tint = if (stats.isConnected) ZeroXAccentBright else NeonRed,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "Connection",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = if (stats.isConnected) "Active link" else "Disconnected",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }

                        StatusPillBadge(
                            text = if (stats.isConnected) stats.connectionType.uppercase() else "OFFLINE",
                            color = if (stats.isConnected) NeonGreen else NeonRed
                        )
                    }

                    HorizontalDivider(color = SurfaceTitaniumBorder)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NetworkMetricBox(
                            modifier = Modifier.weight(1f),
                            title = "Ping",
                            value = if (stats.pingMs < 0) "Not Tested" else "${stats.pingMs} ms",
                            sub = buildString {
                                if (stats.minPingMs > 0) append("Min ${stats.minPingMs} • Max ${stats.maxPingMs}") else append("8.8.8.8:53")
                                if (stats.secondaryPingMs > 0) append(" • Alt ${stats.secondaryPingMs}ms")
                            },
                            tint = when {
                                stats.pingMs < 0 -> TextMuted
                                stats.pingMs < 50 -> NeonGreen
                                stats.pingMs < 100 -> NeonOrange
                                else -> NeonRed
                            }
                        )
                        NetworkMetricBox(
                            modifier = Modifier.weight(1f),
                            title = "Jitter",
                            value = if (stats.pingMs < 0) "—" else "${stats.jitterMs} ms",
                            sub = "Delay variance",
                            tint = if (stats.jitterMs <= 15) NeonGreen else NeonOrange
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NetworkMetricBox(
                            modifier = Modifier.weight(1f),
                            title = "DNS",
                            value = if (stats.dnsResolutionMs < 0) "—" else "${stats.dnsResolutionMs} ms",
                            sub = "dns.google",
                            tint = MetallicSilver
                        )
                        NetworkMetricBox(
                            modifier = Modifier.weight(1f),
                            title = "Packet Loss",
                            value = "${stats.packetLossPercent}%",
                            sub = "${stats.timeoutCount} timeouts",
                            tint = if (stats.packetLossPercent == 0) NeonGreen else NeonRed
                        )
                    }

                    PrimaryGradientButton(
                        text = "Run Ping Test",
                        icon = Icons.Default.Speed,
                        onClick = onTestPing,
                        modifier = Modifier.testTag("network_run_ping_button")
                    )
                }
            }

            // Speed Test Section
            item {
                GameBoostSurfaceCard(
                    containerColor = SurfaceTitanium,
                    borderColor = SurfaceTitaniumBorder,
                    contentPadding = PaddingValues(18.dp)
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
                            Icon(Icons.Default.Download, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(20.dp))
                            Text(
                                text = "Speed Test",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                        }
                        StatusPillBadge(text = "USES DATA", color = NeonOrange, showDot = false)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NetworkMetricBox(
                            modifier = Modifier.weight(1f),
                            title = "HTTP Download Probe",
                            value = if (stats.isDownloadMeasured && stats.downloadSpeedMbps > 0f) {
                                "${stats.downloadSpeedMbps} Mbps"
                            } else {
                                "Not Tested"
                            },
                            sub = if (stats.isDownloadMeasured) {
                                "Measured HTTP payload"
                            } else {
                                stats.linkDownstreamEstMbps?.let { "OS link cap est: ~${it.toInt()} Mbps" } ?: "Tap below to probe"
                            },
                            tint = if (stats.isDownloadMeasured) NeonGreen else TextSecondary
                        )
                        NetworkMetricBox(
                            modifier = Modifier.weight(1f),
                            title = "HTTP Upload Probe",
                            value = "Not Measured",
                            sub = stats.linkUpstreamEstMbps?.let { "OS link cap est: ~${it.toInt()} Mbps" } ?: "No upload probe server",
                            tint = TextSecondary
                        )
                    }

                    Text(
                        text = stats.throughputNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )

                    if (isSpeedTesting) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LinearProgressIndicator(
                                progress = { speedTestProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = NeonGreen,
                                trackColor = SurfaceTitaniumVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Testing bandwidth (${(speedTestProgress * 100).toInt()}%)...",
                                    style = TelemetryMonoStyle.copy(fontSize = 11.5.sp),
                                    color = TextSecondary
                                )
                                TextButton(onClick = onCancelSpeedTest, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(text = "Cancel", color = NeonRed, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else {
                        Button(
                            onClick = onStartSpeedTest,
                            colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                            border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.50f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("network_start_speedtest_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "Run Speed Test", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Network Advisor & Multiplayer Explanation
            item {
                GameBoostSurfaceCard(
                    containerColor = SurfaceTitaniumElevated,
                    borderColor = SurfaceTitaniumBorder
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Lightbulb, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Network Notes",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = "${stats.connectionType} · Ping checks public server response time; packet loss above 5% can cause lag in online games.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            // History Section
            item {
                SectionLabel(
                    text = "History (${networkHistory.size})",
                    accentColor = ZeroXAccentBright,
                    trailingAction = if (networkHistory.isNotEmpty()) {
                        {
                            TextButton(onClick = onClearHistory, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Clear", color = NeonRed, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    } else null
                )
            }

            if (networkHistory.isEmpty()) {
                item {
                    GameBoostEmptyState(
                        icon = Icons.Default.NetworkCheck,
                        title = "No Tests Yet",
                        description = "Run a ping test above to measure latency, jitter, and DNS.",
                        accentColor = ZeroXAccentBright
                    )
                }
            } else {
                items(networkHistory) { record ->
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
                            Text(text = record.connectionType, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "${record.avgPingMs} ms • Jitter ${record.jitterMs}ms",
                                style = TelemetryMonoStyle.copy(fontSize = 12.sp),
                                color = ZeroXAccentSoft
                            )
                        }
                        Text(text = record.rating, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
            if (shouldShowNetworkBanner) {
                ZeroXAdBannerDock(
                    visibilityContext = networkVisibility,
                    adManager = adManager,
                    testTagName = "network_tools_ad_banner_slot"
                )
            }
        }
    }
}

@Composable
fun NetworkMetricBox(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    sub: String,
    tint: Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = GlassSteel,
        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.7f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(tint.copy(alpha = 0.8f))
            )
            Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(text = title, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Text(text = value, style = TelemetryMonoStyle.copy(fontSize = 16.sp), color = tint)
                Text(text = sub, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp), color = TextMuted)
            }
        }
    }
}
