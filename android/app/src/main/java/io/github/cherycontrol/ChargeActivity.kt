package io.github.cherycontrol

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.cherycontrol.jetourble.KeyManager
import org.json.JSONObject

/**
 * 可选「充电停充」页：需用户配置自建云控后端（`/s` 读 SOC，`/c?target=X` 下发停充计划）。
 * 未配置后端时仅提示，不发送任何请求；不使用任何内置令牌或内置账号。
 */
class ChargeActivity : Activity() {
    private val ui by lazy { UiKit(this) }
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var tvSoc: TextView
    private lateinit var tvDetail: TextView
    private lateinit var tvResult: TextView
    private lateinit var tvLog: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var fCustom: EditText
    private val chips = ArrayList<Pair<TextView, Int>>()
    private var target = 80
    private var logCount = -1
    private var lastPoll = 0L
    private var btnCharge: TextView? = null

    private val ticker = object : Runnable {
        override fun run() {
            refreshLog()
            handler.postDelayed(this, 400)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        KeyManager.init(applicationContext)
        window.statusBarColor = ui.bg
        window.navigationBarColor = ui.bg
        buildUi()
        pollState(quiet = true)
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
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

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

    private fun buildUi() {
        val scroll = ScrollView(this).apply { setBackgroundColor(ui.bg); isFillViewport = true }
        val content = ui.column().apply { setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(28)) }

        val top = ui.row()
        top.addView(backButton { finish() })
        ui.gap(top, 10)
        ui.weighted(top, ui.text("充电停充", 22f, ui.white, true))
        top.addView(ui.iconButton(R.drawable.ic_refresh, "刷新车况") { pollState() })
        content.addView(top)
        ui.space(content, 6)
        ui.label(content, "可选功能 · 需自建云控后端：`/s` 读 SOC，`/c?target=X` 按目标电量下发停充计划", 12f, ui.secondary)
        ui.space(content, 14)

        // 车况
        val status = ui.panel(16)
        tvSoc = ui.text("SOC —", 30f, ui.white, true)
        status.addView(tvSoc)
        ui.space(status, 8)
        tvDetail = ui.text("正在读取车况…", 13f, ui.secondary)
        status.addView(tvDetail)
        ui.space(status, 6)
        val srv = KeyManager.config().serverUrl
        ui.label(status, if (srv.isEmpty()) "未配置服务端地址：请到「蓝牙数字钥匙 → 设置」填写" else "服务端：$srv", 12f, if (srv.isEmpty()) ui.orange else ui.secondary)
        content.addView(status)
        ui.space(content, 14)

        // 目标电量
        ui.label(content, "目标电量（充到该 SOC 后停充）", 14f, ui.secondary, true)
        ui.space(content, 8)
        val chipRow = ui.row()
        listOf(70, 80, 90, 100).forEachIndexed { idx, v ->
            if (idx > 0) ui.gap(chipRow, 8)
            val chip = ui.text("$v%", 15f, ui.white, true).apply {
                gravity = Gravity.CENTER
                minHeight = ui.dp(46)
                setPadding(ui.dp(6), ui.dp(10), ui.dp(6), ui.dp(10))
                background = ui.shape(ui.card, 12, ui.border)
            }
            ui.interactive(chip) { selectTarget(v) }
            ui.weighted(chipRow, chip)
            chips.add(chip to v)
        }
        content.addView(chipRow)
        ui.space(content, 10)

        val customRow = ui.row()
        fCustom = EditText(this).apply {
            hint = "自定义 1-100"
            inputType = InputType.TYPE_CLASS_NUMBER
            textSize = 15f
            setTextColor(ui.white); setHintTextColor(ui.secondary)
            background = ui.shape(ui.tileSurface, 12, ui.border)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
        }
        ui.weighted(customRow, fCustom)
        ui.gap(customRow, 10)
        val applyCustom = ui.action("使用自定义") {
            val v = fCustom.text.toString().toIntOrNull()
            if (v == null || v !in 1..100) { toast("请输入 1-100 的目标电量"); return@action }
            selectTarget(v)
        }
        ui.weighted(customRow, applyCustom)
        content.addView(customRow)
        ui.space(content, 12)

        btnCharge = ui.action("充到 $target% 停充", primary = true) { startCharge() }
        content.addView(btnCharge)
        ui.space(content, 8)
        tvResult = ui.text("结果：—", 13f, ui.secondary)
        content.addView(tvResult)
        ui.space(content, 16)

        // 日志
        val logHead = ui.row()
        ui.weighted(logHead, ui.text("日志", 14f, ui.secondary, true))
        logHead.addView(ui.action("清空", false) { KeyManager.clearLogs() }.apply { layoutParams = LinearLayout.LayoutParams(ui.dp(84), ui.dp(40)) })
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
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.dp(220))
        }
        logPanel.addView(logScroll)
        content.addView(logPanel)

