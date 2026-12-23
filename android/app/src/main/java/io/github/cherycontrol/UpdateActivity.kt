package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/** 版本与更新：检查更新 → 下载加密包 → 本机解密校验 → 调用系统安装器。 */
class UpdateActivity : Activity() {
    private val ui by lazy { UiKit(this) }
    private val executor = Executors.newSingleThreadExecutor()
    private var client: UpdateClient? = null
    private var offer: UpdateOffer? = null
    private var working = false
    private var checking = false
    private var status = ""
    private var statusError = false
    private var progress = -1
    private var verified: File? = null
    private var handedToInstaller = false
    private lateinit var directory: File
    private lateinit var scroll: ScrollView
    private var statusView: TextView? = null
    private var progressBar: ProgressBar? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val base = File(cacheDir, "app-updates").apply { mkdirs() }
        base.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 7 * 86400000L }?.forEach { runCatching { it.deleteRecursively() } }
        directory = File(base, UUID.randomUUID().toString()).apply { mkdirs() }
        offer = UpdateCenter.bannerOffer(this) ?: UpdateCenter.available(this)
        render()
        startCheck()
    }

    private fun bundledNotes(version: String): String = runCatching {
        assets.open("release-notes-$version.txt").bufferedReader().use { it.readText() }.trim()
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "本版本暂无内置更新说明。"

    private fun render() {
        val y = if (::scroll.isInitialized) scroll.scrollY else 0
        val body = ui.column().apply { setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(28)) }
        val view = ScrollView(this).apply { setBackgroundColor(ui.bg); addView(body) }
        scroll = view
        setContentView(view); ui.fitSystemBars(this, view)

        val head = ui.row()
        head.addView(ui.iconButton(R.drawable.ic_back, "返回") { finish() })
        ui.gap(head, 12)
        head.addView(ui.text("版本与更新", 23f, ui.white, true))
        body.addView(head); ui.space(body, 20)

        val currentName = UpdateCenter.currentVersion(this).ifBlank { "未知" }
        val current = ui.panel(18)
        ui.label(current, "当前版本", 12f, ui.secondary); ui.space(current, 8)
        ui.label(current, currentName, 30f, ui.white, true); ui.space(current, 6)
        ui.label(current, "构建 ${UpdateCenter.currentCode(this)} · 通用版", 12f, ui.secondary)
        body.addView(current); ui.space(body, 14)

        val quick = ui.row()
        if (offer != null && !working) {
            val hasVerified = verified != null
            ui.weighted(quick, ui.action(if (hasVerified) "安装更新" else "下载并安装更新", true, true) { if (hasVerified) installVerified() else downloadAndInstall() })
            ui.gap(quick, 8)
        }
        ui.weighted(quick, ui.action(if (working) "检查中…" else "检查更新", offer == null && !working, !working) { startCheck(fromUser = true) })
        body.addView(quick); ui.space(body, 14)

        val notes = ui.panel(18)
        ui.label(notes, "本版内容 · $currentName", 15f, ui.white, true); ui.space(notes, 10)
        ui.label(notes, bundledNotes(currentName), 13.5f, ui.secondary)
        body.addView(notes); ui.space(body, 14)

        offer?.let { o ->
            val panel = ui.panel(18, ui.accentSurface, 18)
            val titleRow = ui.row()
            val col = ui.column()
            ui.label(col, "新版本 ${o.versionName}", 18f, ui.white, true); ui.space(col, 4)
            ui.label(col, "构建 ${o.versionCode} · ${"%.2f".format(o.size / 1048576.0)} MB", 12f, ui.secondary)
            ui.weighted(titleRow, col)
            titleRow.addView(ui.pill("可更新", ui.mint))
            panel.addView(titleRow)
            if (o.notes.isNotBlank()) {
                ui.space(panel, 12); ui.line(panel); ui.space(panel, 12)
                ui.label(panel, o.notes, 13.5f, ui.white)
            }
            body.addView(panel); ui.space(body, 14)
        }

        val color = if (statusError) ui.red else if (offer != null) ui.mint else ui.secondary
        statusView = ui.text(status, 13.5f, color).also { body.addView(it) }
        ui.space(body, 10)
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = this@UpdateActivity.progress.coerceAtLeast(0)
            visibility = if (working) View.VISIBLE else View.GONE
            isIndeterminate = working && (checking || progress < 0)
            progressTintList = ColorStateList.valueOf(ui.mint)
        }
        body.addView(progressBar); ui.space(body, 14)

        val currentOffer = offer
        if (working && !checking) { body.addView(ui.action("取消", false, true) { cancelWork() }); ui.space(body, 10) }
        if (currentOffer != null && verified == null && !working) {
            val ignore = ui.text("忽略此版本（首页不再提示）", 13f, ui.secondary, true).apply {
                gravity = Gravity.CENTER; minHeight = ui.dp(44)
            }
            ui.interactive(ignore) {
                UpdateCenter.ignore(this@UpdateActivity, currentOffer.versionCode)
                status = "已忽略 ${currentOffer.versionName}，首页不再提示"; statusError = false
                render()
            }
            body.addView(ignore, LinearLayout.LayoutParams(-1, -2))
        }
        ui.space(body, 16)
        ui.label(body, "更新包存放在公开下载站，下载后在本机解密并校验 SHA-256、包名、版本号与签名，全部通过才会交给系统安装器。仅支持与当前应用签名一致的覆盖安装；安装时请保持车辆处于安全状态。", 12f, ui.secondary)
        view.post { view.scrollTo(0, y) }
    }

    private fun startCheck(fromUser: Boolean = false) {
        if (working) return
        val previousCode = offer?.versionCode
        working = true; checking = true; statusError = false; progress = -1
        status = "正在检查更新…"
        render()
        UpdateCenter.check(applicationContext, force = true) { fresh ->
            if (isFinishing || isDestroyed) return@check
            working = false; checking = false
            val error = UpdateCenter.lastError
            if (fresh != null) offer = fresh else if (error == null) offer = null
            status = when {
                fresh != null -> "发现新版本 ${fresh.versionName}"
                error != null -> error
                else -> "当前已是最新版本"
            }
            statusError = fresh == null && error != null
            render()
            if (fresh != null && (fromUser || previousCode != fresh.versionCode)) showOfferDialog(fresh)
        }
    }

    private fun showOfferDialog(o: UpdateOffer) {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this)
            .setTitle("发现新版本 v${o.versionName} · 本次更新内容")
            .setMessage(o.notes.ifBlank { "新版本 v${o.versionName} 已发布，可下载并安装。" })
            .setPositiveButton("下载并安装") { _, _ -> downloadAndInstall() }
            .setNegativeButton("稍后", null)
            .setNeutralButton("忽略此版本") { _, _ ->
                UpdateCenter.ignore(this, o.versionCode)
                offer = null; status = "已忽略 ${o.versionName}，首页不再提示"; statusError = false; render()
            }
            .show()
    }

    private fun cancelWork() {
        client?.cancel()
        status = "正在取消…"
        statusView?.text = status
    }

    private fun updateProgress() {
        val bar = progressBar ?: return
        if (progress < 0) return
        bar.visibility = View.VISIBLE; bar.isIndeterminate = false; bar.progress = progress
        statusView?.text = "正在下载更新包… $progress%"
    }

    private fun downloadAndInstall() {
        val target = offer ?: return
        if (working) return
        val task = UpdateClient(); client = task
        working = true; checking = false; statusError = false; progress = 0
        status = "正在下载更新包… 0%"
        render()
        executor.execute {
            var failure: Exception? = null
            try {
                val partial = File(directory, "download.part")
                task.download(target, partial) { pct ->
                    progress = pct
                    runOnUiThread { if (!isFinishing && !isDestroyed && working && client === task) updateProgress() }
                }
                runOnUiThread { if (!isFinishing && !isDestroyed) { status = "下载完成，正在校验安装包…"; progress = -1; render() } }
                UpdateVerifier.verify(this, partial, target)
                val apk = File(directory, "verified.apk")
                if (!partial.renameTo(apk)) { partial.copyTo(apk, overwrite = true); partial.delete() }
                verified = apk
            } catch (e: Exception) {
                failure = e
            }
            runOnUiThread {
                client = null
                if (isFinishing || isDestroyed) return@runOnUiThread
                working = false; progress = -1
                if (failure != null) {
                    verified = null
                    runCatching { File(directory, "download.part").delete() }
                    status = UpdateFeedback.message(failure); statusError = true
                    render()
                } else {
                    status = "校验通过，正在调起系统安装…"; statusError = false
                    render()
                    installVerified()
                }
            }
        }
    }

    private fun installVerified() {
        val file = verified ?: return
        val target = offer ?: return
        if (!packageManager.canRequestPackageInstalls()) {
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            }.onFailure { Toast.makeText(this, "请在系统设置中允许本应用安装未知应用", Toast.LENGTH_LONG).show() }
            status = "请允许本应用安装未知应用，返回后点击「安装更新」"; statusError = false
            render()
            return
        }
        try {
            UpdateVerifier.verify(this, file, target)
        } catch (e: Exception) {
            verified = null
            status = UpdateFeedback.message(e); statusError = true
            render()
            return
        }
        val uri = Uri.parse("content://$packageName.updates/${directory.name}/verified.apk")
        try {
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                clipData = ClipData.newRawUri("更新安装包", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            handedToInstaller = true
            status = "已交给系统安装器，请确认安装"; statusError = false
        } catch (e: Exception) {
            status = "未找到系统安装器，请重新检查更新"; statusError = true
        }
        render()
    }

    override fun onStop() {
        client?.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        client?.cancel()
        if (!handedToInstaller && ::directory.isInitialized) executor.execute { runCatching { directory.deleteRecursively() } }
        executor.shutdown()
        super.onDestroy()
    }
}
