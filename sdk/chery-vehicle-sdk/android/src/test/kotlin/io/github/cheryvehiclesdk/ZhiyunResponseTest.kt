package io.github.cheryvehiclesdk
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class ZhiyunResponseTest {
    private fun same(a: JSONObject,b: JSONObject) {
        assertEquals(a.keys().asSequence().toSet(),b.keys().asSequence().toSet())
        a.keys().forEach {k -> val expected=a.get(k);val actual=b.get(k)
            when(expected){is JSONObject -> same(expected,actual as JSONObject);is Number -> assertEquals(expected.toDouble(),(actual as Number).toDouble(),0.00001);else -> assertEquals(expected,actual)}
        }
    }
    @Test fun vectors() {
        val f=JSONObject(javaClass.getResourceAsStream("/zhiyun_response_vectors.json")!!.bufferedReader().use {it.readText()})
        val states=f.getJSONArray("state_cases")
        for(i in 0 until states.length()) {val r=states.getJSONObject(i);same(r.getJSONObject("expected"),ZhiyunResponses.state(r.getJSONObject("raw")))}
        val receipts=f.getJSONArray("receipt_cases")
        for(i in 0 until receipts.length()) {val r=receipts.getJSONObject(i);same(r.getJSONObject("expected"),ZhiyunReceipt(r.getString("legacy_status"),r.getString("result"),r.getString("message"),r.getJSONObject("raw")).normalized())}
    }
    @Test fun normalizedErrorAndQuery() {
        val e=ZhiyunException("service","0838","无操作权限").normalized();assertEquals("0838",e.getString("code"));assertFalse(e.getBoolean("automatic_retry"))
        var calls=0;val c=ZhiyunClient(ZhiyunSession("own-device","fixture"),HTTPTransport {_,_,_,_,_-> calls++;HTTPResponse(200,"""{"resultCode":"0200","data":{"vin":"LAAAAAAAAAAAAAAAA","airState":"1"}}""")})
        assertEquals("on",c.normalizedVehicleState("LAAAAAAAAAAAAAAAA").getString("air"));assertEquals(1,calls)
    }
}
