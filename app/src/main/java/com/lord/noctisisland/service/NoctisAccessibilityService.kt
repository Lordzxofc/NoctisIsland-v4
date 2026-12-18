package com.lord.noctisisland.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.lord.noctisisland.core.HapticHelper
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.IslandServiceBridge
import com.lord.noctisisland.core.IslandSnapshot
import com.lord.noctisisland.features.BatteryMonitor
import com.lord.noctisisland.features.BluetoothMonitor
import com.lord.noctisisland.features.IslandMediaController
import com.lord.noctisisland.features.SystemEventMonitor
import com.lord.noctisisland.features.TimerManager
import com.lord.noctisisland.overlay.IslandOverlayController

class NoctisAccessibilityService : AccessibilityService(), IslandHub.Listener, IslandServiceBridge {
    private lateinit var haptics: HapticHelper
    private lateinit var overlayController: IslandOverlayController
    private lateinit var mediaController: IslandMediaController
    private lateinit var batteryMonitor: BatteryMonitor
    private lateinit var bluetoothMonitor: BluetoothMonitor
    private lateinit var systemMonitor: SystemEventMonitor
    private lateinit var timerManager: TimerManager

    private var cameraManager: CameraManager? = null
    private var backCameraId: String? = null
    private var isTorchOn = false
    private var screenReceiverRegistered = false

    private val ignoredForegroundPackages = setOf(
        "com.android.systemui",
        "android",
        "com.google.android.inputmethod.latin",
        "com.touchtype.swiftkey",
        "com.xiaomi.inputmethod"
    )

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == backCameraId) {
                isTorchOn = enabled
                IslandHub.setFlashlightOn(enabled)
            }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> {
                    mediaController.setScreenOn(true)
                    overlayController.ensureAlive()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    mediaController.setScreenOn(false)
                    IslandHub.setExpanded(false)
                    IslandHub.setKeepScreenOn(false)
                }
                Intent.ACTION_USER_PRESENT -> {
                    overlayController.ensureAlive()
                    mediaController.refreshSessions()
                    systemMonitor.checkNextAlarmOnUnlock()
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        haptics = HapticHelper(this)
        overlayController = IslandOverlayController(this, haptics)
        mediaController = IslandMediaController(this)
        batteryMonitor = BatteryMonitor(this)
        bluetoothMonitor = BluetoothMonitor(this)
        systemMonitor = SystemEventMonitor(this)
        timerManager = TimerManager(this, haptics) { mediaController.pauseOnly() }

        initCameraTorch()

        IslandHub.serviceBridge = this
        IslandHub.setAccessibilityConnected(true)
        IslandHub.setLandscape(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
        IslandHub.addListener(this)

        overlayController.attach()
        mediaController.start()
        batteryMonitor.start()
        bluetoothMonitor.start()
        systemMonitor.start()
        registerScreenReceiver()
    }

    private fun initCameraTorch() {
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
            cameraManager = cm
            backCameraId = cm.cameraIdList.firstOrNull { id ->
                val ch = cm.getCameraCharacteristics(id)
                val hasFlash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = ch.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            }
            cm.registerTorchCallback(torchCallback, null)
        } catch (_: Exception) {
        }
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        try {
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
            screenReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString().orEmpty()
            if (pkg.isNotBlank() && pkg != packageName && !ignoredForegroundPackages.contains(pkg)) {
                IslandHub.setForegroundPackage(pkg)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        IslandHub.setLandscape(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    override fun onInterrupt() {
        // Nenhuma ação necessária
    }

    override fun onDestroy() {
        super.onDestroy()
        IslandHub.removeListener(this)
        if (IslandHub.serviceBridge === this) {
            IslandHub.serviceBridge = null
        }
        IslandHub.setAccessibilityConnected(false)

        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
            screenReceiverRegistered = false
        }
        try { cameraManager?.unregisterTorchCallback(torchCallback) } catch (_: Exception) {}
        if (::mediaController.isInitialized) mediaController.stop()
        if (::batteryMonitor.isInitialized) batteryMonitor.stop()
        if (::bluetoothMonitor.isInitialized) bluetoothMonitor.stop()
        if (::systemMonitor.isInitialized) systemMonitor.stop()
        if (::timerManager.isInitialized) timerManager.release()
        if (::overlayController.isInitialized) overlayController.detach()
    }

    override fun onSnapshotChanged(snapshot: IslandSnapshot) {
        if (::overlayController.isInitialized) {
            overlayController.update(snapshot)
        }
    }

    // ---------- IslandServiceBridge ----------
    override fun mediaPlayPause() = mediaController.playPause()
    override fun mediaNext() = mediaController.next()
    override fun mediaPrevious() = mediaController.previous()
    override fun mediaSeekTo(positionMs: Long) = mediaController.seekTo(positionMs)

    override fun toggleFlashlight() {
        val cm = cameraManager ?: return
        val id = backCameraId ?: return
        try {
            cm.setTorchMode(id, !isTorchOn)
        } catch (_: Exception) {
        }
    }

    override fun toggleKeepScreenOn() {
        val next = !IslandHub.currentSnapshot().isKeepScreenOn
        IslandHub.setKeepScreenOn(next)
    }

    override fun performScreenshot() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        }
    }

    override fun performLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }
    }

    override fun startOrTogglePomodoro() = timerManager.startOrTogglePomodoro()
    override fun resetTimer() = timerManager.reset()
    override fun addTimerMinute() = timerManager.addMinute()
    override fun startSleepTimer(minutes: Int) = timerManager.startSleepTimer(minutes)

    override fun dismissAlertOrTimer() {
        IslandHub.clearAlert()
    }

    override fun replyNotification(replyText: String) {
        NoctisNotificationListener.instance?.sendReply(replyText)
    }

    override fun openActiveNotification() {
        val pi = IslandHub.currentSnapshot().notification?.contentIntent ?: return
        try {
            pi.send()
        } catch (_: Exception) {
        }
    }

    override fun openApp(packageName: String) {
        try {
            val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launch)
        } catch (_: Exception) {
        }
    }

    override fun setOverlayFocusable(focusable: Boolean) {
        if (::overlayController.isInitialized) {
            overlayController.setFocusable(focusable)
        }
    }

    override fun refreshMediaState() {
        if (::mediaController.isInitialized) {
            mediaController.refreshSessions()
        }
    }
}
