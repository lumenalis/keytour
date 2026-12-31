package io.github.cherycontrol
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class WidgetDesignTest {
 @Test fun templateRoundTripsPresentationWithoutAnyVehicleIdentity() {
  val t=WidgetTemplate.presets("small").getValue("爱车状态")
  val code=t.encode();assertEquals(t,WidgetTemplate.parse(code))
  for(key in listOf("vin","account","token","revision","provider","temperature")) assertFalse(code.contains("\"$key\""))
 }
 @Test fun rejectsUnknownRoutingFieldsAndUnboundedInputs() {
  val good=WidgetTemplate.presets("small").values.first().encode()
  assertThrows(IllegalArgumentException::class.java) {WidgetTemplate.parse(good.replace("\"layout\"","\"vin\":\"other\",\"layout\""))}
  assertThrows(IllegalArgumentException::class.java) {WidgetTemplate.parse("chery-widget-v1:"+"x".repeat(25000))}
  assertThrows(IllegalArgumentException::class.java) {WidgetDesign.parse("""{"font":99}""")}
  assertThrows(IllegalArgumentException::class.java) {WidgetDesign.parse("""{"theme":"remote-url"}""")}
  assertThrows(IllegalArgumentException::class.java) {WidgetDesign.parse("""{"metrics":["range","range"]}""")}
  assertThrows(IllegalArgumentException::class.java) {WidgetDesign.parse("""{"metrics":["secret"]}""")}
 }
 @Test fun avoidsCrushingButtonsAndDetectsExcessContent() {
  val large=WidgetDesign(font=14,columns=4,buttonSize="large",metrics=listOf("range","oil","battery"),stickerPosition="above")
  val small=large.plan("small",4,160,160)
  assertTrue(small.columns<=2);assertTrue(small.adjusted);assertFalse(small.fits)
  val normal=WidgetDesign.defaults("small").plan("small",4,170,220)
  assertTrue(normal.fits);assertEquals(2,normal.columns)
  assertTrue(WidgetDesign.defaults("full").plan("full",6,350,300).fits)
 }
 @Test fun fullWidgetDropsHeroBeforeClippingButtonsAndTightSizesStillSave() {
  val tall=WidgetDesign.defaults("full").plan("full",4,350,300)
  assertTrue(tall.fits);assertTrue(tall.showHero)
  val tight=WidgetDesign.defaults("full").plan("full",4,350,200)
  assertTrue(tight.fits);assertFalse(tight.showHero);assertEquals(4,tight.capacity.coerceAtMost(4))
  val tiny=WidgetDesign.defaults("small").plan("small",4,120,90)
  assertFalse(tiny.fits)
 }
 @Test fun oldRecordKeepsEmptyDesignAndPeerKeepsIndependentDesign() {
  val old=WidgetRecord(1,"r","t","LVTDEMA1234567890","爱车","account")
  val json=JSONObject(old.json()).apply {remove("design")}
  assertEquals("",WidgetRecord.parse(json.toString()).designCode)
  val design=WidgetDesign(theme="blue",metrics=listOf("air")).json().toString()
  val peer=old.copy(id=2,designCode=design,backgroundOpacity=30)
  val result=WidgetStateSync.sibling(peer,old.copy(feedback="success"))!!
  assertEquals(design,result.designCode);assertEquals(30,result.backgroundOpacity)
 }
 @Test fun unknownAndInvalidMetricsStayUnknownInsteadOfGuessingState() {
  assertEquals("车锁未知",WidgetDesign.metric("lock",JSONObject()))
  assertEquals("续航 — km",WidgetDesign.metric("range",JSONObject().put("mileageSurplus",-1)))
  assertEquals("空调关闭",WidgetDesign.metric("air",JSONObject().put("airState","1")))
 }
 @Test fun everyPresetContainsValidBoundedPresentation() {
  for(style in listOf("small","wide","full")) for(t in WidgetTemplate.presets(style).values) assertEquals(t,t.validate())
 }
 @Test fun customColorSurvivesTemplatesAndOldPresetsRetainTheirColors() {
  val custom=WidgetTemplate.presets("small").getValue("爱车状态").copy(design=WidgetDesign(backgroundColor="#B456CF"),opacity=35)
  val restored=WidgetTemplate.parse(custom.encode());assertEquals(custom,restored);assertEquals(0xffb456cf.toInt(),restored.design.backgroundRGB());assertEquals(35,restored.opacity)
  val old=WidgetDesign.parse("""{"theme":"blue"}""");assertEquals("",old.backgroundColor);assertEquals(WidgetDesign.colors.getValue("blue"),old.backgroundRGB())
 }
 @Test fun rejectsColorsThatCouldInjectAlphaNamesOrExternalContent() {
  for(color in listOf("red","#FFF","#80FFFFFF","#12GG56","url(http://example.com)","123456")) assertThrows(IllegalArgumentException::class.java) {WidgetDesign.parse(JSONObject().put("backgroundColor",color).toString())}
  assertEquals("#AABBCC",WidgetDesign.parse("""{"backgroundColor":"#aabbcc"}""").backgroundColor)
 }
 @Test fun lightColorsGetDarkTextAndSyncPreservesIndividualPalette() {
  assertTrue(WidgetDesign(backgroundColor="#FFFFFF").lightBackground());assertFalse(WidgetDesign(backgroundColor="#102030").lightBackground())
  val source=WidgetRecord(1,"r","t","LVTDEMA1234567890","爱车","a",designCode=WidgetDesign(backgroundColor="#B456CF").json().toString())
  val other=source.copy(id=2,designCode=WidgetDesign(backgroundColor="#FFEEDD").json().toString())
  assertEquals(other.designCode,WidgetStateSync.sibling(other,source)!!.designCode)
 }
 @Test fun w1StatusCardKeepsHeroForFourButtonsEvenWhenPlanSaysHeightIsTight() {
  val tight=WidgetDesign.defaults("full").plan("full",4,350,200)
  assertFalse("旧版 plan 在 4×3 的紧凑高度下会把主区判为不可显示",tight.showHero)
  // 0.6.19：W1（未自定义）不再套用 plan.showHero 高度阈值，4 个按钮仍显示「电量 + 车图」，>6 个才收起。
  assertFalse(WidgetDesign.dense("full",4,tight.showHero,w1=true))
  assertTrue(WidgetDesign.w1Hero("full",4,w1=true,tight.showHero))
  assertTrue(WidgetDesign.dense("full",7,true,w1=true))
  assertFalse(WidgetDesign.w1Hero("full",7,w1=true,true))
  // 自定义组件继续沿用旧阈值，2×2 卡保留主区。
  assertTrue(WidgetDesign.dense("full",4,tight.showHero,w1=false))
  assertTrue(WidgetDesign.w1Hero("small",0,w1=true,false))
 }
 @Test fun defaultConfiguredWidgetStillCountsAsW1StatusCard() {
  val saved=WidgetDesign.parse(WidgetDesign.defaults("full").json().toString())
  assertTrue(WidgetDesign.isDefaultAppearance(saved,false))
  // validate() 自动收紧过的默认外观（按钮变紧凑、字号/间距/圆角变小）仍视为默认。
  assertTrue(WidgetDesign.isDefaultAppearance(saved.copy(buttonSize="compact",font=9,gap=0,radius=16),false))
  assertFalse(WidgetDesign.isDefaultAppearance(saved.copy(theme="blue"),false))
  assertFalse(WidgetDesign.isDefaultAppearance(saved.copy(metrics=listOf("range")),false))
  assertFalse(WidgetDesign.isDefaultAppearance(saved.copy(stickerPosition="none"),false))
  assertFalse(WidgetDesign.isDefaultAppearance(saved.copy(backgroundColor="#112233"),false))
  assertTrue(WidgetDesign.isDefaultAppearance(WidgetDesign.defaults("small"),true))
  // 没有按钮的纯展示卡也保留车图主区。
  assertTrue(WidgetDesign.w1Hero("full",0,w1=true,false))
 }
 @Test fun widgetModeDefaultsToStatusAndClassicOptInRoundTrips() {
  val def=WidgetDesign.defaults("full")
  assertEquals("status",def.mode)
  assertFalse(def.json().has("mode"))
  val parsed=WidgetDesign.parse(def.json().toString())
  assertEquals("status",parsed.mode)
  val classic=def.copy(mode="classic")
  assertTrue(classic.json().has("mode"))
  assertEquals(classic,WidgetDesign.parse(classic.json().toString()))
  assertTrue(WidgetDesign.isDefaultAppearance(classic,false))
  assertThrows(IllegalArgumentException::class.java) {WidgetDesign.parse("""{"mode":"fancy"}""")}
  assertThrows(IllegalArgumentException::class.java) {WidgetDesign(mode="fancy").validate()}
  // 旧数据没有 mode 字段时按状态卡处理，避免升级后回退成经典样式。
  assertEquals("status",WidgetDesign.parse("""{"theme":"blue"}""").mode)
 }
 @Test fun statusCardCapacityAndFitsRespectModeRules() {
  assertEquals(4,WidgetDesign.statusCapacity("small"))
  assertEquals(4,WidgetDesign.statusCapacity("wide"))
  assertEquals(6,WidgetDesign.statusCapacity("full"))
  val full=WidgetDesign.defaults("full")
  assertTrue(full.buttonLookDefault("full"))
  assertTrue(full.copy(theme="blue").buttonLookDefault("full"))
  assertTrue(full.copy(buttonSize="compact",font=9,gap=0).buttonLookDefault("full"))
  assertFalse(full.copy(font=12).buttonLookDefault("full"))
  assertFalse(full.copy(gap=4).buttonLookDefault("full"))
  assertTrue(full.statusFits("full",4,350,320))
  assertFalse(full.statusFits("full",4,350,170))
  assertFalse("超过状态卡上限，无论尺寸多高都放不下",full.statusFits("full",7,350,600))
  // 经典样式继续走旧 plan 规则，可以由 14 项上限容纳 7 个按钮。
  assertTrue(full.copy(mode="classic").plan("full",7,350,600).fits)
  // 状态卡下加车况行会占高度，极小尺寸判为放不下。
  assertFalse(full.copy(metrics=listOf("range")).statusFits("full",6,350,232))
  assertTrue(full.copy(metrics=listOf("range")).statusFits("full",6,350,260))
  // 小尺寸 2×2：4 个按钮两行，需要 94 + 2*32 = 158。
  val small=WidgetDesign.defaults("small")
  assertTrue(small.statusFits("small",4,170,170))
  assertFalse(small.statusFits("small",4,120,140))
  assertTrue(small.statusFits("small",0,120,90))
  assertTrue(full.statusFits("full",0,350,100))
 }
}
