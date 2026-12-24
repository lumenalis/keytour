package io.github.cherycontrol.jetourble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class KeyRefreshPolicyTest {
    private fun at(hour: Int, minute: Int): Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 24, hour, minute, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test fun allowsFirstPull() {
        assertTrue(KeyRefreshPolicy.allowed(KeyRefreshPolicy.State(), at(9, 0)))
    }

    @Test fun blocksWithinTenMinutesThenAllows() {
        val t = at(9, 0)
        val s = KeyRefreshPolicy.next(KeyRefreshPolicy.State(), t)
        assertEquals(1, s.count)
        assertFalse(KeyRefreshPolicy.allowed(s, t + 60_000))
        assertFalse(KeyRefreshPolicy.allowed(s, t + KeyRefreshPolicy.MIN_INTERVAL_MS - 1))
        assertTrue(KeyRefreshPolicy.allowed(s, t + KeyRefreshPolicy.MIN_INTERVAL_MS))
    }

    @Test fun maxFourPerDayThenResetsNextDay() {
        var s = KeyRefreshPolicy.State()
        var t = at(8, 0)
        repeat(KeyRefreshPolicy.MAX_PER_DAY) {
            assertTrue(KeyRefreshPolicy.allowed(s, t))
            s = KeyRefreshPolicy.next(s, t)
            t += KeyRefreshPolicy.MIN_INTERVAL_MS
        }
        assertEquals(4, s.count)
        assertFalse(KeyRefreshPolicy.allowed(s, at(23, 50)))
        // 次日：次数清零且不受前一天间隔限制
        assertTrue(KeyRefreshPolicy.allowed(s, at(0, 1) + 24 * 60 * 60_000L))
        val next = KeyRefreshPolicy.next(s, at(0, 1) + 24 * 60 * 60_000L)
        assertEquals(1, next.count)
    }

    @Test fun clockRollbackDoesNotBlockPermanently() {
        val s = KeyRefreshPolicy.next(KeyRefreshPolicy.State(), at(12, 0))
        assertTrue(KeyRefreshPolicy.allowed(s, at(11, 0)))
    }
}
