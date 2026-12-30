package io.github.cherycontrol

import org.json.JSONObject
import org.json.JSONArray

/** Presentation only. No account, target, endpoint or command capability may enter a template. */
data class WidgetDesign(
 val columns: Int=0,val font: Int=10,val gap: Int=2,val radius: Int=24,
 val theme: String="forest",val buttonOpacity: Int=100,val buttonSize: String="compact",
 val metrics: List<String> = emptyList(),val stickerPosition: String="auto",val stickerScale: Int=100,val backgroundColor: String=""
) {
 fun json()=JSONObject().put("columns",columns).put("font",font).put("gap",gap).put("radius",radius).put("theme",theme).put("buttonOpacity",buttonOpacity).put("buttonSize",buttonSize).put("metrics",JSONArray(metrics)).put("stickerPosition",stickerPosition).put("stickerScale",stickerScale).apply {if(backgroundColor.isNotEmpty()) put("backgroundColor",backgroundColor.uppercase())}
 fun backgroundRGB(): Int=if(backgroundColor.isEmpty()) colors.getValue(theme) else (0xff000000L or backgroundColor.removePrefix("#").toLong(16)).toInt()
 private fun luminance(rgb: Int): Double {
  fun linear(v: Int): Double {val c=v/255.0;return if(c<=.04045) c/12.92 else Math.pow((c+.055)/1.055,2.4)}
  return .2126*linear((rgb shr 16) and 255)+.7152*linear((rgb shr 8) and 255)+.0722*linear(rgb and 255)
 }
 fun lightBackground()=luminance(backgroundRGB())>.179
 fun foregroundRGB()=if(lightBackground()) 0xff000000.toInt() else 0xffffffff.toInt()
 fun legible(preferred: Int): Int {
  val a=luminance(backgroundRGB());val b=luminance(preferred)
  return if((maxOf(a,b)+.05)/(minOf(a,b)+.05)>=4.5) preferred else foregroundRGB()
 }
 fun validate(): WidgetDesign {
  require(backgroundColor.isEmpty() || Regex("#[0-9a-fA-F]{6}").matches(backgroundColor)) {"背景颜色请使用 #RRGGBB"}
  require(columns in 0..4 && font in 9..14 && gap in 0..8 && radius in 0..28 && buttonOpacity in 0..100)
  require(theme in colors && buttonSize in setOf("compact","normal","large") && stickerPosition in setOf("auto","header","above","below","none") && stickerScale in 50..100)
  require(metrics.size<=3 && metrics.distinct().size==metrics.size && metrics.all {it in metricTitles});return this
 }
 fun rowHeight(): Int {
  val needed=when(buttonSize) {"compact"->maxOf(36,font+12);"normal"->maxOf(48,font+34);else->maxOf(64,font+48)}+gap*2
  return listOf(40,48,56,64,72,80).first {it>=needed}
 }
 fun plan(style: String,count: Int,width: Int,height: Int): WidgetPlan {
  val maxColumns=if(style=="small") 2 else 4
  val cellWidth=if(buttonSize=="compact") 20+font*4+gap*2+8 else font*4+gap*2+12
  val physical=((width-16)/cellWidth).coerceIn(1,maxColumns)
  val cols=(if(columns==0) minOf(if(style=="full") 3 else maxColumns,physical) else columns.coerceAtMost(physical)).coerceIn(1,maxColumns)
  val reserve=24+32+16+3+(if(metrics.isEmpty()) 0 else 28)+(if(stickerPosition in setOf("above","below")) 48 else 0)
  val minHeight=rowHeight()+4
  val rowCount=if(count==0) 0 else (count+cols-1)/cols
  val baseAvailable=(height-reserve).coerceAtLeast(0)
  // 4×3 卡片在按钮较多时优先保留按钮区：空间不足以同时容纳车况主区(64dp)与按钮时隐藏主区，避免最后一行被裁切。
  val heroWanted=style=="full" && count in 1..6
  val showHero=heroWanted && baseAvailable>=rowCount*minHeight+64
  val available=if(showHero) (baseAvailable-64).coerceAtLeast(0) else baseAvailable
  val fits=count<=WidgetCustomization.capacity(style) && (count==0 || available>=rowCount*minHeight)
  return WidgetPlan(cols,rowCount,fits,(available/minHeight*cols).coerceAtMost(WidgetCustomization.capacity(style)),columns!=0 && cols!=columns,showHero)
 }
 companion object {
  val colors=linkedMapOf("forest" to 0xff141e1c.toInt(),"slate" to 0xff222936.toInt(),"blue" to 0xff14263d.toInt(),"warm" to 0xff35271e.toInt())
  val metricTitles=linkedMapOf("range" to "续航","oil" to "油量","battery" to "电量","lock" to "车锁","air" to "空调","engine" to "发动机")
  fun defaults(style: String)=WidgetDesign(buttonSize=if(style=="small") "compact" else "normal")
  /** 主区是否进入紧凑模式：W1 状态总览卡只看按钮数量（>6），自定义组件才套用旧版 plan.showHero 的高度阈值。 */
  fun dense(style: String,count: Int,showHero: Boolean,w1: Boolean): Boolean =
   style=="full" && count>0 && (count>6 || (!w1 && !showHero))
  /** W1 是否显示「电量 + 车图」主区；没有按钮的纯展示卡也保留车图（2×2 除外，布局里没有大图位）。 */
  fun w1Hero(style: String,count: Int,w1: Boolean,showHero: Boolean): Boolean =
   w1 && !dense(style,count,showHero,w1)
  /**
   * 判断外观是否仍为默认。配置页保存时会把 `WidgetDesign.defaults()` 也序列化进 designCode，
   * 旧逻辑因此把所有在配置页保存过的小组件都当成“自定义”，永远进不了 W1 状态卡分支、看不到首页同款车图。
   * 只要外观等于默认，或只被 `validate()` 自动收紧过按钮尺寸/字号/间距/圆角，就仍按未自定义处理。
   */
  fun isDefaultAppearance(design: WidgetDesign,small: Boolean): Boolean {
   val d=defaults(if(small) "small" else "full")
   if(design==d) return true
   val restSame=design.copy(buttonSize=d.buttonSize,font=d.font,gap=d.gap,radius=d.radius)==d
   return restSame && design.buttonSize in setOf("compact",d.buttonSize) && design.font<=d.font && design.gap<=d.gap && design.radius<=d.radius
  }
  fun parse(text: String): WidgetDesign {
   if(text.isBlank()) return WidgetDesign()
   require(text.toByteArray().size<=2048)
   val j=JSONObject(text);require(j.keys().asSequence().all {it in setOf("columns","font","gap","radius","theme","buttonOpacity","buttonSize","metrics","stickerPosition","stickerScale","backgroundColor")})
   val metrics=j.optJSONArray("metrics") ?: JSONArray()
   return WidgetDesign(j.optInt("columns"),j.optInt("font",10),j.optInt("gap",2),j.optInt("radius",24),j.optString("theme","forest"),j.optInt("buttonOpacity",100),j.optString("buttonSize","compact"),(0 until metrics.length()).map {metrics.getString(it)},j.optString("stickerPosition","auto"),j.optInt("stickerScale",100),if(j.has("backgroundColor")) j.getString("backgroundColor").uppercase() else "").validate()
  }
  fun metric(key: String,snapshot: JSONObject): String {
   fun number(field: String): String=snapshot.optString(field).takeIf {it.toDoubleOrNull()?.let {n->n.isFinite() && n>=0}==true} ?: "—"
   return when(key) {"range"->"续航 ${VehiclePresentation.combinedRange(snapshot).takeIf {it!="—"} ?: number("mileageSurplus")} km";"oil"->"油量 ${number("oilSurplus")}%";"battery"->"电量 ${number("electricitySurplus")}%"
    "lock"->when(snapshot.optString("doorLock")) {"0"->"已锁车";"1"->"已解锁";else->"车锁未知"}
    "air"->when(snapshot.optString("airState")) {"0"->"空调开启";"1"->"空调关闭";else->"空调未知"}
    "engine"->when(snapshot.optString("engineState")) {"1"->"发动机运行";"0"->"发动机停止";else->"发动机未知"};else->error("未知车况")}
  }
 }
}
data class WidgetPlan(val columns: Int,val rows: Int,val fits: Boolean,val capacity: Int,val adjusted: Boolean,val showHero: Boolean=true)

