package com.lord.noctisisland.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.lord.noctisisland.R
import com.lord.noctisisland.core.AppClassifier
import com.lord.noctisisland.core.ExpandedPanel
import com.lord.noctisisland.core.IslandEventType
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.IslandPrefs
import com.lord.noctisisland.core.IslandSnapshot
import com.lord.noctisisland.core.QuickActionType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

interface IslandInteractionListener {
    fun onPillTap()
    fun onPillLongPress()
    fun onPillSwipe(direction: Int)
    fun onQuickAction(action: QuickActionType)
    fun onCloseExpanded()
}

/**
 * View principal da ilha AMOLED (#000000).
 * Recolhida: minimalista (capa + barrinhas em música; ícone + texto curto em alertas/notificações).
 * Expandida: controles de mídia (+ Sleep Timer), resposta rápida, timer/Pomodoro, download,
 * painel rápido (+ 4 atalhos de apps) e histórico das últimas 20 notificações.
 */
@SuppressLint("ViewConstructor")
class IslandPillView(
    context: Context,
    private val interaction: IslandInteractionListener
) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()
    private fun dpF(v: Float): Float = v * density

    private val bgDrawable = GradientDrawable().apply {
        setColor(Color.BLACK)
        setStroke(dp(1), Color.parseColor("#242424"))
    }

    private var currentSnapshot = IslandSnapshot()
    private val handler = Handler(Looper.getMainLooper())
    private var lastRenderedKey = ""
    private var isSeeking = false
    private var progressTickScheduled = false

    // Referências dinâmicas de mídia para atualização fluida de tempo sem reconstruir UI
    private var expandedSeekBar: SeekBar? = null
    private var expandedPosText: TextView? = null
    private var expandedDurText: TextView? = null
    private var collapsedBars: AudioBarsView? = null
    private var expandedBars: AudioBarsView? = null
    private var collapsedArtView: CrossfadeArtView? = null
    private var expandedArtView: CrossfadeArtView? = null
    private var expandedSleepLabel: TextView? = null

    private val progressTicker = object : Runnable {
        override fun run() {
            val snap = currentSnapshot
            val needMediaTick = snap.isExpanded && snap.expandedPanel == ExpandedPanel.DEFAULT && snap.primary == IslandEventType.MEDIA
            val needSleepTick = snap.isExpanded && snap.sleepTimerRemainingMs > 0L && snap.expandedPanel == ExpandedPanel.QUICK_ACTIONS
            if (needMediaTick || needSleepTick) {
                if (needMediaTick && !isSeeking) {
                    val m = snap.media
                    val estimated = if (m.isPlaying && m.positionUpdateTimeMs > 0) {
                        (m.positionMs + (SystemClock.elapsedRealtime() - m.positionUpdateTimeMs))
                            .coerceIn(0L, m.durationMs.coerceAtLeast(1L))
                    } else m.positionMs
                    expandedSeekBar?.progress = if (m.durationMs > 0) {
                        ((estimated * 1000L) / m.durationMs).toInt().coerceIn(0, 1000)
                    } else 0
                    expandedPosText?.text = formatDuration(estimated)
                    expandedDurText?.text = formatDuration(m.durationMs)
                }
                val sleepMs = snap.sleepTimerRemainingMs
                expandedSleepLabel?.text = if (sleepMs > 0L) formatDuration(sleepMs) else "Sleep"
                handler.postDelayed(this, 500L)
            } else {
                progressTickScheduled = false
            }
        }
    }

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (!currentSnapshot.isExpanded) {
                    interaction.onPillTap()
                    return true
                }
                return false
            }

            override fun onLongPress(e: MotionEvent) {
                if (!currentSnapshot.isExpanded) {
                    interaction.onPillLongPress()
                }
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (currentSnapshot.isExpanded || e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (abs(dx) > dp(22) && abs(dx) > abs(dy) && abs(velocityX) > 220f) {
                    interaction.onPillSwipe(if (dx > 0) 1 else -1)
                    return true
                }
                return false
            }
        }
    )

    init {
        background = bgDrawable
        clipToOutline = true
        setOnTouchListener { _, event ->
            if (!currentSnapshot.isExpanded) {
                gestureDetector.onTouchEvent(event)
                true
            } else {
                false
            }
        }
    }

    fun bind(snap: IslandSnapshot) {
        currentSnapshot = snap
        val cornerPx = if (snap.isExpanded) dpF(28f) else dpF(IslandPrefs.cornerRadiusDp.toFloat())
        bgDrawable.cornerRadius = cornerPx
        bgDrawable.setStroke(
            dp(1),
            if (snap.isCalibrationMode && !snap.isExpanded) Color.WHITE else Color.parseColor("#242424")
        )

        if (!snap.isExpanded) {
            stopProgressTick()
            val key = buildCollapsedKey(snap)
            if (key != lastRenderedKey) {
                lastRenderedKey = key
                renderCollapsed(snap)
            } else {
                // Atualizações leves sem reconstruir layout
                collapsedBars?.updateState(snap.media.isPlaying, snap.media.accentColor)
                collapsedArtView?.setBitmap(snap.media.artBitmap, snap.media.previousArtBitmap, snap.media.artChangedAtMs)
            }
        } else {
            val key = buildExpandedKey(snap)
            if (key != lastRenderedKey) {
                lastRenderedKey = key
                renderExpanded(snap)
            } else {
                expandedBars?.updateState(snap.media.isPlaying, snap.media.accentColor)
                expandedArtView?.setBitmap(snap.media.artBitmap, snap.media.previousArtBitmap, snap.media.artChangedAtMs)
                expandedSleepLabel?.text = if (snap.sleepTimerRemainingMs > 0L) {
                    formatDuration(snap.sleepTimerRemainingMs)
                } else "Sleep"
            }
            if ((snap.expandedPanel == ExpandedPanel.DEFAULT && snap.primary == IslandEventType.MEDIA) ||
                (snap.expandedPanel == ExpandedPanel.QUICK_ACTIONS && snap.sleepTimerRemainingMs > 0L)
            ) {
                startProgressTick()
            } else {
                stopProgressTick()
            }
        }
    }

    private fun buildCollapsedKey(snap: IslandSnapshot): String {
        return "C|${snap.primary}|${snap.isCalibrationMode}|${snap.media.title}|${snap.media.isPlaying}|" +
            "${snap.media.artChangedAtMs}|${IslandPrefs.barStyle}|${IslandPrefs.useAlbumAccent}|" +
            "${snap.notification?.key}|${snap.download?.progress}|${snap.download?.max}|" +
            "${snap.download?.isComplete}|${snap.timer.remainingMs / 1000}|${snap.timer.isPaused}|" +
            "${snap.alert?.kind}|${snap.alert?.title}|${snap.isFlashlightOn}"
    }

    private fun buildExpandedKey(snap: IslandSnapshot): String {
        return "E|${snap.expandedPanel}|${snap.primary}|${snap.media.title}|${snap.media.artist}|" +
            "${snap.media.isPlaying}|${snap.media.artChangedAtMs}|${snap.notification?.key}|" +
            "${snap.download?.progress}|${snap.download?.max}|${snap.download?.isComplete}|" +
            "${snap.timer.remainingMs / 1000}|${snap.timer.isPaused}|${snap.timer.isBreakPhase}|" +
            "${snap.isFlashlightOn}|${snap.isKeepScreenOn}|${snap.sleepTimerRemainingMs > 0L}|${snap.history.size}|" +
            "${IslandPrefs.shortcutPackages.joinToString(",")}|${IslandPrefs.useAlbumAccent}|${IslandPrefs.barStyle}"
    }

    private fun clearRefs() {
        expandedSeekBar = null
        expandedPosText = null
        expandedDurText = null
        collapsedBars = null
        expandedBars = null
        collapsedArtView = null
        expandedArtView = null
        expandedSleepLabel = null
    }

    private fun startProgressTick() {
        if (!progressTickScheduled) {
            progressTickScheduled = true
            handler.post(progressTicker)
        }
    }

    private fun stopProgressTick() {
        progressTickScheduled = false
        handler.removeCallbacks(progressTicker)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopProgressTick()
    }

    // ---------- MODO RECOLHIDO (ULTRA LIMPO) ----------
    private fun renderCollapsed(snap: IslandSnapshot) {
        removeAllViews()
        clearRefs()

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
        }

        if (snap.isCalibrationMode && snap.primary == null) {
            val guide = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(1), Color.parseColor("#88FFFFFF"))
                }
            }
            val holder = FrameLayout(context)
            holder.addView(guide, LayoutParams(dp(14), dp(14), Gravity.CENTER))
            addView(holder, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            return
        }

        when (snap.primary) {
            IslandEventType.MEDIA -> {
                val artSize = (IslandPrefs.pillHeightDp - 10).coerceIn(18, 28)
                val art = CrossfadeArtView(context, dpF(artSize / 2f)).apply {
                    setBitmap(snap.media.artBitmap, snap.media.previousArtBitmap, snap.media.artChangedAtMs)
                }
                collapsedArtView = art
                row.addView(art, LinearLayout.LayoutParams(dp(artSize), dp(artSize)))

                row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))

                val bars = AudioBarsView(context).apply {
                    updateState(snap.media.isPlaying, snap.media.accentColor)
                }
                collapsedBars = bars
                row.addView(bars, LinearLayout.LayoutParams(dp(26), dp(16)))
                addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }

            IslandEventType.NOTIFICATION -> {
                val n = snap.notification
                if (n?.iconBitmap != null && !n.iconBitmap.isRecycled) {
                    val iv = ImageView(context).apply {
                        setImageBitmap(n.iconBitmap)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }
                    row.addView(iv, LinearLayout.LayoutParams(dp(18), dp(18)))
                } else {
                    row.addView(makeIconView(R.drawable.ic_bell, Color.WHITE), LinearLayout.LayoutParams(dp(16), dp(16)))
                }
                row.addView(spaceW(dp(8)))
                val txt = makeText(n?.title?.ifBlank { n.appLabel } ?: "Notificação", 12f, Color.WHITE, true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                row.addView(txt, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }

            IslandEventType.DOWNLOAD -> {
                val dl = snap.download
                val pct = if (dl != null && !dl.indeterminate && dl.max > 0) {
                    ((dl.progress * 100f) / dl.max).toInt().coerceIn(0, 100)
                } else -1
                val container = FrameLayout(context)
                row.addView(makeIconView(R.drawable.ic_download, Color.WHITE), LinearLayout.LayoutParams(dp(16), dp(16)))
                row.addView(spaceW(dp(6)))
                val label = when {
                    dl?.isComplete == true -> "Concluído"
                    pct >= 0 -> "Baixando $pct%"
                    else -> "Baixando..."
                }
                row.addView(
                    makeText(label, 12f, Color.WHITE, true).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                )
                container.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                // Barra fina de progresso na base da pílula
                val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progress = if (dl?.isComplete == true) 100 else pct.coerceAtLeast(15)
                    isIndeterminate = dl?.indeterminate == true
                    progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                    progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#33FFFFFF"))
                }
                container.addView(
                    bar,
                    LayoutParams(LayoutParams.MATCH_PARENT, dp(2), Gravity.BOTTOM).apply {
                        leftMargin = dp(14)
                        rightMargin = dp(14)
                        bottomMargin = dp(2)
                    }
                )
                addView(container, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }

            IslandEventType.TIMER -> {
                val t = snap.timer
                row.addView(makeIconView(R.drawable.ic_timer, Color.WHITE), LinearLayout.LayoutParams(dp(16), dp(16)))
                row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                val label = makeText(formatDuration(t.remainingMs), 12f, Color.WHITE, true).apply {
                    typeface = Typeface.MONOSPACE
                }
                row.addView(label)
                addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }

            IslandEventType.ALERT -> {
                val a = snap.alert
                val iconRes = a?.iconRes?.takeIf { it != 0 } ?: R.drawable.ic_system
                val tint = if (IslandPrefs.useAlbumAccent) a?.accentColor ?: Color.WHITE else Color.WHITE
                row.addView(makeIconView(iconRes, tint), LinearLayout.LayoutParams(dp(16), dp(16)))
                row.addView(spaceW(dp(8)))
                val txt = makeText(a?.title ?: "", 12f, Color.WHITE, true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                row.addView(txt, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }

            IslandEventType.FLASHLIGHT -> {
                row.addView(makeIconView(R.drawable.ic_flash, Color.WHITE), LinearLayout.LayoutParams(dp(16), dp(16)))
                row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                row.addView(makeText("Lanterna", 11f, Color.parseColor("#E0E0E0"), true))
                addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }

            null -> {
                // Invisível / preta mínima
            }
        }
    }

    // ---------- MODO EXPANDIDO ----------
    private fun renderExpanded(snap: IslandSnapshot) {
        removeAllViews()
        clearRefs()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        // Cabeçalho compacto com navegação limpa (Painel / Ações / Inbox / Fechar)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(makeTabChip("Painel", snap.expandedPanel == ExpandedPanel.DEFAULT) {
            IslandHub.setExpandedPanel(ExpandedPanel.DEFAULT)
        })
        header.addView(spaceW(dp(6)))
        header.addView(makeTabChip("Ações", snap.expandedPanel == ExpandedPanel.QUICK_ACTIONS) {
            IslandHub.setExpandedPanel(ExpandedPanel.QUICK_ACTIONS)
        })
        header.addView(spaceW(dp(6)))
        header.addView(makeTabChip("Inbox", snap.expandedPanel == ExpandedPanel.INBOX) {
            IslandHub.setExpandedPanel(ExpandedPanel.INBOX)
        })
        header.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))

        val closeBtn = makeIconView(R.drawable.ic_close, Color.parseColor("#9E9E9E")).apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setOnClickListener { interaction.onCloseExpanded() }
        }
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(26), dp(26)))
        root.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        root.addView(spaceH(dp(12)))

        when (snap.expandedPanel) {
            ExpandedPanel.QUICK_ACTIONS -> root.addView(buildQuickActionsPanel(snap))
            ExpandedPanel.INBOX -> root.addView(buildInboxPanel(snap))
            ExpandedPanel.DEFAULT -> {
                when (snap.primary) {
                    IslandEventType.MEDIA -> root.addView(buildMediaExpanded(snap))
                    IslandEventType.NOTIFICATION -> root.addView(buildNotificationExpanded(snap))
                    IslandEventType.TIMER -> root.addView(buildTimerExpanded(snap))
                    IslandEventType.DOWNLOAD -> root.addView(buildDownloadExpanded(snap))
                    IslandEventType.ALERT -> root.addView(buildAlertExpanded(snap))
                    IslandEventType.FLASHLIGHT -> root.addView(buildQuickActionsPanel(snap))
                    null -> root.addView(buildQuickActionsPanel(snap))
                }
            }
        }

        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun buildMediaExpanded(snap: IslandSnapshot): View {
        val m = snap.media
        val accent = if (IslandPrefs.useAlbumAccent) m.accentColor else Color.WHITE
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        // Top row: cover + title/artist + visualizer
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener {
                if (m.packageName.isNotBlank()) {
                    IslandHub.serviceBridge?.openApp(m.packageName)
                    interaction.onCloseExpanded()
                }
            }
        }
        val art = CrossfadeArtView(context, dpF(12f)).apply {
            setBitmap(m.artBitmap, m.previousArtBitmap, m.artChangedAtMs)
        }
        expandedArtView = art
        top.addView(art, LinearLayout.LayoutParams(dp(50), dp(50)))
        top.addView(spaceW(dp(12)))

        val meta = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        meta.addView(makeText(m.title.ifBlank { "Sem título" }, 14f, Color.WHITE, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        meta.addView(makeText(m.artist.ifBlank { m.appLabel }, 12f, Color.parseColor("#9E9E9E"), false).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        top.addView(meta, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        top.addView(spaceW(dp(8)))

        val bars = AudioBarsView(context).apply {
            updateState(m.isPlaying, m.accentColor)
        }
        expandedBars = bars
        top.addView(bars, LinearLayout.LayoutParams(dp(28), dp(20)))
        col.addView(top)

        col.addView(spaceH(dp(10)))

        // Seekbar + tempo
        val posRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val posTv = makeText(formatDuration(m.positionMs), 10.5f, Color.parseColor("#9E9E9E"), false).apply {
            typeface = Typeface.MONOSPACE
        }
        val durTv = makeText(formatDuration(m.durationMs), 10.5f, Color.parseColor("#9E9E9E"), false).apply {
            typeface = Typeface.MONOSPACE
        }
        expandedPosText = posTv
        expandedDurText = durTv

        val seek = SeekBar(context).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(accent)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#33FFFFFF"))
            progress = if (m.durationMs > 0) ((m.positionMs * 1000L) / m.durationMs).toInt().coerceIn(0, 1000) else 0
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser && m.durationMs > 0) {
                        posTv.text = formatDuration((m.durationMs * p) / 1000L)
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { isSeeking = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    isSeeking = false
                    val p = sb?.progress ?: 0
                    if (m.durationMs > 0) {
                        IslandHub.serviceBridge?.mediaSeekTo((m.durationMs * p) / 1000L)
                    }
                }
            })
        }
        expandedSeekBar = seek
        posRow.addView(posTv)
        posRow.addView(seek, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        posRow.addView(durTv)
        col.addView(posRow)

        col.addView(spaceH(dp(6)))

        // Controles de transporte
        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val prevBtn = makeCircleButton(R.drawable.ic_prev, Color.TRANSPARENT, Color.WHITE, dp(38)) {
            IslandHub.serviceBridge?.mediaPrevious()
        }
        val playBtn = makeCircleButton(
            if (m.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
            Color.WHITE,
            Color.BLACK,
            dp(44)
        ) {
            IslandHub.serviceBridge?.mediaPlayPause()
        }
        val nextBtn = makeCircleButton(R.drawable.ic_next, Color.TRANSPARENT, Color.WHITE, dp(38)) {
            IslandHub.serviceBridge?.mediaNext()
        }
        controls.addView(prevBtn)
        controls.addView(spaceW(dp(18)))
        controls.addView(playBtn)
        controls.addView(spaceW(dp(18)))
        controls.addView(nextBtn)
        col.addView(controls)

        col.addView(spaceH(dp(10)))

        // Apenas 3 atalhos contextuais úteis (sem poluição)
        val extras = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val sleepActive = snap.sleepTimerRemainingMs > 0L
        val sleepChip = makeActionChip(
            R.drawable.ic_sleep,
            if (sleepActive) formatDuration(snap.sleepTimerRemainingMs) else "Sleep",
            sleepActive
        ) {
            cycleSleepTimer(snap.sleepTimerRemainingMs)
        }
        expandedSleepLabel = sleepChip.findViewWithTag("label")
        extras.addView(sleepChip, LinearLayout.LayoutParams(0, dp(34), 1f))
        extras.addView(spaceW(dp(6)))
        extras.addView(makeActionChip(R.drawable.ic_flash, "Lanterna", snap.isFlashlightOn) {
            interaction.onQuickAction(QuickActionType.FLASHLIGHT)
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        extras.addView(spaceW(dp(6)))
        extras.addView(makeActionChip(R.drawable.ic_screen_on, "Tela", snap.isKeepScreenOn) {
            interaction.onQuickAction(QuickActionType.KEEP_SCREEN_ON)
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        col.addView(extras)

        return col
    }

    private fun cycleSleepTimer(currentRemMs: Long) {
        val nextMin = when {
            currentRemMs <= 0L -> 15
            currentRemMs <= 16 * 60_000L -> 30
            currentRemMs <= 31 * 60_000L -> 60
            else -> 0
        }
        IslandHub.serviceBridge?.startSleepTimer(nextMin)
    }

    private fun buildNotificationExpanded(snap: IslandSnapshot): View {
        val n = snap.notification ?: return makeText("Sem notificação ativa", 12f, Color.GRAY, false)
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener {
                IslandHub.serviceBridge?.openActiveNotification()
                interaction.onCloseExpanded()
            }
        }
        if (n.iconBitmap != null && !n.iconBitmap.isRecycled) {
            val iv = ImageView(context).apply {
                setImageBitmap(n.iconBitmap)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            top.addView(iv, LinearLayout.LayoutParams(dp(38), dp(38)))
        } else {
            top.addView(makeCircleButton(R.drawable.ic_bell, Color.parseColor("#1A1A1A"), Color.WHITE, dp(38)) {})
        }
        top.addView(spaceW(dp(10)))

        val textCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(makeText(n.appLabel, 10.5f, Color.parseColor("#9E9E9E"), false))
        textCol.addView(makeText(n.title.ifBlank { n.appLabel }, 13.5f, Color.WHITE, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (n.text.isNotBlank()) {
            textCol.addView(makeText(n.text, 12.5f, Color.parseColor("#D6D6D6"), false).apply {
                maxLines = 4
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        top.addView(textCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        col.addView(top)

        if (n.canReply && n.replyAction != null) {
            col.addView(spaceH(dp(10)))
            val replyRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val input = EditText(context).apply {
                hint = "Resposta rápida..."
                setHintTextColor(Color.parseColor("#777777"))
                setTextColor(Color.WHITE)
                textSize = 12.5f
                isSingleLine = true
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#141414"))
                    cornerRadius = dpF(16f)
                    setStroke(dp(1), Color.parseColor("#2E2E2E"))
                }
                setOnTouchListener { v, ev ->
                    if (ev.action == MotionEvent.ACTION_UP) {
                        IslandHub.serviceBridge?.setOverlayFocusable(true)
                        v.requestFocus()
                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
                    }
                    false
                }
            }
            replyRow.addView(input, LinearLayout.LayoutParams(0, dp(36), 1f))
            replyRow.addView(spaceW(dp(8)))
            val sendBtn = makeCircleButton(R.drawable.ic_send, Color.WHITE, Color.BLACK, dp(36)) {
                val txt = input.text?.toString()?.trim().orEmpty()
                if (txt.isNotEmpty()) {
                    IslandHub.serviceBridge?.replyNotification(txt)
                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.hideSoftInputFromWindow(input.windowToken, 0)
                    IslandHub.serviceBridge?.setOverlayFocusable(false)
                    IslandHub.clearNotification()
                    interaction.onCloseExpanded()
                }
            }
            replyRow.addView(sendBtn)
            col.addView(replyRow)
        }
        return col
    }

    private fun buildTimerExpanded(snap: IslandSnapshot): View {
        val t = snap.timer
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val phase = when {
            t.isPomodoro && t.isBreakPhase -> "Pausa · Ciclo ${t.completedCycles}"
            t.isPomodoro -> "Modo Foco · Ciclo ${t.completedCycles + 1}"
            else -> "Timer"
        }
        col.addView(makeText(phase, 11.5f, Color.parseColor("#9E9E9E"), false))
        col.addView(spaceH(dp(4)))
        col.addView(makeText(formatDuration(t.remainingMs), 30f, Color.WHITE, true).apply {
            typeface = Typeface.MONOSPACE
        })
        col.addView(spaceH(dp(8)))

        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progress = if (t.totalMs > 0) ((t.remainingMs * 1000L) / t.totalMs).toInt().coerceIn(0, 1000) else 0
            progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#2A2A2A"))
        }
        col.addView(bar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(4)))
        col.addView(spaceH(dp(12)))

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        row.addView(makeActionChip(
            if (t.isRunning) R.drawable.ic_pause else R.drawable.ic_play,
            if (t.isRunning) "Pausar" else "Retomar",
            t.isRunning
        ) {
            IslandHub.serviceBridge?.startOrTogglePomodoro()
        }, LinearLayout.LayoutParams(0, dp(36), 1f))
        row.addView(spaceW(dp(6)))
        row.addView(makeActionChip(R.drawable.ic_timer, "+1 min", false) {
            IslandHub.serviceBridge?.addTimerMinute()
        }, LinearLayout.LayoutParams(0, dp(36), 1f))
        row.addView(spaceW(dp(6)))
        row.addView(makeActionChip(R.drawable.ic_close, "Parar", false) {
            IslandHub.serviceBridge?.resetTimer()
            interaction.onCloseExpanded()
        }, LinearLayout.LayoutParams(0, dp(36), 1f))
        col.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return col
    }

    private fun buildDownloadExpanded(snap: IslandSnapshot): View {
        val dl = snap.download ?: return makeText("Nenhum download ativo", 12f, Color.GRAY, false)
        val pct = if (!dl.indeterminate && dl.max > 0) ((dl.progress * 100f) / dl.max).toInt().coerceIn(0, 100) else -1
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(makeText(dl.title.ifBlank { "Download em andamento" }, 13.5f, Color.WHITE, true).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        col.addView(spaceH(dp(4)))
        col.addView(makeText(if (dl.isComplete) "Concluído" else if (pct >= 0) "$pct%" else "Aguardando...", 12f, Color.parseColor("#9E9E9E"), false))
        col.addView(spaceH(dp(10)))
        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = if (dl.isComplete) 100 else pct.coerceAtLeast(0)
            isIndeterminate = dl.indeterminate && !dl.isComplete
            progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#2A2A2A"))
        }
        col.addView(bar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(6)))
        return col
    }

    private fun buildAlertExpanded(snap: IslandSnapshot): View {
        val a = snap.alert ?: return buildQuickActionsPanel(snap)
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconRes = a.iconRes.takeIf { it != 0 } ?: R.drawable.ic_system
        col.addView(makeIconView(iconRes, Color.WHITE), LinearLayout.LayoutParams(dp(26), dp(26)))
        col.addView(spaceW(dp(12)))
        val txtCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        txtCol.addView(makeText(a.title, 14f, Color.WHITE, true))
        if (a.subtitle.isNotBlank()) {
            txtCol.addView(makeText(a.subtitle, 12f, Color.parseColor("#9E9E9E"), false))
        }
        col.addView(txtCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        return col
    }

    private fun buildQuickActionsPanel(snap: IslandSnapshot): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val row1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(makeActionChip(R.drawable.ic_flash, "Lanterna", snap.isFlashlightOn) {
            interaction.onQuickAction(QuickActionType.FLASHLIGHT)
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        row1.addView(spaceW(dp(6)))
        row1.addView(makeActionChip(R.drawable.ic_screen_on, "Tela", snap.isKeepScreenOn) {
            interaction.onQuickAction(QuickActionType.KEEP_SCREEN_ON)
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        row1.addView(spaceW(dp(6)))
        row1.addView(makeActionChip(R.drawable.ic_timer, if (snap.timer.isRunning) "Foco ON" else "Foco", snap.timer.isRunning) {
            interaction.onQuickAction(QuickActionType.TOGGLE_POMODORO)
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        col.addView(row1)

        col.addView(spaceH(dp(6)))

        val row2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val qsSleepChip = makeActionChip(R.drawable.ic_sleep, if (snap.sleepTimerRemainingMs > 0) formatDuration(snap.sleepTimerRemainingMs) else "Sleep", snap.sleepTimerRemainingMs > 0) {
            cycleSleepTimer(snap.sleepTimerRemainingMs)
        }
        expandedSleepLabel = qsSleepChip.findViewWithTag("label")
        row2.addView(qsSleepChip, LinearLayout.LayoutParams(0, dp(38), 1f))
        row2.addView(spaceW(dp(6)))
        row2.addView(makeActionChip(R.drawable.ic_screenshot, "Print", false) {
            interaction.onQuickAction(QuickActionType.SCREENSHOT)
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        row2.addView(spaceW(dp(6)))
        row2.addView(makeActionChip(R.drawable.ic_lock, "Bloquear", false) {
            interaction.onQuickAction(QuickActionType.LOCK_SCREEN)
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        col.addView(row2)

        // Até 4 atalhos rápidos de apps configurados
        val shortcuts = IslandPrefs.shortcutPackages
        if (shortcuts.isNotEmpty()) {
            col.addView(spaceH(dp(10)))
            val appsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for (pkg in shortcuts.take(4)) {
                val appTile = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(6), dp(4), dp(6))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#121212"))
                        cornerRadius = dpF(12f)
                        setStroke(dp(1), Color.parseColor("#242424"))
                    }
                    setOnClickListener {
                        IslandHub.serviceBridge?.openApp(pkg)
                        interaction.onCloseExpanded()
                    }
                }
                val icon = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()
                val iv = ImageView(context).apply {
                    if (icon != null) setImageDrawable(icon) else setImageResource(R.drawable.ic_apps)
                }
                appTile.addView(iv, LinearLayout.LayoutParams(dp(26), dp(26)))
                appTile.addView(spaceH(dp(2)))
                appTile.addView(makeText(AppClassifier.getAppLabel(context, pkg), 9.5f, Color.parseColor("#CCCCCC"), false).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                })
                appsRow.addView(appTile, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = dp(3)
                    rightMargin = dp(3)
                })
            }
            col.addView(appsRow)
        }
        return col
    }

    private fun buildInboxPanel(snap: IslandSnapshot): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(makeText("Últimas notificações (${snap.history.size}/20)", 11.5f, Color.parseColor("#9E9E9E"), false),
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (snap.history.isNotEmpty()) {
            top.addView(makeText("Limpar", 11.5f, Color.WHITE, true).apply {
                setPadding(dp(8), dp(2), dp(4), dp(2))
                setOnClickListener { IslandHub.clearHistory() }
            })
        }
        col.addView(top)
        col.addView(spaceH(dp(8)))

        if (snap.history.isEmpty()) {
            col.addView(makeText("Nenhuma notificação salva ainda.", 12f, Color.parseColor("#777777"), false).apply {
                setPadding(0, dp(10), 0, dp(10))
            })
            return col
        }

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(170))
        }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val fmt = SimpleDateFormat("HH:mm", Locale("pt", "BR"))
        for (item in snap.history) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#111111"))
                    cornerRadius = dpF(10f)
                }
                setOnClickListener {
                    if (item.packageName.isNotBlank()) {
                        IslandHub.serviceBridge?.openApp(item.packageName)
                        interaction.onCloseExpanded()
                    }
                }
            }
            val meta = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            meta.addView(makeText("${item.appLabel} · ${item.title}", 11.5f, Color.WHITE, true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            meta.addView(makeText(fmt.format(Date(item.timestampMs)), 10f, Color.parseColor("#888888"), false))
            row.addView(meta)
            if (item.text.isNotBlank()) {
                row.addView(makeText(item.text, 11f, Color.parseColor("#BDBDBD"), false).apply {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
            list.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(5)
            })
        }
        scroll.addView(list)
        col.addView(scroll)
        return col
    }

    // ---------- HELPERS UI ----------
    private fun makeTabChip(label: String, active: Boolean, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(if (active) Color.BLACK else Color.parseColor("#BDBDBD"))
            typeface = Typeface.create(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
            setPadding(dp(11), dp(4), dp(11), dp(4))
            background = GradientDrawable().apply {
                setColor(if (active) Color.WHITE else Color.parseColor("#181818"))
                cornerRadius = dpF(14f)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeActionChip(iconRes: Int, label: String, active: Boolean, onClick: () -> Unit): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(4), dp(6), dp(4))
            background = GradientDrawable().apply {
                setColor(if (active) Color.WHITE else Color.parseColor("#161616"))
                cornerRadius = dpF(14f)
                setStroke(dp(1), if (active) Color.WHITE else Color.parseColor("#2A2A2A"))
            }
            val tint = if (active) Color.BLACK else Color.WHITE
            addView(makeIconView(iconRes, tint), LinearLayout.LayoutParams(dp(14), dp(14)))
            addView(spaceW(dp(5)))
            addView(makeText(label, 10.5f, tint, active).apply {
                tag = "label"
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            setOnClickListener { onClick() }
        }
    }

    private fun makeCircleButton(iconRes: Int, bg: Int, tint: Int, sizePx: Int, onClick: () -> Unit): ImageView {
        return ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, iconRes)?.mutate()?.apply { setTint(tint) })
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(bg)
                if (bg == Color.TRANSPARENT) setStroke(dp(1), Color.parseColor("#2E2E2E"))
            }
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
            setOnClickListener { onClick() }
        }
    }

    private fun makeIconView(resId: Int, tint: Int): ImageView {
        return ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, resId)?.mutate()?.apply { setTint(tint) })
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
    }

    private fun makeText(text: String, sp: Float, color: Int, bold: Boolean): TextView {
        return TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun spaceW(px: Int) = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(px, 1)
    }

    private fun spaceH(px: Int) = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, px)
    }

    private fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val m = totalSec / 60L
        val s = totalSec % 60L
        return String.format("%d:%02d", m, s)
    }
}

/**
 * Imagem de capa arredondada com crossfade suave de 280 ms na troca de faixa.
 */
private class CrossfadeArtView(context: Context, private val radiusPx: Float) : View(context) {
    private var currentBmp: Bitmap? = null
    private var previousBmp: Bitmap? = null
    private var changedAtMs = 0L
    private val rect = RectF()
    private val clipPath = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D1D1D") }

    fun setBitmap(cur: Bitmap?, prev: Bitmap?, changedAt: Long) {
        if (cur === currentBmp && changedAt == changedAtMs) return
        currentBmp = cur
        previousBmp = prev
        changedAtMs = changedAt
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        rect.set(0f, 0f, w, h)
        clipPath.reset()
        clipPath.addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW)

        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawRect(rect, fallbackPaint)

        val elapsed = (SystemClock.uptimeMillis() - changedAtMs).coerceAtLeast(0L)
        val progress = if (changedAtMs > 0L) (elapsed / 280f).coerceIn(0f, 1f) else 1f

        val prev = previousBmp
        if (progress < 1f && prev != null && !prev.isRecycled) {
            paint.alpha = ((1f - progress) * 255).toInt()
            canvas.drawBitmap(prev, null, rect, paint)
        }
        val cur = currentBmp
        if (cur != null && !cur.isRecycled) {
            paint.alpha = (progress * 255).toInt()
            canvas.drawBitmap(cur, null, rect, paint)
        }
        paint.alpha = 255
        canvas.restore()

        if (progress < 1f) {
            postInvalidateOnAnimation()
        }
    }
}
