package com.example.ui.screens

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.R
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlin.math.min

fun isRunningUnderRobolectric(): Boolean {
    return Build.FINGERPRINT.contains("robolectric", ignoreCase = true)
}

internal const val SPLASH_VIDEO_MAX_DURATION_MS = 7000L
internal const val SPLASH_VIDEO_FADE_OUT_MS = 180

/**
 * Computes TextureView X/Y scale multipliers relative to the view's stretched bounds
 * so the video keeps its exact native aspect ratio (fit-center, never stretched).
 */
internal fun computeFitCenterTextureScale(
    viewWidth: Int,
    viewHeight: Int,
    videoWidth: Int,
    videoHeight: Int
): Pair<Float, Float> {
    if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) {
        return 1f to 1f
    }
    val uniformScale = min(
        viewWidth.toFloat() / videoWidth.toFloat(),
        viewHeight.toFloat() / videoHeight.toFloat()
    )
    val scaledWidth = videoWidth * uniformScale
    val scaledHeight = videoHeight * uniformScale
    return (scaledWidth / viewWidth.toFloat()) to (scaledHeight / viewHeight.toFloat())
}

private fun applyFitCenterTransform(
    textureView: TextureView,
    videoWidth: Int,
    videoHeight: Int
) {
    val viewWidth = textureView.width
    val viewHeight = textureView.height
    if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return

    val (scaleX, scaleY) = computeFitCenterTextureScale(
        viewWidth = viewWidth,
        viewHeight = viewHeight,
        videoWidth = videoWidth,
        videoHeight = videoHeight
    )
    val matrix = Matrix()
    matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
    textureView.setTransform(matrix)
}

/**
 * Full-screen ZeroX Boost startup video overlay (`R.raw.zerox_startup_intro`, ~6.58s duration).
 * - Preserves 2K 9:16 aspect ratio with no stretching, player controls, borders, or text overlays.
 * - Honors reduced-motion / battery-saver preferences by skipping straight to the home screen.
 * - Plays to natural completion via MediaPlayer.OnCompletionListener, enforces a safe 7s max timeout,
 *   falls back safely on load/codec error, and supports tap-to-skip.
 */