        scroll.addView(content)
        setContentView(scroll)
        ui.fitSystemBars(this, scroll)
        selectTarget(80)
        refreshLog()
    }

    private fun selectTarget(v: Int) {
        target = v
        chips.forEach { (chip, value) ->
            val active = value == v
            chip.background = ui.shape(if (active) ui.mint else ui.card, 12, if (active) ui.mint else ui.border)
            chip.setTextColor(if (active) ui.accentText else ui.white)
        }
        btnCharge?.text = "充到 $target% 停充"
    }

    private fun refreshLog() {
        if (!::tvLog.isInitialized) return
        val logs = KeyManager.logs()
        if (logs.size != logCount) {
            logCount = logs.size
            tvLog.text = logs.takeLast(120).joinToString("\n")
            logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun pollState(quiet: Boolean = false) {
        if (KeyManager.config().serverUrl.isEmpty()) {
            tvDetail.text = "未配置服务端地址"
            return
        }
        if (!quiet) tvDetail.text = "正在刷新车况…"
        lastPoll = System.currentTimeMillis()
        KeyManager.cloudCall("车况查询", { it.status() }) { ok, r ->
            if (ok) {
                val d = r.optJSONObject("data") ?: JSONObject()
                val soc = d.optDouble("soc", Double.NaN)
                tvSoc.text = if (soc.isNaN()) "SOC —" else "SOC %.1f%%".format(soc)
                val age = d.optLong("age_sec", 0)
                tvDetail.text = buildString {
                    append(d.optString("charging_text", "—"))
                    append(" · ").append(d.optString("lock_text", "—"))
                    append(" · 纯电续航 ").append(d.optString("ev_range_km", "—")).append(" km")
                    append(" · 数据 ").append(if (age >= 0) "${age}s 前" else "未知")
                }
            } else {
                tvDetail.text = "车况读取失败：${r.optString("error").ifEmpty { r.optString("reason", r.optString("message", "未知错误")) }}"
            }
        }
    }

    private fun startCharge() {
        val t = target
        if (KeyManager.config().serverUrl.isEmpty()) { toast("请先到「蓝牙数字钥匙 → 设置」填写服务端地址"); return }
        if (t !in 1..100) { toast("目标电量需在 1-100 之间"); return }
        tvResult.text = "正在试算 $t% 充停计划…"
        KeyManager.cloudCall("充电试算 $t%", { it.chargeTo(t, dry = true) }) { ok, r ->
            if (!ok) {
                tvResult.text = "试算失败：${r.optString("reason").ifEmpty { r.optString("error").ifEmpty { r.optString("message", "未知错误") } }}"
                return@cloudCall
            }
            val socNow = r.optDouble("soc_now", Double.NaN)
            val minutes = r.optInt("minutes", 0)
            val window = r.optJSONArray("window")
            val w = if (window != null && window.length() >= 2) "${window.optString(0)}–${window.optString(1)}" else "—"
            val warning = r.optString("warning", "")
            val msg = "当前 SOC ${if (socNow.isNaN()) "—" else "%.1f%%".format(socNow)} → 目标 $t%\n预计 $minutes 分钟（$w）\n确认后下发预约充电时间窗，达到目标电量后停充。${if (warning.isNotEmpty()) "\n⚠ $warning" else ""}"
            android.app.AlertDialog.Builder(this)
                .setTitle("确认充到 $t% 停充？")
                .setMessage(msg)
                .setNegativeButton("取消", null)
                .setPositiveButton("确认下发") { _, _ -> executeCharge(t) }
                .show()
        }
    }

    private fun executeCharge(t: Int) {
        tvResult.text = "正在下发充到 $t% 停充…"
        KeyManager.cloudCall("充电停充 $t%", { it.chargeTo(t, dry = false) }) { ok, r ->
            val receipt = r.optJSONObject("receipt")
            tvResult.text = if (ok) {
                val status = receipt?.optString("status", "") ?: ""
                val window = r.optJSONArray("window")
                val w = if (window != null && window.length() >= 2) "${window.optString(0)}–${window.optString(1)}" else "—"
                "已下发：充到 $t% 停充 · ${r.optInt("minutes", 0)} 分钟（$w）· 回执 ${status.ifEmpty { "—" }}" +
                    (if (r.has("warning")) "\n⚠ ${r.optString("warning")}" else "")
            } else {
                "下发失败：${r.optString("reason").ifEmpty { r.optString("error").ifEmpty { r.optString("message", "未知错误") } }}"
            }
            handler.postDelayed({ pollState(quiet = true) }, 1500)
        }
    }
}
