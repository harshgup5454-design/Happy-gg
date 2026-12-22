package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ZeroXWorkloadCounters
import com.example.ui.theme.*

/**
 * Geometric ZeroX "X" emblem in brushed obsidian and luminous crimson.
 */
@Composable
fun ZeroXLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    accentColor: Color = ZeroXAccentBright,
    containerColor: Color = SurfaceTitaniumElevated,
    contentDescriptionText: String? = "ZeroX Boost Logo"
) {
    Surface(
        modifier = modifier
            .size(size)
            .let {
                if (!contentDescriptionText.isNullOrBlank()) {
                    it.semantics { contentDescription = contentDescriptionText }
                } else it
            },
        shape = RoundedCornerShape((size.value * 0.28f).dp),
        color = containerColor,
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                colors = listOf(
                    accentColor.copy(alpha = 0.78f),
                    MetallicSilverBorder.copy(alpha = 0.72f)
                )
            )
        )
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_zerox_logo),
                contentDescription = contentDescriptionText,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape((size.value * 0.28f).dp))
            )
        }
    }
}

/**
 * Official ZeroX Mascot Character Portrait in tactical red/black esports styling.
 */
@Composable
fun ZeroXMascotImage(
    modifier: Modifier = Modifier,
    contentDescription: String? = "ZeroX Mascot Character",
    fullBody: Boolean = false,
    accentBorderColor: Color = ZeroXAccentBright
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = Color.Black,
        border = BorderStroke(1.5.dp, accentBorderColor.copy(alpha = 0.72f))
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(
                    id = if (fullBody) ZeroXArtworkRegistry.MASCOT_FULL else ZeroXArtworkRegistry.MASCOT_PORTRAIT
                ),
                contentDescription = contentDescription,
                contentScale = if (fullBody) ContentScale.Fit else ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Contextual Character Guidance Banner featuring the official ZeroX mascot character.
 */
@Composable
fun ZeroXCharacterGuidanceBanner(
    modifier: Modifier = Modifier,
    message: String,
    title: String = "ZeroX Guide",
    accentColor: Color = ZeroXAccentBright,
    onDismiss: (() -> Unit)? = null
) {
    GameBoostSurfaceCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = SurfaceTitanium,
        borderColor = accentColor.copy(alpha = 0.50f),
        hudCornerAccent = accentColor,
        contentPadding = PaddingValues(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ZeroXMascotImage(
                modifier = Modifier.size(52.dp),
                accentBorderColor = accentColor
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    fontSize = 11.5.sp
                )
            }
            if (onDismiss != null) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Dismiss guidance",
                        tint = TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * Deep navy & midnight charcoal gaming canvas with balanced crimson, electric cyan,
 * and subtle royal violet ambient accents — lightweight and vibrant without heavy blur.
 */
@Composable
fun GameBoostAppBackground(
    modifier: Modifier = Modifier,
    showCharacterBackdrop: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0A1122),
                        CanvasMidnight,
                        CanvasMidnightDeep
                    )
                )
            )
            .drawBehind {
                // Balanced top-right electric cyan gaming rim
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ZeroXCyan.copy(alpha = 0.11f),
                            ZeroXBlue.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.88f, size.height * 0.06f),
                        radius = size.width * 0.72f
                    ),
                    radius = size.width * 0.72f,
                    center = Offset(size.width * 0.88f, size.height * 0.06f)
                )
                // Warm crimson ZeroX brand wash on upper-left
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ZeroXAccent.copy(alpha = 0.10f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.10f, size.height * 0.18f),
                        radius = size.width * 0.65f
                    ),
                    radius = size.width * 0.65f,
                    center = Offset(size.width * 0.10f, size.height * 0.18f)
                )
                // Subtle royal violet depth near bottom
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ZeroXViolet.copy(alpha = 0.07f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.50f, size.height * 0.86f),
                        radius = size.width * 0.78f
                    ),
                    radius = size.width * 0.78f,
                    center = Offset(size.width * 0.50f, size.height * 0.86f)
                )
            }
    ) {
        val suppressHeavyGraphics = rememberSuppressHeavyGraphics()
        LaunchedEffect(showCharacterBackdrop, suppressHeavyGraphics) {
            if (showCharacterBackdrop && suppressHeavyGraphics) {
                ZeroXWorkloadCounters.lowEndBackdropBitmapsSkipped.incrementAndGet()
            }
        }
        if (showCharacterBackdrop && !suppressHeavyGraphics) {
            Image(
                painter = painterResource(id = R.drawable.img_esports_player_bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopEnd,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .alpha(0.24f)
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to CanvasMidnight.copy(alpha = 0.18f),
                            0.36f to CanvasMidnight.copy(alpha = 0.74f),
                            0.62f to CanvasMidnight
                        )
                    )
                    .background(
                        Brush.horizontalGradient(
                            0.0f to CanvasMidnight.copy(alpha = 0.90f),
                            0.44f to CanvasMidnight.copy(alpha = 0.42f),
                            1.0f to Color.Transparent
                        )
                    )
            )
        }
        content()
    }
}

