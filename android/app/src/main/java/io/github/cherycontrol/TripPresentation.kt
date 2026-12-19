package io.github.cherycontrol
import org.json.JSONObject
object TripPresentation {
 fun text(j: JSONObject,key: String)=j.opt(key)?.takeIf {it!=JSONObject.NULL}?.toString()?.trim()?.take(80)?.takeIf {it.isNotEmpty() && it!="null"} ?: "—"
 fun numeric(j: JSONObject,key: String): String {val raw=j.opt(key);if(raw is Boolean)return "—";val n=raw?.toString()?.trim()?.toDoubleOrNull();return if(n!=null && n.isFinite() && n>=0) raw.toString().take(32) else "—"}
 fun hasTrip(j: JSONObject): Boolean = numeric(j,"distance")!="—" || listOf("startTime","endTime").any {VehicleDataAge.date(text(j,it))!=null} || RecentTripView.points(j).length()>0
 fun clock(raw: String): String {if(raw=="—") return "未上报";val ms=VehicleDataAge.date(raw);return if(ms!=null) java.text.SimpleDateFormat("HH:mm",java.util.Locale.CHINA).apply {timeZone=java.util.TimeZone.getTimeZone("Asia/Shanghai")}.format(java.util.Date(ms)) else raw.take(24)}
 fun unit(j: JSONObject,key: String,allowed: Set<String>)=text(j,key).takeIf {it in allowed}.orEmpty()
 fun distance(j: JSONObject,key: String="distance"): String {val v=numeric(j,key);val u=unit(j,"distanceUnit",setOf("km","m"));return v+(if(v!="—" && u.isNotEmpty()) " $u" else "")}
}
