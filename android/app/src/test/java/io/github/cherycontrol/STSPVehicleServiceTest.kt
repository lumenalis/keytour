package io.github.cherycontrol
import io.github.cheryvehiclesdk.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.URL

class STSPVehicleServiceTest {
 private val vin="LAAAAAAAAAAAAAAAA"
 private val f=JSONObject(javaClass.getResourceAsStream("/stsp_vectors.json")!!.bufferedReader().use {it.readText()})
 private class Store: CredentialStore {
  val values=mutableMapOf<String,String>();var reject=false
  override fun read(name: String)=values[name]
  override fun write(name: String,value: String?) {if(name=="ticket" && reject) error("storage failure");if(value==null) values.remove(name) else values[name]=value}
 }
 private fun store()=Store().apply {values["session"]=Session("00000000000",app=JSONObject().put("accessToken","fixture-app"),sdk=JSONObject().put("sdk_token","fixture-token").put("stspUserId","fixture-user").put("userId","fixture-ntsp-user")).toJson()}
 private inner class Fake: HTTPTransport {
  val paths=mutableListOf<String>();var lose=false;var deny=false;var sends=0;var checkJournal: ()->Unit={}
  override fun request(method: String,url: String,headers: Map<String,String>,body: String?,timeoutMillis: Int): HTTPResponse {
   val p=URL(url).path;paths+=p
   if(p.endsWith("car-manage/list")) return HTTPResponse(200,"""{"status":200,"data":[{"vin":"$vin","platform":2}]}""")
   val fixture=when {p.endsWith("sdkAuth")->"auth";p.endsWith("remoteControl")-> {checkJournal();sends++;if(lose) throw CheryException("transport");if(deny) return HTTPResponse(200,"""{"status":"FAILED","errorCode":"DENIED","errorMessage":"fixture rejection"}""");"ack"};else->error("Unexpected path")}
   return HTTPResponse(200,JSONObject().put("status","SUCCEED").put("errorCode",200).put("body",f.getString(fixture)).toString())
  }
 }
 private fun service(s: Store,h: Fake): VehicleService {
  val c=Config.fromJson(javaClass.getResourceAsStream("/protocol_defaults.json")!!.bufferedReader().use {it.readText()})
  c.values.put("stsp",JSONObject().put("base_url","https://stsp.example.invalid").put("app_id","synthetic-app").put("app_secret","synthetic-secret").put("brand","chery").put("public_key_base64",f.getString("public_key_base64")))
  return VehicleService(s,c,h).also {assertTrue(it.restore())}
 }
 @Test fun lostResponseRetainsPlatform2PlaceholderAcrossRestartAndPreventsReplay() {
  val s=store();val h=Fake().apply {lose=true;checkJournal={val j=JSONObject(s.values.getValue("ticket"));assertEquals(2,j.getInt("platform"));assertEquals("",j.getString("seq"));assertFalse(j.getBoolean("accepted"))}}
  val first=service(s,h);assertThrows(CheryException::class.java) {first.submit(Action.LOCK,vin,24,10)}
  assertEquals(1,h.sends);assertEquals(2,first.pending!!.platform);assertEquals("",first.pending!!.seq)
  val restored=service(s,h);assertThrows(PendingReceiptUnavailable::class.java) {restored.receipt(false)}
  assertThrows(IllegalStateException::class.java) {restored.submit(Action.LOCK,vin,24,10)};assertEquals(1,h.sends)
  assertFalse(h.paths.any {it.startsWith("/asd/") || it.startsWith("/asc/")})
 }
 @Test fun storageFailureAndUnsupportedOperationsNeverSend() {
  val s=store().apply {reject=true};val h=Fake();val v=service(s,h)
  assertThrows(IllegalStateException::class.java) {v.submit(Action.LOCK,vin,24,10)};assertEquals(0,h.sends);assertNull(v.pending)
  assertThrows(IllegalStateException::class.java) {v.submit(Action.FIND,vin,24,10)}
  assertThrows(IllegalStateException::class.java) {v.readData("charge",vin,JSONObject())};assertEquals(0,h.sends)
 }
 @Test fun explicitBusinessRejectionClearsTicketButKeepsLogin() {
  val s=store();val h=Fake().apply {deny=true};val v=service(s,h)
  val e=assertThrows(STSPException::class.java) {v.submit(Action.LOCK,vin,24,10)}
  assertTrue(VehicleService.message(e).contains("fixture rejection"));assertNull(v.pending);assertNull(s.values["ticket"]);assertNotNull(s.values["session"]);assertEquals(1,h.sends)
 }
}
