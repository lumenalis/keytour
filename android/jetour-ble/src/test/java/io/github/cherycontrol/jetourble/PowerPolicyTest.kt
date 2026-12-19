package io.github.cherycontrol.jetourble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerPolicyTest {
    @Test fun fastRetriesThenLowPower() {
        assertFalse(PowerPolicy.lowPower(1, false))
        assertFalse(PowerPolicy.lowPower(3, false))
        assertTrue(PowerPolicy.lowPower(4, false))
        assertTrue(PowerPolicy.lowPower(1, true))
        // 无上限：第 100 次仍是低功耗等待，不会停止重连
        assertTrue(PowerPolicy.lowPower(100, false))
    }

    @Test fun reconnectDelay() {
        assertEquals(2500L, PowerPolicy.firstDelayMs(1, false))
        assertEquals(7500L, PowerPolicy.firstDelayMs(3, false))
        assertEquals(1500L, PowerPolicy.firstDelayMs(4, true))
        assertEquals(1500L, PowerPolicy.firstDelayMs(100, true))
    }

    @Test fun farSleepOnlyWhenLockedAndSustainedFar() {
        assertTrue(PowerPolicy.shouldSleepFar(-86.0, true, PowerPolicy.FAR_SLEEP_HOLD_MS))
        assertTrue(PowerPolicy.shouldSleepFar(-82.0, true, PowerPolicy.FAR_SLEEP_HOLD_MS + 1))
        assertFalse(PowerPolicy.shouldSleepFar(-86.0, true, PowerPolicy.FAR_SLEEP_HOLD_MS - 1))
        assertFalse(PowerPolicy.shouldSleepFar(-86.0, false, PowerPolicy.FAR_SLEEP_HOLD_MS * 2))
        assertFalse(PowerPolicy.shouldSleepFar(-80.0, true, PowerPolicy.FAR_SLEEP_HOLD_MS * 2))
        assertFalse(PowerPolicy.shouldSleepFar(0.0, true, PowerPolicy.FAR_SLEEP_HOLD_MS * 2))
    }

    @Test fun windowGapShorterWhenScreenOn() {
        assertTrue(PowerPolicy.windowGapMs(true) < PowerPolicy.windowGapMs(false))
        assertEquals(4000L, PowerPolicy.windowGapMs(true))
        assertEquals(15000L, PowerPolicy.windowGapMs(false))
    }
}
