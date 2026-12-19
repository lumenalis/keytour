package io.github.cherycontrol
import io.github.cheryvehiclesdk.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class WidgetEngineTest {
 private val vin="LVTDEMA1234567890"
 private inner class Journal: WidgetJournal {
  var record=WidgetRecord(1,"revision","nonce",vin,"爱车","account")
  var reject=false
  var rejectPublish=false
  val published=mutableListOf<WidgetRecord>()
  override fun publishSnapshot(source: WidgetRecord) {if(rejectPublish) error("sibling storage failure");published.add(source.copy(snapshot=JSONObject(source.snapshot.toString())))}
  override fun read(id: Int)=record
  override fun replace(expected: WidgetRecord,replacement: WidgetRecord): Boolean {if(reject) error("disk");if(record.revision!=expected.revision||record.token!=expected.token)return false;record=replacement;return true}
 }
 private inner class Backend: WidgetBackend {
  var pureElectric=false;var submits=0;var receiptCalls=0;var ticket: CommandTicket?=null;var owner="account";var lose=false;var platform=0
  override fun restore()=true
  override fun account()=owner
  override fun vehicles()=listOf(JSONObject().put("vin",vin).put("platform",platform).put("powerType",if(pureElectric) 1 else 3))
  var live=JSONObject().put("mileageSurplus",528)
  var failState=false
  var receiptStatus="success"
  var submitted: Action?=null
  override fun state(vin: String): JSONObject {if(failState) throw CheryException("transport");return JSONObject(live.toString())}
  override fun pending()=ticket
  override fun submit(action: Action,vin: String,temperature: Int,minutes: Int) {submitted=action;submits++;ticket=CommandTicket(vin,"seq",action.name,true);if(lose)throw CheryException("transport")}
  override fun receipt(wait: Boolean): CommandResult {receiptCalls++;ticket=null;return CommandResult(receiptStatus)}
 }
 @Test fun persistenceFailureNeverSends() {val j=Journal();j.reject=true;val b=Backend();WidgetEngine(j,b).run(1,"revision","nonce","LOCK",false);assertEquals(0,b.submits)}
 @Test fun staleConfigurationNeverSends() {val j=Journal();val b=Backend();WidgetEngine(j,b).run(1,"old-revision","nonce","LOCK",false);assertEquals(0,b.submits)}
 @Test fun confirmationAndReplay() {val j=Journal();val b=Backend();val e=WidgetEngine(j,b);e.run(1,"revision","nonce","LOCK",true);assertEquals(0,b.submits);e.run(1,"revision","nonce","LOCK",true);assertEquals(1,b.submits);e.run(1,"revision","nonce","LOCK",true);assertEquals(1,b.submits)}
 @Test fun pendingBlocksAllNewCommands() {val j=Journal();val b=Backend();b.ticket=CommandTicket(vin,"","lock",false,1);WidgetEngine(j,b).run(1,"revision","nonce","UNLOCK",false);assertEquals(0,b.submits);assertEquals(0,b.receiptCalls)}
 @Test fun changedAccountBlocksSend() {val j=Journal();val b=Backend();b.owner="other";WidgetEngine(j,b).run(1,"revision","nonce","LOCK",false);assertEquals(0,b.submits)}
 @Test fun uncertainSubmitRetainsPending() {val j=Journal();val b=Backend();b.lose=true;val e=WidgetEngine(j,b);e.run(1,"revision","nonce","LOCK",false);assertNotNull(b.ticket);e.run(1,"revision",j.record.token,"LOCK",false);assertEquals(1,b.submits)}
 @Test fun interruptedCommandRequiresExplicitRefresh() {val j=Journal();j.record=j.record.copy(running=true);val b=Backend();WidgetEngine(j,b).run(1,"revision","nonce","LOCK",false);assertEquals(0,b.submits)}
 @Test fun otherVehicleReceiptCannotBeRead() {val j=Journal();val b=Backend();b.ticket=CommandTicket("LAAAAAAAAAAAAAAAA","seq","lock",true);WidgetEngine(j,b).run(1,"revision","nonce","RECEIPT",false);assertEquals(0,b.receiptCalls)}
 @Test fun confirmationExpires() {val j=Journal();val b=Backend();var time=0L;val e=WidgetEngine(j,b,{time});e.run(1,"revision","nonce","LOCK",true);time=21000;e.run(1,"revision","nonce","LOCK",true);assertEquals(0,b.submits)}
 @Test fun explicitRefreshPublishesFreshSnapshot() {val j=Journal();val b=Backend();b.live.put("engineState","1");WidgetEngine(j,b).run(1,"revision","nonce","REFRESH",false);assertEquals("1",j.published.single().snapshot.getString("engineState"))}
 @Test fun completedCommandPublishesReceiptAndSnapshot() {val j=Journal();val b=Backend();b.live.put("doorLock","0");WidgetEngine(j,b).run(1,"revision","nonce","LOCK",false);assertEquals("车辆执行成功",j.published.single().status);assertEquals("0",j.published.single().snapshot.getString("doorLock"))}
 @Test fun successfulReceiptWithFailedStatePublishesUnknownRatherThanOldState() {val j=Journal();j.record=j.record.copy(snapshot=JSONObject().put("engineState","0"));val b=Backend();b.ticket=CommandTicket(vin,"seq","start",true);b.failState=true;WidgetEngine(j,b).run(1,"revision","nonce","RECEIPT",false);assertEquals(1,j.published.size);assertNull(WidgetToggle.next("ENGINE",j.published.single().snapshot));assertTrue(j.record.status.contains("刷新失败"))}
 @Test fun smartPairsResolveExplicitCommands() {
  val cases=listOf(Triple("doorLock","0",Action.UNLOCK),Triple("doorLock","1",Action.LOCK),Triple("airState","0",Action.AIR_OFF),Triple("airState","1",Action.AIR_ON),Triple("engineState","0",Action.START),Triple("engineState","1",Action.STOP))
  for((key,value,action) in cases) {val j=Journal();val b=Backend();b.live.put(key,value);WidgetEngine(j,b).run(1,"revision","nonce","SET_${action.name}",false);assertEquals(action,b.submitted);assertEquals(1,b.submits)}
 }
 @Test fun staleToggleUpdatesWithoutSendingOpposite() {val j=Journal();val b=Backend();b.live.put("doorLock","1");WidgetEngine(j,b).run(1,"revision","nonce","SET_UNLOCK",false);assertEquals(0,b.submits);assertEquals("1",j.record.snapshot.getString("doorLock"));assertNotEquals("nonce",j.record.token)}
 @Test fun unknownStateNeverDefaultsToStart() {val j=Journal();val b=Backend();WidgetEngine(j,b).run(1,"revision","nonce","SET_START",false);assertEquals(0,b.submits);assertTrue(j.record.status.contains("未知"))}
 @Test fun failedPreflightNeverSubmits() {val j=Journal();val b=Backend();b.failState=true;WidgetEngine(j,b).run(1,"revision","nonce","SET_START",false);assertEquals(0,b.submits)}
 @Test fun changingStateBetweenConfirmationClicksCancels() {val j=Journal();val b=Backend();b.live.put("engineState","0");val e=WidgetEngine(j,b);e.run(1,"revision","nonce","SET_START",true);assertEquals("SET_START",j.record.armed);b.live.put("engineState","1");e.run(1,"revision","nonce","SET_START",true);assertEquals(0,b.submits);assertEquals("",j.record.armed)}
 @Test fun smartConfirmationRemainsBoundToSameExplicitAction() {val j=Journal();val b=Backend();b.live.put("airState","1");val e=WidgetEngine(j,b);e.run(1,"revision","nonce","SET_AIR_ON",true);assertEquals(0,b.submits);e.run(1,"revision","nonce","SET_AIR_ON",true);assertEquals(Action.AIR_ON,b.submitted);e.run(1,"revision","nonce","SET_AIR_ON",false);assertEquals(1,b.submits)}
 @Test fun smartPendingBlocksBeforeStateLookup() {val j=Journal();val b=Backend();b.ticket=CommandTicket(vin,"","lock",false,1);b.failState=true;WidgetEngine(j,b).run(1,"revision","nonce","SET_START",false);assertEquals(0,b.submits);assertTrue(j.record.status.contains("未确认"))}

 @Test fun zhiyunAirOffRequiresConfirmationEvenWhenGlobalConfirmationIsDisabled() {val j=Journal();j.record=j.record.copy(provider="zhiyun");val b=Backend();b.live.put("airState","0");val e=WidgetEngine(j,b);e.run(1,"revision","nonce","SET_AIR_OFF",false);assertEquals(0,b.submits);assertTrue(j.record.status.contains("熄火"));e.run(1,"revision","nonce","SET_AIR_OFF",false);assertEquals(Action.AIR_OFF,b.submitted)}
 @Test fun legacyWidgetBindingDefaultsToCheryAndRoundTripsProvider() {val r=Journal().record;val old=JSONObject(r.json()).apply {remove("provider")};assertEquals("chery",WidgetRecord.parse(old.toString()).provider);assertEquals("zhiyun",WidgetRecord.parse(r.copy(provider="zhiyun").json()).provider);assertEquals("jetour",WidgetRecord.parse(r.copy(provider="jetour").json()).provider)}

 @Test fun stspToggleLockRequiresSecondClickAndThenSends() {
  val j=Journal();j.record=j.record.copy(provider="jetour");val b=Backend();b.platform=2;b.live.put("doorLock","0")
  val e=WidgetEngine(j,b)
  e.run(1,"revision","nonce","SET_UNLOCK",false)
  assertEquals(0,b.submits);assertEquals("SET_UNLOCK",j.record.armed);assertTrue(j.record.status.contains("确认"))
  e.run(1,"revision",j.record.token,"SET_UNLOCK",false)
  assertEquals(Action.UNLOCK,b.submitted);assertEquals(1,b.submits)
 }

 @Test fun failedFinalReceiptAlsoPublishesMeasuredState() {val j=Journal();val b=Backend();b.receiptStatus="failed";b.live.put("doorLock","1");WidgetEngine(j,b).run(1,"revision","nonce","LOCK",false);assertEquals("1",j.published.single().snapshot.getString("doorLock"));assertTrue(j.published.single().status.contains("失败"))}

 @Test fun siblingCacheFailureCannotMisreportConfirmedVehicleSuccessOrResubmit() {val j=Journal();j.rejectPublish=true;val b=Backend();val e=WidgetEngine(j,b);e.run(1,"revision","nonce","LOCK",false);assertEquals(1,b.submits);assertTrue(j.record.status.contains("车辆执行成功"));assertTrue(j.record.status.contains("部分组件同步失败"));e.run(1,"revision","nonce","LOCK",false);assertEquals(1,b.submits)}

 @Test fun legacyElectricEngineWidgetCannotArmOrSubmit() {
  for(op in listOf("START","STOP","SET_START","SET_STOP")) for(confirm in listOf(false,true)) {
   val j=Journal();val b=Backend().apply {pureElectric=true;live.put("engineState",if(op.endsWith("STOP")) "1" else "0")}
   WidgetEngine(j,b).run(1,"revision","nonce",op,confirm)
   assertEquals(0,b.submits);assertEquals(0,b.receiptCalls);assertEquals("",j.record.armed);assertTrue(j.record.status.contains("纯电"))
  }
 }
}
