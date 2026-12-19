package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.ui.theme.*

/**
 * Distinct layered character-to-panel placement variants so every ZeroX screen
 * gets an intentional, varied, non-repetitive depth composition.
 */
enum class ZeroXMascotPlacement {
    /** Rises past the top-right edge of the panel; content sits cleanly on the left. */
    RIGHT_EMERGE,

    /** Peeks up and slightly left of the panel border; content sits cleanly on the right. */
    LEFT_PEEK,

    /** Larger three-quarter break-out on the right with a foreground badge tucking the lower arm. */
    RIGHT_CORNER_HERO,

    /** Dynamic taller stance emerging along the left edge with diagonal energy slash behind. */
    LEFT_FULL_STANCE,

    /** Compact shoulder-and-head emergence rising above the right corner of a guide panel. */
    RIGHT_SHOULDER_POP
}

/**
 * Reusable 3-layer depth composition using the EXACT official ZeroX mascot transparent cutout:
 *  - Layer 0 (Back): Rounded navy panel with subtle accent/crimson radial glow + diagonal slash.
 *  - Layer 1 (Mid / Emerging): Official mascot cutout naturally extending OUTSIDE panel bounds.
 *  - Layer 2 (Foreground): Optional floating pill/badge tucked in front of the mascot's lower edge
 *    plus unobstructed, razor-sharp headings, copy, and buttons in the safe text lane.
 *
 * Zero expensive Blur/RenderEffect shaders — crisp and responsive on 2–4 GB RAM Android devices.
 */
