package io.github.cherycontrol

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class TelemetrySlotConfig(
    val title: String,
    val unit: String,
    val fieldKey: String,
    val showProgress: Boolean = false
) {
    val isRawField get() = fieldKey.startsWith("raw:")
    val rawFieldName get() = if (isRawField) fieldKey.removePrefix("raw:") else ""
}

data class StageBadgeConfig(
    val id: String,
    val enabled: Boolean = true,
    val title: String = "",
    val unit: String = "",
    val fieldKey: String
) {
    val positionName get() = when (id) {
        "frontLeft" -> "左前角标"
        "frontRight" -> "右前角标"
        "backLeft" -> "左后角标"
        "backRight" -> "右后角标"
        else -> id
    }
    val isDefaultTyre get() = fieldKey == "tyre:$id"
}

data class ResolvedStageBadge(
    val valueText: String,
    val unitText: String,
    val subtitleText: String,
    val dotColor: Int,
    val isWarning: Boolean
)

data class HomeTopLayoutConfig(
    val carFirst: Boolean = false,
    val slots: List<TelemetrySlotConfig> = defaultSlots,
    val stageBadges: List<StageBadgeConfig> = defaultStageBadges
) {
    companion object {
        val defaultSlots = listOf(
            TelemetrySlotConfig("", "%", "auto_energy", true),
            TelemetrySlotConfig("", "km", "auto_range", false),
            TelemetrySlotConfig("里程", "km", "odometer", false),
            TelemetrySlotConfig("车辆状态", "", "lock", false)
        )
        val defaultStageBadges = listOf(
            StageBadgeConfig("frontLeft", true, "", "", "tyre:frontLeft"),
            StageBadgeConfig("frontRight", true, "", "", "tyre:frontRight"),
            StageBadgeConfig("backLeft", true, "", "", "tyre:backLeft"),
            StageBadgeConfig("backRight", true, "", "", "tyre:backRight")
        )
    }
}

data class TelemetryFieldPreset(
    val key: String,
    val name: String,
    val defaultTitle: String,
    val defaultUnit: String,
    val defaultProgress: Boolean
)

data class ResolvedTelemetrySlot(
    val value: String,
    val bottomLabel: String,
    val progressPercent: Double?,
    val statusDotColor: Int?,
    val valueColor: Int
)

object HomeTopLayoutStore {
    private const val PREF = "home_top_layout"
    private const val KEY = "config.v1"

    val presets = listOf(
        TelemetryFieldPreset("auto_energy", "自动油量/电量（按车型适配）", "", "%", true),
        TelemetryFieldPreset("auto_range", "自动续航（按车型适配）", "", "km", false),
        TelemetryFieldPreset("fuel", "燃油油量", "油量", "%", true),
        TelemetryFieldPreset("battery", "动力电池电量", "电量", "%", true),
        TelemetryFieldPreset("combined_range", "综合续航（油量续航 + 纯电续航）", "综合续航", "km", false),
        TelemetryFieldPreset("fuel_range", "油量续航（车机剩余续航）", "油量续航", "km", false),
        TelemetryFieldPreset("range", "剩余续航 (mileageSurplus)", "油量续航", "km", false),
        TelemetryFieldPreset("electric_range", "纯电续航", "纯电续航", "km", false),
        TelemetryFieldPreset("cltc_range", "CLTC 纯电续航", "CLTC", "km", false),
        TelemetryFieldPreset("wltc_range", "WLTC 纯电续航", "WLTC", "km", false),
        TelemetryFieldPreset("odometer", "总里程", "里程", "km", false),
        TelemetryFieldPreset("average_fuel", "平均油耗", "油耗", "L", false),
        TelemetryFieldPreset("lock", "门锁状态", "车辆状态", "", false),
        TelemetryFieldPreset("air", "空调状态", "空调", "", false),
        TelemetryFieldPreset("engine", "发动机状态", "发动机", "", false),
        TelemetryFieldPreset("windows", "车窗状态", "车窗", "", false),
        TelemetryFieldPreset("battery_health", "动力电池健康度 SOH", "电池健康", "%", true),
        TelemetryFieldPreset("voltage12v", "12V 电瓶电压", "12V", "V", false),
        TelemetryFieldPreset("inside_temp", "车内温度", "车内", "℃", false),
        TelemetryFieldPreset("outside_temp", "车外温度", "车外", "℃", false),
        TelemetryFieldPreset("charge_status", "充电状态", "充电", "", false),
        TelemetryFieldPreset("avg_speed", "平均车速", "均速", "km/h", false)
    )

