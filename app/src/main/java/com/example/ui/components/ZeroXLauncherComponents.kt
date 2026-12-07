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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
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
import com.example.R
import com.example.data.GameProfile
import com.example.data.GameSpaceManager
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
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 152.dp)
            .testTag("dashboard_hero_banner"),
        shape = RoundedCornerShape(18.dp),
        color = SurfaceTitanium,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder.copy(alpha = 0.85f))
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Atmospheric backdrop artwork inside matchParentSize() so raw drawable dimensions
            // never inflate card height.
            Box(modifier = Modifier.matchParentSize()) {
                Image(
                    painter = painterResource(
                        id = if (featuredGame != null) R.drawable.img_gaming_arena_banner else R.drawable.img_esports_player_bg
                    ),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.CenterEnd,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (featuredGame != null) 0.44f else 0.72f)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to CanvasMidnight.copy(alpha = 0.96f),
                                0.55f to CanvasMidnight.copy(alpha = 0.82f),
                                1.0f to CanvasMidnight.copy(alpha = 0.35f)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.65f to CanvasMidnight.copy(alpha = 0.55f),
                                1.0f to CanvasMidnight.copy(alpha = 0.94f)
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
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Subtle eyebrow + optional Live Session badge
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                                    "SESSION LIVE · $formattedSessionTime"
                                } else if (featuredGame.lastPlayedTimestamp > 0L) {
                                    "CONTINUE PLAYING"
                                } else {
                                    "FEATURED GAME"
                                },
                                color = if (isSessionActive) NeonGreen else MetallicSilverMuted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.9.sp,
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

                    // Game artwork icon + crisp title + honest metadata
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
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

                    // Action row: Prominent Launch + Favorite + Details
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onLaunchFeatured(featuredGame) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("dashboard_featured_launch_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ZeroXAccent,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (featuredGame.isInstalled) "Launch" else "Open Game",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Surface(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onToggleFavorite(featuredGame) }
                                .semantics {
                                    contentDescription = if (featuredGame.isFavorite) {
                                        "Remove ${featuredGame.name} from favorites"
                                    } else {
                                        "Add ${featuredGame.name} to favorites"
                                    }
                                }
                                .testTag("dashboard_featured_favorite_button"),
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceTitaniumElevated.copy(alpha = 0.92f),
                            border = BorderStroke(
                                1.dp,
                                if (featuredGame.isFavorite) ZeroXAccentBright.copy(alpha = 0.65f) else SurfaceTitaniumBorder
                            )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (featuredGame.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                    contentDescription = null,
                                    tint = if (featuredGame.isFavorite) ZeroXAccentBright else MetallicSilver,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpenDetails(featuredGame) }
                                .semantics { contentDescription = "Open ${featuredGame.name} details" }
                                .testTag("dashboard_featured_details_button"),
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceTitaniumElevated.copy(alpha = 0.92f),
                            border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = MetallicSilver,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                // Clean empty-library launcher hero
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isSessionActive) "SESSION LIVE · $formattedSessionTime" else "GAMING LAUNCHER",
                        color = if (isSessionActive) NeonGreen else ZeroXAccentBright,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.0.sp
                    )
                    Text(
                        text = "Ready to Play",
                        fontFamily = SpaceGroteskFontFamily,
                        color = TextPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Add your installed games for 1-tap launch and focused sessions.",
                        color = MetallicSilverMuted,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onAddGamesClick,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("dashboard_hero_add_game_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ZeroXAccent,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add Game", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onQuickBoostClick,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("dashboard_hero_quick_boost_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SurfaceTitaniumBorderBright),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                Icons.Default.FlashOn,
                                contentDescription = null,
                                tint = MetallicSilver,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Quick Boost", color = TextPrimary, fontSize = 12.5.sp, maxLines = 1)
                        }
                    }
                }
            }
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
                    Surface(
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { selectedFilter = filter }
                            .testTag("launcher_filter_${filter.tagSuffix}"),
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) ZeroXAccent.copy(alpha = 0.20f) else SurfaceTitanium,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) ZeroXAccentBright.copy(alpha = 0.72f) else SurfaceTitaniumBorder
                        )
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = filter.label,
                                color = if (isSelected) TextPrimary else MetallicSilverMuted,
                                fontSize = 11.5.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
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
                    Button(
                        onClick = onNavigateToGamingSpace,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text("Add Games", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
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
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(end = 4.dp)
            ) {
                items(filteredGames.take(12), key = { it.id }) { game ->
                    LauncherGamePosterCard(
                        game = game,
                        context = context,
                        onLaunch = { onLaunchGame(game) },
                        onOpenDetails = { onOpenGameDetails(game) },
                        onToggleFavorite = { onToggleFavorite(game) }
                    )
                }

                item(key = "add_game_tile") {
                    Surface(
                        modifier = Modifier
                            .size(width = 114.dp, height = 136.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onNavigateToGamingSpace)
                            .testTag("dashboard_add_game_card"),
                        shape = RoundedCornerShape(16.dp),
                        color = SurfaceTitanium,
                        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = SurfaceTitaniumElevated,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Add Game",
                                        tint = MetallicSilver,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Add Game",
                                color = MetallicSilver,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LauncherGamePosterCard(
    game: GameProfile,
    context: Context,
    onLaunch: () -> Unit,
    onOpenDetails: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val iconBitmap: ImageBitmap? = remember(game.packageName) {
        GameSpaceManager.getAppIcon(context, game.packageName)
    }
    val lastPlayed = remember(game.lastPlayedTimestamp) {
        formatLastPlayedLabel(game.lastPlayedTimestamp)
    }
    val subtitle = lastPlayed ?: if (game.isInstalled) "Installed" else "Not installed"

    Surface(
        modifier = Modifier
            .size(width = 114.dp, height = 136.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onLaunch)
            .testTag("dashboard_game_card_${game.id}"),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTitaniumElevated,
        border = BorderStroke(
            1.dp,
            if (game.isFavorite) ZeroXAccent.copy(alpha = 0.45f) else SurfaceTitaniumBorder
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = game.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(SurfaceTitaniumElevated, CanvasMidnightDeep)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SportsEsports,
                        contentDescription = game.name,
                        tint = MetallicSilverMuted,
                        modifier = Modifier
                            .padding(bottom = 20.dp)
                            .size(34.dp)
                    )
                }
            }

            // Bottom gradient scrim for razor-sharp game title & subtitle
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to CanvasMidnight.copy(alpha = 0.28f),
                            0.45f to Color.Transparent,
                            0.72f to CanvasMidnight.copy(alpha = 0.78f),
                            1.0f to CanvasMidnight.copy(alpha = 0.96f)
                        )
                    )
            )

            // Top row: subtle favorite toggle & details info button
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(CanvasMidnight.copy(alpha = 0.68f))
                        .clickable(onClick = onToggleFavorite)
                        .semantics {
                            contentDescription = if (game.isFavorite) {
                                "Unfavorite ${game.name}"
                            } else {
                                "Favorite ${game.name}"
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (game.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = null,
                        tint = if (game.isFavorite) ZeroXAccentBright else MetallicSilverMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(CanvasMidnight.copy(alpha = 0.68f))
                        .clickable(onClick = onOpenDetails)
                        .semantics { contentDescription = "${game.name} details" }
                        .testTag("dashboard_game_detail_${game.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MetallicSilver,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            // Bottom pinned title + honest status/recency subtitle
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = game.name,
                    color = TextPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Start
                )
                Text(
                    text = subtitle,
                    color = MetallicSilverMuted,
                    fontSize = 9.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
