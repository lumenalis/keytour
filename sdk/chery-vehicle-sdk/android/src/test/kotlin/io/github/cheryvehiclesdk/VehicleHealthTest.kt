package io.github.cheryvehiclesdk
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Test
import org.junit.Assert.*
class VehicleHealthTest {
 fun subset(e:Any?,a:Any?){when(e){is JSONObject->{assertTrue(a is JSONObject);for(k in e.keys()){assertTrue((a as JSONObject).has(k));subset(e.opt(k),a.opt(k))}};is JSONArray->{assertTrue(a is JSONArray);assertEquals(e.length(),(a as JSONArray).length());for(i in 0 until e.length())subset(e.opt(i),a.opt(i))};is Number->{assertTrue(a is Number);assertEquals(e.toDouble(),(a as Number).toDouble(),1e-8)};else->assertEquals(e,a)}}
 @Test fun sharedVectors(){val f=JSONObject(javaClass.getResource("/vehicle_health_vectors.json")!!.readText());val valid=f.getJSONArray("valid");for(i in 0 until valid.length()){val c=valid.getJSONObject(i);val m=c.getJSONObject("mapping");subset(c.getJSONObject("expected"),VehicleHealth.normalize(c.getJSONObject("raw"),c.getString("protocol"),m.keys().asSequence().associateWith{m.getString(it)}))};val invalid=f.getJSONArray("invalid");for(i in 0 until invalid.length()){val c=invalid.getJSONObject(i);val m=c.getJSONObject("mapping");try{VehicleHealth.normalize(c.getJSONObject("raw"),c.getString("protocol"),m.keys().asSequence().associateWith{m.getString(it)});fail("invalid accepted")}catch(e:Exception){}}}
}
