package io.github.cherycontrol.jetourble

/**
 * 蓝牙断开后的「官方云端补上锁」判定（纯函数，便于单测）。
 *
 * 背景：蓝牙断开通常意味着手机离开车或链路失效；若断开时车辆仍是解锁态，
 * 而重连又迟迟不成功，车门可能长时间未锁。这里给出何时补锁、何时等待重连、何时放弃的判定。
 */
object CloudLockFallback {
    /** 断开后先等这么久，给 BLE 自动重连与用户回到车旁留出时间。 */
    const val GRACE_MS = 10_000L
    /** 正在连接/发现/握手时每次多等的时间。 */
    const val PROBE_DELAY_MS = 5_000L
    /** 云端补锁未成功时的重试间隔（只再试 1 次）。 */
    const val RETRY_MS = 20_000L
    /** 连接进行中最多观察的次数。 */
    const val MAX_PROBES = 2
    /** 云端补锁最多尝试次数。 */
    const val MAX_ATTEMPTS = 2

    /** 蓝牙丢失刹那：用户开启「远离自动上锁」、服务仍常驻，且断开时车辆处于解锁或待补锁状态 → 安排补锁。 */
    fun armedOnLinkLost(s: AutoRecovery.State, autoEnabled: Boolean, autoLock: Boolean, keepAlive: Boolean): Boolean =
        keepAlive && autoEnabled && autoLock && (s.autoLockState == "unlocked" || s.lockRetryArmed)

    /** 到点时是否仍需要补锁：已重新连上（READY）或已确认上锁（locked）就不必再补。 */
    fun stillNeeded(linkState: String, lockedState: String): Boolean =
        linkState != "READY" && lockedState != "locked"

    /** 正在重连（连接/发现/握手）且还没观察够次数 → 再等一等，避免刚回到车旁就被云端上锁。 */
    fun shouldWait(linkState: String, probes: Int): Boolean =
        linkState in setOf("CONNECTING", "DISCOVERING", "HANDSHAKING") && probes < MAX_PROBES
}
