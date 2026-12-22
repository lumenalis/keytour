package io.github.cherycontrol

import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID

/** Launcher only carries an opaque identifier; resolve the current local configuration on every tap. */
data class HomeQuickAction(val id: String=UUID.randomUUID().toString(),val title: String,val provider: String,val account: String,val vin: String,val vehicleName: String,val action: Action,val temperature: Int=24,val minutes: Int=10) {
 fun validate() {
  require(UUID.fromString(id).toString()==id && title.isNotBlank() && title.length<=30)
  require(provider in listOf("chery","zhiyun","qq","jetour") && Regex(if(provider in setOf("zhiyun","qq")) "$provider:[a-f0-9]{64}" else "[a-f0-9]{64}").matches(account) && Regex("[A-HJ-NPR-Z0-9]{17}").matches(vin))
  require(vehicleName.length<=100 && temperature in 16..30 && minutes in 5..30)
  require(!(provider=="zhiyun" && action in listOf(Action.TAIL_OPEN,Action.TAIL_CLOSE)))
  require(provider!="qq" || (action in QQVehicleService.actions.keys && (action!=Action.AIR_ON || (temperature==25 && minutes==5))))
  require(!(provider=="zhiyun" && action==Action.AIR_ON && minutes !in listOf(5,10,15)))
 }
 fun json()=JSONObject().put("id",id).put("title",title).put("provider",provider).put("account",account).put("vin",vin).put("vehicleName",vehicleName).put("action",action.name).put("temperature",temperature).put("minutes",minutes)
 fun matches(provider: String,account: String,car: JSONObject)=this.provider==provider && this.account==account && vin==car.optString("vin") && VehiclePresentation.allows(action,car)
 companion object {
  fun parse(j: JSONObject)=HomeQuickAction(j.getString("id"),j.getString("title"),j.getString("provider"),j.getString("account"),j.getString("vin"),j.getString("vehicleName"),Action.valueOf(j.getString("action")),j.getInt("temperature"),j.getInt("minutes")).also {it.validate()}
  fun decode(raw: String): List<HomeQuickAction> {require(raw.toByteArray().size<=32768);val a=JSONArray(raw);require(a.length()<=4);return (0 until a.length()).map {parse(a.getJSONObject(it))}.also {require(it.map {e->e.id}.distinct().size==it.size)}}
 }
}

/** Rechecked immediately before submit, on the shared vehicle queue. No implicit login or replay. */
object HomeQuickActionExecution {
 fun checkBinding(entry: HomeQuickAction,service: VehicleGateway) {
  entry.validate()
  check(service.restore()) {"请先登录对应车辆服务，登录后重新点击；不会自动补发。"}
  check(service.pending==null) {"请先在 App 中处理未确认回执。"}
  val car=service.vehicles().singleOrNull {it.optString("vin")==entry.vin} ?: error("车辆已不在当前账号中")
  check(entry.matches(entry.provider,service.accountTag(),car)) {"账号或车型已变化，请重新配置此操作。"}
 }
 fun execute(entry: HomeQuickAction,current: HomeQuickAction?,service: VehicleGateway): io.github.cheryvehiclesdk.CommandResult {
  check(current==entry) {"快捷配置已变化，请重新点击。"}
  checkBinding(entry,service)
  service.submit(entry.action,entry.vin,entry.temperature,entry.minutes)
  return service.receipt(true)
 }
}
