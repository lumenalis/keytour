package io.github.cherycontrol
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class WidgetStateSyncTest {
 private fun record(id: Int)=WidgetRecord(id,"revision$id","token$id","LVTDEMA1234567890","爱车","account")
 @Test fun syncsStateAndRevokesOldConfirmationButPreservesSettings() {
  val source=record(1).copy(snapshot=JSONObject().put("engineState","1"),status="车辆执行成功")
  val target=record(2).copy(temperature=28,minutes=20,armed="SET_START",expires=123)
  val updated=WidgetStateSync.sibling(target,source)!!
  assertEquals("1",updated.snapshot.getString("engineState"));assertEquals("车辆执行成功",updated.status)
  assertEquals(28,updated.temperature);assertEquals(20,updated.minutes);assertEquals(target.revision,updated.revision)
  assertEquals("",updated.armed);assertEquals(0L,updated.expires);assertNotEquals(target.token,updated.token)
  source.snapshot.put("engineState","0");assertEquals("1",updated.snapshot.getString("engineState"))
 }
 @Test fun neverCrossesVehicleOrAccountOrActiveOperation() {
  val source=record(1)
  for(target in listOf(source,record(2).copy(account="other"),record(2).copy(provider="zhiyun"),record(2).copy(vin="LAAAAAAAAAAAAAAAA"))) assertNull(WidgetStateSync.sibling(target,source))
 }
 @Test fun unknownSnapshotRemovesStaleToggleState() {
  val target=record(2).copy(snapshot=JSONObject().put("engineState","0"))
  assertNull(WidgetToggle.next("ENGINE",WidgetStateSync.sibling(target,record(1))!!.snapshot))
 }
 @Test fun completedRefreshRecoversInterruptedSiblingAndRevokesItsOldButton() {
  val interrupted=record(2).copy(running=true,armed="SET_START",snapshot=JSONObject().put("engineState","0"))
  val fresh=record(1).copy(snapshot=JSONObject().put("engineState","1"))
  val recovered=WidgetStateSync.sibling(interrupted,fresh)!!
  assertFalse(recovered.running);assertEquals("",recovered.armed);assertNotEquals(interrupted.token,recovered.token)
  assertEquals(Action.STOP,WidgetToggle.next("ENGINE",recovered.snapshot))
  assertNull(WidgetStateSync.sibling(interrupted,fresh.copy(running=true)))
 }

}
