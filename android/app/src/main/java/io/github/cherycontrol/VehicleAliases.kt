package io.github.cherycontrol
import android.content.Context
object VehicleAliases {
 fun get(c: Context,provider: String,vin: String): String?=SecureStore(c).read("alias.$provider.$vin")
 fun name(c: Context,provider: String,vin: String,fallback: String)=get(c,provider,vin) ?: fallback
 fun set(c: Context,provider: String,vin: String,value: String) {
  val name=value.trim().take(30).takeIf {it.isNotBlank()};SecureStore(c).write("alias.$provider.$vin",name)
  val store=WidgetStore(c)
  for(id in WidgetStore.ids(c)) {val r=store.read(id) ?: continue;if(r.provider==provider && r.vin==vin) store.save(r.copy(name=name ?: "我的爱车"))}
  HomeQuickActions(c).publish()
  VehicleWidgetProvider.renderAll(c)
 }
}