data class WidgetTemplate(val layout: String,val design: WidgetDesign,val opacity: Int=100,val sticker: String="auto",val stickerCode: String="") {
 fun encode(): String {
  validate();return "chery-widget-v1:"+JSONObject().put("layout",layout).put("design",design.json()).put("opacity",opacity).put("sticker",sticker).put("stickerCode",stickerCode).toString()
 }
 fun validate(): WidgetTemplate {
  require(layout.isNotBlank()) {"模板缺少按钮布局；无按钮请使用 -"};WidgetCustomization.parse(layout,"full");design.validate();require(opacity in 0..100 && sticker in setOf("auto","none","car","suv","custom"))
  require(stickerCode.length<=16400 && (sticker=="custom" || stickerCode.isEmpty()));if(sticker=="custom") require(WidgetPngCode.decode(stickerCode)!=null);return this
 }
 companion object {
  fun parse(text: String): WidgetTemplate {
   require(text.toByteArray().size<=24576 && text.startsWith("chery-widget-v1:")) {"不是有效的组件模板码"}
   val j=JSONObject(text.removePrefix("chery-widget-v1:"));require(j.keys().asSequence().all {it in setOf("layout","design","opacity","sticker","stickerCode")}) {"模板包含非外观字段"}
   return WidgetTemplate(j.getString("layout"),WidgetDesign.parse(j.getJSONObject("design").toString()),j.getInt("opacity"),j.getString("sticker"),j.optString("stickerCode")).validate()
  }
  fun presets(style: String,provider: String?=null): Map<String,WidgetTemplate> {
   fun layout(keys: List<String>)=WidgetCustomization.encode(if(provider==null) keys else keys.filter {WidgetCustomization.available(it,provider)})
   return linkedMapOf(
    "快捷车控" to WidgetTemplate(layout(WidgetCustomization.defaults(style)),WidgetDesign.defaults(style)),
    "极简透明" to WidgetTemplate(layout(listOf("toggleLock","toggleAir")),WidgetDesign.defaults(style).copy(buttonOpacity=25),0,"none"),
    "爱车状态" to WidgetTemplate(layout(listOf("toggleLock","toggleAir")),WidgetDesign.defaults(style).copy(metrics=listOf("range","lock"),stickerPosition="header"),90,"suv"),
    "纯展示卡片" to WidgetTemplate("-",WidgetDesign.defaults(style).copy(metrics=listOf("range","oil","battery")),75,"suv")
   )
  }
 }
}
