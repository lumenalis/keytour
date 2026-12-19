package io.github.cherycontrol
import org.junit.Assert.*
import org.junit.Test
class HomeStyleTest {
 @Test fun comparisonsUnitsAndMissing() {
  val rule=HomeStyleRule(source="fuel",operator="lt",expected="20");assertTrue(rule.matches {"19.9 %"});assertFalse(rule.matches {"20 %"});assertFalse(rule.matches {"未上报"});assertFalse(rule.copy(source="raw:fuel").matches {"19 %"});assertFalse(rule.copy(source="model").matches {"车型19"})
  assertTrue(rule.copy(operator="missing").matches {"—"});assertFalse(rule.copy(operator="ne",expected="20").matches {"未上报"});assertTrue(HomeStyleRule(source="lock",expected="已锁车").matches {"已锁车"});assertFalse(HomeStyleRule(source="lock",operator="ne",expected="已锁车").matches {"车锁状态待确认"})
 }
 @Test fun priorityRoundTripAndCompatibility() {
  val a=HomeStyleRule(source="fuel",operator="lt",expected="30",paint=HomePaint("#FF0000",50,hidden=true));val b=a.copy(id="second",paint=HomePaint("#00FF00"));val style=HomeStyle(rules=listOf(a,b));assertEquals(a.paint,style.resolved {"10 %"});assertEquals(b.paint,style.copy(rules=listOf(a.copy(enabled=false),b)).resolved {"10 %"});assertEquals(style.base,style.resolved {"未上报"});assertEquals(style,HomeStyle.parse(style.json()))
  val block=HomeBlock(kind="fuel",rules=listOf(a));assertEquals(block,HomeBlock.decode(HomeBlock.encode(listOf(block))).single());val old=HomeBlock(kind="fuel").json().apply {remove("rules");remove("foreground");remove("border");remove("hidden")};assertTrue(HomeBlock.decode(org.json.JSONArray().put(old).toString()).single().rules.isEmpty())
 }
 @Test fun rejectInvalidRules() {for(r in listOf(HomeStyleRule(operator="other"),HomeStyleRule(operator="gt",expected="20%"),HomeStyleRule(source="bad/path")))assertThrows(IllegalArgumentException::class.java) {r.validate()};assertThrows(IllegalArgumentException::class.java) {HomeStyle(rules=List(9){HomeStyleRule()}).validate()};assertThrows(IllegalArgumentException::class.java) {HomePaint("red").validate()}}
 @Test fun tagConditionalPaintAndLegacyVisibility() {
  val rule=HomeStyleRule(source="fuel",operator="lt",expected="20",paint=HomePaint("#FF0000",80,foreground="#FFFFFF",hidden=true))
  val tag=HomeTag(source="fuel",rules=listOf(rule));assertFalse(tag.visible {"10 %"});assertTrue(tag.visible {"50 %"});assertEquals(tag,HomeTag.parse(tag.json()));assertFalse(tag.copy(condition="lock",expected="已锁车").visible {"未上报"})
 }

}
