package io.github.cherycontrol

/** Portable iOS layout codes, with Android's existing stateful toggles retained as extra choices. */
object WidgetCustomization {
 val actions=linkedMapOf("toggleLock" to "车锁开关","toggleAir" to "空调开关","toggleEngine" to "发动机开关",
  "refresh" to "刷新","receipt" to "回执","lock" to "锁车","unlock" to "解锁","findCar" to "寻车",
  "engineStart" to "启动","engineStop" to "熄火","windowClose" to "关窗","windowVent" to "通风","windowOpen" to "开窗",
  "tailgateOpen" to "开尾门","tailgateClose" to "关尾门","airOn" to "开空调","airOff" to "关空调")
 val explicit=mapOf("refresh" to "REFRESH","receipt" to "RECEIPT","lock" to "LOCK","unlock" to "UNLOCK","findCar" to "FIND","engineStart" to "START","engineStop" to "STOP","windowClose" to "CLOSE","windowVent" to "VENT","windowOpen" to "OPEN","tailgateOpen" to "TAIL_OPEN","tailgateClose" to "TAIL_CLOSE","airOn" to "AIR_ON","airOff" to "AIR_OFF")
 fun available(key: String,provider: String)=when(provider) {"qq"->key in setOf("toggleLock","toggleAir","refresh","receipt","lock","unlock","windowClose","windowVent","windowOpen","airOn","airOff");"zhiyun"->key !in setOf("tailgateOpen","tailgateClose");"jetour"->key !in setOf("toggleAir","toggleEngine");else->true}
 fun mergeSwitches(items: List<String>): List<String> {
  val groups=listOf(listOf("lock","unlock","toggleLock"),listOf("airOn","airOff","toggleAir"),listOf("engineStart","engineStop","toggleEngine"))
  var result=items
  for(g in groups) if((g[0] in result && g[1] in result) || (g[2] in result && result.count {it in g}>1)) {var added=false;result=result.mapNotNull {if(it !in g) it else if(!added) {added=true;g[2]} else null}}
  return result
 }
 fun capacity(style: String)=when(style) {"small"->4;"wide"->8;else->14}
 /** W1 状态总览卡：4×3 与 4×2 默认 4 个高频键（车锁 / 空调 / 寻车 / 尾门），2×2 默认保留 2 个键。 */
 fun defaults(style: String)=when(style) {"full","wide"->listOf("toggleLock","toggleAir","findCar","tailgateOpen");else->listOf("toggleLock","toggleAir")}
 fun parse(code: String,style: String): List<String> {
  require(code.toByteArray(Charsets.UTF_8).size<=512) {"布局码最多 512 字节"}
  val trimmed=code.trim()
  if(trimmed=="-") return emptyList()
  if(trimmed.isEmpty()) return defaults(style)
  val values=trimmed.split(',').map {it.trim()}.filter {it.isNotEmpty()}
  require(values.all {it in actions}) {"布局码包含未知操作，不会生成控制按钮"}
  return values.distinct().also {require(it.size<=capacity(style)) {"此尺寸最多 ${capacity(style)} 项，请减少按钮或换大组件"}}
 }
 fun encode(values: List<String>)=if(values.isEmpty()) "-" else values.joinToString(",")
 fun columns(count: Int,style: String)=count.coerceIn(1,if(style=="small") 2 else 4)
}
