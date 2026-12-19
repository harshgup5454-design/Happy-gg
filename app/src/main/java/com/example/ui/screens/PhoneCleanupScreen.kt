package com.example.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.GameBoostAppBackground
import com.example.ui.components.GameBoostScreenHeader
import com.example.ui.components.GameBoostSurfaceCard
import com.example.ui.components.StatusPillBadge
import com.example.ui.components.ZeroXGuidanceTips
import com.example.ui.components.ZeroXLayeredMascotPanel
import com.example.ui.components.ZeroXMascotPlacement
import com.example.ui.theme.*
import java.util.Locale

enum class CleanupCategory(val displayName: String, val color: Color, val description: String) {
    SAFE_TO_CONSIDER("SAFE TO CONSIDER", NeonGreen, "Low-risk optional settings or maintenance."),
    KEEP_AS_IT_IS("KEEP AS IT IS", AmberWarning, "Default system configuration; changing may cause issues or offer no benefit."),
    USER_DECISION("USER DECISION", ZeroXAccentSoft, "Depends on personal usage preferences and workflow.")
}

data class CleanupChecklistItem(
    val id: String,
    val title: String,
    val sectionName: String,
    val category: CleanupCategory,
    val whatItDoes: String,
    val whyItMatters: String,
    val recommendedAction: String,
    val possibleDisadvantages: String,
    val status: String,
    val isAvailable: Boolean = true
)

