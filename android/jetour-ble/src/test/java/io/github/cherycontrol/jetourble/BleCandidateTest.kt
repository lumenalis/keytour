package io.github.cherycontrol.jetourble

import org.junit.Assert.assertEquals
import org.junit.Test

/** 蓝牙候选排序只依赖广播名/MAC/RSSI，使用合成数据测试。 */
class BleCandidateTest {
    @Test fun ranksLikelyCarFirstThenStrongerRssi() {
        val list = listOf(
            BleCandidate("Other-1", "AA:00:00:00:00:01", -40, likelyCar = false),
            BleCandidate("J67Car", "AA:00:00:00:00:02", -60, likelyCar = true),
            BleCandidate("Phone", "AA:00:00:00:00:03", -55, likelyCar = false),
            BleCandidate("CarLike", "AA:00:00:00:00:04", -70, likelyCar = true)
        )
        assertEquals(
            listOf("J67Car", "CarLike", "Other-1", "Phone"),
            BleCandidate.rank(list).map { it.name }
        )
    }

    @Test fun emptyListIsHandled() {
        assertEquals(emptyList<BleCandidate>(), BleCandidate.rank(emptyList()))
    }
}