/**
 * Battery-friendly, reduced-motion-aware entrance transition for primary command cards.
 */
@Composable
fun TacticalCardEntrance(
    delayMillis: Int = 0,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val reducedMotion = rememberReducedMotionEnabled()
    if (reducedMotion) {
        Box(modifier = modifier) { content() }
    } else {
        var visible by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(Unit) { visible = true }
        AnimatedVisibility(
            visible = visible,
            modifier = modifier,
            enter = fadeIn(animationSpec = tween(durationMillis = 220, delayMillis = delayMillis)) +
                slideInVertically(
                    animationSpec = tween(durationMillis = 240, delayMillis = delayMillis),
                    initialOffsetY = { (it * 0.08f).toInt() }
                ),
            exit = androidx.compose.animation.ExitTransition.None
        ) {
            content()
        }
    }
}

@Composable
fun GameBoostScreenHeader(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = ZeroXAccentBright,
    onBackClick: (() -> Unit)? = null,
    backButtonTestTag: String? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBackClick != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceTitaniumElevated,
                    border = BorderStroke(1.dp, SurfaceTitaniumBorderBright.copy(alpha = 0.8f)),
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onBackClick)
                        .let { if (backButtonTestTag != null) it.testTag(backButtonTestTag) else it }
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
            } else if (icon != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(24.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(iconTint)
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceTitaniumElevated,
                        border = BorderStroke(1.dp, iconTint.copy(alpha = 0.35f)),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MetallicSilver,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (trailingContent != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailingContent()
        }
    }
}

/**
 * Engineered obsidian gaming module card with subtle metallic top sheen
 * and optional tactical HUD corner reticle marks.
 */
@Composable
fun GameBoostSurfaceCard(
    modifier: Modifier = Modifier,
    containerColor: Color = SurfaceTitanium,
    borderColor: Color = SurfaceTitaniumBorder,
    cornerRadius: Dp = 16.dp,
    hudCornerAccent: Color? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val resolvedContainer = if (containerColor == DarkSurface) SurfaceTitanium else if (containerColor == DarkSurfaceElevated) SurfaceTitaniumElevated else containerColor
    val isDefaultBorder = borderColor == DarkSurfaceBorder || borderColor == SurfaceTitaniumBorder
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = resolvedContainer,
        border = BorderStroke(
            width = 1.dp,
            color = if (isDefaultBorder) SurfaceTitaniumBorder.copy(alpha = 0.90f) else borderColor.copy(alpha = 0.78f)
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.028f),
                            Color.Transparent
                        )
                    )
                )
                .then(
                    if (hudCornerAccent != null) {
                        Modifier.drawWithContent {
                            drawContent()
                            drawLine(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.White.copy(alpha = 0.16f),
                                        hudCornerAccent.copy(alpha = 0.28f),
                                        Color.White.copy(alpha = 0.12f),
                                        Color.Transparent
                                    )
                                ),
                                start = Offset(size.width * 0.10f, 0.75.dp.toPx()),
                                end = Offset(size.width * 0.90f, 0.75.dp.toPx()),
                                strokeWidth = 1.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
        }
    }
}

/**
 * Brushed titanium & cyber-teal gaming console hero card with titanium hex backdrop
 * and dual-tone cyan/indigo horizon lighting.
 */
