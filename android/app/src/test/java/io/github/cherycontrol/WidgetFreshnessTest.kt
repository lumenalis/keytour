package io.github.cherycontrol
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class WidgetFreshnessTest {
 @Test fun oldCacheDoesNotClaimFreshness() {
  assertTrue(WidgetFreshness.label(JSONObject()).contains("尚无刷新时间"))
  val j=JSONObject().put("_widgetFetchedAt",1000000L)
  assertFalse(WidgetFreshness.label(j,1000000L+3599999).contains("过期"))
  assertTrue(WidgetFreshness.label(j,1000000L+3600000).contains("数据已过期"))
 }
}
