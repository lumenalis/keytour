package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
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
import io.github.cheryvehiclesdk.CommandResult
import org.json.JSONObject
import java.math.BigDecimal
import java.util.Calendar
import java.util.Locale

/**
 * 「充电停充」页：直接经官方云端 STSP 下发慢充预约时间窗（`charge_schedule`，单次），
 * 无需自建服务器。本机读取当前 SOC 后，按目标电量、电池容量、慢充功率与预留电量估算所需分钟数，
 * 从当前时刻开始下发时间窗；到达结束时刻即停止充电。
 * 需要已登录捷途账号并已设置六位控车密码；仅与官方云端通信，不向任何自建后端或第三方发送数据。
 */
class ChargeActivity : Activity() {
    private val ui by lazy { UiKit(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("charge_plan", Context.MODE_PRIVATE) }
    private val service by lazy { VehicleProviders.service(this) }
    private val vin by lazy { intent.getStringExtra("vin").orEmpty() }
    private val vinValid by lazy { Regex("[A-HJ-NPR-Z0-9]{17}").matches(vin) }

    private lateinit var tvSoc: TextView
    private lateinit var tvDetail: TextView
    private lateinit var tvResult: TextView
    private lateinit var tvPending: TextView
    private lateinit var pendingPanel: LinearLayout
    private lateinit var fCustom: EditText
    private lateinit var fBattery: EditText
    private lateinit var fPower: EditText
    private lateinit var fMargin: EditText
    private val chips = ArrayList<Pair<TextView, Int>>()
    private var target = 80
    private var lastPoll = 0L
    private var working = false
    private var polling = false
    private var btnCharge: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = ui.bg
        window.navigationBarColor = ui.bg
        buildUi()
        refreshPending()
        pollState(quiet = true)
    }

