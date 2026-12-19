package io.github.cheryvehiclesdk
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
class VehicleCapabilityTest {
    private fun same(a: JSONObject,b: JSONObject) {
        assertEquals(a.keys().asSequence().toSet(),b.keys().asSequence().toSet())
        a.keys().forEach {k->val expected=a.get(k);val actual=b.get(k);when(expected){is JSONObject->same(expected,actual as JSONObject);is Number->assertEquals(expected.toDouble(),(actual as Number).toDouble(),0.00001);else->assertEquals(expected,actual)}}
    }
    @Test fun sharedVectors() {
        assertNull(VehicleCapabilities.code(1e30))
        assertEquals("1000000000000000000000000000000",VehicleCapabilities.code("1000000000000000000000000000000"))
        val f=JSONObject(javaClass.getResourceAsStream("/vehicle_capability_vectors.json")!!.bufferedReader().use{it.readText()})
        val paths=f.getJSONArray("path_cases")
        for(i in 0 until paths.length()){val r=paths.getJSONObject(i);val a=r.getJSONArray("path");val p=(0 until a.length()).map{a.getString(it)};val expected=r.opt("expected").takeUnless{it==JSONObject.NULL};assertEquals(expected,VehicleCapabilities.zhiyunPermission(r.optJSONObject("body"),p))}
        val lists=f.getJSONArray("listed_cases")
        for(i in 0 until lists.length()){val r=lists.getJSONObject(i);val expected=r.opt("expected").takeUnless{it==JSONObject.NULL};assertEquals(expected,VehicleCapabilities.cheryPermissionListed(r.optJSONArray("body"),r.getString("id")))}
        val profiles=f.getJSONArray("profile_cases")
        for(i in 0 until profiles.length()){val r=profiles.getJSONObject(i);val raw=r.getJSONObject("vehicle");val before=raw.toString();same(r.getJSONObject("expected"),VehicleCapabilities.profile(raw,r.getString("protocol"),r.opt("permissions")));assertEquals(before,raw.toString())}
    }
    private val vin="LAAAAAAAAAAAAAAAA"
    @Test fun permissionsWire972AndMetadata() {
        for(flag in listOf<Any?>("0",1,null,true,"other")) {
            val car=JSONObject().put("vin",vin);if(flag!=null)car.put("isBluetoothAuth",flag)
            val replies=mutableListOf(JSONObject().put("resultCode","0200").put("data",JSONObject().put("vehicleList",JSONArray().put(car))),JSONObject("""{"resultCode":"0200","data":{"authoriy":{}}}"""))
            val calls=mutableListOf<JSONObject>();val c=ZhiyunClient(ZhiyunSession("own-device","fixture"),HTTPTransport{_,_,_,body,_->calls.add(JSONObject(body!!));HTTPResponse(200,replies.removeAt(0).toString())})
            assertTrue(c.permissions(vin).has("authoriy"));assertEquals(listOf("900","972"),calls.map{it.getString("serviceType")})
            val d=calls[1].getJSONObject("data");assertEquals(vin,d.getString("vin"))
            if(flag=="0"||flag==1)assertEquals(flag.toString(),d.getString("isBluetoothAuth")) else assertFalse(d.has("isBluetoothAuth"))
        }
    }
    @Test fun permissionsPreflightAndNoRetry() {
        var calls=0;val h=HTTPTransport{_,_,_,_,_->calls++;throw IllegalStateException("no network")};val c=ZhiyunClient(ZhiyunSession("own-device","fixture"),h)
        try{c.permissions("");fail()}catch(e:ZhiyunException){assertEquals("invalid_input",e.kind)};assertEquals(0,calls)
        val replies=mutableListOf("""{"resultCode":"0200","data":{"vehicleList":[{"vin":"LAAAAAAAAAAAAAAAA"}]}}""","""{"resultCode":"0838","resultMsg":"denied"}""");val submitted=mutableListOf<String>()
        val c2=ZhiyunClient(ZhiyunSession("own-device","fixture"),HTTPTransport{_,_,_,body,_->submitted.add(JSONObject(body!!).getString("serviceType"));HTTPResponse(200,replies.removeAt(0))})
        try{c2.permissions(vin);fail()}catch(e:ZhiyunException){assertEquals("0838",e.code)};assertEquals(listOf("900","972"),submitted)
        for(cars in listOf(JSONArray().put(JSONObject().put("vin","wrong")),JSONArray().put(JSONObject().put("vin",vin)).put(JSONObject().put("vin",vin)))) {
            var n=0;val selected=ZhiyunClient(ZhiyunSession("own-device","fixture"),HTTPTransport{_,_,_,_,_->n++;HTTPResponse(200,JSONObject().put("resultCode","0200").put("data",JSONObject().put("vehicleList",cars)).toString())})
            try{selected.permissions(vin);fail()}catch(e:ZhiyunException){assertEquals("invalid_input",e.kind)};assertEquals(1,n)
        }
        val invalidReplies=mutableListOf("""{"resultCode":"0200","data":{"vehicleList":[{"vin":"LAAAAAAAAAAAAAAAA"}]}}""","""{"resultCode":"0200","data":[]}""")
        val invalid=ZhiyunClient(ZhiyunSession("own-device","fixture"),HTTPTransport{_,_,_,_,_->HTTPResponse(200,invalidReplies.removeAt(0))})
        try{invalid.permissions(vin);fail()}catch(e:ZhiyunException){assertEquals("protocol",e.kind)};assertTrue(invalidReplies.isEmpty())
        try{VehicleCapabilities.zhiyunPermission(JSONObject(),emptyList());fail()}catch(e:ZhiyunException){assertEquals("invalid_input",e.kind)}
    }
}
