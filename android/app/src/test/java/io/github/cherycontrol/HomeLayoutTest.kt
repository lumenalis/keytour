package io.github.cherycontrol
import org.junit.Assert.*
import org.junit.Test
class HomeLayoutTest {
 @Test fun roundTripAndEmptyCanvas() {
  val blocks=HomeBlock.defaults();assertTrue(blocks.any {it.kind=="legacy_custom"});assertEquals(blocks,HomeBlock.decode(HomeBlock.encode(blocks)));assertEquals(emptyList<HomeBlock>(),HomeBlock.decode("[]"))
  val style=HomeBlock(kind="lock",span=6,height=100,color="#234567",opacity=33,font=120,title="车锁")
  assertEquals(style,HomeBlock.decode(HomeBlock.encode(listOf(style))).single())
 }
 @Test fun rejectCorruptionAndUnboundedLayouts() {
  val b=HomeBlock(kind="lock")
  for(x in listOf(b.copy(span=0),b.copy(height=9999),b.copy(font=999),b.copy(opacity=-1),b.copy(color="red"))) assertThrows(IllegalArgumentException::class.java) {HomeBlock.encode(listOf(x))}
  assertThrows(IllegalArgumentException::class.java) {HomeBlock.encode(listOf(b,b))}
  assertThrows(IllegalArgumentException::class.java) {HomeBlock.encode((0..80).map {HomeBlock(kind="lock")})}
  assertThrows(Exception::class.java) {HomeBlock.decode("invalid")}
 }
 @Test fun dragBothDirections() {
  val a=HomeBlock(kind="lock");val b=HomeBlock(kind="air");val c=HomeBlock(kind="range");val items=listOf(a,b,c)
  assertEquals(listOf(b,c,a),HomeBlock.moved(items,a.id,c.id));assertEquals(listOf(c,a,b),HomeBlock.moved(items,c.id,a.id));assertEquals(items,HomeBlock.moved(items,"unknown",a.id))
 }

}
