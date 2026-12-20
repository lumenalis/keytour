package io.github.cherycontrol

import java.util.Locale
import kotlin.math.ceil

/** 估算慢充时间窗所需的车辆参数（使用者在充电停充页自行填写）。 */
data class ChargeSettings(
    val batteryKwh: Double = ChargePlanner.DEFAULT_BATTERY_KWH,
    val powerKw: Double = ChargePlanner.DEFAULT_POWER_KW,
    val marginPct: Double = ChargePlanner.DEFAULT_MARGIN_PCT,
)

/** 一次「充到目标 SOC 停充」的时间窗计划。 */
data class ChargePlan(
    val socNow: Double,
    val target: Int,
    val minutes: Int,
    val startMinute: Int,
    val endMinute: Int,
    val startLabel: String,
    val endLabel: String,
    val capped: Boolean,
    val warning: String?,
)

/**
 * 把「充到目标 SOC 停充」换算成车机可执行的慢充预约时间窗参数：
 * `charge_schedule(enabled=1, repeat=0, start_minute=现在, duration_minutes=预计分钟数)`。
 * 纯函数，不进行网络或车控请求。
 */
object ChargePlanner {
    const val DEFAULT_BATTERY_KWH = 45.0
    const val DEFAULT_POWER_KW = 7.0
    const val DEFAULT_MARGIN_PCT = 0.5

    fun ratePerMinute(batteryKwh: Double, powerKw: Double): Double {
        require(batteryKwh in 5.0..200.0) { "电池容量需在 5-200 kWh 之间" }
        require(powerKw in 1.0..50.0) { "慢充功率需在 1-50 kW 之间" }
        return powerKw / batteryKwh * 100.0 / 60.0
    }

    fun clock(minuteOfDay: Int): String {
        require(minuteOfDay in 0..1439) { "时间超出范围" }
        return String.format(Locale.ROOT, "%02d:%02d", minuteOfDay / 60, minuteOfDay % 60)
    }

    /**
     * @param socNow 当前动力电池 SOC（0-100）
     * @param target 目标 SOC（1-100）
     * @param nowMinute 当前本地时间（当天 0 点起的分钟数）
     * @throws IllegalArgumentException 参数无效、SOC 已达标或已临近零点
     */
    fun plan(socNow: Double, target: Int, settings: ChargeSettings, nowMinute: Int): ChargePlan {
        require(socNow.isFinite() && socNow in 0.0..100.0) { "车况未上报有效电量，请稍后重试" }
        require(target in 1..100) { "目标电量需在 1-100 之间" }
        require(settings.marginPct.isFinite() && settings.marginPct in 0.0..10.0) { "预留电量需在 0-10% 之间" }
        require(nowMinute in 0..1439) { "当前时间异常" }
        val rate = ratePerMinute(settings.batteryKwh, settings.powerKw)
        if (socNow >= target) {
            throw IllegalArgumentException(
                String.format(Locale.ROOT, "当前 SOC %.1f%% 已不低于目标 %d%%，无需充电", socNow, target)
            )
        }
        val need = target - socNow + settings.marginPct
        val rawMinutes = ceil(need / rate).toInt().coerceAtLeast(1)
        // 时间窗命令只携带时刻（HHMM），跨零点会回绕，因此截断到当天 23:59。
        val limit = 1439 - nowMinute
        require(limit >= 1) { "已临近零点，请过零点后再试" }
        val capped = rawMinutes > limit
        val minutes = if (capped) limit else rawMinutes
        val endMinute = nowMinute + minutes
        val warning = if (capped) "距零点不足，时间窗已截断到 23:59，可能充不到目标；过零点后请重新下发" else null
        return ChargePlan(
            socNow = socNow,
            target = target,
            minutes = minutes,
            startMinute = nowMinute,
            endMinute = endMinute,
            startLabel = clock(nowMinute),
            endLabel = clock(endMinute),
            capped = capped,
            warning = warning,
        )
    }
}
