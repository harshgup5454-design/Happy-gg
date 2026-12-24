package com.example.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/**
 * Lightweight, touch-passthrough Android View that draws the user's selected crosshair reticle
 * in the center of the display while the Floating Gaming Overlay service is running.
 *
 * Optimized for low-RAM devices: caches density and paint colors to avoid allocations in onDraw().
 * Honest utility: Does not modify CPU clocks, GPU drivers, or claim to improve aim, FPS, or game performance.
 */
internal class CrosshairOverlayView(context: Context) : View(context) {

    private val density: Float = context.resources.displayMetrics.density

    var reticleStyle: String = "Cross"
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var reticleColorName: String = "Crimson"
        set(value) {
            if (field != value) {
                field = value
                updateColorCache()
                invalidate()
            }
        }

    var reticleOpacity: Float = 0.85f
        set(value) {
            val clamped = value.coerceIn(0.25f, 1.0f)
            if (field != clamped) {
                field = clamped
                updateColorCache()
                invalidate()
            }
        }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.BLACK
    }

    private var cachedTintColor: Int = 0
    private var cachedHaloAlpha: Int = 0

    init {
        updateColorCache()
    }

    private fun updateColorCache() {
        val baseRgb = when (reticleColorName) {
            "Cyan" -> Color.rgb(6, 182, 212)
            "Green" -> Color.rgb(16, 185, 129)
            "White" -> Color.WHITE
            else -> Color.rgb(244, 63, 94)
        }
        val alphaInt = (reticleOpacity * 255f).toInt().coerceIn(40, 255)
        cachedTintColor = Color.argb(alphaInt, Color.red(baseRgb), Color.green(baseRgb), Color.blue(baseRgb))
        cachedHaloAlpha = (0.45f * alphaInt).toInt().coerceIn(20, 140)

        strokePaint.color = cachedTintColor
        fillPaint.color = cachedTintColor
        haloPaint.alpha = cachedHaloAlpha
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w / 2f
        val cy = h / 2f
        val r = (min(w, h) / 2f) - (3f * density)
        if (r <= 2f) return

        val strokeW = (r * 0.14f).coerceIn(1.5f * density, 3f * density)
        val dotR = (r * 0.15f).coerceIn(1.8f * density, 3.5f * density)

        strokePaint.strokeWidth = strokeW

        when (reticleStyle) {
            "Dot" -> {
                canvas.drawCircle(cx, cy, dotR + (1.2f * density), haloPaint)
                canvas.drawCircle(cx, cy, dotR * 1.25f, fillPaint)
            }
            "Circle" -> {
                strokePaint.strokeWidth = strokeW * 0.85f
                canvas.drawCircle(cx, cy, r * 0.68f, strokePaint)
                val tick = r * 0.28f
                canvas.drawLine(cx - r, cy, cx - r + tick, cy, strokePaint)
                canvas.drawLine(cx + r - tick, cy, cx + r, cy, strokePaint)
                canvas.drawLine(cx, cy - r, cx, cy - r + tick, strokePaint)
                canvas.drawLine(cx, cy + r - tick, cx, cy + r, strokePaint)
                canvas.drawCircle(cx, cy, dotR * 0.85f, fillPaint)
            }
            else -> {
                val gap = r * 0.28f
                canvas.drawLine(cx - r, cy, cx - gap, cy, strokePaint)
                canvas.drawLine(cx + gap, cy, cx + r, cy, strokePaint)
                canvas.drawLine(cx, cy - r, cx, cy - gap, strokePaint)
                canvas.drawLine(cx, cy + gap, cx, cy + r, strokePaint)
                canvas.drawCircle(cx, cy, dotR * 0.75f, fillPaint)
            }
        }
    }
}

/**
 * Slim touch-absorbing strip placed along outer bezel edges to reduce accidental palm/edge
 * mistouches during landscape or portrait play without blocking the center play area.
 *
 * Honest utility: Uses manual user activation without privileged Accessibility or UsageStats.
 * Reuses Paint instances with zero onDraw allocations for low-RAM device efficiency.
 */
internal class EdgeGuardStripView(
    context: Context,
    private val isRightEdge: Boolean
) : View(context) {

    private val bgPaint = Paint().apply {
        style = Paint.Style.FILL
        color = Color.argb(26, 5, 5, 8)
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(95, 244, 63, 94)
        strokeWidth = 1.2f * context.resources.displayMetrics.density
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (event?.actionMasked == MotionEvent.ACTION_UP) {
            performClick()
        }
        // Consume accidental touches on the outer bezel strip without forwarding to underlying game
        return true
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        val lineX = if (isRightEdge) 1f else (w - 1f)
        canvas.drawLine(lineX, 0f, lineX, h, borderPaint)
    }
}
