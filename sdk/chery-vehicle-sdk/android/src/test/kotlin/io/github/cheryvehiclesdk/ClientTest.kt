package io.github.cheryvehiclesdk
import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
import org.json.JSONArray
import java.io.File

class ClientTest {
    @Test fun tripReadRoutes() {
        val vehicle=HTTPResponse(200,"""{"status":200,"data":[{"vin":"$vin","platform":1}]}""")
        for (leaf in listOf("switchData","lastTime","lastTimeDetailed")) {
            val f=Fake(mutableListOf(vehicle,HTTPResponse(200,"""{"resultCode":"200","data":{"points":[]}}""")))
            val c=client(f);val s=session();s.sdk.put("dtspUserId","dtsp-user");c.importSession(s)
            val result=when(leaf){"switchData"->c.tripRecordState(vin);"lastTime"->c.lastTrip(vin);else->c.lastTripDetail(vin)} as JSONObject
            assertEquals(0,result.getJSONArray("points").length())
            assertEquals("/cheryAppData/vehicleTripRecord/"+leaf,f.paths[1])
            val body=JSONObject(JSONObject(f.bodies[1]!!).getString("data"))
            assertEquals(vin,body.getString("vin"));assertEquals(if(leaf=="switchData") 2 else 1,body.length())
            if(leaf=="switchData") assertEquals("dtsp-user",body.getString("userId"))
        }
    }
    private val vin="LAAAAAAAAAAAAAAAA"
    private val cars=HTTPResponse(200,"""{"status":200,"data":[{"vin":"$vin","platform":0}]}""")
    private class Fake(val replies: MutableList<HTTPResponse>): HTTPTransport {
        val paths=mutableListOf<String>(); val bodies=mutableListOf<String?>(); val requestHeaders=mutableListOf<Map<String,String>>()
        override fun request(method: String,url: String,headers: Map<String,String>,body: String?,timeoutMillis: Int): HTTPResponse { requestHeaders.add(headers.toMap()); paths.add(URLPath(url)); bodies.add(body); if(replies.isEmpty()) throw CheryException("transport"); return replies.removeAt(0) }
        private fun URLPath(url: String)=java.net.URL(url).path
    }
    private fun session(): Session = Session("00000000000",app=JSONObject().put("accessToken","test-app"),sdk=JSONObject().put("sdk_token","test-sdk").put("userId","test-user"))
    private fun client(f: Fake): CheryClient { val c=CheryClient(Config.fromJson(File("src/main/assets/protocol_defaults.json").readText()),f); c.importSession(session()); return c }
    @Test fun journalBeforeControlAndStorageFailureStopsSend() {
        val f=Fake(mutableListOf(cars,HTTPResponse(200,"""{"code":"A00079"}""")))
        var saved: CommandTicket?=null
        val c=CheryClient(Config.fromJson(File("src/main/assets/protocol_defaults.json").readText()),f,beforeSubmit={
            assertEquals(1,f.paths.size)
            assertFalse(it.accepted)
            saved=it
        })
        c.importSession(session())
        val ticket=c.lock(vin)
        assertEquals(ticket.seq,saved!!.seq)
        assertEquals(ticket.vin,saved!!.vin)
        val blocked=Fake(mutableListOf(cars))
        val c2=CheryClient(Config.fromJson(File("src/main/assets/protocol_defaults.json").readText()),blocked,beforeSubmit={ throw IllegalStateException("storage unavailable") })
        c2.importSession(session())
        assertThrows(IllegalStateException::class.java) { c2.lock(vin) }
        assertEquals(1,blocked.paths.size)
    }
    @Test fun journalSurvivesLostResponseWithOriginalSequence() {
        val f=Fake(mutableListOf(cars))
        var saved: CommandTicket?=null
        val c=CheryClient(Config.fromJson(File("src/main/assets/protocol_defaults.json").readText()),f,beforeSubmit={ saved=it })
        c.importSession(session())
        val error=assertThrows(CheryException::class.java) { c.lock(vin) }
        assertEquals("uncertain",error.kind)
        assertEquals(saved!!.seq,error.ticket!!.seq)
        assertEquals(saved!!.vin,error.ticket!!.vin)
        assertEquals(2,f.paths.size)
    }
    @Test fun cryptoVectors() {
        val v=JSONObject(File("src/test/resources/vectors.json").readText()); val key=v.getString("key").toByteArray(); val iv=v.getString("iv").toByteArray()
        assertEquals(v.getString("app"),ProtocolCrypto.appEncrypt(v.getString("text"),key,iv))
        assertEquals(v.getString("password"),ProtocolCrypto.password("测试-password",v.getString("key"),v.getString("iv")))
        assertEquals(v.getString("canonical"),ProtocolCrypto.canonical(v.getJSONObject("body")))
        assertEquals(v.getString("sign"),ProtocolCrypto.sign(v.getJSONObject("body"),"synthetic-secret","nonce","123"))
    }
    @Test fun nestedArraysRejected() { assertThrows(IllegalArgumentException::class.java) { ProtocolCrypto.canonical(JSONObject().put("x",JSONArray().put(JSONArray()))) } }
    @Test fun stateVINMismatch() { val f=Fake(mutableListOf(cars,HTTPResponse(200,"""{"code":"000000","body":{"vin":"other"}}"""))); val e=assertThrows(CheryException::class.java) { client(f).state() }; assertEquals("protocol",e.kind) }
    @Test fun noReplayAfterNetworkFailure() { val f=Fake(mutableListOf(cars)); val e=assertThrows(CheryException::class.java) { client(f).lock() }; assertEquals("uncertain",e.kind); assertFalse(e.ticket!!.accepted); assertEquals(2,f.paths.size) }
    @Test fun submissionSchema() { val f=Fake(mutableListOf(cars,HTTPResponse(200,"""{"code":"A00079"}"""))); val t=client(f).startEngine(); val b=JSONObject(f.bodies[1]!!); assertTrue(t.accepted); assertEquals(15,b.getInt("times")); assertEquals("1",b.getString("controlType")); assertEquals(t.seq,b.getString("seq")) }
    @Test fun optInBeforeNetwork() { val f=Fake(mutableListOf()); val c=client(f); assertThrows(IllegalArgumentException::class.java) { c.unlock() }; assertThrows(IllegalArgumentException::class.java) { c.startEngine(0) }; assertEquals(0,f.paths.size) }
    @Test fun strictDurationAndReservedFields() { assertThrows(IllegalArgumentException::class.java) { CheryClient.validateControl("engine",JSONObject().put("controlType","1").put("times","15")) }; assertThrows(IllegalArgumentException::class.java) { CheryClient.validateControl("air",JSONObject().put("vin","other")) } }
    @Test fun readRefreshOnce() { val f=Fake(mutableListOf(HTTPResponse(401,""),HTTPResponse(200,"""{"status":200,"data":{"accessToken":"renewed"}}"""),cars)); val c=client(f); val s=session(); s.app.put("refreshToken","refresh-test"); c.importSession(s); assertEquals(1,c.vehicles().size); assertEquals(3,f.paths.size) }
    @Test fun definitiveRejection() { val f=Fake(mutableListOf(cars,HTTPResponse(200,"""{"code":"DENIED"}"""))); val e=assertThrows(CheryException::class.java) { client(f).lock() }; assertEquals("business",e.kind); assertEquals(2,f.paths.size) }
    @Test fun receiptMatchingAndOutcomes() {
        val t=CommandTicket(vin,"test-seq","lock")
        for(r in listOf("1","2","3","4","5","6")) { val b=JSONObject("""{"content":{"vin":"$vin","data":{"seq":"test-seq","result":"$r"}}}"""); assertEquals(if(r in listOf("2","5")) "success" else "failed",CommandResult.parse(b,t).status); assertEquals("pending",CommandResult.parse(b,t.copy(seq="other")).status) }
        val b=JSONObject("""{"content":{"vin":"$vin","data":{"seq":"test-seq","result":2,"hasAsy":1}}}"""); assertEquals("intermediate",CommandResult.parse(b,t).status)
    }
    @Test fun configSnapshot() { val f=Fake(mutableListOf(cars)); val config=Config.fromJson(File("src/main/assets/protocol_defaults.json").readText()); val c=CheryClient(config,f); c.importSession(session()); config.values.put("bff_base","http://invalid.example"); c.vehicles(); assertEquals(1,f.paths.size) }
    @Test fun sessionCopyAndRedaction() { val f=Fake(mutableListOf()); val c=client(f); val s=c.exportSession(); s.app.put("accessToken","modified"); assertEquals("test-app",c.exportSession().app.getString("accessToken")); assertEquals("Session(<redacted>)",s.toString()); s.app.put("password","never-store"); assertFalse(Session.fromJson(s.toJson()).app.has("password")) }
    private fun decodeSMS(text: String): JSONObject {
        val cfg=Config.fromJson(File("src/main/assets/protocol_defaults.json").readText())
        val blob=java.util.Base64.getDecoder().decode(text.replace('-','+'))
        val cipher=javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE,javax.crypto.spec.SecretKeySpec(java.util.Base64.getDecoder().decode(cfg.get("app_body_key_base64")),"AES"),javax.crypto.spec.IvParameterSpec(blob.copyOfRange(0,16)))
        return JSONObject(String(cipher.doFinal(blob.copyOfRange(16,blob.size)),Charsets.UTF_8))
    }
    @Test fun smsWireAndSession() {
        val f=Fake(mutableListOf(HTTPResponse(200,"""{"status":200,"data":null}"""),HTTPResponse(200,"""{"status":200,"data":{"accessToken":"sms-new"}}""")))
        val c=client(f);val device=c.exportSession().deviceId
        c.sendSmsCode("00000000000",JSONObject().put("proof","synthetic"));assertEquals("test-sdk",c.exportSession().sdk.getString("sdk_token"))
        c.loginSms("00000000000","001234")
        val send=decodeSMS(f.bodies[0]!!);val login=decodeSMS(f.bodies[1]!!)
        assertEquals("/api/v1/common/mobile/sms",f.paths[0]);assertEquals("register_verification_code",send.getString("template"));assertEquals("synthetic",send.getJSONObject("slideVerifyParam").getString("proof"))
        assertEquals("/api/v1/uaa/mobile/mobile-code-login",f.paths[1]);assertEquals("001234",login.getString("verificationCode"));assertEquals("Google",login.getString("deviceModel"));assertEquals(device,login.getString("deviceId"));assertEquals(6,login.length())
        assertEquals("sms-new",c.exportSession().app.getString("accessToken"));assertEquals(0,c.exportSession().sdk.length());assertFalse(c.exportSession().toJson().contains("001234"))
    }
    @Test fun smsFailureNoReplay() {
        val f=Fake(mutableListOf());val c=client(f)
        assertThrows(CheryException::class.java) { c.sendSmsCode("00000000000") };assertEquals(1,f.paths.size);assertEquals("test-app",c.exportSession().app.getString("accessToken"))
        assertThrows(IllegalArgumentException::class.java) { c.loginSms("00000000000","123") };assertEquals(1,f.paths.size)
    }
    @Test fun expandedControlGoldenRequests() {
        val fixture=JSONObject(File("src/test/resources/control_vectors.json").readText());val rows=fixture.getJSONArray("cases")
        val edges=fixture.getJSONArray("canonical_cases");for(i in 0 until edges.length()) {val edge=edges.getJSONObject(i);assertEquals(edge.getString("expected"),ProtocolCrypto.canonical(edge.getJSONObject("body")))}
        for(i in 0 until rows.length()) {
            val row=rows.getJSONObject(i);val f=Fake(mutableListOf(cars,HTTPResponse(200,"""{"code":"A00079"}""")));val c=client(f);c.setControlCredential("opaque-test")
            val t=c.submitUnverified(row.getString("action"),row.getJSONObject("params"),allowUnverified=true)
            assertTrue(t.accepted);assertEquals(row.getString("path"),f.paths[1]);val body=JSONObject(f.bodies[1]!!)
            assertEquals(t.seq,body.remove("seq"));assertEquals(vin,body.remove("vin"));assertEquals(1,body.remove("clientType"))
            assertEquals(ProtocolCrypto.canonical(row.getJSONObject("expected")),ProtocolCrypto.canonical(body))
            assertEquals("opaque-test",f.requestHeaders[1]["x-Rc-Pwd"]);assertFalse(f.requestHeaders[0].containsKey("x-Rc-Pwd"))
        }
    }
    @Test fun expandedControlGuards() {
        val f=Fake(mutableListOf());val c=client(f)
        for((action,p) in listOf("heating_control" to """{"mainSwitch":1,"airType":0}""","warm_power" to """{"value":"0"}""","warm_power" to """{"value":"2","code":"other"}""","eagle_eye_find_car" to """{"eagleEyeCtrlType":2}""","ota_upgrade_plan" to """{"otaTaskId":"synthetic","planList":["date"]}""")) {
            assertThrows(IllegalArgumentException::class.java) { c.submitUnverified(action,JSONObject(p),allowUnverified=true) }
        }
        assertThrows(IllegalArgumentException::class.java) { c.controls.warmPower(JSONObject().put("value","2")) }
        assertThrows(IllegalArgumentException::class.java) { c.setControlCredential("bad\r\nvalue") }
        assertEquals(53,ControlCatalog.all().length());assertEquals(0,f.paths.size)
    }
    @Test fun dtspJournalPrecedesRequestAndFailedStoragePreventsSend() {
        val dtspCars=HTTPResponse(200,"""{"status":200,"data":[{"vin":"$vin","platform":1}]}""")
        val f=Fake(mutableListOf(dtspCars,HTTPResponse(200,"""{"resultCode":"200","data":{"seq":"server-seq"}}""")))
        var saved: CommandTicket?=null
        val c=CheryClient(Config.fromJson(File("src/main/assets/protocol_defaults.json").readText()),f,beforeSubmit={
            assertEquals(1,f.paths.size);assertEquals("",it.seq);assertEquals(1,it.platform);saved=it
        })
        val ss=session();ss.sdk.put("dtspUserId","dtsp-test");c.importSession(ss)
        assertEquals("server-seq",c.lock(vin).seq);assertNotNull(saved)
        val blocked=Fake(mutableListOf(dtspCars))
        val c2=CheryClient(Config.fromJson(File("src/main/assets/protocol_defaults.json").readText()),blocked,beforeSubmit={error("storage failure")})
        c2.importSession(ss)
        assertThrows(IllegalStateException::class.java) {c2.lock(vin)};assertEquals(1,blocked.paths.size)
    }
    @Test fun dtspNoDataOnlyReceiptContinuesToFinalAndPreservesFailureDetails() {
        val noData=HTTPResponse(200,"""{"resultCode":"1008","message":"无数据"}""")
        val success=HTTPResponse(200,"""{"resultCode":"200","data":{"vin":"$vin","seq":"server-seq","result":0}}""")
        val f=Fake(mutableListOf(noData,success));val c=client(f);val ss=session();ss.sdk.put("dtspUserId","dtsp-test");c.importSession(ss)
        assertEquals("success",c.waitForCommand(CommandTicket(vin,"server-seq","lock",true,1),1000,1).status)
        assertEquals(2,f.paths.size)
        val failed=DTSP.receipt(JSONObject().put("vin",vin).put("seq","server-seq").put("result",1).put("codeMsg","车门未上锁").put("codeList",JSONArray().put(JSONObject().put("code","11"))),CommandTicket(vin,"server-seq","lock",true,1))
        assertEquals("车门未上锁",failed.message);assertEquals("11",failed.reasons.getJSONObject(0).getString("code"))
        val stateFake=Fake(mutableListOf(HTTPResponse(200,"""{"status":200,"data":[{"vin":"$vin","platform":1}]}"""),noData))
        val stateClient=client(stateFake);stateClient.importSession(ss)
        assertEquals("1008",assertThrows(CheryException::class.java) {stateClient.state(vin)}.code)
    }
    @Test fun refreshExpiryRequiresExactEndpointStatusAndExpiredMessage() {
        for(status in listOf(200,400)) {
            val f=Fake(mutableListOf(HTTPResponse(status,"""{"status":400,"message":"访问令牌查询失败"}""")))
            val c=client(f);val ss=session();ss.app.put("refreshToken","synthetic-refresh");c.importSession(ss)
            assertEquals("authentication",assertThrows(CheryException::class.java) {c.refreshAppToken()}.kind)
        }
        for(reply in listOf(HTTPResponse(500,"""{"status":400,"message":"访问令牌查询失败"}"""),HTTPResponse(200,"""{"status":400,"message":"参数错误"}"""))) {
            val f=Fake(mutableListOf(reply));val c=client(f);val ss=session();ss.app.put("refreshToken","synthetic-refresh");c.importSession(ss)
            assertNotEquals("authentication",assertThrows(CheryException::class.java) {c.refreshAppToken()}.kind)
        }
        val f=Fake(mutableListOf(HTTPResponse(200,"""{"status":400,"message":"访问令牌查询失败"}""")))
        assertEquals("business",assertThrows(CheryException::class.java) {client(f).vehicles()}.kind)
    }
    @Test fun dtspRoutingAndReceipts() {
        val dtspCars=HTTPResponse(200,"""{"status":200,"data":[{"vin":"$vin","platform":1,"vehicleTypeId":"type","autMethod":"1,2"}]}""")
        val cases=listOf(Triple("lock",JSONObject().put("lockType","0"),JSONObject().put("doorState","0")),Triple("engine",JSONObject().put("controlType","1").put("times",15),JSONObject().put("engineState","1").put("engineTime",15)),Triple("window",JSONObject().put("controlType","1"),JSONObject().put("windowState","3")),Triple("tailgate",JSONObject().put("controlType","0"),JSONObject().put("liftgateOperateState","0")),Triple("find_car",JSONObject().put("controlType",3),JSONObject()),Triple("air",JSONObject().put("airControlType","1").put("times","15").put("temperature","24"),JSONObject().put("airState",1).put("airTime","15").put("airTemperature","24")))
        for(row in cases) {
            val f=Fake(mutableListOf(dtspCars,HTTPResponse(200,"""{"resultCode":"200","data":{"seq":"server-seq"}}""")))
            val c=client(f);val ss=session();ss.sdk.put("dtspUserId","dtsp-test");c.importSession(ss);c.setControlCredential("opaque")
            val t=if(row.first=="lock") c.lock() else c.submitUnverified(row.first,row.second,allowUnverified=true)
            assertEquals(1,t.platform);assertEquals("server-seq",t.seq)
            val env=JSONObject(f.bodies[1]!!);val b=JSONObject(env.getString("data"));assertEquals("dtsp-test",b.remove("userId"));assertEquals(vin,b.remove("vin"));assertEquals(row.third.keys().asSequence().toSet(),b.keys().asSequence().toSet());row.third.keys().forEach {assertEquals(row.third.get(it),b.get(it))};assertFalse(b.has("seq"));assertFalse(b.has("clientType"))
            val signing=env.keys().asSequence().filter {it!="sign"}.sorted().joinToString("") { "$it=${env.getString(it)}&" }+"secretKey="+DTSP.secret
            val expected=java.util.Base64.getEncoder().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(signing.toByteArray())).uppercase(java.util.Locale.ROOT)
            assertEquals(expected,env.getString("sign"));assertEquals("test-sdk",f.requestHeaders[1]["access_token"]);assertFalse(f.requestHeaders[1].containsKey("Authorization"));assertFalse(f.requestHeaders[1].containsKey("x-Rc-Pwd"))
        }
        val t=CommandTicket(vin,"server-seq","lock",true,1)
        for((fields,status) in listOf("\"result\":0,\"num\":0" to "intermediate","\"result\":0,\"asyncLater\":1" to "intermediate","\"result\":0,\"num\":1" to "success","\"result\":1,\"codeList\":[{\"code\":\"10\"}]" to "failed")) {
            val reply=HTTPResponse(200,"""{"resultCode":"200","data":{"vin":"$vin","seq":"server-seq",$fields}}""")
            val f=Fake(mutableListOf(reply));val c=client(f);val ss=session();ss.sdk.put("dtspUserId","dtsp-test");c.importSession(ss);assertEquals(status,c.commandResult(t).status)
            assertEquals("/cheryAppControl/remoteResult/find",f.paths.single());assertEquals(setOf("vin","seq"),JSONObject(JSONObject(f.bodies.single()!!).getString("data")).keys().asSequence().toSet())
        }
        assertEquals("pending",DTSP.receipt(JSONObject().put("vin","other").put("seq",t.seq).put("result",0),t).status)
        val f=Fake(mutableListOf(dtspCars));val c=client(f);assertThrows(CheryException::class.java) { c.submitUnverified("warm_power",JSONObject().put("value","1"),allowUnverified=true) };assertEquals(1,f.paths.size)
        assertThrows(IllegalArgumentException::class.java) { c.commandResult(t.copy(seq="")) };assertEquals(1,f.paths.size)
        val bad=Fake(mutableListOf(dtspCars));val cc=client(bad);val ss=session();ss.sdk.put("dtspUserId","dtsp-test");cc.importSession(ss);val e=assertThrows(CheryException::class.java) {cc.lock()};assertEquals("uncertain",e.kind);assertEquals("",e.ticket!!.seq);assertEquals(1,e.ticket!!.platform);assertEquals(2,bad.paths.size)
    }
    @Test fun dtspStatePermissionsAndIsolation() {
        val cars1=HTTPResponse(200,"""{"status":200,"data":[{"vin":"$vin","platform":1,"vehicleTypeId":"type","autMethod":"1,2"}]}""")
        fun ready(f: Fake): CheryClient {val c=client(f);val ss=session();ss.sdk.put("dtspUserId","dtsp-test");c.importSession(ss);return c}
        val f=Fake(mutableListOf(cars1,HTTPResponse(200,"""{"resultCode":"200","data":{"vin":"$vin","doorLock":0}}""")));assertEquals(0,ready(f).state().getInt("doorLock"));assertEquals("/cheryAppData/vehicleRealtimeData/getVehicleConditionData",f.paths[1])
        val p=Fake(mutableListOf(cars1,HTTPResponse(200,"""{"resultCode":"200","data":[]}""")));ready(p).permissions();val b=JSONObject(JSONObject(p.bodies[1]!!).getString("data"));assertEquals("[1,2]",b.getJSONArray("appRoleTypeList").toString());assertEquals("type",b.getString("vehicleTypeId"));assertFalse(b.has("authType"))
        val q=Fake(mutableListOf(cars1));assertThrows(CheryException::class.java) {ready(q).query(Routes.read.first())};assertEquals(1,q.paths.size)
        assertThrows(CheryException::class.java) {DTSP.translate("window",JSONObject().put("lfType",1))};assertThrows(CheryException::class.java) {DTSP.translate("find_car",JSONObject().put("controlType",1))}
    }

    @Test fun dtspServiceMessage() {
      val t=CommandTicket(vin,"message-seq","engine_start",true,1)
      for ((value,want) in listOf(Pair<Any?,String>("车内有钥匙，无法远控","车内有钥匙，无法远控"),Pair(null,""),Pair(12,""))) {
        val b=JSONObject().put("vin",vin).put("seq",t.seq).put("result",1).put("codeMsg",value).put("codeList",JSONArray().put(JSONObject().put("code","12")))
        val r=DTSP.receipt(b,t);assertEquals(want,r.message);assertEquals("failed",r.status);assertEquals(1,r.reasons.length())
        b.put("vin","other");assertEquals("",DTSP.receipt(b,t).message)
      }
      assertEquals("",CommandResult("success").message)
    }
}