@Composable
fun GameBoostHeroCard(
    modifier: Modifier = Modifier,
    accentStart: Color = ZeroXAccentBright,
    accentEnd: Color = MetallicSilverBorder,
    cornerRadius: Dp = 18.dp,
    @DrawableRes backgroundResId: Int? = R.drawable.img_cockpit_titanium,
    rightAlignedArtwork: Boolean = false,
    artworkAspectRatio: Float = 1f,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    contentSpacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = SurfaceTitanium,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    accentStart.copy(alpha = 0.72f),
                    SurfaceTitaniumBorderBright.copy(alpha = 0.82f),
                    accentEnd.copy(alpha = 0.52f)
                )
            )
        )
    ) {
        val suppressHeavyGraphics = rememberSuppressHeavyGraphics()
        LaunchedEffect(backgroundResId, suppressHeavyGraphics) {
            if (backgroundResId != null && suppressHeavyGraphics) {
                ZeroXWorkloadCounters.lowEndBackdropBitmapsSkipped.incrementAndGet()
            }
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            if (backgroundResId != null && !suppressHeavyGraphics) {
                if (rightAlignedArtwork) {
                    Box(modifier = Modifier.matchParentSize()) {
                        Image(
                            painter = painterResource(id = backgroundResId),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                            modifier = Modifier
                                .fillMaxHeight()
                                .aspectRatio(artworkAspectRatio, matchHeightConstraintsFirst = true)
                                .align(Alignment.CenterEnd)
                                .alpha(0.78f)
                        )
                    }
                } else {
                    Image(
                        painter = painterResource(id = backgroundResId),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .matchParentSize()
                            .alpha(0.36f)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (rightAlignedArtwork) {
                            Modifier
                                .background(
                                    Brush.horizontalGradient(
                                        0.0f to CanvasMidnight.copy(alpha = 0.96f),
                                        0.42f to SurfaceTitanium.copy(alpha = 0.80f),
                                        0.74f to SurfaceTitanium.copy(alpha = 0.24f),
                                        1.0f to CanvasMidnight.copy(alpha = 0.22f)
                                    )
                                )
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to Color.Transparent,
                                        0.52f to CanvasMidnight.copy(alpha = 0.45f),
                                        1.0f to CanvasMidnight.copy(alpha = 0.84f)
                                    )
                                )
                        } else {
                            Modifier.background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        SurfaceTitanium.copy(alpha = 0.50f),
                                        CanvasMidnight.copy(alpha = 0.90f)
                                    )
                                )
                            )
                        }
                    )
                    .drawBehind {
                        // Restrained crimson ambient glow behind right artwork
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    accentStart.copy(alpha = 0.14f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.84f, size.height * 0.30f),
                                radius = size.width * 0.50f
                            ),
                            radius = size.width * 0.50f,
                            center = Offset(size.width * 0.84f, size.height * 0.30f)
                        )
                        // Subtle top crimson hairline
                        drawLine(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    accentStart.copy(alpha = 0.65f),
                                    Color.Transparent
                                )
                            ),
                            start = Offset(size.width * 0.12f, 0.75.dp.toPx()),
                            end = Offset(size.width * 0.88f, 0.75.dp.toPx()),
                            strokeWidth = 1.5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(contentSpacing),
                content = content
            )
        }
    }
}

/**
 * 240-degree tactical telemetry arc gauge with track, glowing active arc, and end beacon.
 */
@Composable
fun TelemetryArcGauge(
    progress: Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 4.dp,
    trackColor: Color = SurfaceTitaniumVariant,
    centerContent: @Composable BoxScope.() -> Unit = {}
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val clampedTarget = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clampedTarget,
        animationSpec = if (reducedMotion) tween(0) else spring(dampingRatio = 0.88f, stiffness = 340f),
        label = "arc_progress"
    )
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f + 1.dp.toPx()
            val arcSize = Size(
                (size.width - inset * 2f).coerceAtLeast(1f),
                (size.height - inset * 2f).coerceAtLeast(1f)
            )
            val startAngle = 145f
            val sweepTotal = 250f

            drawArc(
                color = trackColor,
                startAngle = startAngle,
                sweepAngle = sweepTotal,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            val activeSweep = (sweepTotal * animatedProgress).coerceAtLeast(if (animatedProgress > 0f) 6f else 0f)
            if (activeSweep > 0f) {
                // Soft glow under arc
                drawArc(
                    color = accentColor.copy(alpha = 0.24f),
                    startAngle = startAngle,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx * 2.1f, cap = StrokeCap.Round)
                )
                drawArc(
                    color = accentColor,
                    startAngle = startAngle,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }
        centerContent()
    }
}

