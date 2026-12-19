package io.github.cherycontrol

import java.net.URI
import org.json.JSONObject

/** No session, VIN, vehicle name, map security secret or native control bridge crosses this boundary. */
object WebMapPolicy {
 fun origin(serviceHost: String): String {val u=URI(serviceHost);require(u.scheme=="https" && u.host!=null && u.rawUserInfo==null && u.rawQuery==null && u.rawFragment==null && u.path=="/_AMapService" && u.port in listOf(-1,443));return "https://"+u.host}
 fun document(serviceHost: String)=origin(serviceHost)+"/chery-map/index.html"
 fun trustedDocument(url: String?,serviceHost: String)=runCatching {val u=URI(url ?: "");u.scheme=="https" && u.rawUserInfo==null && u.rawQuery==null && u.port in listOf(-1,443) && u.host==URI(serviceHost).host && u.path=="/chery-map/index.html"}.getOrDefault(false)
 fun resource(url: String,serviceHost: String): Boolean = runCatching {
  if(url.startsWith("data:image/") || url.startsWith("data:font/")) return true
  val u=URI(url);val host=u.host?.lowercase() ?: return false
  if(u.scheme!="https" || u.rawUserInfo!=null || u.port !in listOf(-1,443)) return false
  if(u.path.split('/').any {it=="." || it==".."} || u.path.contains('\\')) return false
  (host==URI(serviceHost).host && u.path.startsWith("/_AMapService/")) || listOf("amap.com","autonavi.com").any {host==it || host.endsWith(".$it")}
 }.getOrDefault(false)
 fun csp(serviceHost: String): String = "default-src 'none'; script-src 'unsafe-inline' 'unsafe-eval' blob: https://*.amap.com https://*.autonavi.com "+origin(serviceHost)+"/_AMapService/; style-src 'unsafe-inline' https://*.amap.com https://*.autonavi.com; img-src data: blob: https://*.amap.com https://*.autonavi.com; connect-src https://*.amap.com https://*.autonavi.com "+origin(serviceHost)+"; font-src data: https://*.amap.com https://*.autonavi.com; worker-src blob:; frame-src blob: https://*.amap.com https://*.autonavi.com; base-uri 'none'; form-action 'none'"
 fun configuration(key: String,serviceHost: String): String {require(Regex("[A-Za-z0-9]{16,128}").matches(key));origin(serviceHost);return JSONObject().put("key",key).put("serviceHost",serviceHost).toString()}
 fun point(location: VehicleLocation,token: String): String {require(Regex("[A-Za-z0-9-]{1,80}").matches(token));return JSONObject().put("latitude",location.latitude).put("longitude",location.longitude).put("system",location.system.name).put("token",token).toString()}
 data class Status(val ready: Boolean,val error: String,val token: String,val point: VehicleLocation?)
 fun status(value: String): Status {
  require(value.length<=4096);val j=JSONObject(value);require(j.get("ready") is Boolean)
  val error=j.getString("error");require(error in setOf("","configuration","sdk-load","map-load","conversion","point"));val token=j.getString("token");require(token.isEmpty() || Regex("[A-Za-z0-9-]{1,80}").matches(token))
  val point=if(j.isNull("latitude") && j.isNull("longitude")) null else {require(j.get("latitude") is Number && j.get("longitude") is Number);VehicleLocation(j.getDouble("latitude"),j.getDouble("longitude"),VehicleCoordinateSystem.GCJ02)}
  return Status(j.getBoolean("ready"),error,token,point)
 }
}
