package io.github.cheryvehiclesdk
import java.io.File
import java.net.URL
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ExplicitNtspReadTest {
    private val vin="LAAAAAAAAAAAAAAAA"
    private class ReadHTTP(private val result: String): HTTPTransport {
        val calls=mutableListOf<String>(); val bodies=mutableListOf<JSONObject>();val requestHeaders=mutableListOf<Map<String,String>>()
        override fun request(method: String,url: String,headers: Map<String,String>,body: String?,timeoutMillis: Int): HTTPResponse {
            calls.add(URL(url).path);bodies.add(JSONObject(body ?: "{}"));requestHeaders.add(headers)
            return HTTPResponse(200,result)
        }
    }
    private fun client(h: HTTPTransport): CheryClient {
        val c=CheryClient(Config.fromJson(File("src/main/assets/protocol_defaults.json").readText()),h)
        c.importSession(Session("00000000000",app=JSONObject().put("accessToken","fixture-app"),sdk=JSONObject().put("sdk_token","fixture-sdk").put("userId","fixture-user")))
        return c
    }
    @Test fun directQueryAndStateAreSingleAuthenticatedRequests() {
        val h=ReadHTTP("""{"code":"000000","body":{"vin":"$vin","electricitySurplus":"80"}}""");val c=client(h)
        val params=JSONObject().put("vin",vin).put("fixture",1);val before=params.toString()
        val value=c.queryNtspVehicle(vin,"/asd/v1/rt/data",params) as JSONObject
        assertEquals("80",value.getString("electricitySurplus"));assertEquals(before,params.toString())
        assertEquals(listOf("/asd/v1/rt/data"),h.calls);assertEquals(vin,h.bodies[0].getString("vin"));assertEquals("fixture-sdk",h.requestHeaders[0]["Authorization"])
        val h2=ReadHTTP("""{"code":"000000","body":"{\"vin\":\"$vin\",\"odometer\":\"10\"}"}""")
        assertEquals("10",client(h2).readNtspState(vin).getString("odometer"));assertEquals(listOf("/asd/v1/rt/data"),h2.calls)
    }
    @Test fun explicitReadGuardsBeforeNetwork() {
        val h=ReadHTTP("{}");val c=client(h)
        for(bad in listOf("",vin.lowercase(),"IAAAAAAAAAAAAAAAA","OAAAAAAAAAAAAAAAA","QAAAAAAAAAAAAAAAA",vin.dropLast(1),vin+"A",vin+"\n")) {
            assertThrows(IllegalArgumentException::class.java){c.queryNtspVehicle(bad,"/asd/v1/rt/data")}
            assertThrows(IllegalArgumentException::class.java){c.readNtspState(bad)}
        }
        for(p in listOf("/asc/v1/vc/lockControl","/asd/v1/rt/data?write=1","https://invalid.example/asd/v1/rt/data"))assertThrows(IllegalArgumentException::class.java){c.queryNtspVehicle(vin,p)}
        for(v in listOf<Any>("different",JSONObject.NULL,0))assertThrows(IllegalArgumentException::class.java){c.queryNtspVehicle(vin,"/asd/v1/rt/data",JSONObject().put("vin",v))}
        assertTrue(h.calls.isEmpty())
    }
    @Test fun stateMismatchAndServerErrorsPropagateWithoutRetry() {
        for(body in listOf("{\"vin\":\"wrong\"}","[]","null")) {
            val h=ReadHTTP("{\"code\":\"000000\",\"body\":$body}")
            val e=assertThrows(CheryException::class.java){client(h).readNtspState(vin)};assertEquals("protocol",e.kind);assertEquals(1,h.calls.size)
        }
        val h=ReadHTTP("""{"code":"DENIED","message":"fixture denial"}""")
        val e=assertThrows(CheryException::class.java){client(h).readNtspState(vin)};assertEquals("business",e.kind);assertEquals("DENIED",e.code);assertEquals(1,h.calls.size)
    }
    @Test fun originalStateStillUsesListAndPlatformGuard() {
        val h=ReadHTTP("""{"status":200,"data":[{"vin":"$vin","platform":2}]}""")
        val e=assertThrows(CheryException::class.java){client(h).state(vin)};assertEquals("unsupported",e.kind)
        assertEquals(listOf("/web/chery/car-service/v2/car-manage/list"),h.calls)
    }
}
