package com.example.ui.components

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.GameProfile
import com.example.data.GameSpaceManager
import com.example.data.ZeroXWorkloadCounters
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LauncherGameFilter(val label: String, val tagSuffix: String) {
    ALL("All", "all"),
    INSTALLED("Installed", "installed"),
    FAVORITES("Favorites", "favorites"),
    RECENT("Recent", "recent")
}

/**
 * Formats a real [lastPlayedTimestamp] into an honest relative label.
 * Returns null when [timestampMs] <= 0 so we never fabricate "recently played" text.
 */
fun formatLastPlayedLabel(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String? {
    if (timestampMs <= 0L) return null
    val diffMs = (nowMs - timestampMs).coerceAtLeast(0L)
    val mins = diffMs / 60_000L
    val hours = diffMs / 3_600_000L
    val days = diffMs / 86_400_000L
    return when {
        mins < 2L -> "Just now"
        mins < 60L -> "${mins}m ago"
        hours < 24L -> "${hours}h ago"
        days == 1L -> "Yesterday"
        days < 7L -> "${days}d ago"
        else -> SimpleDateFormat("MMM d", Locale.US).format(Date(timestampMs))
    }
}

/**
 * Selects the hero Featured Game deterministically from the user's real library:
 * 1. Most recently played library game (only if lastPlayedTimestamp > 0)
 * 2. Installed favorite
 * 3. Any installed library game
 * 4. Any favorite in library
 * 5. First library game
 */
fun selectFeaturedGame(games: List<GameProfile>): GameProfile? {
    val library = games.filter { it.isInLibrary }
    if (library.isEmpty()) return null
    return library
        .filter { it.lastPlayedTimestamp > 0L }
        .maxByOrNull { it.lastPlayedTimestamp }
        ?: library.firstOrNull { it.isInstalled && it.isFavorite }
        ?: library.firstOrNull { it.isInstalled }
        ?: library.firstOrNull { it.isFavorite }
        ?: library.first()
}

/**
 * Filters and sorts launcher games strictly from real stored flags and timestamps.
 */
fun filterLauncherGames(
    games: List<GameProfile>,
    filter: LauncherGameFilter,
    query: String
): List<GameProfile> {
    val trimmed = query.trim().lowercase(Locale.ROOT)
    val base = games.filter { it.isInLibrary }
    val byFilter = when (filter) {
        LauncherGameFilter.ALL -> base
        LauncherGameFilter.INSTALLED -> base.filter { it.isInstalled }
        LauncherGameFilter.FAVORITES -> base.filter { it.isFavorite }
        LauncherGameFilter.RECENT -> base
            .filter { it.lastPlayedTimestamp > 0L }
            .sortedByDescending { it.lastPlayedTimestamp }
    }
    return if (trimmed.isEmpty()) {
        byFilter
    } else {
        byFilter.filter {
            it.name.lowercase(Locale.ROOT).contains(trimmed) ||
                it.packageName.lowercase(Locale.ROOT).contains(trimmed)
        }
    }
}

/**
 * Console-inspired Featured Game hero card for the Game-Library-First Home screen.
 * Preserves `dashboard_hero_banner` so existing layout hierarchy checks remain intact.
 * Uses `matchParentSize()` for the backdrop image so height stays compact at 1.0x font scale
 * and expands smoothly without clipping at 1.5x accessibility font scales.
 */
@Composable
fun ZeroXFeaturedGameHero(
    featuredGame: GameProfile?,
    context: Context,
    isSessionActive: Boolean,
    formattedSessionTime: String,
    noHudModeEnabled: Boolean,
    onLaunchFeatured: (GameProfile) -> Unit,
    onToggleFavorite: (GameProfile) -> Unit,
    onOpenDetails: (GameProfile) -> Unit,
    onAddGamesClick: () -> Unit,
    onQuickBoostClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val suppressHeavyGraphics = rememberSuppressHeavyGraphics()
    LaunchedEffect(suppressHeavyGraphics) {
        if (suppressHeavyGraphics) {
            ZeroXWorkloadCounters.lowEndBackdropBitmapsSkipped.incrementAndGet()
        }
    }
    val featuredBannerRes = remember(featuredGame?.name, featuredGame?.packageName) {
        if (featuredGame != null) {
            ZeroXArtworkRegistry.resolveGameBannerResId(featuredGame) ?: ZeroXArtworkRegistry.BATTLE_CYAN
        } else {
            ZeroXArtworkRegistry.BATTLE_CYAN
        }
    }

    // Outer non-clipping wrapper reserves 20dp headroom so the official ZeroX mascot naturally
    // emerges ABOVE and PAST the top-right edge of the hero panel while buttons sit in front.
    Box(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_hero_banner")
    ) {
        // LAYER 0: Hero artwork panel surface (top = 20.dp reserves room so mascot hair emerges outside!)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp)
                .heightIn(min = 156.dp)
                .align(Alignment.BottomCenter)
                .zIndex(1f),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF0E1320),
            tonalElevation = 2.dp,
            shadowElevation = 8.dp,
            border = BorderStroke(
                1.dp,
                Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.14f),
                        Color.White.copy(alpha = 0.06f)
                    )
                )
            )
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                // Full-bleed atmospheric gaming backdrop inside matchParentSize()
                Box(modifier = Modifier.matchParentSize()) {
                    if (!suppressHeavyGraphics) {
                        Image(
                            painter = painterResource(id = featuredBannerRes),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.CenterEnd,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(if (featuredGame != null) 0.54f else 0.62f)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to Color(0xFF070C1A).copy(alpha = 0.96f),
                                    0.48f to Color(0xFF070C1A).copy(alpha = 0.80f),
                                    0.84f to Color(0xFF0B1F3A).copy(alpha = 0.34f),
                                    1.0f to Color(0xFF0B1F3A).copy(alpha = 0.42f)
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.0f to Color.Transparent,
                                    0.54f to Color(0xFF070C1A).copy(alpha = 0.48f),
                                    1.0f to Color(0xFF070C1A).copy(alpha = 0.94f)
                                )
                            )
                    )
                }

                if (featuredGame != null) {
                    val iconBitmap: ImageBitmap? = remember(featuredGame.packageName) {
                        GameSpaceManager.getAppIcon(context, featuredGame.packageName)
                    }
                    val lastPlayed = remember(featuredGame.lastPlayedTimestamp) {
                        formatLastPlayedLabel(featuredGame.lastPlayedTimestamp)
                    }
                    val metaLine = buildString {
                        append(if (featuredGame.isInstalled) "Installed" else "Not installed")
                        append(" · ")
                        append(featuredGame.performanceMode.displayName)
                        if (lastPlayed != null) {
                            append(" · ")
                            append(lastPlayed)
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Subtle eyebrow + optional Live Session badge (cleared away from right mascot)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 96.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (isSessionActive) NeonGreen else ZeroXAccentBright)
                            )
                            Text(
                                text = if (isSessionActive) {
                                    "Live session · $formattedSessionTime"
                                } else if (featuredGame.lastPlayedTimestamp > 0L) {
                                    "Pick up where you left off"
                                } else {
                                    "Up next"
                                },
                                color = if (isSessionActive) NeonGreen else MetallicSilverMuted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (noHudModeEnabled) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = SurfaceTitaniumElevated.copy(alpha = 0.90f),
                                border = BorderStroke(0.8.dp, SurfaceTitaniumBorder)
                            ) {
                                Text(
                                    text = "NO-HUD",
                                    color = MetallicSilver,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.6.sp,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    // Game artwork icon + crisp title + honest metadata (cleared from right mascot)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 104.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpenDetails(featuredGame) },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.size(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceTitaniumElevated,
                            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.6f))
                        ) {
                            if (iconBitmap != null) {
                                Image(
                                    bitmap = iconBitmap,
                                    contentDescription = featuredGame.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.SportsEsports,
                                        contentDescription = featuredGame.name,
                                        tint = MetallicSilver,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = featuredGame.name,
                                fontFamily = SpaceGroteskFontFamily,
                                color = TextPrimary,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = metaLine,
                                color = MetallicSilverMuted,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Action row: Shaded 3D Launch trigger + Gunmetal Favorite & Details keycaps
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ZeroXShadedButton(
                            text = if (featuredGame.isInstalled) "Launch" else "Open Game",
                            icon = Icons.Default.PlayArrow,
                            tone = ZeroXButtonTone.CRIMSON_EMBER,
                            onClick = { onLaunchFeatured(featuredGame) },
                            minHeight = 48.dp,
                            bevelDepth = 3.5.dp,
                            cornerRadius = 13.dp,
                            fontSize = 14.5.sp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_featured_launch_button")
                        )

                        ZeroXShadedIconButton(
                            icon = if (featuredGame.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = if (featuredGame.isFavorite) {
                                "Remove ${featuredGame.name} from favorites"
                            } else {
                                "Add ${featuredGame.name} to favorites"
                            },
                            isActive = featuredGame.isFavorite,
                            activeAccent = ZeroXGoldHighlight,
                            activeBevel = ZeroXGoldBevel,
                            tint = MetallicSilver,
                            onClick = { onToggleFavorite(featuredGame) },
                            modifier = Modifier.testTag("dashboard_featured_favorite_button")
                        )

                        ZeroXShadedIconButton(
                            icon = Icons.Outlined.Info,
                            contentDescription = "Open ${featuredGame.name} details",
                            tint = MetallicSilver,
                            onClick = { onOpenDetails(featuredGame) },
                            modifier = Modifier.testTag("dashboard_featured_details_button")
                        )
                    }
                }
            } else {
                // Clean empty-library launcher hero (cleared away from right mascot)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 108.dp, top = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isSessionActive) "Live session · $formattedSessionTime" else "Your library",
                        color = if (isSessionActive) NeonGreen else ZeroXAccentSoft,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Ready when you are",
                        fontFamily = SpaceGroteskFontFamily,
                        color = TextPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.3).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Pin the games you play most for faster launches and quieter sessions.",
                        color = TextSecondary.copy(alpha = 0.92f),
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ZeroXShadedButton(
                            text = "Add Game",
                            icon = Icons.Default.Add,
                            tone = ZeroXButtonTone.CRIMSON_EMBER,
                            fullWidth = false,
                            minHeight = 48.dp,
                            bevelDepth = 3.dp,
                            cornerRadius = 12.dp,
                            horizontalPadding = 16.dp,
                            fontSize = 13.5.sp,
                            onClick = onAddGamesClick,
                            modifier = Modifier.testTag("dashboard_hero_add_game_button")
                        )
                        ZeroXShadedButton(
                            text = "Quick Boost",
                            icon = Icons.Default.FlashOn,
                            tone = ZeroXButtonTone.STEEL_DARK,
                            fullWidth = false,
                            minHeight = 48.dp,
                            bevelDepth = 3.dp,
                            cornerRadius = 12.dp,
                            horizontalPadding = 13.dp,
                            fontSize = 12.5.sp,
                            onClick = onQuickBoostClick,
                            modifier = Modifier.testTag("dashboard_hero_quick_boost_button")
                        )
                    }
                }
            }
        }
        }

        // LAYER 1: Subtle crimson radial lighting aura right behind emerging mascot silhouette
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(width = 142.dp, height = 164.dp)
                .offset(x = 8.dp, y = 2.dp)
                .zIndex(2f)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                ZeroXAccent.copy(alpha = 0.28f),
                                ZeroXCyan.copy(alpha = 0.08f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.56f, size.height * 0.42f),
                            radius = size.width * 0.54f
                        ),
                        radius = size.width * 0.54f,
                        center = Offset(size.width * 0.56f, size.height * 0.42f)
                    )
                }
        )

        // LAYER 2: Official ZeroX mascot cutout emerging cleanly past top-right hero panel border
        // True alpha DstIn fade tucks lower torso smoothly behind the Launch button lane.
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 4.dp, y = 0.dp)
                .size(width = 122.dp, height = 148.dp)
                .zIndex(2f)
        ) {
            Image(
                painter = painterResource(id = ZeroXArtworkRegistry.MASCOT_BUST_CUTOUT),
                contentDescription = "Official ZeroX Mascot",
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomCenter,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to Color.Black,
                                0.72f to Color.Black,
                                1.0f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
            )
        }
    }
}

