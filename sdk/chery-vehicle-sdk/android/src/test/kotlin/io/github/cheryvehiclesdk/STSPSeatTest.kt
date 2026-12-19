package io.github.cheryvehiclesdk
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class STSPSeatTest {
 @Test fun heatAndVentUseIndependentCommands() {
  val heat=linkedMapOf("mSeatHeating" to "LEFTHEAT","pSeatHeating" to "RIGHTHEAT","blSeatHeating" to "BACKLEFTHEAT","bmSeatHeating" to "BACKMIDDLEHEAT","brSeatHeating" to "BACKRIGHTHEAT")
  for((field,code) in heat)for(level in listOf("0","1","3")){
   val c=STSP.control("seat",JSONObject().put(field,level)).getJSONObject("command");assertEquals("SEAT_HEATING",c.getString("code"));assertEquals(1,c.getInt("value"));val ext=c.getJSONArray("extCmd");assertEquals(1,ext.length());assertEquals(code,ext.getJSONObject(0).getString("code"));assertEquals(if(level=="0")8 else level.toInt(),ext.getJSONObject(0).getInt("value"))
  }
  val off=JSONObject();heat.keys.forEach{off.put(it,"0")};val all=STSP.control("seat",off).getJSONObject("command");assertEquals("SEAT_HEATING",all.getString("code"));assertEquals(2,all.getInt("value"));assertFalse(all.has("extCmd"))
  val vent=STSP.control("seat",JSONObject().put("mSeatAiry","0").put("pSeatAiry","0")).getJSONObject("command");assertEquals("SEAT_VEN",vent.getString("code"));assertEquals(1,vent.getInt("value"));assertEquals("LEFTBLOW",vent.getJSONArray("extCmd").getJSONObject(0).getString("code"));assertEquals("RIGHTBLOW",vent.getJSONArray("extCmd").getJSONObject(1).getString("code"));assertEquals(8,vent.getJSONArray("extCmd").getJSONObject(1).getInt("value"))
 }
 @Test fun unsupportedSeatIntentRejected() {
  for(p in listOf(JSONObject(),JSONObject().put("mSeatHeating","1").put("times",15),JSONObject().put("mSeatHeating","1").put("pSeatAiry","1"),JSONObject().put("blSeatAiry","1"),JSONObject().put("thrLeftSeatHeating","1")))assertThrows(CheryException::class.java){STSP.control("seat",p)}
  for(p in listOf(JSONObject().put("mSeatHeating","4"),JSONObject().put("mSeatHeating","-1")))assertThrows(IllegalArgumentException::class.java){STSP.control("seat",p)}
 }
 @Test fun genericSeatGradesValidatedWithoutChangingWire() {
  for(p in listOf(JSONObject(),JSONObject().put("times",15),JSONObject().put("mSeatHeating","4"),JSONObject().put("thrLeftSeatHeating","5"),JSONObject().put("pSeatAiry","-1"),JSONObject().put("mSeatHeating","1").put("times",0)))assertThrows(IllegalArgumentException::class.java){ControlCatalog.validated("seat",p)}
  val p=ControlCatalog.validated("seat",JSONObject().put("thrLeftSeatHeating","4").put("mSeatHeating","3").put("times",15));assertEquals("4",p.getString("thrLeftSeatHeating"));assertEquals(15,p.getInt("times"))
 }
}
