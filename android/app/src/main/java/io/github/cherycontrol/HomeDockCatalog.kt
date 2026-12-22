package io.github.cherycontrol

import org.json.JSONObject

/**
 * 首页按钮的候选动作目录：把“全部车控与自定义”里适合一键触发的动作整理成可选项，
 * 并按当前车型平台、权限与动力类型过滤。不发送任何指令，纯数据。
 */
object HomeDockCatalog {
    /** needsSetup=true 表示加入前需要先设置参数（参数已带一份可用默认值）。 */
    data class Choice(
        val action: String,
        val title: String,
        val group: String,
        val parameters: JSONObject = JSONObject(),
        val needsSetup: Boolean = false,
        val detail: String = ""
    )

    /** 参数表单中的一项：values 与 labels 一一对应；integer=true 时存为数字。 */
    data class ParamField(
        val key: String,
        val label: String,
        val values: List<String>,
        val labels: List<String>,
        val defaultIndex: Int,
        val integer: Boolean
    )

    const val G_PAGE="页面入口"
    const val G_BASIC="一键动作"
    const val G_TOGGLE="智能开关"
    const val G_JETOUR="捷途一键功能"
    const val G_CLIMATE="空调与座椅"
    const val G_BODY="车门与车窗"
    const val G_ENERGY="动力与充电"
    val GROUP_ORDER=listOf(G_PAGE,G_BASIC,G_TOGGLE,G_CLIMATE,G_BODY,G_ENERGY,G_JETOUR)

    val seatModes=listOf("Heating" to "加热","Airy" to "通风")
    val seatPlaces=listOf("mSeat" to "主驾驶","pSeat" to "副驾驶")
    val seatGears=listOf("0" to "关闭","1" to "低档","2" to "中档","3" to "高档")

    private val shortBasicTitles=mapOf(
        Action.LOCK to "锁车",Action.UNLOCK to "解锁",Action.FIND to "鸣笛闪灯",Action.START to "启动发动机",Action.STOP to "熄火",
        Action.CLOSE to "关车窗",Action.VENT to "车窗通风",Action.OPEN to "开窗",Action.TAIL_OPEN to "打开尾门",Action.TAIL_CLOSE to "关闭尾门",
        Action.AIR_ON to "开启空调",Action.AIR_OFF to "关闭空调"
    )

    private fun paramValues(action: String,key: String,blank: Boolean=false): Pair<List<String>,List<String>> {
        val found=ControlParameterOptions.choices(action,key) ?: return (if(blank) listOf("") else emptyList<String>()) to (if(blank) listOf("不设置") else emptyList<String>())
        val values=found.map {it.first}; val labels=found.map {it.second}
        return if(blank) (listOf("")+values) to (listOf("不设置")+labels) else values to labels
    }