@Composable
fun SplashTransitionOverlay(
    visible: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val reducedMotion = rememberReducedMotionEnabled()
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    var isVideoRendering by remember(visible) { mutableStateOf(false) }
    var isFadingOut by remember(visible) { mutableStateOf(false) }
    var dismissed by remember(visible) { mutableStateOf(false) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }

    fun triggerSmoothFinish(immediate: Boolean = false) {
        if (dismissed) return
        if (immediate) {
            dismissed = true
            isFadingOut = true
            currentOnDismiss()
        } else if (!isFadingOut) {
            isFadingOut = true
        }
    }

    // Reduced-motion fallback: skip playback immediately so home screen opens promptly
    LaunchedEffect(visible, reducedMotion) {
        if (!visible) return@LaunchedEffect
        if (reducedMotion) {
            triggerSmoothFinish(immediate = true)
            return@LaunchedEffect
        }
        // Safety timeout slightly above the ~6.58s video length so playback finishes cleanly on completion
        val playBudgetMs = (SPLASH_VIDEO_MAX_DURATION_MS - SPLASH_VIDEO_FADE_OUT_MS).coerceAtLeast(0L)
        delay(playBudgetMs)
        triggerSmoothFinish(immediate = false)
    }

    // Complete dismissal immediately after the brief fade-out transition
    LaunchedEffect(visible, isFadingOut) {
        if (visible && isFadingOut && !dismissed) {
            delay(SPLASH_VIDEO_FADE_OUT_MS.toLong())
            dismissed = true
            currentOnDismiss()
        }
    }

    val overlayAlpha by animateFloatAsState(
        targetValue = if (isFadingOut) 0f else 1f,
        animationSpec = tween(durationMillis = SPLASH_VIDEO_FADE_OUT_MS),
        label = "splash_overlay_alpha"
    )
    val videoAlpha by animateFloatAsState(
        targetValue = if (isVideoRendering) 1f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "splash_video_alpha"
    )

    DisposableEffect(lifecycleOwner, visible) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && visible && !dismissed) {
                runCatching { mediaPlayerRef?.pause() }
            } else if (event == Lifecycle.Event.ON_RESUME && visible && !dismissed && !isFadingOut) {
                runCatching {
                    mediaPlayerRef?.let { player ->
                        if (!player.isPlaying) player.start()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val player = mediaPlayerRef
            mediaPlayerRef = null
            if (player != null) {
                runCatching {
                    if (player.isPlaying) player.stop()
                }
                runCatching { player.release() }
            }
        }
    }

    AnimatedVisibility(
        visible = visible && !reducedMotion,
        enter = EnterTransition.None,
        exit = fadeOut(tween(durationMillis = 120))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(overlayAlpha)
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(videoAlpha)
                    .semantics { contentDescription = "ZeroX Boost startup animation" }
                    .testTag("splash_video_surface"),
                factory = { viewContext ->
                    var surfaceRef: Surface? = null
                    var videoW = 1440
                    var videoH = 2560

                    fun releaseResources(player: MediaPlayer?) {
                        if (player != null) {
                            runCatching {
                                if (player.isPlaying) player.stop()
                            }
                            runCatching { player.release() }
                        }
                        if (mediaPlayerRef === player) {
                            mediaPlayerRef = null
                        }
                        surfaceRef?.release()
                        surfaceRef = null
                    }

                    TextureView(viewContext).apply {
                        isOpaque = false
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(
                                surfaceTexture: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {
                                applyFitCenterTransform(this@apply, videoW, videoH)
                                if (reducedMotion || dismissed) return

                                val surface = Surface(surfaceTexture).also { surfaceRef = it }
                                val player = MediaPlayer()
                                mediaPlayerRef = player

                                try {
                                    val afd = context.resources.openRawResourceFd(R.raw.zerox_startup_intro)
                                    if (afd == null) {
                                        releaseResources(player)
                                        triggerSmoothFinish(immediate = true)
                                        return
                                    }
                                    afd.use { descriptor ->
                                        player.setDataSource(
                                            descriptor.fileDescriptor,
                                            descriptor.startOffset,
                                            descriptor.length
                                        )
                                    }
                                    player.setSurface(surface)
                                    player.isLooping = false
                                    player.setOnVideoSizeChangedListener { _, w, h ->
                                        if (w > 0 && h > 0) {
                                            videoW = w
                                            videoH = h
                                            applyFitCenterTransform(this@apply, w, h)
                                        }
                                    }
                                    player.setOnInfoListener { _, what, _ ->
                                        if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                                            isVideoRendering = true
                                        }
                                        false
                                    }
                                    player.setOnPreparedListener { mp ->
                                        if (dismissed || reducedMotion) {
                                            releaseResources(mp)
                                            return@setOnPreparedListener
                                        }
                                        isVideoRendering = true
                                        mp.start()
                                    }
                                    player.setOnCompletionListener {
                                        triggerSmoothFinish(immediate = false)
                                    }
                                    player.setOnErrorListener { mp, _, _ ->
                                        releaseResources(mp)
                                        triggerSmoothFinish(immediate = true)
                                        true
                                    }
                                    player.prepareAsync()
                                } catch (_: Throwable) {
                                    releaseResources(player)
                                    triggerSmoothFinish(immediate = true)
                                }
                            }

                            override fun onSurfaceTextureSizeChanged(
                                surfaceTexture: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {
                                applyFitCenterTransform(this@apply, videoW, videoH)
                            }

                            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                                releaseResources(mediaPlayerRef)
                                return true
                            }

                            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                        }
                    }
                }
            )

            // Full-screen tap-to-skip layer with no visible controls, borders, or text
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { triggerSmoothFinish(immediate = true) }
                    )
                    .testTag("splash_screen_overlay")
            )
        }
    }
}

