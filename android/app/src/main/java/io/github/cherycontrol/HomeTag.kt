package io.github.cherycontrol

import org.json.JSONObject
import java.util.UUID

data class HomeTag(val id: String=UUID.randomUUID().toString(),val source: String="model",val prefix: String="",val x: Double=.05,val y: Double=.05,val width: Int=60,val size: Int=16,val color: String="#F5F7F6",val background: String="#1C2122",val opacity: Int=0,val locked: Boolean=false,val condition: String="",val expected: String="",val alpha: Int=100,val hidden: Boolean=false,val rules: List<HomeStyleRule> = emptyList(),val border: String="") {
 fun json()=JSONObject().put("id",id).put("source",source).put("prefix",prefix).put("x",x).put("y",y).put("width",width).put("size",size).put("color",color).put("background",background).put("opacity",opacity).put("locked",locked).put("condition",condition).put("expected",expected).put("alpha",alpha).put("hidden",hidden).put("rules",org.json.JSONArray(rules.map {it.json()})).put("border",border)
 fun style()=HomeStyle(HomePaint(background,opacity,border,color,hidden),rules)
 fun validate() {style().validate();require(alpha in 0..100 && id.length in 1..80 && source.matches(Regex("[A-Za-z][A-Za-z0-9_:]{0,80}")) && prefix.length<=40 && x.isFinite() && y.isFinite() && x in 0.0..1.0 && y in 0.0..1.0 && width in 10..100 && size in 8..48 && opacity in 0..100 && color.matches(Regex("#[0-9a-fA-F]{6}")) && background.matches(Regex("#[0-9a-fA-F]{6}")) && (condition.isEmpty() || condition.matches(Regex("[A-Za-z][A-Za-z0-9_:]{0,80}"))) && expected.length<=80)}
 fun visible(value: (String)->String)=!style().resolved(value).hidden && (condition.isBlank() || value(condition)==expected)
 companion object {
  fun parse(j: JSONObject)=HomeTag(j.getString("id"),j.getString("source"),j.optString("prefix"),j.getDouble("x"),j.getDouble("y"),j.optInt("width",60),j.optInt("size",16),j.optString("color","#F5F7F6"),j.optString("background","#1C2122"),j.optInt("opacity"),j.optBoolean("locked"),j.optString("condition"),j.optString("expected"),j.optInt("alpha",100),j.optBoolean("hidden"),HomeStyle.rules(j.optJSONArray("rules")),j.optString("border")).also {it.validate()}
 }
}