    fun choices(car: JSONObject,platform: String,permissions: VehiclePermissionProfile): List<Choice> {
        val out=mutableListOf<Choice>()
        // 页面入口
        out+=Choice(HomeDock.PAGE_CLIMATE,"空调设置",G_PAGE,detail="打开空调设置面板")
        if(permissions.sunroof) out+=Choice(HomeDock.PAGE_SUNROOF,"天窗控制",G_PAGE,detail="打开天窗控制面板")
        if(permissions.hasTailgate) out+=Choice(HomeDock.PAGE_TAILGATE,permissions.tailgateTitle,G_PAGE,detail="打开尾门控制面板")
        if(car.optString("_provider")!="zhiyun") out+=Choice(HomeDock.PAGE_LOCATION,"车辆位置",G_PAGE,detail="打开车辆位置地图")
        out+=Choice(HomeDock.PAGE_CONTROLS,"全部车控",G_PAGE,detail="打开全部车控与自定义")

        // 基础一键动作（平台、动力类型由 VehiclePresentation.allows 统一判定）
        val stspLike=platform=="2" && !VehiclePresentation.jetourNtsp(car)
        for(a in Action.values()) {
            val action="basic:"+a.name
            // STSP 的“开启空调”需要目标温度，改由下方带温度参数的空调候选提供，避免出现两个含义相近的入口
            if(stspLike && a==Action.AIR_ON) continue
            if(VehiclePresentation.allows(a,car) && permissions.allows(action)) {
                out+=Choice(action,shortBasicTitles[a] ?: a.title,G_BASIC,detail="点按直接执行")
            }
        }

        // 智能开关：点按先核对车况，再执行相反动作
        for((key,full) in StatefulControl.configured) {
            if(!ConfiguredControl.allows(key,platform)) continue
            if(key=="toggle:ENGINE" && VehiclePresentation.electric(car)) continue
            val base=StatefulControl.titles[key.removePrefix("toggle:")] ?: full
            out+=Choice(key,base+"开关",G_TOGGLE,detail="按车况自动切换开 / 关")
        }

        // 捷途 STSP 一键功能：开关类、充电上限、灯效方案需要先选参数，车辆自检直接执行
        if(platform=="2") for((feature,title) in STSPFeatureOptions.names) {
            val action=STSPFeatureOptions.PREFIX+feature
            if(!ConfiguredControl.allows(action,platform) || !permissions.allows(action)) continue
            val fields=STSPFeatureOptions.spec(action)?.optJSONObject("fields") ?: JSONObject()
            when {
                fields.length()==0 -> out+=Choice(action,title,G_JETOUR,detail="点按直接执行")
                feature=="charge_limit" -> out+=Choice(action,title,G_JETOUR,JSONObject().put("soc",80),true,"设置充电上限百分比")
                feature=="welcome_light" -> out+=Choice(action,title,G_JETOUR,JSONObject().put("enabled",1),true,"开启 / 关闭与灯效方案")
                else -> out+=Choice(action,title,G_JETOUR,JSONObject().put("enabled",1),true,"可设开启或关闭")
            }
        }

        // 带参数的常用车控（STSP 平台），加入前先设好参数，点按直接执行；NTSP 老平台映射为 "2" 时不下发这类动作
        if(stspLike) {
            // 空调走基础指令（捷途 STSP 按目标温度下发），因此带温度的空调是 basic:AIR_ON + temperature 参数
            if(VehiclePresentation.allows(Action.AIR_ON,car) && permissions.allows("basic:AIR_ON")) out+=Choice("basic:AIR_ON","空调（设温度）",G_CLIMATE,JSONObject().put("temperature","24"),true,"设好温度，点按按该温度开启空调")
            out+=Choice("seat","座椅加热通风",G_CLIMATE,JSONObject().put("mSeatHeating","1"),true,"选择座位、加热 / 通风与档位")
            out+=Choice("steering_wheel_control","方向盘加热",G_CLIMATE,JSONObject().put("controlType","1"),true,"开启 / 关闭加热，可选档位")
            if(permissions.sunroof) {
                val type=car.optString("sunroofType").takeIf {it in setOf("0","1")} ?: "0"
                out+=Choice("sunroof","天窗",G_BODY,JSONObject().put("skylightType",type).put("controlType","2"),true,"关闭 / 打开 / 通风")
            }
            out+=Choice("window","车窗",G_BODY,JSONObject().put("controlType","2"),true,"关闭 / 打开 / 通风")
            if(permissions.hasTailgate) out+=Choice("tailgate","尾门",G_BODY,JSONObject().put("controlType","1"),true,"打开 / 关闭尾门")
            if(VehiclePresentation.powertrain(car)!="fuel") out+=Choice("charge_start_stop_control","充电启停",G_ENERGY,JSONObject().put("controlType","1"),true,"开始 / 停止充电")
        }

        // 智云专属预设
        if(platform=="zhiyun") for((action,title) in ConfiguredControl.extras) {
            if(action.startsWith("zhiyun:") && permissions.allows(action)) out+=Choice(action,title,G_BODY,detail="点按直接执行")
        }
        return out
    }

    private fun stspFieldOrder(fields: JSONObject)=listOf("enabled","soc","mode").filter {fields.has(it)}

    fun fieldLabel(key: String): String=when(key) {
        "enabled" -> "开关"
        "soc" -> "充电上限"
        "mode" -> "灯效方案"
        "airControlType" -> "空调开关"
        "temperature" -> "目标温度"
        "controlType" -> "操作方式"
        "level" -> "档位"
        "skylightType" -> "天窗类型"
        else -> key
    }

    /** 某个带参数动作的参数表单定义；"seat" 使用座位 / 模式 / 档位三个选择器，单独在界面里处理。 */
    fun setupFields(choice: Choice,car: JSONObject): List<ParamField> {
        val action=choice.action
        if(STSPFeatureOptions.feature(action)!=null) {
            val fields=STSPFeatureOptions.spec(action)?.optJSONObject("fields") ?: return emptyList()
            return stspFieldOrder(fields).map {key->
                val (values,labels)=paramValues(action,key)
                val default=when(key) {"enabled"->values.indexOf("1");"soc"->values.indexOf("80");else->0}.coerceAtLeast(0)
                ParamField(key,fieldLabel(key),values,labels,default,integer=true)
            }
        }
        val keys=when(action) {
            "basic:AIR_ON" -> listOf("temperature")
            "steering_wheel_control" -> listOf("controlType","level")
            "sunroof" -> listOf("controlType","skylightType")
            "window","tailgate","charge_start_stop_control" -> listOf("controlType")
            else -> emptyList()
        }
        return keys.map {key->
            // 方向盘加热档位为选填：不选则不携带 level，由车端按默认档位处理
            val (values,labels)=paramValues(action,key,blank=action=="steering_wheel_control" && key=="level")
            val wanted=when {
                action=="sunroof" && key=="skylightType" -> car.optString("sunroofType").takeIf {it in values} ?: values.first()
                action=="basic:AIR_ON" && key=="temperature" -> "24"
                action=="steering_wheel_control" && key=="level" -> choice.parameters.opt("level")?.toString()?.takeIf {it in values} ?: ""
                else -> choice.parameters.optString(key).takeIf {it in values} ?: values.first()
            }
            ParamField(key,fieldLabel(key),values,labels,values.indexOf(wanted).coerceAtLeast(0),integer=key=="level")
        }
    }

