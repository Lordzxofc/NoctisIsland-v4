package com.lord.noctisisland.features

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import com.lord.noctisisland.R
import com.lord.noctisisland.core.AlertKind
import com.lord.noctisisland.core.AlertState
import com.lord.noctisisland.core.BatteryInfo
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.IslandPrefs
import kotlin.math.abs

class BatteryMonitor(private val context: Context) {
    private val batteryManager =
        context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    private val wattSamples = ArrayDeque<Float>(6)
    private var lastCharging: Boolean? = null
    private var lastFullAlertLevel = -1
    private var lastHighTempAlertMs = 0L
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                handleBatteryIntent(intent)
            }
        }
    }

    fun start() {
        if (registered) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        try {
            val sticky = ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            registered = true
            if (sticky != null) {
                handleBatteryIntent(sticky)
            }
        } catch (_: Exception) {
        }
    }

    fun stop() {
        if (!registered) return
        try {
            context.unregisterReceiver(receiver)
        } catch (_: Exception) {
        }
        registered = false
    }

    private fun handleBatteryIntent(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = ((level * 100f) / scale).toInt().coerceIn(0, 100)

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val pluggedLabel = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "Tomada"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Sem fio"
            else -> ""
        }

        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0).coerceAtLeast(0)
        val tempC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f

        val smoothedWatts = if (isCharging) computeSmoothedWatts(voltageMv) else {
            wattSamples.clear()
            0f
        }

        IslandHub.updateBattery(
            BatteryInfo(
                level = pct,
                isCharging = isCharging,
                watts = smoothedWatts,
                tempC = tempC,
                pluggedType = pluggedLabel
            )
        )

        val prevCharging = lastCharging
        lastCharging = isCharging

        if (IslandPrefs.chargingAlertsEnabled && prevCharging != null) {
            if (!prevCharging && isCharging) {
                val wattsTxt = if (smoothedWatts >= 1.0f) {
                    " • ${String.format("%.1f", smoothedWatts)} W"
                } else ""
                val src = if (pluggedLabel.isNotBlank()) " ($pluggedLabel)" else ""
                IslandHub.showAlert(
                    AlertState(
                        kind = AlertKind.CHARGE,
                        title = "Carregando $pct%$wattsTxt",
                        subtitle = "Conectado$src",
                        accentColor = Color.WHITE,
                        iconRes = R.drawable.ic_charge
                    ),
                    3600L
                )
            } else if (prevCharging && !isCharging) {
                lastFullAlertLevel = -1
                IslandHub.showAlert(
                    AlertState(
                        kind = AlertKind.DISCHARGE,
                        title = "Desconectado • $pct%",
                        accentColor = Color.parseColor("#BDBDBD"),
                        iconRes = R.drawable.ic_charge
                    ),
                    2600L
                )
            }

            if (isCharging && pct >= 100 && lastFullAlertLevel != 100) {
                lastFullAlertLevel = 100
                IslandHub.showAlert(
                    AlertState(
                        kind = AlertKind.BATTERY_FULL,
                        title = "Bateria cheia • 100%",
                        subtitle = "Pode remover o carregador",
                        accentColor = Color.WHITE,
                        iconRes = R.drawable.ic_charge
                    ),
                    4200L
                )
            }

            val now = System.currentTimeMillis()
            if (tempC >= IslandPrefs.highTempAlertC && now - lastHighTempAlertMs > 15 * 60_000L) {
                lastHighTempAlertMs = now
                IslandHub.showAlert(
                    AlertState(
                        kind = AlertKind.TEMP_HIGH,
                        title = "Temperatura alta • ${String.format("%.1f", tempC)}°C",
                        subtitle = "Evite usar pesado carregando",
                        accentColor = Color.parseColor("#FFB74D"),
                        iconRes = R.drawable.ic_charge
                    ),
                    4000L
                )
            }
        }
    }

    private fun computeSmoothedWatts(voltageMv: Int): Float {
        val rawCurrent = try {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
        } catch (_: Exception) {
            0
        }
        val absCurrent = abs(rawCurrent)
        if (absCurrent == 0 || voltageMv <= 0) {
            return if (wattSamples.isEmpty()) 0f else wattSamples.average().toFloat()
        }
        // Em aparelhos Xiaomi/POCO o valor pode vir em µA ou mA dependendo da ROM
        val currentMa = if (absCurrent > 20_000) absCurrent / 1000f else absCurrent.toFloat()
        val watts = (currentMa * voltageMv) / 1_000_000f
        if (watts in 0.2f..150f) {
            if (wattSamples.size >= 6) wattSamples.removeFirst()
            wattSamples.addLast(watts)
        }
        return if (wattSamples.isEmpty()) 0f else wattSamples.average().toFloat()
    }
}
