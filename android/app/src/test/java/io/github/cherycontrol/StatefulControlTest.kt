package io.github.cherycontrol

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StatefulControlTest {
 @Test fun knownStatesResolveOppositeAndUnknownNeverSubmits() {
  val groups=mapOf("LOCK" to "doorLock","AIR" to "airState","ENGINE" to "engineState")
  for((g,k) in groups) for(value in listOf("0","1")) {
   val shown=JSONObject().put(k,value)
   assertNotNull(StatefulControl.resolve(g,shown,JSONObject(shown.toString())))
   assertNull(StatefulControl.resolve(g,shown,JSONObject().put(k,if(value=="0") "1" else "0")))
   assertNull(StatefulControl.resolve(g,shown,JSONObject()))
   assertNull(StatefulControl.resolve(g,JSONObject(),shown))
  }
  assertEquals("点按刷新车况",StatefulControl.hint("AIR",JSONObject()))
 }
 @Test fun explicitOptInPreservesGeometryAndCustomNames() {
  val c=ConfiguredControl(title="我的空调",action="basic:AIR_ON",width=4,height=5,column=3,row=7)
  val t=StatefulControl.convert(c,"AIR");assertEquals(c.id,t.id);assertEquals(4,t.width);assertEquals(7,t.row);assertEquals(c.title,t.title)
  ConfiguredControl.validate(t,"zhiyun");assertEquals(t.action,ConfiguredControl.parse(t.json()).action)
  assertThrows(IllegalArgumentException::class.java) {ConfiguredControl.validate(t.copy(parameters=JSONObject().put("temperature",26)),"0")}
  assertThrows(IllegalStateException::class.java) {VehiclePresentation.configured(t.copy(action="toggle:ENGINE"),JSONObject().put("platform",0).put("powerType",1))}
 }
 @Test fun mergeOnlySafeBasicPairsAndPreserveOtherControls() {
  val first=ConfiguredControl(title=Action.LOCK.title,action="basic:LOCK",row=8)
  val second=ConfiguredControl(title=Action.UNLOCK.title,action="basic:UNLOCK",row=9)
  val catalog=ConfiguredControl(title="我的参数",action="air",parameters=JSONObject().put("temperature",26))
  val other=ConfiguredControl(title="寻车",action="basic:FIND")
  val merged=StatefulControl.merge(listOf(first,catalog,second,other))
  assertEquals(3,merged.size);assertEquals(first.id,merged[0].id);assertEquals(first.row,merged[0].row);assertEquals("toggle:LOCK",merged[0].action);assertSame(catalog,merged[1]);assertSame(other,merged[2]);assertEquals("车锁",merged[0].title)
  assertEquals(merged,StatefulControl.merge(merged))
  assertEquals(1,StatefulControl.merge(listOf(StatefulControl.convert(first,"LOCK"),first,second)).size)
  assertEquals(listOf(first),StatefulControl.merge(listOf(first)))
 }
 @Test fun widgetMergeKeepsOrderAndNonSwitchOperations() {
  assertEquals(listOf("findCar","toggleAir","windowVent","toggleLock"),WidgetCustomization.mergeSwitches(listOf("findCar","airOff","windowVent","airOn","lock","unlock")))
  assertEquals(listOf("toggleAir"),WidgetCustomization.mergeSwitches(listOf("toggleAir","airOff")))
  assertEquals(listOf("tailgateOpen","tailgateClose"),WidgetCustomization.mergeSwitches(listOf("tailgateOpen","tailgateClose")))
 }
}