    /** 按各字段选中的下标组装参数。迎宾灯效关闭时按其协议不携带灯效方案。 */
    fun buildParams(action: String,fields: List<ParamField>,selected: List<Int>): JSONObject {
        val out=JSONObject()
        fields.forEachIndexed {i,f->
            val v=f.values.getOrElse(selected.getOrElse(i){f.defaultIndex}){""}
            if(v.isNotEmpty()) out.put(f.key,if(f.integer) v.toLong() else v)
        }
        if(STSPFeatureOptions.feature(action)=="welcome_light" && out.optInt("enabled",1)==0) out.remove("mode")
        return out
    }

    fun seatParams(modeIndex: Int,placeIndex: Int,gearIndex: Int): JSONObject=
        JSONObject().put(seatPlaces[placeIndex.coerceIn(0,seatPlaces.lastIndex)].first+seatModes[modeIndex.coerceIn(0,seatModes.lastIndex)].first,seatGears[gearIndex.coerceIn(0,seatGears.lastIndex)].first)

    private fun seatTitle(params: JSONObject): String {
        val key=params.keys().asSequence().firstOrNull {it!="times"} ?: return "座椅"
        val code=key.removeSuffix("Heating").removeSuffix("Airy")
        val place=when(code) {"mSeat"->"主驾";"pSeat"->"副驾";else->ControlParameterOptions.seats[code] ?: ""}
        val mode=if(key.endsWith("Heating")) "加热" else "通风"
        return if(params.optString(key)=="0") "关闭$place$mode" else "${place}座椅$mode"
    }

    /** 添加前校验：返回 null 表示通过，否则返回给用户看的原因。 */
    fun validateChoice(action: String,title: String,params: JSONObject,platform: String): String? {
        if(title.isBlank()) return "按钮名称不能为空"
        if(action=="basic:AIR_ON") return if(params.optString("temperature").toIntOrNull() in 16..30) null else "目标温度需在 16–30℃ 之间"
        val error=runCatching {ConfiguredControl.validate(ConfiguredControl(title=title.take(30),action=action,parameters=params),platform)}.exceptionOrNull()
        return if(error==null) null else (error.message ?: "参数不合法")
    }

    /** 按已选参数给出建议按钮名（用户仍可在添加前改名，最多 10 个字）。 */
    fun suggestTitle(choice: Choice,params: JSONObject): String {
        val title=when(choice.action) {
            "basic:AIR_ON" -> params.optString("temperature").takeIf {it.toIntOrNull() in 16..30}?.let {"空调 $it°"} ?: "开启空调"
            "seat" -> seatTitle(params)
            "steering_wheel_control" -> if(params.optString("controlType")=="0") "关闭方向盘加热" else "方向盘加热"+(params.opt("level")?.toString().orEmpty().takeIf {it.isNotEmpty()}?.let {"·${it}档"} ?: "")
            "sunroof" -> when(params.optString("controlType")) {"0"->"关闭天窗";"1"->"打开天窗";else->"天窗通风"}
            "window" -> when(params.optString("controlType")) {"0"->"关车窗";"1"->"开窗";else->"车窗通风"}
            "tailgate" -> if(params.optString("controlType")=="0") "关闭尾门" else "打开尾门"
            "charge_start_stop_control" -> if(params.optString("controlType")=="0") "停止充电" else "开始充电"
            else -> {
                val f=STSPFeatureOptions.feature(choice.action)
                when {
                    f==null -> choice.title
                    f=="charge_limit" -> "充电上限 ${params.optInt("soc",80)}%"
                    f=="charging_flap" -> if(params.optInt("enabled",1)==0) "关闭充电口盖" else "打开充电口盖"
                    f=="charging_port_lock" -> if(params.optInt("enabled",1)==0) "解锁充电枪" else "锁定充电枪"
                    f=="welcome_light" -> if(params.optInt("enabled",1)==0) "关闭迎宾灯效" else "迎宾灯效"
                    params.has("enabled") && params.optInt("enabled",1)==0 -> "关闭"+choice.title
                    else -> choice.title
                }
            }
        }
        return title.take(10)
    }
}
