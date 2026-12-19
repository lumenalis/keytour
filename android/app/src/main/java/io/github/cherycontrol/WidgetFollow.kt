package io.github.cherycontrol
import android.content.Context
import org.json.JSONObject
import java.util.UUID
object WidgetFollow {
 @Synchronized fun target(c: Context)=SecureStore(c).read("widget.follow.target")?.let(::JSONObject)
 fun matches(r: WidgetRecord,t: JSONObject?)=t!=null && r.provider==t.optString("provider") && r.account==t.optString("account") && r.vin==t.optString("vin")
 fun rebound(r: WidgetRecord,t: JSONObject): WidgetRecord {
  val qq=t.getString("provider")=="qq"
  return r.copy(revision=UUID.randomUUID().toString(),token=UUID.randomUUID().toString(),provider=t.getString("provider"),account=t.getString("account"),vin=t.getString("vin"),name=t.getString("name"),temperature=if(qq)25 else t.optInt("temperature",24),minutes=if(qq)5 else t.optInt("minutes",10),snapshot=JSONObject(),running=false,armed="",expires=0,status="已跟随当前车辆，请刷新",feedback="info")
 }
 @Synchronized fun sync(c: Context,t: JSONObject?,snapshot: JSONObject=JSONObject()) {
  val secure=SecureStore(c);val previous=secure.read("widget.follow.target")
  val encoded=t?.toString();if(previous==encoded) {apply(c);return}
  secure.write("widget.follow.target",encoded)
  val store=WidgetStore(c)
  for(id in WidgetStore.ids(c)) {val old=runCatching {store.read(id)}.getOrNull() ?: continue
   store.replace(old,if(t!=null) rebound(old,t) else old.copy(revision=UUID.randomUUID().toString(),token=UUID.randomUUID().toString(),snapshot=JSONObject(),armed="",expires=0,running=false,status="请在App登录并选择当前车辆",feedback="info"))
  }
  if(t!=null && snapshot.length()>0) WidgetStore.cacheSnapshot(c,t.getString("vin"),snapshot,provider=t.getString("provider"))
  VehicleWidgetProvider.renderAll(c)
 }
 @Synchronized fun apply(c: Context) {
  val t=target(c) ?: return;val store=WidgetStore(c)
  for(id in WidgetStore.ids(c)) {val r=runCatching {store.read(id)}.getOrNull() ?: continue;if(!matches(r,t)) store.replace(r,rebound(r,t))}
 }
 fun available(key: String,t: JSONObject?): Boolean {
  if(t==null) return false
  if(key in setOf("refresh","receipt")) return true
  val action=mapOf("toggleLock" to "toggle:LOCK","toggleAir" to "toggle:AIR","toggleEngine" to "toggle:ENGINE")[key] ?: WidgetCustomization.explicit[key]?.let {"basic:"+it} ?: return false
  return runCatching {VehiclePresentation.configured(ConfiguredControl(title="操作",action=action),t.getJSONObject("car"));true}.getOrDefault(false)
 }
}
