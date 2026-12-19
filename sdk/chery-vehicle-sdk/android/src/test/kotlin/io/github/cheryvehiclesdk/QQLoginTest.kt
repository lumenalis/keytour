package io.github.cheryvehiclesdk
import org.json.JSONObject
import java.io.File
import java.net.URL
import org.junit.Test
import org.junit.Assert.*

class QQLoginTest {
    private val f=JSONObject(javaClass.getResourceAsStream("/qq_login_vectors.json")!!.bufferedReader().use{it.readText()})
    private val phone=f.getString("phone");private val code=f.getString("code");private val imageCode=f.getString("image_code")
    private class Fake(private val replies: MutableList<HTTPResponse>): HTTPTransport {
        val paths=mutableListOf<String>();val headers=mutableListOf<Map<String,String>>();val bodies=mutableListOf<JSONObject>()
        override fun request(method:String,url:String,headers:Map<String,String>,body:String?,timeoutMillis:Int):HTTPResponse {
            paths.add(URL(url).path);this.headers.add(headers.toMap());bodies.add(if(body?.startsWith("{")==true) JSONObject(body) else JSONObject())
            if(replies.isEmpty())throw CheryException("transport")
            return replies.removeAt(0)
        }
    }
    private fun client(h: Fake,deviceId: String="synthetic-device"): CheryClient {
        val c=CheryClient(Config.fromJson(File("src/main/assets/protocol_defaults.json").readText()),h)
        c.importSession(Session("00000000000",deviceId,JSONObject().put("accessToken","old-app").put("refreshToken","old-refresh"),JSONObject().put("sdk_token","old-sdk").put("userId","old-user")))
        c.setControlCredential("old-control-credential");return c
    }
    private fun JSONObject.toMap(): Map<String,Any> = keys().asSequence().associateWith { get(it) }
    private fun response(body:String)=HTTPResponse(200,body)
    @Test fun qqControlsSkipCatalogAndRejectInvalidInputs() {
        for(action in listOf("lock","unlock","window_open","window_close","window_vent","air_on","air_off")) {
            val h=Fake(mutableListOf(response("""{"code":"A00079"}""")))
            val c=client(h);val vin="LAAAAAAAAAAAAAAAA"
            val ticket=c.qqControl(vin,action)
            assertTrue(ticket.accepted);assertEquals(action,ticket.action);assertEquals(1,h.paths.size)
            assertTrue(h.paths[0].startsWith("/asc/v1/vc/"));assertEquals(vin,h.bodies[0].getString("vin"))
            if(action=="air_on"){assertEquals("25",h.bodies[0].getString("temperature"));assertEquals("5",h.bodies[0].getString("times"))}
            assertThrows(CheryException::class.java){c.qqControl(vin,"find_car")}
            assertThrows(IllegalArgumentException::class.java){c.qqControl(vin+"\n","lock")}
            assertEquals(1,h.paths.size)
        }
    }
    @Test fun qqChargingScheduleAndExperimentalStartStop() {
        val vin="LAAAAAAAAAAAAAAAA"
        for(enabled in listOf(true,false)) {
            val h=Fake(mutableListOf(response("""{"code":"A00079"}""")));val c=client(h)
            c.setQQChargeSchedule(vin,"23:55","09:00",listOf(1,2,3,4,5,6,7),enabled)
            assertEquals("/asc/v1/vc/chargeAppointControl",h.paths[0]);assertEquals(if(enabled)1 else 0,h.bodies[0].getInt("mainSwitch"))
            val plan=h.bodies[0].getJSONArray("chargeAppointPlans").getJSONObject(0)
            assertEquals(1435,plan.getInt("startTime"));assertEquals(545,plan.getInt("timeConsuming"))
            assertThrows(CheryException::class.java){c.controlQQCharging(vin,true)}
            assertThrows(IllegalArgumentException::class.java){c.setQQChargeSchedule(vin,"24:00","09:00",listOf(1))}
            assertThrows(IllegalArgumentException::class.java){c.setQQChargeSchedule(vin,"23:55","09:00",emptyList())}
            assertEquals(1,h.paths.size)
            val h2=Fake(mutableListOf(response("""{"code":"A00079"}""")));val c2=client(h2)
            c2.controlQQCharging(vin,enabled,true);assertEquals("/asc/v1/vc/chargeStartStopControl",h2.paths[0]);assertEquals(if(enabled)"1" else "0",h2.bodies[0].getString("controlType"))
        }
    }
    @Test fun qqVehicleDiscoveryAndEmptyList() {
        for(rows in listOf("""[{"vinCode":"LAAAAAAAAAAAAAAAA"}]""","[]")) {
            val h=Fake(mutableListOf(response("""{"code":0,"data":$rows}""")));val c=client(h)
            assertEquals(if(rows=="[]")0 else 1,c.qqVehicles().size);assertEquals(1,h.paths.size);assertEquals("/iapp/appUserCar/v2/myCarList",h.paths[0])
            assertEquals("old-app",h.headers[0]["Authorization2"]);assertFalse(h.headers[0].containsKey("Authorization"));assertFalse(h.headers[0].containsKey("x-Rc-Pwd"))
        }
        for(rows in listOf("null","{}","[{}]")){
            val h=Fake(mutableListOf(response("""{"code":0,"data":$rows}""")));assertThrows(CheryException::class.java){client(h).qqVehicles()}
        }
    }
    @Test fun encryptionAndSignatureVectors() {
        val rows=f.getJSONArray("encrypt_cases")
        for(i in 0 until rows.length()){val r=rows.getJSONObject(i);assertEquals(r.getString("encrypted"),QQLoginProtocol.encrypt(r.getString("plain")))}
        val requests=f.getJSONArray("requests")
        for(i in 0 until requests.length()){
            val r=requests.getJSONObject(i)
            val body=when(r.getString("name")){"image"->QQLoginProtocol.imageBody(phone);"sms"->QQLoginProtocol.smsBody(phone,imageCode);else->QQLoginProtocol.loginBody(phone,code)}
            assertEquals(r.getJSONObject("body").toMap(),body.toMap())
            val h=QQLoginProtocol.headers(r.getString("path"),body,f.getString("device_id"),f.getString("timestamp"),f.getString("nonce"))
            assertEquals(r.getString("sign"),h["sign"]);assertEquals("1.0.11",h["app-v"]);assertEquals(r.getString("path"),h["url"])
        }
    }
    @Test fun threeRequestsAndAtomicSessionReplacement() {
        val h=Fake(mutableListOf(response("""{"code":0,"data":{"imageBase64":"fixture-image-base64"}}"""),response("""{"code":0,"data":null}"""),response("""{"code":0,"data":{"token":"qq-fixture-token","tokenExpireTime":4102444800000,"refreshToken":"QQ-refresh-never-store"}}""")))
        val c=client(h);val old=c.exportSession().toJson();val device=c.exportSession().deviceId
        assertEquals("fixture-image-base64",c.qqImageChallenge(phone));assertEquals(old,c.exportSession().toJson())
        c.sendQQSMS(phone,imageCode);assertEquals(old,c.exportSession().toJson())
        c.loginQQSMS(phone,code)
        val value=c.exportSession();assertEquals(phone,value.phone);assertEquals(device,value.deviceId);assertEquals("qq-fixture-token",value.app.getString("accessToken"));assertEquals(4102444800000,value.app.getLong("expireAt"));assertEquals(2,value.app.length());assertEquals(0,value.sdk.length())
        assertFalse(value.toJson().contains(code));assertFalse(value.toJson().contains("QQ-refresh-never-store"));assertFalse(value.app.has("refreshToken"))
        assertEquals(listOf(QQLoginProtocol.IMAGE_PATH,QQLoginProtocol.SMS_PATH,QQLoginProtocol.LOGIN_PATH),h.paths)
        val rows=f.getJSONArray("requests")
        for(i in h.bodies.indices){assertEquals(rows.getJSONObject(i).getJSONObject("body").toMap(),h.bodies[i].toMap());assertTrue(h.headers[i].keys.none{it.equals("Authorization2",true)||it.equals("Authorization",true)||it.equals("x-Rc-Pwd",true)});assertEquals(device,h.headers[i]["device-id"]);assertTrue(Regex("[a-f0-9]{10}").matches(h.headers[i]["nonce"]!!))}
    }
    @Test fun failureAndMalformedTokenPreserveSession() {
        val h=Fake(mutableListOf(response("""{"code":"4001","msg":"图片验证码过期"}""")));val c=client(h);val old=c.exportSession().toJson()
        val e=assertThrows(QQLoginException::class.java){c.sendQQSMS(phone,imageCode)};assertEquals("4001",e.code);assertEquals("图片验证码过期",e.serverMessage);assertEquals(old,c.exportSession().toJson());assertEquals(1,h.paths.size)
        for(token in listOf<Any>("",JSONObject.NULL,42,"bad\r\ntoken")){
            val body=JSONObject().put("code",0).put("data",JSONObject().put("token",token)).toString();val bad=Fake(mutableListOf(response(body)));val cc=client(bad);val before=cc.exportSession().toJson()
            assertThrows(CheryException::class.java){cc.loginQQSMS(phone,code)};assertEquals(before,cc.exportSession().toJson());assertEquals(1,bad.paths.size)
        }
        val lost=Fake(mutableListOf());val cc=client(lost);val before=cc.exportSession().toJson();assertThrows(CheryException::class.java){cc.loginQQSMS(phone,code)};assertEquals(before,cc.exportSession().toJson());assertEquals(1,lost.paths.size)
    }
    @Test fun inputAndDeviceGuardsBeforeNetwork() {
        val h=Fake(mutableListOf());val c=client(h)
        for(p in listOf("",phone+"\n",phone.drop(1))){assertThrows(IllegalArgumentException::class.java){c.qqImageChallenge(p)}}
        for(v in listOf("123",code+"\n","123456789")){assertThrows(IllegalArgumentException::class.java){c.loginQQSMS(phone,v)}}
        for(v in listOf(""," ","x".repeat(33),"bad\r\n")){assertThrows(IllegalArgumentException::class.java){c.sendQQSMS(phone,v)}}
        assertTrue(h.paths.isEmpty())
        for(device in listOf("","bad\r\n")){val cc=client(h,device);assertThrows(IllegalArgumentException::class.java){cc.qqImageChallenge(phone)}};assertTrue(h.paths.isEmpty())
    }
    @Test fun successfulQQLoginClearsControlCredentialBeforeSDKExchange() {
        val vin="LAAAAAAAAAAAAAAAA"
        val h=Fake(mutableListOf(response("""{"code":0,"data":{"token":"qq-fixture-token"}}"""),response("""{"status":200,"data":{"sdk_token":"new-sdk","userId":"new-user"}}"""),response("""{"code":"000000","body":{"vin":"$vin"}}""")))
        val c=client(h);c.loginQQSMS(phone,code);assertEquals(1,c.exportSession().app.length());assertFalse(c.exportSession().app.has("refreshToken"))
        assertEquals(vin,c.readNtspState(vin).getString("vin"));assertEquals(listOf(QQLoginProtocol.LOGIN_PATH,"/web/chery/car-service/v2/car-appsdk/getTspSdkToken","/asd/v1/rt/data"),h.paths);assertFalse(h.headers[2].containsKey("x-Rc-Pwd"))
    }
}
