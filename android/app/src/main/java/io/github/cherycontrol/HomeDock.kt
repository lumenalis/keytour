package io.github.cherycontrol

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 首页车辆图片下方的一个功能按钮：动作来自“全部车控与自定义”，可带预置参数。
 * 仅影响本机首页展示；点击时是否发送指令仍由当时的权限、车型与车况校验决定。
 */
data class HomeDockItem(
    val id: String = UUID.randomUUID().toString(),
    val action: String,
    val title: String,
    val parameters: JSONObject = JSONObject()
) {
    fun json()=JSONObject().put("id",id).put("action",action).put("title",title).put("parameters",parameters)

    /** 同一动作加同一参数视为同一按钮，用于去重。 */
    fun key(): String=action+"|"+parameters.toString()

    companion object {
        fun parse(j: JSONObject): HomeDockItem?=runCatching {
            val action=j.getString("action").trim()
            val title=j.getString("title").trim()
            require(action.isNotEmpty() && title.isNotEmpty())
            HomeDockItem(j.optString("id").ifBlank {UUID.randomUUID().toString()},action,title.take(12),j.optJSONObject("parameters") ?: JSONObject())
        }.getOrNull()
    }
}

/**
 * 首页按钮的读取、保存、迁移与展示辅助。
 * 0.5.1 及以前保存的是固定按钮 id 的逗号串（air,vent,close,tailgate,sunroof,location），首次读取时换算为等价动作。
 */
object HomeDock {
    const val MAX=8
    const val PAGE_CLIMATE="page:climate"
    const val PAGE_SUNROOF="page:sunroof"
    const val PAGE_TAILGATE="page:tailgate"
    const val PAGE_LOCATION="page:location"
    const val PAGE_CONTROLS="page:controls"
    private const val PREFS="home_dock"
    private const val KEY="items"
    private const val LEGACY_KEY="tiles"

    private val legacy=linkedMapOf(
        "air" to (PAGE_CLIMATE to "空调"),
        "vent" to ("basic:VENT" to "车窗通风"),
        "close" to ("basic:CLOSE" to "关车窗"),
        "tailgate" to (PAGE_TAILGATE to "尾门开关"),
        "sunroof" to (PAGE_SUNROOF to "天窗控制"),
        "location" to (PAGE_LOCATION to "车辆位置")
    )

    /** 0.6.19 起默认快捷坞只保留与三个主操作不重复的入口（尾门 / 天窗 / 全部控制）。 */
    fun defaults(): List<HomeDockItem> = listOf(
        HomeDockItem(id="preset:"+PAGE_TAILGATE,action=PAGE_TAILGATE,title="尾门"),
        HomeDockItem(id="preset:"+PAGE_SUNROOF,action=PAGE_SUNROOF,title="天窗"),
        HomeDockItem(id="preset:"+PAGE_CONTROLS,action=PAGE_CONTROLS,title="全部控制")
    )

    /** 0.6.18 及以前的默认 6 项；仍然是这套默认值的安装自动迁移到 [defaults]，手动改过的保留。 */
    private fun legacyDefaults(): List<HomeDockItem> = legacy.values.map {HomeDockItem(id="preset:"+it.first,action=it.first,title=it.second)}

    private fun isLegacyDefault(items: List<HomeDockItem>): Boolean =
        items.map {it.action to it.title}==legacyDefaults().map {it.action to it.title}

    /** 旧版逗号串 → 动作按钮；未知 id 丢弃，重复项只留一个。 */
    fun migrateLegacy(raw: String?): List<HomeDockItem> {
        if(raw==null) return defaults()
        val items=raw.split(',').map {it.trim()}.mapNotNull {legacy[it]}.distinctBy {it.first}.take(MAX).map {HomeDockItem(id="preset:"+it.first,action=it.first,title=it.second)}
        return if(isLegacyDefault(items)) defaults() else items
    }

    fun sanitize(items: List<HomeDockItem>): List<HomeDockItem> =
        items.filter {it.action.isNotBlank() && it.title.isNotBlank()}.distinctBy {it.key()}.take(MAX)

    /** 已保存的按钮列表：仍然是旧版 6 项默认值时迁移为新默认；用户手动改过的原样保留。 */
    fun normalize(items: List<HomeDockItem>): List<HomeDockItem> {
        val clean=sanitize(items)
        return if(isLegacyDefault(clean)) defaults() else clean
    }

    fun load(c: Context): List<HomeDockItem> {
        val p=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
        val raw=p.getString(KEY,null)
        if(raw!=null) {
            val parsed=runCatching {val a=JSONArray(raw);(0 until a.length()).mapNotNull {a.optJSONObject(it)?.let(HomeDockItem::parse)}}.getOrNull()
            if(parsed!=null) {
                val clean=sanitize(parsed)
                val normalized=normalize(clean)
                // normalize 每次都会生成新列表，只能比较内容是否真的变化，避免每次渲染首页都重写 prefs。
                if(normalized.map {it.json().toString()}!=clean.map {it.json().toString()}) save(c,normalized)
                return normalized
            }
        }
        return sanitize(migrateLegacy(if(p.contains(LEGACY_KEY)) p.getString(LEGACY_KEY,"") else null))
    }

    fun save(c: Context,items: List<HomeDockItem>) {
        val clean=sanitize(items)
        c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString(KEY,JSONArray(clean.map {it.json()}).toString()).remove(LEGACY_KEY).apply()
    }

