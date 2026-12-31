package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast

/**
 * 「地图与位置」设置面板：一个入口同时管理
 * ① 高德地图 Key（选填、本机保存、验证与清除）与 ② 首页地址解析开关（未填 Key 时置灰）。
 * 地图页超时提示也复用本面板。
 */
object MapKeyUi {
    private const val TEST_LAT = 31.2304
    private const val TEST_LNG = 121.4737
    private const val PRIVACY_URL = "https://lbs.amap.com/pages/privacy/"

    fun show(activity: Activity, onChange: () -> Unit) {
        val ui = UiKit(activity)
        val body = ui.column().apply { setPadding(ui.dp(20), ui.dp(14), ui.dp(20), ui.dp(16)) }
        val scroll = ScrollView(activity).apply { addView(body) }

        ui.label(body, "地图与位置", 20f, ui.white, true)
        ui.space(body, 10)

        val stateCard = ui.panel(11, ui.tileSurface, 14)
        val state = ui.label(stateCard, "", 12.5f, ui.white, true)
        ui.space(stateCard, 4)
        val homeBar = ui.label(stateCard, "", 11.5f, ui.secondary)
        body.addView(stateCard)
        ui.space(body, 14)

        ui.label(body, "① 高德地图 Key（选填）", 13.5f, ui.white, true)
        ui.space(body, 4)
        ui.label(body, "在高德开放平台创建「Android 平台」Key，并绑定下面的包名与签名 SHA-1。填写后车辆位置优先使用原生 3D 矢量地图、首页可显示街道地址；不填则使用免 Key 高清栅格地图。Key 只保存在本机，不上传，也不内置在 APK 中。", 12f, ui.secondary)
        ui.space(body, 10)

        fun copy(value: String, label: String) {
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            runCatching { cm?.setPrimaryClip(ClipData.newPlainText(label, value)) }
            Toast.makeText(activity, "已复制$label", Toast.LENGTH_SHORT).show()
        }
        fun copyRow(label: String, value: String, wrap: Boolean = false) {
            val row = ui.row().apply {
                background = ui.shape(ui.tileSurface, 12, ui.border)
                setPadding(ui.dp(12), ui.dp(9), ui.dp(8), ui.dp(9))
            }
            ui.label(row, label, 11.5f, ui.secondary)
            ui.gap(row, 8)
            // ui.text 不挂载父容器，交给 ui.weighted 以 weight=1 添加。
            ui.weighted(row, ui.text(value, if (wrap) 10.5f else 11.5f, ui.white, true).apply {
                if (wrap) { maxLines = 2; isSingleLine = false } else { maxLines = 1; isSingleLine = true }
            })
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
        if (sha1.isNotBlank()) copyRow("SHA-1", sha1, wrap = true)
        ui.space(body, 4)
        ui.label(body, "签名 SHA-1 已按高德要求的大写、冒号分隔格式给出（如 1A:3A:38:…），点「复制」后直接粘贴到高德即可；高德若要求「发布版安全码 SHA1」也填这一串。", 11f, ui.secondary)
        ui.space(body, 8)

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

        val geoSwitch = Switch(activity).apply {
            text = ""
            contentDescription = "首页地址解析"
            thumbTintList = ColorStateList.valueOf(ui.mint)
            setPadding(0, 0, 0, 0)
        }
        val geoNote = ui.text("", 11.5f, ui.secondary).apply { maxLines = 6 }
        val clearLink = ui.text("恢复免 Key 地图", 12f, ui.mint, true).apply {
            setPadding(ui.dp(8), ui.dp(6), ui.dp(4), ui.dp(6))
        }
        val guideToggle = ui.text("如何申请？3 步说明 ›", 12f, ui.mint, true).apply {
            setPadding(ui.dp(4), ui.dp(6), ui.dp(8), ui.dp(6))
        }
        val guide = ui.column().apply {
            background = ui.shape(ui.tileSurface, 12, ui.border)
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            visibility = View.GONE
        }

        fun validate() {
            val key = AmapKey.current(activity)
            if (key.isBlank()) { setStatus("未填写 Key，无需验证。"); return }
            if (!AmapKey.geocodeAllowed(activity)) { setStatus("Key 已保存；未开启「② 首页地址解析」时不会联网验证。", ui.secondary); return }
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

        fun refreshGeoUi() {
            val key = AmapKey.current(activity)
            val savedKey = AmapKey.saved(activity)
            val available = key.isNotBlank()
            val geocodeOn = AmapKey.geocodeAllowed(activity) && available
            state.text = when {
                !available -> "当前：未填写 Key · 使用免 Key 高清栅格地图"
                savedKey.isNotBlank() -> "当前：已填写（···${key.takeLast(4)}）· 原生 3D 矢量地图 · 地址解析${if (geocodeOn) "已开启" else "未开启"}"
                else -> "当前：构建时已配置（···${key.takeLast(4)}）· 原生 3D 矢量地图 · 地址解析${if (geocodeOn) "已开启" else "未开启"}"
            }
            homeBar.text = "首页位置条：${if (geocodeOn) "显示街道地址" else "只显示经纬度"}"
            geoSwitch.setOnCheckedChangeListener(null)
            geoSwitch.isChecked = geocodeOn
            geoSwitch.isEnabled = available
            geoSwitch.alpha = if (available) 1f else .38f
            geoSwitch.setOnCheckedChangeListener { _, checked ->
                if (AmapKey.current(activity).isBlank()) {
                    refreshGeoUi()
                    setStatus("请先填写并保存高德 Key，再开启首页地址解析。", ui.orange)
                    return@setOnCheckedChangeListener
                }
                AmapKey.setGeocodeAllowed(activity, checked)
                refreshGeoUi()
                if (checked) {
                    setStatus("正在验证 Key…")
                    onChange()
                    validate()
                } else {
                    setStatus("已关闭首页地址解析；首页位置条只显示经纬度，原生地图不受影响。")
                    onChange()
                }
            }
            geoNote.text = when {
                !available -> "先填写并保存高德 Key 后可开启。开启后，刷新首页时会把车辆坐标发送给高德换取文字地址（每 10 分钟最多一次，结果只缓存在本机）；关闭时首页位置条只显示经纬度。"
                geocodeOn -> "已开启。车辆坐标会发送给高德换取文字地址，每 10 分钟最多一次，只缓存在本机；关闭后首页只显示经纬度，原生地图不受影响。"
                else -> "已关闭。首页位置条只显示经纬度；开启后会把车辆坐标发送给高德换取文字地址（每 10 分钟最多一次，只缓存在本机）。"
            }
            clearLink.text = if (savedKey.isNotBlank()) "清除本机 Key" else "恢复免 Key 地图"
            clearLink.isEnabled = savedKey.isNotBlank() || AmapKey.geocodeAllowed(activity)
            clearLink.alpha = if (clearLink.isEnabled) 1f else .42f
        }

        fun saveKey() {
            val raw = input.text.toString().trim()
            if (raw.isEmpty()) { setStatus("请填写 Key；要停用请点下方「恢复免 Key 地图」。", ui.orange); return }
            if (!AmapKey.validFormat(raw)) { setStatus("Key 格式不正确：应为 16–128 位字母或数字。", ui.orange); return }
            if (!AmapKey.save(activity, raw)) { setStatus("保存失败，请重试。", ui.orange); return }
            refreshGeoUi()
            setStatus("已保存。", ui.ready)
            onChange()
            if (AmapKey.geocodeAllowed(activity)) validate()
            else setStatus("已保存并启用原生地图。开启「② 首页地址解析」后可显示街道地址。", ui.ready)
        }

        fun clearKey() {
            AmapKey.clear(activity)
            input.setText("")
            refreshGeoUi()
            setStatus("已清除本机 Key 与地址解析开关，地图回退免 Key 高清栅格底图。", ui.secondary)
            onChange()
        }

        val buttons = ui.row()
        ui.weighted(buttons, ui.action("保存并启用", true) { saveKey() })
        ui.gap(buttons, 10)
        ui.weighted(buttons, ui.action("验证 Key") { validate() })
        body.addView(buttons)
        ui.space(body, 8)

        val linkRow = ui.row().apply { setPadding(ui.dp(2), ui.dp(2), ui.dp(2), ui.dp(2)) }
        ui.weighted(linkRow, guideToggle)
        linkRow.addView(clearLink)
        body.addView(linkRow); ui.space(body, 4)

        ui.label(guide, "1. 打开高德开放平台（console.amap.com）→ 控制台 → 应用管理 → 我的应用，新建应用并添加 Key，平台选择「Android 平台」。", 11.5f, ui.secondary); ui.space(guide, 5)
        ui.label(guide, "2. 按提示填写上面的包名与签名 SHA-1（已带冒号，点「复制」直接粘贴），提交后复制生成的 Key。", 11.5f, ui.secondary); ui.space(guide, 5)
        ui.label(guide, "3. 粘贴到上面的输入框，点「保存并启用」；再点「验证 Key」确认可用。", 11.5f, ui.secondary)
        body.addView(guide); ui.space(body, 4)

        ui.line(body)
        ui.space(body, 12)
        val geoRow = ui.row().apply {
            background = ui.shape(ui.tileSurface, 12, ui.border)
            setPadding(ui.dp(14), ui.dp(8), ui.dp(10), ui.dp(8))
        }
        // ui.text 不挂载父容器，交给 ui.weighted 以 weight=1 添加。
        ui.weighted(geoRow, ui.text("② 首页地址解析", 13.5f, ui.white, true))
        geoRow.addView(geoSwitch)
        body.addView(geoRow); ui.space(body, 8)
        body.addView(geoNote)

        ui.space(body, 14)
        val footer = ui.row()
        val privacy = ui.text("高德开放平台隐私政策 ›", 11.5f, ui.secondary).apply { setPadding(0, ui.dp(6), ui.dp(8), ui.dp(6)) }
        ui.interactive(privacy) {
            runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL))) }
                .onFailure { Toast.makeText(activity, "无法打开浏览器，请访问 lbs.amap.com", Toast.LENGTH_SHORT).show() }
        }
        footer.addView(privacy)
        ui.weighted(footer, View(activity))
        body.addView(footer)
        ui.space(body, 4)
        ui.label(body, "未填写 Key 或 Key 无效时不影响其他功能。地图页仍会在首次进入时单独征求地图服务同意。", 11f, ui.secondary)

        ui.interactive(guideToggle) {
            val show = guide.visibility != View.VISIBLE
            guide.visibility = if (show) View.VISIBLE else View.GONE
            guideToggle.text = if (show) "收起申请说明" else "如何申请？3 步说明 ›"
        }
        ui.interactive(clearLink, true) { clearKey() }
        refreshGeoUi()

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
