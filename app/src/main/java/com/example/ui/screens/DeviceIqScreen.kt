package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import java.util.Locale

@Composable
fun DeviceIqScreen(
    report: DeviceIqReport?,
    isRefreshing: Boolean = false,
    onRefresh: (forceHardwareRefresh: Boolean) -> Unit,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current

    BackHandler { onBackClick() }

    LaunchedEffect(report == null) {
        if (report == null) {
            onRefresh(false)
        }
    }

    GameBoostAppBackground {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().testTag("device_iq_screen")) {
            val isWideLayout = maxWidth >= 600.dp

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("device_iq_lazy_column"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                item {
                    GameBoostScreenHeader(
                        title = stringResource(R.string.device_iq_title),
                        subtitle = stringResource(R.string.device_iq_subtitle),
                        icon = Icons.Default.Memory,
                        iconTint = ZeroXCyan,
                        onBackClick = onBackClick,
                        backButtonTestTag = "device_iq_back_button",
                        trailingContent = {
                            val refreshCd = stringResource(R.string.device_iq_refresh_cd)
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = SurfaceTitaniumElevated,
                                border = BorderStroke(1.dp, ZeroXCyan.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !isRefreshing) { onRefresh(true) }
                                    .semantics { contentDescription = refreshCd }
                                    .testTag("device_iq_refresh_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (isRefreshing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = ZeroXCyan
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = refreshCd,
                                            tint = ZeroXCyan,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    )
                }

                item {
                    ZeroXLayeredMascotPanel(
                        eyebrow = "Device IQ",
                        title = "Know your phone",
                        message = "See your real memory, screen refresh rate, and cooling headroom so you can pick settings that actually hold steady.",
                        placement = ZeroXMascotPlacement.LEFT_PEEK,
                        accentColor = ZeroXCyan,
                        secondaryAccent = ZeroXBlue,
                        dismissibleKey = ZeroXGuidanceTips.KEY_DEVICE_IQ,
                        testTagName = "mascot_guidance_device_iq"
                    )
                }

                if (report == null) {
                    item {
                        GameBoostSurfaceCard(
                            modifier = Modifier.testTag("device_iq_loading_card"),
                            hudCornerAccent = ZeroXAccentBright
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.5.dp,
                                    color = ZeroXAccentBright
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Inspecting Hardware Capabilities",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Collecting RAM, SoC/CPU, GPU/Vulkan, display, storage, thermal, and OEM telemetry…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                            PrimaryGradientButton(
                                text = "Run Hardware Audit",
                                icon = Icons.Default.Search,
                                onClick = { onRefresh(false) },
                                modifier = Modifier.testTag("device_iq_probe_now_button")
                            )
                        }
                    }
                } else {
                    // 1. Hardware Capability Overview Hero Card
                    item {
                        TacticalCardEntrance(delayMillis = 0) {
                            DeviceIqOverviewCard(report = report)
                        }
                    }

                    // 2. Runtime Conditions & Modifiers (explicitly separated from permanent hardware tier)
                    item {
                        TacticalCardEntrance(delayMillis = 30) {
                            DeviceIqRuntimeConditionsCard(summary = report.runtimeConditionSummary)
                        }
                    }

                    // 3. Hardware Strengths & Bottlenecks (responsive 2-col on tablet)
                    item {
                        TacticalCardEntrance(delayMillis = 50) {
                            if (isWideLayout) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        DeviceIqStrengthsCard(strengths = report.strengths)
                                    }
                                    Box(modifier = Modifier.weight(1f)) {
                                        DeviceIqBottlenecksCard(bottlenecks = report.bottlenecks)
                                    }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    DeviceIqStrengthsCard(strengths = report.strengths)
                                    DeviceIqBottlenecksCard(bottlenecks = report.bottlenecks)
                                }
                            }
                        }
                    }

                    // 4. Section Label for 8 Hardware Domains
                    item {
                        SectionLabel(
                            text = "8 Hardware Intelligence Domains",
                            accentColor = ZeroXAccentBright
                        )
                    }

                    // 5. All 8 Domain Cards (individual LazyColumn items for memory efficiency; 2 columns on >=600dp tablets)
                    val domainEntries: List<Pair<String, @Composable () -> Unit>> = listOf(
                        "ram" to { RamIntelligenceCard(report.ram) },
                        "cpu" to { CpuSocIntelligenceCard(report.cpu) },
                        "gpu" to { GpuIntelligenceCard(report.gpu) },
                        "vulkan" to { VulkanIntelligenceCard(report.vulkan) },
                        "display" to { DisplayIntelligenceCard(report.display) },
                        "storage" to { StorageIntelligenceCard(report.storage) },
                        "thermal" to { ThermalIntelligenceCard(report.thermal) },
                        "platform" to { PlatformOemIntelligenceCard(report.platformOem, context) }
                    )

                    if (isWideLayout) {
                        domainEntries.chunked(2).forEach { pair ->
                            item(key = "domain_row_${pair.joinToString("_") { it.first }}") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(modifier = Modifier.weight(1f)) { pair[0].second() }
                                    if (pair.size > 1) {
                                        Box(modifier = Modifier.weight(1f)) { pair[1].second() }
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    } else {
                        domainEntries.forEach { (key, card) ->
                            item(key = "domain_card_$key") {
                                card()
                            }
                        }
                    }

                    // 6. Unavailable / Unmeasurable Signals Card (strict anti-fabrication)
                    if (report.unavailableSignals.isNotEmpty()) {
                        item {
                            DeviceIqUnavailableSignalsCard(signals = report.unavailableSignals)
                        }
                    }

                    // 7. Device-Specific Recommendations
                    item {
                        DeviceIqRecommendationsCard(recommendations = report.recommendations)
                    }

                    item { Spacer(modifier = Modifier.height(12.dp)) }
                }
            }
        }
    }
}

