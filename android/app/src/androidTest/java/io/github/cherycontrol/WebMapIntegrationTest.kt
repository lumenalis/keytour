package io.github.cherycontrol

import android.content.Intent
import android.webkit.*
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class WebMapIntegrationTest {
 private val i get()=InstrumentationRegistry.getInstrumentation()
 private fun field(a: VehicleMapActivity,name: String)=VehicleMapActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.get(a)
 private fun text(v: View,value: String): View? {if(v is TextView && v.text.toString()==value)return v;if(v is ViewGroup)for(n in 0 until v.childCount)text(v.getChildAt(n),value)?.let {return it};return null}
 private fun waitFor(condition: ()->Boolean) {val end=System.currentTimeMillis()+15000;while(System.currentTimeMillis()<end){var ok=false;i.runOnMainSync {ok=condition()};if(ok)return;Thread.sleep(100)};fail("Timed out waiting for map state")}
 private fun js(v: WebView,code: String): String {val done=CountDownLatch(1);var result="";i.runOnMainSync {v.evaluateJavascript(code){result=it;done.countDown()}};assertTrue(done.await(5,TimeUnit.SECONDS));return result}
 @Test fun consentMarkerRefreshRecenterRevokeAndWebViewBoundaries() {
  val context=i.targetContext
  context.getSharedPreferences("map_privacy",0).edit().remove("amap_web_v1").commit()
  val activity=i.startActivitySync(Intent(context,VehicleMapActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("vin","LVTDEMA1234567890").putExtra("provider","chery").putExtra("name","合成测试车").putExtra("preview",true)) as VehicleMapActivity
  try {
   assertNull(field(activity,"mapView"))
   i.runOnMainSync {
    val consent=text(activity.window.decorView,"同意并显示地图") ?: error("Missing consent UI: configure fake Web Key and serviceHost for this test build")
    consent.performClick()
    val view=field(activity,"mapView") as WebView
    val base=view.webViewClient
    val fixture=i.context.assets.open("web-map-fixture.js").use {it.readBytes()}
    view.webViewClient=object: WebViewClient() {
     override fun shouldInterceptRequest(v: WebView,r: WebResourceRequest): WebResourceResponse? = if(r.url.host=="webapi.amap.com" && r.url.path=="/maps") WebResourceResponse("application/javascript","UTF-8",ByteArrayInputStream(fixture)) else base.shouldInterceptRequest(v,r)
     override fun shouldOverrideUrlLoading(v: WebView,r: WebResourceRequest)=base.shouldOverrideUrlLoading(v,r)
     override fun onPageFinished(v: WebView,url: String?) {base.onPageFinished(v,url)}
     override fun onReceivedError(v: WebView,r: WebResourceRequest,e: WebResourceError) {base.onReceivedError(v,r,e)}
    }
   }
   try {waitFor {field(activity,"displayedPoint")!=null}} catch(e: AssertionError) {
    var description="";var active: WebView?=null
    i.runOnMainSync {active=field(activity,"mapView") as? WebView;description="status="+(field(activity,"status") as TextView).text+" url="+active?.url+" rawPoint="+field(activity,"location")+" token="+field(activity,"pointToken")+" delivered="+field(activity,"deliveredToken")+" resumed="+field(activity,"resumed")}
    val page=active?.let {js(it,"JSON.stringify({map:window.cheryMap&&window.cheryMap.status(),fixture:window.fixtureCalls,script:document.scripts.length})")}
    throw AssertionError(description+" page="+page,e)
   }
   val view=field(activity,"mapView") as WebView
   assertEquals("\"undefined\"",js(view,"typeof Android"))
   i.runOnMainSync {assertFalse(view.settings.allowFileAccess);assertFalse(view.settings.allowContentAccess);assertFalse(view.settings.allowUniversalAccessFromFileURLs);assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW,view.settings.mixedContentMode)}
   assertEquals("true",js(view,"!!document.getElementById('fixture-marker')"))
   i.runOnMainSync {(field(activity,"recenterButton") as View).performClick()}
   assertTrue(js(view,"window.fixtureCalls.center").toInt()>=2)
   i.runOnMainSync {(field(activity,"refreshButton") as View).performClick()}
   waitFor {field(activity,"displayedPoint")!=null}
   // Exercise explicit conversion, clear, and reject stale conversion callbacks in the actual page.
   js(view,"window.cheryMap.setPoint({latitude:31.2,longitude:121.5,system:'WGS84',token:'convert-test'})")
   Thread.sleep(100)
   assertTrue((JSONTokener(js(view,"window.cheryMap.status()")).nextValue() as String).contains("convert-test"))
   js(view,"window.cheryMap.clear()")
   assertEquals("null",js(view,"JSON.parse(window.cheryMap.status()).latitude"))
   i.runOnMainSync {
    val dialog=VehicleMapActivity::class.java.getDeclaredMethod("privacySettings").apply {isAccessible=true}.invoke(activity) as android.app.AlertDialog
    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
   }
   waitFor {field(activity,"mapView")==null}
   assertFalse(context.getSharedPreferences("map_privacy",0).getBoolean("amap_web_v1",false))
   assertNull(field(activity,"displayedPoint"))
   i.runOnMainSync {assertNotNull(text(activity.window.decorView,"同意并显示地图"))}
  } finally {i.runOnMainSync {activity.finish()};context.getSharedPreferences("map_privacy",0).edit().remove("amap_web_v1").commit()}
 }
 @Test fun realSdkSyntheticCoordinateConversions() {
  org.junit.Assume.assumeTrue("Explicit opt-in required for real SDK network validation",InstrumentationRegistry.getArguments().getString("realMapNetwork")=="true")
  val context=i.targetContext
  context.getSharedPreferences("map_privacy",0).edit().putBoolean("amap_web_v1",true).commit()
  try {
   for(system in listOf("GCJ02","WGS84","BD09")) {
    val a=i.startActivitySync(Intent(context,VehicleMapActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("vin","LVTDEMA1234567890").putExtra("provider","chery").putExtra("preview",true).putExtra("preview_coordinate_system",system)) as VehicleMapActivity
    try {
     try {waitFor {field(a,"displayedPoint")!=null}} catch(e: AssertionError) {var status="";i.runOnMainSync {status=(field(a,"status") as TextView).text.toString()+" / "+(field(a,"details") as TextView).text};throw AssertionError(system+" map did not complete: "+status,e)}
     val point=field(a,"displayedPoint") as VehicleLocation
     assertTrue(point.latitude.isFinite() && point.longitude.isFinite())
     if(system!="GCJ02") assertTrue(system+" must not silently retain raw coordinates",kotlin.math.abs(point.latitude-31.2155)+kotlin.math.abs(point.longitude-121.5510)>0.0000001)
     println("Verified real SDK synthetic "+system+" display/conversion")
    } finally {i.runOnMainSync {a.finish()};i.waitForIdleSync()}
   }
  } finally {context.getSharedPreferences("map_privacy",0).edit().remove("amap_web_v1").commit()}
 }
}
