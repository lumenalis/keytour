package io.github.cheryvehiclesdk
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class DTSPSeatTest {
 @Test fun seatOnlyUsesExistingSeatFields() {
  val mapping=mapOf("mSeatHeating" to "dSeatHeatingState","pSeatHeating" to "pSeatHeatingState","mSeatAiry" to "dSeatVentilateState","pSeatAiry" to "pSeatVentilateState","blSeatHeating" to "lSeatHeatingState2","brSeatHeating" to "rSeatHeatingState2","bmSeatHeating" to "mSeatHeatingState2","blSeatAiry" to "lSeatVentilateState2","brSeatAiry" to "rSeatVentilateState2","bmSeatAiry" to "mSeatVentilateState2")
  for((source,target) in mapping)for(level in listOf("0","1","3")){
   val (path,body)=DTSP.translate("seat",JSONObject().put(source,level).put("times",15));assertEquals("/cheryAppControl/vehicleRemoteControl/vehicleCommand/airState",path);assertEquals(level,body.getString(target));assertEquals("15",body.getString("airTime"));assertEquals(2,body.length());assertFalse(body.has("airState"));assertFalse(body.has("airControlType"))
  }
 }
 @Test fun emptyTimeOnlyAndUnknownRejected() {
  for(p in listOf(JSONObject(),JSONObject().put("times",15),JSONObject().put("mSeatHeating","1").put("airControlType","1"),JSONObject().put("unknown","1")))assertThrows(CheryException::class.java){DTSP.translate("seat",p)}
 }
}
