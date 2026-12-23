package io.github.cherycontrol

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.cherycontrol.jetourble.BleDiscovery
import io.github.cherycontrol.jetourble.JetourKeyService
import io.github.cherycontrol.jetourble.KeyManager
import io.github.cherycontrol.jetourble.SecurePrefs
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 「蓝牙数字钥匙」页：BLE 连接/认证会话、RSSI 分档与 PEPS 位置包状态、手动解锁/上锁、
 * 可选云控兜底、走近自动解锁/远离自动上锁、后台常驻服务、实时协议日志、
 * 本机钥匙材料导入与高级设置（所有信息均由用户自行填写/导入，不内置任何账号或车辆数据）。
 */
class KeyActivity : Activity() {
    private val ui by lazy { UiKit(this) }
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var tvState: TextView
    private lateinit var tvRssi: TextView
    private lateinit var tvPeps: TextView
    private lateinit var tvMaterial: TextView
    private lateinit var tvCommand: TextView
    private lateinit var tvCloud: TextView
    private lateinit var tvLog: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var btnConnect: TextView
    private lateinit var btnService: TextView
    private var logCount = -1
    private var bleScanCancel: (() -> Unit)? = null

    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 300)
        }
    }

    private val observer = object : KeyManager.Observer {
        override fun onKeyChanged() { refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        KeyManager.init(applicationContext)
        intent.getStringExtra("vin")?.trim()?.uppercase()?.takeIf { it.length == 17 }?.let { KeyManager.config().vin = it }
        window.statusBarColor = ui.bg
        window.navigationBarColor = ui.bg
        buildUi()
        KeyManager.addObserver(observer)
        requestNeededPermissions()
        if (KeyManager.config().autoConnect && !KeyManager.serviceRunning && KeyManager.state == "IDLE" && KeyManager.hasMaterial()) {
            // 进入页面即尝试连接一次（不强制常驻）
            handler.postDelayed({ if (KeyManager.state == "IDLE") KeyManager.startLink() }, 600)
        }
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onDestroy() {
        KeyManager.removeObserver(observer)
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ======================= 权限 =======================

    private fun requestNeededPermissions() {
        val need = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.BLUETOOTH_SCAN)
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        // 身体活动权限（Android 10+）：仅用于低功耗待机时判断「在走动 / 静止」来调整蓝牙扫描间隔；
        // 拒绝也不影响钥匙功能（自动回退低频加速度计或默认间隔）
        if (Build.VERSION.SDK_INT >= 29 && checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        if (need.isNotEmpty()) {
            try { requestPermissions(need.toTypedArray(), 10) } catch (_: Throwable) {}
        }
    }

    private fun hasBlePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= 31) {
            checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    // ======================= UI =======================

    private fun buildUi() {
        val scroll = ScrollView(this).apply { setBackgroundColor(ui.bg); isFillViewport = true }
        val content = ui.column().apply { setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(28)) }

        // 顶部栏
        val top = ui.row()
        top.addView(backButton { finish() })
        ui.gap(top, 10)
        ui.weighted(top, ui.text("蓝牙数字钥匙", 22f, ui.white, true))
        top.addView(ui.iconButton(R.drawable.ic_settings, "钥匙与服务器设置") { openSettings() })
        content.addView(top)
        ui.space(content, 6)
        ui.label(content, "BLE 解锁/上锁 · PEPS 位置包 · 无感解锁上锁 · 可选云控兜底", 12f, ui.secondary)
        ui.space(content, 14)

        // 状态
        val status = ui.panel(16)
        tvState = ui.text("未连接", 18f, ui.white, true)
        status.addView(tvState)
        ui.space(status, 8)
        tvRssi = ui.text("RSSI —", 13f, ui.secondary)
        status.addView(tvRssi)
        ui.space(status, 4)
        tvPeps = ui.text("PEPS —", 13f, ui.secondary)
        status.addView(tvPeps)
        ui.space(status, 4)
        tvMaterial = ui.text("钥匙材料：未获取", 12f, ui.secondary)
        status.addView(tvMaterial)
        ui.space(status, 4)
        tvCommand = ui.text("最近命令：—", 12f, ui.secondary)
        status.addView(tvCommand)
        content.addView(status)
        ui.space(content, 14)

        // 新手两步：① 用已登录账号从云端领取本车钥匙；② 扫描并选择车机蓝牙（自动填入名称/MAC）
        val guide = ui.panel(0)
        guide.addView(ui.listRow(
            if (KeyManager.hasMaterial()) "从云端重新领取本车钥匙" else "① 一键领取本车钥匙（推荐）",
            if (KeyManager.hasMaterial()) "已领取；换手机/重装或材料失效时可再次领取（仅本人账号名下车辆）"
            else "用当前登录的本人捷途账号从云端领取本车离线钥匙，仅加密保存在本机",
            R.drawable.ic_lock
        ) { confirmCloudPull() })
        ui.line(guide, 64)
        val cfgNow = KeyManager.config()
        val bleReady = cfgNow.bleName.isNotBlank() || cfgNow.bleMac.isNotBlank()
        guide.addView(ui.listRow(
            if (bleReady) "重新扫描车机蓝牙" else "② 扫描车机蓝牙（免手填）",
            if (bleReady) "当前：${cfgNow.bleName.ifBlank { "—" }} · ${cfgNow.bleMac.ifBlank { "未设置 MAC" }}"
            else "把手机靠近车辆扫描约 8 秒，选择信号最强的车机即可自动填入蓝牙名/MAC",
            R.drawable.ic_car
        ) { scanCarBleDialog() })
        content.addView(guide)
        ui.space(content, 14)

        // 连接 / 服务
        val row1 = ui.row()
        btnConnect = ui.action("连接车辆", primary = true) {
            if (KeyManager.state in setOf("IDLE", "DISCONNECTED", "ERROR", "NO_MATERIAL")) {
                if (!hasBlePermission()) { requestNeededPermissions(); toast("请先授予蓝牙/附近设备权限"); return@action }
                KeyManager.startLink()
            } else {
                KeyManager.disconnect()
            }
        }
        ui.weighted(row1, btnConnect)
        ui.gap(row1, 10)
        btnService = ui.action("后台常驻") {
            if (!KeyManager.config().let { it.serverUrl.isNotEmpty() }) { /* 仍可启动 */ }
            if (KeyManager.serviceRunning) {
                JetourKeyService.stop(this); toast("已停止后台常驻")
            } else {
                if (!hasBlePermission()) { requestNeededPermissions(); toast("请先授予蓝牙权限"); return@action }
                try { JetourKeyService.start(this) } catch (e: Exception) { toast("启动失败：${e.message}") }
            }
        }
        ui.weighted(row1, btnService)
        content.addView(row1)
        ui.space(content, 8)

        // 低功耗策略说明 + 系统电池/后台设置入口
        content.addView(ui.listRow(
            "系统电池与后台权限",
            "设为「无限制/允许后台活动」并允许自启动；断开后低功耗待机、走近自动重连",
            R.drawable.ic_settings
        ) {
            try {
                startActivity(android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:$packageName")
                ))
            } catch (_: Throwable) { toast("请手动到「设置→应用→钥途」设置电池与自启动") }
        })
        ui.space(content, 10)

        // 手动解锁 / 上锁
        val row2 = ui.row()
        ui.weighted(row2, ui.action("解锁", primary = true) {
            if (!hasBlePermission()) { requestNeededPermissions(); return@action }
            KeyManager.commandUnlock { ok, msg -> toast(if (ok) "解锁成功" else "解锁失败：$msg") }
        })
        ui.gap(row2, 10)
        ui.weighted(row2, ui.action("上锁") {
            if (!hasBlePermission()) { requestNeededPermissions(); return@action }
            KeyManager.commandLock { ok, msg -> toast(if (ok) "上锁成功" else "上锁失败：$msg") }
        })
        content.addView(row2)
        ui.space(content, 10)

        // 云控兜底
        val row3 = ui.row()
        ui.weighted(row3, ui.action("云控解锁") {
            KeyManager.cloudAction("unlock", "解锁") { ok, msg -> toast(if (ok) "云控解锁成功" else "云控解锁：$msg") }
        })
        ui.gap(row3, 10)
        ui.weighted(row3, ui.action("云控上锁") {
            KeyManager.cloudAction("lock", "上锁") { ok, msg -> toast(if (ok) "云控上锁成功" else "云控上锁：$msg") }
        })
        ui.gap(row3, 10)
        ui.weighted(row3, ui.action("云控状态") { queryCloudState() })
        content.addView(row3)
        ui.space(content, 6)
        tvCloud = ui.text("云控：—", 12f, ui.secondary)
        content.addView(tvCloud)
        ui.space(content, 16)

        // 无感
        ui.label(content, "无感（自动解锁 / 上锁）", 14f, ui.secondary, true)
        ui.space(content, 8)
        val auto = ui.panel(0)
        val cfg = KeyManager.config()
        fun switchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
            val r = ui.row().apply { setPadding(ui.dp(16), ui.dp(12), ui.dp(14), ui.dp(12)); minimumHeight = ui.dp(58) }
            val col = ui.column()
            ui.label(col, title, 15f, ui.white, true)
            ui.space(col, 3)
            ui.label(col, sub, 12f, ui.secondary)
            ui.weighted(r, col)
            r.addView(Switch(this).apply {
                isChecked = checked
                thumbTintList = android.content.res.ColorStateList.valueOf(ui.mint)
                setOnCheckedChangeListener { _, v ->
                    onChange(v)
                    KeyManager.addLog("无感：$title = ${if (v) "开" else "关"}")
                }
            })
            auto.addView(r)
        }
        switchRow("走近自动解锁", "RSSI 快均值 ≥ ${cfg.nearRssi}（阈值可在设置修改）", cfg.autoUnlock) { v ->
            KeyManager.config().autoUnlock = v
            if (v) KeyManager.config().autoEnabled = true
        }
        ui.line(auto, 16)
        switchRow("远离自动上锁", "RSSI 均值 ≤ ${cfg.farRssi}；蓝牙先断开则 10s 后云控上锁", cfg.autoLock) { v ->
            KeyManager.config().autoLock = v
            if (v) KeyManager.config().autoEnabled = true
        }
        content.addView(auto)
        ui.space(content, 16)

        // 日志
        val logHead = ui.row()
        ui.weighted(logHead, ui.text("实时日志", 14f, ui.secondary, true))
        logHead.addView(ui.action("复制", false) { copyLog() }.apply {
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(ui.dp(66), ui.dp(40))
        })
        ui.gap(logHead, 6)
        logHead.addView(ui.action("分享", false) { shareLog() }.apply {
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(ui.dp(66), ui.dp(40))
        })
        ui.gap(logHead, 6)
        logHead.addView(ui.action("清空", false) { KeyManager.clearLogs() }.apply {
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(ui.dp(66), ui.dp(40))
        })
        content.addView(logHead)
        ui.space(content, 8)
        val logPanel = ui.panel(10, ui.tileSurface, 14)
        tvLog = ui.text("", 10.5f, ui.secondary).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setLineSpacing(ui.dp(2).toFloat(), 1f)
        }
        logScroll = ScrollView(this).apply {
            addView(tvLog)
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.dp(300))
        }
        logPanel.addView(logScroll)
        content.addView(logPanel)

        scroll.addView(content)
        setContentView(scroll)
        ui.fitSystemBars(this, scroll)
        refresh()
    }

    /** 简单返回按钮（复用 ic_back 图标）。 */
    private fun backButton(click: () -> Unit): View =
        android.widget.FrameLayout(this).apply {
            background = ui.shape(ui.card, 14)
            addView(ui.icon(R.drawable.ic_back, 24, ui.white), android.widget.FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(ui.dp(48), ui.dp(48))
            ui.interactive(this, true, click)
            contentDescription = "返回"
        }

    private fun toast(msg: String) {
        try { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() } catch (_: Throwable) {}
    }

    // ======================= 刷新 =======================

    private fun refresh() {
        if (!::tvState.isInitialized) return
        val st = KeyManager.state
        tvState.text = KeyManager.stateText() + (if (KeyManager.detail.isNotEmpty() && st !in setOf("IDLE")) " · ${KeyManager.detail}" else "")
        tvState.setTextColor(if (st == "READY") ui.ready else ui.white)
        tvRssi.text = "RSSI 末值 ${if (KeyManager.rssi == 0) "—" else KeyManager.rssi.toString()} dBm · 20 点截尾均值 ${if (KeyManager.avg == 0.0) "—" else "%.1f".format(KeyManager.avg)} dBm"
        tvPeps.text = "PEPS 分区：${KeyManager.zoneName(KeyManager.zone)} · 已发 O 位置包 ${KeyManager.pepsSent} 次 · " +
                if (KeyManager.driveMode) "驾驶窗口：固定报启动区" else "按 RSSI 分档"
        tvMaterial.text = "钥匙材料：${KeyManager.materialInfo()} · 服务端 ${KeyManager.config().serverUrl.ifEmpty { "未配置" }}"
        tvCommand.text = "最近命令：${KeyManager.lastCommand.ifEmpty { "—" }}" + if (KeyManager.cloudBusy) " · ☁ 云控请求中…" else ""
        btnConnect.text = if (st in setOf("IDLE", "DISCONNECTED", "ERROR", "NO_MATERIAL")) "连接车辆" else "断开连接"
        btnService.text = if (KeyManager.serviceRunning) "停止常驻" else "后台常驻"
        val logs = KeyManager.logs()
        if (logs.size != logCount) {
            logCount = logs.size
            tvLog.text = logs.takeLast(160).joinToString("\n")
            logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun queryCloudState() {
        tvCloud.text = "云控：查询中…"
        KeyManager.cloudCall("车况查询", { it.status() }) { ok, r ->
            tvCloud.text = if (ok) {
                val d = r.optJSONObject("data") ?: JSONObject()
                "云控：SOC ${d.optString("soc", "—")}% · ${d.optString("charging_text", "—")} · ${d.optString("lock_text", "—")} · 续航 ${d.optString("ev_range_km", "—")} km"
            } else "云控：查询失败（${r.optString("error").ifEmpty { r.optString("reason", "未知错误") }}）"
        }
    }

    private fun copyLog() {
        val text = KeyManager.logs().joinToString("\n")
        try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("jetour-key-log", text))
            toast("日志已复制（${KeyManager.logs().size} 行）")
        } catch (_: Throwable) { toast("复制失败") }
    }

    /** 把完整实时日志（最多 1500 行，含版本/机型头部）导出为 txt 缓存文件，并调起系统分享面板（可发给车友/开发者或存到文件）。 */
    @Suppress("DEPRECATION")
    private fun shareLog() {
        val lines = KeyManager.logs()
        if (lines.isEmpty()) { toast("暂无日志"); return }
        try {
            val dir = File(cacheDir, "shared-logs")
            dir.listFiles()?.forEach { it.deleteRecursively() }   // 清理此前导出的旧日志
            val token = UUID.randomUUID().toString().replace("-", "")
            val now = Date()
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now)
            val name = "KeyTour-log-$stamp.txt"
            val version = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "—" } catch (_: Throwable) { "—" }
            val header = buildString {
                appendLine("钥途 KeyTour 实时日志")
                appendLine("版本：$version")
                appendLine("机型：${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                appendLine("导出时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(now)}")
                appendLine("共 ${lines.size} 行")
                appendLine("-----")
            }
            val folder = File(dir, token).apply { mkdirs() }
            val file = File(folder, name)
            file.writeText(header + lines.joinToString("\n") + "\n")
            val uri = android.net.Uri.parse("content://$packageName.sharedlogs/$token/$name")
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                putExtra(android.content.Intent.EXTRA_SUBJECT, "钥途日志 $stamp")
                putExtra(android.content.Intent.EXTRA_TEXT, "钥途实时日志（${lines.size} 行）")
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newUri(contentResolver, name, uri)
            }
            startActivity(android.content.Intent.createChooser(send, "分享/导出日志"))
        } catch (_: android.content.ActivityNotFoundException) {
            toast("未找到可分享的应用，可改用复制")
        } catch (_: Throwable) {
            toast("导出失败，可改用复制")
        }
    }

    // ======================= 设置（服务端地址/令牌/VIN/阈值） =======================

    private fun field(hint: String, value: String, number: Boolean = false): EditText = EditText(this).apply {
        this.hint = hint
        setText(value)
        textSize = 14f
        setTextColor(ui.white)
        setHintTextColor(ui.secondary)
        background = ui.shape(ui.tileSurface, 12, ui.border)
        setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
        if (number) inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = ui.dp(10) }
    }

    private fun applyFields(cfg: io.github.cherycontrol.jetourble.BleConfig, url: EditText, token: EditText, vin: EditText, name: EditText, mac: EditText, near: EditText, far: EditText, cool: EditText, evKm: EditText) {
        cfg.serverUrl = url.text.toString()
        cfg.token = token.text.toString()
        cfg.vin = vin.text.toString()
        cfg.bleName = name.text.toString()
        cfg.bleMac = mac.text.toString()
        near.text.toString().toIntOrNull()?.let { cfg.nearRssi = it }
        far.text.toString().toIntOrNull()?.let { cfg.farRssi = it }
        cool.text.toString().toIntOrNull()?.let { cfg.autoCooldownSec = it }
        evKm.text.toString().toIntOrNull()?.coerceIn(50, 1200)?.let {
            getSharedPreferences("preferences", MODE_PRIVATE).edit().putInt("ev_full_km", it).apply()
            VehiclePresentation.evFullKm = it.toDouble()
        }
    }

    private fun preview(): EditText = EditText(this).apply {
        textSize = 12f
        setTextColor(ui.white)
        setHintTextColor(ui.secondary)
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        typeface = Typeface.MONOSPACE
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        minLines = 5
        maxLines = 9
        setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
    }

    /** 从云端一键领取前的确认与说明（明确仅使用本人账号、本人车辆，风险自担）。 */
    private fun confirmCloudPull() {
        val vin = KeyManager.config().vin.trim().uppercase()
        if (vin.length != 17) {
            toast("未获取到本车 17 位 VIN：请先返回主界面选中车辆，或在设置中填写 VIN")
            return
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("从云端领取本车钥匙？")
            .setMessage("将使用你当前登录的捷途账号访问官方云端，领取属于当前账号下本车（VIN 尾号 ${vin.takeLast(6)}）的离线蓝牙钥匙材料。\n\n材料只加密保存在本机，不会上传到其他服务器；本应用不提供任何提取工具，仅限用于本人账号下的本人车辆，请遵守官方用户协议，风险自担。")
            .setNegativeButton("取消", null)
            .setPositiveButton("领取") { _, _ -> pullKeyFromCloud() }
            .show()
    }

    /** 用当前已登录的本人账号从官方云端领取本车离线钥匙材料，本地派生并加密保存（不显示密钥）。 */
    private fun pullKeyFromCloud() {
        val cfg = KeyManager.config()
        val vin = cfg.vin.trim().uppercase()
        if (vin.length != 17) { toast("未获取到本车 17 位 VIN"); return }
        val svc = try {
            VehicleProviders.service(applicationContext)
        } catch (e: Throwable) {
            toast("服务不可用：${e.message}")
            return
        }
        toast("正在从云端领取本车钥匙…")
        Thread {
            var ok = false
            var message = ""
            try {
                val raw = svc.pullOfflineKeyMaterial(vin)
                val material = KeyMaterialImport.parse(raw.toString(), vin)
                SecurePrefs(applicationContext).saveMaterial(material)
                if (cfg.vin.isBlank()) cfg.vin = vin
                KeyManager.addLog("✅ 已从云端领取本车钥匙材料（keyId=${material.optString("keyId").ifBlank { "—" }}，仅本机加密保存）")
                ok = true
            } catch (e: Throwable) {
                message = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                KeyManager.addLog("✗ 云端领取钥匙失败：$message")
            }
            runOnUiThread {
                refresh()
                if (ok) {
                    toast("本车钥匙已领取并保存（仅本机）")
                    if (cfg.bleName.isBlank() && cfg.bleMac.isBlank()) scanCarBleDialog()
                } else {
                    toast("领取失败：$message")
                }
            }
        }.start()
    }

    /** 扫描附近 BLE 设备，帮用户选择本车车机蓝牙并自动填入名称/MAC（不连接、不读写数据）。 */
    private fun scanCarBleDialog() {
        if (!hasBlePermission()) {
            requestNeededPermissions()
            toast("请先授予「附近设备/蓝牙」权限，然后再点扫描")
            return
        }
        val adapter = try { android.bluetooth.BluetoothAdapter.getDefaultAdapter() } catch (_: Throwable) { null }
        if (adapter == null) { toast("此设备不支持蓝牙"); return }
        if (!adapter.isEnabled) { toast("请先打开手机蓝牙"); return }
        ui.sheet(this, "扫描车机蓝牙", onDismiss = { bleScanCancel?.invoke(); bleScanCancel = null }) { body, dialog ->
            ui.label(body, "请把手机拿在车旁并保持亮屏（车辆需处于蓝牙可被发现的时段，例如刚靠近/解锁或通电时）。扫描约 8 秒后选择你的车机：标「疑似本车」的是广播了本车数字钥匙服务的设备；其余按信号强弱排列（RSSI 越接近 0 越强）。", 12f, ui.secondary)
            ui.space(body, 10)
            val listBox = ui.column()
            lateinit var btn: TextView
            btn = ui.action("开始扫描", primary = true) {
                listBox.removeAllViews()
                ui.label(listBox, "正在扫描附近蓝牙设备…", 12f, ui.secondary)
                btn.text = "正在扫描…（8 秒）"
                btn.isEnabled = false
                bleScanCancel?.invoke()
                bleScanCancel = BleDiscovery.scan(this, 8000L) { list ->
                    if (dialog.isShowing) {
                        btn.text = "重新扫描"
                        btn.isEnabled = true
                        listBox.removeAllViews()
                        if (list.isEmpty()) {
                            ui.label(listBox, "没有发现附近有名称的 BLE 设备。请确认蓝牙已打开、已授予「附近设备」权限、手机贴近车辆后重试。", 12f, ui.secondary)
                        } else {
                            ui.label(listBox, "选择你的车机蓝牙（如不确定，选带「疑似本车」或信号最强的）：", 12f, ui.secondary)
                            ui.space(listBox, 6)
                            for (c in list.take(12)) {
                                val title = c.name + if (c.likelyCar) "（疑似本车）" else ""
                                listBox.addView(ui.listRow(title, "${c.mac} · RSSI ${c.rssi} dBm", R.drawable.ic_lock) {
                                    KeyManager.config().bleName = c.name
                                    KeyManager.config().bleMac = c.mac
                                    KeyManager.addLog("已选择车机蓝牙：${c.name}（${c.mac}，RSSI ${c.rssi}）")
                                    bleScanCancel?.invoke(); bleScanCancel = null
                                    dialog.dismiss()
                                    refresh()
                                    toast("已保存车机蓝牙：${c.name}")
                                })
                            }
                        }
                    }
                }
            }
            body.addView(btn)
            ui.space(body, 8)
            body.addView(listBox)
            ui.space(body, 8)
            ui.label(body, "扫描不到或名称不确定时：先在官方 App 的蓝牙钥匙页面确认车机蓝牙名称，再到「设置 → 车机蓝牙名/MAC」手动填写；也可以在设置里用 JSON 导入或自建后端。", 12f, ui.secondary)
        }
    }

    private fun importMaterialDialog() {
        val cfg = KeyManager.config()
        ui.sheet(this, "导入本车钥匙材料") { body, dialog ->
            ui.label(body, "粘贴你自己的本车钥匙材料 JSON（只保存在本机，按 Android Keystore 加密，不会上传）。以下格式任选其一（一般用户直接用「一键从云端领取」即可，无需手填）：", 12f, ui.secondary)
            ui.space(body, 6)
            ui.label(body, "① 派生材料：{\"vin\":\"本车17位VIN\",\"vckKey\":\"64位hex\",\"df\":\"64位hex\",\"eDF\":\"64位hex\",\"vckinfo\":\"hex\",\"bleName\":\"车机蓝牙名（可选）\",\"bleMac\":\"AA:BB:CC:DD:EE:FF（可选）\",\"keyId\":\"（可选）\"}\n② 离线钥匙原始字段：{\"vin\":\"…\",\"sk\":\"64位hex\",\"vck\":\"64位hex\",\"eDF\":\"64位hex\",\"cloudVckinfo\":\"hex\"}，由本应用在本地按 VIN 派生", 12f, ui.secondary)
            ui.space(body, 6)
            val input = preview()
            val box = android.widget.FrameLayout(this).apply {
                background = ui.shape(ui.tileSurface, 12, ui.border)
                addView(input)
            }
            body.addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            ui.space(body, 6)
            ui.label(body, "当前车辆：${cfg.vin.ifBlank { "未填写 VIN（请在 JSON 中给出，或先到设置里填写/在 App 中选中本车）" }}。bleName / bleMac 可留空，稍后在设置里手动填写车机蓝牙广播名与 MAC。", 12f, ui.secondary)
            ui.space(body, 10)
            body.addView(ui.action("解析并保存", primary = true) {
                try {
                    val material = KeyMaterialImport.parse(input.text.toString(), cfg.vin)
                    io.github.cherycontrol.jetourble.SecurePrefs(this).saveMaterial(material)
                    if (cfg.vin.isBlank()) cfg.vin = material.optString("vin")
                    if (material.optString("bleName").isNotBlank()) KeyManager.addLog("已导入本车钥匙材料（含蓝牙名）")
                    else KeyManager.addLog("已导入本车钥匙材料")
                    dialog.dismiss()
                    refresh()
                    toast("钥匙材料已保存（仅本机）")
                } catch (e: Exception) {
                    toast(e.message ?: "材料格式不正确")
                }
            })
            ui.space(body, 8)
            body.addView(ui.action("清空重填") { input.setText("") })
            ui.space(body, 10)
            ui.label(body, "提示：钥匙材料等同于车钥匙，请勿截图、发送或上传给任何人；更换手机或清除应用数据后需要重新导入。", 12f, ui.secondary)
        }
    }

    private fun openSettings() {
        val cfg = KeyManager.config()
        val evKmValue = getSharedPreferences("preferences", MODE_PRIVATE).getInt("ev_full_km", 206)
        ui.sheet(this, "钥匙与高级设置") { body, dialog ->
            ui.label(body, "可选：自建云控后端地址（仅当你自建了兼容后端时填写，如 http://你的后端地址:8899；留空则只使用蓝牙钥匙）", 12f, ui.secondary)
            ui.space(body, 6)
            val fUrl = field("服务地址（可选）", cfg.serverUrl)
            body.addView(fUrl)
            ui.label(body, "API 令牌（自建后端的 api_token，可留空）", 12f, ui.secondary)
            ui.space(body, 6)
            val fToken = field("token（可选）", cfg.token)
            body.addView(fToken)
            ui.label(body, "本车 VIN（用于从自建后端取材料；进入本页时会自动填入当前选中车辆）", 12f, ui.secondary)
            ui.space(body, 6)
            val fVin = field("17 位 VIN", cfg.vin)
            body.addView(fVin)
            ui.label(body, "车机蓝牙广播名 / 前缀（每辆车可能不同，填车机 BLE 广播名的前 3 位或完整名称；留空则用材料里的 bleName）", 12f, ui.secondary)
            ui.space(body, 6)
            val fName = field("车机蓝牙名或前缀", cfg.bleName)
            body.addView(fName)
            ui.label(body, "车机蓝牙 MAC（可选，AA:BB:CC:DD:EE:FF；填写后低功耗待机可用硬件地址过滤）", 12f, ui.secondary)
            ui.space(body, 6)
            val fMac = field("车机蓝牙 MAC", cfg.bleMac)
            body.addView(fMac)
            ui.space(body, 4)
            ui.label(body, "无感阈值（dBm，负数越接近 0 信号越强）：走近用约 0.8 秒快均值 ≥ 近阈值且连续 2 个样本确认 → 自动解锁；远离用均值 ≤ 远阈值连续约 1.2 秒确认 → 自动上锁。默认 -74 / -84；近阈值调小（如 -78）解锁更远，远阈值调小（如 -88）上锁更晚", 12f, ui.secondary)
            ui.space(body, 6)
            val thresholds = ui.row()
            val fNear = field("近阈值", cfg.nearRssi.toString(), true)
            val fFar = field("远阈值", cfg.farRssi.toString(), true)
            val fCool = field("冷却秒", cfg.autoCooldownSec.toString(), true)
            ui.weighted(thresholds, fNear)
            ui.gap(thresholds, 10)
            ui.weighted(thresholds, fFar)
            ui.gap(thresholds, 10)
            ui.weighted(thresholds, fCool)
            body.addView(thresholds)
            ui.label(body, "纯电满电续航基准（km，按你的车型/电池版本填写；仅用于车机未上报纯电续航时按 SOC 折算）", 12f, ui.secondary)
            ui.space(body, 6)
            val fEv = field("满电纯电续航 km", evKmValue.toString(), true)
            body.addView(fEv)
            ui.space(body, 4)
            ui.label(body, "当前钥匙材料：${KeyManager.materialInfo()}", 12f, ui.secondary)
            ui.space(body, 10)
            body.addView(ui.action("一键从云端领取本车钥匙（推荐）", primary = true) {
                applyFields(cfg, fUrl, fToken, fVin, fName, fMac, fNear, fFar, fCool, fEv)
                dialog.dismiss()
                confirmCloudPull()
            })
            ui.space(body, 8)
            body.addView(ui.action("扫描车机蓝牙并自动填入名称/MAC") {
                applyFields(cfg, fUrl, fToken, fVin, fName, fMac, fNear, fFar, fCool, fEv)
                dialog.dismiss()
                scanCarBleDialog()
            })
            ui.space(body, 8)
            body.addView(ui.action("保存设置") {
                applyFields(cfg, fUrl, fToken, fVin, fName, fMac, fNear, fFar, fCool, fEv)
                dialog.dismiss()
                refresh()
                toast("设置已保存")
            })
            ui.space(body, 8)
            body.addView(ui.action("导入本车钥匙材料（JSON）") {
                applyFields(cfg, fUrl, fToken, fVin, fName, fMac, fNear, fFar, fCool, fEv)
                dialog.dismiss()
                importMaterialDialog()
            })
            ui.space(body, 8)
            body.addView(ui.action("保存并从自建后端获取材料（/vk，可选）") {
                applyFields(cfg, fUrl, fToken, fVin, fName, fMac, fNear, fFar, fCool, fEv)
                dialog.dismiss()
                KeyManager.fetchMaterial { ok, msg -> toast(if (ok) "钥匙材料已获取并保存" else "获取失败：$msg") }
            })
            ui.space(body, 8)
            body.addView(ui.action("清除本机钥匙材料") {
                android.app.AlertDialog.Builder(this)
                    .setTitle("清除本机钥匙材料？")
                    .setMessage("清除后蓝牙钥匙需要重新导入材料或从自建后端获取。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("清除") { _, _ ->
                        KeyManager.disconnect(); KeyManager.clearMaterial()
                        dialog.dismiss(); refresh(); toast("已清除本机钥匙材料")
                    }.show()
            })
            ui.space(body, 10)
            ui.label(body, "说明：解锁/上锁优先走 BLE（认证 → 会话 → 加密指令并等回执，无回执换下一组参数重试，最多 3 次）；配置了自建后端时，BLE 不可用或失败会自动改用后端兜底。钥匙材料、账号会话、车控密码与日志均只保存在本机；本应用不内置任何账号、令牌、VIN、蓝牙材料或后端地址。", 12f, ui.secondary)
            ui.space(body, 6)
            ui.label(body, "非官方开源项目，与汽车厂商无关；仅限用于你本人账号下的本人车辆，风险自担。", 12f, ui.secondary)
        }
    }
}
