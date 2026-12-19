package io.github.cherycontrol.jetourble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 无感去抖：连续 2 次越阈值才动作。 */
class AutoGateTest {
    private val near = -68
    private val far = -84

    @Test fun singleSampleAboveNearDoesNotUnlock() {
        val first = AutoGate.next(0, 0, -66.0, near, far, canUnlock = true, canLock = false)
        assertEquals(1, first.nearStreak)
        assertNull(first.action)
        val second = AutoGate.next(first.nearStreak, first.farStreak, -65.0, near, far, canUnlock = true, canLock = false)
        assertEquals("unlock", second.action)
        assertEquals(0, second.nearStreak)
    }

    @Test fun jitterResetsNearStreak() {
        val a = AutoGate.next(0, 0, -66.0, near, far, canUnlock = true, canLock = false)
        val b = AutoGate.next(a.nearStreak, a.farStreak, -70.0, near, far, canUnlock = true, canLock = false)
        assertEquals(0, b.nearStreak)
        assertNull(b.action)
    }

    @Test fun cannotUnlockWhenAlreadyUnlocked() {
        val a = AutoGate.next(0, 0, -60.0, near, far, canUnlock = false, canLock = false)
        val b = AutoGate.next(a.nearStreak, a.farStreak, -60.0, near, far, canUnlock = false, canLock = false)
        assertNull(b.action)
    }

    @Test fun twoFarSamplesLock() {
        val a = AutoGate.next(0, 0, -86.0, near, far, canUnlock = false, canLock = true)
        assertNull(a.action)
        val b = AutoGate.next(a.nearStreak, a.farStreak, -85.0, near, far, canUnlock = false, canLock = true)
        assertEquals("lock", b.action)
    }

    @Test fun deadBandResetsBothStreaks() {
        val a = AutoGate.next(1, 0, -80.0, near, far, canUnlock = true, canLock = true)
        assertEquals(0, a.nearStreak)
        assertEquals(0, a.farStreak)
        assertNull(a.action)
    }
}
