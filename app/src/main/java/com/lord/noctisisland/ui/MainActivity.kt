package com.lord.noctisisland.ui

import android.Manifest
import androidx.appcompat.app.AlertDialog
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.lord.noctisisland.core.AppClassifier
import com.lord.noctisisland.core.BarStyle
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.IslandPrefs
import com.lord.noctisisland.core.QuickActionType
import com.lord.noctisisland.service.NoctisAccessibilityService
import com.lord.noctisisland.service.NoctisNotificationListener

class MainActivity : AppCompatActivity() {

    private val density by lazy { resources.displayMetrics.density }
    private fun dp(v: Int): Int = (v * density).toInt()
    private fun dpF(v: Float): Float = v * density

    private lateinit var contentContainer: LinearLayout
    private lateinit var tabRow: LinearLayout
    private var currentTab = 0

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(IslandPrefs.exportToJson().toByteArray(Charsets.UTF_8))
            }
            toast("Backup exportado.")
        } catch (_: Exception) {
            toast("Erro ao exportar backup.")
        }
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        try {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (IslandPrefs.importFromJson(raw)) {
                IslandHub.notifyPrefsChanged()
                renderTab(currentTab)
                toast("Backup importado.")
            } else {
                toast("Arquivo inválido.")
            }
        } catch (_: Exception) {
            toast("Erro ao importar backup.")
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        toast(if (granted) "Permissão concedida." else "Permissão não concedida.")
        renderTab(currentTab)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(16), dp(22), dp(16), dp(12))
        }

        // Cabeçalho minimalista
        val title = TextView(this).apply {
            text = "NOCTIS ISLAND"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTextColor(Color.WHITE)
            letterSpacing = 0.14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitle = TextView(this).apply {
            text = "V4 · AMOLED Offline · POCO X5 5G"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(Color.parseColor("#888888"))
        }
        root.addView(title)
        root.addView(subtitle)
        root.addView(spaceH(dp(16)))

        // Abas enxutas
        val tabsScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabsScroll.addView(tabRow)
        root.addView(tabsScroll)
        root.addView(spaceH(dp(14)))

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(24))
        }
        scroll.addView(contentContainer)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        renderTabs()
        renderTab(0)
    }

    override fun onResume() {
        super.onResume()
        renderTab(currentTab)
    }

    override fun onPause() {
        super.onPause()
        IslandHub.setCalibrationMode(false)
    }

    private fun renderTabs() {
        tabRow.removeAllViews()
        val names = listOf("Início", "Visual", "Mídia", "Recursos", "Apps")
        names.forEachIndexed { idx, name ->
            val active = idx == currentTab
            val chip = TextView(this).apply {
                text = name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(if (active) Color.BLACK else Color.parseColor("#BDBDBD"))
                typeface = Typeface.create(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = GradientDrawable().apply {
                    setColor(if (active) Color.WHITE else Color.parseColor("#141414"))
                    cornerRadius = dpF(20f)
                    setStroke(dp(1), if (active) Color.WHITE else Color.parseColor("#2A2A2A"))
                }
                setOnClickListener {
                    currentTab = idx
                    IslandHub.setCalibrationMode(idx == 1)
                    renderTabs()
                    renderTab(idx)
                }
            }
            tabRow.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(8)
            })
        }
    }

    private fun renderTab(tab: Int) {
        contentContainer.removeAllViews()
        when (tab) {
            0 -> buildHomeTab()
            1 -> buildVisualTab()
            2 -> buildMediaTab()
            3 -> buildResourcesTab()
            4 -> buildAppsAndBackupTab()
        }
    }

    // ---------- ABA INÍCIO ----------
    private fun buildHomeTab() {
        val accOk = isAccessibilityEnabled()
        val notifOk = isNotificationListenerEnabled()
        val batteryOk = isIgnoringBatteryOptimizations()
        val btOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else true

        addSectionTitle("Status do sistema")
        val card = makeCard()
        card.addView(makeStatusRow("Acessibilidade (Overlay)", accOk) {
            openIntentSafe(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        card.addView(makeDivider())
        card.addView(makeStatusRow("Acesso a Notificações", notifOk) {
            openIntentSafe(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        card.addView(makeDivider())
        card.addView(makeStatusRow("Bateria sem restrições", batteryOk) {
            openIntentSafe(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        })
        card.addView(makeDivider())
        card.addView(makeStatusRow("Bluetooth (nome e bateria)", btOk) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            }
        })
        contentContainer.addView(card)

        addSectionTitle("Atalhos HyperOS / POCO")
        val hCard = makeCard()
        hCard.addView(makeActionButton("Permitir configurações restritas (Info do app)") {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
            openIntentSafe(intent)
        })
        hCard.addView(spaceH(dp(8)))
        hCard.addView(makeActionButton("Abrir Início automático (Xiaomi/HyperOS)") {
            val miui = Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            }
            if (!openIntentSafe(miui, showError = false)) {
                openIntentSafe(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                })
            }
        })
        contentContainer.addView(hCard)

        addSectionTitle("Gestos ativos (sem sensores)")
        val gCard = makeCard()
        gCard.addView(makeHint("Toque simples: expandir/recolher (ou apagar lanterna).\nSegurar a pílula: ação rápida abaixo.\nDeslizar na pílula: trocar evento ou pular faixa.\nToque na bolha satélite: inverter foco."))
        gCard.addView(spaceH(dp(10)))
        gCard.addView(makePickerRow("Segurar a pílula", IslandPrefs.longPressAction.label) {
            val options = QuickActionType.values()
            AlertDialog.Builder(this)
                .setTitle("Ação ao segurar a pílula")
                .setItems(options.map { it.label }.toTypedArray()) { _, which ->
                    IslandPrefs.longPressAction = options[which]
                    renderTab(currentTab)
                }
                .show()
        })
        gCard.addView(makeDivider())
        gCard.addView(makeSwitchRow("Vibração háptica", IslandPrefs.hapticsEnabled) {
            IslandPrefs.hapticsEnabled = it
        })
        contentContainer.addView(gCard)

        addSectionTitle("Testar")
        val tCard = makeCard()
        tCard.addView(makeActionButton("Abrir painel da ilha agora") {
            IslandHub.setExpanded(true, com.lord.noctisisland.core.ExpandedPanel.QUICK_ACTIONS)
        })
        contentContainer.addView(tCard)
    }

    // ---------- ABA VISUAL & CALIBRAÇÃO ----------
    private fun buildVisualTab() {
        addSectionTitle("Calibração da câmera (ao vivo)")
        val cCard = makeCard()
        cCard.addView(makeHint("A ilha fica visível com borda branca enquanto esta aba estiver aberta para facilitar o encaixe no furo da câmera."))
        cCard.addView(spaceH(dp(10)))
        cCard.addView(makeSliderRow("Posição horizontal (X)", IslandPrefs.offsetX, -120, 120, "dp") {
            IslandPrefs.offsetX = it
            IslandHub.notifyPrefsChanged()
        })
        cCard.addView(makeSliderRow("Distância do topo (Y)", IslandPrefs.offsetY, 0, 80, "dp") {
            IslandPrefs.offsetY = it
            IslandHub.notifyPrefsChanged()
        })
        cCard.addView(makeSliderRow("Largura base", IslandPrefs.pillWidthDp, 96, 220, "dp") {
            IslandPrefs.pillWidthDp = it
            IslandHub.notifyPrefsChanged()
        })
        cCard.addView(makeSliderRow("Altura", IslandPrefs.pillHeightDp, 26, 48, "dp") {
            IslandPrefs.pillHeightDp = it
            IslandHub.notifyPrefsChanged()
        })
        cCard.addView(makeSliderRow("Arredondamento", IslandPrefs.cornerRadiusDp, 10, 32, "dp") {
            IslandPrefs.cornerRadiusDp = it
            IslandHub.notifyPrefsChanged()
        })
        cCard.addView(makeSliderRow("Tempo da notificação", IslandPrefs.notificationDurationSec, 2, 10, "s") {
            IslandPrefs.notificationDurationSec = it
        })
        cCard.addView(spaceH(dp(8)))
        cCard.addView(makeActionButton("Restaurar padrão POCO X5 5G") {
            IslandPrefs.offsetX = 0
            IslandPrefs.offsetY = 8
            IslandPrefs.pillWidthDp = 132
            IslandPrefs.pillHeightDp = 32
            IslandPrefs.cornerRadiusDp = 22
            IslandHub.notifyPrefsChanged()
            renderTab(currentTab)
        })
        contentContainer.addView(cCard)

        addSectionTitle("Comportamento")
        val bCard = makeCard()
        bCard.addView(makeSwitchRow("Bolha satélite (2 eventos)", IslandPrefs.satelliteEnabled) {
            IslandPrefs.satelliteEnabled = it
            IslandHub.notifyPrefsChanged()
        })
        bCard.addView(makeDivider())
        bCard.addView(makeSwitchRow("Ocultar em paisagem / tela cheia", IslandPrefs.hideInLandscape) {
            IslandPrefs.hideInLandscape = it
            IslandHub.notifyPrefsChanged()
        })
        bCard.addView(makeDivider())
        bCard.addView(makeSwitchRow("Indicador discreto de lanterna", IslandPrefs.showFlashlightIndicator) {
            IslandPrefs.showFlashlightIndicator = it
            IslandHub.notifyPrefsChanged()
        })
        contentContainer.addView(bCard)
    }

    // ---------- ABA MÍDIA & BARRINHA ----------
    private fun buildMediaTab() {
        addSectionTitle("Visualizador de áudio (120 Hz)")
        val mCard = makeCard()
        mCard.addView(makePickerRow("Estilo da animação", IslandPrefs.barStyle.label) {
            val styles = BarStyle.values()
            AlertDialog.Builder(this)
                .setTitle("Estilo do visualizador")
                .setItems(styles.map { it.label }.toTypedArray()) { _, which ->
                    IslandPrefs.barStyle = styles[which]
                    IslandHub.notifyPrefsChanged()
                    renderTab(currentTab)
                }
                .show()
        })
        mCard.addView(makeDivider())
        mCard.addView(makeSwitchRow("Cor da capa do álbum (desligado = branco)", IslandPrefs.useAlbumAccent) {
            IslandPrefs.useAlbumAccent = it
            IslandHub.notifyPrefsChanged()
        })
        mCard.addView(makeDivider())
        mCard.addView(makeSwitchRow("Reatividade real (Visualizer)", IslandPrefs.useRealVisualizer) { enabled ->
            IslandPrefs.useRealVisualizer = enabled
            if (enabled && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
            IslandHub.serviceBridge?.refreshMediaState()
        })
        mCard.addView(makeHint("Sem permissão de microfone ou quando o HyperOS devolve zeros, a barrinha usa automaticamente uma onda harmônica suave."))
        mCard.addView(makeDivider())
        mCard.addView(makeSwitchRow("Ignorar apps de vídeo (YouTube, Netflix)", IslandPrefs.hideInVideoApps) {
            IslandPrefs.hideInVideoApps = it
            IslandHub.notifyPrefsChanged()
        })
        contentContainer.addView(mCard)
    }

    // ---------- ABA RECURSOS ----------
    private fun buildResourcesTab() {
        addSectionTitle("Alertas úteis (sem poluir a barrinha)")
        val rCard = makeCard()
        rCard.addView(makeSwitchRow("Carregamento (Watts suavizados)", IslandPrefs.chargingAlertsEnabled) {
            IslandPrefs.chargingAlertsEnabled = it
        })
        rCard.addView(makeSliderRow("Alerta de temperatura", IslandPrefs.highTempAlertC, 36, 52, "°C") {
            IslandPrefs.highTempAlertC = it
        })
        rCard.addView(makeDivider())
        rCard.addView(makeSwitchRow("Progresso de downloads", IslandPrefs.downloadProgressEnabled) {
            IslandPrefs.downloadProgressEnabled = it
            IslandHub.notifyPrefsChanged()
        })
        rCard.addView(makeDivider())
        rCard.addView(makeSwitchRow("Bluetooth (nome e bateria)", IslandPrefs.bluetoothAlertsEnabled) {
            IslandPrefs.bluetoothAlertsEnabled = it
        })
        rCard.addView(makeDivider())
        rCard.addView(makeSwitchRow("Wi-Fi, Avião e Não Perturbe", IslandPrefs.systemToggleAlertsEnabled) {
            IslandPrefs.systemToggleAlertsEnabled = it
        })
        rCard.addView(makeDivider())
        rCard.addView(makeSwitchRow("Próximo alarme ao desbloquear", IslandPrefs.nextAlarmAlertEnabled) {
            IslandPrefs.nextAlarmAlertEnabled = it
        })
        rCard.addView(makeDivider())
        rCard.addView(makeSwitchRow("Salvar últimas 20 notificações (Inbox)", IslandPrefs.inboxEnabled) {
            IslandPrefs.inboxEnabled = it
        })
        contentContainer.addView(rCard)

        addSectionTitle("Modo Foco / Pomodoro")
        val pCard = makeCard()
        pCard.addView(makeSliderRow("Tempo de foco", IslandPrefs.pomodoroFocusMin, 5, 90, "min") {
            IslandPrefs.pomodoroFocusMin = it
        })
        pCard.addView(makeSliderRow("Tempo de pausa", IslandPrefs.pomodoroBreakMin, 1, 30, "min") {
            IslandPrefs.pomodoroBreakMin = it
        })
        pCard.addView(makeDivider())
        pCard.addView(makeSwitchRow("Ativar Não Perturbe no foco", IslandPrefs.pomodoroDndEnabled) { enabled ->
            IslandPrefs.pomodoroDndEnabled = enabled
            if (enabled) {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                if (nm != null && !nm.isNotificationPolicyAccessGranted) {
                    openIntentSafe(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                }
            }
        })
        pCard.addView(spaceH(dp(8)))
        pCard.addView(makeActionButton("Iniciar / Pausar Foco agora") {
            IslandHub.serviceBridge?.startOrTogglePomodoro()
        })
        contentContainer.addView(pCard)
    }

    // ---------- ABA APPS & BACKUP ----------
    private fun buildAppsAndBackupTab() {
        addSectionTitle("Atalhos e regras por app")
        val aCard = makeCard()
        aCard.addView(makePickerRow("Atalhos no painel rápido", "${IslandPrefs.shortcutPackages.size}/4 apps") {
            showAppMultiSelectDialog("Escolha até 4 atalhos", IslandPrefs.shortcutPackages.toSet(), maxSelect = 4) { sel ->
                IslandPrefs.shortcutPackages = sel.toList().take(4)
                IslandHub.notifyPrefsChanged()
                renderTab(currentTab)
            }
        })
        aCard.addView(makeDivider())
        aCard.addView(makePickerRow("Ocultar ilha nestes apps", "${IslandPrefs.hiddenPackages.size} apps") {
            showAppMultiSelectDialog("Ocultar ilha em:", IslandPrefs.hiddenPackages) { sel ->
                IslandPrefs.hiddenPackages = sel
                IslandHub.notifyPrefsChanged()
                renderTab(currentTab)
            }
        })
        aCard.addView(makeDivider())
        aCard.addView(makePickerRow("Tratar como app de vídeo", "${IslandPrefs.videoOverridePackages.size} extras") {
            showAppMultiSelectDialog("Ignorar mídia de vídeo:", IslandPrefs.videoOverridePackages) { sel ->
                IslandPrefs.videoOverridePackages = sel
                IslandHub.serviceBridge?.refreshMediaState()
                renderTab(currentTab)
            }
        })
        aCard.addView(makeDivider())
        aCard.addView(makePickerRow("Sempre tratar como música", "${IslandPrefs.musicOverridePackages.size} extras") {
            showAppMultiSelectDialog("Exibir capa e barrinhas:", IslandPrefs.musicOverridePackages) { sel ->
                IslandPrefs.musicOverridePackages = sel
                IslandHub.serviceBridge?.refreshMediaState()
                renderTab(currentTab)
            }
        })
        contentContainer.addView(aCard)

        addSectionTitle("Backup JSON (offline)")
        val bCard = makeCard()
        bCard.addView(makeActionButton("Exportar configurações (.json)") {
            exportLauncher.launch("noctis-island-v4-backup.json")
        })
        bCard.addView(spaceH(dp(8)))
        bCard.addView(makeActionButton("Importar configurações (.json)") {
            importLauncher.launch(arrayOf("application/json", "*/*"))
        })
        contentContainer.addView(bCard)

        addSectionTitle("Histórico")
        val iCard = makeCard()
        iCard.addView(makeActionButton("Limpar histórico de notificações (${IslandHub.currentSnapshot().history.size})") {
            IslandHub.clearHistory()
            toast("Histórico limpo.")
            renderTab(currentTab)
        })
        contentContainer.addView(iCard)
    }

    private fun showAppMultiSelectDialog(
        title: String,
        initial: Set<String>,
        maxSelect: Int = Int.MAX_VALUE,
        onSave: (Set<String>) -> Unit
    ) {
        val apps = AppClassifier.loadLaunchableApps(this, includeIcons = false)
        if (apps.isEmpty()) {
            toast("Nenhum app listado.")
            return
        }
        val names = apps.map { it.label }.toTypedArray()
        val checked = BooleanArray(apps.size) { initial.contains(apps[it].packageName) }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMultiChoiceItems(names, checked) { dialog, which, isChecked ->
                if (isChecked && checked.count { it } > maxSelect) {
                    checked[which] = false
                    (dialog as? AlertDialog)?.listView?.setItemChecked(which, false)
                    toast("Máximo de $maxSelect apps.")
                }
            }
            .setPositiveButton("Salvar") { _, _ ->
                val result = LinkedHashSet<String>()
                apps.forEachIndexed { i, item -> if (checked[i]) result.add(item.packageName) }
                onSave(result)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- HELPERS ----------
    private fun isAccessibilityEnabled(): Boolean {
        if (IslandHub.isAccessibilityConnected) return true
        val expectedFull = "${packageName}/${NoctisAccessibilityService::class.java.name}"
        val shortName = NoctisAccessibilityService::class.java.name.removePrefix(packageName)
        val expectedShort = "${packageName}/${shortName}"
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return enabled.contains(expectedFull) || enabled.contains(expectedShort)
    }

    private fun isNotificationListenerEnabled(): Boolean {
        if (IslandHub.isNotificationListenerConnected) return true
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        return flat.contains(NoctisNotificationListener::class.java.name)
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun openIntentSafe(intent: Intent, showError: Boolean = true): Boolean {
        return try {
            startActivity(intent)
            true
        } catch (_: Exception) {
            if (showError) toast("Tela não encontrada neste sistema.")
            false
        }
    }

    private fun addSectionTitle(label: String) {
        val tv = TextView(this).apply {
            text = label.uppercase()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.parseColor("#8E8E8E"))
            letterSpacing = 0.09f
            setPadding(dp(4), dp(12), dp(4), dp(6))
        }
        contentContainer.addView(tv)
    }

    private fun makeCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0E0E0E"))
                cornerRadius = dpF(18f)
                setStroke(dp(1), Color.parseColor("#222222"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun makeStatusRow(label: String, ok: Boolean, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            setOnClickListener { onClick() }
            addView(TextView(context).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(Color.WHITE)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context).apply {
                text = if (ok) "ATIVO" else "ATIVAR"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(if (ok) Color.BLACK else Color.WHITE)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    setColor(if (ok) Color.WHITE else Color.parseColor("#1E1E1E"))
                    cornerRadius = dpF(12f)
                    setStroke(dp(1), if (ok) Color.WHITE else Color.parseColor("#444444"))
                }
            })
        }
    }

    private fun makeSwitchRow(label: String, initial: Boolean, onChanged: (Boolean) -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            addView(TextView(context).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(Color.WHITE)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(Switch(context).apply {
                isChecked = initial
                setOnCheckedChangeListener { _, isChecked -> onChanged(isChecked) }
            })
        }
    }

    private fun makePickerRow(label: String, value: String, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(9), 0, dp(9))
            setOnClickListener { onClick() }
            addView(TextView(context).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(Color.WHITE)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context).apply {
                text = "$value ›"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(Color.parseColor("#9E9E9E"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }
    }

    private fun makeSliderRow(
        label: String,
        initial: Int,
        min: Int,
        max: Int,
        unit: String,
        onChanged: (Int) -> Unit
    ): LinearLayout {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val valTv = TextView(this).apply {
            text = "$initial $unit"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.parseColor("#CCCCCC"))
            typeface = Typeface.MONOSPACE
        }
        top.addView(TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(valTv)
        col.addView(top)

        val seek = SeekBar(this).apply {
            this.max = (max - min).coerceAtLeast(1)
            progress = (initial - min).coerceIn(0, this.max)
            progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#2A2A2A"))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = min + p
                    valTv.text = "$v $unit"
                    if (fromUser) onChanged(v)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        col.addView(seek)
        return col
    }

    private fun makeActionButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#181818"))
                cornerRadius = dpF(12f)
                setStroke(dp(1), Color.parseColor("#2E2E2E"))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeHint(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(Color.parseColor("#888888"))
            setPadding(0, dp(4), 0, dp(2))
        }
    }

    private fun makeDivider() = View(this).apply {
        setBackgroundColor(Color.parseColor("#1C1C1C"))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun spaceH(px: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, px)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
