package com.example.ui.components

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*

/**
 * Lightweight SharedPreferences persistence for per-screen dismissible mascot tips.
 */
object ZeroXGuidanceStore {
    private const val PREFS_NAME = "zerox_mascot_guidance"

    fun isDismissed(context: Context, screenKey: String): Boolean {
        return try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean("dismissed_$screenKey", false)
        } catch (_: Exception) {
            false
        }
    }

    fun dismiss(context: Context, screenKey: String) {
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("dismissed_$screenKey", true)
                .apply()
        } catch (_: Exception) {
        }
    }

    fun resetAll(context: Context) {
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
        } catch (_: Exception) {
        }
    }
}

/**
 * Unique, beginner-friendly contextual guidance from the official ZeroX mascot.
 */
object ZeroXGuidanceTips {
    const val KEY_DASHBOARD = "dashboard"
    const val KEY_GAME_LIBRARY = "game_library"
    const val KEY_GAME_DETAIL = "game_detail"
    const val KEY_DEVICE_IQ = "device_iq"
    const val KEY_COMMAND_CENTER = "command_center"
    const val KEY_TOOLS_HUB = "tools_hub"
    const val KEY_NETWORK = "network_lab"
    const val KEY_DEVICE_CONTROL = "device_control"
    const val KEY_AIM = "aim_lab"
    const val KEY_BENCHMARK = "benchmark_lab"
    const val KEY_REPORTS = "reports"
    const val KEY_SMART_GAMING = "smart_gaming"
    const val KEY_GAME_PREP = "game_preparation"
    const val KEY_CLEANUP = "phone_cleanup"
    const val KEY_SCAN = "scan"
    const val KEY_PERMISSIONS = "permissions"
    const val KEY_SETTINGS = "settings"
    const val KEY_PROFILE = "profile"
    const val KEY_SESSION = "session"
}

/**
 * Reusable contextual guidance banner using the official white-haired masked ZeroX mascot.
 * Remains visible in Low-End Mode via the compact 18 KB portrait drawable.
 */
@Composable
fun ZeroXMascotGuidanceCard(
    screenKey: String,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    accentColor: Color = ZeroXAccentBright,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    alwaysVisible: Boolean = false
) {
    val context = LocalContext.current
    var dismissed by remember(screenKey) {
        mutableStateOf(!alwaysVisible && ZeroXGuidanceStore.isDismissed(context, screenKey))
    }

    AnimatedVisibility(
        visible = !dismissed,
        exit = fadeOut() + shrinkVertically()
    ) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .testTag("mascot_guidance_$screenKey")
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp)
                    .align(Alignment.BottomCenter),
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF101521),
                tonalElevation = 1.dp,
                border = BorderStroke(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.13f),
                            accentColor.copy(alpha = 0.14f),
                            Color.White.copy(alpha = 0.04f)
                        )
                    )
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 84.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(accentColor)
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        lineHeight = 16.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!actionLabel.isNullOrBlank() && onActionClick != null) {
                        TextButton(
                            onClick = onActionClick,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .padding(top = 2.dp)
                        ) {
                            Text(
                                text = actionLabel,
                                color = accentColor,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (!alwaysVisible) {
                    IconButton(
                        onClick = {
                            ZeroXGuidanceStore.dismiss(context, screenKey)
                            dismissed = true
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("mascot_guidance_dismiss_$screenKey")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss tip",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            }

            // Emerging transparent mascot cutout breaking cleanly above the top-left panel edge
            Image(
                painter = painterResource(id = ZeroXArtworkRegistry.MASCOT_BUST_CUTOUT),
                contentDescription = "Official ZeroX Mascot",
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomCenter,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (-2).dp, y = 0.dp)
                    .size(width = 86.dp, height = 112.dp)
                    .clip(RoundedCornerShape(bottomStart = 18.dp))
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    ZeroXAccent.copy(alpha = 0.22f),
                                    accentColor.copy(alpha = 0.08f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.50f, size.height * 0.45f),
                                radius = size.width * 0.58f
                            ),
                            radius = size.width * 0.58f,
                            center = Offset(size.width * 0.50f, size.height * 0.45f)
                        )
                    }
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to Color.Black,
                                0.80f to Color.Black,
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
 * Reusable artwork-backed game banner tile with exact artwork matching or
 * genre-styled fallback. Uses lightweight decode and zero continuous animations.
 */
@Composable
fun ZeroXGameArtworkBox(
    name: String,
    packageName: String,
    modifier: Modifier = Modifier,
    alternate: Boolean = false,
    cornerRadius: Int = 14,
    contentDescription: String? = name
) {
    val bannerResId = remember(name, packageName, alternate) {
        ZeroXArtworkRegistry.resolveGameBannerResId(name, packageName, alternate)
    }
    val fallback = remember(name, packageName) {
        ZeroXArtworkRegistry.resolveFallbackStyle(name, packageName)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(fallback.gradientStart, fallback.gradientEnd)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        if (bannerResId != null) {
            Image(
                painter = painterResource(id = bannerResId),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = fallback.accent.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, fallback.accent.copy(alpha = 0.55f)),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = fallback.icon,
                            contentDescription = contentDescription,
                            tint = fallback.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Text(
                    text = fallback.genreTag,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.8.sp),
                    color = fallback.accent,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}
