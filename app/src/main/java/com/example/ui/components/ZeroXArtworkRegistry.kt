package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R
import com.example.data.GameProfile
import com.example.ui.theme.ZeroXAmber
import com.example.ui.theme.ZeroXBlue
import com.example.ui.theme.ZeroXBlueDeep
import com.example.ui.theme.ZeroXCyan
import com.example.ui.theme.ZeroXEmerald
import com.example.ui.theme.ZeroXEmeraldDeep
import com.example.ui.theme.ZeroXViolet
import com.example.ui.theme.ZeroXVioletDeep
import java.util.Locale

/**
 * Fallback visual style for games that do NOT have a confirmed supplied artwork asset.
 * Never reuses another game's artwork on a mismatched title.
 */
data class GameFallbackStyle(
    val gradientStart: Color,
    val gradientEnd: Color,
    val accent: Color,
    val icon: ImageVector,
    val genreTag: String
)

/**
 * Featured visual artwork entry used solely for clearly labeled showcase panels
 * without adding fabricated games into the user's supported profile registry.
 */
data class ZeroXArtworkShowcase(
    val title: String,
    val tag: String,
    val accentColor: Color,
    @param:DrawableRes val bannerResId: Int
)

/**
 * Central registry for all optimized official ZeroX artwork drawables.
 * All images are stored in `res/drawable-nodpi/` to stay compact (~682 KB combined)
 * and fast to decode on 2–4 GB RAM devices.
 */
object ZeroXArtworkRegistry {
    @DrawableRes val MASCOT_FULL: Int = R.drawable.img_zerox_mascot
    @DrawableRes val MASCOT_PORTRAIT: Int = R.drawable.img_zerox_mascot_portrait
    @DrawableRes val MASCOT_FULL_CUTOUT: Int = R.drawable.img_zerox_mascot_cutout
    @DrawableRes val MASCOT_BUST_CUTOUT: Int = R.drawable.img_zerox_mascot_bust_cutout
    @DrawableRes val HUNTER_PROMO: Int = R.drawable.img_zerox_hunter_promo
    @DrawableRes val BATTLE_CYAN: Int = R.drawable.img_zerox_battle_cyan

    @DrawableRes val FREE_FIRE_CLASSIC: Int = R.drawable.img_game_free_fire
    @DrawableRes val FREE_FIRE_NEON: Int = R.drawable.img_game_free_fire_neon
    @DrawableRes val CODM_GHOST: Int = R.drawable.img_game_codm
    @DrawableRes val CODM_WARZONE: Int = R.drawable.img_game_codm_warzone
    @DrawableRes val PUBG_MOBILE: Int = R.drawable.img_game_pubg_mobile
    @DrawableRes val FORTNITE: Int = R.drawable.img_game_fortnite

    /**
     * Exact-identity artwork resolver for a [GameProfile].
     * Returns `null` when no supplied artwork matches the game — callers must render
     * [resolveFallbackStyle] rather than displaying another game's artwork.
     */
    @DrawableRes
    fun resolveGameBannerResId(game: GameProfile, alternate: Boolean = false): Int? =
        resolveGameBannerResId(game.name, game.packageName, alternate)

    @DrawableRes
    fun resolveGameBannerResId(
        name: String,
        packageName: String,
        alternate: Boolean = false
    ): Int? {
        val n = name.lowercase(Locale.ROOT)
        val p = packageName.lowercase(Locale.ROOT)
        return when {
            p.contains("freefire") || n.contains("free fire") ->
                if (alternate) FREE_FIRE_NEON else FREE_FIRE_CLASSIC
            p.contains("callofduty") || n.contains("call of duty") || n == "codm" || n.contains("cod:") ->
                if (alternate) CODM_WARZONE else CODM_GHOST
            p.contains("pubg") || p.contains("imobile") || p.contains("ig") && n.contains("bgmi") ||
                n.contains("pubg") || n.contains("bgmi") ->
                PUBG_MOBILE
            p.contains("fortnite") || n.contains("fortnite") ->
                FORTNITE
            else -> null
        }
    }

    /**
     * Clean genre-matched gradient & icon fallback for titles without bundled artwork
     * (e.g., Genshin Impact, Asphalt 9, Minecraft, or user-installed apps).
     */
    fun resolveFallbackStyle(name: String, packageName: String): GameFallbackStyle {
        val n = name.lowercase(Locale.ROOT)
        val p = packageName.lowercase(Locale.ROOT)
        return when {
            n.contains("genshin") || p.contains("genshin") || n.contains("honkai") || n.contains("rpg") ->
                GameFallbackStyle(
                    gradientStart = ZeroXVioletDeep,
                    gradientEnd = Color(0xFF1A1238),
                    accent = ZeroXViolet,
                    icon = Icons.Default.AutoAwesome,
                    genreTag = "ACTION RPG"
                )
            n.contains("asphalt") || p.contains("asphalt") || n.contains("race") || n.contains("racing") ->
                GameFallbackStyle(
                    gradientStart = ZeroXBlueDeep,
                    gradientEnd = Color(0xFF0E1D3B),
                    accent = ZeroXCyan,
                    icon = Icons.Default.DirectionsCar,
                    genreTag = "RACING"
                )
            n.contains("minecraft") || p.contains("minecraft") || n.contains("roblox") ->
                GameFallbackStyle(
                    gradientStart = ZeroXEmeraldDeep,
                    gradientEnd = Color(0xFF0B2524),
                    accent = ZeroXEmerald,
                    icon = Icons.Default.Extension,
                    genreTag = "SANDBOX"
                )
            else ->
                GameFallbackStyle(
                    gradientStart = Color(0xFF233252),
                    gradientEnd = Color(0xFF0E1628),
                    accent = ZeroXAmber,
                    icon = Icons.Default.SportsEsports,
                    genreTag = "GAME"
                )
        }
    }

    /**
     * Clearly labeled visual gallery showcasing alternate supplied game banners
     * on the Dashboard (separate from the user's supported profile registry).
     */
    val featuredArtworkGallery: List<ZeroXArtworkShowcase> = listOf(
        ZeroXArtworkShowcase("Free Fire Neon", "Battle Royale", ZeroXViolet, FREE_FIRE_NEON),
        ZeroXArtworkShowcase("COD: Mobile Warzone", "Tactical FPS", ZeroXAmber, CODM_WARZONE),
        ZeroXArtworkShowcase("PUBG Mobile", "Squad Survival", ZeroXBlue, PUBG_MOBILE),
        ZeroXArtworkShowcase("Fortnite", "Arena Showcase", ZeroXCyan, FORTNITE)
    )
}
