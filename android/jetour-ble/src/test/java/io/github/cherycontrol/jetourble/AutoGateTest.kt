package io.github.cherycontrol.jetourble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 无感去抖：走近用快均值连续 2 个样本；远离用慢均值连续 12 个样本（约 1.2 秒）。 */
class AutoGateTest {
    private val near = -74
    private val far = -84

    @Test fun singleSampleAboveNearDoesNotUnlock() {
        val first = AutoGate.next(0, 0, -72.0, -73.0, near, far, canUnlock = true, canLock = false)
        assertEquals(1, first.nearStreak)
        assertNull(first.action)
        val second = AutoGate.next(first.nearStreak, first.farStreak, -71.0, -72.0, near, far, canUnlock = true, canLock = false)
        assertEquals("unlock", second.action)
        assertEquals(0, second.nearStreak)
    }

    @Test fun jitterResetsNearStreak() {
        val a = AutoGate.next(0, 0, -72.0, -73.0, near, far, canUnlock = true, canLock = false)
        val b = AutoGate.next(a.nearStreak, a.farStreak, -78.0, -76.0, near, far, canUnlock = true, canLock = false)
        assertEquals(0, b.nearStreak)
        assertNull(b.action)
    }

    @Test fun nearUsesFastAverageSoUnlockNotHeldBackBySlowAverage() {
        // 慢均值（20 点）还低于近阈值，但快均值已越过 → 仍可判定走近（减少滞后）
        val a = AutoGate.next(0, 0, -72.0, -80.0, near, far, canUnlock = true, canLock = false)
        val b = AutoGate.next(a.nearStreak, a.farStreak, -72.0, -80.0, near, far, canUnlock = true, canLock = false)
        assertEquals("unlock", b.action)
    }

    @Test fun farUsesSlowAverageNotFastAverage() {
        // 单个远值（快均值 -90）但慢均值仍 -80：不应累计远离
        val r = AutoGate.next(0, 0, -90.0, -80.0, near, far, canUnlock = true, canLock = true)
        assertEquals(0, r.farStreak)
        assertNull(r.action)
    }

    @Test fun cannotUnlockWhenAlreadyUnlocked() {
        val a = AutoGate.next(0, 0, -60.0, -60.0, near, far, canUnlock = false, canLock = false)
        val b = AutoGate.next(a.nearStreak, a.farStreak, -60.0, -60.0, near, far, canUnlock = false, canLock = false)
        assertNull(b.action)
    }

    @Test fun farNeedsTwelveConfirmSamples() {
        var nearStreak = 0
        var farStreak = 0
        for (i in 1..AutoGate.FAR_CONFIRM) {
            val r = AutoGate.next(nearStreak, farStreak, -88.0, -86.0, near, far, canUnlock = false, canLock = true)
            nearStreak = r.nearStreak; farStreak = r.farStreak
            if (i < AutoGate.FAR_CONFIRM) {
                assertNull("第 $i 个样本不应上锁", r.action)
                assertEquals(i, farStreak)
            } else {
                assertEquals("lock", r.action)
            }
        }
    }

    @Test fun deadBandResetsBothStreaks() {
        val a = AutoGate.next(1, 5, -80.0, -80.0, near, far, canUnlock = true, canLock = true)
        assertEquals(0, a.nearStreak)
        assertEquals(0, a.farStreak)
        assertNull(a.action)
    }
}