/**
 * Compact segmented hardware progress bar for telemetry cards.
 */
@Composable
fun TacticalProgressBar(
    progress: Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 5.dp
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0.03f, 1f),
        animationSpec = if (reducedMotion) tween(0) else spring(dampingRatio = 0.9f, stiffness = 360f),
        label = "tactical_progress"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(999.dp))
            .background(SurfaceTitaniumVariant)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(animatedProgress)
                .clip(RoundedCornerShape(999.dp))
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(accentColor.copy(alpha = 0.72f), accentColor)
                    )
                )
        )
    }
}

/**
 * Tactical segmented console switch with glowing active capsule.
 */
@Composable
fun <T> ZeroXSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = ZeroXAccentBright
) {
    val reducedMotion = rememberReducedMotionEnabled()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF0A0F1A),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { (item, label) ->
                val isSelected = item == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) {
                                Brush.verticalGradient(
                                    colors = listOf(
                                        accentColor.copy(alpha = 0.30f),
                                        accentColor.copy(alpha = 0.14f)
                                    )
                                )
                            } else {
                                Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                            }
                        )
                        .then(
                            if (isSelected) {
                                Modifier.drawWithContent {
                                    drawContent()
                                    drawLine(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color.White.copy(alpha = 0.30f),
                                                Color.Transparent
                                            )
                                        ),
                                        start = Offset(size.width * 0.14f, 0.8.dp.toPx()),
                                        end = Offset(size.width * 0.86f, 0.8.dp.toPx()),
                                        strokeWidth = 1.dp.toPx(),
                                        cap = StrokeCap.Round
                                    )
                                }
                            } else Modifier
                        )
                        .clickable { onSelect(item) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) TextPrimary else TextSecondary,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun SectionLabel(
    text: String,
    accentColor: Color = ZeroXAccentBright,
    trailingAction: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Refined console vertical pill marker instead of harsh slanted sci-fi polygon
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(accentColor, accentColor.copy(alpha = 0.35f))
                        )
                    )
            )
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                color = TextPrimary.copy(alpha = 0.92f),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color.White.copy(alpha = 0.12f), Color.Transparent)
                        )
                    )
            )
        }
        if (trailingAction != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailingAction()
        }
    }
}