/**
 * Game-Library-First "My Games" section with inline search, filter chips (All / Installed /
 * Favorites / Recent), poster-style artwork cards, honest last-played labels (only when real
 * timestamp > 0), and 1-tap access to Game Details.
 *
 * Preserves `dashboard_see_all_games_button`, `dashboard_game_card_<id>`,
 * `dashboard_add_game_card`, and `dashboard_games_empty_state`.
 */
@Composable
fun ZeroXLauncherLibrarySection(
    installedGames: List<GameProfile>,
    context: Context,
    onLaunchGame: (GameProfile) -> Unit,
    onOpenGameDetails: (GameProfile) -> Unit,
    onToggleFavorite: (GameProfile) -> Unit,
    onNavigateToGamingSpace: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf(LauncherGameFilter.ALL) }
    var isSearchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val libraryGames = remember(installedGames) {
        installedGames.filter { it.isInLibrary }
    }
    val filteredGames = remember(installedGames, selectedFilter, searchQuery) {
        filterLauncherGames(installedGames, selectedFilter, searchQuery)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("launcher_my_games_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Section header with search toggle and See All (48dp touch targets)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(ZeroXAccentBright)
                )
                Text(
                    text = "My Games",
                    fontFamily = SpaceGroteskFontFamily,
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                if (libraryGames.isNotEmpty()) {
                    Text(
                        text = "${libraryGames.size}",
                        color = MetallicSilverMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (libraryGames.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            isSearchVisible = !isSearchVisible
                            if (!isSearchVisible) searchQuery = ""
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("launcher_search_toggle")
                    ) {
                        Icon(
                            imageVector = if (isSearchVisible) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = if (isSearchVisible) "Close game search" else "Search games",
                            tint = if (isSearchVisible) ZeroXAccentBright else MetallicSilverMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onNavigateToGamingSpace)
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("dashboard_see_all_games_button"),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "See All",
                        color = MetallicSilverMuted,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "See all games",
                        tint = MetallicSilverMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Collapsible inline search field
        AnimatedVisibility(
            visible = isSearchVisible && libraryGames.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("launcher_search_input"),
                placeholder = {
                    Text(
                        "Search your library...",
                        color = MetallicSilverMuted,
                        fontSize = 13.sp
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        tint = MetallicSilverMuted,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                Icons.Default.Clear,
                                contentDescription = "Clear search",
                                tint = MetallicSilverMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ZeroXAccentBright,
                    unfocusedBorderColor = SurfaceTitaniumBorder,
                    focusedContainerColor = SurfaceTitanium,
                    unfocusedContainerColor = SurfaceTitanium,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = ZeroXAccentBright
                )
            )
        }

        // Filter chip strip when library has games
        if (libraryGames.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 4.dp)
            ) {
                items(LauncherGameFilter.entries, key = { it.name }) { filter ->
                    val isSelected = selectedFilter == filter
                    Box(
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (isSelected) ZeroXLaunchBevel else ZeroXKeycapBevel)
                            .padding(bottom = 2.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(
                                if (isSelected) {
                                    Brush.verticalGradient(
                                        colors = listOf(ZeroXLaunchTop, ZeroXLaunchMid, ZeroXLaunchBottom)
                                    )
                                } else {
                                    Brush.verticalGradient(
                                        colors = listOf(Color(0xFF1A2233), Color(0xFF111726))
                                    )
                                }
                            )
                            .clickable { selectedFilter = filter }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                            .testTag("launcher_filter_${filter.tagSuffix}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = filter.label,
                            color = if (isSelected) Color.White else MetallicSilverMuted,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (libraryGames.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dashboard_games_empty_state"),
                shape = RoundedCornerShape(16.dp),
                color = SurfaceTitanium,
                border = BorderStroke(1.dp, SurfaceTitaniumBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceTitaniumElevated,
                            border = BorderStroke(1.dp, SurfaceTitaniumBorder),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    tint = MetallicSilver,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "No games added yet",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Add your favorites for quick launch",
                                color = MetallicSilverMuted,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    ZeroXShadedButton(
                        text = "Add Games",
                        tone = ZeroXButtonTone.CRIMSON_EMBER,
                        fullWidth = false,
                        minHeight = 48.dp,
                        bevelDepth = 3.dp,
                        cornerRadius = 12.dp,
                        horizontalPadding = 14.dp,
                        fontSize = 12.5.sp,
                        onClick = onNavigateToGamingSpace
                    )
                }
            }
        } else if (filteredGames.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("launcher_filter_empty_state"),
                shape = RoundedCornerShape(14.dp),
                color = SurfaceTitanium,
                border = BorderStroke(1.dp, SurfaceTitaniumBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            searchQuery.isNotBlank() -> "No games match \"$searchQuery\""
                            selectedFilter == LauncherGameFilter.RECENT -> "No recently played games yet"
                            selectedFilter == LauncherGameFilter.FAVORITES -> "No favorite games pinned yet"
                            else -> "No installed games in library"
                        },
                        color = MetallicSilverMuted,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            selectedFilter = LauncherGameFilter.ALL
                            searchQuery = ""
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Show All", color = ZeroXAccentBright, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            val gridGames = filteredGames.take(12)
            val rows = gridGames.chunked(2)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("launcher_games_fixed_grid"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rows.forEach { rowGames ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowGames.forEach { game ->
                            LauncherGamePosterCard(
                                game = game,
                                context = context,
                                onLaunch = { onLaunchGame(game) },
                                onOpenDetails = { onOpenGameDetails(game) },
                                onToggleFavorite = { onToggleFavorite(game) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (rowGames.size == 1) {
                            LauncherAddGameGridTile(
                                onClick = onNavigateToGamingSpace,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                if (gridGames.size % 2 == 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LauncherAddGameGridTile(
                            onClick = onNavigateToGamingSpace,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun LauncherAddGameGridTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .height(194.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("dashboard_add_game_card"),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF101521),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(ZeroXCyan.copy(alpha = 0.08f), Color.Transparent)
                    )
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = CircleShape,
                color = ZeroXCyan.copy(alpha = 0.18f),
                border = BorderStroke(1.dp, ZeroXCyan.copy(alpha = 0.55f)),
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Add Game",
                        tint = ZeroXCyan,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Add Game",
                color = TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Browse installed apps",
                color = TextSecondary,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
    }
}

/**
 * Stacked gaming poster card: unobstructed top artwork banner (zero text or icons blocking
 * Free Fire / COD:M / PUBG logos) paired with a crisp navy info footer below.
 */
@Composable
private fun LauncherGamePosterCard(
    game: GameProfile,
    context: Context,
    onLaunch: () -> Unit,
    onOpenDetails: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lastPlayed = remember(game.lastPlayedTimestamp) {
        formatLastPlayedLabel(game.lastPlayedTimestamp)
    }
    val statusBadge = lastPlayed ?: if (game.isInstalled) "Installed" else "Saved"
    val fallback = remember(game.name, game.packageName) {
        ZeroXArtworkRegistry.resolveFallbackStyle(game.name, game.packageName)
    }
    val hasArtwork = remember(game.name, game.packageName) {
        ZeroXArtworkRegistry.resolveGameBannerResId(game) != null
    }
    val accentColor = when {
        game.isFavorite -> ZeroXAmberBright
        hasArtwork -> ZeroXCyan
        else -> fallback.accent
    }

    Surface(
        modifier = modifier
            .height(194.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onLaunch)
            .testTag("dashboard_game_card_${game.id}"),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF101521),
        border = BorderStroke(
            1.dp,
            if (game.isFavorite) ZeroXAmber.copy(alpha = 0.48f) else Color.White.copy(alpha = 0.09f)
        )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Unobstructed full-clarity game banner artwork (no overlaid icons or titles)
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
                color = accentColor.copy(alpha = 0.28f)
            )

            // Crisp navy footer with game name, real status badge, and 48dp Favorite/Info actions
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(start = 10.dp, end = 2.dp, top = 7.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = game.name,
                        color = TextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (game.isInstalled) ZeroXEmeraldBright else ZeroXAmberBright)
                        )
                        Text(
                            text = "$statusBadge · ${game.fpsLock} FPS",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Shaded miniature Play pill CTA
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(ZeroXLaunchBevel)
                            .padding(bottom = 2.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(ZeroXLaunchTop, ZeroXLaunchMid, ZeroXLaunchBottom)
                                )
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Play",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier
                                .size(48.dp)
                                .semantics {
                                    contentDescription = if (game.isFavorite) {
                                        "Unfavorite ${game.name}"
                                    } else {
                                        "Favorite ${game.name}"
                                    }
                                }
                        ) {
                            Icon(
                                imageVector = if (game.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                contentDescription = null,
                                tint = if (game.isFavorite) ZeroXAmberBright else TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onOpenDetails,
                            modifier = Modifier
                                .size(48.dp)
                                .semantics { contentDescription = "${game.name} details" }
                                .testTag("dashboard_game_detail_${game.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
