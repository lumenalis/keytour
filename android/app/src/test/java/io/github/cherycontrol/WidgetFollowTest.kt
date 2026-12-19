package io.github.cherycontrol
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class WidgetFollowTest {
 private fun target(provider: String="qq",platform: String="qq")=JSONObject().put("provider",provider).put("account","new-account").put("vin","LBBBBBBBBBBBBBBBB").put("name","当前爱车").put("temperature",26).put("minutes",15).put("car",JSONObject().put("platform",platform))
 @Test fun rebindingRevokesOldClicksAndClearsOldTelemetryWithoutChangingStyle() {
  val old=WidgetRecord(1,"old-revision","old-token","LAAAAAAAAAAAAAAAA","旧车","old-account",snapshot=JSONObject().put("doorLock",0),running=true,armed="LOCK",expires=1000,backgroundOpacity=40,layoutCode="lock,airOn")
  val next=WidgetFollow.rebound(old,target())
  assertNotEquals(old.revision,next.revision);assertNotEquals(old.token,next.token);assertEquals(0,next.snapshot.length());assertFalse(next.running);assertEquals("",next.armed);assertEquals(0L,next.expires)
  assertEquals(old.layoutCode,next.layoutCode);assertEquals(40,next.backgroundOpacity);assertEquals(25,next.temperature);assertEquals(5,next.minutes)
  assertTrue(WidgetFollow.matches(next,target()));assertFalse(WidgetFollow.matches(old,target()));assertFalse(WidgetFollow.matches(next,null))
 }
 @Test fun newVehicleCapabilitiesControlAvailability() {
  assertFalse(WidgetFollow.available("toggleEngine",target()));assertTrue(WidgetFollow.available("airOn",target()));assertFalse(WidgetFollow.available("tailgateOpen",target()))
  val electric=target("chery","0").apply {getJSONObject("car").put("powerType",1)}
  assertFalse(WidgetFollow.available("engineStart",electric));assertTrue(WidgetFollow.available("refresh",electric))
  val stsp=target("chery","2");assertTrue(WidgetFollow.available("findCar",stsp));assertFalse(WidgetFollow.available("toggleAir",stsp));assertTrue(WidgetFollow.available("airOff",stsp))
 }
}
