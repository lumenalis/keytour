package io.github.cherycontrol
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class TelemetryThemeTest {
 @Test fun longDecimalsAreRoundedAfterConversion() {
  val r=TyreReading.from(JSONObject().put("lFrontTyre",2.499999999).put("rightFrontTyrekPa",246.666666))
  assertEquals("2.5",r[0].pressureText("bar"));assertEquals("250.0",r[0].pressureText("kPa"))
  assertEquals("2.5",r[1].pressureText("bar"));assertEquals("246.7",r[1].pressureText("kPa"))
 }
 @Test fun pressureAndTemperatureUseExplicitUnitsAndKeepZeroAnd255() {
  val r=TyreReading.from(JSONObject().put("leftFrontTyrekPa",246).put("rightFrontTyrekPa",255).put("leftRearTyrekPa",0).put("lFrontTyreTemp",9).put("lRearTyreTemp",0))
  assertEquals(listOf("左前","右前","左后","右后"),r.map {it.title});assertEquals("2.5",r[0].pressureText("bar"));assertEquals("255.0",r[1].pressureText("kPa"));assertEquals("0.0",r[2].pressureText("kPa"));assertEquals("0 ℃",r[2].temperatureText);assertFalse(r[3].hasData)
 }
 @Test fun invalidOrAmbiguousTelemetryNeverInventsUnits() {
  val r=TyreReading.from(JSONObject().put("lFrontTyre",2.6).put("leftFrontTyrekPa",65535).put("rightFrontTyrekPa","0xFF").put("leftRearTyrekPa",true).put("lFrontTyreTemp",255).put("lRearTyreTemp",-10))
  assertNull(r[0].pressureKPa);assertNull(r[1].pressureKPa);assertNull(r[2].pressureKPa);assertNull(r[0].temperatureCelsius);assertEquals("-10 ℃",r[2].temperatureText)
 }
 @Test fun closuresNeverConfuseLockOrCommandsWithPhysicalFeedback() {
  val j=JSONObject().put("doorLock",0).put("trunkLock",0).put("liftgateOperateState",0).put("windowStatus",0)
  assertEquals("门窗状态待确认",VehicleClosures.title(VehicleClosures.readings(j)))
  j.put("frontLeftDoor",1);assertEquals("车门未关",VehicleClosures.title(VehicleClosures.readings(j)))
  j.put("frontLeftWindowState",1);assertEquals("门窗未关",VehicleClosures.title(VehicleClosures.readings(j)))
  j.put("trunkDoor",0).put("liftgateState","open");assertEquals("unknown",VehicleClosures.readings(j).last().state)
  assertEquals("unknown",VehicleClosures.readings(JSONObject().put("trunkDoor",255)).last().state)
  assertEquals("closed",VehicleClosures.readings(JSONObject().put("frontLeftDoor",0),false).first {it.id=="frontLeftDoor"}.state)
 }
 @Test fun completeClosureDataCanConfirmClosed() {
  val j=JSONObject().put("windowStatus",0).put("trunkDoor",0)
  for(p in listOf("frontLeft","frontRight","backLeft","backRight")) j.put(p+"Door",0)
  assertEquals("门窗已关",VehicleClosures.title(VehicleClosures.readings(j)))
  j.put("trunkDoor",1);assertEquals("尾箱未关",VehicleClosures.title(VehicleClosures.readings(j)))
 }
 @Test fun themeValidatesFullRGBAndChoosesLegibleButtonText() {
  assertEquals(ThemeRGB.DEFAULT,ThemeRGB.normalize(" #9ef0b5 "));assertTrue(ThemeRGB.usesDarkText("FFFFFF"));assertFalse(ThemeRGB.usesDarkText("000000"))
  assertFalse(ThemeRGB.usesDarkText("2E73EB"));assertTrue(ThemeRGB.usesDarkText("7AD6FA"));assertTrue(ThemeRGB.usesDarkText(ThemeRGB.DEFAULT))
  for(s in listOf("","FFF","#GGFFFF","##ABCDEF","12345678","12345\n6")) assertNull(ThemeRGB.normalize(s))
 }
 @Test fun windowToggleAndQQNavigationDoNotBecomeRawCommands() {
  val c=ConfiguredControl(title="我的车窗",action="basic:OPEN",row=5)
  val t=StatefulControl.convert(c,"WINDOW");assertEquals(c.title,t.title);assertEquals(c.row,t.row);ConfiguredControl.validate(t,"qq")
  val closed=JSONObject().put("windowStatus",0);val open=JSONObject().put("windowStatus",1)
  assertEquals(Action.OPEN,StatefulControl.resolve("WINDOW",closed,closed));assertNull(StatefulControl.resolve("WINDOW",closed,open));assertNull(StatefulControl.resolve("WINDOW",JSONObject(),closed))
  val page=ConfiguredControl(title="我的预约",action=ConfiguredControl.QQ_CHARGE_PAGE);ConfiguredControl.validate(page,"qq")
  assertThrows(IllegalArgumentException::class.java) {ConfiguredControl.validate(page,"0")}
  assertThrows(IllegalArgumentException::class.java) {ConfiguredControl.validate(page.copy(parameters=JSONObject().put("enabled",true)),"qq")}
 }
 @Test fun stspCapabilitySubsetAndNoCrossPlatformDataFallback() {
  val car=JSONObject().put("platform",2).put("powerType",2)
  assertTrue(VehiclePresentation.allows(Action.AIR_ON,car));assertTrue(VehiclePresentation.allows(Action.FIND,car));assertEquals(listOf("state","permissions"),VehicleData.keys("2"))
  assertFalse(ConfiguredControl.allows("charging","2"));assertTrue(ConfiguredControl.allows("find_car","2"))
  assertThrows(IllegalArgumentException::class.java) {ConfiguredControl.validate(ConfiguredControl(title="空调",action="air",parameters=JSONObject().put("airControlType","1").put("temperature","24").put("times","5")),"2")}
  assertFalse(VehiclePresentation.allows(Action.START,JSONObject().put("platform",2).put("powerType",1)))
 }
 @Test fun stspUnverifiedStateEnumsCannotDriveToggleOrClaimClosures() {
  val raw=JSONObject().put("doorLock","0").put("trunkDoor","0").put("engineState","1").put("airState","0").put("windowStatus","0").put("frontLeftWindowState","2").put("frontLeftDoor","0").put("acquisitionTime","1733011200000").put("leftFrontTyrekPa",255)
  val s=VehiclePresentation.snapshot(raw,"2")
  assertNull(WidgetToggle.next("AIR",s));assertNull(WidgetToggle.next("ENGINE",s));assertNull(WidgetToggle.next("WINDOW",s));assertEquals(Action.UNLOCK,WidgetToggle.next("LOCK",s))
  assertEquals("门窗状态待确认",VehicleClosures.title(VehicleClosures.readings(s)));assertEquals("closed",VehicleClosures.readings(s).last().state)
  assertEquals("255.0",TyreReading.from(s)[0].pressureText("kPa"));assertTrue(s.has("stspUnmappedTelemetry"));assertTrue(s.optString("time").matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9:]{8}")))
  assertTrue(raw.has("engineState"));assertSame(raw,VehiclePresentation.snapshot(raw,"0"))
  for(action in listOf("toggle:AIR","toggle:ENGINE","toggle:WINDOW")) assertFalse(ConfiguredControl.allows(action,"2"))
  assertFalse(ConfiguredControl.allows("toggle:WINDOW","zhiyun"))
  val pair=listOf(ConfiguredControl(title="开空调",action="basic:AIR_ON"),ConfiguredControl(title="关空调",action="basic:AIR_OFF"))
  assertEquals(pair,StatefulControl.merge(pair) {ConfiguredControl.allows(it,"2")})
  val invalid=VehiclePresentation.snapshot(JSONObject().put("acquisitionTime","0").put("uploadTime","9999999999"),"2");assertFalse(invalid.has("time"))
 }

 @Test fun legacyBarFallbackAndExplicitInvalidPressurePrecedence() {
  val j=JSONObject().put("lFrontTyre",2.46).put("rFrontTyre",2.5).put("lRearTyre",255).put("rRearTyre",0)
  val r=TyreReading.from(j);assertEquals("246.0",r[0].pressureText("kPa"));assertEquals("2.5",r[1].pressureText("bar"));assertNull(r[2].pressureKPa);assertEquals("0.0",r[3].pressureText("kPa"))
  j.put("leftFrontTyrekPa",65535);assertNull(TyreReading.from(j)[0].pressureKPa)
  j.put("leftFrontTyrekPa",0);assertEquals("0.0",TyreReading.from(j)[0].pressureText("kPa"))
 }
 @Test fun openWindowThreeAndZeroCompatibilityDisplay() {
  val j=JSONObject();for(p in listOf("frontLeft","frontRight","backLeft","backRight")) j.put(p+"WindowState",3)
  assertEquals("已打开",VehicleWindows.summary(j));assertEquals("车窗未关",VehicleClosures.title(VehicleClosures.readings(j)));assertEquals(Action.CLOSE,WidgetToggle.next("WINDOW",j))
  j.put("frontLeftWindowState",0);assertEquals(VehicleWindowReading.State.CLOSED,VehicleWindows.readings(j)[0].state)
 }

}
