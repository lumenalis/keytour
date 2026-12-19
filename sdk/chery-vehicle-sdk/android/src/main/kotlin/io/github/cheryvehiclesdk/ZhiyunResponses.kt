package io.github.cheryvehiclesdk
import org.json.JSONObject

object ZhiyunResponses {
    private fun flag(v: Any?): String = when(v) { is String -> v.trim(); is Number -> if(v.toDouble()==0.0 || v.toDouble()==1.0) v.toInt().toString() else ""; else -> "" }
    fun state(raw: JSONObject): JSONObject {
        fun value(v: Any?): Any = v ?: JSONObject.NULL
        fun metric(key: String,percent: Boolean=false): Any = value(VehicleEnergy.number(raw.opt(key),percent))
        val time=raw.opt("time").let {if(it is String && it.isNotBlank()) it else null}
        val online=when(flag(raw.opt("online"))) {"0" -> false;"1" -> true;else -> null}
        return JSONObject().put("schema_version",1).put("protocol","zhiyun0300").put("data_time",value(time)).put("online",value(online))
            .put("door_lock",mapOf("0" to "locked","1" to "unlocked")[flag(raw.opt("doorLock"))] ?: "unknown")
            .put("engine",mapOf("0" to "off","1" to "on")[flag(raw.opt("engineState"))] ?: "unknown")
            .put("air",mapOf("0" to "off","1" to "on")[flag(raw.opt("airState"))] ?: "unknown")
            .put("odometer",metric("odometer")).put("fuel_percent",metric("oilSurplus",true)).put("remaining_range",metric("mileageSurplus"))
            .put("battery_percent",value(raw.energy.batteryPercent)).put("electric_range",value(raw.energy.electricRange))
    }
    fun receipt(r: ZhiyunReceipt): JSONObject {
        val status=mapOf("succeeded" to "success","failed" to "failed","pending" to "pending","requires_vehicle_confirmation" to "requires_vehicle_confirmation")[r.status] ?: "pending"
        val s=state(r.state)
        return JSONObject().put("schema_version",1).put("protocol","zhiyun0300").put("status",status).put("result_code",r.result).put("message",r.message)
            .put("data_time",s.get("data_time")).put("succeeded",status=="success").put("requires_vehicle_confirmation",status=="requires_vehicle_confirmation").put("vehicle_state",s)
    }
    fun error(e: ZhiyunException): JSONObject = JSONObject().put("schema_version",1).put("protocol","zhiyun0300").put("status","error").put("error_kind",e.kind).put("code",e.code).put("message",e.serverMessage).put("automatic_retry",false)
}
fun ZhiyunReceipt.normalized(): JSONObject = ZhiyunResponses.receipt(this)
fun ZhiyunException.normalized(): JSONObject = ZhiyunResponses.error(this)
fun ZhiyunClient.normalizedVehicleState(vin: String): JSONObject { val raw=vehicleState(vin);if(raw.optString("vin")!=vin) throw ZhiyunException("protocol");return ZhiyunResponses.state(raw) }
