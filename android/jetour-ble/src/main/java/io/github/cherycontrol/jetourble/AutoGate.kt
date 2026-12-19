package io.github.cherycontrol.jetourble

/**
 * 无感解锁/上锁的去抖判定：RSSI 截尾均值连续 [CONFIRM_SAMPLES] 次越过阈值才动作，
 * 避免手机口袋里信号抖动导致误触发，也让默认阈值可以放宽到更远的距离。
 * 纯函数，便于单测。
 */
object AutoGate {
    const val CONFIRM_SAMPLES = 2

    data class Result(val nearStreak: Int, val farStreak: Int, val action: String?)

    fun next(
        nearStreak: Int, farStreak: Int, avg: Double,
        nearRssi: Int, farRssi: Int,
        canUnlock: Boolean, canLock: Boolean,
    ): Result {
        if (avg >= nearRssi) {
            val n = nearStreak + 1
            val action = if (canUnlock && n >= CONFIRM_SAMPLES) "unlock" else null
            return Result(if (action != null) 0 else n, 0, action)
        }
        if (avg <= farRssi) {
            val f = farStreak + 1
            val action = if (canLock && f >= CONFIRM_SAMPLES) "lock" else null
            return Result(0, if (action != null) 0 else f, action)
        }
        return Result(0, 0, null)
    }
}
