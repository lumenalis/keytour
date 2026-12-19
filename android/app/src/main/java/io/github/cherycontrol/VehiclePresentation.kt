package io.github.cherycontrol

import org.json.JSONObject
import io.github.cheryvehiclesdk.VehicleCapabilities
import io.github.cheryvehiclesdk.energy

/** Provider-specific powertrain evidence; never interpret Chery engineType as Zhiyun. */
object VehiclePresentation {
 private fun one(raw: Any?)=raw=="1" || (raw is Number && raw.toDouble()==1.0)
 fun powertrain(car: JSONObject): String = when {
  car.optString("_provider")=="jetour" -> car.optString("powertrain").takeIf {it in setOf("fuel","hybrid","electric")} ?: "unknown"
  car.optString("platform")=="zhiyun" -> VehicleCapabilities.profile(car,"zhiyun0300").optString("powertrain")
  car.optString("platform")=="qq" || one(car.opt("powerType")) -> "electric"
  else -> car.optString("powertrain").ifBlank {VehicleCapabilities.profile(car,"chery").optString("powertrain")}
 }
 fun jetourNtsp(car: JSONObject)=car.optString("_provider")=="jetour" && car.optString("_jetourPlatform")=="0"
 fun stsp(car: JSONObject)=car.optString("platform")=="2" && !jetourNtsp(car)
 fun electric(car: JSONObject)=powertrain(car)=="electric"
 fun prefersClimateHomeControl(car: JSONObject)=powertrain(car) in setOf("electric","hybrid")
 fun allows(action: Action,car: JSONObject)=ConfiguredControl.allows("basic:"+action.name,car.optString("platform")) && !(electric(car) && action in listOf(Action.START,Action.STOP))
 fun requireAction(action: Action,car: JSONObject) {check(allows(action,car)) {"当前车型不支持此操作；纯电车型请使用对应电源控制。"}}
 fun configured(c: ConfiguredControl,car: JSONObject) {ConfiguredControl.validate(c,car.optString("platform"));check(!(electric(car) && (c.action=="engine" || c.action=="toggle:ENGINE" || ConfiguredControl.basics[c.action] in listOf(Action.START,Action.STOP)))) {"纯电车型不支持燃油发动机启停。"}}
 fun snapshot(raw: JSONObject,platform: String): JSONObject {
  if(platform!="2") return raw
  val out=JSONObject(raw.toString()).put("_healthProtocol","stsp");val unmapped=JSONObject()
  val fields=listOf("engineState","airState","windowStatus")+listOf("frontLeft","frontRight","backLeft","backRight").flatMap {listOf(it+"Door",it+"WindowState")}
  fields.forEach {if(out.has(it)) {unmapped.put(it,out.get(it));out.remove(it)}}
  if(unmapped.length()>0) out.put("stspUnmappedTelemetry",unmapped)
  if(out.optString("time").isBlank()) {
   fun timestamp(key: String): Long? {val text=out.optString(key);if(!Regex("(?:[0-9]{10}|[0-9]{13})").matches(text)) return null;val value=text.toLongOrNull() ?: return null;val seconds=if(text.length==13) value/1000 else value;return seconds.takeIf {it in 946684800L..4102444800L}?.times(1000)}
   val ms=timestamp("acquisitionTime") ?: timestamp("uploadTime")
   if(ms!=null) out.put("time",java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",java.util.Locale.CHINA).format(java.util.Date(ms)))
  }
  return out
 }
 fun number(raw: Any?,percent: Boolean=false): String {val n=raw?.toString()?.toDoubleOrNull();return if(n!=null && n.isFinite() && n>=0 && n !in listOf(65535.0,4294967295.0,281474976710655.0) && (!percent || n<=100)) if(n%1==0.0) n.toLong().toString() else n.toString() else "—"}
 fun averageFuel(state: JSONObject): String {
  val n=state.opt("averageFuel")?.toString()?.trim()?.toDoubleOrNull()
  return if(n!=null && n.isFinite() && n>=0 && n<65535) number(n) else "—"
 }
 fun battery(state: JSONObject): String {
  val primary=number(state.energy.batteryPercent,true)
  if(primary!="—") return primary
  for(k in listOf("soc","batterySoc","powerSurplus","surplusPower","batteryLevel")) {
   val v=number(state.opt(k),true)
   if(v!="—") return v
  }
  return "—"
 }
 fun range(state: JSONObject): String {
  val primary=number(state.energy.electricRange)
  if(primary!="—") return primary
  for(k in listOf("comprehensiveMileage","comprehensiveMileageCltc","electricitymileageCltc","electricitymileageWltc","mileageSurplus")) {
   val v=number(state.opt(k))
   if(v!="—") return v
  }
  return "—"
 }
 /**
  * 纯电续航折算基准：满电纯电续航（km，CLTC）。不同车型/电池版本可能不同，可在设置中按自己的车型修改；
  * 默认 206 km 仅作为缺省值，不代表任何一辆具体车辆。与自建后端 ev_full_km 保持同一口径。
  */
 @Volatile var evFullKm: Double = 206.0
 /**
  * 纯电续航：优先车辆直接上报的纯电续航字段；STSP 通道不上报纯电续航时，按 SOC × 满电续航线性折算（四舍五入到 km）。
  */
 fun pureElectricRange(state: JSONObject): String {
  val direct=number(state.energy.electricRange)
  if(direct!="—") return direct
  if(state.optString("_healthProtocol")!="stsp" && !state.has("soc")) return "—"
  val soc=number(state.opt("soc"),true).takeIf {it!="—"} ?: number(state.opt("electricitySurplus"),true).takeIf {it!="—"} ?: return "—"
  val percent=soc.toDoubleOrNull() ?: return "—"
  return Math.round(percent*evFullKm/100.0).toString()
 }
 /** 油量续航：车机上报的燃油剩余续航（捷途 STSP 为 drivMileage→mileageSurplus）。 */
 fun fuelRange(state: JSONObject): String {
  for(k in listOf("fuelRange","oilRange","fuelEnduranceMileage","fuelMileage")) {
   val v=number(state.opt(k))
   if(v!="—") return v
  }
  return number(state.opt("mileageSurplus"))
 }
 /**
  * 综合续航（油 + 电）：原厂直接上报综合续航时优先使用；捷途 STSP 不上报综合续航，
  * 按「油量续航 + 纯电续航」合成；其他车型沿用原厂剩余续航口径。
  */
 fun combinedRange(state: JSONObject): String {
  for(k in listOf("comprehensiveMileage","comprehensiveMileageCltc","totalRange","totalMileage")) {
   val v=number(state.opt(k))
   if(v!="—") return v
  }
  if(isStspState(state)) {
   val fuel=fuelRange(state).toDoubleOrNull()
   val ev=pureElectricRange(state).toDoubleOrNull()
   if(fuel!=null && ev!=null) return number(fuel+ev)
   if(fuel!=null) return number(fuel)
   if(ev!=null) return number(ev)
   return "—"
  }
  val primary=number(state.energy.electricRange)
  if(primary!="—") return primary
  return number(state.opt("mileageSurplus"))
 }
 private fun isStspState(state: JSONObject): Boolean =
  state.optString("_healthProtocol")=="stsp" || (state.has("soc") && state.has("mileageSurplus") && !state.has("electricitymileage") && !state.has("pureElectricRange") && !state.has("electricitymileageCltc") && !state.has("electricitymileageWltc"))
 /** 动力电池健康度 SOH（%）。 */
 fun batteryHealth(state: JSONObject): String { val n=scalar(state,"batteryHealthIndex") ?: return "—"; return if(n in 0.0..100.0) number(n,true) else "—" }
 /** 12V 电瓶电压（V，保留 1 位小数；低于 11.8V 视为偏低）。 */
 fun voltage12v(state: JSONObject): String { val n=scalar(state,"batteryVoltage") ?: return "—"; return if(n in 0.0..30.0) decimals(n,1) else "—" }
 fun voltage12vLow(state: JSONObject): Boolean = (scalar(state,"batteryVoltage") ?: 99.0) in 0.0..11.8
 fun insideTemp(state: JSONObject): String = temperature(state,"internalTemperatureRaw")
 fun outsideTemp(state: JSONObject): String = temperature(state,"externalTemperatureRaw")
 private fun temperature(state: JSONObject,key: String): String { val n=scalar(state,key) ?: return "—"; return if(n in -40.0..70.0) decimals(n,0) else "—" }
 fun avgSpeed(state: JSONObject): String { val n=scalar(state,"avgSpeed") ?: return "—"; return if(n in 0.0..300.0) number(n) else "—" }
 /** 充电状态（STSP chargeStatus：1 充电中 / 2 已插枪 / 3 未充电）。 */
 fun chargeStatus(state: JSONObject): String = when(state.optString("chargeStatus").trim()) {"1"->"充电中";"2"->"已插枪";"3"->"未充电";else->"—"}
 /** 混动/纯电车型判断：动力类型为混动/纯电，或 STSP 快照同时有可用电量与油量（插混车型）。 */
 fun hasBattery(car: JSONObject,state: JSONObject): Boolean {
  if(powertrain(car) in setOf("hybrid","electric")) return true
  if(car.optString("_provider")=="jetour") {
   val code=car.optString("modelCode").uppercase();val desc=car.optString("materDesc").uppercase();val name=car.optString("vehicleName").uppercase()
   if(code.contains("PHEV") || desc.contains("PHEV") || name.contains("混动") || name.contains("PHEV")) return true
  }
  return battery(state)!="—" && number(state.opt("oilSurplus"),true)!="—"
 }
 private fun scalar(state: JSONObject,key: String): Double? {
  val raw=state.opt(key) ?: return null
  if(raw==JSONObject.NULL || raw is Boolean) return null
  return raw.toString().trim().toDoubleOrNull()?.takeIf {it.isFinite()}
 }
 private fun decimals(value: Double,digits: Int): String {
  val text=String.format(java.util.Locale.US,"%."+digits+"f",value)
  return if(digits>0) text.trimEnd('0').trimEnd('.') else text
 }
}
