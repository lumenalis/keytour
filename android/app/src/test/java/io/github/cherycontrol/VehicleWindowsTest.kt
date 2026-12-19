package io.github.cherycontrol

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VehicleWindowsTest {
 private val fields=listOf("frontLeftWindowState","frontRightWindowState","backLeftWindowState","backRightWindowState")
 private fun all(value: Any)=JSONObject().apply {fields.forEach {put(it,value)}}
 @Test fun confirmedTelemetryDoesNotReuseCommandOrAggregateEnums() {
  assertEquals("已关闭",VehicleWindows.summary(all(2)))
  assertEquals("未关闭",VehicleWindows.summary(all("1")))
  assertTrue(VehicleWindows.readings(all(1)).all {it.state==VehicleWindowReading.State.NOT_CLOSED})
  assertNotEquals("通风中",VehicleWindows.summary(all(1)))
  // Explicit iOS compatibility policy: zero is displayed closed, not a verified protocol enum.
  assertEquals("已关闭",VehicleWindows.summary(all(2).put(fields[0],0).put("windowStatus",0)))
 }
 @Test fun fourWindowsAreIndependentAndOverrideLegacyAggregate() {
  val json=JSONObject().put(fields[0],"open").put(fields[1],"closed").put(fields[2],"vent").put(fields[3],2).put("windowStatus",0)
  val readings=VehicleWindows.readings(json)
  assertEquals(listOf("左前","右前","左后","右后"),readings.map {it.position})
  assertEquals(listOf("已打开","已关闭","通风中","已关闭"),readings.map {it.label})
  assertEquals("部分开启",VehicleWindows.summary(json));assertTrue(readings[0].attention)
 }
 @Test fun missingUnknownAndUnreportedNeverBecomeClosed() {
  assertTrue(VehicleWindows.readings(JSONObject()).isEmpty());assertNull(VehicleWindows.summary(JSONObject()))
  assertEquals("已关闭",VehicleWindows.summary(JSONObject().put("windowStatus",0)))
  assertEquals("通风中",VehicleWindows.summary(JSONObject().put("windowStatus",2)))
  val json=JSONObject().put(fields[0],255).put("windowStatus",0);val readings=VehicleWindows.readings(json)
  assertEquals("未识别（255）",readings[0].label);assertEquals("未上报",readings[1].label);assertEquals("部分状态未知",VehicleWindows.summary(json))
  assertEquals("部分状态未知",VehicleWindows.summary(all(2).apply {remove(fields[3])}))
  assertTrue(VehicleWindows.readings(all(" ")).isEmpty())
  assertEquals(24,VehicleWindows.readings(all("x".repeat(100)))[0].raw.length)
 }
 @Test fun fullTextOpenVentAndWhitespaceAreSupportedWithoutGuessingNumbers() {
  assertEquals("通风中",VehicleWindows.summary(all(" vent ")))
  assertEquals("已打开",VehicleWindows.summary(all("OPENED")))
  assertEquals("已关闭",VehicleWindows.summary(all("关闭")))
  assertEquals("部分状态未知",VehicleWindows.summary(all(true)))
 }
}
