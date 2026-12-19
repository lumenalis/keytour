package io.github.cherycontrol
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class WidgetRefreshPassTest {
 private fun record(id: Int)=WidgetRecord(id,"revision$id","token$id","LAAAAAAAAAAAAAAAA","车","account",designCode="")
 private class Source: WidgetReadOnlySource {
  var calls=0;var pending=false;var owner="account";var afterRead: ()->Unit={}
  override fun restore()=true
  override fun account()=owner
  override fun hasPending()=pending
  override fun vehicles()=setOf("LAAAAAAAAAAAAAAAA")
  override fun state(vin: String): JSONObject {calls++;afterRead();return JSONObject().put("doorLock","0")}
 }
 @Test fun oneQueryUpdatesSameVehicleSiblingsAndPreservesLayout() {
  val a=record(1);val b=record(2).copy(backgroundOpacity=40);val other=record(3).copy(provider="qq")
  val records=mutableMapOf(1 to a,2 to b,3 to other);val source=Source()
  WidgetRefreshPass.run(records.values.toList(),"chery","account",source,{false},{true},records::get,{old,new->records[old.id]=new;true})
  assertEquals(1,source.calls);assertEquals("0",records[1]!!.snapshot.optString("doorLock"));assertEquals(40,records[2]!!.backgroundOpacity);assertSame(other,records[3]);assertTrue(records[1]!!.snapshot.has("_widgetFetchedAt"))
 }
 @Test fun accountChangeReconfigurationAndPendingCannotBeOverwritten() {
  val a=record(1);var current=a;val source=Source().apply {afterRead={current=a.copy(revision="new")}}
  WidgetRefreshPass.run(listOf(a),"chery","account",source,{false},{true},{current},{_,_->fail("must not write reconfigured binding");false})
  source.afterRead={source.owner="other"}
  WidgetRefreshPass.run(listOf(a),"chery","account",source,{false},{true},{a},{_,_->fail("must not write old account");false})
  val pending=Source().apply {this.pending=true}
  WidgetRefreshPass.run(listOf(a),"chery","account",pending,{false},{true},{a},{_,_->false});assertEquals(0,pending.calls)
 }
}
