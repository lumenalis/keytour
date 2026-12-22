package io.github.cherycontrol

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class HomeQuickActionTest {
 private fun entry(provider: String="chery")=HomeQuickAction(title="锁车",provider=provider,account=(if(provider=="zhiyun") "zhiyun:" else "")+"a".repeat(64),vin="LVTDEMA1234567890",vehicleName="测试车",action=Action.LOCK)
 @Test fun roundTripAndAccountVehicleBinding() {
  val e=entry();assertEquals(e,HomeQuickAction.parse(e.json()))
  val car=JSONObject().put("vin",e.vin).put("platform",0)
  assertTrue(e.matches("chery",e.account,car));assertFalse(e.matches("zhiyun",e.account,car));assertFalse(e.matches("chery","b".repeat(64),car));assertFalse(e.matches("chery",e.account,JSONObject(car.toString()).put("vin","LVTDEMA1234567891")))
  val z=entry("zhiyun");assertEquals(z,HomeQuickAction.parse(z.json()))
 }
 @Test fun closedConfigurationsFailValidation() {
  val e=entry()
  for(bad in listOf(e.copy(id="not-uuid"),e.copy(title=" "),e.copy(provider="unknown"),e.copy(account=""),e.copy(vin="invalid"),e.copy(temperature=31),e.copy(minutes=31),entry("zhiyun").copy(action=Action.TAIL_OPEN),entry("zhiyun").copy(action=Action.AIR_ON,minutes=20))) assertThrows(IllegalArgumentException::class.java) {bad.validate()}
  assertThrows(IllegalArgumentException::class.java) {HomeQuickAction.decode(JSONArray(listOf(e.json(),e.json())).toString())}
  assertThrows(IllegalArgumentException::class.java) {HomeQuickAction.decode(JSONArray((1..5).map {entry().json()}).toString())}
 }
 @Test fun jetourShortcutsValidateAndRecommendForPlatformTwo() {
  val j=entry("jetour");assertEquals(j,HomeQuickAction.parse(j.json()))
  val air=j.copy(action=Action.AIR_ON,temperature=25,minutes=15);assertEquals(air,HomeQuickAction.parse(air.json()))
  assertThrows(IllegalArgumentException::class.java) {air.copy(minutes=31).validate()}
  val car=JSONObject().put("vin",j.vin).put("platform","2").put("_provider","jetour").put("vehicleName","山海 T2")
  assertTrue(air.matches("jetour",j.account,car))
  val recommended=HomeQuickActions.recommendedFor(listOf(car),"jetour",j.account)
  assertEquals(listOf(Action.LOCK,Action.AIR_ON,Action.FIND,Action.CLOSE),recommended.map {it.action})
  assertTrue(recommended.all {it.provider=="jetour" && it.minutes==10})
  assertTrue(recommended.all {runCatching {it.validate()}.isSuccess})
 }
 @Test fun oldElectricEngineShortcutCannotMatchFreshVehicle() {
  val e=entry().copy(action=Action.START)
  assertFalse(e.matches(e.provider,e.account,JSONObject().put("vin",e.vin).put("platform",0).put("powerType",1)))
 }

 private class Fake(val entry: HomeQuickAction): VehicleGateway {
  override var pending: io.github.cheryvehiclesdk.CommandTicket?=null
  var loggedIn=true;var account=entry.account;var sends=0
  var car=JSONObject().put("vin",entry.vin).put("platform",0)
  override fun restore()=loggedIn
  override fun accountTag()=account
  override fun vehicles()=listOf(car)
  override fun state(vin: String)=JSONObject()
  override fun submit(action: Action,vin: String,temperature: Int,minutes: Int) {sends++;pending=io.github.cheryvehiclesdk.CommandTicket(vin,"fixture-seq",action.name,true)}
  override fun receipt(wait: Boolean)=io.github.cheryvehiclesdk.CommandResult("success").also {pending=null}
  override fun login(phone: String,secret: String,sms: Boolean) {error("must not login automatically")}
  override fun sms(phone: String,slider: JSONObject?) {error("must not send SMS")}
  override fun location(vin: String)=error("no location query")
  override fun dismissPending(expected: io.github.cheryvehiclesdk.CommandTicket) {error("must preserve receipt")}
  override fun logout() {error("must not change sessions")}
 }
 @Test fun changedConfigurationAccountAndVehicleNeverSubmit() {
  val e=entry()
  val cases=listOf(Fake(e).apply {loggedIn=false},Fake(e).apply {account="b".repeat(64)},Fake(e).apply {car.put("vin","LVTDEMA1234567891")},Fake(e).apply {pending=io.github.cheryvehiclesdk.CommandTicket(e.vin,"old","LOCK",true)})
  for(f in cases) {assertThrows(IllegalStateException::class.java) {HomeQuickActionExecution.execute(e,e,f)};assertEquals(0,f.sends)}
  val f=Fake(e)
  assertThrows(IllegalStateException::class.java) {HomeQuickActionExecution.execute(e,null,f)}
  assertThrows(IllegalStateException::class.java) {HomeQuickActionExecution.execute(e,e.copy(title="已改名"),f)}
  assertEquals(0,f.sends)
 }
 @Test fun supportedBindingExecutesOnceAndOldElectricShortcutIsBlocked() {
  val e=entry();val f=Fake(e);assertEquals("success",HomeQuickActionExecution.execute(e,e,f).status);assertEquals(1,f.sends)
  val engine=e.copy(action=Action.START);val electric=Fake(engine).apply {car.put("powerType",1)}
  assertThrows(IllegalStateException::class.java) {HomeQuickActionExecution.execute(engine,engine,electric)};assertEquals(0,electric.sends)
 }
}
