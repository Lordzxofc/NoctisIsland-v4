package com.lord.noctisisland.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import androidx.core.content.ContextCompat
import com.lord.noctisisland.R
import com.lord.noctisisland.core.IslandEventType
import com.lord.noctisisland.core.IslandPrefs
import com.lord.noctisisland.core.IslandSnapshot

class SatelliteBubbleView(context: Context) : View(context) {
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2A2A2A")
        style = Paint.Style.STROKE
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val clipPath = Path()
    private val rect = RectF()
    private var snapshot = IslandSnapshot()

    fun bind(snap: IslandSnapshot) {
        snapshot = snap
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val r = size / 2f - 1.5f

        val density = resources.displayMetrics.density
        borderPaint.strokeWidth = 1f * density
        arcPaint.strokeWidth = 2.2f * density

        canvas.drawCircle(cx, cy, r, bgPaint)
        canvas.drawCircle(cx, cy, r, borderPaint)

        val type = snapshot.secondary ?: return
        when (type) {
            IslandEventType.MEDIA -> {
                val bmp = snapshot.media.artBitmap
                if (bmp != null && !bmp.isRecycled) {
                    val pad = 3.5f * density
                    rect.set(cx - r + pad, cy - r + pad, cx + r - pad, cy + r - pad)
                    clipPath.reset()
                    clipPath.addOval(rect, Path.Direction.CW)
                    canvas.save()
                    canvas.clipPath(clipPath)
                    canvas.drawBitmap(bmp, null, rect, null)
                    canvas.restore()
                } else {
                    drawIcon(canvas, R.drawable.ic_play, cx, cy, r * 0.56f, Color.WHITE)
                }
            }

            IslandEventType.TIMER -> {
                val t = snapshot.timer
                val frac = if (t.totalMs > 0) (t.remainingMs.toFloat() / t.totalMs).coerceIn(0f, 1f) else 0f
                val inset = 3f * density
                rect.set(cx - r + inset, cy - r + inset, cx + r - inset, cy + r - inset)
                arcPaint.color = Color.WHITE
                canvas.drawArc(rect, -90f, 360f * frac, false, arcPaint)
                drawIcon(canvas, R.drawable.ic_timer, cx, cy, r * 0.48f, Color.WHITE)
            }

            IslandEventType.DOWNLOAD -> {
                val dl = snapshot.download
                val frac = if (dl != null && !dl.indeterminate && dl.max > 0) {
                    (dl.progress.toFloat() / dl.max).coerceIn(0f, 1f)
                } else 0.35f
                val inset = 3f * density
                rect.set(cx - r + inset, cy - r + inset, cx + r - inset, cy + r - inset)
                arcPaint.color = Color.WHITE
                canvas.drawArc(rect, -90f, 360f * frac, false, arcPaint)
                drawIcon(canvas, R.drawable.ic_download, cx, cy, r * 0.48f, Color.WHITE)
            }

            IslandEventType.NOTIFICATION -> {
                drawIcon(canvas, R.drawable.ic_bell, cx, cy, r * 0.52f, Color.WHITE)
            }

            IslandEventType.FLASHLIGHT -> {
                drawIcon(canvas, R.drawable.ic_flash, cx, cy, r * 0.52f, Color.WHITE)
            }

            IslandEventType.ALERT -> {
                val res = snapshot.alert?.iconRes?.takeIf { it != 0 } ?: R.drawable.ic_system
                val col = if (IslandPrefs.useAlbumAccent) snapshot.alert?.accentColor ?: Color.WHITE else Color.WHITE
                drawIcon(canvas, res, cx, cy, r * 0.52f, col)
            }
        }
    }

    private fun drawIcon(canvas: Canvas, resId: Int, cx: Float, cy: Float, half: Float, tint: Int) {
        val d: Drawable = ContextCompat.getDrawable(context, resId)?.mutate() ?: return
        d.setTint(tint)
        d.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
        d.draw(canvas)
    }
}
