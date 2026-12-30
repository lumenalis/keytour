package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Toast

/**
 * 「高德地图 Key」设置面板：App 内自填 Key（选填）、展示绑定用的包名与 SHA-1、
 * 首页地址解析的同意开关、Key 验证与恢复免 Key 地图。
 * 地图页超时提示也复用本面板。
 */
object MapKeyUi {
    private const val TEST_LAT = 31.2304
    private const val TEST_LNG = 121.4737

    fun show(activity: Activity, onChange: () -> Unit) {
        val ui = UiKit(activity)
        val body = ui.column().apply { setPadding(ui.dp(20), ui.dp(10), ui.dp(20), ui.dp(14)) }
        val scroll = ScrollView(activity).apply { addView(body) }

        ui.label(body, "高德地图 Key（选填）", 20f, ui.white, true)
        ui.space(body, 8)
        ui.label(body, "在高德开放平台创建「Android 平台」Key，并绑定下面的包名与签名 SHA-1。填写后车辆位置优先使用原生 3D 矢量地图、首页可显示街道地址；不填则使用免 Key 高清栅格地图。Key 只保存在本机，不上传，也不内置在 APK 中。", 12.5f, ui.secondary)
        ui.space(body, 12)

        val state = ui.text("", 12.5f, ui.white, true)
        body.addView(state); ui.space(body, 10)

        fun copy(value: String, label: String) {
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            runCatching { cm?.setPrimaryClip(ClipData.newPlainText(label, value)) }
            Toast.makeText(activity, "已复制$label", Toast.LENGTH_SHORT).show()
        }
        fun copyRow(label: String, value: String) {
            val row = ui.row().apply {
                background = ui.shape(ui.tileSurface, 12, ui.border)
                setPadding(ui.dp(12), ui.dp(9), ui.dp(8), ui.dp(9))
            }
            ui.label(row, label, 11.5f, ui.secondary)
            ui.gap(row, 8)
            ui.weighted(row, ui.text(value, 11.5f, ui.white, true).apply { maxLines = 1; isSingleLine = true })
            val cp = ui.text("复制", 12f, ui.mint, true).apply {
                setPadding(ui.dp(10), ui.dp(5), ui.dp(6), ui.dp(5))
                ui.interactive(this, true) { copy(value, label) }
            }
            row.addView(cp)
            body.addView(row); ui.space(body, 6)
        }
        val pkg = activity.packageName
        copyRow("包名", pkg)
        val sha1 = AmapKey.signingSha1(activity)
        if (sha1.isNotBlank()) copyRow("SHA-1", sha1)
        ui.space(body, 6)

        val input = EditText(activity).apply {
            hint = "粘贴高德 Android Key"
            setSingleLine()
            setText(AmapKey.saved(activity))
            setTextColor(ui.white); setHintTextColor(ui.secondary)
            textSize = 14f
            filters = arrayOf(InputFilter.LengthFilter(128))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            background = ui.shape(ui.tileSurface, 12, ui.border)
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
        }
        body.addView(input); ui.space(body, 8)

        val status = ui.text("", 12f, ui.secondary).apply { maxLines = 4 }
        body.addView(status)

        fun setStatus(msg: String, color: Int = ui.secondary) {
            status.text = msg; status.setTextColor(color)
        }

        fun refreshState() {
            val key = AmapKey.current(activity)
            state.text = when {
                key.isBlank() -> "当前：未填写 · 使用免 Key 高清栅格地图，首页位置条只显示经纬度"
                AmapKey.saved(activity).isNotBlank() -> "当前：已填写（···${key.takeLast(4)}）· 原生 3D 矢量地图 · 地址解析${if (AmapKey.geocodeAllowed(activity)) "已开启" else "未开启"}"
                else -> "当前：构建时已配置 Key（···${key.takeLast(4)}）"
            }
        }

        var geoButton: android.widget.TextView? = null
        fun refreshGeoButton() {
            geoButton?.text = if (AmapKey.geocodeAllowed(activity)) "关闭首页地址解析" else "开启首页地址解析（车辆坐标会发送给高德）"
        }

        fun validate() {
            val key = AmapKey.current(activity)
            if (key.isBlank()) { setStatus("未填写 Key，无需验证。"); return }
            if (!AmapKey.geocodeAllowed(activity)) { setStatus("Key 已保存；未开启地址解析时不会联网验证。", ui.secondary); return }
            setStatus("正在验证 Key…")
            Thread {
                var msg = ""; var bad = false; var ok = false
                try {
                    val addr = HomeLocationStore.reverseGeocode(activity.applicationContext, TEST_LAT, TEST_LNG)
                    msg = "Key 可用：地址解析正常（示例：${addr.ifBlank { "上海市浦东新区" }}）"; ok = true
                } catch (e: GeocodeKeyException) {
                    bad = true
                    msg = "Key 可能无效：请确认是高德「Android 平台」Key，且已绑定上面的包名与签名 SHA-1。"
                } catch (e: Exception) {
                    msg = "暂时无法验证（${e.message ?: "网络问题"}），稍后会自动重试。"
                }
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    setStatus(msg, if (ok) ui.ready else if (bad) ui.orange else ui.secondary)
                }
            }.start()
        }

