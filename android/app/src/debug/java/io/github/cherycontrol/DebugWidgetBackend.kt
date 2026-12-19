package io.github.cherycontrol
import android.content.Context
import io.github.cheryvehiclesdk.*
import org.json.JSONObject
class DebugWidgetBackend(context: Context): WidgetBackend {
 private val store=SecureStore(context)
 private val debug=context.getSharedPreferences("widget_debug",Context.MODE_PRIVATE)
 private val vin="LVTDEMA1234567890"
 override fun restore()=true
 override fun account()=WidgetStore.DEMO_ACCOUNT
 override fun vehicles()=listOf(JSONObject().put("vin",vin).put("vehicleName","瑞虎 8 PRO · 演示").put("platform",0))
 override fun state(vin: String)=store.read("demo.state")?.let(::JSONObject) ?: JSONObject().put("mileageSurplus","528").put("doorLock","0").put("airState","1").put("engineState","0")
 override fun pending()=store.read("demo.ticket")?.let(VehicleService::decodeTicket)
 override fun submit(action: Action,vin: String,temperature: Int,minutes: Int) {
  check(pending()==null)
  store.write("demo.ticket",JSONObject().put("vin",vin).put("seq","demo").put("action",action.name).put("accepted",true).put("platform",0).toString())
  Thread.sleep(600)
 }
 override fun receipt(wait: Boolean): CommandResult {
  val ticket=checkNotNull(pending());if(debug.getBoolean("pending",false)) return CommandResult("pending")
  val s=state(ticket.vin)
  when(Action.valueOf(ticket.action)) {
   Action.LOCK->s.put("doorLock","0");Action.UNLOCK->s.put("doorLock","1")
   Action.AIR_ON->s.put("airState","0");Action.AIR_OFF->s.put("airState","1")
   Action.START->s.put("engineState","1");Action.STOP->s.put("engineState","0");else->Unit
  }
  store.write("demo.state",s.toString());store.write("demo.ticket",null);return CommandResult("success")
 }
}
