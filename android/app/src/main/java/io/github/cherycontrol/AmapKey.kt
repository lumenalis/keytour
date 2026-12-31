package io.github.cherycontrol

import android.content.Context
import android.content.pm.PackageManager
import com.amap.api.maps.MapsInitializer
import com.amap.api.services.core.ServiceSettings
import java.security.MessageDigest

/**
 * 用户自填的高德 Android Key：
 * - 不内置、不上传，只保存在本机 SharedPreferences；
 * - 选填：未填写时地图自动回退免 Key 高清栅格底图，首页位置条只显示经纬度；
 * - 保存后运行时注入地图 SDK（MapsInitializer.setApiKey）与搜索 SDK（ServiceSettings.setApiKey），无需重新打包。
 */
object AmapKey {
    private const val PREFS = "amap_key"
    private const val KEY = "android"
    private val FORMAT = Regex("[A-Za-z0-9]{16,128}")

    /** 用户在 App 内填写的 Key（已去空白）。 */
    fun saved(c: Context): String = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty().trim()

    /** 构建期通过 CHERY_AMAP_ANDROID_KEY / maps.properties 注入的 Key；公开包为空。 */
    fun bundled(c: Context): String = runCatching { c.getString(R.string.amap_android_key).trim() }.getOrDefault("")

    /** 实际生效的 Key：用户自填优先，其次构建期注入。 */
    fun current(c: Context): String = saved(c).ifBlank { bundled(c) }

    fun validFormat(value: String): Boolean = FORMAT.matches(value.trim())

    /** 保存用户 Key；空字符串表示清除。格式非法时不保存并返回 false。 */
    fun save(c: Context, value: String): Boolean {
        val clean = value.trim()
        if (clean.isNotEmpty() && !validFormat(clean)) return false
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ok = if (clean.isEmpty()) prefs.edit().remove(KEY).commit() else prefs.edit().putString(KEY, clean).commit()
        if (ok) install(c)
        return ok
    }

    fun clear(c: Context) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).commit()
        revokeGeocode(c)
    }

    /** 运行时注入 Key（不改变隐私同意状态）。 */
    @Synchronized
    fun install(c: Context) {
        val key = current(c)
        if (key.isBlank()) return
        runCatching { MapsInitializer.setApiKey(key) }
        runCatching { ServiceSettings.getInstance().setApiKey(key) }
    }

    /** 地图服务隐私同意（由地图页在用户同意后调用）。 */
    fun consentMapSdk(c: Context) {
        runCatching { MapsInitializer.updatePrivacyShow(c, true, true); MapsInitializer.updatePrivacyAgree(c, true) }
        install(c)
    }

    /** 首页地址解析（逆地理编码）是否已征得用户同意：车辆坐标会发送给高德换取文字地址。 */
    fun geocodeAllowed(c: Context): Boolean =
        c.getSharedPreferences("map_privacy", Context.MODE_PRIVATE).getBoolean(GEOCODE_CONSENT, false)

    fun setGeocodeAllowed(c: Context, allowed: Boolean) {
        c.getSharedPreferences("map_privacy", Context.MODE_PRIVATE).edit().putBoolean(GEOCODE_CONSENT, allowed).commit()
    }

    fun revokeGeocode(c: Context) {
        c.getSharedPreferences("map_privacy", Context.MODE_PRIVATE).edit().putBoolean(GEOCODE_CONSENT, false).commit()
    }

    private const val GEOCODE_CONSENT = "geocode_v1"

    /** 供设置页展示与复制：当前安装包签名证书 SHA-1，按高德开放平台要求输出大写、冒号分隔（如 1A:3A:38:…）。 */
    @Suppress("DEPRECATION")
    fun signingSha1(c: Context): String = runCatching {
        val pm = c.packageManager
        val bytes = if (android.os.Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            (info.signingInfo?.apkContentsSigners ?: info.signingInfo?.signingCertificateHistory)?.firstOrNull()?.toByteArray()
        } else {
            pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()?.toByteArray()
        } ?: return@runCatching ""
        MessageDigest.getInstance("SHA-1").digest(bytes).joinToString(":") { "%02X".format(it) }
    }.getOrDefault("")
}