    override fun onResume() {
        super.onResume()
        refreshPending()
        if (!working && System.currentTimeMillis() - lastPoll > 15_000) pollState(quiet = true)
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

    private fun fmt(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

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
        ui.label(content, "直接经官方云端下发慢充预约时间窗（charge_schedule）· 无需自建服务器\n需已登录捷途账号、已设置六位控车密码，且车辆支持预约充电（STSP 00720）", 12f, ui.secondary)
        ui.space(content, 14)

        // 待确认指令（仅在发送结果不确定或上次未完成时显示）
        pendingPanel = ui.panel(14, ui.tileSurface, 16).apply { visibility = View.GONE }
        tvPending = ui.text("", 13f, ui.orange, true)
        pendingPanel.addView(tvPending)
        ui.space(pendingPanel, 10)
        pendingPanel.addView(ui.action("查询原回执", false) { queryPending() })
        ui.space(pendingPanel, 6)
        pendingPanel.addView(ui.action("仅清除本机记录", false) { clearPending() })
        content.addView(pendingPanel)
        ui.space(content, 14)

        // 车况
        val status = ui.panel(16)
        tvSoc = ui.text("SOC —", 30f, ui.white, true)
        status.addView(tvSoc)
        ui.space(status, 8)
        tvDetail = ui.text(if (vinValid) "正在读取车况…" else "未选择车辆，请返回首页后重新进入", 13f, ui.secondary)
        status.addView(tvDetail)
        ui.space(status, 6)
        ui.label(
            status,
            if (vinValid) "车辆 VIN 尾号 ${vin.takeLast(4)} · 捷途官方云端（STSP）" else "未选择车辆：请返回首页并先选中本车",
            12f, if (vinValid) ui.secondary else ui.orange
        )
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
            isSingleLine = true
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
        ui.space(content, 14)

        // 估算参数
        ui.label(content, "充停参数（按你的车型填写，仅用于估算时间窗）", 14f, ui.secondary, true)
        ui.space(content, 8)
        val params = ui.panel(14)
        val paramRow = ui.row()
        fun param(label: String, value: String, hint: String): EditText {
            val col = ui.column()
            ui.label(col, label, 12f, ui.secondary)
            ui.space(col, 4)
            val edit = EditText(this).apply {
                setText(value)
                this.hint = hint
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                textSize = 15f
                setTextColor(ui.white); setHintTextColor(ui.secondary)
                background = ui.shape(ui.tileSurface, 10, ui.border)
                setPadding(ui.dp(10), ui.dp(9), ui.dp(10), ui.dp(9))
                isSingleLine = true
            }
            col.addView(edit)
            ui.weighted(paramRow, col)
            return edit
        }
        fBattery = param("电池容量 kWh", prefs.getString("battery_kwh", null) ?: fmt(ChargePlanner.DEFAULT_BATTERY_KWH), "45")
        ui.gap(paramRow, 8)
        fPower = param("慢充功率 kW", prefs.getString("power_kw", null) ?: fmt(ChargePlanner.DEFAULT_POWER_KW), "7")
        ui.gap(paramRow, 8)
        fMargin = param("预留电量 %", prefs.getString("margin_pct", null) ?: fmt(ChargePlanner.DEFAULT_MARGIN_PCT), "0.5")
        params.addView(paramRow)
        ui.space(params, 8)
        ui.label(params, "电池容量与慢充功率用于估算充到目标所需分钟数；预留电量是额外多充的百分比，用于抵消实际充电波动。", 11f, ui.secondary)
        content.addView(params)
        ui.space(content, 14)

        btnCharge = ui.action("充到 $target% 停充", primary = true) { startCharge() }
        content.addView(btnCharge)
        ui.space(content, 8)
        tvResult = ui.text("结果：—", 13f, ui.secondary)
        content.addView(tvResult)
        ui.space(content, 16)
        ui.label(
            content,
            "原理：使用慢充预约时间窗，从当前时刻充到估算结束时刻，到点后车机自动停止充电；实际功率受充电桩、温度与电池状态影响，建议目标留有余量。临近零点时窗口会截断到 23:59，过零点后可重新下发。",
            12f, ui.secondary
        )

        scroll.addView(content)
        setContentView(scroll)
        ui.fitSystemBars(this, scroll)
        selectTarget(80)
    }

    private fun selectTarget(v: Int) {
        target = v
        chips.forEach { (chip, value) ->
            val active = value == v
            chip.background = ui.shape(if (active) ui.mint else ui.card, 12, if (active) ui.mint else ui.border)
            chip.setTextColor(if (active) ui.accentText else ui.white)
        }
        renderActions()
    }

    private fun renderActions() {
        val pending = runCatching { service.pending }.getOrNull()
        btnCharge?.text = when {
            working -> "处理中…"
            pending != null -> "先处理未确认指令"
            else -> "充到 $target% 停充"
        }
        btnCharge?.alpha = if (working) 0.6f else 1f
    }

    private fun refreshPending() {
        val ticket = runCatching { service.pending }.getOrNull()
        if (ticket == null) {
            pendingPanel.visibility = View.GONE
        } else {
            pendingPanel.visibility = View.VISIBLE
            tvPending.text = "指令结果待确认 · VIN 尾号 ${ticket.vin.takeLast(4)}\n" +
                if (ticket.seq.isBlank()) "云端未返回受理编号：可能该车型/账号未开放此功能或指令未被受理，请先核实实际车况，不要重复发送。"
                else "请查询原回执，确认前暂不发送新的车控指令。"
        }
        renderActions()
    }

    private fun describe(e: Exception?): String = when {
        e == null -> "未知错误"
        e is IllegalArgumentException -> e.message ?: "参数无效"
        else -> VehicleService.message(e)
    }

    private fun nowMinute(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    private fun readSettings(): ChargeSettings? {
        val battery = fBattery.text.toString().trim().toDoubleOrNull()
        if (battery == null || battery !in 5.0..200.0) { toast("电池容量请填 5-200 kWh"); fBattery.requestFocus(); return null }
        val power = fPower.text.toString().trim().toDoubleOrNull()
        if (power == null || power !in 1.0..50.0) { toast("慢充功率请填 1-50 kW"); fPower.requestFocus(); return null }
        val margin = fMargin.text.toString().trim().toDoubleOrNull()
        if (margin == null || margin !in 0.0..10.0) { toast("预留电量请填 0-10%"); fMargin.requestFocus(); return null }
        prefs.edit()
            .putString("battery_kwh", fmt(battery))
            .putString("power_kw", fmt(power))
            .putString("margin_pct", fmt(margin))
            .apply()
        return ChargeSettings(battery, power, margin)
    }

    private fun pollState(quiet: Boolean = false) {
        if (working || polling) return
        if (!vinValid) { tvDetail.text = "未选择车辆，请返回首页后重新进入"; return }
        polling = true
        lastPoll = System.currentTimeMillis()
        if (!quiet) tvDetail.text = "正在读取车况…"
        var failure: Exception? = null
        var state: JSONObject? = null
        VehicleExecution.execute({
            try { state = service.state(vin) } catch (e: Exception) { failure = e }
        }, {
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                polling = false
                val s = state
                val f = failure
                if (s == null) {
                    tvDetail.text = "车况读取失败：" + describe(f)
                    return@runOnUiThread
                }
                val soc = VehiclePresentation.battery(s)
                tvSoc.text = if (soc == "—") "SOC —" else "SOC $soc%"
                val parts = ArrayList<String>()
                parts.add(VehiclePresentation.chargeStatus(s))
                VehiclePresentation.pureElectricRange(s).takeIf { it != "—" }?.let { parts.add("纯电续航 $it km") }
                tvDetail.text = parts.joinToString(" · ")
            }
        })
    }

    private fun startCharge() {
        if (working) return
        if (!vinValid) { toast("未选择车辆，请返回首页重试"); return }
        val t = target
        if (t !in 1..100) { toast("目标电量需在 1-100 之间"); return }
        val ticket = runCatching { service.pending }.getOrNull()
        if (ticket != null) {
            refreshPending()
            tvResult.text = "有未确认的车控指令：请先查询原回执，或在核实实际车况后清除本机记录"
            return
        }
        val cfg = readSettings() ?: return
        working = true
        renderActions()
        tvResult.text = "正在读取当前 SOC 并试算…"
        var failure: Exception? = null
        var plan: ChargePlan? = null
        VehicleExecution.execute({
            try {
                val state = service.state(vin)
                val soc = VehiclePresentation.battery(state).toDoubleOrNull()
                    ?: throw IllegalStateException("车况未上报电池电量，请稍后刷新重试")
                plan = ChargePlanner.plan(soc, t, cfg, nowMinute())
                lastPoll = System.currentTimeMillis()
            } catch (e: Exception) { failure = e }
        }, {
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                working = false
                renderActions()
                val p = plan
                if (p == null) {
                    tvResult.text = "试算失败：" + describe(failure)
                    return@runOnUiThread
                }
                showConfirm(p, t)
            }
        })
    }

