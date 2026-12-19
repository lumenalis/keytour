package io.github.cherycontrol

import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID

data class HomePaint(val color: String="",val opacity: Int=100,val border: String="",val foreground: String="",val hidden: Boolean=false) {
 fun validate() {require(opacity in 0..100);listOf(color,border,foreground).forEach {require(it.isEmpty() || it.matches(Regex("#[0-9a-fA-F]{6}")))}}
 fun json()=JSONObject().put("color",color).put("opacity",opacity).put("border",border).put("foreground",foreground).put("hidden",hidden)
 companion object {fun parse(j: JSONObject)=HomePaint(j.optString("color"),j.optInt("opacity",100),j.optString("border"),j.optString("foreground"),j.optBoolean("hidden")).also {it.validate()}}
}
data class HomeStyleRule(val id: String=UUID.randomUUID().toString(),val source: String="lock",val operator: String="eq",val expected: String="",val paint: HomePaint=HomePaint(color="#35271E"),val enabled: Boolean=true) {
 fun validate() {require(id.length in 1..80 && source.matches(Regex("[A-Za-z][A-Za-z0-9_:]{0,80}")) && operator in operators && expected.length<=160);paint.validate();if(operator in setOf("lt","le","gt","ge"))require(expected.toBigDecimalOrNull()!=null) {"阈值请输入纯数字"}}
 fun matches(value: (String)->String): Boolean {
  if(!enabled)return false
  val actual=value(source).trim();val missing=actual in setOf("","未上报","—","null","未选择车辆") || (source in setOf("lock","air","engine") && listOf("未知","待确认").any {actual.contains(it)})
  if(operator=="missing")return missing
  if(operator=="present")return !missing
  if(missing)return false
  return when(operator) {"eq"->actual==expected;"ne"->actual!=expected;else->{val number=numeric(source,actual) ?: return false;val target=expected.toBigDecimalOrNull() ?: return false;when(operator) {"lt"->number<target;"le"->number<=target;"gt"->number>target;"ge"->number>=target;else->false}}}
 }
 fun json()=JSONObject().put("id",id).put("source",source).put("operator",operator).put("expected",expected).put("paint",paint.json()).put("enabled",enabled)
 companion object {
  val operators=linkedMapOf("eq" to "等于","ne" to "不等于","lt" to "小于","le" to "小于或等于","gt" to "大于","ge" to "大于或等于","present" to "已上报","missing" to "未上报")
  fun numeric(source: String,value: String)=when(source) {"fuel","battery"->value.removeSuffix("%").trim();"range","electricRange","odometer"->value.removeSuffix("km").trim();"average"->value.removeSuffix("L/100km").trim();else->value}.toBigDecimalOrNull()
  fun parse(j: JSONObject)=HomeStyleRule(j.getString("id"),j.getString("source"),j.getString("operator"),j.optString("expected"),HomePaint.parse(j.getJSONObject("paint")),j.optBoolean("enabled",true)).also {it.validate()}
 }
}
data class HomeStyle(val base: HomePaint=HomePaint(),val rules: List<HomeStyleRule> = emptyList()) {
 fun validate() {base.validate();require(rules.size<=8 && rules.map {it.id}.distinct().size==rules.size);rules.forEach {it.validate()}}
 fun resolved(value: (String)->String)=rules.firstOrNull {it.matches(value)}?.paint ?: base
 fun json()=JSONObject().put("base",base.json()).put("rules",JSONArray(rules.map {it.json()}))
 companion object {
  fun rules(j: JSONArray?): List<HomeStyleRule> {if(j==null)return emptyList();require(j.length()<=8);return (0 until j.length()).map {HomeStyleRule.parse(j.getJSONObject(it))}}
  fun parse(j: JSONObject)=HomeStyle(HomePaint.parse(j.getJSONObject("base")),rules(j.optJSONArray("rules"))).also {it.validate()}
 }
}
