package com.example.ui.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.DeviceStats
import com.example.data.ProfileType
import com.example.ui.components.*
import com.example.ui.theme.*
import java.util.Locale

data class PlayerProfileInfo(
    val username: String = "ZeroX Player",
    val handle: String = "#ZX01",
    val tagline: String = "Tactical mobile gaming profile"
)

object ProfilePreferences {
    private const val PREFS_NAME = "zerox_player_profile_prefs"
    private const val KEY_USERNAME = "player_username"
    private const val KEY_HANDLE = "player_handle"
    private const val KEY_TAGLINE = "player_tagline"

    fun load(context: Context): PlayerProfileInfo {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return PlayerProfileInfo(
            username = prefs.getString(KEY_USERNAME, "ZeroX Player").orEmpty().ifBlank { "ZeroX Player" },
            handle = prefs.getString(KEY_HANDLE, "#ZX01").orEmpty().ifBlank { "#ZX01" },
            tagline = prefs.getString(KEY_TAGLINE, "Tactical mobile gaming profile")
                .orEmpty()
                .ifBlank { "Tactical mobile gaming profile" }
        )
    }

    fun save(context: Context, info: PlayerProfileInfo) {
        val normalizedUsername = info.username.trim().ifBlank { "ZeroX Player" }
        val rawHandle = info.handle.trim().ifBlank { "#ZX01" }
        val normalizedHandle = if (rawHandle.startsWith("#")) rawHandle else "#$rawHandle"
        val normalizedTagline = info.tagline.trim().ifBlank { "Tactical mobile gaming profile" }

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USERNAME, normalizedUsername)
            .putString(KEY_HANDLE, normalizedHandle)
            .putString(KEY_TAGLINE, normalizedTagline)
            .apply()
    }
}