@Composable
fun StatusPillBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    showDot: Boolean = true
) {
    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.13f),
        border = BorderStroke(0.9.dp, color.copy(alpha = 0.36f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(color)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Distinct hardware-shaded gaming button tones for clear visual hierarchy without
 * altering legacy brand constants tested by foundation assertions.
 */
enum class ZeroXButtonTone {
    /** Warm scarlet-ember motorsport crimson — hero Launch, Play & primary CTAs. */
    CRIMSON_EMBER,

    /** Brushed gunmetal steel keycap — secondary actions, Customize, Restore & Quick Boost. */
    STEEL_DARK,

    /** Deep tactical emerald — Game Preparation, safe apply & verified ready states. */
    EMERALD_READY,

    /** Deep electric cyan — network, hardware audit & Boost access actions. */
    CYAN_PULSE
}

/**
 * Tactile 3D-shaded gaming button inspired by console controller triggers & anodized keycaps:
 *  - Physical bottom bevel lip that gives grounded depth
 *  - Multi-stop vertical surface shading (warm catchlight -> rich midtone -> velvety lower shadow)
 *  - Top specular glass rim sheen fading smoothly to the edges
 *  - Subtle ambient glow beneath enabled primary actions
 *  - Spring-driven press depression (face physically sinks into the bevel when tapped!)
 *
 * Lightweight pure Compose Canvas/Brush — zero RenderEffect blur overhead on 2–4 GB RAM phones.
 */
@Composable
fun ZeroXShadedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    tone: ZeroXButtonTone = ZeroXButtonTone.CRIMSON_EMBER,
    cornerRadius: Dp = 14.dp,
    bevelDepth: Dp = 3.5.dp,
    contentColor: Color = Color.White,
    customTopColor: Color? = null,
    customMidColor: Color? = null,
    customBottomColor: Color? = null,
    customBevelColor: Color? = null,
    minHeight: Dp = 48.dp,
    horizontalPadding: Dp = 18.dp,
    fontSize: androidx.compose.ui.unit.TextUnit = 14.sp,
    fullWidth: Boolean = true
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val topColor = customTopColor ?: when (tone) {
        ZeroXButtonTone.CRIMSON_EMBER -> ZeroXLaunchTop
        ZeroXButtonTone.STEEL_DARK -> ZeroXKeycapTop
        ZeroXButtonTone.EMERALD_READY -> ZeroXEmeraldBtnTop
        ZeroXButtonTone.CYAN_PULSE -> ZeroXCyanBtnTop
    }
    val midColor = customMidColor ?: when (tone) {
        ZeroXButtonTone.CRIMSON_EMBER -> ZeroXLaunchMid
        ZeroXButtonTone.STEEL_DARK -> ZeroXKeycapMid
        ZeroXButtonTone.EMERALD_READY -> ZeroXEmeraldBtnMid
        ZeroXButtonTone.CYAN_PULSE -> ZeroXCyanBtnMid
    }
    val bottomColor = customBottomColor ?: when (tone) {
        ZeroXButtonTone.CRIMSON_EMBER -> ZeroXLaunchBottom
        ZeroXButtonTone.STEEL_DARK -> ZeroXKeycapBottom
        ZeroXButtonTone.EMERALD_READY -> ZeroXEmeraldBtnBottom
        ZeroXButtonTone.CYAN_PULSE -> ZeroXCyanBtnBottom
    }
    val bevelColor = customBevelColor ?: when (tone) {
        ZeroXButtonTone.CRIMSON_EMBER -> ZeroXLaunchBevel
        ZeroXButtonTone.STEEL_DARK -> ZeroXKeycapBevel
        ZeroXButtonTone.EMERALD_READY -> ZeroXEmeraldBtnBevel
        ZeroXButtonTone.CYAN_PULSE -> ZeroXCyanBtnBevel
    }
    val highlightColor = when (tone) {
        ZeroXButtonTone.CRIMSON_EMBER -> ZeroXLaunchHighlight.copy(alpha = 0.62f)
        ZeroXButtonTone.STEEL_DARK -> Color.White.copy(alpha = 0.24f)
        ZeroXButtonTone.EMERALD_READY -> Color(0xFFA7F3D0).copy(alpha = 0.56f)
        ZeroXButtonTone.CYAN_PULSE -> Color(0xFFA5F3FC).copy(alpha = 0.56f)
    }
    val glowColor = when (tone) {
        ZeroXButtonTone.CRIMSON_EMBER -> ZeroXLaunchMid.copy(alpha = 0.34f)
        ZeroXButtonTone.STEEL_DARK -> Color.Black.copy(alpha = 0.30f)
        ZeroXButtonTone.EMERALD_READY -> ZeroXEmeraldBtnMid.copy(alpha = 0.28f)
        ZeroXButtonTone.CYAN_PULSE -> ZeroXCyanBtnMid.copy(alpha = 0.28f)
    }

    val pressOffsetDp by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (isPressed && enabled) (bevelDepth - 1.dp).coerceAtLeast(1.dp) else 0.dp,
        animationSpec = if (reducedMotion) tween(0) else spring(dampingRatio = 0.68f, stiffness = 820f),
        label = "shaded_btn_press"
    )
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled && !reducedMotion) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 800f),
        label = "shaded_btn_scale"
    )

    val shape = RoundedCornerShape(cornerRadius)
    val resolvedTextColor = if (enabled) contentColor else TextMuted

    Box(
        modifier = modifier
            .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = minHeight)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .drawBehind {
                if (enabled && tone != ZeroXButtonTone.STEEL_DARK) {
                    // Grounded soft ambient underglow (no heavy blur shader)
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colors = listOf(glowColor, Color.Transparent),
                            center = Offset(size.width * 0.5f, size.height * 0.85f),
                            radius = size.width * 0.62f
                        ),
                        topLeft = Offset(0f, 2.dp.toPx()),
                        size = Size(size.width, size.height + 2.dp.toPx()),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerRadius.toPx())
                    )
                }
            }
            .clip(shape)
            .clickable(
                enabled = enabled,
                role = androidx.compose.ui.semantics.Role.Button,
                interactionSource = interactionSource,
                indication = ripple(color = Color.White.copy(alpha = 0.28f)),
                onClick = onClick
            )
    ) {
        // Bottom 3D bevel base lip
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(shape)
                .background(if (enabled) bevelColor else Color(0xFF101520))
                .then(
                    if (enabled && tone == ZeroXButtonTone.STEEL_DARK) {
                        Modifier.background(Color.Black.copy(alpha = 0.20f))
                    } else Modifier
                )
        )

        // Elevated shaded top keycap face — depresses physically into bevel when pressed
        Box(
            modifier = Modifier
                .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
                .padding(bottom = bevelDepth)
                .offset(y = pressOffsetDp)
                .heightIn(min = (minHeight - bevelDepth).coerceAtLeast(42.dp))
                .clip(shape)
                .background(
                    if (enabled) {
                        Brush.verticalGradient(
                            0.0f to topColor,
                            0.46f to midColor,
                            1.0f to bottomColor
                        )
                    } else {
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF1C2333), Color(0xFF151B28))
                        )
                    }
                )
                .drawWithContent {
                    drawContent()
                    if (enabled) {
                        // Soft upper-half satin glass sheen mimicking anodized console triggers
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to Color.White.copy(alpha = if (tone == ZeroXButtonTone.STEEL_DARK) 0.09f else 0.16f),
                                0.42f to Color.White.copy(alpha = 0.02f),
                                0.43f to Color.Transparent,
                                1.0f to Color.Black.copy(alpha = 0.14f)
                            )
                        )
                        // Crisp specular top edge catchlight
                        drawLine(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    highlightColor,
                                    highlightColor,
                                    Color.Transparent
                                )
                            ),
                            start = Offset(size.width * 0.08f, 1.dp.toPx()),
                            end = Offset(size.width * 0.92f, 1.dp.toPx()),
                            strokeWidth = 1.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
                .padding(horizontal = horizontalPadding, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = resolvedTextColor,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(7.dp))
                }
                Text(
                    text = text,
                    color = resolvedTextColor,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = fontSize),
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.25.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Physical 48.dp gunmetal keycap icon button with top specular glint, 2.5.dp bevel lip,
 * and optional active accent glow (used for Favorite, Details, Back, Settings, etc.).
 */