@Composable
fun PhoneCleanupScreen(
    onBackClick: () -> Unit
) {
    var selectedCategoryFilter by remember { mutableStateOf<CleanupCategory?>(null) }
    var expandedItemIds by remember { mutableStateOf(setOf<String>()) }

    val sdkInt = Build.VERSION.SDK_INT

    val allChecklistItems = remember(sdkInt) {
        listOf(
            CleanupChecklistItem(
                id = "dev_dont_keep_activities",
                title = "Don't keep activities",
                sectionName = "Developer Options",
                category = CleanupCategory.KEEP_AS_IT_IS,
                whatItDoes = "Destroys every activity as soon as the user leaves it.",
                whyItMatters = "Enabling it forces apps to restart from scratch every time you switch away, disrupting normal multitasking and increasing battery draw.",
                recommendedAction = "Keep OFF.",
                possibleDisadvantages = "Multitasking becomes sluggish and app reload times increase noticeably.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "dev_background_process_limit",
                title = "Background process limit",
                sectionName = "Developer Options",
                category = CleanupCategory.KEEP_AS_IT_IS,
                whatItDoes = "Restricts how many background processes can run simultaneously.",
                whyItMatters = "Standard limit allows Android to manage task queues smoothly. Restrictive limits force background services to reload constantly.",
                recommendedAction = "Keep Standard limit. Do not recommend restrictive limits.",
                possibleDisadvantages = "Aggressive limits break background notifications, music streaming, and quick app switching.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "dev_animation_scales",
                title = "Window, Transition & Animator Animation Scales",
                sectionName = "Developer Options",
                category = CleanupCategory.USER_DECISION,
                whatItDoes = "Controls the transition and window animation playback speeds (1x, 0.5x, or Off).",
                whyItMatters = "Reducing animation scales to 0.5x makes screen navigation feel faster and more snappy.",
                recommendedAction = "Optional adjustment to 0.5x for faster-feeling navigation, or keep 1x for smooth default motion.",
                possibleDisadvantages = "Animations may feel abrupt or overly rapid if turned completely off.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "dev_force_4x_msaa",
                title = "Force 4x MSAA",
                sectionName = "Developer Options",
                category = CleanupCategory.KEEP_AS_IT_IS,
                whatItDoes = "Forces multi-sample anti-aliasing in OpenGL ES 2.0 apps.",
                whyItMatters = "Increases GPU workload and battery heat for marginal visual gains in older apps.",
                recommendedAction = "Keep OFF unless there is a specific justified game compatibility reason.",
                possibleDisadvantages = "Higher GPU load, faster battery drain, and thermal throttling.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "dev_disable_hw_overlays",
                title = "Disable HW overlays",
                sectionName = "Developer Options",
                category = CleanupCategory.KEEP_AS_IT_IS,
                whatItDoes = "Forces all rendering through the GPU instead of hardware overlay screen compositing.",
                whyItMatters = "Increases GPU power consumption and heat generation.",
                recommendedAction = "Keep OFF by default.",
                possibleDisadvantages = "Increased power consumption and potential UI rendering lag.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "dev_usb_wireless_debugging",
                title = "USB & Wireless Debugging",
                sectionName = "Developer Options",
                category = CleanupCategory.SAFE_TO_CONSIDER,
                whatItDoes = "Allows remote or wired debugging bridges to connect to Android ADB.",
                whyItMatters = "Leaving debugging active when not developing introduces unnecessary security exposure.",
                recommendedAction = "Keep OFF when not needed for development.",
                possibleDisadvantages = "Requires re-enabling if you connect an IDE or debugging tool later.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "dev_oem_unlocking",
                title = "OEM unlocking",
                sectionName = "Developer Options",
                category = CleanupCategory.KEEP_AS_IT_IS,
                whatItDoes = "Permits the bootloader to be unlocked for custom firmware flashing.",
                whyItMatters = "It is not a performance or gaming optimization and lowers device security integrity.",
                recommendedAction = "Keep OFF.",
                possibleDisadvantages = "Enabling it reduces device security and factory protection.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "dev_show_refresh_rate",
                title = "Show refresh rate",
                sectionName = "Developer Options",
                category = CleanupCategory.SAFE_TO_CONSIDER,
                whatItDoes = "Displays an on-screen overlay showing the current display refresh rate.",
                whyItMatters = "Useful diagnostic tool for verifying display mode switches during gaming or video playback.",
                recommendedAction = "Diagnostic only; disable when not needed.",
                possibleDisadvantages = "Persistent on-screen overlay text.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "dev_gpu_debugging",
                title = "GPU Debugging & Rendering Diagnostics",
                sectionName = "Developer Options",
                category = CleanupCategory.SAFE_TO_CONSIDER,
                whatItDoes = "Profiles GPU rendering times and profiling bars on screen.",
                whyItMatters = "Designed for diagnosing layout rendering bottlenecks, not for permanent performance boosts.",
                recommendedAction = "Use only for diagnosis; keep disabled during normal use.",
                possibleDisadvantages = "Clutters display with diagnostic charts.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "bg_gaming_session_apps",
                title = "Unneeded Background Apps During Gaming",
                sectionName = "Background App Cleanup",
                category = CleanupCategory.USER_DECISION,
                whatItDoes = "Identifies resource-heavy apps running concurrently with your game session.",
                whyItMatters = "Reduces background CPU contention and memory pressure during intensive matches.",
                recommendedAction = "Close heavy media, browser, or social apps before launching demanding games. Never force-stop all apps blindly.",
                possibleDisadvantages = "Closing apps you need right after gaming requires relaunching them.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "bg_sync_downloads",
                title = "Unnecessary Downloads & Cloud Syncing",
                sectionName = "Background App Cleanup",
                category = CleanupCategory.SAFE_TO_CONSIDER,
                whatItDoes = "Background syncing of cloud drives, photo backups, or large file updates.",
                whyItMatters = "Prevents unexpected background network spikes and battery drain during gaming.",
                recommendedAction = "Pause heavy cloud backups and large downloads while playing online games.",
                possibleDisadvantages = "Cloud backups delayed until sync resumes.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "bg_excessive_activity",
                title = "Apps with Excessive Background Activity",
                sectionName = "Background App Cleanup",
                category = CleanupCategory.SAFE_TO_CONSIDER,
                whatItDoes = "Identifies apps continuously waking the CPU or holding wakelocks in the background.",
                whyItMatters = "Stops hidden battery drain and thermal warmth.",
                recommendedAction = "Restrict background battery usage in Android App Settings for rogue apps.",
                possibleDisadvantages = "Restricted apps may not update data instantly when closed.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "bg_notifications",
                title = "Unnecessary App Notifications",
                sectionName = "Background App Cleanup",
                category = CleanupCategory.USER_DECISION,
                whatItDoes = "Controls which apps can push alerts to your notification shade.",
                whyItMatters = "Reduces visual distractions and audio interruptions during important tasks or gaming.",
                recommendedAction = "Disable promotional or non-essential app notifications.",
                possibleDisadvantages = "You might miss non-urgent app alerts.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "int_unwanted_notifications",
                title = "Pop-up & Banner Notifications During Games",
                sectionName = "Unnecessary Interruptions",
                category = CleanupCategory.USER_DECISION,
                whatItDoes = "Heads-up notification banners sliding down during full-screen apps.",
                whyItMatters = "Prevents accidental touches and visual obstruction during competitive play.",
                recommendedAction = "Ask before changing DND or notification settings; enable Game Mode notification blocking.",
                possibleDisadvantages = "Chat previews hidden until you open the messaging app.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "int_vibration_sound",
                title = "Unnecessary Haptic Feedback & Sound Interruptions",
                sectionName = "Unnecessary Interruptions",
                category = CleanupCategory.USER_DECISION,
                whatItDoes = "Haptic motor vibrations and background notification sounds.",
                whyItMatters = "Enhances focus and eliminates distracting motor buzzes.",
                recommendedAction = "Adjust haptic intensity or enable silent mode when desired.",
                possibleDisadvantages = "Loss of tactile feedback on keystrokes or UI taps.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "int_auto_rotate",
                title = "Auto-Rotate When Not Required",
                sectionName = "Unnecessary Interruptions",
                category = CleanupCategory.USER_DECISION,
                whatItDoes = "Automatically adjusts screen orientation based on device physical tilt.",
                whyItMatters = "Prevents accidental screen rotation when lying down or holding the phone sideways.",
                recommendedAction = "Lock screen orientation when reading or playing in fixed landscape/portrait.",
                possibleDisadvantages = "Manual rotation needed when turning the phone.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "int_screen_wakeups",
                title = "Unnecessary Screen Wake-ups",
                sectionName = "Unnecessary Interruptions",
                category = CleanupCategory.SAFE_TO_CONSIDER,
                whatItDoes = "Waking the display for every incoming notification.",
                whyItMatters = "Saves battery life and prevents accidental pocket touches.",
                recommendedAction = "Disable lock screen wake-ups for low-priority apps.",
                possibleDisadvantages = "Must check phone to see notification details.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "maint_free_storage",
                title = "Maintaining Reasonable Free Storage",
                sectionName = "Storage & Maintenance",
                category = CleanupCategory.SAFE_TO_CONSIDER,
                whatItDoes = "Keeping at least 10-15% free internal storage space.",
                whyItMatters = "Flash storage requires free blocks for wear-leveling, virtual memory paging, and fast file writes.",
                recommendedAction = "Keep reasonable free storage space. Never recommend clearing all app data or deleting vital files.",
                possibleDisadvantages = "Requires moving or deleting old media.",
                status = "Automatic & Manual"
            ),
            CleanupChecklistItem(
                id = "maint_unused_apps",
                title = "Removing Unused Apps & Downloaded Files",
                sectionName = "Storage & Maintenance",
                category = CleanupCategory.USER_DECISION,
                whatItDoes = "Uninstalling apps you haven't opened in months and deleting old installer files.",
                whyItMatters = "Clears clutter, background services, and storage space.",
                recommendedAction = "Review and uninstall unused apps.",
                possibleDisadvantages = "Must re-download if needed later.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "maint_app_cache",
                title = "Clearing Individual App Cache",
                sectionName = "Storage & Maintenance",
                category = CleanupCategory.USER_DECISION,
                whatItDoes = "Clearing temporary cached data for bloated apps.",
                whyItMatters = "Recovers storage space without losing login sessions or user data.",
                recommendedAction = "Clear an individual app's cache only when appropriate.",
                possibleDisadvantages = "App may take a fraction of a second longer to load cached assets.",
                status = "Manual Check"
            ),
            CleanupChecklistItem(
                id = "maint_device_restart",
                title = "Occasional Device Restart",
                sectionName = "Storage & Maintenance",
                category = CleanupCategory.SAFE_TO_CONSIDER,
                whatItDoes = "Rebooting the phone to clear transient system state and memory leaks.",
                whyItMatters = "Restores peak responsiveness if the phone is behaving unusually after long uptimes.",
                recommendedAction = "Restart the phone occasionally when sluggish.",
                possibleDisadvantages = "Brief reboot downtime.",
                status = "Manual Check"
            )
        )
    }

    val filteredItems = remember(allChecklistItems, selectedCategoryFilter) {
        if (selectedCategoryFilter == null) allChecklistItems
        else allChecklistItems.filter { it.category == selectedCategoryFilter }
    }

    GameBoostAppBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // Fixed top bar with back button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("phone_cleanup_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
                Text(
                    text = "Clean Up Your Phone",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.size(48.dp))
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("phone_cleanup_lazy_column"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    GameBoostScreenHeader(
                        title = "Performance Cleanup Guide",
                        subtitle = "Safe recommendations for smoothness, battery life & gaming",
                        icon = Icons.Default.CleaningServices,
                        iconTint = ZeroXEmeraldBright
                    )
                }

                item {
                    ZeroXLayeredMascotPanel(
                        eyebrow = "Cleanup guide",
                        title = "Keep things light and snappy",
                        message = "No gimmicky RAM killers here — just practical Android tips to clear heavy cache and free up space safely.",
                        placement = ZeroXMascotPlacement.RIGHT_SHOULDER_POP,
                        accentColor = ZeroXEmeraldBright,
                        secondaryAccent = ZeroXAmberBright,
                        dismissibleKey = ZeroXGuidanceTips.KEY_CLEANUP,
                        testTagName = "mascot_guidance_phone_cleanup"
                    )
                }

                item {
                    GameBoostSurfaceCard(
                        containerColor = SurfaceTitanium,
                        borderColor = SurfaceTitaniumBorderBright,
                        hudCornerAccent = ZeroXAccentBright
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = ZeroXAccentBright,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "How Android Manages Memory",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "Android manages memory automatically. Repeatedly closing all apps in a task killer can actually make performance and battery life worse because apps must cold-start from storage, consuming more CPU cycles and power. ZeroX Boost focuses on removing real bottlenecks without harming normal everyday multitasking.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedCategoryFilter == null,
                            onClick = { selectedCategoryFilter = null },
                            label = { Text("All (${allChecklistItems.size})", fontSize = 12.sp) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        CleanupCategory.values().forEach { cat ->
                            val count = allChecklistItems.count { it.category == cat }
                            FilterChip(
                                selected = selectedCategoryFilter == cat,
                                onClick = { selectedCategoryFilter = if (selectedCategoryFilter == cat) null else cat },
                                label = { Text("${cat.displayName} ($count)", fontSize = 12.sp) },
                                modifier = Modifier.heightIn(min = 48.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = cat.color.copy(alpha = 0.2f),
                                    selectedLabelColor = cat.color
                                )
                            )
                        }
                    }
                }

                items(filteredItems, key = { it.id }) { item ->
                    val isExpanded = expandedItemIds.contains(item.id)
                    CleanupChecklistCard(
                        item = item,
                        isExpanded = isExpanded,
                        onToggleExpand = {
                            expandedItemIds = if (isExpanded) {
                                expandedItemIds - item.id
                            } else {
                                expandedItemIds + item.id
                            }
                        }
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun CleanupChecklistCard(
    item: CleanupChecklistItem,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit
) {
    GameBoostSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cleanup_item_${item.id}"),
        borderColor = item.category.color.copy(alpha = 0.45f),
        hudCornerAccent = item.category.color
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${item.sectionName} · Status: ${item.status}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                StatusPillBadge(
                    text = item.category.displayName,
                    color = item.category.color,
                    showDot = false
                )
            }

            Text(
                text = item.whatItDoes,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onToggleExpand)
                    .testTag("cleanup_toggle_${item.id}"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isExpanded) "Hide details & guidance" else "View why it matters & recommended action",
                    style = MaterialTheme.typography.labelSmall,
                    color = ZeroXAccentSoft,
                    fontWeight = FontWeight.SemiBold
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = ZeroXAccentSoft,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HorizontalDivider(color = SurfaceTitaniumBorder.copy(alpha = 0.7f))
                    CleanupDetailRow(label = "Why It Matters", text = item.whyItMatters, color = TextPrimary)
                    CleanupDetailRow(label = "Recommended Action", text = item.recommendedAction, color = NeonGreen)
                    CleanupDetailRow(label = "Possible Disadvantages", text = item.possibleDisadvantages, color = AmberWarning)
                }
            }
        }
    }
}

@Composable
private fun CleanupDetailRow(label: String, text: String, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label.uppercase(Locale.US),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MetallicSilver,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = color
        )
    }
}
