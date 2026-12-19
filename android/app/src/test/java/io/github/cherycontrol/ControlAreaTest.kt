package io.github.cherycontrol
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class ControlAreaTest {
 @Test fun respectsPlatformAndDoesNotAcceptRoutingOrCredentials() {
  assertTrue(ConfiguredControl.allows("seat","1"));assertTrue(ConfiguredControl.allows("air","1"))
  assertTrue(ConfiguredControl.allows("zhiyun:sunroofOpen","zhiyun"));assertFalse(ConfiguredControl.allows("zhiyun:sunroofOpen","0"))
  for(p in listOf(JSONObject().put("vin","other"),JSONObject().put("password","secret"),JSONObject().put("token","secret"))) {
   try {ConfiguredControl.validate(ConfiguredControl(title="空调",action="air",parameters=p),"0");fail()} catch(_: IllegalArgumentException) {}
  }
 }
 @Test fun validatesActualCatalogParametersBeforePersisting() {
  ConfiguredControl.validate(ConfiguredControl(title="空调",action="air",parameters=JSONObject().put("airControlType","1").put("temperature","24").put("times","10")),"0")
  try {ConfiguredControl.validate(ConfiguredControl(title="空调",action="air",parameters=JSONObject().put("unknown","1")),"0");fail()} catch(_: IllegalArgumentException) {}
 }
 @Test fun freeMovePushesOnlyCollisionsAndClampsEdges() {
  val a=ConfiguredControl(id="a",title="a",action="basic:LOCK",column=0,row=0)
  val b=a.copy(id="b",column=6);val c=a.copy(id="c",row=10)
  val result=ControlAreaLayout.move(listOf(a,b,c),"a",999,-10)
  assertEquals(6,result[0].column);assertEquals(4,result[1].row);assertEquals(10,result[2].row)
  assertFalse(ControlAreaLayout.overlaps(result[0],result[1]))
 }
 @Test fun oldWidgetDefaultsOpaqueAndSettingsSurviveSiblingSync() {
  val old=WidgetRecord(1,"r","t","LVTDEMA1234567890","爱车","a")
  val json=JSONObject(old.json()).apply {remove("backgroundOpacity");remove("feedback")}
  assertEquals(100,WidgetRecord.parse(json.toString()).backgroundOpacity)
  val result=WidgetStateSync.sibling(old.copy(id=2,backgroundOpacity=25),old.copy(feedback="success"))!!
  assertEquals(25,result.backgroundOpacity);assertEquals("success",result.feedback)
  assertEquals(0,WidgetRecord.parse(JSONObject(old.json()).put("backgroundOpacity",-5).toString()).backgroundOpacity)
 }
}
