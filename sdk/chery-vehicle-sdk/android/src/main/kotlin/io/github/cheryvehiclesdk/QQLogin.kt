package io.github.cheryvehiclesdk

import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import org.json.JSONObject

/** Server business code and message; credentials are never included in the default error string. */
class QQLoginException(val code: String, val serverMessage: String): Exception("QQ login business error")

internal object QQLoginProtocol {
    const val BASE="https://qq-app.mychery.com"
    const val IMAGE_PATH="/iapp/user/generateValidateCode"
    const val SMS_PATH="/iapp/user/sms/send/withImage"
    const val LOGIN_PATH="/iapp/user/loginWithBody2"
    private val key=Base64.getDecoder().decode("nikj4liDc4IWcEpxphgq6A==")
    private val iv=Base64.getDecoder().decode("vnSIJRf1/meurpKBZZcddA==")
    private const val signingKey="2ae4aaf29c920987e3b8a82a635e3cf96b4bf9115fd510fc8439735d66a5ed40"
    fun hasControl(value: String): Boolean = value.any {it.code<32 || it.code==127}
    fun encrypt(value: String): String = if(value.isEmpty()) value else Base64.getEncoder().encodeToString(ProtocolCrypto.aes(value,key,iv))
    private fun phone(value: String) {require(Regex("[0-9]{11}").matches(value))}
    fun imageBody(phone: String): JSONObject {phone(phone);return JSONObject().put("phone",encrypt(phone)).put("smsType",3)}
    fun smsBody(phone: String,imageCode: String): JSONObject {
        phone(phone);require(imageCode.isNotBlank() && imageCode.length<=32 && !hasControl(imageCode))
        return JSONObject().put("phone",encrypt(phone)).put("type",3).put("imageCode",imageCode)
    }
    fun loginBody(phone: String,code: String): JSONObject {
        phone(phone);require(Regex("[0-9]{4,8}").matches(code))
        return JSONObject().put("account",encrypt(phone)).put("code",encrypt(code)).put("loginType","1")
    }
    fun headers(path: String,body: JSONObject,deviceId: String,timestamp: String=System.currentTimeMillis().toString(),nonce: String=UUID.randomUUID().toString().replace("-","").take(10)): Map<String,String> {
        require(deviceId.isNotEmpty() && !hasControl(deviceId))
        val params=body.keys().asSequence().associateWith {key-> val value=body.get(key);require(value is String || value is Number || value is Boolean);value.toString() }.toMutableMap()
        params["device-id"]=deviceId;params["timestamp"]=timestamp;params["nonce"]=nonce
        val canonical=params.keys.sorted().joinToString("&"){"$it=${params.getValue(it)}"}+"&key="+signingKey
        val sign=MessageDigest.getInstance("MD5").digest(canonical.toByteArray(Charsets.UTF_8)).joinToString(""){"%02X".format(it.toInt() and 255)}
        return mapOf("device-id" to deviceId,"timestamp" to timestamp,"nonce" to nonce,"sign" to sign,"url" to path,
            "app-brand" to "QQ","TENANT-ID" to "100001","platform" to "7","app-v" to "1.0.11","firstRegisterPlatform" to "APP",
            "Accept-Language" to "zh_CN","channel" to "","dev-model" to "CheryVehicleSDK","brand" to "generic","manufacturer" to "generic",
            "Time-Zone" to "Asia/Shanghai","tlogTraceId" to UUID.randomUUID().toString().replace("-",""),"Content-Type" to "application/json")
    }
}