@Composable
fun ZeroXShadedIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconSize: Dp = 20.dp,
    tint: Color = MetallicSilver,
    isActive: Boolean = false,
    activeAccent: Color = ZeroXGoldHighlight,
    activeBevel: Color = ZeroXGoldBevel
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressOffsetDp by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (isPressed) 2.dp else 0.dp,
        animationSpec = if (reducedMotion) tween(0) else spring(dampingRatio = 0.68f, stiffness = 820f),
        label = "keycap_icon_press"
    )
    val shape = RoundedCornerShape(13.dp)

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                role = androidx.compose.ui.semantics.Role.Button,
                interactionSource = interactionSource,
                indication = ripple(color = if (isActive) activeAccent else Color.White.copy(alpha = 0.22f)),
                onClick = onClick
            )
    ) {
        // Bottom bevel lip
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(if (isActive) activeBevel.copy(alpha = 0.85f) else ZeroXKeycapBevel)
        )
        // Top keycap face
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 2.5.dp)
                .offset(y = pressOffsetDp)
                .clip(shape)
                .background(
                    if (isActive) {
                        Brush.verticalGradient(
                            colors = listOf(
                                activeAccent.copy(alpha = 0.28f),
                                Color(0xFF1F2436)
                            )
                        )
                    } else {
                        Brush.verticalGradient(
                            colors = listOf(ZeroXKeycapTop, ZeroXKeycapBottom)
                        )
                    }
                )
                .drawWithContent {
                    drawContent()
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                (if (isActive) activeAccent else Color.White).copy(alpha = if (isActive) 0.55f else 0.22f),
                                Color.Transparent
                            )
                        ),
                        start = Offset(this@drawWithContent.size.width * 0.14f, 0.9.dp.toPx()),
                        end = Offset(this@drawWithContent.size.width * 0.86f, 0.9.dp.toPx()),
                        strokeWidth = 1.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isActive) activeAccent else tint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
