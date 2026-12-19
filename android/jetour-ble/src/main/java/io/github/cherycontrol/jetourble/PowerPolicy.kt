package io.github.cherycontrol.jetourble

/**
 * 低功耗重连 / 远距待机策略（纯函数，便于单测）。
 *
 * 设计目标：随时能连上，又尽量不耗电。
 * - 断开后的前 [FAST_RETRIES] 次用快速扫描恢复（走动、遮挡、干扰导致的短时断开）；
 * - 之后转入低功耗待机：系统 autoConnect（蓝牙芯片级等待）+ 过滤后的低频窗口扫描，永不放弃；
 * - 已锁车且 RSSI 均值持续 ≤ [FAR_SLEEP_RSSI] 达到 [FAR_SLEEP_HOLD_MS]：主动断开 GATT，
 *   释放连接与唤醒锁，交给 autoConnect 等待靠近（避免手机在家、车在楼下时全天维持 100ms 采样）。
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
    const val WINDOW_GAP_SCREEN_ON_MS = 4_000L
    const val WINDOW_GAP_SCREEN_OFF_MS = 15_000L

    fun lowPower(attempt: Int, preferLowPower: Boolean): Boolean =
        preferLowPower || attempt > FAST_RETRIES

    fun firstDelayMs(attempt: Int, lowPower: Boolean): Long =
        if (lowPower) 1_500L else 2_500L * attempt

    /** avg 为 0 / 无效值不触发；仅在已锁车（含 unknown）且持续远距时休眠。 */
    fun shouldSleepFar(avg: Double, locked: Boolean, farMs: Long): Boolean =
        locked && avg in -127.0..FAR_SLEEP_RSSI && farMs >= FAR_SLEEP_HOLD_MS

    fun windowGapMs(screenOn: Boolean): Long =
        if (screenOn) WINDOW_GAP_SCREEN_ON_MS else WINDOW_GAP_SCREEN_OFF_MS
}
