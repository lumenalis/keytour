package io.github.cherycontrol

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class SceneStep(val title:String,val basic:Action?=null) {
 START("启动发动机",Action.START), STOP("熄火",Action.STOP), AIR_ON("开启空调",Action.AIR_ON), AIR_OFF("关闭空调",Action.AIR_OFF), HEAT("主驾座椅加热 · 低档"), VENT_SEAT("主驾座椅通风 · 低档"), DEFROST("前挡除霜 · 10分钟"), LOCK("锁车",Action.LOCK), UNLOCK("解锁",Action.UNLOCK), CLOSE("关窗",Action.CLOSE), VENT("车窗通风",Action.VENT), OPEN("开窗",Action.OPEN), FIND("鸣笛闪灯",Action.FIND), TAIL_OPEN("打开尾门",Action.TAIL_OPEN);
 fun configured(platform:String):ConfiguredControl = when(this) {
  HEAT,VENT_SEAT->ConfiguredControl(title=title,action="seat",parameters=JSONObject().put(if(this==HEAT)"mSeatHeating" else "mSeatAiry","1").apply {if(platform!="2")put("times",10)})
  DEFROST->ConfiguredControl(title=title,action="front_windshield",parameters=JSONObject().put("frontWindshieldHeat","1").put("times",10))
  else->error("基础操作不使用自定义参数")
 }
 fun allows(car:JSONObject)=basic?.let {VehiclePresentation.allows(it,car)} ?: runCatching {VehiclePresentation.configured(configured(car.optString("platform")),car)}.isSuccess
}

/** Local ordered commands; no credentials or vehicle identity are stored in scenes. */
data class VehicleScene(val id:String=UUID.randomUUID().toString(),val name:String,val steps:List<SceneStep>,val temperature:Int=24) {
 fun json()=JSONObject().put("id",id).put("name",name).put("temperature",temperature).put("steps",JSONArray(steps.map {it.name}))
 fun summary()=steps.joinToString(" → ") {if(it==SceneStep.AIR_ON) "空调 ${temperature}℃" else it.title}
 companion object {
  fun parse(j:JSONObject):VehicleScene {val steps=j.getJSONArray("steps");val name=j.getString("name");val temp=j.getInt("temperature");require(name.isNotBlank() && name.length<=20 && steps.length() in 1..12 && temp in 16..30);return VehicleScene(j.getString("id"),name,(0 until steps.length()).map {SceneStep.valueOf(steps.getString(it))},temp)}
  fun defaults()=listOf(VehicleScene(name="冬季暖车",steps=listOf(SceneStep.START,SceneStep.AIR_ON,SceneStep.HEAT,SceneStep.DEFROST),temperature=26),VehicleScene(name="夏季降温",steps=listOf(SceneStep.VENT,SceneStep.AIR_ON,SceneStep.VENT_SEAT),temperature=18),VehicleScene(name="离车上锁",steps=listOf(SceneStep.CLOSE,SceneStep.LOCK)))
  fun load(c:Context):List<VehicleScene> {val raw=c.getSharedPreferences("vehicle_scenes",0).getString("items",null) ?: return defaults();return runCatching {val a=JSONArray(raw);(0 until a.length()).map {parse(a.getJSONObject(it))}}.getOrElse {defaults()}}
  fun save(c:Context,items:List<VehicleScene>) {c.getSharedPreferences("vehicle_scenes",0).edit().putString("items",JSONArray(items.map {it.json()}).toString()).apply()}
 }
}

/** A rejected or unconfirmed result must never advance the command sequence. */
object SceneSequence {
 fun run(steps:List<SceneStep>,current:()->Boolean,execute:(Int,SceneStep)->Boolean) {
  steps.forEachIndexed {i,step->
   check(current()) {"组合已停止，尚未发送的步骤不会执行"}
   check(execute(i,step)) {"操作未确认成功；已停止后续步骤"}
  }
 }
}
