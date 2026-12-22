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
        assertEquals(800L, PowerPolicy.firstDelayMs(1, false))
        assertEquals(2400L, PowerPolicy.firstDelayMs(3, false))
        assertEquals(1000L, PowerPolicy.firstDelayMs(4, true))
        assertEquals(1000L, PowerPolicy.firstDelayMs(100, true))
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
        assertEquals(3000L, PowerPolicy.windowGapMs(true))
        assertEquals(12000L, PowerPolicy.windowGapMs(false))
    }

    @Test fun motionLevelTiers() {
        val now = 1_000_000L
        // 最近有运动（≤ MOVING_HOLD_MS）→ MOVING
        assertEquals(PowerPolicy.MotionLevel.MOVING, PowerPolicy.motionLevel(now, now))
        assertEquals(PowerPolicy.MotionLevel.MOVING, PowerPolicy.motionLevel(now, now - PowerPolicy.MOVING_HOLD_MS))
        // 介于 MOVING_HOLD_MS 与 STILL_HOLD_MS 之间 → NORMAL
        assertEquals(PowerPolicy.MotionLevel.NORMAL, PowerPolicy.motionLevel(now, now - PowerPolicy.MOVING_HOLD_MS - 1))
        assertEquals(PowerPolicy.MotionLevel.NORMAL, PowerPolicy.motionLevel(now, now - PowerPolicy.STILL_HOLD_MS + 1))
        // 超过 STILL_HOLD_MS 无运动 → STILL
        assertEquals(PowerPolicy.MotionLevel.STILL, PowerPolicy.motionLevel(now, now - PowerPolicy.STILL_HOLD_MS))
        // 尚未收到过运动事件 → 维持 NORMAL，不误判为长时间静止
        assertEquals(PowerPolicy.MotionLevel.NORMAL, PowerPolicy.motionLevel(now, 0L))
    }

    @Test fun windowGapByMotionLevel() {
        val moving = PowerPolicy.MotionLevel.MOVING
        val normal = PowerPolicy.MotionLevel.NORMAL
        val still = PowerPolicy.MotionLevel.STILL
        assertEquals(2500L, PowerPolicy.windowGapMs(false, moving))
        assertEquals(12000L, PowerPolicy.windowGapMs(false, normal))
        assertEquals(25000L, PowerPolicy.windowGapMs(false, still))
        // 亮屏固定 3s，不受运动档影响
        assertEquals(3000L, PowerPolicy.windowGapMs(true, moving))
        assertEquals(3000L, PowerPolicy.windowGapMs(true, normal))
        assertEquals(3000L, PowerPolicy.windowGapMs(true, still))
        // 默认参数等价 NORMAL，兼容旧调用
        assertEquals(PowerPolicy.windowGapMs(false, normal), PowerPolicy.windowGapMs(false))
        // 档位关系：走动加速 < 默认 < 静止降频
        assertTrue(PowerPolicy.windowGapMs(false, moving) < PowerPolicy.windowGapMs(false, normal))
        assertTrue(PowerPolicy.windowGapMs(false, normal) < PowerPolicy.windowGapMs(false, still))
    }
}
