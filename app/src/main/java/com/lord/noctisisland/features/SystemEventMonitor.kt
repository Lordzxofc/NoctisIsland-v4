package com.lord.noctisisland.features

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.lord.noctisisland.R
import com.lord.noctisisland.core.AlertKind
import com.lord.noctisisland.core.AlertState
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.IslandPrefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SystemEventMonitor(private val context: Context) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    private val alarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    private var registered = false
    private var wifiCallbackRegistered = false
    private var lastAirplane: Boolean? = null
    private var lastDnd: Int? = null
    private var lastWifiConnected: Boolean? = null
    private var lastAlarmShownTriggerMs = 0L
    private var lastAlarmShownAtMs = 0L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> {
                    if (!IslandPrefs.systemToggleAlertsEnabled) return
                    val on = Settings.Global.getInt(
                        context.contentResolver,
                        Settings.Global.AIRPLANE_MODE_ON,
                        0
                    ) != 0
                    if (lastAirplane != null && lastAirplane != on) {
                        IslandHub.showAlert(
                            AlertState(
                                kind = AlertKind.SYSTEM,
                                title = if (on) "Modo Avião ligado" else "Modo Avião desligado",
                                iconRes = R.drawable.ic_system
                            ),
                            2400L
                        )
                    }
                    lastAirplane = on
                }

                NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> {
                    if (!IslandPrefs.systemToggleAlertsEnabled) return
                    val filter = notificationManager?.currentInterruptionFilter ?: return
                    if (lastDnd != null && lastDnd != filter) {
                        val isDnd = filter != NotificationManager.INTERRUPTION_FILTER_ALL
                        IslandHub.showAlert(
                            AlertState(
                                kind = AlertKind.SYSTEM,
                                title = if (isDnd) "Não Perturbe ativado" else "Não Perturbe desativado",
                                iconRes = R.drawable.ic_system
                            ),
                            2400L
                        )
                    }
                    lastDnd = filter
                }
            }
        }
    }

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (!IslandPrefs.systemToggleAlertsEnabled) return
            if (lastWifiConnected == false) {
                IslandHub.showAlert(
                    AlertState(
                        kind = AlertKind.SYSTEM,
                        title = "Wi-Fi conectado",
                        iconRes = R.drawable.ic_system
                    ),
                    2200L
                )
            }
            lastWifiConnected = true
        }

        override fun onLost(network: Network) {
            if (!IslandPrefs.systemToggleAlertsEnabled) return
            if (lastWifiConnected == true) {
                IslandHub.showAlert(
                    AlertState(
                        kind = AlertKind.SYSTEM,
                        title = "Wi-Fi desconectado",
                        accentColor = Color.parseColor("#9E9E9E"),
                        iconRes = R.drawable.ic_system
                    ),
                    2200L
                )
            }
            lastWifiConnected = false
        }
    }

    fun start() {
        lastAirplane = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        }.getOrNull()
        lastDnd = runCatching { notificationManager?.currentInterruptionFilter }.getOrNull()
        lastWifiConnected = isWifiCurrentlyConnected()

        if (!registered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
                addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            }
            try {
                ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
                registered = true
            } catch (_: Exception) {
            }
        }

        if (!wifiCallbackRegistered) {
            try {
                val req = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build()
                connectivityManager?.registerNetworkCallback(req, wifiCallback)
                wifiCallbackRegistered = true
            } catch (_: Exception) {
            }
        }
    }

    fun stop() {
        if (registered) {
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
            registered = false
        }
        if (wifiCallbackRegistered) {
            try { connectivityManager?.unregisterNetworkCallback(wifiCallback) } catch (_: Exception) {}
            wifiCallbackRegistered = false
        }
    }

    fun checkNextAlarmOnUnlock() {
        if (!IslandPrefs.nextAlarmAlertEnabled) return
        val next = try { alarmManager?.nextAlarmClock } catch (_: Exception) { null } ?: return
        val trigger = next.triggerTime
        val now = System.currentTimeMillis()
        val diffMs = trigger - now
        if (diffMs <= 0L || diffMs > 24 * 60 * 60_000L) return

        // Evita ficar chato: só mostra se o alarme mudou ou passaram 3h desde o último aviso
        if (trigger == lastAlarmShownTriggerMs && now - lastAlarmShownAtMs < 3 * 60 * 60_000L) {
            return
        }
        lastAlarmShownTriggerMs = trigger
        lastAlarmShownAtMs = now

        val hm = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date(trigger))
        val hours = diffMs / 3_600_000L
        val mins = (diffMs % 3_600_000L) / 60_000L
        val remaining = if (hours > 0) "em ${hours}h ${mins}min" else "em ${mins}min"

        IslandHub.showAlert(
            AlertState(
                kind = AlertKind.ALARM,
                title = "Próximo alarme • $hm",
                subtitle = remaining,
                iconRes = R.drawable.ic_alarm
            ),
            3000L
        )
    }

    private fun isWifiCurrentlyConnected(): Boolean {
        return try {
            val cm = connectivityManager ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        } catch (_: Exception) {
            false
        }
    }
}
