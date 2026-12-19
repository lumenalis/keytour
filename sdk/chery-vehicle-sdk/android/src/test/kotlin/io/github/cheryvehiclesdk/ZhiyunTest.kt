package io.github.cheryvehiclesdk
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ZhiyunTest {
    private val vin="LAAAAAAAAAAAAAAAA"
    private fun reply(value: JSONObject)=HTTPResponse(200,value.toString())
    @Test fun vectors() {
        val rows=JSONObject(javaClass.getResourceAsStream("/zhiyun_vectors.json")!!.bufferedReader().use { it.readText() }).getJSONArray("cases")
        for(i in 0 until rows.length()) {
            val v=rows.getJSONObject(i);val p=v.getJSONObject("params")
            val (code,data)=ZhiyunCommand(v.getString("action"),p.optInt("minutes",5),p.optInt("temperature",24),p.optInt("air_type",1),if(p.has("sunroof_type")) p.getInt("sunroof_type") else null).wire()
            assertEquals(v.getString("instruction"),code)
            val expected=v.getJSONObject("expected");assertEquals(expected.length(),data.length())
            expected.keys().forEach { key -> assertTrue(data.get(key) is Int); assertEquals(expected.getInt(key),data.getInt(key)) }
        }
    }
    @Test fun receiptAndUncertainty() {
        val cars=JSONObject().put("resultCode","0200").put("data",JSONObject().put("vehicleList",org.json.JSONArray().put(JSONObject().put("vin",vin))))
        val accepted=JSONObject("""{"resultCode":"0200","data":{"result":"1","seq":"fixture-seq"}}""")
        fun state(seq: String,r: String)=JSONObject().put("resultCode","0200").put("data",JSONObject().put("vin",vin).put("seq",seq).put("result",r))
        val replies=mutableListOf(cars,accepted,state("old","0"),state("fixture-seq","5"),state("fixture-seq","0"));val calls=mutableListOf<JSONObject>()
        val h=HTTPTransport { _,_,_,body,_ -> calls.add(JSONObject(body!!));reply(replies.removeAt(0)) }
        val c=ZhiyunClient(ZhiyunSession("own-device","fixture"),h);val t=c.submit(ZhiyunCommand("lock"),vin,"native_passwordless")
        try{c.submit(ZhiyunCommand("lock"),vin,"native_passwordless");fail()}catch(e: ZhiyunException){assertEquals("unresolved",e.kind)}
        for(s in listOf("pending","requires_vehicle_confirmation","succeeded")) assertEquals(s,c.receipt(t).status)
        assertFalse(calls[1].getJSONObject("data").has("safePasswd"));assertNull(c.outstandingTicket())
        val malformed=mutableListOf(cars,JSONObject("""{"resultCode":"0200","data":{"result":"1"}}"""));var n=0
        val c2=ZhiyunClient(ZhiyunSession("own-device","fixture"),HTTPTransport {_,_,_,_,_-> n++;reply(malformed.removeAt(0))})
        try{c2.submit(ZhiyunCommand("lock"),vin,"native_passwordless");fail()}catch(e:ZhiyunException){assertEquals("uncertain",e.kind)}
        try{c2.submit(ZhiyunCommand("lock"),vin,"native_passwordless");fail()}catch(e:ZhiyunException){assertEquals("unresolved",e.kind)}
        assertEquals(2,n)
    }
    @Test fun challengeStopsAndRetainsIdentity() {
        val replies=mutableListOf(JSONObject("""{"resultCode":"0200"}"""),JSONObject("""{"resultCode":"0843","resultMsg":"device challenge"}"""));var n=0
        val c=ZhiyunClient(ZhiyunSession("own-device","old"),HTTPTransport {_,_,_,body,_->n++;assertEquals("",JSONObject(body!!).getString("globalId"));reply(replies.removeAt(0))})
        try{c.login("00000000000","123456");fail()}catch(e:ZhiyunException){assertEquals("0843",e.code)}
        assertEquals(2,n);assertEquals("",c.exportSession().globalId);assertEquals("own-device",c.exportSession().deviceId)
    }
}
