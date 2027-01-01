package io.github.cherycontrol.jetourble

/**
 * 蓝牙断开后的「官方云端补上锁」判定（纯函数，便于单测）。
 *
 * 背景：蓝牙断开通常意味着手机离开车或链路失效；若断开时车辆仍是解锁态，
 * 而重连又迟迟不成功，车门可能长时间未锁。这里给出何时补锁、何时等待重连、何时放弃的判定。
 *
 * 0.6.25：正在扫描/连接/发现/握手期间也不再发云端补锁（刚回到车旁先等连上），
 * 同一次离开只允许开一轮补锁（由 KeyManager 的 cloudLockRound / cloudLockBlocked 配合）。
 */
object CloudLockFallback {
    /** 断开后先等这么久，给 BLE 自动重连与用户回到车旁留出时间。 */
    const val GRACE_MS = 10_000L
    /** 正在扫描/连接/发现/握手时每次多等的时间。 */
    const val PROBE_DELAY_MS = 5_000L
    /** 云端补锁未成功时的重试间隔（只再试 1 次）。 */
    const val RETRY_MS = 20_000L
    /** 重连进行中单轮最多等待的次数（约 60 秒）；超过后结束本轮，不在重连过程中抢发云端锁车。 */
    const val MAX_PROBES = 12
    /** 云端补锁最多尝试次数。 */
    const val MAX_ATTEMPTS = 2

    /** 蓝牙丢失刹那：用户开启「远离自动上锁」、服务仍常驻，且断开时车辆处于解锁或待补锁状态 → 安排补锁。 */
    fun armedOnLinkLost(s: AutoRecovery.State, autoEnabled: Boolean, autoLock: Boolean, keepAlive: Boolean): Boolean =
        keepAlive && autoEnabled && autoLock && (s.autoLockState == "unlocked" || s.lockRetryArmed)

    /** 到点时是否仍需要补锁：已重新连上（READY）或已确认上锁（locked）就不必再补。 */
    fun stillNeeded(linkState: String, lockedState: String): Boolean =
        linkState != "READY" && lockedState != "locked"

    /** 蓝牙是否正处于「扫描 / 连接 / 发现 / 握手」的建链过程中。 */
    fun isLinking(linkState: String): Boolean =
        linkState in setOf("SCANNING", "CONNECTING", "DISCOVERING", "HANDSHAKING")

    /**
     * 建链过程中暂不发云端补锁，过 [PROBE_DELAY_MS] 再看一次（最多 [MAX_PROBES] 次）。
     * 已断开（DISCONNECTED / ERROR）或低功耗待机（WAITING）属于真正失联，不等待。
     */
    fun shouldWait(linkState: String, probes: Int): Boolean =
        isLinking(linkState) && probes < MAX_PROBES

    /**
     * 同一次离开只允许开一轮补锁：已有待发/进行中的一轮（roundActive），
     * 或本轮已尝试满/被车端明确拒绝（blocked）后，不因反复断连无限重开；
     * 重新连上（READY）、手动/自动解锁成功或手动断开后恢复。
     */
    fun canOpenRound(roundActive: Boolean, blocked: Boolean): Boolean = !roundActive && !blocked
}
