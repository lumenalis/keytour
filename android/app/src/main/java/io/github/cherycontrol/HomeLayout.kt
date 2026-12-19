package io.github.cherycontrol

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Layout only: never stores accounts, credentials, telemetry or executable parameters. */
data class HomeBlock(val id: String=UUID.randomUUID().toString(),val kind: String,val title: String="",val span: Int=12,val height: Int=0,val color: String="",val opacity: Int=100,val radius: Int=16,val padding: Int=12,val font: Int=100,val tags: List<HomeTag> = emptyList(),val border: String="",val foreground: String="",val hidden: Boolean=false,val rules: List<HomeStyleRule> = emptyList()) {
 fun json()=JSONObject().put("id",id).put("kind",kind).put("title",title).put("span",span).put("height",height).put("color",color).put("opacity",opacity).put("radius",radius).put("padding",padding).put("font",font).put("tags",JSONArray(tags.map {it.json()})).put("border",border).put("foreground",foreground).put("hidden",hidden).put("rules",JSONArray(rules.map {it.json()}))
 fun style()=HomeStyle(HomePaint(color,opacity,border,foreground,hidden),rules)
 fun validate() {style().validate();require(tags.size<=12 && tags.map {it.id}.distinct().size==tags.size);tags.forEach {it.validate()};require(id.length in 1..80 && kind.length in 1..100 && title.length<=40 && span in 3..12 && height in 0..400 && opacity in 0..100 && radius in 0..36 && padding in 0..24 && font in 80..150 && (color.isEmpty() || color.matches(Regex("#[0-9a-fA-F]{6}"))))}
 companion object {
  fun decode(raw: String): List<HomeBlock> {require(raw.length<=400000);val a=JSONArray(raw);require(a.length()<=80);return (0 until a.length()).map {i->val j=a.getJSONObject(i);HomeBlock(j.getString("id"),j.getString("kind"),j.optString("title"),j.getInt("span"),j.optInt("height"),j.optString("color"),j.optInt("opacity",100),j.optInt("radius",16),j.optInt("padding",12),j.optInt("font",100),j.optJSONArray("tags")?.let {a->require(a.length()<=12);(0 until a.length()).map {HomeTag.parse(a.getJSONObject(it))}} ?: emptyList(),j.optString("border"),j.optString("foreground"),j.optBoolean("hidden"),HomeStyle.rules(j.optJSONArray("rules"))).also {it.validate()}}.also {require(it.map {b->b.id}.distinct().size==it.size)}}
  fun encode(items: List<HomeBlock>): String {require(items.size<=80);items.forEach {it.validate()};require(items.map {it.id}.distinct().size==items.size);return JSONArray(items.map {it.json()}).toString().also {require(it.length<=400000)}}
  fun moved(items: List<HomeBlock>,source: String,target: String): List<HomeBlock> {
   val from=items.indexOfFirst {it.id==source};val to=items.indexOfFirst {it.id==target};if(from<0 || to<0 || from==to)return items
   return items.toMutableList().apply {val block=removeAt(from);add(to.coerceIn(0,size),block)}
  }
  fun defaults()=listOf("identity","overview","tyres","legacy_custom","lock","air","engine","find","window_status","window_close","window_vent","window_open","climate","tailgate","location","trip","seat","charge","data").map {HomeBlock(kind=it,span=if(it in setOf("lock","air","engine","find")) 6 else if(it.startsWith("window_") && it!="window_status") 4 else 12,padding=if(it in setOf("overview","tyres","window_status")) 0 else 12)}
 }
}
