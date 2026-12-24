package com.jarvis.agent.service

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Minimalist AMOLED live wallpaper rendering a concentric dotted Arc Reactor
 * on pure pitch-black (#000000). Reacts to [ArcReactorState.mode] when Jarvis
 * listens, processes, or speaks, and pauses cleanly when invisible (~30 fps cap).
 */
class ArcReactorWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine {
        ArcReactorState.loadTheme(applicationContext)
        return ArcReactorEngine()
    }

    private inner class ArcReactorEngine : Engine() {

        private val handler = Handler(Looper.getMainLooper())
        private var visible = false
        private var surfaceWidth = 0
        private var surfaceHeight = 0

        private var outerAngleDeg = 0f
        private var coilAngleDeg = 0f
        private var innerAngleDeg = 0f
        private var pulsePhase = 0f
        private var energyLevel = 0f
        private var lastFrameMs = 0L

        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        private var cachedTheme: ReactorTheme? = null
        private var cachedRadius = 0f
        private var cachedCx = 0f
        private var cachedCy = 0f

        private val frameRunnable = object : Runnable {
            override fun run() {
                if (!visible) return
                drawFrame()
                handler.postDelayed(this, FRAME_INTERVAL_MS)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceWidth = width
            surfaceHeight = height
            cachedRadius = 0f
            if (visible) {
                drawFrame()
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            handler.removeCallbacks(frameRunnable)
            if (visible) {
                lastFrameMs = SystemClock.uptimeMillis()
                drawFrame()
                handler.postDelayed(frameRunnable, FRAME_INTERVAL_MS)
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(frameRunnable)
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            visible = false
            handler.removeCallbacks(frameRunnable)
            super.onDestroy()
        }

        private fun drawFrame() {
            val holder = surfaceHolder
            val canvas: Canvas = try {
                holder.lockCanvas()
            } catch (_: Throwable) {
                null
            } ?: return

            try {
                val nowMs = SystemClock.uptimeMillis()
                val dtSec = if (lastFrameMs > 0L) {
                    ((nowMs - lastFrameMs) / 1000f).coerceIn(0.005f, 0.1f)
                } else {
                    0.033f
                }
                lastFrameMs = nowMs

                val mode = ArcReactorState.mode.value
                val theme = ArcReactorState.theme.value

                val targetEnergy = when (mode) {
                    ReactorMode.IDLE -> 0.0f
                    ReactorMode.LISTENING -> 0.85f
                    ReactorMode.PROCESSING -> 1.0f
                    ReactorMode.SPEAKING -> 0.72f
                }
                energyLevel += (targetEnergy - energyLevel) * 0.12f

                val speedMultiplier = 1f + energyLevel * when (mode) {
                    ReactorMode.PROCESSING -> 2.4f
                    ReactorMode.LISTENING -> 1.7f
                    ReactorMode.SPEAKING -> 1.4f
                    ReactorMode.IDLE -> 0f
                }

                outerAngleDeg = (outerAngleDeg + 5.5f * speedMultiplier * dtSec) % 360f
                coilAngleDeg = (coilAngleDeg - 11f * speedMultiplier * dtSec + 360f) % 360f
                innerAngleDeg = (innerAngleDeg + 18f * speedMultiplier * dtSec) % 360f
                pulsePhase = (pulsePhase + (1.6f + energyLevel * 4.4f) * dtSec) % (2f * PI.toFloat())

                val w = canvas.width.toFloat()
                val h = canvas.height.toFloat()
                val cx = w / 2f
                val cy = h * 0.48f
                val baseR = min(w, h) * 0.34f

                val primaryRgb = if (theme == ReactorTheme.CYAN) {
                    CYAN_RGB
                } else {
                    WHITE_RGB
                }
                val coreRgb = if (theme == ReactorTheme.CYAN) {
                    CYAN_CORE_RGB
                } else {
                    WHITE_RGB
                }

                ensureHaloShader(cx, cy, baseR, theme, coreRgb)

                // Pure pitch-black AMOLED background.
                canvas.drawColor(Color.BLACK)

                drawSubtleHudMatrix(canvas, w, h, cx, cy, baseR, primaryRgb)

                val breath = 0.5f + 0.5f * sin(pulsePhase.toDouble()).toFloat()
                val glowScale = 0.90f + 0.10f * breath + energyLevel * 0.14f

                // Soft breathing radial core glow.
                canvas.save()
                canvas.scale(glowScale, glowScale, cx, cy)
                haloPaint.alpha = (110 + (breath * 50) + (energyLevel * 75)).toInt().coerceIn(0, 240)
                canvas.drawCircle(cx, cy, baseR * 0.88f, haloPaint)
                canvas.restore()

                val brightnessBoost = 1f + energyLevel * 0.45f

                // Outer precision dot ring (72 dots, slow clockwise drift).
                drawDotRing(
                    canvas = canvas,
                    cx = cx,
                    cy = cy,
                    radius = baseR,
                    dotCount = 72,
                    baseDotRadius = baseR * 0.012f,
                    rotationDeg = outerAngleDeg,
                    rgb = primaryRgb,
                    baseAlpha = (72 + breath * 22) * brightnessBoost,
                    highlightEvery = 6
                )

                // Outer bezel segmented arcs (10 dotted coil blocks, counter-clockwise).
                drawSegmentedCoils(
                    canvas = canvas,
                    cx = cx,
                    cy = cy,
                    innerR = baseR * 0.68f,
                    outerR = baseR * 0.88f,
                    segments = 10,
                    rotationDeg = coilAngleDeg,
                    rgb = primaryRgb,
                    dotSize = baseR * 0.0155f,
                    baseAlpha = (145 + breath * 35) * brightnessBoost
                )

                // Intermediate dotted ring (40 dots, clockwise).
                drawDotRing(
                    canvas = canvas,
                    cx = cx,
                    cy = cy,
                    radius = baseR * 0.57f,
                    dotCount = 40,
                    baseDotRadius = baseR * 0.014f,
                    rotationDeg = innerAngleDeg,
                    rgb = primaryRgb,
                    baseAlpha = (120 + breath * 40) * brightnessBoost,
                    highlightEvery = 5
                )

                // Inner core ring (24 glowing dots, counter-clockwise).
                drawDotRing(
                    canvas = canvas,
                    cx = cx,
                    cy = cy,
                    radius = baseR * 0.36f,
                    dotCount = 24,
                    baseDotRadius = baseR * 0.019f,
                    rotationDeg = -innerAngleDeg * 1.15f,
                    rgb = coreRgb,
                    baseAlpha = (175 + breath * 55) * brightnessBoost,
                    highlightEvery = 3
                )

                // Micro pulse ring (12 bright dots).
                drawDotRing(
                    canvas = canvas,
                    cx = cx,
                    cy = cy,
                    radius = baseR * (0.20f + 0.015f * breath + energyLevel * 0.02f),
                    dotCount = 12,
                    baseDotRadius = baseR * 0.021f,
                    rotationDeg = outerAngleDeg * 2f,
                    rgb = coreRgb,
                    baseAlpha = (205 + breath * 45) * brightnessBoost,
                    highlightEvery = 0
                )

                // Central dot-matrix reactor core.
                drawCoreMatrix(
                    canvas = canvas,
                    cx = cx,
                    cy = cy,
                    radius = baseR * 0.11f,
                    dotSize = baseR * 0.017f,
                    rgb = coreRgb,
                    alpha = ((210 + breath * 45) * brightnessBoost).toInt().coerceIn(0, 255)
                )

                // N / E / S / W hairline tick dots.
                drawCardinalTicks(
                    canvas = canvas,
                    cx = cx,
                    cy = cy,
                    startR = baseR * 1.07f,
                    step = baseR * 0.045f,
                    dotSize = baseR * 0.0105f,
                    rgb = primaryRgb,
                    alpha = ((95 + breath * 30) * brightnessBoost).toInt().coerceIn(0, 255)
                )
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (_: Throwable) {
                    // Surface released concurrently.
                }
            }
        }

        private fun ensureHaloShader(cx: Float, cy: Float, baseR: Float, theme: ReactorTheme, coreRgb: Int) {
            if (cachedTheme == theme && cachedRadius == baseR && cachedCx == cx && cachedCy == cy) {
                return
            }
            cachedTheme = theme
            cachedRadius = baseR
            cachedCx = cx
            cachedCy = cy

            val r = Color.red(coreRgb)
            val g = Color.green(coreRgb)
            val b = Color.blue(coreRgb)
            haloPaint.shader = RadialGradient(
                cx,
                cy,
                baseR * 0.88f,
                intArrayOf(
                    Color.argb(135, r, g, b),
                    Color.argb(58, r, g, b),
                    Color.argb(16, r, g, b),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.25f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        private fun drawSubtleHudMatrix(
            canvas: Canvas,
            w: Float,
            h: Float,
            cx: Float,
            cy: Float,
            baseR: Float,
            rgb: Int
        ) {
            val spacing = (baseR * 0.20f).coerceAtLeast(36f)
            val dotR = (spacing * 0.045f).coerceIn(1.2f, 2.2f)
            val maxDist = baseR * 1.55f
            gridPaint.color = rgb

            val startX = cx - ((cx / spacing).toInt() * spacing)
            val startY = cy - ((cy / spacing).toInt() * spacing)
            var y = startY
            while (y < h) {
                var x = startX
                while (x < w) {
                    val dx = x - cx
                    val dy = y - cy
                    val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                    if (dist > baseR * 1.04f && dist < maxDist) {
                        val fade = 1f - ((dist - baseR * 1.04f) / (maxDist - baseR * 1.04f))
                        gridPaint.alpha = (fade * 34f).toInt().coerceIn(0, 42)
                        canvas.drawCircle(x, y, dotR, gridPaint)
                    }
                    x += spacing
                }
                y += spacing
            }
        }

        private fun drawDotRing(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            radius: Float,
            dotCount: Int,
            baseDotRadius: Float,
            rotationDeg: Float,
            rgb: Int,
            baseAlpha: Float,
            highlightEvery: Int
        ) {
            dotPaint.color = rgb
            val step = 360f / dotCount
            for (i in 0 until dotCount) {
                val isHighlight = highlightEvery > 0 && i % highlightEvery == 0
                val rad = Math.toRadians((rotationDeg + i * step).toDouble())
                val x = cx + cos(rad).toFloat() * radius
                val y = cy + sin(rad).toFloat() * radius
                val alpha = if (isHighlight) baseAlpha * 1.55f else baseAlpha
                dotPaint.alpha = alpha.toInt().coerceIn(0, 255)
                val r = if (isHighlight) baseDotRadius * 1.45f else baseDotRadius
                canvas.drawCircle(x, y, r, dotPaint)
            }
        }

        private fun drawSegmentedCoils(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            innerR: Float,
            outerR: Float,
            segments: Int,
            rotationDeg: Float,
            rgb: Int,
            dotSize: Float,
            baseAlpha: Float
        ) {
            dotPaint.color = rgb
            val sectorDeg = 360f / segments
            val radialRows = 4
            val angularCols = 3

            for (s in 0 until segments) {
                val centerAngle = rotationDeg + s * sectorDeg
                for (row in 0 until radialRows) {
                    val t = row.toFloat() / (radialRows - 1)
                    val radius = innerR + (outerR - innerR) * t
                    val rowAlpha = baseAlpha * (0.70f + 0.35f * t)
                    dotPaint.alpha = rowAlpha.toInt().coerceIn(0, 255)
                    val spanDeg = 5.5f + 2.5f * t
                    for (col in 0 until angularCols) {
                        val offset = if (angularCols == 1) 0f else (col - 1) * (spanDeg * 0.5f)
                        val rad = Math.toRadians((centerAngle + offset).toDouble())
                        val x = cx + cos(rad).toFloat() * radius
                        val y = cy + sin(rad).toFloat() * radius
                        canvas.drawCircle(x, y, dotSize * (0.92f + 0.16f * t), dotPaint)
                    }
                }
            }
        }

        private fun drawCoreMatrix(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            radius: Float,
            dotSize: Float,
            rgb: Int,
            alpha: Int
        ) {
            dotPaint.color = rgb
            dotPaint.alpha = alpha
            canvas.drawCircle(cx, cy, dotSize * 1.35f, dotPaint)

            dotPaint.alpha = (alpha * 0.85f).toInt().coerceIn(0, 255)
            for (i in 0 until 6) {
                val rad = Math.toRadians((i * 60.0) + outerAngleDeg * 0.8)
                canvas.drawCircle(
                    cx + cos(rad).toFloat() * radius,
                    cy + sin(rad).toFloat() * radius,
                    dotSize * 0.95f,
                    dotPaint
                )
            }
        }

        private fun drawCardinalTicks(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            startR: Float,
            step: Float,
            dotSize: Float,
            rgb: Int,
            alpha: Int
        ) {
            dotPaint.color = rgb
            for (dir in 0 until 4) {
                val rad = Math.toRadians((dir * 90.0))
                val dx = cos(rad).toFloat()
                val dy = sin(rad).toFloat()
                for (k in 0 until 4) {
                    dotPaint.alpha = (alpha * (1f - k * 0.2f)).toInt().coerceIn(0, 255)
                    val dist = startR + k * step
                    canvas.drawCircle(cx + dx * dist, cy + dy * dist, dotSize, dotPaint)
                }
            }
        }
    }

    companion object {
        private const val FRAME_INTERVAL_MS = 33L // ~30 fps cap for low battery draw
        private val CYAN_RGB = Color.rgb(0, 229, 255)
        private val CYAN_CORE_RGB = Color.rgb(168, 249, 255)
        private val WHITE_RGB = Color.rgb(232, 245, 255)
    }
}
