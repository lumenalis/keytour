package io.github.cherycontrol.jetourble

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A 认证被车端拒绝（0x0e）时自动重拉离线钥匙的限频策略（对齐官方 AuthManager 处理错误码 14 的节奏）：
 * 两次自动重拉至少间隔 10 分钟，每天最多 4 次；重拉完成后约 6 秒再重连。
 */
object KeyRefreshPolicy {
    const val MIN_INTERVAL_MS = 10 * 60_000L
    const val MAX_PER_DAY = 4
    const val RECONNECT_DELAY_MS = 6_000L
    /** 单次自动重拉的等待上限：超时则放弃等待、按常规重连。 */
    const val PULL_TIMEOUT_MS = 20_000L

    data class State(val dayKey: String = "", val count: Int = 0, val lastAt: Long = 0L)

    fun dayKey(now: Long): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now))

    /** 当前是否允许发起一次自动重拉。 */
    fun allowed(state: State, now: Long): Boolean {
        val today = dayKey(now)
        val used = if (state.dayKey == today) state.count else 0
        if (used >= MAX_PER_DAY) return false
        if (state.lastAt > 0L && now >= state.lastAt && now - state.lastAt < MIN_INTERVAL_MS) return false
        return true
    }

    /** 记录一次自动重拉（无论成功与否都计入当日次数与上次时间）。 */
    fun next(state: State, now: Long): State {
        val today = dayKey(now)
        val used = if (state.dayKey == today) state.count else 0
        return State(today, used + 1, now)
    }
}
