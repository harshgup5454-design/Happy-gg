package com.example.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ads.*
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun GamingSpaceScreen(
    profiles: List<GameProfile>,
    deviceStats: DeviceStats,
    isBenchmarking: Boolean,
    benchmarkSeconds: Int,
    benchmarkSessions: List<BenchmarkSessionReport>,
    installedApps: List<InstalledAppItem>,
    isLoadingApps: Boolean,
    isPremium: Boolean = false,
    isAutopilotActive: Boolean = false,
    thermalSeverity: ProtectionSeverity = ProtectionSeverity.SAFE,
    adManager: AdManager = GoogleAdMobManager,
    onRefreshApps: () -> Unit,
    onAddGameToVault: (String, String) -> Unit,
    onRemoveGameFromVault: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onUpdateFullProfile: (GameProfile) -> Unit,
    onRestorePreviousProfile: (String) -> Unit = {},
    onDeleteProfilePermanently: (String) -> Unit = {},
    onLaunchGame: (GameProfile, Boolean) -> Boolean,
    onStopSession: () -> Unit,
    onOpenSidebarPreview: () -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(0) } // 0 = Vault, 1 = Guides, 2 = Sessions
    var vaultSearchQuery by remember { mutableStateOf("") }
    var favoritesOnly by remember { mutableStateOf(false) }
    var showAddGameDialog by remember { mutableStateOf(false) }
    var tuningProfile by remember { mutableStateOf<GameProfile?>(null) }
    var autoTrackOnLaunch by remember { mutableStateOf(true) }
    var notInstalledMessage by remember { mutableStateOf<String?>(null) }

    val vaultGames = remember(profiles) { profiles.filter { it.isInLibrary } }
    val filteredVaultGames = remember(vaultGames, vaultSearchQuery, favoritesOnly) {
        vaultGames.filter { game ->
            val matchesQuery = vaultSearchQuery.isBlank() ||
                game.name.contains(vaultSearchQuery, ignoreCase = true) ||
                game.packageName.contains(vaultSearchQuery, ignoreCase = true)
            val matchesFav = !favoritesOnly || game.isFavorite
            matchesQuery && matchesFav
        }
    }

    val adState by adManager.adState.collectAsState()
    val spaceVisibility = AdVisibilityContext(
        location = AdScreenLocation.GAME_SPACE,
        isGamingSessionActive = isBenchmarking || isAutopilotActive,
        isAutopilotSessionActive = isAutopilotActive,
        isBenchmarking = isBenchmarking,
        isPermissionOrLoadingActive = isLoadingApps,
        thermalSeverity = thermalSeverity
    )
    val shouldShowSpaceBanner = remember(adState, spaceVisibility) {
        adManager.canDisplayAds(spaceVisibility)
    }

    GameBoostAppBackground {
        Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .testTag("game_space_lazy_column"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {

            // Minimal Header
            item {
                GameBoostScreenHeader(
                    title = "Gaming Space",
                    subtitle = "Game library and quick launch",
                    icon = Icons.Default.SportsEsports,
                    iconTint = ZeroXAccentBright,
                    trailingContent = {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceTitaniumElevated,
                            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = onOpenSidebarPreview)
                                .testTag("game_space_sidebar_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Layers,
                                    contentDescription = "Sidebar Preview",
                                    tint = TextPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                )
            }

            // Official ZeroX Mascot Guidance
            item {
                ZeroXMascotGuidanceCard(
                    screenKey = ZeroXGuidanceTips.KEY_GAME_LIBRARY,
                    title = "Your Game Library",
                    message = "All your saved games live in this fixed 2-column grid — tap any card to tune settings or launch.",
                    accentColor = ZeroXCyan
                )
            }

            // Gaming Hub visual banner using Artwork B (Red & black gaming character)
            item {
                GameBoostHeroCard(
                    accentStart = ZeroXAccentBright,
                    accentEnd = ZeroXCyan,
                    cornerRadius = 18.dp,
                    backgroundResId = ZeroXArtworkRegistry.HUNTER_PROMO,
                    rightAlignedArtwork = true,
                    artworkAspectRatio = 0.85f,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                    contentSpacing = 6.dp,
                    modifier = Modifier.testTag("game_space_arena_banner")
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
                            StatusPillBadge(
                                text = "${vaultGames.size} TITLES",
                                color = ZeroXCyan,
                                showDot = true
                            )
                            Text(
                                text = "Game Library",
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Fixed 2-column artwork grid — zero sliding",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Show live timer strip only when a session is actively recording
            if (isBenchmarking) {
                item {
                    GameBoostSurfaceCard(
                        borderColor = NeonRed.copy(alpha = 0.45f),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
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
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(NeonRed)
                                )
                                Text(
                                    text = "Live • ${
                                        String.format(
                                            Locale.US,
                                            "%02d:%02d",
                                            benchmarkSeconds / 60,
                                            benchmarkSeconds % 60
                                        )
                                    }",
                                    style = TelemetryMonoStyle.copy(fontSize = 13.sp),
                                    color = TextPrimary
                                )
                            }
                            Button(
                                onClick = onStopSession,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = NeonRed.copy(alpha = 0.16f)),
                                border = BorderStroke(1.dp, NeonRed.copy(alpha = 0.45f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    "Stop",
                                    color = NeonRed,
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // Segmented Tabs
            item {
                ZeroXSegmentedControl(
                    options = listOf(
                        0 to "Library (${vaultGames.size})",
                        1 to "Guides",
                        2 to "Sessions (${benchmarkSessions.size})"
                    ),
                    selected = selectedTab,
                    onSelect = { selectedTab = it },
                    accentColor = ZeroXAccentBright
                )
            }

            if (!notInstalledMessage.isNullOrBlank()) {
                item {
                    GameBoostErrorBanner(
                        title = "Not Installed",
                        message = notInstalledMessage.orEmpty(),
                        isWarning = true,
                        actionLabel = "Browse",
                        onActionClick = {
                            notInstalledMessage = null
                            onRefreshApps()
                            showAddGameDialog = true
                        },
                        secondaryActionLabel = "Dismiss",
                        onSecondaryActionClick = { notInstalledMessage = null }
                    )
                }
            }

            // Tab Content
            when (selectedTab) {
                0 -> {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Auto-track",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                                Switch(
                                    checked = autoTrackOnLaunch,
                                    onCheckedChange = { autoTrackOnLaunch = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = ZeroXAccent,
                                        uncheckedTrackColor = SurfaceTitaniumVariant
                                    )
                                )
                            }
                            Button(
                                onClick = {
                                    onRefreshApps()
                                    showAddGameDialog = true
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                                border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.50f)),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("game_space_add_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Add Game", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            }
                        }
                    }

                    if (vaultGames.isNotEmpty()) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = vaultSearchQuery,
                                    onValueChange = { vaultSearchQuery = it },
                                    placeholder = {
                                        Text("Search games", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                                    },
                                    trailingIcon = {
                                        if (vaultSearchQuery.isNotEmpty()) {
                                            IconButton(
                                                onClick = { vaultSearchQuery = "" },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(Icons.Default.Close, contentDescription = "Clear search", tint = TextSecondary, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = ZeroXAccentBright,
                                        unfocusedBorderColor = SurfaceTitaniumBorder,
                                        focusedContainerColor = SurfaceTitanium,
                                        unfocusedContainerColor = SurfaceTitanium
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("game_space_search_input")
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = !favoritesOnly,
                                        onClick = { favoritesOnly = false },
                                        label = { Text("All (${vaultGames.size})") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = ZeroXAccent.copy(alpha = 0.22f),
                                            selectedLabelColor = ZeroXAccentSoft
                                        )
                                    )
                                    FilterChip(
                                        selected = favoritesOnly,
                                        onClick = { favoritesOnly = true },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Favorite,
                                                contentDescription = null,
                                                tint = if (favoritesOnly) AmberWarning else TextMuted,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        },
                                        label = { Text("Favorites (${vaultGames.count { it.isFavorite }})") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = ZeroXAccent.copy(alpha = 0.22f),
                                            selectedLabelColor = ZeroXAccentSoft
                                        )
                                    )
                                }
                            }
                        }
                    }

                    if (vaultGames.isEmpty()) {
                        item {
                            GameBoostEmptyState(
                                icon = Icons.Default.SportsEsports,
                                title = "No games added",
                                description = "Add installed games to launch with saved settings.",
                                accentColor = ZeroXAccentBright,
                                actionLabel = "Add Games",
                                onActionClick = {
                                    onRefreshApps()
                                    showAddGameDialog = true
                                }
                            )
                        }
                    } else if (filteredVaultGames.isEmpty()) {
                        item {
                            GameBoostEmptyState(
                                icon = Icons.Default.SearchOff,
                                title = "No matches",
                                description = "",
                                accentColor = ZeroXAccentBright,
                                actionLabel = "Reset",
                                onActionClick = {
                                    vaultSearchQuery = ""
                                    favoritesOnly = false
                                }
                            )
                        }
                    } else {
                        val rows = filteredVaultGames.chunked(2)
                        items(rows, key = { row -> row.joinToString("_") { it.id } }) { rowGames ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("game_space_grid_row"),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowGames.forEach { game ->
                                    GameVaultGridCard(
                                        game = game,
                                        onLaunch = {
                                            val launched = onLaunchGame(game, autoTrackOnLaunch)
                                            if (!launched) {
                                                notInstalledMessage = "${game.name} is not installed on this device."
                                            }
                                        },
                                        onTune = { tuningProfile = game },
                                        onToggleFavorite = { onToggleFavorite(game.id) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (rowGames.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                1 -> {
                    item {
                        SectionLabel(text = "Guides", accentColor = ZeroXAccentBright)
                    }

                    items(profiles.take(5)) { profile ->
                        GameTuningGuideCard(profile = profile)
                    }
                }

                2 -> {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SectionLabel(text = "Sessions", accentColor = MetallicSilver)
                            if (isBenchmarking) {
                                StatusPillBadge(text = "Live", color = NeonRed)
                            }
                        }
                    }

                    if (benchmarkSessions.isEmpty()) {
                        item {
                            GameBoostEmptyState(
                                icon = Icons.Default.Assessment,
                                title = "No sessions",
                                description = "Launch a game with auto-track on.",
                                accentColor = ZeroXAccentBright,
                                actionLabel = "Open Library",
                                onActionClick = { selectedTab = 0 }
                            )
                        }
                    } else {
                        items(benchmarkSessions) { session ->
                            SessionSummaryCard(session = session)
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
            if (shouldShowSpaceBanner) {
                ZeroXAdBannerDock(
                    visibilityContext = spaceVisibility,
                    adManager = adManager,
                    testTagName = "game_space_ad_banner_slot"
                )
            }
        }
    }

    if (showAddGameDialog) {
        AddGameDialog(
            installedApps = installedApps,
            isLoading = isLoadingApps,
            onDismiss = { showAddGameDialog = false },
            onSelectApp = { app ->
                onAddGameToVault(app.appName, app.packageName)
                showAddGameDialog = false
                Toast.makeText(context, "Added ${app.appName} to Gaming Space", Toast.LENGTH_SHORT).show()
            },
            onManualAdd = { customName, customPkg ->
                onAddGameToVault(customName, customPkg)
                showAddGameDialog = false
                Toast.makeText(context, "Added $customName ($customPkg)", Toast.LENGTH_SHORT).show()
            }
        )
    }

    tuningProfile?.let { profile ->
        FullGameProfileDialog(
            profile = profile,
            onDismiss = { tuningProfile = null },
            onDelete = {
                onDeleteProfilePermanently(profile.id)
                tuningProfile = null
                Toast.makeText(context, "Deleted profile ${profile.name}", Toast.LENGTH_SHORT).show()
            },
            onSave = { updated ->
                onUpdateFullProfile(updated)
                tuningProfile = null
                Toast.makeText(context, "Profile updated for ${updated.name}", Toast.LENGTH_SHORT).show()
            }
        )
    }

    notInstalledMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { notInstalledMessage = null },
            containerColor = SurfaceTitaniumElevated,
            title = {
                Text(
                    "App Not Found",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = { notInstalledMessage = null },
                    colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent)
                ) {
                    Text("OK", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}

@Composable
fun HardwareChip(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    sub: String,
    tint: Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = SurfaceTitaniumElevated,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1)
            Text(text = value, style = TelemetryMonoStyle.copy(fontSize = 13.sp), color = tint, maxLines = 1)
            Text(text = sub, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp), color = TextMuted, maxLines = 1)
        }
    }
}

@Composable
fun GameVaultGridCard(
    game: GameProfile,
    onLaunch: () -> Unit,
    onTune: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fallback = remember(game.name, game.packageName) {
        ZeroXArtworkRegistry.resolveFallbackStyle(game.name, game.packageName)
    }
    val hasArtwork = remember(game.name, game.packageName) {
        ZeroXArtworkRegistry.resolveGameBannerResId(game) != null
    }
    val accent = if (hasArtwork) {
        if (game.isFavorite) ZeroXAmberBright else ZeroXCyan
    } else {
        fallback.accent
    }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onTune)
            .testTag("game_vault_grid_card_${game.id}"),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF0C1426),
        border = BorderStroke(
            1.dp,
            if (game.isFavorite) ZeroXAmber.copy(alpha = 0.72f) else accent.copy(alpha = 0.45f)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Unobstructed game banner artwork — zero badges or icons covering game logos
            ZeroXGameArtworkBox(
                name = game.name,
                packageName = game.packageName,
                cornerRadius = 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
            )

            HorizontalDivider(
                thickness = 1.dp,
                color = accent.copy(alpha = 0.28f)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = game.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("game_vault_fav_${game.id}")
                    ) {
                        Icon(
                            imageVector = if (game.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Favorite ${game.name}",
                            tint = if (game.isFavorite) ZeroXAmberBright else TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = accent.copy(alpha = 0.16f),
                        border = BorderStroke(0.8.dp, accent.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = "${game.fpsLock} FPS",
                            color = accent,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (game.isInstalled) ZeroXEmeraldBright else ZeroXAmberBright)
                        )
                        Text(
                            text = game.performanceMode.displayName,
                            color = TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onTune,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Tune", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    Button(
                        onClick = onLaunch,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        modifier = Modifier
                            .weight(1.1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Play", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun GameVaultCard(
    game: GameProfile,
    context: Context,
    onLaunch: () -> Unit,
    onTune: () -> Unit,
    onRestorePrevious: () -> Unit = {},
    onToggleFavorite: () -> Unit,
    onRemove: () -> Unit
) {
    val appIcon by produceState<ImageBitmap?>(
        initialValue = GameSpaceManager.getCachedAppIcon(game.packageName),
        key1 = game.packageName
    ) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                GameSpaceManager.getAppIcon(context, game.packageName)
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitanium,
        border = BorderStroke(
            1.dp,
            if (game.isFavorite) {
                Brush.horizontalGradient(listOf(ZeroXAccentBright.copy(alpha = 0.65f), SurfaceTitaniumBorder))
            } else {
                Brush.verticalGradient(listOf(SurfaceTitaniumBorderBright.copy(alpha = 0.85f), SurfaceTitaniumBorder))
            }
        )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_steel_weave),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.28f)
            )
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            modifier = Modifier.size(52.dp),
                            shape = RoundedCornerShape(13.dp),
                            color = SurfaceTitaniumElevated,
                            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.78f))
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                val renderedAppIcon = appIcon
                                if (renderedAppIcon != null) {
                                    Image(
                                        bitmap = renderedAppIcon,
                                        contentDescription = game.name,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(13.dp))
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.SportsEsports,
                                        contentDescription = game.name,
                                        tint = MetallicSilver,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = game.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusPillBadge(
                                    text = "${game.fpsLock} Target",
                                    color = if (game.isInstalled) ZeroXAccentSoft else NeonOrange,
                                    showDot = false
                                )
                                StatusPillBadge(
                                    text = game.performanceMode.displayName,
                                    color = if (game.isInstalled) MetallicSilver else NeonOrange,
                                    showDot = false
                                )
                            }
                        }
                    }

                    Row {
                        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = if (game.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Favorite",
                                tint = if (game.isFavorite) AmberWarning else TextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Remove",
                                tint = TextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                if (game.customNotes.isNotBlank()) {
                    Text(
                        text = game.customNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onTune,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = GlassSteel.copy(alpha = 0.75f),
                                contentColor = TextPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(15.dp), tint = ZeroXAccentSoft)
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Tune", style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp))
                        }
                        if (game.previousMode != null) {
                            OutlinedButton(
                                onClick = onRestorePrevious,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.History, contentDescription = "Undo profile", modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Undo", style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp))
                            }
                        }
                    }

                    Button(
                        onClick = onLaunch,
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                        border = BorderStroke(0.9.dp, ZeroXAccentBright.copy(alpha = 0.55f)),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Play",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 11.5.sp,
                                letterSpacing = 0.15.sp
                            ),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GameTuningGuideCard(profile: GameProfile) {
    var isExpanded by remember { mutableStateOf(false) }

    GameBoostSurfaceCard(
        containerColor = SurfaceTitanium,
        borderColor = SurfaceTitaniumBorder,
        hudCornerAccent = ZeroXAccentBright.copy(alpha = 0.45f),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = profile.name,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            StatusPillBadge(text = profile.performanceMode.displayName, color = MetallicSilver, showDot = false)
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HardwareChip(
                modifier = Modifier.weight(1f),
                label = "GRAPHICS",
                value = profile.recommendedGraphics,
                sub = "Shadows: ${profile.shadowSetting}",
                tint = TextPrimary
            )
            HardwareChip(
                modifier = Modifier.weight(1f),
                label = "TARGET FPS",
                value = profile.recommendedFpsCap,
                sub = "AA: ${profile.antiAliasing}",
                tint = ZeroXAccentSoft
            )
        }

        AnimatedVisibility(visible = isExpanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HorizontalDivider(color = SurfaceTitaniumBorder)

                Text(text = "Thermal", style = MaterialTheme.typography.labelMedium, color = NeonOrange)
                Text(text = profile.thermalAdvice, style = MaterialTheme.typography.bodySmall, color = TextSecondary)

                Text(text = "Battery", style = MaterialTheme.typography.labelMedium, color = NeonGreen)
                Text(text = profile.batteryAdvice, style = MaterialTheme.typography.bodySmall, color = TextSecondary)

                Text(text = "Network", style = MaterialTheme.typography.labelMedium, color = MetallicSilver)
                Text(text = profile.networkAdvice, style = MaterialTheme.typography.bodySmall, color = TextSecondary)

                Text(text = "Limits", style = MaterialTheme.typography.labelMedium, color = NeonRed)
                Text(text = profile.deviceLimitations, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }

        TextButton(
            onClick = { isExpanded = !isExpanded },
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .heightIn(min = 48.dp)
        ) {
            Icon(
                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = ZeroXAccentSoft,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (isExpanded) "Less" else "Details",
                style = MaterialTheme.typography.labelMedium,
                color = ZeroXAccentSoft
            )
        }
    }
}

@Composable
fun SessionSummaryCard(session: BenchmarkSessionReport) {
    GameBoostSurfaceCard(
        containerColor = SurfaceTitanium,
        borderColor = if (session.throttlingObserved) NeonRed.copy(alpha = 0.45f) else SurfaceTitaniumBorder,
        hudCornerAccent = if (session.throttlingObserved) NeonRed else NeonGreen,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = session.gameTitle,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            StatusPillBadge(
                text = "${session.durationSeconds / 60}m ${session.durationSeconds % 60}s",
                color = TextSecondary,
                showDot = false
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val tempText = if (session.startTempC > 0f && session.peakTempC > 0f) {
                "${session.startTempC}°→${session.peakTempC}°C"
            } else {
                "N/A"
            }
            HardwareChip(
                modifier = Modifier.weight(1f),
                label = "TEMP",
                value = tempText,
                sub = "Sensor",
                tint = if (session.peakTempC >= 40f) NeonOrange else TextPrimary
            )
            HardwareChip(
                modifier = Modifier.weight(1f),
                label = "BATTERY",
                value = "${session.startBatteryLevel}%→${session.endBatteryLevel}%",
                sub = "Delta",
                tint = MetallicSilver
            )
            HardwareChip(
                modifier = Modifier.weight(1f),
                label = "THROTTLE",
                value = if (session.throttlingObserved) "Yes" else "No",
                sub = "Status",
                tint = if (session.throttlingObserved) NeonRed else NeonGreen
            )
        }
    }
}

@Composable
fun AddGameDialog(
    installedApps: List<InstalledAppItem>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onSelectApp: (InstalledAppItem) -> Unit,
    onManualAdd: (String, String) -> Unit = { _, _ -> }
) {
    var searchQuery by remember { mutableStateOf("") }
    var isManualEntry by remember { mutableStateOf(false) }
    var manualName by remember { mutableStateOf("") }
    var manualPackage by remember { mutableStateOf("") }

    val filteredApps = remember(searchQuery, installedApps) {
        if (searchQuery.isBlank()) installedApps
        else installedApps.filter {
            it.appName.contains(searchQuery, ignoreCase = true) ||
                it.packageName.contains(searchQuery, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceTitaniumElevated,
        title = {
            Text("Add Game", style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp, max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !isManualEntry,
                        onClick = { isManualEntry = false },
                        label = { Text("Installed (${installedApps.size})", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = isManualEntry,
                        onClick = { isManualEntry = true },
                        label = { Text("Manual", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (isManualEntry) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = manualName,
                            onValueChange = { manualName = it },
                            label = { Text("Title", fontSize = 11.sp) },
                            placeholder = { Text("e.g. Free Fire MAX", fontSize = 11.sp) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = manualPackage,
                            onValueChange = { manualPackage = it },
                            label = { Text("Package", fontSize = 11.sp) },
                            placeholder = { Text("e.g. com.dts.freefiremax", fontSize = 11.sp) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        PrimaryGradientButton(
                            text = "Add to Vault",
                            enabled = manualPackage.contains("."),
                            onClick = {
                                if (manualPackage.isNotBlank()) {
                                    onManualAdd(manualName.ifBlank { manualPackage.substringAfterLast('.') }, manualPackage)
                                }
                            }
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search apps", color = TextMuted, fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ZeroXAccent,
                            unfocusedBorderColor = SurfaceTitaniumBorder
                        ),
                        singleLine = true
                    )

                    if (isLoading) {
                        GameBoostLoadingSkeleton(
                            itemCount = 3,
                            statusLabel = "Scanning installed apps..."
                        )
                    } else if (filteredApps.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                        ) {
                            GameBoostEmptyState(
                                icon = Icons.Default.SearchOff,
                                title = "No apps found",
                                description = "",
                                accentColor = ZeroXAccentBright,
                                actionLabel = "Use Manual Package",
                                onActionClick = { isManualEntry = true },
                                secondaryActionLabel = if (searchQuery.isNotBlank()) "Clear Search" else null,
                                onSecondaryActionClick = if (searchQuery.isNotBlank()) {
                                    { searchQuery = "" }
                                } else null,
                                compact = true
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(filteredApps, key = { it.packageName }) { app ->
                                val rowContext = LocalContext.current
                                val lazyIcon by produceState<ImageBitmap?>(
                                    initialValue = app.iconBitmap ?: GameSpaceManager.getCachedAppIcon(app.packageName),
                                    key1 = app.packageName
                                ) {
                                    if (value == null) {
                                        value = withContext(Dispatchers.IO) {
                                            GameSpaceManager.getAppIcon(rowContext, app.packageName)
                                        }
                                    }
                                }
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onSelectApp(app) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = SurfaceTitanium,
                                    border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val renderedIcon = lazyIcon
                                        if (renderedIcon != null) {
                                            Image(
                                                bitmap = renderedIcon,
                                                contentDescription = app.appName,
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                            )
                                        } else {
                                            Icon(
                                                Icons.Default.SportsEsports,
                                                contentDescription = null,
                                                tint = ZeroXAccentSoft,
                                                modifier = Modifier.size(32.dp)
                                            )
                                        }

                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = app.appName,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (app.isGameCategory) {
                                                    StatusPillBadge(text = "GAME", color = NeonGreen, showDot = false)
                                                }
                                            }
                                            Text(
                                                text = app.packageName,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        Icon(Icons.Default.AddCircleOutline, contentDescription = "Add", tint = ZeroXAccentSoft, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
fun FullGameProfileDialog(
    profile: GameProfile,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (GameProfile) -> Unit
) {
    val entitlement by MembershipManager.entitlement.collectAsState()
    var selectedMode by remember { mutableStateOf(profile.performanceMode) }
    var selectedFps by remember { mutableStateOf(profile.fpsLock) }
    var notes by remember { mutableStateOf(profile.customNotes) }
    var proPresetHint by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceTitaniumElevated,
        title = {
            Text(
                "Tune ${profile.name}",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (entitlement.allowProProfileCustomization) "Presets" else "Pro Presets",
                            style = MaterialTheme.typography.labelMedium,
                            color = AmberWarning
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                Triple("Esports 120", PerformanceMode.PERFORMANCE_ASSISTANT, 120),
                                Triple("Tournament", PerformanceMode.PERFORMANCE_ASSISTANT, 90),
                                Triple("Cool Run", PerformanceMode.THERMAL_PROTECTION, 60),
                                Triple("Battery", PerformanceMode.BATTERY_SAVER, 45)
                            ).forEach { (label, presetMode, presetFps) ->
                                FilterChip(
                                    selected = selectedMode == presetMode && selectedFps == presetFps && notes.contains(label),
                                    onClick = {
                                        if (entitlement.allowProProfileCustomization) {
                                            proPresetHint = null
                                            selectedMode = presetMode
                                            selectedFps = presetFps
                                            notes = "[Pro Preset: $label] Target ${presetFps}fps, ${presetMode.displayName}"
                                        } else {
                                            proPresetHint = "Pro presets require ZeroX Pro."
                                        }
                                    },
                                    label = { Text(label, fontSize = 10.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AmberWarning.copy(alpha = 0.20f),
                                        selectedLabelColor = AmberWarning
                                    )
                                )
                            }
                        }
                        if (!proPresetHint.isNullOrBlank()) {
                            Text(text = proPresetHint.orEmpty(), style = MaterialTheme.typography.labelSmall, color = AmberWarning)
                        }
                    }
                    HorizontalDivider(color = SurfaceTitaniumBorder, modifier = Modifier.padding(top = 6.dp))
                }

                item {
                    Text("Profile", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                }

                items(PerformanceMode.values()) { mode ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { selectedMode = mode },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selectedMode == mode) ZeroXAccent.copy(alpha = 0.14f) else SurfaceTitanium,
                        border = BorderStroke(1.dp, if (selectedMode == mode) ZeroXAccentBright else SurfaceTitaniumBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RadioButton(
                                selected = selectedMode == mode,
                                onClick = { selectedMode = mode },
                                colors = RadioButtonDefaults.colors(selectedColor = ZeroXAccentBright)
                            )
                            Column {
                                Text(text = mode.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(text = mode.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                    }
                }

                item {
                    HorizontalDivider(color = SurfaceTitaniumBorder)
                    Text("FPS Target", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(30, 45, 60, 90).forEach { fps ->
                            FilterChip(
                                selected = selectedFps == fps,
                                onClick = { selectedFps = fps },
                                label = { Text("$fps FPS", style = TelemetryMonoStyle.copy(fontSize = 11.sp)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ZeroXAccent.copy(alpha = 0.22f),
                                    selectedLabelColor = ZeroXAccentSoft
                                )
                            )
                        }
                    }
                }

                item {
                    HorizontalDivider(color = SurfaceTitaniumBorder)
                    Text("Notes", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        placeholder = { Text("Sensitivity or gyro notes", color = TextMuted, fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = TextPrimary),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ZeroXAccentBright,
                            unfocusedBorderColor = SurfaceTitaniumBorder
                        )
                    )
                }

                if (onDelete != null) {
                    item {
                        OutlinedButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            border = BorderStroke(1.dp, NeonRed.copy(alpha = 0.45f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonRed)
                        ) {
                            Icon(Icons.Default.DeleteForever, contentDescription = null, tint = NeonRed, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Delete", color = NeonRed, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(profile.copy(performanceMode = selectedMode, fpsLock = selectedFps, customNotes = notes))
                },
                colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                modifier = Modifier.heightIn(min = 48.dp)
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
