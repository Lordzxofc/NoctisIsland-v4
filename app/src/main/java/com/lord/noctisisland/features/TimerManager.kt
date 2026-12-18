package com.lord.noctisisland.features

import android.app.NotificationManager
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import com.lord.noctisisland.R
import com.lord.noctisisland.core.AlertKind
import com.lord.noctisisland.core.AlertState
import com.lord.noctisisland.core.HapticHelper
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.IslandPrefs
import com.lord.noctisisland.core.TimerState

class TimerManager(
    private val context: Context,
    private val haptics: HapticHelper,
    private val onSleepExpired: () -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    private var timerEndAtMs = 0L
    private var pausedRemainingMs = 0L
    private var totalMs = 0L
    private var isRunning = false
    private var isPaused = false
    private var isPomodoro = false
    private var isBreakPhase = false
    private var completedCycles = 0
    private var appliedDnd = false

    private var sleepEndAtMs = 0L

    private val tickRunnable = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            var needNextTick = false

            if (isRunning) {
                val rem = (timerEndAtMs - now).coerceAtLeast(0L)
                if (rem <= 0L) {
                    onTimerFinished()
                } else {
                    needNextTick = true
                    pushTimer(rem)
                }
            }

            if (sleepEndAtMs > 0L) {
                val sRem = (sleepEndAtMs - now).coerceAtLeast(0L)
                if (sRem <= 0L) {
                    sleepEndAtMs = 0L
                    IslandHub.updateSleepTimer(0L)
                    onSleepExpired()
                    IslandHub.showAlert(
                        AlertState(
                            kind = AlertKind.INFO,
                            title = "Sleep Timer",
                            subtitle = "Mídia pausada automaticamente",
                            iconRes = R.drawable.ic_sleep
                        ),
                        3200L
                    )
                } else {
                    needNextTick = true
                    IslandHub.updateSleepTimer(sRem)
                }
            }

            if (needNextTick) {
                handler.postDelayed(this, 500L)
            }
        }
    }

    fun startOrTogglePomodoro() {
        when {
            isRunning -> pause()
            isPaused -> resume()
            else -> startPomodoroFocus()
        }
    }

    fun startPomodoroFocus() {
        isPomodoro = true
        isBreakPhase = false
        totalMs = IslandPrefs.pomodoroFocusMin * 60_000L
        timerEndAtMs = System.currentTimeMillis() + totalMs
        isRunning = true
        isPaused = false
        setDndIfAllowed(true)
        pushTimer(totalMs)
        scheduleTick()
    }

    private fun startPomodoroBreak() {
        isPomodoro = true
        isBreakPhase = true
        totalMs = IslandPrefs.pomodoroBreakMin * 60_000L
        timerEndAtMs = System.currentTimeMillis() + totalMs
        isRunning = true
        isPaused = false
        setDndIfAllowed(false)
        pushTimer(totalMs)
        scheduleTick()
    }

    fun startSimpleTimer(minutes: Int) {
        isPomodoro = false
        isBreakPhase = false
        totalMs = minutes.coerceAtLeast(1) * 60_000L
        timerEndAtMs = System.currentTimeMillis() + totalMs
        isRunning = true
        isPaused = false
        pushTimer(totalMs)
        scheduleTick()
    }

    fun pause() {
        if (!isRunning) return
        pausedRemainingMs = (timerEndAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
        isRunning = false
        isPaused = true
        if (isPomodoro && !isBreakPhase) {
            setDndIfAllowed(false)
        }
        pushTimer(pausedRemainingMs)
    }

    fun resume() {
        if (!isPaused || pausedRemainingMs <= 0L) return
        timerEndAtMs = System.currentTimeMillis() + pausedRemainingMs
        isRunning = true
        isPaused = false
        if (isPomodoro && !isBreakPhase) {
            setDndIfAllowed(true)
        }
        pushTimer(pausedRemainingMs)
        scheduleTick()
    }

    fun addMinute() {
        if (isRunning) {
            timerEndAtMs += 60_000L
            totalMs += 60_000L
            pushTimer((timerEndAtMs - System.currentTimeMillis()).coerceAtLeast(0L))
        } else if (isPaused) {
            pausedRemainingMs += 60_000L
            totalMs += 60_000L
            pushTimer(pausedRemainingMs)
        }
    }

    fun reset() {
        isRunning = false
        isPaused = false
        isPomodoro = false
        isBreakPhase = false
        pausedRemainingMs = 0L
        totalMs = 0L
        setDndIfAllowed(false)
        pushTimer(0L)
    }

    fun startSleepTimer(minutes: Int) {
        if (minutes <= 0) {
            sleepEndAtMs = 0L
            IslandHub.updateSleepTimer(0L)
            return
        }
        sleepEndAtMs = System.currentTimeMillis() + minutes * 60_000L
        IslandHub.updateSleepTimer(minutes * 60_000L)
        scheduleTick()
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        setDndIfAllowed(false)
    }

    private fun onTimerFinished() {
        haptics.alert()
        if (isPomodoro) {
            if (!isBreakPhase) {
                completedCycles++
                IslandHub.showAlert(
                    AlertState(
                        kind = AlertKind.TIMER_DONE,
                        title = "Foco concluído",
                        subtitle = "Pausa de ${IslandPrefs.pomodoroBreakMin} min iniciada",
                        accentColor = Color.WHITE,
                        iconRes = R.drawable.ic_timer
                    ),
                    5000L
                )
                startPomodoroBreak()
            } else {
                isRunning = false
                isPaused = false
                setDndIfAllowed(false)
                pushTimer(0L)
                IslandHub.showAlert(
                    AlertState(
                        kind = AlertKind.TIMER_DONE,
                        title = "Pausa encerrada",
                        subtitle = "Ciclo #$completedCycles pronto",
                        accentColor = Color.WHITE,
                        iconRes = R.drawable.ic_timer
                    ),
                    5000L
                )
            }
        } else {
            isRunning = false
            isPaused = false
            pushTimer(0L)
            IslandHub.showAlert(
                AlertState(
                    kind = AlertKind.TIMER_DONE,
                    title = "Timer finalizado",
                    subtitle = "Toque na ilha para dispensar",
                    accentColor = Color.WHITE,
                    iconRes = R.drawable.ic_timer
                ),
                8000L
            )
        }
    }

    private fun setDndIfAllowed(enable: Boolean) {
        if (!IslandPrefs.pomodoroDndEnabled && enable) return
        val nm = notificationManager ?: return
        try {
            if (!nm.isNotificationPolicyAccessGranted) return
            if (enable && !appliedDnd) {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                appliedDnd = true
            } else if (!enable && appliedDnd) {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                appliedDnd = false
            }
        } catch (_: Exception) {
        }
    }

    private fun scheduleTick() {
        handler.removeCallbacks(tickRunnable)
        handler.post(tickRunnable)
    }

    private fun pushTimer(remainingMs: Long) {
        IslandHub.updateTimer(
            TimerState(
                isRunning = isRunning,
                isPaused = isPaused,
                isPomodoro = isPomodoro,
                isBreakPhase = isBreakPhase,
                remainingMs = remainingMs,
                totalMs = totalMs,
                completedCycles = completedCycles
            )
        )
    }
}