    fun reset(c: Context) {c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().remove(KEY).remove(LEGACY_KEY).apply()}

    fun canAdd(current: List<HomeDockItem>,candidate: HomeDockItem)=current.size<MAX && current.none {it.key()==candidate.key()}

    fun icon(action: String): Int=when(action) {
        PAGE_CONTROLS -> R.drawable.ic_grid
        PAGE_LOCATION,"find_car","basic:FIND" -> R.drawable.ic_location
        PAGE_TAILGATE,"tailgate","basic:TAIL_OPEN","basic:TAIL_CLOSE" -> R.drawable.ic_car
        PAGE_SUNROOF,"sunroof" -> R.drawable.ic_raise
        PAGE_CLIMATE,"air","toggle:AIR","basic:AIR_ON","basic:AIR_OFF" -> R.drawable.ic_fan
        "seat" -> R.drawable.ic_person
        "steering_wheel_control" -> R.drawable.ic_fan
        "toggle:LOCK","lock","basic:LOCK" -> R.drawable.ic_lock
        "basic:UNLOCK" -> R.drawable.ic_unlock
        "toggle:ENGINE","engine","basic:START","basic:STOP","charge_start_stop_control" -> R.drawable.ic_power
        "window","toggle:WINDOW","basic:VENT","basic:OPEN" -> R.drawable.ic_window
        "basic:CLOSE" -> R.drawable.ic_raise
        else -> when {
            action.startsWith("zhiyun:sunroof") -> R.drawable.ic_raise
            action.startsWith("zhiyun:") -> R.drawable.ic_car
            else -> featureIcon(action)
        }
    }

    private fun featureIcon(action: String): Int {
        val f=STSPFeatureOptions.feature(action) ?: return R.drawable.ic_car
        return when(f) {
            "rapid_cool","rapid_heat","air_clean","high_temperature_sterilize","green_cabin","pet_mode","camping_mode","air_purifier","nap_mode","battery_preheat" -> R.drawable.ic_fan
            "low_beam","welcome_light" -> R.drawable.ic_find
            "sentinel_mode","defense_mode","charging_port_lock" -> R.drawable.ic_lock
            "vehicle_power","phev_power","charging_flap" -> R.drawable.ic_power
            "vehicle_inspection" -> R.drawable.ic_check
            else -> R.drawable.ic_car
        }
    }

    /** 按钮图标底色；null 表示使用主题强调色。 */
    fun tint(action: String): Int?=when(action) {
        PAGE_CLIMATE,"air","toggle:AIR","basic:AIR_ON","basic:AIR_OFF" -> 0xFF0EA5E9.toInt()
        "window","toggle:WINDOW","basic:VENT","basic:OPEN","basic:CLOSE" -> 0xFF14B8A6.toInt()
        PAGE_SUNROOF,"sunroof" -> 0xFF6366F1.toInt()
        PAGE_TAILGATE,"tailgate","basic:TAIL_OPEN","basic:TAIL_CLOSE","find_car","basic:FIND" -> 0xFFF59E0B.toInt()
        PAGE_LOCATION -> 0xFF10B981.toInt()
        "seat" -> 0xFFEC4899.toInt()
        "steering_wheel_control" -> 0xFFF97316.toInt()
        "toggle:LOCK","lock","basic:LOCK","basic:UNLOCK" -> 0xFFF97316.toInt()
        else -> null
    }

    /** 车况高亮：开启中 / 未锁车 / 通风中等“非默认”状态。 */
    fun active(action: String,parameters: JSONObject,snapshot: JSONObject): Boolean=when(action) {
        "toggle:LOCK" -> snapshot.optString("doorLock")=="1"
        "basic:LOCK","lock" -> snapshot.optString("doorLock")=="0"
        "toggle:AIR","basic:AIR_ON","air",PAGE_CLIMATE -> snapshot.optString("airState")=="0"
        "toggle:ENGINE","basic:START","engine" -> snapshot.optString("engineState")=="1"
        "toggle:WINDOW","basic:VENT" -> VehicleWindows.summary(snapshot)=="通风中"
        "window" -> parameters.optString("controlType")=="2" && VehicleWindows.summary(snapshot)=="通风中"
        else -> false
    }

    /** 危险或易误触的动作保留长按触发；全局“每次确认”开启后改由确认弹窗把关。 */
    fun needsHold(action: String,confirmPref: Boolean,holdUnlock: Boolean=true,holdEngine: Boolean=true,zhiyun: Boolean=false): Boolean {
        if(confirmPref) return false
        return when(action) {
            "basic:UNLOCK" -> holdUnlock
            "basic:START","basic:STOP" -> holdEngine
            "basic:OPEN","basic:TAIL_OPEN","basic:TAIL_CLOSE",PAGE_TAILGATE,"tailgate","window","engine" -> !zhiyun
            else -> false
        }
    }

    /** 编辑器里的副标题：带参数的动作显示预置参数，智能开关提示按车况切换。 */
    fun subtitle(item: HomeDockItem): String=when {
        item.action.startsWith("page:") -> ""
        item.action.startsWith("toggle:") -> "按车况切换"
        item.parameters.length()==0 -> ""
        else -> ControlParameterOptions.summary(ConfiguredControl(title=item.title,action=item.action,parameters=item.parameters))
    }
}
