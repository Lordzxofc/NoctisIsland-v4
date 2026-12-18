package com.lord.noctisisland.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import com.lord.noctisisland.core.BarStyle
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.IslandPrefs
import kotlin.math.PI
import kotlin.math.sin

/**
 * Visualizador 120 Hz minimalista com suavização física (ataque rápido / queda lenta).
 * Usa dados FFT do Visualizer quando disponíveis; caso contrário, anima uma onda harmônica orgânica.
 */
class AudioBarsView(context: Context) : View(context) {
    private val barCount = 5
    private val levels = FloatArray(barCount) { 0.14f }
    private val phases = floatArrayOf(0.0f, 1.3f, 2.7f, 4.1f, 5.4f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        strokeCap = Paint.Cap.ROUND
    }
    private val wavePath = Path()
    private val rect = RectF()

    private var isPlaying = false
    private var barColor = Color.WHITE
    private var style = BarStyle.BARS
    private var lastFrameMs = 0L
    private var animRunning = false

    fun updateState(playing: Boolean, accentColor: Int) {
        val targetColor = if (IslandPrefs.useAlbumAccent) accentColor else Color.WHITE
        style = IslandPrefs.barStyle
        barColor = targetColor
        paint.color = targetColor

        val changed = (isPlaying != playing)
        isPlaying = playing
        if (playing || hasElevatedBars()) {
            ensureAnimating()
        } else if (changed) {
            invalidate()
        }
    }

    private fun hasElevatedBars(): Boolean {
        for (i in 0 until barCount) {
            if (levels[i] > 0.16f) return true
        }
        return false
    }

    private fun ensureAnimating() {
        if (!animRunning && isAttachedToWindow) {
            animRunning = true
            lastFrameMs = SystemClock.uptimeMillis()
            postInvalidateOnAnimation()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isPlaying || hasElevatedBars()) {
            ensureAnimating()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animRunning = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastFrameMs).coerceIn(4L, 48L)) / 1000f
        lastFrameMs = now

        val realLevels = IslandHub.getVisualizerLevels()
        val hasReal = IslandHub.hasVisualizerSignal()
        val t = now / 1000f

        var stillMoving = false
        for (i in 0 until barCount) {
            val target = when {
                !isPlaying -> 0.14f
                hasReal -> realLevels[i].coerceIn(0.14f, 1.0f)
                else -> {
                    // Onda harmônica orgânica multi-frequência (sem saltos bruscos)
                    val s1 = (sin((t * (4.1f + i * 0.65f) + phases[i]).toDouble()) * 0.5 + 0.5).toFloat()
                    val s2 = (sin((t * (2.3f + (4 - i) * 0.45f) + phases[i] * 1.7f).toDouble()) * 0.5 + 0.5).toFloat()
                    val centerWeight = if (i == 2) 1.0f else if (i == 1 || i == 3) 0.90f else 0.72f
                    (0.18f + (s1 * 0.55f + s2 * 0.45f) * 0.80f * centerWeight).coerceIn(0.14f, 0.98f)
                }
            }

            // Física: ataque rápido na batida, queda mais suave e natural
            val rate = if (target > levels[i]) 18f else 7.5f
            val alpha = (rate * dt).coerceIn(0.08f, 0.75f)
            levels[i] = levels[i] + (target - levels[i]) * alpha
            if (kotlin.math.abs(levels[i] - target) > 0.015f) {
                stillMoving = true
            }
        }

        paint.color = barColor
        when (style) {
            BarStyle.BARS -> drawBars(canvas, w, h)
            BarStyle.DOTS -> drawDots(canvas, w, h)
            BarStyle.WAVE -> drawWave(canvas, w, h)
        }

        if (isPlaying || stillMoving) {
            animRunning = true
            postInvalidateOnAnimation()
        } else {
            animRunning = false
        }
    }

    private fun drawBars(canvas: Canvas, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        val gap = (w * 0.10f).coerceAtLeast(2f)
        val totalGap = gap * (barCount - 1)
        val barW = ((w - totalGap) / barCount).coerceAtLeast(2f)
        val radius = barW / 2f
        val maxBarH = (h * 0.88f).coerceAtLeast(barW)
        val minBarH = barW.coerceAtLeast(h * 0.18f)

        var x = (w - (barW * barCount + totalGap)) / 2f
        for (i in 0 until barCount) {
            val bh = (minBarH + (maxBarH - minBarH) * levels[i]).coerceIn(minBarH, maxBarH)
            val top = (h - bh) / 2f
            rect.set(x, top, x + barW, top + bh)
            canvas.drawRoundRect(rect, radius, radius, paint)
            x += barW + gap
        }
    }

    private fun drawDots(canvas: Canvas, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        val slot = w / barCount
        val cy = h / 2f
        val maxR = (slot * 0.36f).coerceAtMost(h * 0.24f)
        val minR = (maxR * 0.48f).coerceAtLeast(1.5f)
        for (i in 0 until barCount) {
            val cx = slot * i + slot / 2f
            val r = minR + (maxR - minR) * levels[i]
            val offset = if (isPlaying) (levels[i] - 0.5f) * (h * 0.28f) else 0f
            canvas.drawCircle(cx, cy - offset, r, paint)
        }
    }

    private fun drawWave(canvas: Canvas, w: Float, h: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (h * 0.12f).coerceIn(2f, 4.5f)
        val cy = h / 2f
        val ampMax = h * 0.36f
        val samples = 24
        val phase = SystemClock.uptimeMillis() / 160f

        wavePath.reset()
        for (s in 0..samples) {
            val u = s.toFloat() / samples
            val x = u * w
            val idxF = u * (barCount - 1)
            val i0 = idxF.toInt().coerceIn(0, barCount - 1)
            val i1 = (i0 + 1).coerceAtMost(barCount - 1)
            val frac = idxF - i0
            val env = sin(u * PI).toFloat()
            val energy = (levels[i0] * (1f - frac) + levels[i1] * frac) * env
            val y = cy + sin((u * 4.2f * PI + phase).toDouble()).toFloat() * ampMax * energy
            if (s == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
        }
        canvas.drawPath(wavePath, paint)
        paint.style = Paint.Style.FILL
    }
}