    /** 混动车型的首选 8 栏布局：上排 油量/电量/油量续航/纯电续航，下排 综合续航/里程/车辆状态/平均油耗。 */
    val hybridSlots = listOf(
        TelemetrySlotConfig("", "%", "fuel", true),
        TelemetrySlotConfig("", "%", "battery", true),
        TelemetrySlotConfig("", "km", "fuel_range", false),
        TelemetrySlotConfig("", "km", "electric_range", false),
        TelemetrySlotConfig("", "km", "combined_range", false),
        TelemetrySlotConfig("里程", "km", "odometer", false),
        TelemetrySlotConfig("车辆状态", "", "lock", false),
        TelemetrySlotConfig("", "", "average_fuel", false)
    )
    private val legacyDefaultKeys = listOf("auto_energy", "auto_range", "odometer", "lock")
    private val hybridV1DefaultKeys = listOf("fuel", "battery", "auto_range", "electric_range", "odometer", "lock")
    /** 旧版默认布局（未自定义过）才自动升级，用户手动改过的布局保持不变。 */
    fun isLegacyDefault(slots: List<TelemetrySlotConfig>) = slots.map {it.fieldKey} == legacyDefaultKeys || slots.map {it.fieldKey} == hybridV1DefaultKeys

    /** 新增栏位的默认字段：按常用顺序挑第一个当前还没用到的预设。 */
    fun nextAddSlot(existing: List<TelemetrySlotConfig>): TelemetrySlotConfig? {
        val used = existing.map {it.fieldKey}.toSet()
        val order = listOf("combined_range", "fuel_range", "battery", "electric_range", "average_fuel", "battery_health", "voltage12v", "inside_temp", "outside_temp", "charge_status", "avg_speed", "cltc_range", "wltc_range", "air", "engine", "windows")
        val key = order.firstOrNull {it !in used} ?: return null
        val preset = presets.firstOrNull {it.key == key} ?: return null
        return TelemetrySlotConfig(preset.defaultTitle, preset.defaultUnit, preset.key, preset.defaultProgress)
    }

    fun displayName(fieldKey: String): String {
        if (fieldKey.startsWith("tyre:")) {
            val map = mapOf("frontLeft" to "左前胎压", "frontRight" to "右前胎压", "backLeft" to "左后胎压", "backRight" to "右后胎压")
            val pos = fieldKey.removePrefix("tyre:")
            return "默认 · " + (map[pos] ?: pos) + "（兼容低压报警）"
        }
        if (fieldKey.startsWith("raw:")) return "原始字段 · " + fieldKey.removePrefix("raw:")
        return presets.firstOrNull { it.key == fieldKey }?.name ?: fieldKey
    }

    fun load(context: Context): HomeTopLayoutConfig {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null) ?: return HomeTopLayoutConfig()
        return runCatching {
            val j = JSONObject(raw)
            val carFirst = j.optBoolean("carFirst", false)
            val arr = j.optJSONArray("slots")
            val slots = if (arr != null) {
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    TelemetrySlotConfig(
                        title = o.optString("title", ""),
                        unit = o.optString("unit", ""),
                        fieldKey = o.optString("fieldKey", "odometer"),
                        showProgress = o.optBoolean("showProgress", false)
                    )
                }.takeIf { it.size in 2..8 } ?: HomeTopLayoutConfig.defaultSlots
            } else HomeTopLayoutConfig.defaultSlots

            val badgeArr = j.optJSONArray("stageBadges")
            val badges = if (badgeArr != null) {
                (0 until badgeArr.length()).map { i ->
                    val o = badgeArr.getJSONObject(i)
                    val id = o.optString("id", "frontLeft")
                    StageBadgeConfig(
                        id = id,
                        enabled = o.optBoolean("enabled", true),
                        title = o.optString("title", ""),
                        unit = o.optString("unit", ""),
                        fieldKey = o.optString("fieldKey", "tyre:$id")
                    )
                }.takeIf { it.size == 4 } ?: HomeTopLayoutConfig.defaultStageBadges
            } else HomeTopLayoutConfig.defaultStageBadges

