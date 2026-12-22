package io.github.cherycontrol.jetourble

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 钥匙材料本地加密存储（Android Keystore AES-GCM），材料由服务端 `/vk` 下发，不写死进 APK。
 */
class SecurePrefs(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("jetour_ble_secure", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
        }.generateKey()
    }

    @Synchronized
    fun read(name: String): String? {
        val value = prefs.getString(name, null) ?: return null
        return try {
            val bytes = Base64.decode(value, Base64.NO_WRAP)
            if (bytes.size <= 28) return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            cipher.updateAAD(name.toByteArray())
            String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }

    @Synchronized
    fun write(name: String, value: String?) {
        val edit = prefs.edit()
        if (value == null) {
            edit.remove(name).commit()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(name.toByteArray())
        val enc = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        edit.putString(name, Base64.encodeToString(enc, Base64.NO_WRAP)).commit()
    }

    /** 读取已保存的钥匙材料；缺失或字段不全时返回 null。 */
    fun material(): KeyMaterialEx? {
        val raw = read(KEY_MATERIAL) ?: return null
        return try {
            val o = JSONObject(raw)
            val m = VckProto.KeyMaterial(
                vckKeyHex = o.optString("vckKey"),
                dfHex = o.optString("df"),
                eDFHex = o.optString("eDF"),
                vckinfoHex = o.optString("vckinfo"),
                vin = o.optString("vin")
            )
            if (m.vckKeyHex.length != 64 || m.dfHex.length != 64 || m.eDFHex.length != 64 || m.vckinfoHex.isEmpty()) return null
            KeyMaterialEx(m, o.optString("keyId"), o.optString("bleName"), o.optString("bleMac"))
        } catch (_: Throwable) {
            null
        }
    }

    fun saveMaterial(json: JSONObject) {
        val o = JSONObject()
        o.put("keyId", json.optString("keyId"))
        o.put("vin", json.optString("vin"))
        o.put("vckKey", json.optString("vckKey"))
        o.put("df", json.optString("df"))
        o.put("eDF", json.optString("eDF"))
        o.put("vckinfo", json.optString("vckinfo"))
        if (json.has("bleName")) o.put("bleName", json.optString("bleName"))
        if (json.has("bleMac")) o.put("bleMac", json.optString("bleMac"))
        write(KEY_MATERIAL, o.toString())
    }

    /** 清除本机保存的钥匙材料。 */
    fun clearMaterial() {
        write(KEY_MATERIAL, null)
    }

    data class KeyMaterialEx(
        val material: VckProto.KeyMaterial,
        val keyId: String,
        val bleName: String,
        val bleMac: String
    )

    companion object {
        private const val ALIAS = "jetour_ble_material_v1"
        private const val KEY_MATERIAL = "material"
    }
}

/** 非敏感配置：服务端地址/令牌、无感阈值、开关。 */
class BleConfig(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("jetour_ble_cfg", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = p.getString("serverUrl", "") ?: ""
        set(v) { p.edit().putString("serverUrl", v.trim().trimEnd('/')).apply() }

    var token: String
        get() = p.getString("token", "") ?: ""
        set(v) { p.edit().putString("token", v.trim()).apply() }

    var vin: String
        get() = p.getString("vin", "") ?: ""
        set(v) { p.edit().putString("vin", v.trim().uppercase()).apply() }

    /**
     * 车机蓝牙广播名（完整名称或前缀，例如车机 BLE 广播名的前 3 位）。留空时使用钥匙材料中的 bleName；
     * 每辆车的广播名可能不同，不能依赖硬编码前缀。
     */
    var bleName: String
        get() = p.getString("bleName", "") ?: ""
        set(v) { p.edit().putString("bleName", v.trim().uppercase()).apply() }

    /** 车机蓝牙 MAC（可选）。填写后低功耗待机可用硬件地址过滤与 autoConnect；留空时用材料中的 bleMac。 */
    var bleMac: String
        get() = p.getString("bleMac", "") ?: ""
        set(v) { p.edit().putString("bleMac", v.trim().uppercase()).apply() }

    /** 走近自动解锁（默认关，需用户主动开启）。 */
    var autoUnlock: Boolean
        get() = p.getBoolean("autoUnlock", false)
        set(v) { p.edit().putBoolean("autoUnlock", v).apply() }

    /** 远离自动上锁（默认关；需开启自动解锁后配合使用）。 */
    var autoLock: Boolean
        get() = p.getBoolean("autoLock", false)
        set(v) { p.edit().putBoolean("autoLock", v).apply() }

    /** 走近阈值（RSSI 约 0.8 秒快均值 ≥ 该值且连续 2 个样本确认判定为走近；默认 -74，早点触发解锁）。 */
    var nearRssi: Int
        get() = p.getInt("nearRssi", DEFAULT_NEAR)
        set(v) { p.edit().putInt("nearRssi", v.coerceIn(-90, -40)).apply() }

    /** 远离阈值（RSSI 截尾均值 ≤ 该值且连续确认 2 次判定为远离；默认 -84，避免在车旁误上锁）。 */
    var farRssi: Int
        get() = p.getInt("farRssi", DEFAULT_FAR)
        set(v) { p.edit().putInt("farRssi", v.coerceIn(-100, -55)).apply() }

    /**
     * 默认阈值迁移（用户自定义过的值不动）：
     * rev0 旧默认 -62/-80；rev1 默认 -68/-84；rev2（0.6.3）走近默认放宽到 -74，远阈值保持 -84。
     */
    fun migrate() {
        val rev = p.getInt("tuneRev", 0)
        if (rev >= 2) return
        val e = p.edit()
        val near = p.getInt("nearRssi", OLD_NEAR)
        if (rev == 0) {
            // 旧版默认 -62 或 v1 默认 -68 → 新的默认 -74
            if (near == OLD_NEAR || near == LEGACY_NEAR) e.putInt("nearRssi", DEFAULT_NEAR)
            if (p.getInt("farRssi", OLD_FAR) == OLD_FAR) e.putInt("farRssi", DEFAULT_FAR)
        } else if (near == LEGACY_NEAR) {
            e.putInt("nearRssi", DEFAULT_NEAR)
        }
        e.putInt("tuneRev", 2).apply()
    }

    companion object {
        const val OLD_NEAR = -62
        const val LEGACY_NEAR = -68
        const val OLD_FAR = -80
        const val DEFAULT_NEAR = -74
        const val DEFAULT_FAR = -84
    }

    /** 自动上锁/解锁命令冷却（秒）。 */
    var autoCooldownSec: Int
        get() = p.getInt("autoCooldownSec", 12)
        set(v) { p.edit().putInt("autoCooldownSec", v.coerceIn(5, 120)).apply() }

    /** 启动 App 前台服务后自动扫描连接。 */
    var autoConnect: Boolean
        get() = p.getBoolean("autoConnect", true)
        set(v) { p.edit().putBoolean("autoConnect", v).apply() }

    /** 无感开关总闸。 */
    var autoEnabled: Boolean
        get() = p.getBoolean("autoEnabled", false)
        set(v) { p.edit().putBoolean("autoEnabled", v).apply() }
}
