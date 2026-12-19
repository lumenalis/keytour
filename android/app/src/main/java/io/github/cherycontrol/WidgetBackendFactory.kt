package io.github.cherycontrol

import android.content.Context

object WidgetBackendFactory {
    fun create(context: Context): WidgetBackend {
        if(WidgetStore.demo(context) && VehicleProviders.active(context)=="chery") {
            // The implementation exists only in src/debug; release ignores the preference entirely.
            return Class.forName("io.github.cherycontrol.DebugWidgetBackend").getConstructor(Context::class.java).newInstance(context.applicationContext) as WidgetBackend
        }
        val service=VehicleProviders.service(context)
        return object: WidgetBackend {
            override fun restore()=service.restore()
            override fun account()=service.accountTag()
            override fun vehicles()=service.vehicles().map {it.put("vehicleName",VehicleAliases.name(context,VehicleProviders.active(context),it.optString("vin"),it.optString("vehicleName","我的爱车")))}
            override fun state(vin: String)=service.state(vin).put("_widgetFetchedAt",System.currentTimeMillis())
            override fun pending()=service.pending
            override fun submit(action: Action,vin: String,temperature: Int,minutes: Int) {service.submit(action,vin,temperature,minutes)}
            override fun receipt(wait: Boolean)=service.receipt(wait)
        }
    }
}
