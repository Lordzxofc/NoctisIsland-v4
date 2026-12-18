package com.lord.noctisisland.features

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import androidx.core.content.ContextCompat
import com.lord.noctisisland.R
import com.lord.noctisisland.core.AlertKind
import com.lord.noctisisland.core.AlertState
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.IslandPrefs

class BluetoothMonitor(private val context: Context) {
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (!IslandPrefs.bluetoothAlertsEnabled) return
            val action = intent?.action ?: return
            val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }

            val name = readSafeDeviceName(device)
            val batteryPct = readSafeBatteryLevel(device)

            when (action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val sub = if (batteryPct in 0..100) {
                        "Conectado • Bateria $batteryPct%"
                    } else {
                        "Conectado"
                    }
                    IslandHub.showAlert(
                        AlertState(
                            kind = AlertKind.BLUETOOTH,
                            title = name,
                            subtitle = sub,
                            accentColor = Color.WHITE,
                            iconRes = R.drawable.ic_bt
                        ),
                        3800L
                    )
                }

                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    IslandHub.showAlert(
                        AlertState(
                            kind = AlertKind.BLUETOOTH,
                            title = name,
                            subtitle = "Desconectado",
                            accentColor = Color.parseColor("#9E9E9E"),
                            iconRes = R.drawable.ic_bt
                        ),
                        2600L
                    )
                }
            }
        }
    }

    fun start() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        try {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            registered = true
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

    private fun hasBtPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun readSafeDeviceName(device: BluetoothDevice?): String {
        if (device == null || !hasBtPermission()) return "Bluetooth"
        return try {
            device.name?.takeIf { it.isNotBlank() } ?: "Bluetooth"
        } catch (_: SecurityException) {
            "Bluetooth"
        }
    }

    private fun readSafeBatteryLevel(device: BluetoothDevice?): Int {
        if (device == null || !hasBtPermission()) return -1
        return try {
            val method = device.javaClass.getMethod("getBatteryLevel")
            (method.invoke(device) as? Int) ?: -1
        } catch (_: Exception) {
            -1
        }
    }
}
