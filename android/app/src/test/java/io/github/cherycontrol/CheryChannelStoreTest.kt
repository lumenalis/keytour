package io.github.cherycontrol
import org.junit.Test
import org.junit.Assert.*
import io.github.cheryvehiclesdk.*
import org.json.JSONObject
class CheryChannelStoreTest {
 private class Memory: CredentialStore {val values=mutableMapOf<String,String>();var fail=false;override fun read(name: String)=values[name];override fun write(name: String,value: String?) {if(fail && name.endsWith("session"))error("disk full");if(value==null)values.remove(name)else values[name]=value}}
 @Test fun separateCredentialsShareUnresolvedJournal() {val m=Memory();val app=CheryChannelStore(m,false);val mini=CheryChannelStore(m,true);app.write("session","app");mini.write("session","mini");mini.write("ticket","pending");assertEquals("app",app.read("session"));assertEquals("mini",mini.read("session"));assertEquals("pending",app.read("ticket"));mini.write("session",null);assertEquals("app",app.read("session"));assertEquals("pending",mini.read("ticket"))}
 @Test fun failedDurableLoginRollsBackInMemorySession() {
  val m=Memory();val store=CheryChannelStore(m,true);val old=Session("00000000000",app=JSONObject().put("accessToken","old"),authChannel="mini_program");store.write("session",old.toJson())
  val cfg=Config.fromJson(javaClass.classLoader!!.getResource("protocol_defaults.json")!!.readText());val h=HTTPTransport {_,_,_,_,_->HTTPResponse(200,"""{"status":200,"data":{"accessToken":"new","refreshToken":"refresh","source":21}}""")};val service=VehicleService(store,cfg,h,CheryLoginChannel.MINI_PROGRAM);assertTrue(service.restore());m.fail=true
  assertThrows(IllegalStateException::class.java) {service.login("00000000000","001234",true)};m.fail=false;assertEquals("old",Session.fromJson(store.read("session")!!).app.getString("accessToken"));assertTrue(service.restore())
 }
}
