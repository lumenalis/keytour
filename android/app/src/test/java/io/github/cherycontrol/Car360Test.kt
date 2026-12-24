package io.github.cherycontrol
import org.junit.Assert.*
import org.junit.Test
class Car360Test {
 @Test fun angleMapsToFrameIndex() {
  assertEquals(0,Car360.indexFor(0f));assertEquals(1,Car360.indexFor(10f));assertEquals(18,Car360.indexFor(180f))
  assertEquals(35,Car360.indexFor(350f));assertEquals(0,Car360.indexFor(360f));assertEquals(35,Car360.indexFor(-10f));assertEquals(1,Car360.indexFor(725f))
 }
 @Test fun indexAlwaysInRange() {for(v in listOf(-1000f,-361f,-0.1f,0f,359.9f,360f,361f,100000f))assertTrue(Car360.indexFor(v) in 0 until Car360.FRAMES)}
 @Test fun colorPaletteHasFiveUniqueEntries() {assertEquals(5,Car360.COLORS.size);assertEquals(5,Car360.COLORS.map {it.first}.toSet().size);assertEquals(listOf("black","gray","silver","white","blue"),Car360.COLORS.map {it.first})}
}
