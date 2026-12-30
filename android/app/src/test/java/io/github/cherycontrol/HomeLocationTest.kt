package io.github.cherycontrol

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLocationTest {
    @Test fun displayTextFallsBackFromAddressToCoordinatesToPrompt() {
        assertEquals("点击查看车辆位置",HomeLocationStore.displayText(null))
        val located=HomeLocation(31.2304,121.4737,VehicleCoordinateSystem.GCJ02,"2026-12-30 08:00")
        val text=HomeLocationStore.displayText(located)
        assertTrue(text.startsWith("已定位 · "))
        assertTrue(text.contains("31.2304"))
        assertTrue(text.contains("121.4737"))
        assertEquals("上海市浦东新区世纪大道 100 号",HomeLocationStore.displayText(located.copy(address="上海市浦东新区世纪大道 100 号")))
    }

    @Test fun relativeTimeCoversJustNowMinutesHoursDays() {
        val now=1_000_000_000L
        assertEquals("",HomeLocationStore.relativeTime(0L,now))
        assertEquals("刚刚",HomeLocationStore.relativeTime(now-20_000L,now))
        assertEquals("5 分钟前",HomeLocationStore.relativeTime(now-5*60_000L,now))
        assertEquals("2 小时前",HomeLocationStore.relativeTime(now-2*3_600_000L,now))
        assertEquals("3 天前",HomeLocationStore.relativeTime(now-3*86_400_000L,now))
    }

    @Test fun needsFetchOnlyWhenMissingOrOlderThanTenMinutes() {
        val now=10_000_000L
        assertTrue(HomeLocationStore.needsFetch(null,now))
        val fresh=HomeLocation(31.2,121.4,fetchedAt=now-9*60_000L)
        assertFalse(HomeLocationStore.needsFetch(fresh,now))
        assertTrue(HomeLocationStore.needsFetch(fresh.copy(fetchedAt=now-11*60_000L),now))
    }

    @Test fun jsonRoundTripsAllFields() {
        val loc=HomeLocation(31.2304,121.4737,VehicleCoordinateSystem.WGS84,"2026-12-30 08:00","上海",1700000000000L,1700000001000L)
        assertEquals(loc,HomeLocation.parse(loc.json().toString()))
        assertNull(HomeLocation.parse(null))
        assertNull(HomeLocation.parse("not-json"))
    }

    @Test fun jetourLocationFromStateReadsSnapshotWithoutNetworkAndRejectsInvalid() {
        val vin="LVTDEMA1234567890"
        val state=JSONObject().put("vin",vin).put("lat",31.25).put("lon",121.47).put("acquisitionTime",1_700_000_000_000L)
        val point=JetourVehicleService.locationFromState(state,vin)
        assertNotNull(point)
        assertEquals(VehicleCoordinateSystem.WGS84,point!!.system)
        assertEquals(31.25,point.latitude,0.0)
        assertEquals(121.47,point.longitude,0.0)
        assertTrue(point.reportedAt.matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}")))
        assertNull(JetourVehicleService.locationFromState(state.put("lat",0).put("lon",0),vin))
        assertNull(JetourVehicleService.locationFromState(JSONObject().put("vin",vin).put("lat",31.25),vin))
        assertNull(JetourVehicleService.locationFromState(JSONObject().put("lat",31.25).put("lon",121.47).put("vin","LVTDEMA0000000000"),vin))
        assertNull(JetourVehicleService.locationFromState(JSONObject(),vin))
    }

    @Test fun amapKeyFormatAcceptsPlatformKeyCharactersOnly() {
        assertTrue(AmapKey.validFormat("0123456789abcdef0123456789abcdef"))
        assertFalse(AmapKey.validFormat("short"))
        assertFalse(AmapKey.validFormat("has space 0123456789abcdef"))
        assertFalse(AmapKey.validFormat("中文0123456789abcdef"))
        assertFalse(AmapKey.validFormat(""))
    }
}
