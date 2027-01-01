package io.github.cherycontrol.jetourble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.6.25 日志回归：车辆启动时 PEPS 非远程模式，BLE 回执 0x79 与云端「PEPS非远程模式」一一对应，
 * 旧逻辑把 0x79 当通信失败 → 云端兜底 → 2.5 秒重试 → 每 3 秒一轮死循环。
 */
class AutoGuardsTest {
    @Test fun parsesReceiptStatusFromBleAndCombinedMessages() {
        assertEquals(0x79, CommandFailure.status("回执异常（status=0x79）"))
        assertEquals(0x79, CommandFailure.status("回执异常（status=0x79，车辆处于启动/非远程模式）"))
        assertEquals(0x79, CommandFailure.status("BLE 回执异常（status=0x79）；云端 PEPS非远程模式"))
        assertEquals(0x04, CommandFailure.status("回执异常（status=0x04）"))
        assertNull(CommandFailure.status("未收到 43 命令应答"))
        assertNull(CommandFailure.status("云端失败：云控忙"))
    }

    @Test fun detectsNonRemoteAndDoorOpen() {
        assertTrue(CommandFailure.isNonRemote("回执异常（status=0x79）"))
        assertTrue(CommandFailure.isNonRemote("云端失败：PEPS非远程模式"))
        assertTrue(CommandFailure.isNonRemote("BLE 回执异常（status=0x79）；云端 PEPS非远程模式"))
        assertFalse(CommandFailure.isNonRemote("回执异常（status=0x02）"))
        assertFalse(CommandFailure.isNonRemote("未收到 43 命令应答"))

        assertTrue(CommandFailure.isDoorOpen("回执异常（status=0x04）"))
        assertTrue(CommandFailure.isDoorOpen("回执异常（status=0x0f）"))
        assertTrue(CommandFailure.isDoorOpen("云端失败：任意车门未关"))
        assertFalse(CommandFailure.isDoorOpen("回执异常（status=0x79）"))
    }

    @Test fun skipsCloudFallbackOnlyForDeterministicVehicleRejects() {
        // 非远程模式：解锁/上锁都不必再走云端
        assertTrue(CommandFailure.skipCloudFallback("unlock", "回执异常（status=0x79）"))
        assertTrue(CommandFailure.skipCloudFallback("lock", "回执异常（status=0x79）"))
        // 车门未关：上锁不必兜底；解锁不受影响
        assertTrue(CommandFailure.skipCloudFallback("lock", "回执异常（status=0x04）"))
        assertTrue(CommandFailure.skipCloudFallback("lock", "回执异常（status=0x0f）"))
        assertFalse(CommandFailure.skipCloudFallback("unlock", "回执异常（status=0x04）"))
        // 0x02 不跳过：日志中 0x02 之后云端上锁成功过
        assertFalse(CommandFailure.skipCloudFallback("lock", "回执异常（status=0x02）"))
        assertFalse(CommandFailure.skipCloudFallback("unlock", "未收到 43 命令应答"))
        assertFalse(CommandFailure.skipCloudFallback("unlock", "未等到 0x63 回执"))
    }

    @Test fun cloudRetrySkippedForExplicitRejectionsOnly() {
        assertTrue(CommandFailure.noAutoRetry("云端失败：PEPS非远程模式"))
        assertTrue(CommandFailure.noAutoRetry("云端失败：任意车门未关"))
        assertFalse(CommandFailure.noAutoRetry("云控忙"))
        assertFalse(CommandFailure.noAutoRetry("网络超时"))
    }

    @Test fun humanKeepsRawTextAndIsRecognizable() {
        val shown = CommandFailure.human("回执异常（status=0x79）")
        assertTrue(shown.contains("非远程"))
        assertTrue(shown.contains("0x79"))
        // 已被补过人的文本再次调用不会叠加前缀
        assertEquals(shown, CommandFailure.human(shown))
        assertEquals("未收到 43 命令应答", CommandFailure.human("未收到 43 命令应答"))
        assertTrue(CommandFailure.human("任意车门未关").contains("车门或尾门未关好"))
    }

    @Test fun receiptTextDescribesKnownCodes() {
        assertTrue(CommandFailure.receiptText(0x79)!!.contains("非远程"))
        assertTrue(CommandFailure.receiptText(0x04)!!.contains("车门"))
        assertTrue(CommandFailure.receiptText(0x0f)!!.contains("车门"))
        assertTrue(CommandFailure.receiptText(0x02)!!.contains("不允许"))
        assertNull(CommandFailure.receiptText(0x33))
    }

    @Test fun nonRemotePausesAutoUnlockImmediately() {
        val r = AutoUnlockGuard.onFail(fails = 0, nonRemote = true)
        assertTrue(r.blocked)
        assertFalse(r.fastRetry)
        assertEquals(0, r.fails)
    }

    @Test fun commFailuresRetryUpToThreeTimesThenPause() {
        val r1 = AutoUnlockGuard.onFail(0, nonRemote = false)
        assertEquals(1, r1.fails)
        assertFalse(r1.blocked)
        assertTrue(r1.fastRetry)
        val r2 = AutoUnlockGuard.onFail(r1.fails, nonRemote = false)
        assertEquals(2, r2.fails)
        assertFalse(r2.blocked)
        assertTrue(r2.fastRetry)
        val r3 = AutoUnlockGuard.onFail(r2.fails, nonRemote = false)
        assertTrue(r3.blocked)
        assertFalse(r3.fastRetry)
        assertEquals(0, r3.fails)
    }

    @Test fun blockedUnlockReleasesOnlyAfterLeavingNearField() {
        // near -74：阈值边缘（-76）不算离开近场，带 6dB 滞回需低于 -80
        assertFalse(AutoUnlockGuard.canRelease(-76.0, -77.0, nearRssi = -74))
        assertFalse(AutoUnlockGuard.canRelease(-80.0, -81.0, nearRssi = -74))
        assertFalse(AutoUnlockGuard.canRelease(-85.0, -79.0, nearRssi = -74)) // 慢均值还没离开
        assertTrue(AutoUnlockGuard.canRelease(-82.0, -81.0, nearRssi = -74))
    }

    @Test fun reconnectLockWaitsForGraceOrStableNear() {
        val readyAt = 1_000_000L
        // 刚连上 2 秒、尚未见到近场：不允许自动上锁
        assertFalse(ReconnectLockGuard.allowLock(readyAt + 2_000, readyAt, nearSeen = false))
        // 保护窗口内但已见到一次稳定近场：视为可信，允许
        assertTrue(ReconnectLockGuard.allowLock(readyAt + 2_000, readyAt, nearSeen = true))
        // 等够保护时间（8 秒）：允许
        assertFalse(ReconnectLockGuard.allowLock(readyAt + 7_999, readyAt, nearSeen = false))
        assertTrue(ReconnectLockGuard.allowLock(readyAt + 8_000, readyAt, nearSeen = false))
        // 未知连上时间（readyAt=0）不阻塞
        assertTrue(ReconnectLockGuard.allowLock(readyAt + 1_000, 0L, nearSeen = false))
    }
}
