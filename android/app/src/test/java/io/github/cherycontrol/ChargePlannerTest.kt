package io.github.cherycontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargePlannerTest {
    @Test fun defaultPlanComputesWindowWithinSameDay() {
        val p = ChargePlanner.plan(50.0, 80, ChargeSettings(), 600)
        assertEquals(118, p.minutes)
        assertEquals(600, p.startMinute)
        assertEquals(718, p.endMinute)
        assertEquals("10:00", p.startLabel)
        assertEquals("11:58", p.endLabel)
        assertFalse(p.capped)
        assertNull(p.warning)
    }

    @Test fun alreadyAtOrAboveTargetIsRejectedWithoutPlan() {
        for (soc in listOf(80.0, 85.5, 100.0)) {
            val e = assertThrows(IllegalArgumentException::class.java) {
                ChargePlanner.plan(soc, 80, ChargeSettings(), 600)
            }
            assertTrue(e.message!!.contains("已不低于目标"))
        }
    }

    @Test fun windowClampsTo2359InsteadOfWrappingPastMidnight() {
        val settings = ChargeSettings(batteryKwh = 50.0, powerKw = 2.0, marginPct = 0.5)
        val p = ChargePlanner.plan(50.0, 100, settings, 1400)
        assertTrue(p.capped)
        assertEquals(39, p.minutes)
        assertEquals(1439, p.endMinute)
        assertEquals("23:20", p.startLabel)
        assertEquals("23:59", p.endLabel)
        assertTrue(p.warning!!.contains("23:59"))
    }

    @Test fun lastMinuteOfDayRefusesToSendEmptyWindow() {
        val e = assertThrows(IllegalArgumentException::class.java) {
            ChargePlanner.plan(50.0, 80, ChargeSettings(), 1439)
        }
        assertTrue(e.message!!.contains("临近零点"))
    }

    @Test fun tinyRemainingChargeStillUsesAtLeastOneMinute() {
        val p = ChargePlanner.plan(79.9, 80, ChargeSettings(marginPct = 0.0), 600)
        assertEquals(1, p.minutes)
        assertEquals(601, p.endMinute)
        assertEquals("10:01", p.endLabel)
    }

    @Test fun zeroMarginAtZeroSocIsCalculatedFromRate() {
        // 7 kW / 45 kWh = 0.259259 %/min；充到 100% 需 ceil(100 / rate) = 386 分钟
        val p = ChargePlanner.plan(0.0, 100, ChargeSettings(marginPct = 0.0), 0)
        assertEquals(386, p.minutes)
        assertEquals("00:00", p.startLabel)
        assertEquals("06:26", p.endLabel)
        assertFalse(p.capped)
    }

    @Test fun invalidSettingsAndInputsAreRejected() {
        for (b in listOf(4.9, 200.1, Double.NaN)) {
            assertThrows(IllegalArgumentException::class.java) {
                ChargePlanner.plan(50.0, 80, ChargeSettings(batteryKwh = b), 600)
            }
        }
        for (pw in listOf(0.9, 50.1, Double.NaN)) {
            assertThrows(IllegalArgumentException::class.java) {
                ChargePlanner.plan(50.0, 80, ChargeSettings(powerKw = pw), 600)
            }
        }
        for (m in listOf(-0.1, 10.1)) {
            assertThrows(IllegalArgumentException::class.java) {
                ChargePlanner.plan(50.0, 80, ChargeSettings(marginPct = m), 600)
            }
        }
        for (target in listOf(0, 101)) {
            assertThrows(IllegalArgumentException::class.java) {
                ChargePlanner.plan(50.0, target, ChargeSettings(), 600)
            }
        }
        for (soc in listOf(-0.1, 100.1, Double.NaN)) {
            assertThrows(IllegalArgumentException::class.java) {
                ChargePlanner.plan(soc, 80, ChargeSettings(), 600)
            }
        }
        for (now in listOf(-1, 1440)) {
            assertThrows(IllegalArgumentException::class.java) {
                ChargePlanner.plan(50.0, 80, ChargeSettings(), now)
            }
        }
    }
}
