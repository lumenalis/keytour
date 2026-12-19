package io.github.cherycontrol

import org.junit.Assert.*
import org.junit.Test

class SmsCooldownTest {
    @Test fun restartPreservesCooldownAfterUncertainSend() {
        var saved=0L; var time=100000L
        val first=SmsCooldown({saved},{saved=it},{time})
        first.begin()
        val restored=SmsCooldown({saved},{saved=it},{time})
        assertEquals(60,restored.remainingSeconds())
        assertThrows(IllegalStateException::class.java) { restored.begin() }
        time+=60000
        assertEquals(0,restored.remainingSeconds())
        restored.begin()
        assertEquals(60,restored.remainingSeconds())
    }
    @Test fun storageFailureStopsBeforeRequestAndDefinitiveRejectionClears() {
        val broken=SmsCooldown({0},{error("storage failed")},{100000})
        assertThrows(IllegalStateException::class.java) { broken.begin() }
        var saved=0L
        val good=SmsCooldown({saved},{saved=it},{100000})
        good.begin(); good.clear()
        assertEquals(0,good.remainingSeconds())
    }
}
