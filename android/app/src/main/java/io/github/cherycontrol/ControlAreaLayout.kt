package io.github.cherycontrol

object ControlAreaLayout {
 fun packed(items: List<ConfiguredControl>): List<ConfiguredControl> {
  val result=mutableListOf<ConfiguredControl>()
  items.forEach {old->var c=old.copy(column=0,row=0)
   while(result.any {overlaps(c,it)}) {val x=c.column+1;c=if(x+c.width>12) c.copy(column=0,row=c.row+1) else c.copy(column=x)}
   result.add(c)
  };return result
 }
 fun overlaps(a: ConfiguredControl,b: ConfiguredControl)=a.column<b.column+b.width && b.column<a.column+a.width && a.row<b.row+b.height && b.row<a.row+a.height
 /** Preserve free placement; only cards intersecting the moved card are pushed down. */
 fun move(items: List<ConfiguredControl>,id: String,column: Int,row: Int): List<ConfiguredControl> {
  val source=items.single {it.id==id};val moved=source.copy(column=column.coerceIn(0,12-source.width),row=row.coerceIn(0,1000))
  val occupied=mutableListOf(moved)
  items.filter {it.id!=id}.sortedWith(compareBy({it.row},{it.column})).forEach {old->var c=old
   while(true) {val bottom=occupied.filter {overlaps(c,it)}.maxOfOrNull {it.row+it.height} ?: break;c=c.copy(row=bottom)}
   require(c.row<=1000) {"布局过长，请缩小卡片"};occupied.add(c)
  }
  return items.map {old->occupied.single {it.id==old.id}}
 }
}
