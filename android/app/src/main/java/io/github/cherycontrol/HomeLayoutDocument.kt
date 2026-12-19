package io.github.cherycontrol

import org.json.JSONObject
import org.json.JSONArray

/** Portable, layout-only contract. Sample telemetry is preview metadata, never runtime state. */
data class HomeLayoutDocument(val blocks: List<HomeBlock>,val page: HomeStyle) {
 companion object {
  const val FORMAT="com.shanxing.carkey.home-layout"
  const val LIMIT=600000
  fun decode(bytes: ByteArray): HomeLayoutDocument {
   require(bytes.size in 1..LIMIT) {"布局文件为空或超过600KB"}
   val j=JSONObject(bytes.toString(Charsets.UTF_8))
   require(j.optString("format")==FORMAT && j.opt("schema_version") is Int && j.getInt("schema_version")==1 && j.optString("platform")=="android") {"不是受支持的安卓主页布局文件"}
   val blocks=HomeBlock.decode(j.getJSONArray("blocks").toString());val page=HomeStyle.parse(j.getJSONObject("page"))
   for(key in listOf("catalog","fields","sample")) j.optJSONObject(key)?.let {m->require(m.length()<=300);m.keys().forEach {k->require(k.length<=100 && m.get(k) is String && m.getString(k).length<=160)}}
   return HomeLayoutDocument(blocks,page)
  }
  fun encode(blocks: List<HomeBlock>,page: HomeStyle,catalog: Map<String,String>,fields: Map<String,String>,sample: Map<String,String>): String {
   page.validate();val j=JSONObject().put("format",FORMAT).put("schema_version",1).put("platform","android").put("blocks",JSONArray(HomeBlock.encode(blocks))).put("page",page.json())
   fun metadata(key: String,values: Map<String,String>) {j.put(key,JSONObject().apply {values.entries.take(300).forEach {(k,v)->if(k.length<=100)put(k,v.take(160))}})}
   metadata("catalog",catalog);metadata("fields",fields);metadata("sample",sample);j.put("snapshot_at",java.time.Instant.now().toString())
   return j.toString(2).also {decode(it.toByteArray())}
  }
  fun previewFieldAllowed(key: String): Boolean {
   if(!key.startsWith("raw:"))return true
   val name=key.removePrefix("raw:").lowercase()
   return !listOf("password","passwd","token","secret","cookie","authorization","session","credential","phone","mobile","imei","imsi","latitude","longitude","address","location","account","userid","user_id").any {name.contains(it)} && !name.endsWith("vin") && name !in setOf("lat","lon","lng","plate","plateno","plate_no")
  }
 }
}
