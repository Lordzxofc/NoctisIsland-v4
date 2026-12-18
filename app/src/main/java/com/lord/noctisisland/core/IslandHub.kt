package com.lord.noctisisland.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

interface IslandServiceBridge {
    fun mediaPlayPause()
    fun mediaNext()
    fun mediaPrevious()
    fun mediaSeekTo(positionMs: Long)
    fun toggleFlashlight()
    fun toggleKeepScreenOn()
    fun performScreenshot()
    fun performLockScreen()
    fun startOrTogglePomodoro()
    fun resetTimer()
    fun addTimerMinute()
    fun startSleepTimer(minutes: Int)
    fun dismissAlertOrTimer()
    fun replyNotification(replyText: String)
    fun openActiveNotification()
    fun openApp(packageName: String)
    fun setOverlayFocusable(focusable: Boolean)
    fun refreshMediaState()
}

object IslandHub {
    fun interface Listener {
        fun onSnapshotChanged(snapshot: IslandSnapshot)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Listener>()

    @Volatile
    var serviceBridge: IslandServiceBridge? = null

    @Volatile
    var isAccessibilityConnected: Boolean = false
        private set

    @Volatile
    var isNotificationListenerConnected: Boolean = false
        private set

    private var media = MediaState()
    private var notification: NotificationState? = null
    private var download: DownloadState? = null
    private var timer = TimerState()
    private var sleepTimerRemainingMs: Long = 0L
    private var alert: AlertState? = null
    private var battery = BatteryInfo()
    private var isExpanded = false
    private var expandedPanel = ExpandedPanel.DEFAULT
    private var isCalibrationMode = false
    private var isFlashlightOn = false
    private var isKeepScreenOn = false
    private var isLandscape = false
    private var foregroundPackage = ""
    private var swapped = false
    private var history: MutableList<NotificationHistoryItem> = ArrayList()
    @Volatile
    private var visualizerLevels = FloatArray(5)
    @Volatile
    private var hasActiveVisualizerSignal = false

    private val dedupeMap = HashMap<String, Long>()
    private var notifClearRunnable: Runnable? = null
    private var alertClearRunnable: Runnable? = null
    private var downloadClearRunnable: Runnable? = null

    fun init(context: Context) {
        history = IslandPrefs.loadNotificationHistory().toMutableList()
    }

    fun addListener(listener: Listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener)
        }
        val snap = currentSnapshot()
        mainHandler.post { listener.onSnapshotChanged(snap) }
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun setAccessibilityConnected(connected: Boolean) {
        isAccessibilityConnected = connected
        emit()
    }

    fun setNotificationListenerConnected(connected: Boolean) {
        isNotificationListenerConnected = connected
        emit()
    }

    fun updateMedia(state: MediaState) {
        mainHandler.post {
            media = state
            if (!state.hasActiveSession && swapped) {
                swapped = false
            }
            emitNow()
        }
    }

    fun pushNotification(state: NotificationState): Boolean {
        val dedupeKey = "${state.packageName}|${state.title.trim()}|${state.text.trim()}"
        val now = System.currentTimeMillis()
        synchronized(dedupeMap) {
            dedupeMap.entries.removeAll { now - it.value > 15_000L }
            val last = dedupeMap[dedupeKey]
            if (last != null && now - last < 2_500L) {
                return false
            }
            dedupeMap[dedupeKey] = now
        }

        mainHandler.post {
            if (IslandPrefs.inboxEnabled) {
                history.add(
                    0,
                    NotificationHistoryItem(
                        packageName = state.packageName,
                        appLabel = state.appLabel,
                        title = state.title,
                        text = state.text,
                        timestampMs = state.timestampMs
                    )
                )
                if (history.size > 20) {
                    history = history.subList(0, 20).toMutableList()
                }
                IslandPrefs.saveNotificationHistory(history)
            }
            notification = state
            scheduleNotificationClear()
            emitNow()
        }
        return true
    }

