package com.example.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = ZeroXAccentBright,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2A0C16),
    onPrimaryContainer = ZeroXAccentSoft,
    secondary = MetallicSilver,
    onSecondary = Color(0xFF0A0C12),
    secondaryContainer = SurfaceTitaniumElevated,
    onSecondaryContainer = MetallicSilver,
    tertiary = NeonGreen,
    onTertiary = Color(0xFF031A12),
    tertiaryContainer = SurfaceTitaniumVariant,
    onTertiaryContainer = SuccessGreenBright,
    background = CanvasMidnight,
    onBackground = TextPrimary,
    surface = SurfaceTitanium,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceTitaniumVariant,
    onSurfaceVariant = TextSecondary,
    outline = SurfaceTitaniumBorder,
    outlineVariant = SurfaceTitaniumBorderBright,
    error = NeonRed,
    onError = Color.White
)

val GameBoostShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun GameBoostTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = DarkColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context.findActivity()
            if (activity != null) {
                val window = activity.window
                try {
                    WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
                    WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = false
                } catch (_: Exception) {}
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = GameBoostShapes,
        content = content
    )
}
