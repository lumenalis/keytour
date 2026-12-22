package io.github.cherycontrol

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleScenesTest {
    private fun jetourCar()=JSONObject().put("vin","TSTVIN00000000001").put("platform","2")
        .put("_provider","jetour").put("_jetourPlatform","2").put("powertrain","fuel")
    private val stsp=VehiclePermissionProfile(stspFeatures=true)

    @Test fun legacyOrderedStepsAndTemperatureMigrateToActions() {
        val old=JSONObject().put("id","scene-1").put("name","上班").put("temperature",26)
            .put("steps",JSONArray().put("UNLOCK").put("AIR_ON").put("LOCK"))
        val s=VehicleScene.parse(old)
        assertEquals(listOf("basic:UNLOCK","basic:AIR_ON","basic:LOCK"),s.steps.map {it.action})
        assertEquals("26",s.steps[1].parameters.optString("temperature"))
        assertTrue(s.summary().contains("26℃"))
        val round=VehicleScene.parse(s.json())
        assertEquals(s.id,round.id);assertEquals(s.name,round.name)
        assertEquals(s.steps.map {it.action},round.steps.map {it.action})
        assertEquals(s.steps[1].parameters.optString("temperature"),round.steps[1].parameters.optString("temperature"))
    }

    @Test fun rejectsUnknownCommandsAndBadTemperature() {
        val base=VehicleScene.defaults()[0].json()
        assertTrue(runCatching {VehicleScene.parse(JSONObject(base.toString()).put("temperature",31))}.isFailure)
        val legacy=JSONObject().put("id","s").put("name","bad").put("steps",JSONArray().put("rawNetworkRequest"))
        assertTrue(runCatching {VehicleScene.parse(legacy)}.isFailure)
        val newStyle=JSONObject().put("id","s").put("name","bad").put("steps",JSONArray().put(JSONObject().put("action","page:climate").put("title","空调设置")))
        assertTrue("页面入口不能进入组合",runCatching {VehicleScene.parse(newStyle)}.isFailure)
        val toggled=JSONObject().put("id","s").put("name","bad").put("steps",JSONArray().put(JSONObject().put("action","toggle:LOCK").put("title","车锁开关")))
        assertTrue("智能开关须先核对车况，不能进入组合",runCatching {VehicleScene.parse(toggled)}.isFailure)
        val tooMany=JSONArray();repeat(13){tooMany.put(JSONObject().put("action","basic:LOCK").put("title","锁车"))}
        assertTrue(runCatching {VehicleScene.parse(JSONObject().put("id","s").put("name","long").put("steps",tooMany))}.isFailure)
    }

    @Test fun seatParametersRespectPlatform() {
        val heat=SceneStep("seat","主驾座椅加热 · 低档",JSONObject().put("mSeatHeating","1"))
        assertFalse(heat.resolved("2").parameters.has("times"))
        assertEquals(10,heat.resolved("0").parameters.getInt("times"))
        assertEquals("1",heat.resolved("0").parameters.getString("mSeatHeating"))
        val vent=SceneStep("seat","主驾座椅通风 · 低档",JSONObject().put("mSeatAiry","1"))
        assertEquals("1",vent.resolved("0").parameters.getString("mSeatAiry"))
        val defrost=SceneStep("front_windshield","前挡除霜 · 10分钟",JSONObject().put("frontWindshieldHeat","1").put("times",10))
        assertFalse(defrost.allows(JSONObject().put("platform","1")))
        assertFalse(heat.allows(JSONObject().put("platform","zhiyun")))
        val withTimes=SceneStep("seat","主驾座椅加热",JSONObject().put("mSeatHeating","1").put("times",10))
        assertFalse("迁移到 STSP 时自动去掉时长",withTimes.resolved("2").parameters.has("times"))
    }

    @Test fun stepsCarryOwnParametersAndTemperature() {
        val scene=VehicleScene(name="分区温度",steps=listOf(
            SceneStep("basic:AIR_ON","空调 18℃",JSONObject().put("temperature","18")),
            SceneStep("seat","主驾座椅加热 · 高档",JSONObject().put("mSeatHeating","3")),
            SceneStep("basic:AIR_ON","空调 26℃",JSONObject().put("temperature","26"))
        ))
        val round=VehicleScene.parse(scene.json())
        assertEquals(listOf("18","26"),round.steps.filter {it.action=="basic:AIR_ON"}.map {it.parameters.optString("temperature")})
        assertFalse(round.json().has("temperature"))
        assertEquals(2,round.summary().split("℃").size-1)
        for(s in round.steps) assertTrue(SceneCatalog.validate(s,"2")==null)
    }

    @Test fun scenesWithoutAirOnNeedNoTemperature() {
        val scene=VehicleScene(name="离车上锁",steps=listOf(SceneStep("basic:CLOSE","关窗"),SceneStep("basic:LOCK","锁车")))
        val parsed=VehicleScene.parse(scene.json())
        assertFalse(parsed.summary().contains("℃"))
        assertTrue(SceneCatalog.validate(parsed.steps[0],"2")==null)
        val legacyNoTemp=JSONObject().put("id","s").put("name","离车").put("steps",JSONArray().put("CLOSE").put("LOCK"))
        assertEquals(listOf("关窗","锁车"),VehicleScene.parse(legacyNoTemp).steps.map {it.title})
    }

    @Test fun uncertainResultStopsRemainingCommands() {
        val a=SceneStep("basic:CLOSE","关窗");val b=SceneStep("basic:LOCK","锁车")
        val sent=mutableListOf<SceneStep>()
        assertTrue(runCatching {SceneSequence.run(listOf(a,b),{true}) {_,step->sent.add(step);false}}.isFailure)
        assertEquals(listOf(a),sent)
    }

    @Test fun cancellationAndVehicleChangeStopNextStep() {
        var active=true;val sent=mutableListOf<SceneStep>()
        val a=SceneStep("basic:CLOSE","关窗");val b=SceneStep("basic:LOCK","锁车")
        assertTrue(runCatching {SceneSequence.run(listOf(a,b),{active}) {_,step->sent.add(step);active=false;true}}.isFailure)
        assertEquals(1,sent.size)
    }

    @Test fun catalogFiltersOutPageAndToggleAndValidatesParams() {
        val choices=SceneCatalog.choices(jetourCar(),"2",stsp)
        val actions=choices.map {it.action}
        assertFalse(actions.any {it.startsWith("page:")||it.startsWith("toggle:")})
        assertTrue("basic:LOCK" in actions)
        assertTrue("stspFeature:rapid_cool" in actions)
        assertTrue("seat" in actions)
        assertTrue("basic:AIR_ON" in actions)
        assertTrue(choices.first {it.action=="basic:AIR_ON"}.needsSetup)
        assertTrue(SceneCatalog.validate(SceneStep("basic:AIR_ON","空调 24℃",JSONObject().put("temperature","24")),"2")==null)
        assertTrue(SceneCatalog.validate(SceneStep("basic:AIR_ON","空调 31℃",JSONObject().put("temperature","31")),"2")!=null)
        val rapid=SceneStep("stspFeature:rapid_cool","快速降温",JSONObject().put("enabled",1))
        assertTrue(SceneCatalog.validate(rapid,"2")==null)
        assertTrue(SceneCatalog.validate(SceneStep("seat","座椅",JSONObject()),"2")!=null)
        assertFalse(SceneCatalog.isSceneAction("page:climate"))
        assertFalse(SceneCatalog.isSceneAction(ConfiguredControl.QQ_CHARGE_PAGE))
    }

    @Test fun warningsAndDangerLabelsCoverConflicts() {
        val steps=listOf(
            SceneStep("basic:UNLOCK","解锁"),
            SceneStep("basic:OPEN","开窗"),
            SceneStep("basic:CLOSE","关窗"),
            SceneStep("basic:LOCK","锁车"),
            SceneStep("basic:AIR_ON","空调 26℃",JSONObject().put("temperature","26")),
            SceneStep("basic:AIR_OFF","关闭空调")
        )
        val danger=SceneCatalog.dangerLabels(steps)
        assertTrue("解锁" in danger);assertTrue("开窗" in danger)
        val warns=SceneCatalog.warnings(steps)
        assertTrue(warns.any {it.contains("开窗与关窗")})
        assertTrue(warns.any {it.contains("锁车与解锁")})
        assertTrue(warns.any {it.contains("空调")})
        val seatWarn=SceneCatalog.warnings(listOf(
            SceneStep("seat","主驾加热",JSONObject().put("mSeatHeating","1")),
            SceneStep("seat","主驾通风",JSONObject().put("mSeatAiry","2"))
        ))
        assertTrue(seatWarn.any {it.contains("加热与通风")})
        val steerWarn=SceneCatalog.warnings(listOf(
            SceneStep("steering_wheel_control","方向盘加热",JSONObject().put("controlType","1")),
            SceneStep("steering_wheel_control","关闭方向盘加热",JSONObject().put("controlType","0"))
        ))
        assertTrue(steerWarn.any {it.contains("方向盘加热")})
    }
}
