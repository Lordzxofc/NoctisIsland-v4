package com.lord.noctisisland.core

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

object IslandPrefs {
    private const val PREFS_NAME = "noctis_v4_prefs"
    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // Visual & Calibração (ajustado para furo central do POCO X5 5G)
    var offsetX: Int
        get() = prefs.getInt("offset_x", 0)
        set(v) = prefs.edit().putInt("offset_x", v.coerceIn(-120, 120)).apply()

    var offsetY: Int
        get() = prefs.getInt("offset_y", 8)
        set(v) = prefs.edit().putInt("offset_y", v.coerceIn(0, 120)).apply()

    var pillWidthDp: Int
        get() = prefs.getInt("pill_width_dp", 132)
        set(v) = prefs.edit().putInt("pill_width_dp", v.coerceIn(96, 220)).apply()

    var pillHeightDp: Int
        get() = prefs.getInt("pill_height_dp", 32)
        set(v) = prefs.edit().putInt("pill_height_dp", v.coerceIn(26, 48)).apply()

    var cornerRadiusDp: Int
        get() = prefs.getInt("corner_radius_dp", 22)
        set(v) = prefs.edit().putInt("corner_radius_dp", v.coerceIn(10, 32)).apply()

    var notificationDurationSec: Int
        get() = prefs.getInt("notif_duration_sec", 4)
        set(v) = prefs.edit().putInt("notif_duration_sec", v.coerceIn(2, 10)).apply()

    // Mídia e Barrinha
    var barStyle: BarStyle
        get() = runCatching {
            BarStyle.valueOf(prefs.getString("bar_style", BarStyle.BARS.name) ?: BarStyle.BARS.name)
        }.getOrDefault(BarStyle.BARS)
        set(v) = prefs.edit().putString("bar_style", v.name).apply()

    var useAlbumAccent: Boolean
        get() = prefs.getBoolean("use_album_accent", false)
        set(v) = prefs.edit().putBoolean("use_album_accent", v).apply()

    var useRealVisualizer: Boolean
        get() = prefs.getBoolean("use_real_visualizer", false)
        set(v) = prefs.edit().putBoolean("use_real_visualizer", v).apply()

    var hideInVideoApps: Boolean
        get() = prefs.getBoolean("hide_in_video_apps", true)
        set(v) = prefs.edit().putBoolean("hide_in_video_apps", v).apply()

    var hideInLandscape: Boolean
        get() = prefs.getBoolean("hide_in_landscape", true)
        set(v) = prefs.edit().putBoolean("hide_in_landscape", v).apply()

    var satelliteEnabled: Boolean
        get() = prefs.getBoolean("satellite_enabled", true)
        set(v) = prefs.edit().putBoolean("satellite_enabled", v).apply()

    var showFlashlightIndicator: Boolean
        get() = prefs.getBoolean("show_flashlight_indicator", true)
        set(v) = prefs.edit().putBoolean("show_flashlight_indicator", v).apply()

    var hapticsEnabled: Boolean
        get() = prefs.getBoolean("haptics_enabled", true)
        set(v) = prefs.edit().putBoolean("haptics_enabled", v).apply()

    var longPressAction: QuickActionType
        get() = runCatching {
            QuickActionType.valueOf(
                prefs.getString("long_press_action", QuickActionType.FLASHLIGHT.name)
                    ?: QuickActionType.FLASHLIGHT.name
            )
        }.getOrDefault(QuickActionType.FLASHLIGHT)
        set(v) = prefs.edit().putString("long_press_action", v.name).apply()

    // Recursos extras (todos leves e offline)
    var chargingAlertsEnabled: Boolean
        get() = prefs.getBoolean("charging_alerts_enabled", true)
        set(v) = prefs.edit().putBoolean("charging_alerts_enabled", v).apply()

    var highTempAlertC: Int
        get() = prefs.getInt("high_temp_alert_c", 42)
        set(v) = prefs.edit().putInt("high_temp_alert_c", v.coerceIn(36, 52)).apply()

    var downloadProgressEnabled: Boolean
        get() = prefs.getBoolean("download_progress_enabled", true)
        set(v) = prefs.edit().putBoolean("download_progress_enabled", v).apply()

    var bluetoothAlertsEnabled: Boolean
        get() = prefs.getBoolean("bluetooth_alerts_enabled", true)
        set(v) = prefs.edit().putBoolean("bluetooth_alerts_enabled", v).apply()

    var systemToggleAlertsEnabled: Boolean
        get() = prefs.getBoolean("system_toggle_alerts_enabled", true)
        set(v) = prefs.edit().putBoolean("system_toggle_alerts_enabled", v).apply()

