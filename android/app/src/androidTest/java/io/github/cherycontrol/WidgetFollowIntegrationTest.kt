package io.github.cherycontrol
import android.appwidget.*
import android.content.ComponentName
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
class WidgetFollowIntegrationTest {
 @Test fun allRealBindingsFollowAndPauseRevokesOldCapabilities() {
  val c=InstrumentationRegistry.getInstrumentation().targetContext
  assumeTrue("Dedicated empty widget host required",WidgetStore.ids(c).isEmpty())
  val secure=SecureStore(c);val previous=secure.read("widget.follow.target");val host=AppWidgetHost(c,9382);val ids=mutableListOf<Int>();val store=WidgetStore(c)
  try {
   repeat(2) {index->val id=host.allocateAppWidgetId();ids+=id
    assertTrue(AppWidgetManager.getInstance(c).bindAppWidgetIdIfAllowed(id,ComponentName(c,VehicleSmallWidgetProvider::class.java)))
    store.save(WidgetRecord(id,"revision$index","token$index","LAAAAAAAAAAAAAAAA","旧车","old-account",snapshot=JSONObject().put("doorLock",0),armed="LOCK",backgroundOpacity=40+index))
   }
   val t=JSONObject().put("provider","qq").put("account","qq:synthetic").put("vin","LBBBBBBBBBBBBBBBB").put("name","当前车辆").put("car",JSONObject().put("platform","qq"))
   WidgetFollow.sync(c,t)
   val switched=ids.map {store.read(it)!!}
   switched.forEachIndexed {index,r->assertTrue(WidgetFollow.matches(r,t));assertEquals(0,r.snapshot.length());assertEquals("",r.armed);assertEquals(40+index,r.backgroundOpacity);assertNotEquals("token$index",r.token)}
   WidgetFollow.sync(c,null)
   ids.forEachIndexed {index,id->val r=store.read(id)!!;assertFalse(WidgetFollow.matches(r,WidgetFollow.target(c)));assertNotEquals(switched[index].token,r.token)}
  } finally {ids.forEach {host.deleteAppWidgetId(it);store.remove(it)};secure.write("widget.follow.target",previous);WidgetRefreshSchedule.ensure(c)}
 }
}
