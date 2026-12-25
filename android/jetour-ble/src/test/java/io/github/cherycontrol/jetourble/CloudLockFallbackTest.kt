package io.github.cherycontrol.jetourble

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudLockFallbackTest {
    private val unlocked = AutoRecovery.State(autoNear = true, autoLockState = "unlocked")
    private val armed = AutoRecovery.State(autoNear = false, autoLockState = "unknown", lockRetryArmed = true)
    private val locked = AutoRecovery.State(autoLockState = "locked")
    private val idle = AutoRecovery.State()

    @Test fun armsWhenUnlockedAndAutoLockEnabled() {
        assertTrue(CloudLockFallback.armedOnLinkLost(unlocked, autoEnabled = true, autoLock = true, keepAlive = true))
        assertTrue(CloudLockFallback.armedOnLinkLost(armed, autoEnabled = true, autoLock = true, keepAlive = true))
    }

    @Test fun doesNotArmWhenDisabledOrManualDisconnectOrLocked() {
        assertFalse(CloudLockFallback.armedOnLinkLost(unlocked, autoEnabled = false, autoLock = true, keepAlive = true))
        assertFalse(CloudLockFallback.armedOnLinkLost(unlocked, autoEnabled = true, autoLock = false, keepAlive = true))
        assertFalse(CloudLockFallback.armedOnLinkLost(unlocked, autoEnabled = true, autoLock = true, keepAlive = false))
        assertFalse(CloudLockFallback.armedOnLinkLost(locked, autoEnabled = true, autoLock = true, keepAlive = true))
        assertFalse(CloudLockFallback.armedOnLinkLost(idle, autoEnabled = true, autoLock = true, keepAlive = true))
    }

    /** 关键回归：断开后重连的 launch() 会把 autoLockState 复位成 unknown，到点仍必须补锁。 */
    @Test fun stillNeededAfterReconnectResetState() {
        assertTrue(CloudLockFallback.stillNeeded("DISCONNECTED", "unknown"))
        assertTrue(CloudLockFallback.stillNeeded("WAITING", "unknown"))
        assertTrue(CloudLockFallback.stillNeeded("SCANNING", "unlocked"))
    }

    @Test fun skipsWhenReconnectedOrAlreadyLocked() {
        assertFalse(CloudLockFallback.stillNeeded("READY", "unknown"))
        assertFalse(CloudLockFallback.stillNeeded("DISCONNECTED", "locked"))
    }

    @Test fun waitsWhileActivelyReconnectingButNotForever() {
        assertTrue(CloudLockFallback.shouldWait("HANDSHAKING", 0))
        assertTrue(CloudLockFallback.shouldWait("CONNECTING", 1))
        assertFalse(CloudLockFallback.shouldWait("CONNECTING", 2))
        assertFalse(CloudLockFallback.shouldWait("SCANNING", 0))
        assertFalse(CloudLockFallback.shouldWait("DISCONNECTED", 0))
    }
}
