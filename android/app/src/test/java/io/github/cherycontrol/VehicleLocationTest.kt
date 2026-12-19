package io.github.cherycontrol
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class VehicleLocationTest {
 private val vin="LVTDEMA1234567890"
 private fun point()=JSONObject().put("vin",vin).put("latitude","31.2").put("longitude",121.5)
 @Test fun acceptsFlatNestedAndAliasCoordinatesWithoutInventingTypeOrTime() {
  val result=VehicleLocation.parse(JSONObject().put("vin",vin).put("location",JSONObject().put("lat",31.2).put("lon",121.5)).put("systemDatetime","server-now"),vin)
  assertEquals(31.2,result.latitude,0.0);assertEquals(VehicleCoordinateSystem.UNKNOWN,result.system);assertEquals("",result.reportedAt)
 }
 @Test fun rejectsWrongVehicleAtEitherLevel() {
  assertThrows(IllegalArgumentException::class.java) {VehicleLocation.parse(point().put("vin","other"),vin)}
  assertThrows(IllegalArgumentException::class.java) {VehicleLocation.parse(JSONObject().put("vin","other").put("location",point()),vin)}
 }
 @Test fun refusesInvalidOrConflictingCoordinates() {
  for(j in listOf(point().put("latitude",91),point().put("longitude",181),point().put("latitude",0).put("longitude",0),point().put("lat",32),point().put("latitude","NaN"),point().put("latitude","1e999"))) assertThrows(Exception::class.java) {VehicleLocation.parse(j,vin)}
  val p=point().apply {remove("latitude")};assertThrows(IllegalArgumentException::class.java) {VehicleLocation.parse(p,vin)}
 }
 @Test fun onlyExplicitRecognizedMetadataSelectsConversion() {
  for((input,expected) in listOf("GCJ-02" to VehicleCoordinateSystem.GCJ02,"WGS_84" to VehicleCoordinateSystem.WGS84,"BD09" to VehicleCoordinateSystem.BD09,"1" to VehicleCoordinateSystem.UNKNOWN,"unknown" to VehicleCoordinateSystem.UNKNOWN)) assertEquals(expected,VehicleLocation.parse(point().put("coordinateSystem",input),vin).system)
  assertEquals(VehicleCoordinateSystem.UNKNOWN,VehicleLocation.parse(point().put("coordinateSystem","GCJ02").put("coordType","GPS"),vin).system)
 }
 @Test fun preservesOnlyReportedVehicleTime() {
  assertEquals("vehicle-time",VehicleLocation.parse(point().put("time","vehicle-time"),vin).reportedAt)
  assertEquals("",VehicleLocation.parse(point().put("time",123),vin).reportedAt)
 }
}