        fun saveKey() {
            val raw = input.text.toString().trim()
            if (raw.isEmpty()) { setStatus("请填写 Key；要停用请点下方「恢复免 Key 地图」。", ui.orange); return }
            if (!AmapKey.validFormat(raw)) { setStatus("Key 格式不正确：应为 16–128 位字母或数字。", ui.orange); return }
            if (!AmapKey.save(activity, raw)) { setStatus("保存失败，请重试。", ui.orange); return }
            refreshState(); refreshGeoButton()
            setStatus("已保存。", ui.ready)
            onChange()
            if (AmapKey.geocodeAllowed(activity)) validate()
            else setStatus("已保存并启用原生地图。开启下方「首页地址解析」后可显示街道地址。", ui.ready)
        }

        body.addView(ui.action("保存并启用", true) { saveKey() })
        ui.space(body, 12)

        ui.label(body, "首页地址解析（可选）", 13f, ui.white, true); ui.space(body, 4)
        ui.label(body, "开启后，首页刷新时会把车辆坐标发送给高德换取文字地址（每 10 分钟最多一次，结果缓存在本机）。不申请手机定位权限。", 11.5f, ui.secondary)
        ui.space(body, 6)
        geoButton = ui.action("开启首页地址解析（车辆坐标会发送给高德）", false) {
            if (AmapKey.current(activity).isBlank()) { setStatus("请先填写并保存高德 Key。", ui.orange); return@action }
            val next = !AmapKey.geocodeAllowed(activity)
            AmapKey.setGeocodeAllowed(activity, next)
            refreshGeoButton(); refreshState()
            if (next) { onChange(); validate() } else { setStatus("已关闭地址解析；首页位置条只显示经纬度。"); onChange() }
        }
        body.addView(geoButton); ui.space(body, 4)
        refreshGeoButton()
        body.addView(ui.action("验证 Key") { validate() })
        ui.space(body, 10)
        body.addView(ui.action("恢复免 Key 地图") {
            AmapKey.clear(activity)
            input.setText("")
            refreshState(); refreshGeoButton()
            setStatus("已清除本机 Key 与地址解析开关，地图回退免 Key 高清栅格底图。", ui.secondary)
            onChange()
        })
        ui.space(body, 10)
        ui.label(body, "未填写 Key 或 Key 无效时不影响其他功能。地图页仍会在首次进入时单独征求地图服务同意。", 11f, ui.secondary)
        refreshState()

        val dialog = AlertDialog.Builder(activity)
            .setView(scroll)
            .setPositiveButton("完成", null)
            .setOnDismissListener { onChange() }
            .create()
        dialog.show()
        // 与应用内明暗主题一致：默认 Material 对话框背景固定深色，浅色主题下文字会看不清。
        runCatching { dialog.window?.setBackgroundDrawable(ui.shape(ui.card, 20)) }
    }
}
