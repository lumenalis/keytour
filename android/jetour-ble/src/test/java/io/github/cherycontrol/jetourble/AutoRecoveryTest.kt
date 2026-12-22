package io.github.cherycontrol.jetourble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 无感状态恢复：自动上锁失败、断链重连、连续失败后不能再卡在「已解锁 + 已判定走近」。
 * 对应 0.6.2 日志 09:14–09:28：门没关导致自动上锁回执 0x0f 失败，之后 7 分钟零次「判定走近」。
 */
class AutoRecoveryTest {
    private val idle = AutoRecovery.State() // unknown / 不 armed

    private fun autoUnlocked() = AutoRecovery.State(autoNear = true, autoLockState = "unlocked")

    @Test fun idleAllowsUnlockOnly() {
        assertTrue(AutoRecovery.canUnlock(true, idle))
        assertTrue(AutoRecovery.canLock(true, idle) == false)
        assertFalse(AutoRecovery.canUnlock(false, idle))
    }

    @Test fun afterAutoUnlockOnlyLockAllowed() {
        val s = AutoRecovery.onAutoUnlockStart(idle)
        assertTrue(s.autoNear)
        assertFalse(AutoRecovery.canUnlock(true, s))
        assertFalse(AutoRecovery.canLock(true, s))
        val ok = AutoRecovery.onUnlockOk(s)
        assertEquals("unlocked", ok.autoLockState)
        assertFalse(AutoRecovery.canUnlock(true, ok))
        assertTrue(AutoRecovery.canLock(true, ok))
        assertFalse(AutoRecovery.canLock(false, ok))
    }

    @Test fun autoUnlockFailResetsNearSoCanRetry() {
        val s = AutoRecovery.onAutoUnlockFail(AutoRecovery.onAutoUnlockStart(idle))
        assertFalse(s.autoNear)
        assertTrue(AutoRecovery.canUnlock(true, s))
    }

    @Test fun manualUnlockDoesNotAutoLock() {
        val s = AutoRecovery.onUnlockOk(idle) // autoNear 保持 false
        assertEquals("unlocked", s.autoLockState)
        assertFalse(AutoRecovery.canLock(true, s))
        assertFalse(AutoRecovery.canUnlock(true, s))
    }

    @Test fun firstLockFailureKeepsRetry() {
        val s = autoUnlocked()
        val f = AutoRecovery.onAutoLockFail(s)
        assertEquals("retry", f.stage)
        assertEquals(1, f.fails)
        assertEquals(1, f.state.lockFails)
        assertEquals("unlocked", f.state.autoLockState)
        assertTrue(f.state.autoNear)
        // 冷却后仍可重试上锁，但仍不能重复解锁（车已解锁）
        assertTrue(AutoRecovery.canLock(true, f.state))
        assertFalse(AutoRecovery.canUnlock(true, f.state))
    }

    @Test fun secondLockFailureResetsAndArmsRetry() {
        val f1 = AutoRecovery.onAutoLockFail(autoUnlocked())
        val f2 = AutoRecovery.onAutoLockFail(f1.state)
        assertEquals("reset-armed", f2.stage)
        assertEquals(2, f2.fails)
        val s = f2.state
        assertEquals("unknown", s.autoLockState)
        assertFalse(s.autoNear)
        assertTrue(s.lockRetryArmed)
        // 走近可以重新解锁（不再卡死），远处仍可再试一次上锁
        assertTrue(AutoRecovery.canUnlock(true, s))
        assertTrue(AutoRecovery.canLock(true, s))
    }

    @Test fun armedRetryFailureGivesUp() {
        val f2 = AutoRecovery.onAutoLockFail(AutoRecovery.onAutoLockFail(autoUnlocked()).state)
        val f3 = AutoRecovery.onAutoLockFail(f2.state)
        assertEquals("give-up", f3.stage)
        val s = f3.state
        assertEquals("unknown", s.autoLockState)
        assertFalse(s.lockRetryArmed)
        assertFalse(s.autoNear)
        assertTrue(AutoRecovery.canUnlock(true, s))
        assertFalse(AutoRecovery.canLock(true, s))
    }

    @Test fun linkResetUnsticksUnlockedNearState() {
        // 09:17 / 09:20 断链重连场景：之前是自动解锁后等待上锁
        val s = AutoRecovery.onLinkReset(autoUnlocked())
        assertEquals("unknown", s.autoLockState)
        assertFalse(s.autoNear)
        assertTrue(s.lockRetryArmed)
        assertTrue(AutoRecovery.canUnlock(true, s))
        assertTrue(AutoRecovery.canLock(true, s))
        assertEquals(0, s.lockFails)
    }

    @Test fun linkResetKeepsArmedAndLockedStateSafe() {
        val armed = AutoRecovery.onAutoLockFail(AutoRecovery.onAutoLockFail(autoUnlocked()).state).state
        val s = AutoRecovery.onLinkReset(armed)
        assertTrue(s.lockRetryArmed)
        assertTrue(AutoRecovery.canUnlock(true, s))

        val locked = AutoRecovery.onLinkReset(AutoRecovery.State(autoLockState = "locked"))
        assertEquals("unknown", locked.autoLockState)
        assertFalse(locked.lockRetryArmed) // 车本来锁着，重连后不需要自动上锁
        assertTrue(AutoRecovery.canUnlock(true, locked))
        assertFalse(AutoRecovery.canLock(true, locked))
    }

    @Test fun linkResetAfterManualUnlockDoesNotAutoLock() {
        val manual = AutoRecovery.onUnlockOk(idle)
        val s = AutoRecovery.onLinkReset(manual)
        assertFalse(s.lockRetryArmed)
        assertEquals("unknown", s.autoLockState)
        assertTrue(AutoRecovery.canUnlock(true, s))
    }

    @Test fun lockOkClearsEverything() {
        val armed = AutoRecovery.onAutoLockFail(AutoRecovery.onAutoLockFail(autoUnlocked()).state).state
        val s = AutoRecovery.onLockOk()
        assertEquals("locked", s.autoLockState)
        assertFalse(s.autoNear)
        assertFalse(s.lockRetryArmed)
        assertTrue(armed.lockRetryArmed)
        // 已确认锁车：走近可以解锁；不在车边时不再自动上锁
        assertTrue(AutoRecovery.canUnlock(true, s))
        assertFalse(AutoRecovery.canLock(true, s))
    }

    @Test fun nearUnlockAfterResetClearsArmedAndReenablesAutoLock() {
        val armed = AutoRecovery.onAutoLockFail(AutoRecovery.onAutoLockFail(autoUnlocked()).state).state
        val unlocked = AutoRecovery.onUnlockOk(AutoRecovery.onAutoUnlockStart(armed))
        assertFalse(unlocked.lockRetryArmed)
        assertEquals("unlocked", unlocked.autoLockState)
        assertTrue(unlocked.autoNear)
        // 走远 → 可自动上锁；解锁成功后正常闭环
        assertTrue(AutoRecovery.canLock(true, unlocked))
        assertFalse(AutoRecovery.canUnlock(true, unlocked))
        assertEquals("locked", AutoRecovery.onLockOk().autoLockState)
    }
}
