package io.github.cherycontrol.jetourble

/**
 * 无感解锁/上锁的去抖判定（纯函数，便于单测）。
 *
 * 走近用快通道：每来一个 RSSI 样本就判定，取最近约 0.8 秒的截尾快均值，连续 [NEAR_CONFIRM] 个样本
 * 越过近阈值才解锁 —— 不用等 1Hz 的 O 位置包，也少了 20 点长窗口的滞后。
 * 远离仍用慢通道：20 点截尾均值连续 [FAR_CONFIRM] 个样本（约 1.2 秒）低于远阈值才上锁，避免在车旁误锁。
 */
object AutoGate {
    /** 走近确认样本数（10Hz 采样约 0.2 秒）；均值本身已做 0.8 秒截尾平滑。 */
    const val NEAR_CONFIRM = 2

    /** 远离确认样本数（10Hz 采样约 1.2 秒），沿用原「连续 2 次 × 1 秒」的去抖强度。 */
    const val FAR_CONFIRM = 12

    data class Result(val nearStreak: Int, val farStreak: Int, val action: String?)

    /**
     * @param fastAvg 最近约 0.8 秒的截尾快均值（走近判定用）
     * @param avg     20 点截尾均值（远离判定用）
     */
    fun next(
        nearStreak: Int, farStreak: Int, fastAvg: Double, avg: Double,
        nearRssi: Int, farRssi: Int,
        canUnlock: Boolean, canLock: Boolean,
    ): Result {
        if (fastAvg >= nearRssi) {
            val n = nearStreak + 1
            val action = if (canUnlock && n >= NEAR_CONFIRM) "unlock" else null
            return Result(if (action != null) 0 else n, 0, action)
        }
        if (avg <= farRssi) {
            val f = farStreak + 1
            val action = if (canLock && f >= FAR_CONFIRM) "lock" else null
            return Result(0, if (action != null) 0 else f, action)
        }
        return Result(0, 0, null)
    }
}

/**
 * 无感状态机（纯函数，便于单测）：防止「自动上锁失败 / 断链重连」后卡在已解锁状态、
 * 之后走近永远不再解锁（0.6.2 日志中 09:14–09:28 连续 7 分钟零次「判定走近」）。
 *
 * 状态语义：
 * - autoNear：本次是「自动解锁」后等待走远上锁（手动解锁不自动上锁）；
 * - autoLockState：unknown / unlocked / locked；
 * - lockRetryArmed：上锁连续失败或重连复位后，仍允许在远处再尝试一次上锁，避免车门其实还开着却没锁；
 * - lockFails：连续自动上锁失败次数。
 */
object AutoRecovery {
    /** 自动上锁连续失败达到该次数 → 先复位为 unknown + armed，远处再试一次，仍失败则彻底复位等待走近解锁。 */
    const val MAX_LOCK_FAILS = 2

    data class State(
        val autoNear: Boolean = false,
        val autoLockState: String = "unknown",
        val lockRetryArmed: Boolean = false,
        val lockFails: Int = 0,
    )

    fun canUnlock(autoUnlock: Boolean, s: State): Boolean =
        autoUnlock && !s.autoNear && s.autoLockState != "unlocked"

    fun canLock(autoLock: Boolean, s: State): Boolean =
        autoLock && ((s.autoNear && s.autoLockState == "unlocked") || s.lockRetryArmed)

    /** 判定走近、发起自动解锁前调用（保持 autoNear=true，失败时回调复位）。 */
    fun onAutoUnlockStart(s: State): State = s.copy(autoNear = true)

    /** 解锁成功（自动或手动/云控）。手动解锁时 autoNear 原本为 false，保持不自动上锁。 */
    fun onUnlockOk(s: State): State =
        s.copy(autoLockState = "unlocked", lockRetryArmed = false, lockFails = 0)

    /** 自动解锁失败：复位 autoNear，冷却后可再次走近判定。 */
    fun onAutoUnlockFail(s: State): State = s.copy(autoNear = false)

    /** 上锁成功（自动、手动或云控）。 */
    fun onLockOk(): State = State(autoNear = false, autoLockState = "locked")

    data class LockFail(val state: State, val fails: Int, val stage: String)

    /**
     * 自动上锁失败：
     * - 第 1 次：保持 unlocked/autoNear，冷却后重试；
     * - 第 2 次：复位为 unknown + armed（允许远处再试一次上锁），同时走近时可重新解锁；
     * - armed 状态下再失败：彻底复位（unknown、不 armed），不再无限重试，走近时重新判定。
     */
    fun onAutoLockFail(s: State): LockFail {
        val fails = s.lockFails + 1
        val armedAttempt = s.lockRetryArmed && s.autoLockState != "unlocked"
        return when {
            armedAttempt -> LockFail(State(), fails, "give-up")
            fails >= MAX_LOCK_FAILS -> LockFail(
                State(autoNear = false, autoLockState = "unknown", lockRetryArmed = true, lockFails = 0),
                fails, "reset-armed"
            )
            else -> LockFail(s.copy(lockFails = fails), fails, "retry")
        }
    }

    /**
     * 断链/重连复位：不再永久停在「已解锁 + 已判定走近」。
     * 之前是自动解锁等待上锁 → 复位为 unknown 并 armed（重连后在远处还能补上锁，走近能重新解锁）；
     * 之前已 armed → 保持 armed。
     */
    fun onLinkReset(s: State): State {
        val pendingAutoLock = s.autoLockState == "unlocked" && s.autoNear
        return State(
            autoNear = false,
            autoLockState = "unknown",
            lockRetryArmed = s.lockRetryArmed || pendingAutoLock,
            lockFails = 0,
        )
    }
}
