package com.lord.noctisisland.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.lord.noctisisland.core.HapticHelper
import com.lord.noctisisland.core.IslandEventType
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.IslandPrefs
import com.lord.noctisisland.core.IslandSnapshot
import com.lord.noctisisland.core.QuickActionType

/**
 * Gerencia janelas TYPE_ACCESSIBILITY_OVERLAY com segurança no HyperOS:
 * - Pílula recolhida com área exata (não bloqueia toques fora dela)
 * - Bolha satélite separada com toque para inverter evento principal/secundário
 * - Camada transparente de toque-fora ativa SOMENTE enquanto expandida
 * - View 1x1 transparente com FLAG_KEEP_SCREEN_ON quando usuário ativa "Manter tela ligada"
 * - Animações com mola (SpringAnimation) fluidas em 120 Hz
 */
class IslandOverlayController(
    private val context: Context,
    private val haptics: HapticHelper
) : IslandInteractionListener {

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()

    private val pillView = IslandPillView(context, this)
    private val satelliteView = SatelliteBubbleView(context).apply {
        setOnClickListener {
            haptics.swap()
            bounceSpring(this, 0.80f)
            IslandHub.swapPrimaryAndSecondary()
        }
    }

    private val outsideScrim = FrameLayout(context).apply {
        setBackgroundColor(Color.TRANSPARENT)
        setOnClickListener { onCloseExpanded() }
    }

    private val keepAwakeView = View(context).apply {
        setBackgroundColor(Color.TRANSPARENT)
    }

    private var pillAttached = false
    private var satelliteAttached = false
    private var scrimAttached = false
    private var keepAwakeAttached = false
    private var lastWasExpanded = false
    private var currentFocusable = false

    private var pillParams: WindowManager.LayoutParams? = null

    fun attach() {
        update(IslandHub.currentSnapshot())
    }

    fun detach() {
        safeRemove(pillView, pillAttached) { pillAttached = false }
        safeRemove(satelliteView, satelliteAttached) { satelliteAttached = false }
        safeRemove(outsideScrim, scrimAttached) { scrimAttached = false }
        safeRemove(keepAwakeView, keepAwakeAttached) { keepAwakeAttached = false }
        currentFocusable = false
        lastWasExpanded = false
    }

    fun ensureAlive() {
        val snap = IslandHub.currentSnapshot()
        if (shouldShowPill(snap) && !pillView.isAttachedToWindow) {
            pillAttached = false
        }
        update(snap)
    }

    fun setFocusable(focusable: Boolean) {
        if (currentFocusable == focusable) return
        currentFocusable = focusable
        val p = pillParams ?: return
        if (!pillAttached || !pillView.isAttachedToWindow) return
        p.flags = if (focusable) {
            (p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv())
        } else {
            p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        try {
            wm.updateViewLayout(pillView, p)
        } catch (_: Exception) {
        }
    }

    private fun shouldShowPill(snap: IslandSnapshot): Boolean {
        if (snap.isCalibrationMode) return true
        if (IslandPrefs.hideInLandscape && snap.isLandscape) return false
        if (snap.isHiddenByAppRule && !snap.isExpanded) return false
        return snap.primary != null || snap.isExpanded
    }

    fun update(snap: IslandSnapshot) {
        // Keep-screen-on global via view 1x1 sem bloquear toque
        if (snap.isKeepScreenOn) {
            if (!keepAwakeAttached) {
                val kp = baseParams(1, 1, Gravity.TOP or Gravity.START, 0, 0).apply {
                    flags = flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                }
                safeAdd(keepAwakeView, kp) { keepAwakeAttached = true }
            }
        } else {
            safeRemove(keepAwakeView, keepAwakeAttached) { keepAwakeAttached = false }
        }

        if (!shouldShowPill(snap)) {
            safeRemove(outsideScrim, scrimAttached) { scrimAttached = false }
            safeRemove(satelliteView, satelliteAttached) { satelliteAttached = false }
            safeRemove(pillView, pillAttached) { pillAttached = false }
            lastWasExpanded = false
            currentFocusable = false
            return
        }

        pillView.bind(snap)

        if (snap.isExpanded) {
            // 1. Remove satélite quando expandida
            safeRemove(satelliteView, satelliteAttached) { satelliteAttached = false }

            // 2. Adiciona camada transparente para fechar ao tocar fora
            if (!scrimAttached) {
                val sp = baseParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    Gravity.TOP or Gravity.START,
                    0,
                    0
                )
                safeAdd(outsideScrim, sp) { scrimAttached = true }
            }

            // 3. Janela expandida centralizada abaixo do furo da câmera
            val screenW = context.resources.displayMetrics.widthPixels
            val w = (screenW - dp(24)).coerceAtMost(dp(380))
            val p = baseParams(w, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL, dp(IslandPrefs.offsetX), dp(IslandPrefs.offsetY))
            if (currentFocusable) {
                p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            }
            p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            pillParams = p

            if (!pillAttached) {
                safeAdd(pillView, p) { pillAttached = true }
            } else {
                // Garante que a pílula fique acima do outsideScrim
                if (!lastWasExpanded) {
                    safeRemove(pillView, pillAttached) { pillAttached = false }
                    safeAdd(pillView, p) { pillAttached = true }
                } else {
                    safeUpdate(pillView, p)
                }
            }

            if (!lastWasExpanded) {
                animateSpringEnter(pillView)
            }
            lastWasExpanded = true
        } else {
            currentFocusable = false
            safeRemove(outsideScrim, scrimAttached) { scrimAttached = false }

            val baseW = when (snap.primary) {
                IslandEventType.NOTIFICATION, IslandEventType.ALERT -> maxOf(IslandPrefs.pillWidthDp + 52, 184)
                IslandEventType.DOWNLOAD -> maxOf(IslandPrefs.pillWidthDp + 30, 162)
                IslandEventType.FLASHLIGHT -> maxOf(IslandPrefs.pillWidthDp - 10, 118)
                else -> IslandPrefs.pillWidthDp
            }
            val w = dp(baseW.coerceIn(96, 250))
            val h = dp(IslandPrefs.pillHeightDp)
            val ox = dp(IslandPrefs.offsetX)
            val oy = dp(IslandPrefs.offsetY)
            val p = baseParams(w, h, Gravity.TOP or Gravity.CENTER_HORIZONTAL, ox, oy)
            pillParams = p

            if (!pillAttached) {
                safeAdd(pillView, p) { pillAttached = true }
                animateSpringEnter(pillView)
            } else {
                safeUpdate(pillView, p)
                if (lastWasExpanded) {
                    bounceSpring(pillView, 0.90f)
                }
            }

            // Bolha satélite separada (gap de 8dp deixa o espaço intermediário clicável)
            if (snap.secondary != null && !snap.isCalibrationMode) {
                satelliteView.bind(snap)
                val satSize = h
                val satX = ox + (w / 2) + dp(8) + (satSize / 2)
                val satParams = baseParams(satSize, satSize, Gravity.TOP or Gravity.CENTER_HORIZONTAL, satX, oy)
                if (!satelliteAttached) {
                    safeAdd(satelliteView, satParams) { satelliteAttached = true }
                    animateSpringEnter(satelliteView)
                } else {
                    safeUpdate(satelliteView, satParams)
                }
            } else {
                safeRemove(satelliteView, satelliteAttached) { satelliteAttached = false }
            }
            lastWasExpanded = false
        }
    }

    private fun baseParams(w: Int, h: Int, gravity: Int, x: Int, y: Int): WindowManager.LayoutParams {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        return WindowManager.LayoutParams(
            w,
            h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
            this.x = x
            this.y = y
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun animateSpringEnter(view: View) {
        view.scaleX = 0.86f
        view.scaleY = 0.86f
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(150L).start()
        SpringAnimation(view, DynamicAnimation.SCALE_X, 1f).apply {
            spring = SpringForce(1f).apply {
                stiffness = SpringForce.STIFFNESS_MEDIUM
                dampingRatio = 0.72f
            }
            start()
        }
        SpringAnimation(view, DynamicAnimation.SCALE_Y, 1f).apply {
            spring = SpringForce(1f).apply {
                stiffness = SpringForce.STIFFNESS_MEDIUM
                dampingRatio = 0.72f
            }
            start()
        }
    }

    private fun bounceSpring(view: View, fromScale: Float) {
        view.scaleX = fromScale
        view.scaleY = fromScale
        SpringAnimation(view, DynamicAnimation.SCALE_X, 1f).apply {
            spring = SpringForce(1f).apply {
                stiffness = SpringForce.STIFFNESS_HIGH
                dampingRatio = 0.65f
            }
            start()
        }
        SpringAnimation(view, DynamicAnimation.SCALE_Y, 1f).apply {
            spring = SpringForce(1f).apply {
                stiffness = SpringForce.STIFFNESS_HIGH
                dampingRatio = 0.65f
            }
            start()
        }
    }

    @SuppressLint("WrongConstant")
    private fun safeAdd(view: View, params: WindowManager.LayoutParams, onAdded: () -> Unit) {
        try {
            if (!view.isAttachedToWindow) {
                wm.addView(view, params)
            }
            onAdded()
        } catch (_: Exception) {
        }
    }

    private fun safeUpdate(view: View, params: WindowManager.LayoutParams) {
        try {
            if (view.isAttachedToWindow) {
                wm.updateViewLayout(view, params)
            }
        } catch (_: Exception) {
        }
    }

    private fun safeRemove(view: View, attached: Boolean, onRemoved: () -> Unit) {
        if (!attached && !view.isAttachedToWindow) return
        try {
            wm.removeViewImmediate(view)
        } catch (_: Exception) {
        }
        onRemoved()
    }

    // ---------- INTERAÇÕES ----------
    override fun onPillTap() {
        val snap = IslandHub.currentSnapshot()
        if (snap.isCalibrationMode && snap.primary == null) return
        haptics.tap()
        if (snap.primary == IslandEventType.ALERT && snap.alert?.kind == com.lord.noctisisland.core.AlertKind.TIMER_DONE) {
            IslandHub.serviceBridge?.dismissAlertOrTimer()
            return
        }
        if (snap.primary == IslandEventType.FLASHLIGHT && snap.isFlashlightOn) {
            IslandHub.serviceBridge?.toggleFlashlight()
            return
        }
        IslandHub.setExpanded(!snap.isExpanded)
    }

    override fun onPillLongPress() {
        val action = IslandPrefs.longPressAction
        if (action != QuickActionType.NONE) {
            haptics.longPress()
            bounceSpring(pillView, 0.90f)
            onQuickAction(action)
        }
    }

    override fun onPillSwipe(direction: Int) {
        val snap = IslandHub.currentSnapshot()
        haptics.tap()
        if (snap.secondary != null) {
            IslandHub.swapPrimaryAndSecondary()
        } else if (snap.primary == IslandEventType.MEDIA) {
            if (direction > 0) {
                IslandHub.serviceBridge?.mediaPrevious()
            } else {
                IslandHub.serviceBridge?.mediaNext()
            }
        }
    }

    override fun onQuickAction(action: QuickActionType) {
        val bridge = IslandHub.serviceBridge ?: return
        haptics.tap()
        when (action) {
            QuickActionType.NONE -> {}
            QuickActionType.FLASHLIGHT -> bridge.toggleFlashlight()
            QuickActionType.SCREENSHOT -> {
                IslandHub.setExpanded(false)
                pillView.postDelayed({ bridge.performScreenshot() }, 180L)
            }
            QuickActionType.LOCK_SCREEN -> {
                IslandHub.setExpanded(false)
                bridge.performLockScreen()
            }
            QuickActionType.KEEP_SCREEN_ON -> bridge.toggleKeepScreenOn()
            QuickActionType.TOGGLE_POMODORO -> bridge.startOrTogglePomodoro()
            QuickActionType.OPEN_QUICK_PANEL -> IslandHub.setExpanded(true, com.lord.noctisisland.core.ExpandedPanel.QUICK_ACTIONS)
            QuickActionType.OPEN_INBOX -> IslandHub.setExpanded(true, com.lord.noctisisland.core.ExpandedPanel.INBOX)
        }
    }

    override fun onCloseExpanded() {
        setFocusable(false)
        IslandHub.setExpanded(false)
    }
}
