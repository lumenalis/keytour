package io.github.cherycontrol
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class TripFreshnessTest {
 @Test fun freshnessThresholdAndStrictDates() {
  assertNull(VehicleDataAge.notice("2026-12-01 10:00:00","2026-12-01 10:04:59"))
  assertTrue(VehicleDataAge.notice("2026-12-01 10:00:00","2026-12-01 10:05:00")!!.contains("5 分钟"))
  assertNull(VehicleDataAge.date("2026-02-30 10:00:00"));assertNull(VehicleDataAge.date("2026-1-1 10:00:00"));assertNull(VehicleDataAge.notice("未知",""));assertEquals(VehicleDataAge.date("2026-12-01 10:00:00"),VehicleDataAge.date("2026-12-01T02:00:00Z"))
 }
 @Test fun unitTagAndUnknownTag() {
  assertEquals(250.0,TyreReading.from(JSONObject().put("tyreUnit","kPa").put("lFrontTyre",250))[0].pressureKPa!!,0.0)
  assertEquals(17.23689323292,TyreReading.from(JSONObject().put("tyreUnit","psi").put("lFrontTyre",2.5))[0].pressureKPa!!,0.000001)
  assertNull(TyreReading.from(JSONObject().put("tyreUnit","unknown").put("lFrontTyre",2.5))[0].pressureKPa)
 }
 @Test fun trajectoryNeverConnectsAcrossInvalidPoint() {
  val j=JSONObject("""{"points":[{"lat":31,"lon":121},{"lat":32,"lon":122}]}""")
  assertEquals(2,RecentTripView.points(j).length());j.getJSONArray("points").put(JSONObject().put("lat",99).put("lon",120));assertEquals(0,RecentTripView.points(j).length())
 }
}
