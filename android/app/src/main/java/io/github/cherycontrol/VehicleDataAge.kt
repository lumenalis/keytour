package io.github.cherycontrol
object VehicleDataAge {
 fun date(raw: String): Long? {
  runCatching {java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli()}.getOrNull()?.let {return it}
  for(pattern in listOf("yyyy-MM-dd'T'HH:mm:ssXXX","yyyy-MM-dd'T'HH:mm:ss.SSSXXX","yyyy-MM-dd HH:mm:ss","yyyyMMddHHmmss")) {
   val f=java.text.SimpleDateFormat(pattern,java.util.Locale.US).apply {isLenient=false;timeZone=java.util.TimeZone.getTimeZone("Asia/Shanghai")}
   val position=java.text.ParsePosition(0);val date=f.parse(raw,position)
   if(date!=null && position.index==raw.length && f.format(date)==raw) return date.time
  };return null
 }
 fun notice(collected: String,server: String,now: Long=System.currentTimeMillis()): String? {
  val age=(date(server) ?: now)-(date(collected) ?: return null)
  return if(age>=300000) "车况为约 ${age/60000} 分钟前的快照，请以实车为准" else null
 }
}