@Composable
fun ProfileScreen(
    deviceStats: DeviceStats = DeviceStats(),
    activeProfile: ProfileType = ProfileType.BALANCED,
    savedGamesCount: Int = 0,
    recordedSessionsCount: Int = 0,
    isPremium: Boolean = false,
    onBackClick: () -> Unit = {},
    onOpenPremium: () -> Unit = {},
    onOpenSettings: () -> Unit = {}
) {
    BackHandler { onBackClick() }

    val context = LocalContext.current
    var profileInfo by remember { mutableStateOf(ProfilePreferences.load(context)) }
    var showEditDialog by remember { mutableStateOf(false) }

    val avatarInitials = remember(profileInfo.username) {
        profileInfo.username
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifBlank { "ZX" }
    }

    GameBoostAppBackground {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("profile_screen_lazy_column"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                ProfileHeroBannerCard(
                    profileInfo = profileInfo,
                    avatarInitials = avatarInitials,
                    activeProfile = activeProfile,
                    savedGamesCount = savedGamesCount,
                    recordedSessionsCount = recordedSessionsCount,
                    isPremium = isPremium,
                    onBackClick = onBackClick,
                    onEditClick = { showEditDialog = true }
                )
            }

            item {
                SectionLabel(
                    text = stringResource(R.string.profile_section_rig),
                    accentColor = ZeroXAccentBright
                )
            }

            item {
                GameBoostSurfaceCard(
                    modifier = Modifier.testTag("profile_device_details_card"),
                    hudCornerAccent = ZeroXAccent.copy(alpha = 0.55f),
                    contentPadding = PaddingValues(16.dp)
                ) {
                    ProfileDetailRow(
                        icon = Icons.Default.PhoneAndroid,
                        tint = MetallicSilver,
                        label = stringResource(R.string.profile_device_label),
                        value = deviceStats.deviceModel.ifBlank { "Android Device" }
                    )
                    HorizontalDivider(color = SurfaceTitaniumBorder)
                    ProfileDetailRow(
                        icon = Icons.Default.Speed,
                        tint = ZeroXAccentBright,
                        label = stringResource(R.string.profile_refresh_label),
                        value = if (deviceStats.displayRefreshRate > 0f) {
                            "${deviceStats.displayRefreshRate.toInt()} Hz"
                        } else {
                            "Unavailable"
                        }
                    )
                    HorizontalDivider(color = SurfaceTitaniumBorder)
                    ProfileDetailRow(
                        icon = Icons.Default.Memory,
                        tint = ZeroXAccentSoft,
                        label = stringResource(R.string.profile_memory_label),
                        value = if (deviceStats.totalMemoryGb > 0f) {
                            String.format(
                                Locale.US,
                                "%.1f / %.1f GB free",
                                deviceStats.availableMemoryGb,
                                deviceStats.totalMemoryGb
                            )
                        } else {
                            "Unavailable"
                        }
                    )
                    HorizontalDivider(color = SurfaceTitaniumBorder)
                    ProfileDetailRow(
                        icon = Icons.Default.Tune,
                        tint = NeonGreen,
                        label = stringResource(R.string.profile_mode_label),
                        value = activeProfile.displayName
                    )
                }
            }

            item {
                SectionLabel(
                    text = stringResource(R.string.profile_section_account),
                    accentColor = MetallicSilver
                )
            }

            item {
                GameBoostSurfaceCard(
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showEditDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("profile_edit_details_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, ZeroXAccent.copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = null,
                                tint = ZeroXAccentBright,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.profile_edit_action),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenPremium,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("profile_membership_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AmberWarning)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stars,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isPremium) "Pro Active" else "ZeroX Pro",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("profile_settings_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = null,
                            tint = MetallicSilver,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.profile_open_settings),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }

    if (showEditDialog) {
        EditPlayerProfileDialog(
            initial = profileInfo,
            onDismiss = { showEditDialog = false },
            onSave = { updated ->
                ProfilePreferences.save(context, updated)
                profileInfo = ProfilePreferences.load(context)
                showEditDialog = false
            }
        )
    }
}

@Composable
private fun ProfileHeroBannerCard(
    profileInfo: PlayerProfileInfo,
    avatarInitials: String,
    activeProfile: ProfileType,
    savedGamesCount: Int,
    recordedSessionsCount: Int,
    isPremium: Boolean,
    onBackClick: () -> Unit,
    onEditClick: () -> Unit
) {
    val cardShape = RoundedCornerShape(20.dp)
    val bannerTopShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("profile_cover_card"),
        shape = cardShape,
        color = SurfaceTitanium,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    ZeroXAccent.copy(alpha = 0.55f),
                    SurfaceTitaniumBorderBright.copy(alpha = 0.70f),
                    SurfaceTitaniumBorder
                )
            )
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Wide responsive cover banner behind profile avatar and username
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(bannerTopShape)
            ) {
                val bannerHeight = (maxWidth * 0.54f).coerceIn(184.dp, 248.dp)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(bannerHeight)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_profile_banner),
                        contentDescription = stringResource(R.string.profile_banner_cd),
                        contentScale = ContentScale.Crop,
                        alignment = BiasAlignment(0f, -0.55f),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("profile_cover_banner_image")
                    )

                    // Subtle dark gradient near the bottom for crisp avatar & username legibility
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    0.0f to CanvasMidnightDeep.copy(alpha = 0.18f),
                                    0.40f to Color.Transparent,
                                    0.70f to SurfaceTitanium.copy(alpha = 0.72f),
                                    1.0f to SurfaceTitanium
                                )
                            )
                    )

                    // Subtle side vignette behind left-aligned avatar/name
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to CanvasMidnightDeep.copy(alpha = 0.52f),
                                    0.58f to Color.Transparent,
                                    1.0f to Color.Transparent
                                )
                            )
                    )

                    // Top bar actions over banner
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp)
                            .align(Alignment.TopCenter),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CanvasMidnightDeep.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = onBackClick)
                                .testTag("profile_back_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = TextPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CanvasMidnightDeep.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, ZeroXAccent.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = onEditClick)
                                .testTag("profile_edit_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = stringResource(R.string.profile_edit_action),
                                    tint = TextPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    // Avatar & username anchored over the dark bottom scrim of the banner
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier
                                .size(64.dp)
                                .testTag("profile_avatar"),
                            shape = CircleShape,
                            color = CanvasMidnightDeep,
                            border = BorderStroke(
                                width = 2.dp,
                                brush = Brush.linearGradient(
                                    colors = listOf(ZeroXAccentBright, ZeroXAccentDeep)
                                )
                            )
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.radialGradient(
                                            colors = listOf(
                                                ZeroXAccent.copy(alpha = 0.24f),
                                                CanvasMidnightDeep
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = avatarInitials,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.8.sp
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = profileInfo.username,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .testTag("profile_username")
                                )
                                Text(
                                    text = profileInfo.handle,
                                    style = TelemetryMonoStyle.copy(fontSize = 12.sp),
                                    color = ZeroXAccentSoft,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusPillBadge(
                                    text = if (isPremium) "PRO" else "FREE",
                                    color = if (isPremium) AmberWarning else ZeroXAccentBright,
                                    showDot = true
                                )
                                StatusPillBadge(
                                    text = activeProfile.displayName,
                                    color = MetallicSilver,
                                    showDot = false
                                )
                            }
                        }
                    }
                }
            }

            // Profile details strictly below the banner
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceTitanium)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("profile_details_below_banner"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = profileInfo.tagline,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("profile_tagline")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ProfileStatTile(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.profile_stat_games),
                        value = savedGamesCount.toString(),
                        accent = ZeroXAccentBright
                    )
                    ProfileStatTile(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.profile_stat_sessions),
                        value = recordedSessionsCount.toString(),
                        accent = MetallicSilver
                    )
                    ProfileStatTile(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.profile_stat_tier),
                        value = if (isPremium) "Pro" else "Free",
                        accent = if (isPremium) AmberWarning else TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileStatTile(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    accent: Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = GlassSteel,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = TelemetryMonoStyle.copy(fontSize = 15.sp),
                color = accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ProfileDetailRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun EditPlayerProfileDialog(
    initial: PlayerProfileInfo,
    onDismiss: () -> Unit,
    onSave: (PlayerProfileInfo) -> Unit
) {
    var username by remember(initial) { mutableStateOf(initial.username) }
    var handle by remember(initial) { mutableStateOf(initial.handle) }
    var tagline by remember(initial) { mutableStateOf(initial.tagline) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceTitaniumElevated,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text(
                text = stringResource(R.string.profile_edit_action),
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = username,
                    onValueChange = { if (it.length <= 24) username = it },
                    label = { Text("Username") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_edit_username_input")
                )
                OutlinedTextField(
                    value = handle,
                    onValueChange = { if (it.length <= 10) handle = it },
                    label = { Text("Tag") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_edit_handle_input")
                )
                OutlinedTextField(
                    value = tagline,
                    onValueChange = { if (it.length <= 64) tagline = it },
                    label = { Text("Bio") },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_edit_tagline_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        PlayerProfileInfo(
                            username = username,
                            handle = handle,
                            tagline = tagline
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("profile_edit_save_button")
            ) {
                Text("Save", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
