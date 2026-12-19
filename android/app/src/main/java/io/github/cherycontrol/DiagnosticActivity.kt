package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.content.Intent
import android.graphics.Color
import android.view.WindowInsets
import android.widget.*
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

class DiagnosticActivity: Activity() {
    private var exportRedacted: Boolean?=null
    private lateinit var status: TextView
    private val prefs by lazy { getSharedPreferences("diagnostics",MODE_PRIVATE) }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state); DiagnosticLog.initialize(this)
        if(state?.containsKey("export_redacted")==true) exportRedacted=state.getBoolean("export_redacted")
        val ui=UiKit(this)
        val layout=ui.column().apply {setPadding(ui.dp(20),ui.dp(16),ui.dp(20),ui.dp(28))}
        val scroll=ScrollView(this).apply {setBackgroundColor(ui.bg);addView(layout)}
        setContentView(scroll);ui.fitSystemBars(this,scroll)
        fun label(value: String,size: Float=14f): TextView = ui.label(layout,value,size,ui.secondary).also {ui.space(layout,16)}
        fun button(value: String,action: ()->Unit) {layout.addView(ui.action(value,click=action));ui.space(layout,10)}
        val header=ui.row();header.addView(ui.iconButton(R.drawable.ic_back,"返回设置") {finish()});ui.gap(header,14);header.addView(ui.text("诊断模式与日志",23f,ui.white,true));layout.addView(header);ui.space(layout,24)
        layout.addView(Switch(this).apply {
            text="诊断模式";setPadding(ui.dp(14),ui.dp(14),ui.dp(14),ui.dp(14));background=ui.shape();thumbTintList=android.content.res.ColorStateList.valueOf(ui.mint);isChecked=prefs.getBoolean("enabled",false)
            setOnCheckedChangeListener { _,enabled -> prefs.edit().putBoolean("enabled",enabled).apply();DiagnosticLog.current?.record("diagnostics.configuration",org.json.JSONObject().put("enabled",enabled));status.text=DiagnosticLog.current?.status() }
        })
        var resetting=false
        layout.addView(Switch(this).apply {
            text="日志脱敏";setPadding(ui.dp(14),ui.dp(14),ui.dp(14),ui.dp(14));background=ui.shape();thumbTintList=android.content.res.ColorStateList.valueOf(ui.mint);isChecked=prefs.getBoolean("redacts",true)
            setOnCheckedChangeListener { _,redacts ->
                if(!resetting) {
                    if(redacts) prefs.edit().putBoolean("redacts",true).apply()
                    else AlertDialog.Builder(this@DiagnosticActivity).setTitle("关闭日志脱敏？")
                        .setMessage("未脱敏日志可能包含可访问账号的令牌、身份和车辆位置。请只分享给可信人员；输入框的明文密码不会额外记录。")
                        .setPositiveButton("关闭脱敏") { _,_ -> prefs.edit().putBoolean("redacts",false).apply() }
                        .setNegativeButton("取消") { _,_ -> resetting=true;isChecked=true;resetting=false }
                        .setOnCancelListener { resetting=true;isChecked=true;resetting=false }.show()
                }
            }
        })
        label("默认关闭，日志仅保存在本机，不自动上传。开启后记录接口请求与响应、响应头、状态与耗时、车控触发、票据和回执，以及更新请求。不会因诊断模式重发请求。")
        label("默认隐藏认证凭证、手机号、身份 / 设备字段及坐标，VIN 只保留尾号。加密请求尽可能解析；单条超过 128 KB、二进制安装包仅记摘要。最多约 2 MB × 3 个文件。历史已脱敏内容无法还原。")
        status=label(DiagnosticLog.current!!.status())
        button("导出脱敏日志") { chooseExport(true) }
        button("导出未脱敏日志") {
            AlertDialog.Builder(this).setTitle("导出未脱敏日志？").setMessage("可能包含登录令牌和车辆隐私。仅导出已有记录，先前脱敏内容不能恢复。")
                .setPositiveButton("继续") { _,_ -> chooseExport(false) }.setNegativeButton("取消",null).show()
        }
        label("日志通过系统文件选择器保存后可自行分享；导出脱敏日志会再次处理历史未脱敏记录。")
        button("清空本机日志") { AlertDialog.Builder(this).setTitle("清空本机诊断日志？").setPositiveButton("清空") { _,_ ->
            try { DiagnosticLog.current?.clear();status.text=DiagnosticLog.current?.status() } catch(_: Exception) { Toast.makeText(this,"清空失败",Toast.LENGTH_SHORT).show() }
        }.setNegativeButton("取消",null).show() }
    }
    private fun chooseExport(redacted: Boolean) {
        exportRedacted=redacted
        try { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE);type="application/octet-stream";putExtra(Intent.EXTRA_TITLE,"Chery-${if(redacted) "redacted" else "RAW"}.jsonl")
        },201) } catch(_: android.content.ActivityNotFoundException) { exportRedacted=null;Toast.makeText(this,"未找到系统文件应用",Toast.LENGTH_SHORT).show() }
    }
    override fun onSaveInstanceState(out: Bundle) { exportRedacted?.let { out.putBoolean("export_redacted",it) };super.onSaveInstanceState(out) }
    @Deprecated("Legacy activity result API")
    override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=201) return
        val redacted=exportRedacted;exportRedacted=null
        val uri=data?.data
        if(resultCode!=RESULT_OK || redacted==null || uri==null) return
        val executor=Executors.newSingleThreadExecutor()
        executor.execute {
            val snapshot=File(cacheDir,"diagnostic-${UUID.randomUUID()}.jsonl")
            val success=try {
                DiagnosticLog.current!!.export(snapshot,redacted)
                val output=contentResolver.openOutputStream(uri) ?: error("No destination")
                output.use { target -> snapshot.inputStream().use { it.copyTo(target) } };true
            } catch(_: Exception) { false } finally { snapshot.delete() }
            runOnUiThread { if(!isDestroyed && !isFinishing) Toast.makeText(this,if(success) "日志已导出" else "导出失败，请重试",Toast.LENGTH_LONG).show() }
        };executor.shutdown()
    }
}
