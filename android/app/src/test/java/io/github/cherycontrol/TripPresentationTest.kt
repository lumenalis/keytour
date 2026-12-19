package io.github.cherycontrol
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class TripPresentationTest {
 @Test fun neverInventsUnitsOrTreatsMissingAsZero() {
  assertEquals("—",TripPresentation.numeric(JSONObject(),"distance"))
  assertEquals("0",TripPresentation.numeric(JSONObject().put("distance",0),"distance"))
  assertEquals("20.7",TripPresentation.distance(JSONObject().put("distance",20.7)))
  assertEquals("20.7 km",TripPresentation.distance(JSONObject().put("distance",20.7).put("distanceUnit","km")))
  assertEquals("20.7",TripPresentation.distance(JSONObject().put("distance",20.7).put("distanceUnit","unknown")))
  assertEquals("—",TripPresentation.numeric(JSONObject().put("distance",true),"distance"))
  assertEquals("—",TripPresentation.numeric(JSONObject().put("distance",-1),"distance"))
 }
 @Test fun clockAndMissingTimeRemainExplicit() {
  assertFalse(TripPresentation.hasTrip(JSONObject().put("points",org.json.JSONArray()).put("startTime",JSONObject.NULL)))
  assertTrue(TripPresentation.hasTrip(JSONObject().put("distance",0)))
  assertEquals("07:18",TripPresentation.clock("2026-12-01 07:18:00"))
  assertEquals("未上报",TripPresentation.clock("—"));assertEquals("—",TripPresentation.text(JSONObject().put("startTime",JSONObject.NULL),"startTime"))
 }
}