@Composable
fun AboutGameBoostScreen(
    onBackClick: () -> Unit,
    onOpenHelpFaq: () -> Unit,
    onOpenPermissionCenter: () -> Unit
) {
    BackHandler { onBackClick() }

    GameBoostAppBackground {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("about_gameboost_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                GameBoostScreenHeader(
                    title = "About",
                    onBackClick = onBackClick,
                    backButtonTestTag = "about_back_button"
                )
            }

            item {
                GameBoostHeroCard {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ZeroXLogoMark(
                            size = 56.dp,
                            modifier = Modifier.testTag("about_brand_logo")
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "ZeroX BOOST",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                StatusPillBadge(text = "v${BuildConfig.VERSION_NAME}", color = ZeroXAccentSoft, showDot = false)
                            }
                            Text(
                                text = "Build ${BuildConfig.VERSION_CODE} • Target API 35",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            Text(
                                text = "Standard unrooted user space",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeonGreen
                            )
                        }
                    }
                }
            }

            item {
                SectionLabel("Principles", accentColor = ZeroXAccentBright)
            }

            item {
                GameBoostSurfaceCard {
                    AboutPrincipleItem(
                        icon = Icons.Default.VerifiedUser,
                        tint = NeonGreen,
                        title = "Honest Telemetry",
                        body = "Never fabricates FPS, server ping, or boost metrics. Restricted OS metrics are marked Unavailable."
                    )
                    HorizontalDivider(color = SurfaceTitaniumBorder)
                    AboutPrincipleItem(
                        icon = Icons.Default.Security,
                        tint = ZeroXAccentSoft,
                        title = "Anti-Cheat Safe",
                        body = "Zero library injection or game file patching. Sensitivity guides give clear reference values."
                    )
                    HorizontalDivider(color = SurfaceTitaniumBorder)
                    AboutPrincipleItem(
                        icon = Icons.Default.Restore,
                        tint = TextPrimary,
                        title = "Reversible Controls",
                        body = "Baseline brightness, timeout, rotation, and DND settings are saved locally and restored on exit."
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenHelpFaq,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("about_open_faq_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                        border = BorderStroke(1.dp, SurfaceTitaniumBorderBright)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Help & FAQ", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onOpenPermissionCenter,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ZeroXAccentSoft),
                        border = BorderStroke(1.dp, ZeroXAccentBright.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Permissions", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutPrincipleItem(
    icon: ImageVector,
    tint: Color,
    title: String,
    body: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            modifier = Modifier.size(38.dp),
            shape = RoundedCornerShape(10.dp),
            color = tint.copy(alpha = 0.14f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Text(body, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
}

private data class FaqEntry(
    val id: String,
    val category: String,
    val question: String,
    val answer: String
)

@Composable
fun HelpFaqScreen(
    onBackClick: () -> Unit,
    onOpenPermissionCenter: () -> Unit
) {
    BackHandler { onBackClick() }

    val faqs = remember {
        listOf(
            FaqEntry(
                id = "fps",
                category = "Telemetry",
                question = "Why does ZeroX Boost show FPS as Unavailable unless I log it?",
                answer = "On standard unrooted Android devices, the OS sandbox isolates each app's graphics surface buffer. Third-party apps cannot read another game's live render FPS without root, ADB, or OEM-privileged APIs. ZeroX Boost provides the Display Refresh Rate (Hz), PowerManager thermal status, and lets you log observed FPS from OEM overlays (like Xiaomi Game Turbo or Samsung Game Plugins)."
            ),
            FaqEntry(
                id = "overlay",
                category = "Overlay",
                question = "Floating sidebar doesn't appear on Xiaomi / HyperOS / MIUI",
                answer = "On Xiaomi, Redmi, and POCO devices, grant 'Display over other apps' in Permission Center AND enable 'Display pop-up windows while running in the background' inside Android Settings -> Apps -> ZeroX Boost -> Other permissions. Also disable battery optimization restrictions if the OS kills background services."
            ),
            FaqEntry(
                id = "ping",
                category = "Network",
                question = "How does Gateway Ping differ from in-game server ping?",
                answer = "Network Intelligence measures real TCP socket round-trip time (8.8.8.8:53), DNS resolution latency, and RFC 3393 jitter between your device and public internet infrastructure. Actual in-game ping depends on the distance to your specific match server."
            ),
            FaqEntry(
                id = "autopilot",
                category = "Autopilot",
                question = "What settings can Autopilot safely change and restore?",
                answer = "When authorized via Modify System Settings and Do Not Disturb Access, Autopilot adjusts Screen Brightness, Screen Timeout, Auto-Rotate lock, and DND interruption filter—and saves your original system baseline in local storage so settings revert when your session ends."
            ),
            FaqEntry(
                id = "pro",
                category = "Billing",
                question = "Do I need ZeroX Boost Pro to use diagnostics or the sidebar?",
                answer = "No. Core hardware telemetry, Game Space, Network Intelligence, Benchmark Lab, Aim Lab, ZeroX Autopilot, and the Floating Sidebar are 100% free. Optional ZeroX Boost Pro removes idle ads, unlocks Purple/Green/OLED sidebar accents, adds Pro profile presets, and expands report history/export."
            )
        )
    }

    var searchQuery by remember { mutableStateOf("") }
    var expandedId by remember { mutableStateOf<String?>("fps") }

    val filteredFaqs = remember(searchQuery, faqs) {
        if (searchQuery.isBlank()) faqs
        else faqs.filter {
            it.question.contains(searchQuery, ignoreCase = true) ||
                it.answer.contains(searchQuery, ignoreCase = true) ||
                it.category.contains(searchQuery, ignoreCase = true)
        }
    }

    GameBoostAppBackground {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("help_faq_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                GameBoostScreenHeader(
                    title = "Help & FAQ",
                    onBackClick = onBackClick,
                    backButtonTestTag = "faq_back_button"
                )
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search topics...", color = TextMuted, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = ZeroXAccentSoft) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search", tint = TextSecondary)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ZeroXAccentBright,
                        unfocusedBorderColor = SurfaceTitaniumBorder,
                        focusedContainerColor = SurfaceTitanium,
                        unfocusedContainerColor = SurfaceTitanium,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (filteredFaqs.isEmpty()) {
                item {
                    GameBoostEmptyState(
                        icon = Icons.Default.SearchOff,
                        title = "No Matches",
                        description = "Try 'overlay', 'ping', 'FPS', or 'Autopilot'.",
                        actionLabel = "Clear",
                        onActionClick = { searchQuery = "" }
                    )
                }
            } else {
                items(filteredFaqs, key = { it.id }) { faq ->
                    val isExpanded = expandedId == faq.id
                    GameBoostSurfaceCard(
                        borderColor = if (isExpanded) ZeroXAccentBright.copy(alpha = 0.55f) else SurfaceTitaniumBorder,
                        modifier = Modifier.clickable {
                            expandedId = if (isExpanded) null else faq.id
                        }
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
                                StatusPillBadge(text = faq.category.uppercase(), color = ZeroXAccentSoft, showDot = false)
                                Text(
                                    text = faq.question,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary
                                )
                            }
                            Icon(
                                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (isExpanded) "Collapse" else "Expand",
                                tint = ZeroXAccentSoft
                            )
                        }
                        AnimatedVisibility(visible = isExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                HorizontalDivider(color = SurfaceTitaniumBorder)
                                Text(
                                    text = faq.answer,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            item {
                GameBoostSurfaceCard(
                    containerColor = SurfaceTitaniumElevated,
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Permission Help", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("Check Android permission status.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Button(
                            onClick = onOpenPermissionCenter,
                            colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Open", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