    var nextAlarmAlertEnabled: Boolean
        get() = prefs.getBoolean("next_alarm_alert_enabled", true)
        set(v) = prefs.edit().putBoolean("next_alarm_alert_enabled", v).apply()

    var pomodoroDndEnabled: Boolean
        get() = prefs.getBoolean("pomodoro_dnd_enabled", false)
        set(v) = prefs.edit().putBoolean("pomodoro_dnd_enabled", v).apply()

    var pomodoroFocusMin: Int
        get() = prefs.getInt("pomodoro_focus_min", 25)
        set(v) = prefs.edit().putInt("pomodoro_focus_min", v.coerceIn(5, 90)).apply()

    var pomodoroBreakMin: Int
        get() = prefs.getInt("pomodoro_break_min", 5)
        set(v) = prefs.edit().putInt("pomodoro_break_min", v.coerceIn(1, 30)).apply()

    var inboxEnabled: Boolean
        get() = prefs.getBoolean("inbox_enabled", true)
        set(v) = prefs.edit().putBoolean("inbox_enabled", v).apply()

    // Regras por app e atalhos rápidos (até 4 apps)
    var hiddenPackages: Set<String>
        get() = prefs.getStringSet("hidden_packages", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("hidden_packages", v.toSet()).apply()

    var videoOverridePackages: Set<String>
        get() = prefs.getStringSet("video_override_packages", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("video_override_packages", v.toSet()).apply()

    var musicOverridePackages: Set<String>
        get() = prefs.getStringSet("music_override_packages", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("music_override_packages", v.toSet()).apply()

    var shortcutPackages: List<String>
        get() {
            val raw = prefs.getString("shortcut_packages_json", "[]") ?: "[]"
            return try {
                val arr = JSONArray(raw)
                List(arr.length().coerceAtMost(4)) { arr.optString(it) }.filter { it.isNotBlank() }
            } catch (_: Exception) {
                emptyList()
            }
        }
        set(v) {
            val arr = JSONArray()
            v.distinct().take(4).forEach { arr.put(it) }
            prefs.edit().putString("shortcut_packages_json", arr.toString()).apply()
        }

    // Histórico local de notificações (máx 20)
    fun loadNotificationHistory(): List<NotificationHistoryItem> {
        val raw = prefs.getString("notif_history_json", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            val result = ArrayList<NotificationHistoryItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                result.add(
                    NotificationHistoryItem(
                        packageName = o.optString("pkg"),
                        appLabel = o.optString("app"),
                        title = o.optString("title"),
                        text = o.optString("text"),
                        timestampMs = o.optLong("ts")
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveNotificationHistory(items: List<NotificationHistoryItem>) {
        val arr = JSONArray()
        items.take(20).forEach { item ->
            arr.put(JSONObject().apply {
                put("pkg", item.packageName)
                put("app", item.appLabel)
                put("title", item.title)
                put("text", item.text)
                put("ts", item.timestampMs)
            })
        }
        prefs.edit().putString("notif_history_json", arr.toString()).apply()
    }

    fun exportToJson(): String {
        val root = JSONObject()
        root.put("version", 4)
        root.put("offset_x", offsetX)
        root.put("offset_y", offsetY)
        root.put("pill_width_dp", pillWidthDp)
        root.put("pill_height_dp", pillHeightDp)
        root.put("corner_radius_dp", cornerRadiusDp)
        root.put("notif_duration_sec", notificationDurationSec)
        root.put("bar_style", barStyle.name)
        root.put("use_album_accent", useAlbumAccent)
        root.put("use_real_visualizer", useRealVisualizer)
        root.put("hide_in_video_apps", hideInVideoApps)
        root.put("hide_in_landscape", hideInLandscape)
        root.put("satellite_enabled", satelliteEnabled)
        root.put("show_flashlight_indicator", showFlashlightIndicator)
        root.put("haptics_enabled", hapticsEnabled)
        root.put("long_press_action", longPressAction.name)
        root.put("charging_alerts_enabled", chargingAlertsEnabled)
        root.put("high_temp_alert_c", highTempAlertC)
        root.put("download_progress_enabled", downloadProgressEnabled)
        root.put("bluetooth_alerts_enabled", bluetoothAlertsEnabled)
        root.put("system_toggle_alerts_enabled", systemToggleAlertsEnabled)
        root.put("next_alarm_alert_enabled", nextAlarmAlertEnabled)
        root.put("pomodoro_dnd_enabled", pomodoroDndEnabled)
        root.put("pomodoro_focus_min", pomodoroFocusMin)
        root.put("pomodoro_break_min", pomodoroBreakMin)
        root.put("inbox_enabled", inboxEnabled)
        root.put("hidden_packages", JSONArray(hiddenPackages.toList()))
        root.put("video_override_packages", JSONArray(videoOverridePackages.toList()))
        root.put("music_override_packages", JSONArray(musicOverridePackages.toList()))
        root.put("shortcut_packages", JSONArray(shortcutPackages))
        return root.toString(2)
    }

    fun importFromJson(json: String): Boolean {
        return try {
            val o = JSONObject(json)
            if (o.has("offset_x")) offsetX = o.optInt("offset_x", offsetX)
            if (o.has("offset_y")) offsetY = o.optInt("offset_y", offsetY)
            if (o.has("pill_width_dp")) pillWidthDp = o.optInt("pill_width_dp", pillWidthDp)
            if (o.has("pill_height_dp")) pillHeightDp = o.optInt("pill_height_dp", pillHeightDp)
            if (o.has("corner_radius_dp")) cornerRadiusDp = o.optInt("corner_radius_dp", cornerRadiusDp)
            if (o.has("notif_duration_sec")) notificationDurationSec = o.optInt("notif_duration_sec", notificationDurationSec)
            if (o.has("bar_style")) {
                runCatching { BarStyle.valueOf(o.getString("bar_style")) }.getOrNull()?.let { barStyle = it }
            }
            if (o.has("use_album_accent")) useAlbumAccent = o.optBoolean("use_album_accent", useAlbumAccent)
            if (o.has("use_real_visualizer")) useRealVisualizer = o.optBoolean("use_real_visualizer", useRealVisualizer)
            if (o.has("hide_in_video_apps")) hideInVideoApps = o.optBoolean("hide_in_video_apps", hideInVideoApps)
            if (o.has("hide_in_landscape")) hideInLandscape = o.optBoolean("hide_in_landscape", hideInLandscape)
            if (o.has("satellite_enabled")) satelliteEnabled = o.optBoolean("satellite_enabled", satelliteEnabled)
            if (o.has("show_flashlight_indicator")) showFlashlightIndicator = o.optBoolean("show_flashlight_indicator", showFlashlightIndicator)
            if (o.has("haptics_enabled")) hapticsEnabled = o.optBoolean("haptics_enabled", hapticsEnabled)
            if (o.has("long_press_action")) {
                runCatching { QuickActionType.valueOf(o.getString("long_press_action")) }.getOrNull()?.let {
                    longPressAction = it
                }
            }
            if (o.has("charging_alerts_enabled")) chargingAlertsEnabled = o.optBoolean("charging_alerts_enabled", chargingAlertsEnabled)
            if (o.has("high_temp_alert_c")) highTempAlertC = o.optInt("high_temp_alert_c", highTempAlertC)
            if (o.has("download_progress_enabled")) downloadProgressEnabled = o.optBoolean("download_progress_enabled", downloadProgressEnabled)
            if (o.has("bluetooth_alerts_enabled")) bluetoothAlertsEnabled = o.optBoolean("bluetooth_alerts_enabled", bluetoothAlertsEnabled)
            if (o.has("system_toggle_alerts_enabled")) systemToggleAlertsEnabled = o.optBoolean("system_toggle_alerts_enabled", systemToggleAlertsEnabled)
            if (o.has("next_alarm_alert_enabled")) nextAlarmAlertEnabled = o.optBoolean("next_alarm_alert_enabled", nextAlarmAlertEnabled)
            if (o.has("pomodoro_dnd_enabled")) pomodoroDndEnabled = o.optBoolean("pomodoro_dnd_enabled", pomodoroDndEnabled)
            if (o.has("pomodoro_focus_min")) pomodoroFocusMin = o.optInt("pomodoro_focus_min", pomodoroFocusMin)
            if (o.has("pomodoro_break_min")) pomodoroBreakMin = o.optInt("pomodoro_break_min", pomodoroBreakMin)
            if (o.has("inbox_enabled")) inboxEnabled = o.optBoolean("inbox_enabled", inboxEnabled)
            if (o.has("hidden_packages")) hiddenPackages = readStringSet(o.optJSONArray("hidden_packages"))
            if (o.has("video_override_packages")) videoOverridePackages = readStringSet(o.optJSONArray("video_override_packages"))
            if (o.has("music_override_packages")) musicOverridePackages = readStringSet(o.optJSONArray("music_override_packages"))
            if (o.has("shortcut_packages")) shortcutPackages = readStringSet(o.optJSONArray("shortcut_packages")).toList()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun readStringSet(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        val set = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            if (s.isNotBlank()) set.add(s)
        }
        return set
    }
}
