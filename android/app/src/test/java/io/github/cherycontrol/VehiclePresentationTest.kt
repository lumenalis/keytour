package io.github.cherycontrol

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import io.github.cheryvehiclesdk.energy

class VehiclePresentationTest {
 @Test fun providerEnumsAreIsolated() {
  assertTrue(VehiclePresentation.electric(JSONObject().put("platform",0).put("powerType",1)))
  assertTrue(VehiclePresentation.electric(JSONObject().put("platform",0).put("powerType",1.0)))
  assertFalse(VehiclePresentation.electric(JSONObject().put("platform",0).put("engineType",1)))
  assertTrue(VehiclePresentation.electric(JSONObject().put("platform","zhiyun").put("engineType",1)))
  assertFalse(VehiclePresentation.electric(JSONObject().put("platform","zhiyun").put("engineType",3).put("powerType",1)))
 }
 @Test fun electricControlsRejectOldBasicAndConfiguredEngineActions() {
  val car=JSONObject().put("platform",0).put("powerType",1)
  for(action in listOf(Action.START,Action.STOP)) {assertFalse(VehiclePresentation.allows(action,car));assertThrows(IllegalStateException::class.java) {VehiclePresentation.requireAction(action,car)}}
  assertTrue(VehiclePresentation.allows(Action.AIR_ON,car))
  assertThrows(IllegalStateException::class.java) {VehiclePresentation.configured(ConfiguredControl(title="旧启动",action="basic:START"),car)}
  assertThrows(IllegalStateException::class.java) {ZhiyunVehicleService.command(Action.START,JSONObject().put("engineType",1),24,10)}
 }
 @Test fun electricRangeFallbackAndInvalidEnergyValues() {
  val s=JSONObject().put("electricitySurplus",39).put("pureElectricRange",201)
  assertEquals("39",VehiclePresentation.battery(s));assertEquals("201",VehiclePresentation.range(s))
  s.put("electricitymileage",0);assertEquals("0",VehiclePresentation.range(s))
  s.put("electricitymileage","invalid");assertEquals(201.0,s.energy.electricRange!!,0.0)
  for(n in listOf(-1,65535,4294967295L,281474976710655L)) assertEquals("—",VehiclePresentation.number(n))
  assertEquals("—",VehiclePresentation.number(101,true));assertEquals("0",VehiclePresentation.number(0,true))
 }

 @Test fun averageFuelIsSeparateFromFuelPercentAndNoOtherFieldIsSubstituted() {
  assertEquals("8.4",VehiclePresentation.averageFuel(JSONObject().put("averageFuel","8.4")))
  assertEquals("0",VehiclePresentation.averageFuel(JSONObject().put("averageFuel",0)))
  assertEquals("—",VehiclePresentation.averageFuel(JSONObject().put("oilSurplus",8.4).put("afterAddOilAverageEnergy",8.4)))
  for(raw in listOf("65535","-1","NaN","Infinity","","invalid")) assertEquals("—",VehiclePresentation.averageFuel(JSONObject().put("averageFuel",raw)))
 }
 @Test fun stspRangeSplitsFuelElectricAndCombined() {
  val s=JSONObject().put("_healthProtocol","stsp").put("soc","34.3").put("mileageSurplus","188.0").put("oilSurplus",34)
  assertEquals("188",VehiclePresentation.fuelRange(s))
  assertEquals("71",VehiclePresentation.pureElectricRange(s))
  assertEquals("259",VehiclePresentation.combinedRange(s))
  val legacy=JSONObject(s.toString());legacy.remove("_healthProtocol")
  assertEquals("259",VehiclePresentation.combinedRange(legacy))
  val explicit=JSONObject(s.toString()).put("comprehensiveMileage",520)
  assertEquals("520",VehiclePresentation.combinedRange(explicit))
  val other=JSONObject().put("electricitymileage",201).put("mileageSurplus",528)
  assertEquals("201",VehiclePresentation.combinedRange(other))
  assertEquals("528",VehiclePresentation.fuelRange(other))
  val missing=JSONObject().put("_healthProtocol","stsp").put("soc","34.3")
  assertEquals("71",VehiclePresentation.combinedRange(missing))
 }
 @Test fun energySentinelsUseValidFallbackButZeroAnd255AreRealValues() {
  val s=JSONObject().put("electricitymileage",65535).put("pureElectricRange",201)
  assertEquals("201",VehiclePresentation.range(s))
  s.put("electricitymileage",0);assertEquals("0",VehiclePresentation.range(s))
  s.put("electricitymileage",255);assertEquals("255",VehiclePresentation.range(s))
  s.put("electricitymileage",4294967295L).put("pureElectricRange",281474976710655L);assertEquals("—",VehiclePresentation.range(s))
 }
}
