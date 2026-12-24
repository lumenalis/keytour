package io.github.cherycontrol
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object JetourModelCode {
 private val placeholders=setOf("0","65535","0xffff","unknown","null")
 /**
  * 官方云端 modelCode：字符串或数值均可。与 SDK `STSP.rawBody().valid()` 对齐：仅要求 UTF-8 不超过 128 字节、
  * 不含控制字符（<0x20）与 DEL（0x7F），因此**允许 0x20 空格**——山海 L9 的 permissions.modelCode 即为 `T1P PHEV`。
  */
 fun parse(value:JSONObject):String? {
  val raw=when(val v=value.opt("modelCode")) {is String->v;is Number->v.toString();else->return null}
  val code=raw.trim()
  return code.takeIf {it.isNotEmpty() && it.lowercase(Locale.ROOT) !in placeholders && it.toByteArray(Charsets.UTF_8).size<=128 && it.none {ch->ch.code<32 || ch.code==127}}
 }
 /** Query permissions only when this authorized vehicle's list row has no usable code. */
 fun resolve(vin:String,row:JSONObject,permissions:()->JSONObject):String {
  check(row.optString("vin")==vin) {"车辆记录不匹配，未发送指令"}
  parse(row)?.let {return it}
  val result=permissions()
  check(!result.has("vin") || result.isNull("vin") || result.opt("vin")==vin) {"权限返回车辆不匹配，未发送指令"}
  parse(result)?.let {return it}
  recordUnresolved(vin,row,result)
  error("车辆列表和权限接口均未返回有效车型代码，无法确认控制参数，未发送指令")
 }
 /** 记录两处 modelCode 的字段形态（是否存在/类型/原值片段）与权限接口字段名，用于定位少见车型的数据形态。 */
 private fun recordUnresolved(vin:String,row:JSONObject,permissions:JSONObject) {
  runCatching {DiagnosticLog.current?.record("jetour.model_code.unresolved",JSONObject().put("vin",vin).put("list",describe(row)).put("permissions",describe(permissions)))}
 }
 private fun describe(source:JSONObject):JSONObject {
  val raw=source.opt("modelCode")
  val fields=runCatching {JSONArray(source.keys().asSequence().take(24).toList())}.getOrElse {JSONArray()}
  return JSONObject().put("fields",fields).put("present",source.has("modelCode"))
   .put("type",when(raw) {null,JSONObject.NULL->"null";is String->"string";is Number->"number";is Boolean->"boolean";else->"other"})
   .put("value",if(raw==null || raw==JSONObject.NULL) "" else raw.toString().take(64))
 }
}
