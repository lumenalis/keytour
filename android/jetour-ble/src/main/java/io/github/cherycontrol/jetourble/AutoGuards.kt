package io.github.cherycontrol.jetourble

/**
 * 车控失败分类（纯函数，便于单测）：把车端回执码 / 云端提示翻译成人话，
 * 并判断是否属于「车辆明确拒绝」（重试或云端兜底结果相同，不应再循环尝试）。
 *
 * 0.6.25 背景：车友日志中车辆启动后 PEPS 处于非远程模式，BLE 回执 0x79 与云端「PEPS非远程模式」一一对应，
 * 旧逻辑把 0x79 当通信失败 → 云端兜底 → 2.5 秒后自动解锁重试，形成约每 3 秒一轮的死循环。
 */
object CommandFailure {
    const val STATUS_NON_REMOTE = 0x79
    const val STATUS_DOOR_OPEN = 0x04
    const val STATUS_DOOR_OPEN_ALT = 0x0f
    const val STATUS_NOT_ALLOWED = 0x02

    private val STATUS_RE = Regex("""status=0x([0-9a-fA-F]{2})""")

    /** 从失败文本里取 `status=0xNN` 回执码；没有则返回 null。 */
    fun status(msg: String): Int? = STATUS_RE.find(msg)?.groupValues?.getOrNull(1)?.toIntOrNull(16)

    /** 车辆处于启动/非远程模式（PEPS 不接受远程控车）。 */
    fun isNonRemote(msg: String): Boolean =
        status(msg) == STATUS_NON_REMOTE || msg.contains("非远程") || msg.contains("PEPS非远程")

    /** 有车门/尾门未关好（自动上锁失败的最常见原因）。 */
    fun isDoorOpen(msg: String): Boolean =
        status(msg) == STATUS_DOOR_OPEN || status(msg) == STATUS_DOOR_OPEN_ALT ||
            msg.contains("车门未关") || msg.contains("尾门未关") || msg.contains("引擎盖未关")

    /** 回执码的人话解释；未知返回 null。 */
    fun receiptText(st: Int): String? = when (st) {
        STATUS_NON_REMOTE -> "车辆处于启动/非远程模式（行驶或上电中，车端不接受远程控车）"
        STATUS_DOOR_OPEN, STATUS_DOOR_OPEN_ALT -> "有车门或尾门未关好"
        STATUS_NOT_ALLOWED -> "车辆当前状态不允许该操作"
        else -> null
    }

    /** 把失败文本里已知的回执码/云端提示补上人话（保留原文便于排查，且仍可被 [isNonRemote] 等识别）。 */
    fun human(msg: String): String {
        if (msg.isBlank()) return msg
        val known = when {
            isNonRemote(msg) -> "车辆处于启动/非远程模式（行驶或上电中，车端不接受远程控车）"
            isDoorOpen(msg) -> "有车门或尾门未关好"
            status(msg) == STATUS_NOT_ALLOWED -> "车辆当前状态不允许该操作（如已锁车/已启动）"
            else -> return msg
        }
        return if (msg.contains(known)) msg else "$known（$msg）"
    }

    /**
     * BLE 失败后是否不必再走官方云端兜底：车端已明确拒绝（非远程模式、上锁时车门未关），
     * 云端结果相同，只会白等一轮并让日志继续刷屏。
     * 注意：0x02 不跳过 —— 日志里 0x02 之后云端上锁成功过，可能只是车端状态瞬时不允许/已锁。
     */
    fun skipCloudFallback(kind: String, msg: String): Boolean =
        isNonRemote(msg) || (kind == "lock" && isDoorOpen(msg))

    /** 云端补上锁失败后是否不应再自动重试（明确原因：车辆启动中 / 车门未关）。 */
    fun noAutoRetry(msg: String): Boolean = isNonRemote(msg) || isDoorOpen(msg)
}

/**
 * 自动解锁失败保护（纯函数）：
 * - 车辆非远程模式（0x79 / PEPS非远程模式）→ 直接暂停，等离开近场、重新连上后再试；
 * - 其他失败（通信超时等）→ 2.5 秒快速重试，最多连续 [MAX_FAILS] 次，仍失败则暂停；
 * - 暂停后 RSSI 带滞回跌破近阈值（低于 nearRssi - [RELEASE_HYSTERESIS]）才恢复，避免原地死循环。
 */
object AutoUnlockGuard {
    const val MAX_FAILS = 3
    /** 恢复自动解锁所需的 RSSI 滞回（dB）：必须明显离开近场，避免在阈值边缘反复触发。 */
    const val RELEASE_HYSTERESIS = 6

    data class Result(val blocked: Boolean, val fails: Int, val fastRetry: Boolean)

    fun onFail(fails: Int, nonRemote: Boolean): Result = when {
        nonRemote -> Result(blocked = true, fails = 0, fastRetry = false)
        fails + 1 >= MAX_FAILS -> Result(blocked = true, fails = 0, fastRetry = false)
        else -> Result(blocked = false, fails = fails + 1, fastRetry = true)
    }

    fun canRelease(fastAvg: Double, avg: Double, nearRssi: Int): Boolean =
        fastAvg < nearRssi - RELEASE_HYSTERESIS && avg < nearRssi - RELEASE_HYSTERESIS
}

/**
 * 重连后自动上锁保护（纯函数）：刚连上时 RSSI 常偏弱（日志中重连初期 -83 ~ -89），
 * 若此时 lockRetryArmed 立即生效，会在回到车旁的瞬间被误判「远离」而锁车。
 * 连上后需先看到一次稳定近场，或等待 [GRACE_MS] 后才允许自动上锁。
 */
object ReconnectLockGuard {
    const val GRACE_MS = 8_000L

    fun allowLock(now: Long, readyAt: Long, nearSeen: Boolean, graceMs: Long = GRACE_MS): Boolean =
        nearSeen || readyAt <= 0L || now - readyAt >= graceMs
}
