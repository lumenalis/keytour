package io.github.cheryvehiclesdk
import org.json.JSONObject
import java.io.File
import java.net.URL
import org.junit.Test
import org.junit.Assert.*
class STSPTest {
 private val f=JSONObject(javaClass.getResourceAsStream("/stsp_vectors.json")!!.bufferedReader().use{it.readText()})
 private val vin="LAAAAAAAAAAAAAAAA"
 private fun config()=Config.fromJson(File("src/main/assets/protocol_defaults.json").readText()).also {it.values.put("stsp",JSONObject().put("base_url","https://stsp.example.invalid").put("app_id","synthetic-app").put("app_secret","synthetic-secret").put("brand","chery").put("public_key_base64",f.getString("public_key_base64")))}
 private class Fake(val replies:MutableList<JSONObject>):HTTPTransport {
  val paths=mutableListOf<String>();val bodies=mutableListOf<String?>();val headers=mutableListOf<Map<String,String>>()
  override fun request(method:String,url:String,headers:Map<String,String>,body:String?,timeoutMillis:Int):HTTPResponse {paths.add(URL(url).path);bodies.add(body);this.headers.add(headers);return HTTPResponse(200,replies.removeAt(0).toString())}
 }
 private fun cars()=JSONObject("""{"status":200,"data":[{"vin":"$vin","platform":2}]}""")
 private fun response(key:String)=JSONObject().put("status","SUCCEED").put("errorCode",200).put("body",f.getString(key).chunked(64).joinToString("\r\n\t "))
 private fun client(h:Fake,before: ((CommandTicket)->Unit)?=null)=CheryClient(config(),h,beforeSubmit=before).also {it.importSession(Session("00000000000","fixture-device",JSONObject().put("accessToken","fixture-app"),JSONObject().put("sdk_token","fixture-token").put("stspUserId","fixture-user").put("userId","fixture-ntsp-user")))}
 @Test fun authStatePermissionsReuseAndBinding() {
  val h=Fake(mutableListOf(cars(),response("auth"),response("state"),cars(),response("permissions"),cars(),response("auth"),response("state")));val c=client(h)
  val s=c.state(vin);assertEquals(71,s.getInt("electricitySurplus"));assertEquals(123,s.getInt("electricitymileage"));assertEquals(31,s.getInt("lat"));assertFalse(s.has("latitude"));assertFalse(s.has("longitude"));assertNotNull(c.permissions(vin))
  val session=c.exportSession();session.sdk.put("sdk_token","fixture-token2");c.importSession(session);c.state(vin)
  assertEquals(2,h.paths.count{it.endsWith("sdkAuth")});assertTrue(h.paths.none{it.startsWith("/asd/")||it.startsWith("/asc/")});assertEquals("fixture-token",h.headers[1]["Access_token"]);assertEquals("fixture-token2",h.headers[6]["Access_token"])
  assertFalse(c.exportSession().toJson().contains("synthetic-aes-key"));assertFalse(c.exportSession().toJson().contains("synthetic-auth-user"))
 }
 @Test fun noControlFallbackAndVINBinding() {
  val h=Fake(mutableListOf(cars()));val c=client(h);assertEquals("unsupported",assertThrows(CheryException::class.java){c.controls.vehicleInspection(vin=vin,allowUnverified=true)}.kind);assertEquals(1,h.paths.size)
  val bad=Fake(mutableListOf(cars(),response("auth"),response("wrong_vin")));assertEquals("protocol",assertThrows(CheryException::class.java){client(bad).state(vin)}.kind)
 }
 @Test fun enumMappingAndInvalidBase64() {
  for((source,lock,trunk) in listOf(Triple("1","0","1"),Triple("2","1","0"),Triple("9","0xFFFF","0xFFFF"))) {
   val v=STSP.state(JSONObject().put("vin",vin).put("doorLock",source).put("trunkDoor",source),vin);assertEquals(lock,v.getString("doorLock"));assertEquals(trunk,v.getString("trunkDoor"))
  }
  val r=response("state");r.put("body",r.getString("body")+"!");val h=Fake(mutableListOf(cars(),response("auth"),r));assertThrows(IllegalArgumentException::class.java){client(h).state(vin)}
 }
 @Test fun controlSubmitAndReceipt() {
  val h=Fake(mutableListOf(cars(),response("auth"),response("ack"),response("result")));val c=client(h);val ticket=c.lock(vin);assertEquals(2,ticket.platform);assertEquals("fixture-command",ticket.seq);assertEquals("success",c.commandResult(ticket).status);assertEquals(4,h.paths.size);assertTrue(h.paths[2].endsWith("remoteControl"));assertTrue(h.paths[3].endsWith("remote/result"))
  val wire=JSONObject(h.bodies[2]!!);val crypto=STSP(config().values.getJSONObject("stsp"));val plain=JSONObject(String(crypto.aes(java.util.Base64.getDecoder().decode(wire.getString("body")),crypto.aesKey("synthetic-aes-key"),false),Charsets.UTF_8));assertEquals(5,plain.length());assertFalse(plain.has("value"));assertFalse(plain.has("extCmd"));assertEquals(2,plain.getJSONObject("command").length());assertEquals("Fortification",plain.getJSONObject("command").getString("code"));assertEquals("0",plain.getJSONObject("command").getString("value"));assertEquals("KX65EV",plain.getString("modelCode"));assertEquals("synthetic-auth-user",plain.getString("userId"));assertEquals(vin,plain.getString("vin"));assertEquals("",plain.getString("pcode"))
  val air=STSP.control("air",JSONObject().put("airControlType","1").put("temperature","24"));assertEquals(3,air.length());assertEquals("AutoAirConditioner",air.getJSONObject("command").getString("code"));assertEquals(2,air.getJSONObject("command").getJSONArray("extCmd").length());assertEquals("viceAcTemperature",air.getJSONObject("command").getJSONArray("extCmd").getJSONObject(1).getString("code"));assertEquals(1,air.getJSONObject("command").getInt("value"));assertEquals(24.0,air.getJSONObject("command").getJSONArray("extCmd").getJSONObject(0).getDouble("value"),0.0);assertFalse(STSP.control("air",JSONObject().put("airControlType","0")).getJSONObject("command").has("extCmd"))
  for((status,expected) in listOf("CMD_SUCCEED" to "success","CMD_START_SUCCEED" to "success","CMD_PROCESSING" to "pending","CMD_FAILED" to "failed")){val r=STSP.result(JSONObject().put("sendId",ticket.seq).put("status",status).put("failedReason","fixture reason"),ticket);assertEquals(expected,r.status);assertEquals("fixture reason",r.message)}
  assertThrows(CheryException::class.java){STSP.result(JSONObject().put("sendId","other").put("status","CMD_SUCCEED"),ticket)}
 }
 @Test fun uncertainSendAndUnsupportedAirParameters() {
  val h=Fake(mutableListOf(cars(),response("auth")));val error=assertThrows(CheryException::class.java){client(h).lock(vin)};assertEquals("uncertain",error.kind);assertEquals(2,error.ticket!!.platform);assertFalse(error.ticket!!.accepted);assertEquals(3,h.paths.size)
  for(p in listOf(JSONObject().put("airControlType","1").put("temperature","24").put("mSeatHeating","1"),JSONObject().put("airControlType","1").put("airType","1")))assertEquals("unsupported",assertThrows(CheryException::class.java){STSP.control("air",p)}.kind)
 }
 @Test fun zeroSendIdAndTemperatureBounds() {
  val ticket=CommandTicket(vin,"","lock",false,2)
  for(id in listOf("0","","\r\n"))assertEquals("uncertain",assertThrows(CheryException::class.java){STSP.sendId(JSONObject().put("sendId",id),ticket)}.kind)
  for(t in listOf("15","33","NaN","Infinity"))assertThrows(CheryException::class.java){STSP.control("air",JSONObject().put("airControlType","1").put("temperature",t))}
  for(t in listOf("16","32"))STSP.control("air",JSONObject().put("airControlType","1").put("temperature",t))
 }
 @Test fun expandedMappingsAndRawCommand() {
  assertEquals("1",STSP.control("lock",JSONObject().put("lockType","1")).getJSONObject("command").getString("value"))
  assertThrows(CheryException::class.java) {STSP.control("lock",JSONObject().put("lockType","invalid"))}
  for((action,code,value) in listOf(Triple("unlock","Fortification","1"),Triple("engine_start","StartVehicle","1"),Triple("engine_stop","StartVehicle","2"),Triple("window_close","WINDOW_ALL","2"),Triple("window_vent","WINDOW_ALL","1"))){val cmd=STSP.control(action,JSONObject()).getJSONObject("command");assertEquals(code,cmd.getString("code"));assertEquals(value,cmd.get("value").toString())}
  val windows=STSP.control("window_open",JSONObject()).getJSONObject("command");assertEquals("WinSkylight",windows.getString("code"));assertEquals(4,windows.getJSONArray("extCmd").length());assertEquals("leftBackWindow",windows.getJSONArray("extCmd").getJSONObject(0).getString("code"));assertEquals(2,windows.getJSONArray("extCmd").getJSONObject(0).getInt("value"))
  for((mode,value) in listOf("1" to 1,"0" to 2))assertEquals(value,STSP.control("tailgate",JSONObject().put("controlType",mode)).getJSONObject("command").getInt("value"))
  val command=JSONObject().put("code","BATTERY_BAG_HEAT").put("value",1).put("preOutTime","08:30");assertEquals("08:30",STSP.rawBody(command).getJSONObject("command").getString("preOutTime"))
  for(bad in listOf(JSONObject().put("code",""),JSONObject().put("code","x").put("value",JSONObject()),JSONObject().put("code","x").put("bad-key",1),JSONObject().put("code","x").put("extCmd",org.json.JSONArray().put(1))))assertThrows(IllegalArgumentException::class.java){STSP.rawBody(bad)}
  var deep=JSONObject().put("code","x");repeat(10){deep=JSONObject().put("code","x").put("extCmd",org.json.JSONArray().put(deep))};assertThrows(IllegalArgumentException::class.java){STSP.rawBody(deep)}
  val h=Fake(mutableListOf(cars(),response("auth"),response("ack")));val ticket=client(h).submitSTSPCommand(vin,JSONObject().put("code","REMOTE_START_UP").put("value",0));assertEquals(2,ticket.platform);assertEquals("fixture-command",ticket.seq)
  val other=Fake(mutableListOf(JSONObject("""{"status":200,"data":[{"vin":"$vin","platform":0}]}""")));assertEquals("unsupported",assertThrows(CheryException::class.java){client(other).submitSTSPCommand(vin,command)}.kind);assertEquals(1,other.paths.size)
 }
 @Test fun businessMessageAndNoRetry() {
  val h=Fake(mutableListOf(cars(),JSONObject().put("status","FAILED").put("errorCode","DENIED").put("errorMessage","fixture denial").put("extMessage","fixture detail")))
  val e=assertThrows(STSPException::class.java){client(h).state(vin)};assertEquals("DENIED",e.code);assertEquals("fixture denial",e.serverMessage);assertEquals("fixture detail",e.extMessage);assertEquals(2,h.paths.size)
 }
 @Test fun stspWritesPendingBeforeNetworkAndStorageFailurePreventsSend() {
  val blocked=Fake(mutableListOf(cars()))
  assertThrows(IllegalStateException::class.java) {client(blocked) {error("journal full")}.lock(vin)}
  assertEquals(1,blocked.paths.size);assertTrue(blocked.paths.single().endsWith("car-manage/list"))
  val h=Fake(mutableListOf(cars(),response("auth")))
  var pending: CommandTicket?=null
  val e=assertThrows(CheryException::class.java) {client(h) {t->assertEquals(1,h.paths.size);pending=t}.lock(vin)}
  assertEquals("uncertain",e.kind);assertEquals(2,pending!!.platform);assertEquals("",pending!!.seq);assertFalse(pending!!.accepted)
  assertEquals(3,h.paths.size)
 }

}
