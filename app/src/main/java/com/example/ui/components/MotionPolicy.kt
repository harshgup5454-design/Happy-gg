package com.example.ui.components

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.LowEndModeManager
import com.example.data.LowEndModeState

@Volatile
private var thermalOrLowMemorySuppressionActive: Boolean = false

fun setThermalOrLowMemoryMotionSuppression(active: Boolean) {
    thermalOrLowMemorySuppressionActive = active
}

fun isThermalOrLowMemoryMotionSuppressed(): Boolean = thermalOrLowMemorySuppressionActive

/**
 * Evaluates Android system reduced-motion & battery saver settings so animations stay
 * respectful of user preferences and battery life. Also respects thermal or low-memory
 * suppression driven by AdaptivePolicyEngine.
 */
fun isReducedMotionOrBatterySaverActive(context: Context): Boolean {
    if (thermalOrLowMemorySuppressionActive) {
        return true
    }
    val animatorScaleDisabled = try {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1.0f
        ) == 0f
    } catch (_: Exception) {
        false
    }

    val powerSaveMode = try {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isPowerSaveMode == true
    } catch (_: Exception) {
        false
    }

    return animatorScaleDisabled || powerSaveMode
}

@Composable
fun rememberLowEndModeState(): LowEndModeState {
    val state by LowEndModeManager.state.collectAsStateWithLifecycle()
    return state
}

@Composable
fun rememberSuppressHeavyGraphics(): Boolean {
    val lowEndState = rememberLowEndModeState()
    return lowEndState.suppressHeavyBackdropBitmaps
}

@Composable
fun rememberReducedMotionEnabled(): Boolean {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lowEndState = rememberLowEndModeState()
    var reducedMotion by remember(context) {
        mutableStateOf(isReducedMotionOrBatterySaverActive(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME || event == Lifecycle.Event.ON_START) {
                reducedMotion = isReducedMotionOrBatterySaverActive(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return reducedMotion || lowEndState.reduceAnimations
}

@Composable
fun rememberIsUiActive(): Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isActive by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isActive = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return isActive
}