    private fun showConfirm(p: ChargePlan, t: Int) {
        val msg = buildString {
            append(String.format(Locale.ROOT, "当前 SOC %.1f%% → 目标 %d%%\n", p.socNow, t))
            append("预计 ${p.minutes} 分钟（${p.startLabel}–${p.endLabel}）\n")
            append("将经官方云端下发慢充预约时间窗（charge_schedule），到达结束时刻后停止充电。")
            if (p.warning != null) append("\n⚠ ${p.warning}")
            append("\n\n请确认车辆已连接慢充枪/充电桩。")
        }
        AlertDialog.Builder(this)
            .setTitle("确认充到 $t% 停充？")
            .setMessage(msg)
            .setNegativeButton("取消", null)
            .setPositiveButton("确认下发") { _, _ -> executeCharge(p, t) }
            .show()
    }

    private fun executeCharge(p: ChargePlan, t: Int) {
        if (working) return
        working = true
        renderActions()
        tvResult.text = "正在经官方云端下发充到 $t% 停充…"
        var failure: Exception? = null
        var receipt: CommandResult? = null
        VehicleExecution.execute({
            try { receipt = service.submitChargeSchedule(vin, p.startMinute, p.minutes) } catch (e: Exception) { failure = e }
        }, {
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                working = false
                refreshPending()
                val r = receipt
                val f = failure
                tvResult.text = when {
                    r != null && r.status == "success" ->
                        "已下发：充到 $t% 停充 · ${p.minutes} 分钟（${p.startLabel}–${p.endLabel}）· 车辆执行成功" +
                            (p.warning?.let { "\n⚠ $it" } ?: "")
                    r != null && r.status == "failed" -> "车辆拒绝执行：${VehicleService.resultMessage(r)}"
                    r != null -> "回执状态：" + VehicleService.resultMessage(r)
                    else -> "下发未确认：" + describe(f)
                }
                handler.postDelayed({ pollState(quiet = true) }, 1500)
            }
        })
    }

    private fun queryPending() {
        if (working) return
        val ticket = runCatching { service.pending }.getOrNull() ?: return
        if (ticket.seq.isBlank()) { toast("云端未返回受理编号，可能未开放此功能或未被受理，请先核实车况"); return }
        working = true
        renderActions()
        tvResult.text = "正在查询原回执…"
        var failure: Exception? = null
        var result: CommandResult? = null
        VehicleExecution.execute({
            try { result = service.receipt(false) } catch (e: Exception) { failure = e }
        }, {
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                working = false
                refreshPending()
                val r = result
                tvResult.text = when {
                    r != null && r.status in setOf("success", "failed") -> "原回执：" + VehicleService.resultMessage(r)
                    r != null -> "原回执：" + VehicleService.resultMessage(r)
                    else -> "查询失败：" + describe(failure)
                }
                if (r != null && r.status in setOf("success", "failed")) {
                    handler.postDelayed({ pollState(quiet = true) }, 1200)
                }
            }
        })
    }

    private fun clearPending() {
        val ticket = runCatching { service.pending }.getOrNull() ?: return
        AlertDialog.Builder(this)
            .setTitle("仅清除本机跟踪记录？")
            .setMessage("请先核实 VIN 尾号 ${ticket.vin.takeLast(4)} 的实际车况。\n清除不会撤销、重发远端指令，也不代表执行成功。")
            .setNegativeButton("取消", null)
            .setPositiveButton("已核实，仅清除") { _, _ ->
                runCatching { service.dismissPending(ticket) }
                tvResult.text = "本机旧记录已清除"
                refreshPending()
            }
            .show()
    }
}