@Composable
fun ZeroXLayeredMascotPanel(
    eyebrow: String,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    placement: ZeroXMascotPlacement = ZeroXMascotPlacement.RIGHT_EMERGE,
    accentColor: Color = ZeroXAccentBright,
    secondaryAccent: Color = ZeroXCyan,
    @DrawableRes backgroundResId: Int? = null,
    foregroundChipText: String? = null,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    dismissibleKey: String? = null,
    testTagName: String = "layered_mascot_panel"
) {
    val context = LocalContext.current
    var dismissed by remember(dismissibleKey) {
        mutableStateOf(
            dismissibleKey != null && ZeroXGuidanceStore.isDismissed(context, dismissibleKey)
        )
    }
    if (dismissed) return

    val suppressHeavyGraphics = rememberSuppressHeavyGraphics()
    val isRight = placement == ZeroXMascotPlacement.RIGHT_EMERGE ||
        placement == ZeroXMascotPlacement.RIGHT_CORNER_HERO ||
        placement == ZeroXMascotPlacement.RIGHT_SHOULDER_POP

    val topHeadroom: Dp = when (placement) {
        ZeroXMascotPlacement.RIGHT_CORNER_HERO -> 32.dp
        ZeroXMascotPlacement.LEFT_FULL_STANCE -> 34.dp
        ZeroXMascotPlacement.RIGHT_EMERGE -> 26.dp
        ZeroXMascotPlacement.LEFT_PEEK -> 24.dp
        ZeroXMascotPlacement.RIGHT_SHOULDER_POP -> 20.dp
    }

    val mascotWidth: Dp = when (placement) {
        ZeroXMascotPlacement.RIGHT_CORNER_HERO -> 136.dp
        ZeroXMascotPlacement.LEFT_FULL_STANCE -> 118.dp
        ZeroXMascotPlacement.RIGHT_EMERGE -> 128.dp
        ZeroXMascotPlacement.LEFT_PEEK -> 114.dp
        ZeroXMascotPlacement.RIGHT_SHOULDER_POP -> 108.dp
    }

    val mascotHeight: Dp = when (placement) {
        ZeroXMascotPlacement.RIGHT_CORNER_HERO -> 182.dp
        ZeroXMascotPlacement.LEFT_FULL_STANCE -> 198.dp
        ZeroXMascotPlacement.RIGHT_EMERGE -> 168.dp
        ZeroXMascotPlacement.LEFT_PEEK -> 152.dp
        ZeroXMascotPlacement.RIGHT_SHOULDER_POP -> 140.dp
    }

    val mascotRes = if (placement == ZeroXMascotPlacement.LEFT_FULL_STANCE) {
        ZeroXArtworkRegistry.MASCOT_FULL_CUTOUT
    } else {
        ZeroXArtworkRegistry.MASCOT_BUST_CUTOUT
    }

    val panelMinHeight: Dp = when (placement) {
        ZeroXMascotPlacement.RIGHT_CORNER_HERO -> 138.dp
        ZeroXMascotPlacement.LEFT_FULL_STANCE -> 148.dp
        ZeroXMascotPlacement.RIGHT_EMERGE -> 126.dp
        ZeroXMascotPlacement.LEFT_PEEK -> 116.dp
        ZeroXMascotPlacement.RIGHT_SHOULDER_POP -> 110.dp
    }

    val safeContentStartPadding = if (!isRight) (mascotWidth - 14.dp).coerceAtLeast(92.dp) else 18.dp
    val safeContentEndPadding = if (isRight) (mascotWidth - 16.dp).coerceAtLeast(92.dp) else 18.dp
    val eyebrowStartPadding = if (dismissibleKey != null && isRight) 32.dp else 0.dp
    val eyebrowEndPadding = if (dismissibleKey != null && !isRight) 32.dp else 0.dp

    val panelShape = RoundedCornerShape(24.dp)

    // Outer non-clipping frame: headroom lives on the inner Surface so the mascot physically
    // rises above the top rim with natural studio-portrait depth.
    Box(
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTagName)
    ) {
        // LAYER 0: Calm, obsidian-charcoal surface with subtle top rim light & soft studio ambiance
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = topHeadroom)
                .heightIn(min = panelMinHeight)
                .align(Alignment.BottomCenter)
                .zIndex(1f),
            shape = panelShape,
            color = Color(0xFF101521),
            tonalElevation = 2.dp,
            shadowElevation = 6.dp,
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.14f),
                        accentColor.copy(alpha = 0.18f),
                        Color.White.copy(alpha = 0.04f)
                    )
                )
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(panelShape)
                    .drawBehind {
                        // Gentle studio rim light behind the mascot — restrained, photographic, never neon
                        val glowX = if (isRight) size.width * 0.80f else size.width * 0.20f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    accentColor.copy(alpha = 0.16f),
                                    secondaryAccent.copy(alpha = 0.06f),
                                    Color.Transparent
                                ),
                                center = Offset(glowX, size.height * 0.34f),
                                radius = size.width * 0.48f
                            ),
                            radius = size.width * 0.48f,
                            center = Offset(glowX, size.height * 0.34f)
                        )
                        // Subtle warm bottom depth gradient to anchor the panel
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.03f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.20f)
                                )
                            )
                        )
                    }
            ) {
                if (backgroundResId != null && !suppressHeavyGraphics) {
                    Image(
                        painter = painterResource(id = backgroundResId),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .matchParentSize()
                            .alpha(0.11f)
                    )
                }

                // Clean, breathable editorial copy column
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = safeContentStartPadding,
                            end = safeContentEndPadding,
                            top = 16.dp,
                            bottom = 16.dp
                        ),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (eyebrow.isNotBlank()) {
                        Text(
                            text = eyebrow,
                            color = accentColor.copy(alpha = 0.90f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(
                                start = eyebrowStartPadding,
                                end = eyebrowEndPadding
                            )
                        )
                    }

                    Text(
                        text = title,
                        fontFamily = SpaceGroteskFontFamily,
                        color = TextPrimary,
                        fontSize = if (placement == ZeroXMascotPlacement.RIGHT_SHOULDER_POP) 16.sp else 18.sp,
                        lineHeight = if (placement == ZeroXMascotPlacement.RIGHT_SHOULDER_POP) 20.sp else 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.2).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = message,
                        color = TextSecondary.copy(alpha = 0.92f),
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (!foregroundChipText.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(1.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.06f),
                            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.10f))
                        ) {
                            Text(
                                text = foregroundChipText,
                                color = MetallicSilver,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (!actionLabel.isNullOrBlank() && onActionClick != null) {
                        Spacer(modifier = Modifier.height(3.dp))
                        ZeroXShadedButton(
                            text = actionLabel,
                            onClick = onActionClick,
                            tone = ZeroXButtonTone.STEEL_DARK,
                            fullWidth = false,
                            minHeight = 48.dp,
                            bevelDepth = 2.5.dp,
                            cornerRadius = 11.dp,
                            horizontalPadding = 14.dp,
                            fontSize = 12.5.sp,
                            modifier = Modifier.testTag("${testTagName}_action")
                        )
                    }
                }
            }
        }

        // LAYER 1: Subtle warm crimson halo behind emerging portrait (zero heavy blur)
        Box(
            modifier = Modifier
                .width(mascotWidth + 14.dp)
                .height(mascotHeight)
                .align(if (isRight) Alignment.BottomEnd else Alignment.BottomStart)
                .offset(x = if (isRight) 6.dp else (-6).dp, y = 0.dp)
                .zIndex(2f)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                ZeroXAccent.copy(alpha = 0.14f),
                                accentColor.copy(alpha = 0.05f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.50f, size.height * 0.44f),
                            radius = size.width * 0.50f
                        ),
                        radius = size.width * 0.50f,
                        center = Offset(size.width * 0.50f, size.height * 0.44f)
                    )
                }
        )

        // LAYER 2: Exact official ZeroX mascot transparent cutout extending cleanly past top rim
        Box(
            modifier = Modifier
                .width(mascotWidth)
                .height(mascotHeight)
                .align(if (isRight) Alignment.BottomEnd else Alignment.BottomStart)
                .offset(
                    x = when (placement) {
                        ZeroXMascotPlacement.RIGHT_EMERGE -> 2.dp
                        ZeroXMascotPlacement.RIGHT_CORNER_HERO -> 6.dp
                        ZeroXMascotPlacement.RIGHT_SHOULDER_POP -> 2.dp
                        ZeroXMascotPlacement.LEFT_PEEK -> (-4).dp
                        ZeroXMascotPlacement.LEFT_FULL_STANCE -> (-6).dp
                    },
                    y = 0.dp
                )
                .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
                .zIndex(3f)
        ) {
            Image(
                painter = painterResource(id = mascotRes),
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
                                0.78f to Color.Black,
                                1.0f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
            )
        }

        // Optional subtle dismiss button in the opposite upper corner (48dp touch target)
        if (dismissibleKey != null) {
            IconButton(
                onClick = {
                    ZeroXGuidanceStore.dismiss(context, dismissibleKey)
                    dismissed = true
                },
                modifier = Modifier
                    .align(if (isRight) Alignment.TopStart else Alignment.TopEnd)
                    .offset(y = topHeadroom + 2.dp)
                    .size(48.dp)
                    .zIndex(5f)
                    .testTag("mascot_guidance_dismiss_$dismissibleKey")
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.07f),
                    modifier = Modifier.size(26.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss tip",
                            tint = TextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}
