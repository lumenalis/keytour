package io.github.cherycontrol

import io.github.cherycontrol.jetourble.VckProto
import org.json.JSONObject

/**
 * 本车蓝牙钥匙材料导入解析（纯本地计算，不联网、不打印密钥）。
 *
 * 支持三种用户自备 JSON：
 * 1) 已派生材料：vckKey / df / eDF / vckinfo（均为十六进制字符串）+ vin，可选 bleName / bleMac / keyId；
 * 2) 离线钥匙原始字段：sk / vck / eDF / cloudVckinfo（均为十六进制字符串）+ vin，由 VckProto 在本地派生；
 * 3) 官方云端 `getPullOfflineVk` 响应原样：sk / vck / eDF / vckinfo / key_id + vin（在本地按原始字段派生）。
 * 返回值可直接交给 SecurePrefs.saveMaterial 加密保存。
 */
object KeyMaterialImport {
    private val VIN_RE = Regex("[A-HJ-NPR-Z0-9]{17}")
    private val HEX_RE = Regex("[0-9a-fA-F]+")
    private val MAC_RE = Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")

    private fun hex(value: String): String = value.trim().lowercase()

    private fun requireHex(name: String, value: String, length: Int? = null): String {
        val v = hex(value)
        require(v.matches(HEX_RE) && v.length % 2 == 0) { "$name 需为十六进制字符串" }
        if (length != null) require(v.length == length) { "$name 需为 $length 位十六进制" }
        return v
    }

    fun parse(text: String, vinFallback: String): JSONObject {
        val raw = text.trim()
        require(raw.isNotEmpty()) { "请先粘贴材料 JSON" }
        val o = try { JSONObject(raw) } catch (_: Throwable) { throw IllegalArgumentException("不是有效的 JSON 文本") }
        val vin = o.optString("vin").ifBlank { vinFallback }.trim().uppercase()
        require(VIN_RE.matches(vin)) { "VIN 需为 17 位（不含 I/O/Q）" }
        val keyId = o.optString("keyId").ifBlank { o.optString("key_id") }.trim().take(128)
        val bleName = o.optString("bleName").trim().uppercase()
        val bleMac = o.optString("bleMac").trim().uppercase()
        if (bleName.isNotEmpty()) require(bleName.length in 3..64) { "bleName 长度应为 3-64" }
        if (bleMac.isNotEmpty()) require(MAC_RE.matches(bleMac)) { "bleMac 格式应为 AA:BB:CC:DD:EE:FF" }

        val out = JSONObject()
        val rawCloud = o.has("sk") || o.has("vck")
        val direct = o.has("vckKey") || o.has("df") || (o.has("vckinfo") && !rawCloud)
        if (direct) {
            val vckKey = requireHex("vckKey", o.optString("vckKey"), 64)
            val df = requireHex("df", o.optString("df"), 64)
            val eDF = requireHex("eDF", o.optString("eDF"), 64)
            val vckinfo = requireHex("vckinfo", o.optString("vckinfo"))
            require(vckinfo.length >= 16) { "vckinfo 长度不足" }
            out.put("vckKey", vckKey).put("df", df).put("eDF", eDF).put("vckinfo", vckinfo)
        } else {
            val sk = requireHex("sk", o.optString("sk"), 64)
            val vck = requireHex("vck", o.optString("vck"), 64)
            val eDF = requireHex("eDF", o.optString("eDF"), 64)
            val cloud = o.optString("cloudVckinfo").ifBlank { o.optString("vckinfoCloud") }.ifBlank { o.optString("vckinfo") }.trim()
            require(cloud.isNotEmpty()) { "缺少 sk/vck/eDF/cloudVckinfo，或完整的 vckKey/df/eDF/vckinfo" }
            val cloudHex = requireHex("cloudVckinfo", cloud)
            val m = VckProto.deriveKeyMaterial(sk, vck, eDF, cloudHex, vin)
            out.put("vckKey", m.vckKeyHex).put("df", m.dfHex).put("eDF", m.eDFHex).put("vckinfo", m.vckinfoHex)
        }
        out.put("vin", vin)
        if (keyId.isNotEmpty()) out.put("keyId", keyId)
        if (bleName.isNotEmpty()) out.put("bleName", bleName)
        if (bleMac.isNotEmpty()) out.put("bleMac", bleMac)
        return out
    }
}