@Composable
private fun DeviceIqOverviewCard(report: DeviceIqReport) {
    val tierColor = when (report.tier) {
        CapabilityTier.HIGH_PERFORMANCE -> NeonGreen
        CapabilityTier.BALANCED -> ZeroXAccentBright
        CapabilityTier.LOW_END -> NeonOrange
        CapabilityTier.UNKNOWN -> MetallicSilverMuted
    }
    val runtimeDelta = report.runtimeReadinessScore - report.hardwareIqScore
    val runtimeColor = when {
        report.runtimeConditionSummary.isThermallyThrottling -> NeonRed
        report.runtimeConditionSummary.penaltyPoints > 0 -> NeonOrange
        else -> NeonGreen
    }

    GameBoostHeroCard(
        accentStart = tierColor,
        accentEnd = MetallicSilverBorder,
        backgroundResId = null,
        modifier = Modifier.testTag("device_iq_overview_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.device_iq_overview_label).uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                    color = MetallicSilverMuted,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = report.deviceModel,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${report.cpu.socManufacturer} ${report.cpu.socModel} · Android ${report.platformOem.androidVersion} (API ${report.platformOem.sdkInt})",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    StatusPillBadge(
                        text = report.tier.displayName,
                        color = tierColor,
                        showDot = true,
                        modifier = Modifier.testTag("device_iq_tier_badge")
                    )
                    StatusPillBadge(
                        text = "Confidence ${report.confidencePercent}%",
                        color = MetallicSilver,
                        showDot = false,
                        modifier = Modifier.testTag("device_iq_confidence_badge")
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            TelemetryArcGauge(
                progress = report.hardwareIqScore / 100f,
                accentColor = tierColor,
                strokeWidth = 6.dp,
                modifier = Modifier
                    .size(86.dp)
                    .testTag("device_iq_score_gauge")
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${report.hardwareIqScore}",
                        style = TelemetryMonoStyle.copy(fontSize = 20.sp),
                        color = TextPrimary,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "HW IQ",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = MetallicSilverMuted
                    )
                }
            }
        }

        HorizontalDivider(color = SurfaceTitaniumBorder)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricSummaryPill(
                label = "Hardware Tier",
                value = "${report.hardwareIqScore}/100",
                tint = tierColor,
                modifier = Modifier.weight(1f)
            )
            MetricSummaryPill(
                label = "Runtime Readiness",
                value = if (runtimeDelta < 0) "${report.runtimeReadinessScore}/100 ($runtimeDelta)" else "${report.runtimeReadinessScore}/100",
                tint = runtimeColor,
                modifier = Modifier.weight(1f)
            )
        }

        if (report.classificationReasons.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Classification Evidence",
                    style = MaterialTheme.typography.labelMedium,
                    color = MetallicSilver,
                    fontWeight = FontWeight.SemiBold
                )
                report.classificationReasons.forEach { reason ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = tierColor,
                            modifier = Modifier
                                .size(13.dp)
                                .padding(top = 2.dp)
                        )
                        Text(
                            text = reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricSummaryPill(
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = GlassSteel.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MetallicSilverMuted
            )
            Text(
                text = value,
                style = TelemetryMonoStyle.copy(fontSize = 13.sp),
                color = tint,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DeviceIqRuntimeConditionsCard(summary: RuntimeConditionSummary) {
    val accent = when {
        summary.isThermallyThrottling -> NeonRed
        summary.penaltyPoints > 0 -> NeonOrange
        else -> NeonGreen
    }
    GameBoostSurfaceCard(
        borderColor = accent.copy(alpha = 0.55f),
        hudCornerAccent = accent,
        modifier = Modifier.testTag("device_iq_runtime_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Speed, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                Text(
                    text = "Current Runtime Conditions",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            }
            StatusPillBadge(
                text = if (summary.penaltyPoints > 0) "-${summary.penaltyPoints} pts" else "CLEAN",
                color = accent,
                showDot = true
            )
        }
        Text(
            text = "Temporary runtime conditions affect live readiness separately from permanent SoC/GPU tier.",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
        summary.conditionNotes.forEach { note ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                Icon(
                    imageVector = if (summary.penaltyPoints > 0) Icons.Default.Warning else Icons.Default.Check,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp).padding(top = 2.dp)
                )
                Text(text = note, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}

@Composable
private fun DeviceIqStrengthsCard(strengths: List<String>) {
    GameBoostSurfaceCard(
        borderColor = NeonGreen.copy(alpha = 0.45f),
        modifier = Modifier.testTag("device_iq_strengths_card")
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Verified, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(18.dp))
            Text(
                text = stringResource(R.string.device_iq_strengths_title),
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        }
        if (strengths.isEmpty()) {
            Text(
                text = "Baseline hardware profile — no flagship standouts detected.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            strengths.forEach { item ->
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(14.dp).padding(top = 2.dp))
                    Text(text = item, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun DeviceIqBottlenecksCard(bottlenecks: List<String>) {
    val accent = if (bottlenecks.isEmpty()) MetallicSilver else NeonOrange
    GameBoostSurfaceCard(
        borderColor = accent.copy(alpha = 0.45f),
        modifier = Modifier.testTag("device_iq_bottlenecks_card")
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (bottlenecks.isEmpty()) Icons.Default.CheckCircle else Icons.Default.ReportProblem,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.device_iq_bottlenecks_title),
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        }
        if (bottlenecks.isEmpty()) {
            Text(
                text = "No major hardware or runtime bottlenecks detected right now.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            bottlenecks.forEach { item ->
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = NeonOrange, modifier = Modifier.size(14.dp).padding(top = 2.dp))
                    Text(text = item, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun DeviceIqDomainCard(
    title: String,
    icon: ImageVector,
    availability: CapabilityAvailability,
    honestNote: String,
    testTagName: String,
    accentColor: Color = ZeroXAccentBright,
    content: @Composable ColumnScope.() -> Unit
) {
    val badgeColor = availabilityColor(availability)
    GameBoostSurfaceCard(
        borderColor = SurfaceTitaniumBorder,
        hudCornerAccent = accentColor,
        modifier = Modifier.testTag(testTagName)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = accentColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = title,
                            tint = accentColor,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusPillBadge(
                text = availability.label,
                color = badgeColor,
                showDot = availability == CapabilityAvailability.AVAILABLE || availability == CapabilityAvailability.LIMITED
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            content()
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = GlassSteel.copy(alpha = 0.9f),
            border = BorderStroke(1.dp, SurfaceTitaniumBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MetallicSilverMuted,
                    modifier = Modifier.size(14.dp).padding(top = 2.dp)
                )
                Text(
                    text = honestNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun RamIntelligenceCard(ram: RamIntelligence) {
    DeviceIqDomainCard(
        title = stringResource(R.string.device_iq_card_ram_title),
        icon = Icons.Default.Memory,
        availability = ram.availability,
        honestNote = ram.honestNote,
        testTagName = "device_iq_card_ram",
        accentColor = ZeroXAccentBright
    ) {
        IqSpecRow("Total Physical RAM", String.format(Locale.US, "%.1f GB", ram.totalRamGb))
        IqSpecRow("Available RAM Now", String.format(Locale.US, "%.1f GB (%d%% used)", ram.availableRamGb, ram.memoryUsagePercent))
        IqSpecRow("Low-RAM Device Flag", if (ram.isLowRamDevice) "Yes (Android Go / Low-RAM)" else "No (Standard)")
        IqSpecRow("Memory Pressure", ram.pressureClassification, highlight = ram.isLowMemory)
        IqSpecRow("App Memory Class", "${ram.memoryClassMb} MB (Large ${ram.largeMemoryClassMb} MB)")
        Text(
            text = ram.backgroundWorkloadAdvice,
            style = MaterialTheme.typography.bodySmall,
            color = MetallicSilverMuted
        )
    }
}

@Composable
private fun CpuSocIntelligenceCard(cpu: CpuSocIntelligence) {
    DeviceIqDomainCard(
        title = stringResource(R.string.device_iq_card_cpu_title),
        icon = Icons.Default.DeveloperBoard,
        availability = cpu.availability,
        honestNote = cpu.honestNote,
        testTagName = "device_iq_card_cpu",
        accentColor = MetallicSilver
    ) {
        IqSpecRow("SoC", "${cpu.socManufacturer} ${cpu.socModel}")
        IqSpecRow("ABIs & Architecture", "${if (cpu.is64Bit) "64-bit" else "32-bit"} (${cpu.supportedAbis.joinToString()})")
        IqSpecRow("CPU Cores", "${cpu.onlineCores}/${cpu.logicalCores} logical cores")
        IqSpecRow(
            "CPU Frequency Nodes",
            if (cpu.cpuFrequencyInfoAvailable) {
                cpu.peakReadableMaxMhz?.let { "Readable (Peak ${it} MHz)" } ?: "Readable (${cpu.frequencyAccessStatus.label})"
            } else {
                "Unavailable (${cpu.frequencyAccessStatus.label})"
            },
            highlight = !cpu.cpuFrequencyInfoAvailable
        )
        if (cpu.clustersSummary.isNotEmpty()) {
            cpu.clustersSummary.take(4).forEach { line ->
                Text(
                    text = "• $line",
                    style = TelemetryMonoStyle.copy(fontSize = 11.sp),
                    color = MetallicSilverMuted
                )
            }
        }
        IqSpecRow(
            "ADPF CPU Headroom",
            if (cpu.adpfHeadroomSupported && cpu.adpfHeadroomPercent != null) {
                "${cpu.adpfHeadroomPercent.toInt()}% supported"
            } else if (cpu.adpfHeadroomSupported) {
                "API Supported"
            } else {
                "Unavailable (Requires Android 16+ HAL)"
            }
        )
    }
}

@Composable
private fun GpuIntelligenceCard(gpu: GpuIntelligence) {
    DeviceIqDomainCard(
        title = stringResource(R.string.device_iq_card_gpu_title),
        icon = Icons.Default.GraphicEq,
        availability = gpu.availability,
        honestNote = gpu.honestNote,
        testTagName = "device_iq_card_gpu",
        accentColor = ZeroXAccentSoft
    ) {
        IqSpecRow("GPU Renderer", gpu.glRenderer ?: "Not Measurable")
        IqSpecRow("GPU Vendor", gpu.glVendor ?: "Not Measurable")
        IqSpecRow("OpenGL ES Version", gpu.glVersion ?: "Unavailable")
        IqSpecRow("GPU Family & Tier", "${gpu.gpuFamily.displayName} · ${gpu.gpuTier.displayName}")
    }
}

@Composable
private fun VulkanIntelligenceCard(vulkan: VulkanIntelligence) {
    DeviceIqDomainCard(
        title = stringResource(R.string.device_iq_card_vulkan_title),
        icon = Icons.Default.Layers,
        availability = vulkan.availability,
        honestNote = vulkan.honestNote,
        testTagName = "device_iq_card_vulkan",
        accentColor = NeonCyan
    ) {
        IqSpecRow("Vulkan Support", if (vulkan.isSupported) "Supported" else "Not Supported")
        IqSpecRow("Hardware Level", vulkan.hardwareLevelLabel)
        IqSpecRow("Reported Version", vulkan.versionFormatted ?: vulkan.statusLabel)
    }
}

@Composable
private fun DisplayIntelligenceCard(display: DisplayIntelligence) {
    DeviceIqDomainCard(
        title = stringResource(R.string.device_iq_card_display_title),
        icon = Icons.Default.Smartphone,
        availability = display.availability,
        honestNote = display.honestNote,
        testTagName = "device_iq_card_display",
        accentColor = MetallicSilver
    ) {
        IqSpecRow("Current / Max Refresh", "${display.currentRefreshRateHz.toInt()} Hz / ${display.maxRefreshRateHz.toInt()} Hz")
        IqSpecRow("Supported Refresh Modes", display.supportedRefreshRates.joinToString(" / ") { "${it.toInt()}Hz" })
        IqSpecRow("Resolution", display.resolutionPx)
        if (display.densityDpi != null) {
            IqSpecRow("Density", "${display.densityDpi} DPI (${display.densityCategory.orEmpty()})")
        }
        IqSpecRow("HDR & Wide Color", if (display.hdrSupported) display.hdrTypes.joinToString().ifBlank { "HDR Supported" } else "Standard Dynamic Range (SDR)")
    }
}

@Composable
private fun StorageIntelligenceCard(storage: StorageIntelligence) {
    DeviceIqDomainCard(
        title = stringResource(R.string.device_iq_card_storage_title),
        icon = Icons.Default.Storage,
        availability = storage.availability,
        honestNote = storage.honestNote,
        testTagName = "device_iq_card_storage",
        accentColor = NeonOrange
    ) {
        IqSpecRow("Internal Storage", String.format(Locale.US, "%.1f GB total", storage.totalStorageGb))
        IqSpecRow("Available Space", String.format(Locale.US, "%.1f GB free (%d%% used)", storage.availableStorageGb, storage.usagePercent), highlight = storage.lowStorageRisk)
        IqSpecRow("Headroom Status", storage.headroomCategory, highlight = storage.lowStorageRisk)
    }
}

@Composable
private fun ThermalIntelligenceCard(thermal: ThermalIntelligence) {
    DeviceIqDomainCard(
        title = stringResource(R.string.device_iq_card_thermal_title),
        icon = Icons.Default.Thermostat,
        availability = thermal.availability,
        honestNote = thermal.honestNote,
        testTagName = "device_iq_card_thermal",
        accentColor = if (thermal.thermalStatusCode >= 2) NeonRed else NeonGreen
    ) {
        IqSpecRow("OS Thermal Status", if (thermal.isEventDrivenSupported) thermal.thermalStatusLabel else "Unavailable (Requires Android 10+)")
        IqSpecRow(
            "Thermal Headroom",
            if (thermal.isThermalHeadroomSupported && thermal.thermalHeadroom >= 0f) {
                String.format(Locale.US, "%.2f (%.0f%%)", thermal.thermalHeadroom, (thermal.thermalHeadroom * 100f).coerceIn(0f, 100f))
            } else {
                "Not Measurable / HAL Unavailable"
            }
        )
        IqSpecRow(
            "Battery Sensor (Chassis)",
            if (thermal.batteryTempC > 0f) {
                String.format(Locale.US, "%.1f°C (%s)", thermal.batteryTempC, thermal.batteryTrend.name)
            } else {
                "Unavailable"
            }
        )
        if (thermal.thermalThresholds.isNotEmpty()) {
            IqSpecRow("OS Headroom Thresholds", thermal.thermalThresholds.joinToString { String.format(Locale.US, "%.2f", it) })
        }
    }
}

@Composable
private fun PlatformOemIntelligenceCard(
    platform: PlatformOemIntelligence,
    context: android.content.Context
) {
    DeviceIqDomainCard(
        title = stringResource(R.string.device_iq_card_platform_title),
        icon = Icons.Default.PhoneAndroid,
        availability = platform.availability,
        honestNote = platform.honestNote,
        testTagName = "device_iq_card_platform",
        accentColor = ZeroXAccentBright
    ) {
        IqSpecRow("Manufacturer & Brand", "${platform.manufacturer} (${platform.brand})")
        IqSpecRow("Android Version & SDK", "Android ${platform.androidVersion} (API ${platform.sdkInt})")
        IqSpecRow("Security Patch", platform.securityPatch)
        IqSpecRow("Android Battery Saver", if (platform.isPowerSaveMode) "ON (Throttling active)" else "OFF", highlight = platform.isPowerSaveMode)

        val availableOems = platform.detectedOemApps.filter { it.isAvailable }
        if (availableOems.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Detected OEM Gaming Hubs",
                style = MaterialTheme.typography.labelMedium,
                color = ZeroXAccentSoft,
                fontWeight = FontWeight.SemiBold
            )
            availableOems.forEach { oem ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(oem.name, style = MaterialTheme.typography.bodySmall, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(oem.packageName, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                    OutlinedButton(
                        onClick = { OemGamingLauncher.launchOemTool(context, oem) },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MetallicSilverBorder),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Open", fontSize = 11.sp, color = MetallicSilver)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceIqUnavailableSignalsCard(signals: List<String>) {
    GameBoostSurfaceCard(
        borderColor = MetallicSilverBorder.copy(alpha = 0.6f),
        modifier = Modifier.testTag("device_iq_unavailable_card")
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.VisibilityOff, contentDescription = null, tint = MetallicSilverMuted, modifier = Modifier.size(18.dp))
            Text(
                text = stringResource(R.string.device_iq_unavailable_signals_title),
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        }
        signals.forEach { item ->
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MetallicSilverMuted)
                )
                Text(text = item, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}

@Composable
private fun DeviceIqRecommendationsCard(recommendations: List<DeviceIqRecommendation>) {
    GameBoostSurfaceCard(
        borderColor = ZeroXAccent.copy(alpha = 0.55f),
        hudCornerAccent = ZeroXAccentBright,
        modifier = Modifier.testTag("device_iq_recommendations_card")
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.TipsAndUpdates, contentDescription = null, tint = ZeroXAccentBright, modifier = Modifier.size(18.dp))
            Text(
                text = stringResource(R.string.device_iq_recommendations_title),
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        }
        recommendations.forEach { rec ->
            val priorityTint = when (rec.priority) {
                "High" -> ZeroXAccentBright
                "Medium" -> NeonOrange
                else -> MetallicSilver
            }
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = GlassSteel.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, SurfaceTitaniumBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = rec.title,
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        StatusPillBadge(text = rec.domain.uppercase(), color = priorityTint, showDot = false)
                    }
                    Text(
                        text = rec.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun IqSpecRow(
    label: String,
    value: String,
    highlight: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MetallicSilverMuted,
            modifier = Modifier.weight(0.95f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = TelemetryMonoStyle.copy(fontSize = 11.5.sp),
            color = if (highlight) NeonOrange else TextPrimary,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1.25f)
        )
    }
}

private fun availabilityColor(availability: CapabilityAvailability): Color = when (availability) {
    CapabilityAvailability.AVAILABLE -> NeonGreen
    CapabilityAvailability.LIMITED -> AmberWarning
    CapabilityAvailability.PERMISSION_REQUIRED -> NeonOrange
    CapabilityAvailability.UNSUPPORTED -> MetallicSilverMuted
    CapabilityAvailability.NOT_MEASURABLE -> TextMuted
    CapabilityAvailability.UNKNOWN -> TextMuted
}