            HomeTopLayoutConfig(carFirst, slots, badges)
        }.getOrDefault(HomeTopLayoutConfig())
    }

    fun save(context: Context, config: HomeTopLayoutConfig) {
        val arr = JSONArray()
        config.slots.take(8).forEach { s ->
            arr.put(
                JSONObject()
                    .put("title", s.title)
                    .put("unit", s.unit)
                    .put("fieldKey", s.fieldKey)
                    .put("showProgress", s.showProgress)
            )
        }
        val badgeArr = JSONArray()
        config.stageBadges.take(4).forEach { b ->
            badgeArr.put(
                JSONObject()
                    .put("id", b.id)
                    .put("enabled", b.enabled)
                    .put("title", b.title)
                    .put("unit", b.unit)
                    .put("fieldKey", b.fieldKey)
            )
        }
        val j = JSONObject().put("carFirst", config.carFirst).put("slots", arr).put("stageBadges", badgeArr)
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, j.toString()).apply()
    }

    fun reset(context: Context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    fun rawScalarFields(snapshot: JSONObject): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val keys = snapshot.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k.startsWith("_")) continue
            val v = snapshot.opt(k)
            if (v == null || v == JSONObject.NULL || v is JSONObject || v is JSONArray) continue
            val text = v.toString().trim()
            if (text.isNotEmpty() && text.length <= 80) out.add(k to text)
        }
        return out.sortedBy { it.first }
    }

    fun resolve(
        slot: TelemetrySlotConfig,
        car: JSONObject,
        snapshot: JSONObject,
        ui: UiKit
    ): ResolvedTelemetrySlot {
        val electric = VehiclePresentation.electric(car)
        val customTitle = slot.title.trim()
        val customUnit = slot.unit.trim()

        fun combine(baseTitle: String): String {
            val t = customTitle.ifEmpty { baseTitle }
            return when {
                customUnit.isEmpty() -> t
                t.isEmpty() -> customUnit
                else -> "$t $customUnit"
            }
        }

        var dotColor: Int? = null
        var valueColor: Int = ui.white
        val value: String
        val autoTitle: String

        if (slot.isRawField) {
            val rawKey = slot.rawFieldName
            val rawVal = snapshot.opt(rawKey)
            value = if (rawVal == null || rawVal == JSONObject.NULL || rawVal is JSONObject || rawVal is JSONArray) {
                "—"
            } else {
                rawVal.toString().trim().ifEmpty { "—" }
            }
            autoTitle = rawKey
        } else {
            when (slot.fieldKey) {
                "auto_energy" -> {
                    value = if (electric) VehiclePresentation.battery(snapshot) else VehiclePresentation.number(snapshot.opt("oilSurplus"), true)
                    autoTitle = if (electric) "电量" else "油量"
                }
                "auto_range" -> {
                    value = if (electric) VehiclePresentation.range(snapshot) else VehiclePresentation.combinedRange(snapshot)
                    autoTitle = if (electric) "纯电" else "综合续航"
                }
                "fuel" -> {
                    value = VehiclePresentation.number(snapshot.opt("oilSurplus"), true)
                    autoTitle = "油量"
                }
                "battery" -> {
                    value = VehiclePresentation.battery(snapshot)
                    autoTitle = "电量"
                }
                "range" -> {
                    value = VehiclePresentation.fuelRange(snapshot)
                    autoTitle = "油量续航"
                }
                "fuel_range" -> {
                    value = VehiclePresentation.fuelRange(snapshot)
                    autoTitle = "油量续航"
                }
                "combined_range" -> {
                    value = VehiclePresentation.combinedRange(snapshot)
                    autoTitle = "综合续航"
                }
                "electric_range" -> {
                    value = VehiclePresentation.pureElectricRange(snapshot)
                    autoTitle = "纯电续航"
                }
                "cltc_range" -> {
                    value = VehiclePresentation.number(snapshot.opt("electricitymileageCltc"))
                    autoTitle = "CLTC"
                }
                "wltc_range" -> {
                    value = VehiclePresentation.number(snapshot.opt("electricitymileageWltc"))
                    autoTitle = "WLTC"
                }
                "odometer" -> {
                    value = VehiclePresentation.number(snapshot.opt("odometer"))
                    autoTitle = "里程"
                }
                "average_fuel" -> {
                    value = VehiclePresentation.averageFuel(snapshot)
                    autoTitle = "油耗"
                }
                "lock" -> {
                    val state = StatefulControl.state("LOCK", snapshot)
                    val color = when {
                        state.contains("已锁") -> ui.ready
                        state.contains("解锁") || state.contains("未锁") -> ui.orange
                        else -> ui.secondary
                    }
                    value = state.take(4)
                    dotColor = color
                    valueColor = color
                    autoTitle = "车辆状态"
                }
                "air" -> {
                    val state = StatefulControl.state("AIR", snapshot)
                    val color = when {
                        state.contains("已开") -> ui.mint
                        else -> ui.secondary
                    }
                    value = state.take(4)
                    dotColor = color
                    valueColor = if (state.contains("已开")) ui.mint else ui.white
                    autoTitle = "空调"
                }
                "engine" -> {
                    val state = StatefulControl.state("ENGINE", snapshot)
                    val color = when {
                        state.contains("运行") || state.contains("已启") -> ui.orange
                        else -> ui.secondary
                    }
                    value = state.take(4)
                    dotColor = color
                    valueColor = if (state.contains("运行") || state.contains("已启")) ui.orange else ui.white
                    autoTitle = "发动机"
                }
                "windows" -> {
                    value = (VehicleWindows.summary(snapshot) ?: "未知").take(4)
                    autoTitle = "车窗"
                }
                "battery_health" -> {
                    value = VehiclePresentation.batteryHealth(snapshot)
                    autoTitle = "电池健康"
                }
                "voltage12v" -> {
                    value = VehiclePresentation.voltage12v(snapshot)
                    autoTitle = "12V"
                    valueColor = if (VehiclePresentation.voltage12vLow(snapshot)) ui.orange else ui.white
                }
                "inside_temp" -> {
                    value = VehiclePresentation.insideTemp(snapshot)
                    autoTitle = "车内"
                }
                "outside_temp" -> {
                    value = VehiclePresentation.outsideTemp(snapshot)
                    autoTitle = "车外"
                }
                "charge_status" -> {
                    value = VehiclePresentation.chargeStatus(snapshot).take(4)
                    autoTitle = "充电"
                }
                "avg_speed" -> {
                    value = VehiclePresentation.avgSpeed(snapshot)
                    autoTitle = "均速"
                }
                else -> {
                    val rawVal = snapshot.opt(slot.fieldKey)
                    value = if (rawVal == null || rawVal == JSONObject.NULL) "—" else rawVal.toString().trim().ifEmpty { "—" }
                    autoTitle = slot.fieldKey
                }
            }
        }

        val pct = if (slot.showProgress) value.toDoubleOrNull()?.coerceIn(0.0, 100.0) else null
        return ResolvedTelemetrySlot(
            value = value,
            bottomLabel = combine(autoTitle),
            progressPercent = pct,
            statusDotColor = dotColor,
            valueColor = valueColor
        )
    }

    private val lowCallKeys = mapOf(
        "frontLeft" to "lFrontTyreLowCall",
        "frontRight" to "rFrontTyreLowCall",
        "backLeft" to "lBackTyreLowCall",
        "backRight" to "rBackTyreLowCall"
    )
    private val wheelTitles = mapOf(
        "frontLeft" to "左前",
        "frontRight" to "右前",
        "backLeft" to "左后",
        "backRight" to "右后"
    )

    fun resolveStageBadge(
        badge: StageBadgeConfig,
        car: JSONObject,
        snapshot: JSONObject,
        tyreUnit: String,
        ui: UiKit,
        showTyreTemperature: Boolean = true
    ): ResolvedStageBadge {
        if (badge.fieldKey.startsWith("tyre:")) {
            val pos = badge.fieldKey.removePrefix("tyre:")
            val wheelName = badge.title.trim().ifEmpty { wheelTitles[pos] ?: pos }
            val tyre = TyreReading.from(snapshot).firstOrNull { it.id == pos }
            if (tyre?.pressureKPa != null) {
                val isLow = tyre.pressureKPa < 200.0 || tyre.warning == true
                return ResolvedStageBadge(
                    valueText = tyre.pressureText(tyreUnit),
                    unitText = tyreUnit,
                    subtitleText = if(showTyreTemperature) "$wheelName · ${tyre.temperatureText}" else wheelName,
                    dotColor = if (isLow) ui.orange else ui.ready,
                    isWarning = isLow
                )
            }
            if (tyre?.warning != null) {
                val isLow = tyre.warning
                return ResolvedStageBadge(
                    valueText = if (isLow) "低压报警" else "正常",
                    unitText = "",
                    subtitleText = "${wheelName}胎压",
                    dotColor = if (isLow) ui.orange else ui.ready,
                    isWarning = isLow
                )
            }
            val rawLow = lowCallKeys[pos]?.let { snapshot.optString(it).trim() }
            if (rawLow == "0" || rawLow == "1") {
                val isLow = rawLow == "1"
                return ResolvedStageBadge(
                    valueText = if (isLow) "低压报警" else "正常",
                    unitText = "",
                    subtitleText = "${wheelName}胎压",
                    dotColor = if (isLow) ui.orange else ui.ready,
                    isWarning = isLow
                )
            }
            return ResolvedStageBadge(
                valueText = "—",
                unitText = tyreUnit,
                subtitleText = "$wheelName · — ℃",
                dotColor = ui.secondary,
                isWarning = false
            )
        }

        val resolved = resolve(TelemetrySlotConfig(badge.title, "", badge.fieldKey, false), car, snapshot, ui)
        val unitText = badge.unit.trim()
        val hasValue = resolved.value != "—" && resolved.value != "未知"
        val dot = resolved.statusDotColor ?: if (hasValue) ui.ready else ui.secondary
        return ResolvedStageBadge(
            valueText = resolved.value,
            unitText = if (hasValue) unitText else "",
            subtitleText = resolved.bottomLabel,
            dotColor = dot,
            isWarning = resolved.statusDotColor == ui.orange
        )
    }
}
