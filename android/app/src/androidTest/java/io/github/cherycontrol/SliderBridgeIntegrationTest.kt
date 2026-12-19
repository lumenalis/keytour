package io.github.cherycontrol

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import androidx.test.platform.app.InstrumentationRegistry
import io.github.cheryvehiclesdk.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Synthetic JS result only. No challenge solving, vehicle requests or SMS sends. */
class SliderBridgeIntegrationTest {
 private fun web(v:View):WebView? {if(v is WebView)return v;if(v is ViewGroup)for(i in 0 until v.childCount)web(v.getChildAt(i))?.let {return it};return null}
 @Test fun verifiedJavascriptResultReachesNativeAndRemainsSingleUse() {
  val i=InstrumentationRegistry.getInstrumentation()
  val activity=i.startActivitySync(Intent(i.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("preview",true)) as MainActivity
  val latch=CountDownLatch(1);val session=SliderSession("00000000000");var error:Throwable?=null
  try {
   i.runOnMainSync {
    val dialog=SliderCaptchaDialog.show(activity,session) {r->error=r.exceptionOrNull();latch.countDown()}
    val view=web(dialog.window!!.decorView)!!;val original=view.webViewClient
    view.webViewClient=object:WebViewClient() {
     override fun shouldInterceptRequest(v:WebView,r:WebResourceRequest):WebResourceResponse? {
      if(r.url.host=="turing.captcha.qcloud.com" && r.url.path=="/TJCaptcha.js")return WebResourceResponse("application/javascript","UTF-8",ByteArrayInputStream("window.TencentCaptcha=function(id,cb){this.destroy=function(){};this.show=function(){setTimeout(function(){cb({ret:0,ticket:'synthetic-ticket',randstr:'synthetic-randstr'});},100);};};".toByteArray()))
      return original.shouldInterceptRequest(v,r)
     }
     override fun shouldOverrideUrlLoading(v:WebView,r:WebResourceRequest)=original.shouldOverrideUrlLoading(v,r)
     override fun onReceivedError(v:WebView,r:WebResourceRequest,e:WebResourceError)=original.onReceivedError(v,r,e)
    }
   }
   assertTrue("Bridge completion timeout",latch.await(25,TimeUnit.SECONDS))
   assertNull("Native callback failed: ${error?.stackTraceToString()}",error)
   assertEquals("verified",session.status)
   assertEquals("synthetic-ticket",session.consume("00000000000").getString("ticket"))
   assertTrue(runCatching {session.consume("00000000000")}.isFailure)
  } finally {i.runOnMainSync {activity.finish()}}
 }
}
