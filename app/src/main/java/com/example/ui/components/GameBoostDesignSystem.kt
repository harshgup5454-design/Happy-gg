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
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
 * Midnight black canvas with restrained crimson tactical ambient depth
 * and lightweight titanium blueprint grid lines.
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
                        CanvasMidnight,
                        Color(0xFF090A0E),
                        CanvasMidnightDeep
                    )
                )
            )
            .drawBehind {
                // Restrained crimson top-right ambient rim light
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ZeroXAccent.copy(alpha = 0.13f),
                            ZeroXAccentDeep.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.80f, size.height * 0.04f),
                        radius = size.width * 0.85f
                    ),
                    radius = size.width * 0.85f,
                    center = Offset(size.width * 0.80f, size.height * 0.04f)
                )
                // Subtle lower-left charcoal depth wash
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ZeroXAccentDeep.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.12f, size.height * 0.36f),
                        radius = size.width * 0.60f
                    ),
                    radius = size.width * 0.60f,
                    center = Offset(size.width * 0.12f, size.height * 0.36f)
                )
            }
    ) {
        if (showCharacterBackdrop) {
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
                                        hudCornerAccent.copy(alpha = 0.55f),
                                        Color.Transparent
                                    )
                                ),
                                start = Offset(size.width * 0.14f, 0.75.dp.toPx()),
                                end = Offset(size.width * 0.86f, 0.75.dp.toPx()),
                                strokeWidth = 1.5.dp.toPx(),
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
        Box(modifier = Modifier.fillMaxWidth()) {
            if (backgroundResId != null) {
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
        shape = RoundedCornerShape(12.dp),
        color = GlassSteel,
        border = BorderStroke(1.dp, SurfaceTitaniumBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            options.forEach { (item, label) ->
                val isSelected = item == selected
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) accentColor.copy(alpha = 0.22f) else Color.Transparent,
                    animationSpec = if (reducedMotion) tween(0) else tween(160),
                    label = "seg_bg"
                )
                val borderColor by animateColorAsState(
                    targetValue = if (isSelected) accentColor.copy(alpha = 0.65f) else Color.Transparent,
                    animationSpec = if (reducedMotion) tween(0) else tween(160),
                    label = "seg_border"
                )
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 38.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .clickable { onSelect(item) },
                    shape = RoundedCornerShape(9.dp),
                    color = bgColor,
                    border = if (isSelected) BorderStroke(1.dp, borderColor) else null
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelected) TextPrimary else TextSecondary,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
            // Slanted tactical gaming bar
            Canvas(modifier = Modifier.size(width = 10.dp, height = 10.dp)) {
                val path = Path().apply {
                    moveTo(size.width * 0.35f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width * 0.65f, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(path = path, color = accentColor)
            }
            Text(
                text = text.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                letterSpacing = 1.0.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(SurfaceTitaniumBorderBright.copy(alpha = 0.55f), Color.Transparent)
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

@Composable
fun PrimaryGradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    startColor: Color = ZeroXAccentBright,
    endColor: Color = ZeroXAccentDeep,
    contentColor: Color = Color.White
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled && !reducedMotion) 0.975f else 1f,
        animationSpec = spring(stiffness = 620f),
        label = "btn_scale"
    )

    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        shape = RoundedCornerShape(13.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = contentColor,
            disabledContainerColor = SurfaceTitaniumVariant,
            disabledContentColor = TextMuted
        ),
        border = BorderStroke(
            1.dp,
            if (enabled) {
                Brush.horizontalGradient(
                    colors = listOf(
                        ZeroXAccentSoft.copy(alpha = 0.82f),
                        MetallicSilver.copy(alpha = 0.45f)
                    )
                )
            } else {
                Brush.horizontalGradient(listOf(SurfaceTitaniumBorder, SurfaceTitaniumBorder))
            }
        ),
        contentPadding = PaddingValues(0.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(
                    if (enabled) {
                        Brush.horizontalGradient(colors = listOf(startColor, endColor))
                    } else {
                        Brush.horizontalGradient(colors = listOf(SurfaceTitaniumVariant, SurfaceTitaniumVariant))
                    }
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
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
                        tint = if (enabled) contentColor else TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = text,
                    color = if (enabled) contentColor else TextMuted,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.35.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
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