fun PrimaryGradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    startColor: Color = ZeroXLaunchTop,
    endColor: Color = ZeroXLaunchBottom,
    contentColor: Color = Color.White
) {
    val usesCustomColors = startColor != ZeroXLaunchTop || endColor != ZeroXLaunchBottom
    val midColor = if (usesCustomColors) {
        androidx.compose.ui.graphics.lerp(startColor, endColor, 0.45f)
    } else {
        ZeroXLaunchMid
    }
    val bevelColor = if (usesCustomColors) {
        androidx.compose.ui.graphics.lerp(endColor, Color.Black, 0.48f)
    } else {
        ZeroXLaunchBevel
    }
    ZeroXShadedButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        icon = icon,
        enabled = enabled,
        tone = ZeroXButtonTone.CRIMSON_EMBER,
        contentColor = contentColor,
        customTopColor = if (usesCustomColors) startColor else null,
        customMidColor = if (usesCustomColors) midColor else null,
        customBottomColor = if (usesCustomColors) endColor else null,
        customBevelColor = if (usesCustomColors) bevelColor else null
    )
}

@Composable
fun GameBoostEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    accentColor: Color = ZeroXAccentBright,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryActionClick: (() -> Unit)? = null,
    compact: Boolean = false
) {
    GameBoostSurfaceCard(
        modifier = modifier,
        containerColor = SurfaceTitanium,
        borderColor = SurfaceTitaniumBorder,
        hudCornerAccent = accentColor.copy(alpha = 0.55f),
        contentPadding = PaddingValues(if (compact) 14.dp else 20.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accentColor.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                modifier = Modifier.size(if (compact) 40.dp else 48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accentColor,
                        modifier = Modifier.size(if (compact) 22.dp else 26.dp)
                    )
                }
            }
            Text(
                text = title,
                style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            if (description.isNotBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!actionLabel.isNullOrBlank() && onActionClick != null) {
                Button(
                    onClick = onActionClick,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .heightIn(min = 48.dp)
                ) {
                    Text(
                        text = actionLabel,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            if (!secondaryActionLabel.isNullOrBlank() && onSecondaryActionClick != null) {
                TextButton(
                    onClick = onSecondaryActionClick,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = secondaryActionLabel,
                        color = TextSecondary,
                        fontWeight = FontWeight.Medium,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

/**
 * Calm, reduced-motion-aware loading skeleton.
 */
@Composable
fun GameBoostLoadingSkeleton(
    itemCount: Int = 3,
    modifier: Modifier = Modifier,
    statusLabel: String? = null
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val isUiActive = rememberIsUiActive()

    val alpha = if (reducedMotion || !isUiActive) {
        0.38f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "skeleton_pulse")
        val animatedAlpha by infiniteTransition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.42f,
            animationSpec = infiniteRepeatable(
                animation = tween(1100, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "skeleton_alpha"
        )
        animatedAlpha
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!statusLabel.isNullOrBlank()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 2.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = ZeroXAccentBright,
                    trackColor = SurfaceTitaniumVariant
                )
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
            }
        }
        repeat(itemCount) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(12.dp),
                color = SurfaceTitaniumVariant.copy(alpha = alpha),
                border = BorderStroke(1.dp, SurfaceTitaniumBorder.copy(alpha = 0.45f))
            ) {}
        }
    }
}

@Composable
fun GameBoostErrorBanner(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    isWarning: Boolean = false,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryActionClick: (() -> Unit)? = null
) {
    val tint = if (isWarning) NeonOrange else NeonRed
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = tint.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = title,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = tint,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if ((!actionLabel.isNullOrBlank() && onActionClick != null) ||
                (!secondaryActionLabel.isNullOrBlank() && onSecondaryActionClick != null)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!secondaryActionLabel.isNullOrBlank() && onSecondaryActionClick != null) {
                        TextButton(
                            onClick = onSecondaryActionClick,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(secondaryActionLabel, color = TextSecondary, fontWeight = FontWeight.Medium)
                        }
                    }
                    if (!actionLabel.isNullOrBlank() && onActionClick != null) {
                        TextButton(
                            onClick = onActionClick,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(actionLabel, color = tint, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
