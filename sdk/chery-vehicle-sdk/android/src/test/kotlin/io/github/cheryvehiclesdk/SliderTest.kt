package io.github.cheryvehiclesdk
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
class SliderTest {
 private fun vectors()=JSONObject(javaClass.getResourceAsStream("/slider_vectors.json")!!.bufferedReader().readText())
 @Test fun sharedVectors(){val v=vectors();val cases=v.getJSONArray("cases");for(i in 0 until cases.length()){val c=cases.getJSONObject(i);val s=SliderSession(v.getString("phone"));if(c.getString("result")=="error"){try{s.acceptMessage(c.getString("message"),c.getString("source"));fail(c.getString("name"))}catch(_:Exception){}}else assertEquals(c.getString("result"),s.acceptMessage(c.getString("message"),c.getString("source")))}}
 @Test fun bindingExpiryAndConsumption(){val v=vectors();val c=v.getJSONArray("cases").getJSONObject(0);var now=0.0;val s=SliderSession(v.getString("phone")){now};s.acceptMessage(c.getString("message"),c.getString("source"));try{s.consume(v.getString("other_phone"));fail()}catch(_:IllegalArgumentException){};assertEquals("nc_register_h5",s.consume(v.getString("phone")).getString("scene"));try{s.consume(v.getString("phone"));fail()}catch(_:IllegalArgumentException){};val expired=SliderSession(v.getString("phone")){now};expired.acceptMessage(c.getString("message"),c.getString("source"));now=300.0;assertEquals("expired",expired.status);try{expired.consume(v.getString("phone"));fail()}catch(_:IllegalArgumentException){}}
}

class LightweightSliderTest {
 @Test fun bindingAndSources(){val v=JSONObject(javaClass.getResourceAsStream("/slider_lightweight_vectors.json")!!.bufferedReader().readText());val sources=v.getJSONArray("native_sources").put(v.getString("loopback_source"));for(i in 0 until sources.length()){val source=sources.getString(i);val s=SliderSession(v.getString("phone"));val page=s.prepareLightweight(source);val script=page.getString("bootstrap_script");val nonce=org.json.JSONTokener(script.substringAfter("window.__CHERY_SLIDER_NONCE__=").removeSuffix(";}")).nextValue() as String;assertTrue(page.getString("html").contains(nonce));val msg=JSONObject().put("method","sliderCaptcha").put("bridge_nonce",nonce).put("data",v.getJSONObject("proof")).toString();try{s.acceptMessage(msg,SliderSession.PAGE_URL);fail()}catch(_:IllegalArgumentException){};try{s.acceptMessage(msg.replace(nonce,"wrong"),source);fail()}catch(_:IllegalArgumentException){};assertEquals("verified",s.acceptMessage(msg,source));assertFalse(s.consume(v.getString("phone")).has("bridge_nonce"));try{s.consume(v.getString("phone"));fail()}catch(_:IllegalArgumentException){}}
 val bad=v.getJSONArray("invalid_sources");for(i in 0 until bad.length()){try{SliderSession(v.getString("phone")).prepareLightweight(bad.getString(i));fail()}catch(_:IllegalArgumentException){}}}
}
