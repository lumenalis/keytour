package io.github.cherycontrol.jetourble

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 云控兜底：调用自建 `jetour-car` 后端（`/vk` 钥匙材料、`/s` 状态、`/u` 解锁、`/l` 上锁、`/c?target=` 充电停充）。
 * 所有接口都带 `token` 查询参数鉴权；不依赖 App 内的捷途账号会话。
 */
class CloudClient(baseUrl: String, private val token: String) {
    private val base = baseUrl.trim().trimEnd('/')

    fun get(path: String, params: Map<String, String> = emptyMap(), timeoutMs: Int = 12000): JSONObject {
        val query = StringBuilder()
        val all = LinkedHashMap<String, String>()
        if (token.isNotEmpty()) all["token"] = token
        all.putAll(params)
        for ((k, v) in all) {
            if (query.isNotEmpty()) query.append('&')
            query.append(URLEncoder.encode(k, "UTF-8")).append('=').append(URLEncoder.encode(v, "UTF-8"))
        }
        val url = URL(base + path + if (query.isEmpty()) "" else "?$query")
        var conn: HttpURLConnection? = null
        return try {
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = timeoutMs
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } } ?: ""
            val obj = try { JSONObject(text) } catch (_: Throwable) { JSONObject().put("raw", text) }
            if (code !in 200..299) obj.put("httpCode", code)
            obj
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.javaClass.simpleName).put("message", e.message ?: "")
        } finally {
            conn?.disconnect()
        }
    }

    private fun post(path: String, body: JSONObject, timeoutMs: Int = 12000): JSONObject {
        val query = if (token.isEmpty()) "" else "?token=" + URLEncoder.encode(token, "UTF-8")
        val url = URL(base + path + query)
        var conn: HttpURLConnection? = null
        return try {
            val payload = body.toString().toByteArray(Charsets.UTF_8)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = timeoutMs
                doOutput = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Content-Length", payload.size.toString())
            }
            conn.outputStream.use { it.write(payload) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } } ?: ""
            val obj = try { JSONObject(text) } catch (_: Throwable) { JSONObject().put("raw", text) }
            if (code !in 200..299) obj.put("httpCode", code)
            obj
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.javaClass.simpleName).put("message", e.message ?: "")
        } finally {
            conn?.disconnect()
        }
    }

    fun fetchMaterial(vin: String): JSONObject {
        val params = LinkedHashMap<String, String>()
        if (vin.isNotEmpty()) params["vin"] = vin
        return get("/vk", params, 8000)
    }

    /** 将六位车控密码同步到自建后端（用于云控兜底/充电停充）。不记录、不回显密码。 */
    fun setPcode(pcode: String): JSONObject = post("/pcode", JSONObject().put("pcode", pcode), 8000)

    fun unlock(): JSONObject = get("/u", emptyMap(), 45000)
    fun lock(): JSONObject = get("/l", emptyMap(), 45000)
    fun status(): JSONObject = get("/s", emptyMap(), 30000)
    fun chargeTo(target: Int, dry: Boolean = false): JSONObject =
        get("/c", mapOf("target" to target.toString(), "dry" to if (dry) "1" else "0"), 60000)

    companion object {
        /** 云控回执是否成功：`{ok:true, receipt:{status:"success"}}`。 */
        fun receiptOk(resp: JSONObject): Boolean {
            if (!resp.optBoolean("ok", false)) return false
            val receipt = resp.optJSONObject("receipt") ?: return false
            return receipt.optString("status") == "success"
        }

        fun describe(resp: JSONObject): String {
            if (!resp.optBoolean("ok", false)) {
                return resp.optString("reason").ifEmpty { resp.optString("error").ifEmpty { resp.optString("message", "失败") } }
            }
            val receipt = resp.optJSONObject("receipt")
            return if (receipt != null) "回执 " + receipt.optString("status", "?") + " " + receipt.optString("message", "") else "已受理"
        }
    }
}
