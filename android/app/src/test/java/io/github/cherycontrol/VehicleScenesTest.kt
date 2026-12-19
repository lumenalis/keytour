package io.github.cherycontrol
import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
class VehicleScenesTest {
 @Test fun preservesOrderedStepsAndTemperature() {val s=VehicleScene(name="上班",steps=listOf(SceneStep.UNLOCK,SceneStep.AIR_ON,SceneStep.LOCK),temperature=26);assertEquals(s,VehicleScene.parse(s.json()));assertTrue(s.summary().contains("26℃"))}
 @Test fun rejectsUnknownCommandsAndBadTemperature() {for(j in listOf(VehicleScene.defaults()[0].json().put("temperature",31),VehicleScene.defaults()[0].json().put("steps",org.json.JSONArray().put("rawNetworkRequest")))) {assertTrue(runCatching {VehicleScene.parse(j)}.isFailure)}}
 @Test fun seatParametersRespectPlatform() {assertFalse(SceneStep.HEAT.configured("2").parameters.has("times"));assertEquals("1",SceneStep.VENT_SEAT.configured("0").parameters.getString("mSeatAiry"));assertFalse(SceneStep.DEFROST.allows(JSONObject().put("platform","1")));assertFalse(SceneStep.HEAT.allows(JSONObject().put("platform","zhiyun")))}
 @Test fun uncertainResultStopsRemainingCommands() {val sent=mutableListOf<SceneStep>();assertTrue(runCatching {SceneSequence.run(listOf(SceneStep.CLOSE,SceneStep.LOCK),{true}) {_,step->sent.add(step);false}}.isFailure);assertEquals(listOf(SceneStep.CLOSE),sent)}
 @Test fun cancellationAndVehicleChangeStopNextStep() {var active=true;val sent=mutableListOf<SceneStep>();assertTrue(runCatching {SceneSequence.run(listOf(SceneStep.CLOSE,SceneStep.LOCK),{active}) {_,step->sent.add(step);active=false;true}}.isFailure);assertEquals(1,sent.size)}
}
