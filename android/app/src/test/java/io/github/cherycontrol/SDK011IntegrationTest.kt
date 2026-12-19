package io.github.cherycontrol
import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
class SDK011IntegrationTest {
 @Test fun seatGradesAndPlatformFields() {
  for(p in listOf("0","1","2")) {val c=SeatComfortView.control("mSeat",true,"2",p);ConfiguredControl.validate(c,p);assertEquals("2",c.parameters.getString("mSeatHeating"))}
  for(p in listOf("1","2"))assertThrows(IllegalArgumentException::class.java) {SeatComfortView.control("thrLeftSeat",true,"2",p)}
  assertThrows(IllegalArgumentException::class.java) {SeatComfortView.control("blSeat",false,"1","2")}
  assertThrows(IllegalArgumentException::class.java) {SeatComfortView.control("mSeat",true,"4","0")}
  assertThrows(IllegalArgumentException::class.java) {ConfiguredControl.validate(ConfiguredControl(title="座椅",action="seat",parameters=JSONObject().put("mSeatHeating","1").put("times",10)),"2")}
 }
 @Test fun stspNamedFeaturesRejectOtherPlatformsAndRawFields() {
  val action=STSPFeatureOptions.PREFIX+"rapid_cool"
  for(p in listOf("0","1","qq","zhiyun"))assertFalse(ConfiguredControl.allows(action,p))
  ConfiguredControl.validate(ConfiguredControl(title="降温",action=action,parameters=JSONObject().put("enabled",1)),"2")
  for(params in listOf(JSONObject().put("enabled","1"),JSONObject().put("enabled",2),JSONObject().put("enabled",1).put("code","anything")))assertThrows(IllegalArgumentException::class.java) {ConfiguredControl.validate(ConfiguredControl(title="错误",action=action,parameters=params),"2")}
  assertFalse(ConfiguredControl.allows(STSPFeatureOptions.PREFIX+"scene_control","2"))
 }
 @Test fun chargeLimitAndWelcomeNormalization() {
  val limit=STSPFeatureOptions.PREFIX+"charge_limit";ConfiguredControl.validate(ConfiguredControl(title="充电上限",action=limit,parameters=JSONObject().put("soc",80)),"2")
  assertThrows(IllegalArgumentException::class.java) {ConfiguredControl.validate(ConfiguredControl(title="充电上限",action=limit,parameters=JSONObject().put("soc",101)),"2")}
  assertTrue(STSPFeatureOptions.hint(limit).contains("立即启动充电"))
  val light=STSPFeatureOptions.PREFIX+"welcome_light";val raw=JSONObject().put("enabled",0).put("mode",2);assertFalse(STSPFeatureOptions.normalized(light,raw).has("mode"));assertTrue(raw.has("mode"))
 }
 @Test fun stspTyresPreserveZeroAndNtspWarnings() {
  val raw=JSONObject().put("lfbfPsi","2.466666").put("rhbfPsi",0).put("leftFrontTireTemperature",0)
  val t=TyreReading.from(raw,"stsp");assertEquals("2.5",t[0].pressureText("bar"));assertEquals("0.0",t[1].pressureText("bar"));assertEquals("0 ℃",t[0].temperatureText)
  val alarm=TyreReading.from(JSONObject().put("leftFrontTyrekPa",246).put("lFrontTyreCall","2"),"dtsp");assertEquals(true,alarm[0].warning);assertEquals("2.5",alarm[0].pressureText("bar"))
 }
}
