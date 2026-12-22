package io.github.cherycontrol

import io.github.cheryvehiclesdk.ControlCatalog
import org.json.JSONObject

/**
 * 一键组合的候选动作与执行前提示：复用首页按钮的候选目录，
 * 但只保留可立即执行、能确认回执的动作（排除页面入口、智能开关与预约入口）。
 */
object SceneCatalog {
    const val MAX_STEPS=VehicleScene.MAX_STEPS

    private val configuredActions=setOf("seat","sunroof","window","tailgate","charge_start_stop_control","front_windshield","steering_wheel_control")

    fun isSceneAction(action: String): Boolean {
        if(action.isEmpty() || action.startsWith("page:") || action.startsWith("toggle:")) return false
        if(action==ConfiguredControl.QQ_CHARGE_PAGE) return false
        if(action in ConfiguredControl.basics) return true
        if(action.startsWith(STSPFeatureOptions.PREFIX)) return STSPFeatureOptions.feature(action)!=null
        if(action in configuredActions) return true
        if(action in ConfiguredControl.extras) return true
        return ControlCatalog.all().has(action)
    }

    fun choices(car: JSONObject,platform: String,permissions: VehiclePermissionProfile): List<HomeDockCatalog.Choice> =
        HomeDockCatalog.choices(car,platform,permissions)
            .filter {it.action!="" && !it.action.startsWith("page:") && !it.action.startsWith("toggle:") && it.action!=ConfiguredControl.QQ_CHARGE_PAGE}
            .distinctBy {it.action}

    /** 当前车辆与账号权限是否允许执行此步骤。 */
    fun allowed(step: SceneStep,car: JSONObject,permissions: VehiclePermissionProfile): Boolean {
        if(!step.allows(car)) return false
        val resolved=step.resolved(car.optString("platform"))
        val basic=ConfiguredControl.basics[resolved.action]
        return if(basic!=null) permissions.allows("basic:"+basic.name) else permissions.allows(resolved.configured(car.optString("platform")))
    }

    /** 保存前校验；返回 null 表示通过，否则返回原因。 */
    fun validate(step: SceneStep,platform: String): String? {
        if(step.title.isBlank() || step.title.length>SceneStep.MAX_TITLE) return "步骤名称需在 1–${SceneStep.MAX_TITLE} 个字"
        if(!isSceneAction(step.action)) return "不支持的操作"
        val resolved=step.resolved(platform)
        val basic=ConfiguredControl.basics[resolved.action]
        if(basic!=null) {
            if(resolved.action=="basic:AIR_ON") {
                if(resolved.parameters.keys().asSequence().any {it!="temperature"}) return "参数不合法"
                val temp=resolved.parameters.optString("temperature")
                if(temp.isNotEmpty() && temp.toIntOrNull() !in 16..30) return "目标温度需在 16–30℃ 之间"
            } else if(resolved.parameters.length()>0) return "参数不合法"
            return if(ConfiguredControl.allows(resolved.action,platform)) null else "当前车型平台不支持该操作"
        }
        val error=runCatching {ConfiguredControl.validate(resolved.configured(platform),platform)}.exceptionOrNull()
        return if(error==null) null else (error.message ?: "参数不合法")
    }

    /** 步骤副标题：展示预置参数，便于确认。基础动作无参数时为空。 */
    fun detail(step: SceneStep): String {
        if(step.parameters.length()==0) return ""
        return ControlParameterOptions.summary(ConfiguredControl(title=step.title,action=step.action,parameters=step.parameters))
    }

    fun isDangerous(step: SceneStep): Boolean=when(step.action) {
        "basic:UNLOCK","basic:OPEN","basic:TAIL_OPEN","basic:TAIL_CLOSE","basic:START","basic:STOP","tailgate","engine" -> true
        "window","sunroof" -> step.parameters.optString("controlType")=="1"
        else -> false
    }

    /** 执行前确认清单里需要单独提醒的风险类别。 */
    fun dangerLabels(steps: List<SceneStep>): List<String> = steps.filter(::isDangerous).map {s->
        when {
            s.action=="basic:UNLOCK" -> "解锁"
            s.action=="window" || s.action=="sunroof" -> "开窗/天窗"
            s.action in setOf("basic:TAIL_OPEN","basic:TAIL_CLOSE","tailgate") -> "尾门"
            s.action in setOf("basic:START","basic:STOP","engine") -> "发动机"
            else -> "开窗"
        }
    }.distinct()

    /** 同一组合里存在方向相反或互相覆盖的步骤时给出提示，但不阻止保存或执行。 */
    fun warnings(steps: List<SceneStep>): List<String> {
        val out=mutableListOf<String>()
        fun has(action: String)=steps.any {it.action==action}
        fun hasCtl(action: String,value: String)=steps.any {it.action==action && it.parameters.optString("controlType")==value}
        val openWindow=has("basic:OPEN") || hasCtl("window","1")
        val closeWindow=has("basic:CLOSE") || hasCtl("window","0")
        if(openWindow && closeWindow) out+="同时包含开窗与关窗，会按顺序执行，后一步覆盖前一步"
        if(has("basic:LOCK") && has("basic:UNLOCK")) out+="同时包含锁车与解锁，会按顺序执行，后一步覆盖前一步"
        if(has("basic:AIR_ON") && has("basic:AIR_OFF")) out+="同时包含开启空调与关闭空调，会按顺序执行，后一步覆盖前一步"
        val openTail=has("basic:TAIL_OPEN") || hasCtl("tailgate","1")
        val closeTail=has("basic:TAIL_CLOSE") || hasCtl("tailgate","0")
        if(openTail && closeTail) out+="同时包含打开尾门与关闭尾门，会按顺序执行，后一步覆盖前一步"
        fun seatOps(suffix: String)=steps.filter {it.action=="seat"}.flatMap {s->
            s.parameters.keys().asSequence().filter {it!="times" && it.endsWith(suffix) && s.parameters.optString(it)!="0"}.map {it.removeSuffix(suffix)}.toList()
        }.toSet()
        if(seatOps("Heating").intersect(seatOps("Airy")).isNotEmpty()) out+="同一座位同时包含加热与通风，会按顺序执行，后一步覆盖前一步"
        val steerOn=steps.any {it.action=="steering_wheel_control" && it.parameters.optString("controlType")=="1"}
        val steerOff=steps.any {it.action=="steering_wheel_control" && it.parameters.optString("controlType")=="0"}
        if(steerOn && steerOff) out+="同时包含开启与关闭方向盘加热，会按顺序执行，后一步覆盖前一步"
        return out
    }
}
