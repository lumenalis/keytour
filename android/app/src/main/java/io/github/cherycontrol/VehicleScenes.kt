package io.github.cherycontrol

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 组合场景中的一个步骤：动作 + 预置参数 + 展示标题。
 * 动作来自“全部车控与自定义”里可立即执行、能确认回执的条目；不含页面入口、智能开关与预约类入口。
 */
data class SceneStep(
    val action: String,
    val title: String,
    val parameters: JSONObject = JSONObject()
) {
    fun json()=JSONObject().put("action",action).put("title",title).put("parameters",parameters)

    /** 按当前车型平台整理参数：座椅步骤在 STSP（平台 2）不带运行时长，其他平台补 10 分钟。 */
    fun resolved(platform: String): SceneStep {
        if(action!="seat") return this
        val p=JSONObject(parameters.toString())
        if(platform=="2") p.remove("times") else if(!p.has("times")) p.put("times",10)
        return copy(parameters=p)
    }

    fun configured(platform: String): ConfiguredControl =
        ConfiguredControl(title=title.take(30),action=action,parameters=JSONObject(parameters.toString()))

    /** 当前车辆是否支持此步骤；基础动作看平台能力，其余动作走 ConfiguredControl 校验。 */
    fun allows(car: JSONObject): Boolean {
        val platform=car.optString("platform")
        val s=resolved(platform)
        val basic=ConfiguredControl.basics[s.action]
        if(basic!=null) {
            if(!VehiclePresentation.allows(basic,car)) return false
            if(s.action=="basic:AIR_ON") {
                if(s.parameters.length()==0) return true
                if(s.parameters.keys().asSequence().any {it!="temperature"}) return false
                return s.parameters.optString("temperature").toIntOrNull() in 16..30
            }
            return s.parameters.length()==0
        }
        return runCatching {VehiclePresentation.configured(s.configured(platform),car)}.isSuccess
    }

    companion object {
        const val MAX_TITLE=12

        fun parse(j: JSONObject): SceneStep {
            val action=j.getString("action").trim()
            val title=j.getString("title").trim()
            require(SceneCatalog.isSceneAction(action))
            require(title.isNotEmpty() && title.length<=MAX_TITLE)
            val params=j.optJSONObject("parameters")?.let {JSONObject(it.toString())} ?: JSONObject()
            require(params.toString().toByteArray().size<=65536)
            return SceneStep(action,title,params)
        }

        /** 0.5.x 及以前固定枚举步骤的兼容迁移。 */
        internal fun fromLegacy(name: String,temperature: Int): SceneStep = when(name) {
            "START" -> SceneStep("basic:START","启动发动机")
            "STOP" -> SceneStep("basic:STOP","熄火")
            "AIR_ON" -> SceneStep("basic:AIR_ON","空调 ${temperature}℃",JSONObject().put("temperature",temperature.toString()))
            "AIR_OFF" -> SceneStep("basic:AIR_OFF","关闭空调")
            "HEAT" -> SceneStep("seat","主驾座椅加热 · 低档",JSONObject().put("mSeatHeating","1"))
            "VENT_SEAT" -> SceneStep("seat","主驾座椅通风 · 低档",JSONObject().put("mSeatAiry","1"))
            "DEFROST" -> SceneStep("front_windshield","前挡除霜 · 10分钟",JSONObject().put("frontWindshieldHeat","1").put("times",10))
            "LOCK" -> SceneStep("basic:LOCK","锁车")
            "UNLOCK" -> SceneStep("basic:UNLOCK","解锁")
            "CLOSE" -> SceneStep("basic:CLOSE","关窗")
            "VENT" -> SceneStep("basic:VENT","车窗通风")
            "OPEN" -> SceneStep("basic:OPEN","开窗")
            "FIND" -> SceneStep("basic:FIND","鸣笛闪灯")
            "TAIL_OPEN" -> SceneStep("basic:TAIL_OPEN","打开尾门")
            else -> error("未知的旧版操作：$name")
        }
    }
}

/** Local ordered commands; no credentials or vehicle identity are stored in scenes. */
data class VehicleScene(val id:String=UUID.randomUUID().toString(),val name:String,val steps:List<SceneStep>) {
    fun json()=JSONObject().put("id",id).put("name",name).put("steps",JSONArray(steps.map {it.json()}))

    fun summary()=steps.joinToString(" → ") {it.title}

    companion object {
        const val MAX_STEPS=12

        fun parse(j: JSONObject): VehicleScene {
            val name=j.getString("name").trim()
            val raw=j.getJSONArray("steps")
            val rawTemp=if(j.has("temperature") && !j.isNull("temperature")) j.optInt("temperature",24) else null
            if(rawTemp!=null) require(rawTemp in 16..30)
            val legacyTemp=rawTemp ?: 24
            require(name.isNotEmpty() && name.length<=20 && raw.length() in 1..MAX_STEPS)
            val list=(0 until raw.length()).map {i->
                when(val item=raw.get(i)) {
                    is JSONObject -> SceneStep.parse(item)
                    is String -> SceneStep.fromLegacy(item,legacyTemp)
                    else -> error("无效的操作步骤")
                }
            }
            return VehicleScene(j.getString("id"),name,list)
        }

        fun defaults()=listOf(
            VehicleScene(name="冬季暖车",steps=listOf(
                SceneStep("basic:START","启动发动机"),
                SceneStep("basic:AIR_ON","空调 26℃",JSONObject().put("temperature","26")),
                SceneStep("seat","主驾座椅加热 · 低档",JSONObject().put("mSeatHeating","1"))
            )),
            VehicleScene(name="夏季降温",steps=listOf(
                SceneStep("basic:VENT","车窗通风"),
                SceneStep("basic:AIR_ON","空调 18℃",JSONObject().put("temperature","18")),
                SceneStep("seat","主驾座椅通风 · 低档",JSONObject().put("mSeatAiry","1"))
            )),
            VehicleScene(name="离车上锁",steps=listOf(
                SceneStep("basic:CLOSE","关窗"),
                SceneStep("basic:LOCK","锁车")
            ))
        )

        fun load(c:Context):List<VehicleScene> {
            val raw=c.getSharedPreferences("vehicle_scenes",0).getString("items",null) ?: return defaults()
            return runCatching {val a=JSONArray(raw);(0 until a.length()).map {parse(a.getJSONObject(it))}}.getOrElse {defaults()}
        }

        fun save(c:Context,items:List<VehicleScene>) {
            c.getSharedPreferences("vehicle_scenes",0).edit().putString("items",JSONArray(items.map {it.json()}).toString()).apply()
        }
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
