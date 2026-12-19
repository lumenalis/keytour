package io.github.cheryvehiclesdk
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Test
import org.junit.Assert.*
class STSPFeatureTest {
 fun norm(v:Any?):Any?=when(v){is JSONObject->v.keys().asSequence().associateWith{norm(v.opt(it))};is JSONArray->(0 until v.length()).map{norm(v.opt(it))};is Number->v.toDouble();else->v}
 @Test fun sharedVectors(){val f=JSONObject(javaClass.getResource("/stsp_feature_vectors.json")!!.readText());val valid=f.getJSONArray("valid");for(i in 0 until valid.length()){val c=valid.getJSONObject(i);assertEquals(c.getString("feature"),norm(c.getJSONObject("command")),norm(STSPFeatures.command(c.getString("feature"),c.getJSONObject("params"))))};val invalid=f.getJSONArray("invalid");for(i in 0 until invalid.length()){val c=invalid.getJSONObject(i);try{STSPFeatures.command(c.getString("feature"),c.getJSONObject("params"));fail("accepted "+c)}catch(e:Exception){}}}
}
