package io.github.cherycontrol
import org.json.JSONObject
interface WidgetReadOnlySource {
 fun restore(): Boolean
 fun account(): String
 fun hasPending(): Boolean
 fun vehicles(): Set<String>
 fun state(vin: String): JSONObject
}
object WidgetRefreshPass {
 fun run(records: List<WidgetRecord>,provider: String,account: String,source: WidgetReadOnlySource,stopped: ()->Boolean,owner: ()->Boolean,read: (Int)->WidgetRecord?,replace: (WidgetRecord,WidgetRecord)->Boolean): Boolean {
  if(stopped() || !owner() || !source.restore() || source.account()!=account || source.hasPending()) return false
  val bindings=records.filter {it.provider==provider && it.account==account && !it.running && it.armed.isEmpty()}.groupBy {it.vin}
  if(bindings.isEmpty()) return false
  val cars=source.vehicles();var retry=false
  for((vin,siblings) in bindings) {
   if(stopped() || !owner() || source.hasPending()) break
   if(vin !in cars) continue
   try {
    val fresh=source.state(vin)
    if(stopped() || !owner() || source.account()!=account || source.hasPending()) break
    siblings.forEach {old->val current=read(old.id)
     if(current!=null && current.revision==old.revision && current.token==old.token && current.provider==provider && current.account==account && current.vin==vin && !current.running && current.armed.isEmpty())
      replace(current,current.copy(snapshot=JSONObject(fresh.toString()).put("_widgetFetchedAt",System.currentTimeMillis()),status="后台已刷新车况",feedback="info",token=java.util.UUID.randomUUID().toString()))
    }
   } catch(_: Exception) {retry=true}
  };return retry
 }
}
