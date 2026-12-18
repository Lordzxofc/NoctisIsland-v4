package com.lord.noctisisland.core

import android.app.Notification
import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.Color

enum class IslandEventType {
    MEDIA,
    NOTIFICATION,
    DOWNLOAD,
    TIMER,
    ALERT,
    FLASHLIGHT
}

enum class QuickActionType(val label: String) {
    NONE("Nenhuma"),
    FLASHLIGHT("Lanterna"),
    SCREENSHOT("Print da tela"),
    LOCK_SCREEN("Bloquear tela"),
    KEEP_SCREEN_ON("Manter tela ligada"),
    TOGGLE_POMODORO("Iniciar/pausar foco"),
    OPEN_QUICK_PANEL("Painel rápido"),
    OPEN_INBOX("Histórico de notificações")
}

enum class BarStyle(val label: String) {
    BARS("Barras"),
    WAVE("Onda"),
    DOTS("Pontos")
}

enum class ExpandedPanel {
    DEFAULT,
    QUICK_ACTIONS,
    INBOX
}

enum class AlertKind {
    CHARGE,
    DISCHARGE,
    BATTERY_FULL,
    TEMP_HIGH,
    BLUETOOTH,
    SYSTEM,
    ALARM,
    TIMER_DONE,
    INFO
}

data class MediaState(
    val packageName: String = "",
    val appLabel: String = "",
    val title: String = "",
    val artist: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val positionUpdateTimeMs: Long = 0L,
    val artBitmap: Bitmap? = null,
    val previousArtBitmap: Bitmap? = null,
    val artChangedAtMs: Long = 0L,
    val accentColor: Int = Color.WHITE,
    val isVideoApp: Boolean = false,
    val hasActiveSession: Boolean = false
)

data class NotificationState(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val timestampMs: Long,
    val iconBitmap: Bitmap? = null,
    val canReply: Boolean = false,
    val replyAction: Notification.Action? = null,
    val contentIntent: PendingIntent? = null
)

data class NotificationHistoryItem(
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val timestampMs: Long
)

data class DownloadState(
    val key: String,
    val packageName: String,
    val title: String,
    val progress: Int,
    val max: Int,
    val indeterminate: Boolean,
    val isComplete: Boolean,
    val updatedAtMs: Long
)

data class TimerState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isPomodoro: Boolean = false,
    val isBreakPhase: Boolean = false,
    val remainingMs: Long = 0L,
    val totalMs: Long = 0L,
    val completedCycles: Int = 0
)

data class AlertState(
    val kind: AlertKind,
    val title: String,
    val subtitle: String = "",
    val accentColor: Int = Color.WHITE,
    val expiresAtMs: Long = 0L,
    val iconRes: Int = 0
)

data class BatteryInfo(
    val level: Int = 0,
    val isCharging: Boolean = false,
    val watts: Float = 0f,
    val tempC: Float = 0f,
    val pluggedType: String = ""
)

data class IslandSnapshot(
    val primary: IslandEventType? = null,
    val secondary: IslandEventType? = null,
    val media: MediaState = MediaState(),
    val notification: NotificationState? = null,
    val download: DownloadState? = null,
    val timer: TimerState = TimerState(),
    val sleepTimerRemainingMs: Long = 0L,
    val alert: AlertState? = null,
    val battery: BatteryInfo = BatteryInfo(),
    val isExpanded: Boolean = false,
    val expandedPanel: ExpandedPanel = ExpandedPanel.DEFAULT,
    val isCalibrationMode: Boolean = false,
    val isFlashlightOn: Boolean = false,
    val isKeepScreenOn: Boolean = false,
    val isLandscape: Boolean = false,
    val foregroundPackage: String = "",
    val isHiddenByAppRule: Boolean = false,
    val history: List<NotificationHistoryItem> = emptyList(),
    val visualizerLevels: FloatArray = FloatArray(5),
    val hasActiveVisualizerSignal: Boolean = false
)
