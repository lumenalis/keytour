package io.github.cherycontrol

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDockTest {
    @Test fun defaultsAreTheSixLegacyButtonsExpressedAsActions() {
        val items=HomeDock.defaults()
        assertEquals(6,items.size)
        assertEquals(listOf(HomeDock.PAGE_CLIMATE,"basic:VENT","basic:CLOSE",HomeDock.PAGE_TAILGATE,HomeDock.PAGE_SUNROOF,HomeDock.PAGE_LOCATION),items.map {it.action})
        assertEquals(listOf("空调","车窗通风","关车窗","尾门开关","天窗控制","车辆位置"),items.map {it.title})
    }

    @Test fun legacyCommaListMigratesToEquivalentItems() {
        val migrated=HomeDock.migrateLegacy("location, unknown ,air,location,vent")
        assertEquals(listOf(HomeDock.PAGE_LOCATION,HomeDock.PAGE_CLIMATE,"basic:VENT"),migrated.map {it.action})
        assertEquals("空调",migrated[1].title)
        assertEquals(HomeDock.defaults().map {it.action},HomeDock.migrateLegacy(null).map {it.action})
        assertTrue(HomeDock.migrateLegacy("").isEmpty())
    }

    @Test fun sanitizeDropsBlankDeduplicatesAndCapsAtEight() {
        val first=HomeDockItem(action="air",title="空调 24°",parameters=JSONObject().put("temperature","24"))
        val sameKey=HomeDockItem(action="air",title="另一个名字",parameters=JSONObject().put("temperature","24"))
        val other=HomeDockItem(action="air",title="空调 26°",parameters=JSONObject().put("temperature","26"))
        assertEquals(listOf("air|{\"temperature\":\"24\"}","air|{\"temperature\":\"26\"}"),HomeDock.sanitize(listOf(first,sameKey,other)).map {it.key()})
        assertTrue(HomeDock.sanitize(listOf(HomeDockItem(action=" ",title="无名"),HomeDockItem(action="basic:LOCK",title=""))).isEmpty())
        val many=(1..12).map {HomeDockItem(action="basic:LOCK",title="锁$it",parameters=JSONObject().put("n",it))}
        assertEquals(HomeDock.MAX,HomeDock.sanitize(many).size)
    }

    @Test fun canAddHonorsLimitAndDuplicates() {
        val full=(1..8).map {HomeDockItem(action="basic:LOCK",title="锁$it",parameters=JSONObject().put("n",it))}
        val candidate=HomeDockItem(action="seat",title="主驾座椅加热",parameters=JSONObject().put("mSeatHeating","1"))
        assertFalse(HomeDock.canAdd(full,candidate))
        assertFalse(HomeDock.canAdd(full.take(3),full[1].copy(id="other")))
        assertTrue(HomeDock.canAdd(full.take(3),candidate))
    }

    @Test fun holdFollowsDangerRulesAndConfirmPreference() {
        assertTrue(HomeDock.needsHold("basic:UNLOCK",false))
        assertFalse(HomeDock.needsHold("basic:UNLOCK",true))
        assertFalse(HomeDock.needsHold("basic:UNLOCK",false,holdUnlock=false))
        assertTrue(HomeDock.needsHold("tailgate",false))
        assertFalse(HomeDock.needsHold("tailgate",false,zhiyun=true))
        assertFalse(HomeDock.needsHold("basic:LOCK",false))
        assertFalse(HomeDock.needsHold("seat",false))
    }

    @Test fun activeHighlightsNonDefaultStates() {
        val snapshot=JSONObject().put("doorLock","1").put("airState","0").put("engineState","1").put("windowStatus","2")
        assertTrue(HomeDock.active("toggle:LOCK",JSONObject(),snapshot))
        assertFalse(HomeDock.active("basic:LOCK",JSONObject(),snapshot))
        assertTrue(HomeDock.active("basic:LOCK",JSONObject(),JSONObject().put("doorLock","0")))
        assertTrue(HomeDock.active("toggle:AIR",JSONObject(),snapshot))
        assertTrue(HomeDock.active("air",JSONObject().put("airControlType","1"),snapshot))
        assertTrue(HomeDock.active("toggle:ENGINE",JSONObject(),snapshot))
        assertFalse(HomeDock.active("toggle:ENGINE",JSONObject(),JSONObject().put("engineState","0")))
        assertTrue(HomeDock.active("basic:VENT",JSONObject(),snapshot))
        assertFalse(HomeDock.active("basic:VENT",JSONObject(),JSONObject().put("windowStatus","0")))
        assertFalse(HomeDock.active("seat",JSONObject(),snapshot))
    }

    @Test fun subtitleDescribesConfiguredParameters() {
        assertEquals("",HomeDock.subtitle(HomeDockItem(action="basic:LOCK",title="锁车")))
        assertEquals("",HomeDock.subtitle(HomeDockItem(action=HomeDock.PAGE_LOCATION,title="车辆位置")))
        assertEquals("按车况切换",HomeDock.subtitle(HomeDockItem(action="toggle:LOCK",title="车锁开关")))
        val seat=HomeDock.subtitle(HomeDockItem(action="seat",title="主驾座椅加热",parameters=JSONObject().put("mSeatHeating","1")))
        assertTrue(seat.contains("低档"))
    }
}
