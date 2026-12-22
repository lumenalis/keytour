package io.github.cherycontrol.jetourble

/**
 * 低功耗重连 / 远距待机策略（纯函数，便于单测）。
 *
 * 设计目标：随时能连上，又尽量不耗电。
 * - 断开后的前 [FAST_RETRIES] 次用快速扫描恢复（走动、遮挡、干扰导致的短时断开）；
 * - 之后转入低功耗待机：系统 autoConnect（蓝牙芯片级等待）+ 过滤后的低频窗口扫描，永不放弃；
 * - 已锁车且 RSSI 均值持续 ≤ [FAR_SLEEP_RSSI] 达到 [FAR_SLEEP_HOLD_MS]：主动断开 GATT，
 *   释放连接与唤醒锁，交给 autoConnect 等待靠近（避免手机在家、车在楼下时全天维持 100ms 采样）；
 * - 运动传感器自适应分档（v0.5.0，仅影响窗口扫描间隔，不改变 autoConnect 主路径）：
 *   走动中（最近 [MOVING_HOLD_MS] 内检测到迈步/显著运动）→ 加速窗 [MOVING_GAP_MS]；
 *   无运动超过 [STILL_HOLD_MS] → 静止降频窗 [STILL_GAP_MS]；其余为默认 [WINDOW_GAP_SCREEN_OFF_MS]。
 */
object PowerPolicy {
    /** 断开后仍用快速连续扫描的次数；超过后进入低功耗待机。 */
    const val FAST_RETRIES = 3

    /** 远距待机阈值（dBm 均值）：比默认上锁阈值 -84 稍高，确保车已锁且人明显不在车边。 */
    const val FAR_SLEEP_RSSI = -82.0

    /** 远距条件需持续满足的时长（毫秒）。 */
    const val FAR_SLEEP_HOLD_MS = 90_000L

    /** 低功耗待机时每次窗口扫描的持续时长。 */
    const val WINDOW_SCAN_MS = 2_500L

    /** 两次窗口扫描之间的间隔：亮屏时短、灭屏时长（autoConnect 仍是主路径）。 */
    const val WINDOW_GAP_SCREEN_ON_MS = 3_000L
    const val WINDOW_GAP_SCREEN_OFF_MS = 12_000L

    /** 运动档：走动中加速间隔（灭屏）。0.6.3 起缩短，走近时更快发现车机广播。 */
    const val MOVING_GAP_MS = 2_500L

    /** 静止档：长时间无运动后降频间隔（灭屏）。 */
    const val STILL_GAP_MS = 25_000L

    /** 最后一次运动事件后维持「运动档」的时长；超过后退回默认档。 */
    const val MOVING_HOLD_MS = 10_000L

    /** 无运动持续多久视为「静止档」。 */
    const val STILL_HOLD_MS = 45_000L

    /** 由非运动档切入运动档时立即触发一轮扫描；两次运动触发扫描的最小间隔。 */
    const val MOTION_COOLDOWN_MS = 3_000L

    /** 运动触发后延迟多久开始扫描（毫秒）。 */
    const val MOTION_TRIGGER_DELAY_MS = 250L

    /** 运动传感器自适应档位（只决定窗口扫描间隔与即时触发，不影响连接/协议）。 */
    enum class MotionLevel { MOVING, NORMAL, STILL }

    fun lowPower(attempt: Int, preferLowPower: Boolean): Boolean =
        preferLowPower || attempt > FAST_RETRIES

    /** 断开后的重连等待：快速重试 0.8 / 1.6 / 2.4 秒；低功耗待机 1.0 秒后再挂 autoConnect + 窗口扫描。 */
    fun firstDelayMs(attempt: Int, lowPower: Boolean): Long =
        if (lowPower) 1_000L else 800L * attempt

    /** avg 为 0 / 无效值不触发；仅在已锁车（含 unknown）且持续远距时休眠。 */
    fun shouldSleepFar(avg: Double, locked: Boolean, farMs: Long): Boolean =
        locked && avg in -127.0..FAR_SLEEP_RSSI && farMs >= FAR_SLEEP_HOLD_MS

    /**
     * 根据「最近一次运动事件时间」计算当前运动档：
     * 最近 [MOVING_HOLD_MS] 内有运动 → MOVING；超过 [STILL_HOLD_MS] 无运动 → STILL；其间 NORMAL。
     * lastMotionAt <= 0（尚未收到任何运动事件/刚启动）按 NORMAL 处理，避免误判为长时间静止。
     */
    fun motionLevel(now: Long, lastMotionAt: Long): MotionLevel {
        if (lastMotionAt <= 0L) return MotionLevel.NORMAL
        val since = now - lastMotionAt
        return when {
            since <= MOVING_HOLD_MS -> MotionLevel.MOVING
            since >= STILL_HOLD_MS -> MotionLevel.STILL
            else -> MotionLevel.NORMAL
        }
    }

    /** 窗口扫描间隔：亮屏固定短间隔；灭屏按运动档分档（运动 3.5s / 默认 15s / 静止 30s）。 */
    fun windowGapMs(screenOn: Boolean, level: MotionLevel = MotionLevel.NORMAL): Long = when {
        screenOn -> WINDOW_GAP_SCREEN_ON_MS
        level == MotionLevel.MOVING -> MOVING_GAP_MS
        level == MotionLevel.STILL -> STILL_GAP_MS
        else -> WINDOW_GAP_SCREEN_OFF_MS
    }
}