    private fun scheduleNotificationClear() {
        notifClearRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (!isExpanded || expandedPanel != ExpandedPanel.DEFAULT) {
                notification = null
                emitNow()
            } else {
                // Adia se o usuário estiver lendo/respondendo
                scheduleNotificationClear()
            }
        }
        notifClearRunnable = r
        mainHandler.postDelayed(r, IslandPrefs.notificationDurationSec * 1000L)
    }

    fun clearNotification() {
        mainHandler.post {
            notifClearRunnable?.let { mainHandler.removeCallbacks(it) }
            notification = null
            if (isExpanded && activeEvents().isEmpty()) {
                isExpanded = false
                expandedPanel = ExpandedPanel.DEFAULT
            }
            emitNow()
        }
    }

    fun clearHistory() {
        mainHandler.post {
            history.clear()
            IslandPrefs.saveNotificationHistory(emptyList())
            emitNow()
        }
    }

    fun updateDownload(state: DownloadState?) {
        mainHandler.post {
            downloadClearRunnable?.let { mainHandler.removeCallbacks(it) }
            download = state
            if (state != null && state.isComplete) {
                val r = Runnable {
                    download = null
                    emitNow()
                }
                downloadClearRunnable = r
                mainHandler.postDelayed(r, 2200L)
            }
            emitNow()
        }
    }

    fun updateTimer(state: TimerState) {
        mainHandler.post {
            timer = state
            emitNow()
        }
    }

    fun updateSleepTimer(remainingMs: Long) {
        mainHandler.post {
            sleepTimerRemainingMs = remainingMs.coerceAtLeast(0L)
            emitNow()
        }
    }

    fun showAlert(alertState: AlertState, durationMs: Long = 3200L) {
        mainHandler.post {
            alertClearRunnable?.let { mainHandler.removeCallbacks(it) }
            alert = alertState.copy(expiresAtMs = System.currentTimeMillis() + durationMs)
            val r = Runnable {
                alert = null
                emitNow()
            }
            alertClearRunnable = r
            mainHandler.postDelayed(r, durationMs)
            emitNow()
        }
    }

    fun clearAlert() {
        mainHandler.post {
            alertClearRunnable?.let { mainHandler.removeCallbacks(it) }
            alert = null
            emitNow()
        }
    }

    fun updateBattery(info: BatteryInfo) {
        mainHandler.post {
            battery = info
            emitNow()
        }
    }

    fun setExpanded(expanded: Boolean, panel: ExpandedPanel = ExpandedPanel.DEFAULT) {
        mainHandler.post {
            isExpanded = expanded
            expandedPanel = if (expanded) panel else ExpandedPanel.DEFAULT
            if (!expanded) {
                serviceBridge?.setOverlayFocusable(false)
            }
            emitNow()
        }
    }

    fun setExpandedPanel(panel: ExpandedPanel) {
        mainHandler.post {
            if (!isExpanded) isExpanded = true
            expandedPanel = panel
            emitNow()
        }
    }

    fun setCalibrationMode(enabled: Boolean) {
        mainHandler.post {
            isCalibrationMode = enabled
            if (enabled) isExpanded = false
            emitNow()
        }
    }

    fun setFlashlightOn(on: Boolean) {
        mainHandler.post {
            if (isFlashlightOn != on) {
                isFlashlightOn = on
                emitNow()
            }
        }
    }

    fun setKeepScreenOn(on: Boolean) {
        mainHandler.post {
            if (isKeepScreenOn != on) {
                isKeepScreenOn = on
                emitNow()
            }
        }
    }

    fun setLandscape(landscape: Boolean) {
        mainHandler.post {
            if (isLandscape != landscape) {
                isLandscape = landscape
                if (landscape && isExpanded) {
                    isExpanded = false
                    expandedPanel = ExpandedPanel.DEFAULT
                }
                emitNow()
            }
        }
    }

    fun setForegroundPackage(pkg: String) {
        mainHandler.post {
            if (foregroundPackage != pkg) {
                foregroundPackage = pkg
                emitNow()
            }
        }
    }

    fun updateVisualizer(levels: FloatArray, activeSignal: Boolean) {
        if (levels.size == 5) {
            visualizerLevels = levels.copyOf()
        }
        hasActiveVisualizerSignal = activeSignal
    }

    fun getVisualizerLevels(): FloatArray = visualizerLevels
    fun hasVisualizerSignal(): Boolean = hasActiveVisualizerSignal

    fun swapPrimaryAndSecondary() {
        mainHandler.post {
            val active = activeEvents()
            if (active.size >= 2) {
                swapped = !swapped
                emitNow()
            }
        }
    }

    fun cycleEvents() {
        swapPrimaryAndSecondary()
    }

    fun notifyPrefsChanged() {
        mainHandler.post { emitNow() }
    }

    private fun activeEvents(): List<IslandEventType> {
        val list = ArrayList<IslandEventType>(4)
        if (alert != null) list.add(IslandEventType.ALERT)
        if (notification != null) list.add(IslandEventType.NOTIFICATION)
        if (timer.isRunning || timer.isPaused) list.add(IslandEventType.TIMER)
        if (download != null && IslandPrefs.downloadProgressEnabled) list.add(IslandEventType.DOWNLOAD)
        if (media.hasActiveSession && !(IslandPrefs.hideInVideoApps && media.isVideoApp)) {
            list.add(IslandEventType.MEDIA)
        }
        if (isFlashlightOn && IslandPrefs.showFlashlightIndicator) {
            list.add(IslandEventType.FLASHLIGHT)
        }
        return list
    }

    fun currentSnapshot(): IslandSnapshot {
        val active = activeEvents()
        val p: IslandEventType?
        val s: IslandEventType?
        when {
            active.isEmpty() -> {
                p = null
                s = null
            }
            active.size == 1 -> {
                p = active[0]
                s = null
                swapped = false
            }
            else -> {
                if (swapped) {
                    p = active[1]
                    s = active[0]
                } else {
                    p = active[0]
                    s = active[1]
                }
            }
        }
        val hiddenByApp = foregroundPackage.isNotBlank() &&
            IslandPrefs.hiddenPackages.contains(foregroundPackage)
        return IslandSnapshot(
            primary = p,
            secondary = if (IslandPrefs.satelliteEnabled) s else null,
            media = media,
            notification = notification,
            download = download,
            timer = timer,
            sleepTimerRemainingMs = sleepTimerRemainingMs,
            alert = alert,
            battery = battery,
            isExpanded = isExpanded,
            expandedPanel = expandedPanel,
            isCalibrationMode = isCalibrationMode,
            isFlashlightOn = isFlashlightOn,
            isKeepScreenOn = isKeepScreenOn,
            isLandscape = isLandscape,
            foregroundPackage = foregroundPackage,
            isHiddenByAppRule = hiddenByApp,
            history = history.toList(),
            visualizerLevels = visualizerLevels.copyOf(),
            hasActiveVisualizerSignal = hasActiveVisualizerSignal
        )
    }

    private fun emit() {
        mainHandler.post { emitNow() }
    }

    private fun emitNow() {
        val snap = currentSnapshot()
        for (listener in listeners) {
            listener.onSnapshotChanged(snap)
        }
    }
}
