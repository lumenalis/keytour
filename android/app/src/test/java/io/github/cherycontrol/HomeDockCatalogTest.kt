package io.github.cherycontrol

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDockCatalogTest {
    private fun jetour(powertrain: String="fuel")=JSONObject()
        .put("vin","TSTVIN00000000001").put("platform","2")
        .put("_provider","jetour").put("_jetourPlatform","2").put("powertrain",powertrain)

    private val stsp=VehiclePermissionProfile(stspFeatures=true)

    @Test fun stspCarOffersPagesBasicsToggleAndJetourFeatures() {
        val choices=HomeDockCatalog.choices(jetour(),"2",stsp)
        val actions=choices.map {it.action}
        for(page in listOf(HomeDock.PAGE_CLIMATE,HomeDock.PAGE_SUNROOF,HomeDock.PAGE_TAILGATE,HomeDock.PAGE_LOCATION,HomeDock.PAGE_CONTROLS)) assertTrue("$page 应可选",page in actions)
        assertTrue("basic:LOCK" in actions)
        assertTrue("basic:START" in actions)
        assertTrue("basic:VENT" in actions)
        assertTrue("toggle:LOCK" in actions)
        assertFalse("STSP 不支持空调智能开关","toggle:AIR" in actions)
        val rapid=choices.first {it.action=="stspFeature:rapid_cool"}
        assertTrue(rapid.needsSetup)
        assertEquals("快速降温",rapid.title)
        val inspection=choices.first {it.action=="stspFeature:vehicle_inspection"}
        assertFalse(inspection.needsSetup)
        assertTrue(choices.any {it.action=="stspFeature:charge_limit"} && choices.first {it.action=="stspFeature:charge_limit"}.needsSetup)
        for(action in listOf("seat","sunroof","window","tailgate")) assertTrue("$action 应可选",action in actions)
        val airs=choices.filter {it.action=="basic:AIR_ON"}
        assertEquals("STSP 只提供一个带温度的空调入口",1,airs.size)
        assertTrue(airs[0].needsSetup)
        assertEquals("24",airs[0].parameters.optString("temperature"))
        assertFalse("不带温度的独立空调开关不应重复出现","air" in actions)
        assertFalse("发动机启停走基础动作，不再重复配置","engine" in actions)
        assertFalse("燃油车不提供充电启停","charge_start_stop_control" in actions)
        assertFalse("未开放权限时不应出现天窗",HomeDockCatalog.choices(jetour(),"2",VehiclePermissionProfile(stspFeatures=true,sunroof=false,tailgateOpen=false,tailgateClose=false)).any {it.action=="sunroof"||it.action==HomeDock.PAGE_SUNROOF||it.action=="tailgate"})
    }

    @Test fun electricCarDropsEngineAndAddsCharging() {
        val ev=jetour("electric")
        val actions=HomeDockCatalog.choices(ev,"2",stsp).map {it.action}
        assertFalse("basic:START" in actions)
        assertFalse("basic:STOP" in actions)
        assertFalse("engine" in actions)
        assertFalse("toggle:ENGINE" in actions)
        assertTrue("charge_start_stop_control" in actions)
    }

    @Test fun hybridOffersBothEngineAndCharging() {
        val actions=HomeDockCatalog.choices(jetour("hybrid"),"2",stsp).map {it.action}
        assertTrue("basic:START" in actions)
        assertTrue("basic:STOP" in actions)
        assertTrue("charge_start_stop_control" in actions)
        assertFalse("engine" in actions)
    }

    @Test fun carWithoutStspFeaturesGetsNoJetourFeatureChoices() {
        val actions=HomeDockCatalog.choices(jetour(),"2",VehiclePermissionProfile()).map {it.action}
        assertFalse(actions.any {it.startsWith(STSPFeatureOptions.PREFIX)})
        assertTrue("basic:LOCK" in actions)
    }

    @Test fun defaultParametersOfEverySetupChoiceValidateForStsp() {
        val car=jetour()
        val choices=HomeDockCatalog.choices(car,"2",stsp).filter {it.needsSetup}
        assertTrue(choices.size>=20)
        for(c in choices) {
            if(c.action=="seat") continue
            val fields=HomeDockCatalog.setupFields(c,car)
            assertTrue("${c.action} 应有参数字段",fields.isNotEmpty())
            val params=HomeDockCatalog.buildParams(c.action,fields,fields.map {it.defaultIndex})
            val title=HomeDockCatalog.suggestTitle(c,params)
            assertTrue(title.isNotBlank() && title.length<=10)
            val problem=HomeDockCatalog.validateChoice(c.action,title,params,"2")
            assertTrue("${c.action} 默认参数校验失败：$problem params=$params",problem==null)
        }
    }

    @Test fun everySeatCombinationValidatesAndTitles() {
        for(mode in HomeDockCatalog.seatModes.indices) for(place in HomeDockCatalog.seatPlaces.indices) for(gear in HomeDockCatalog.seatGears.indices) {
            val params=HomeDockCatalog.seatParams(mode,place,gear)
            val title=HomeDockCatalog.suggestTitle(HomeDockCatalog.Choice("seat","座椅",HomeDockCatalog.G_CLIMATE),params)
            assertTrue(title.length<=10)
            ConfiguredControl.validate(ConfiguredControl(title=title,action="seat",parameters=params),"2")
        }
        assertEquals("主驾座椅加热",HomeDockCatalog.suggestTitle(HomeDockCatalog.Choice("seat","座椅",HomeDockCatalog.G_CLIMATE),HomeDockCatalog.seatParams(0,0,1)))
        assertEquals("副驾座椅通风",HomeDockCatalog.suggestTitle(HomeDockCatalog.Choice("seat","座椅",HomeDockCatalog.G_CLIMATE),HomeDockCatalog.seatParams(1,1,2)))
        assertEquals("关闭主驾加热",HomeDockCatalog.suggestTitle(HomeDockCatalog.Choice("seat","座椅",HomeDockCatalog.G_CLIMATE),HomeDockCatalog.seatParams(0,0,0)))
    }

    @Test fun suggestedTitlesFollowSelectedParameters() {
        val air=HomeDockCatalog.Choice("basic:AIR_ON","空调（设温度）",HomeDockCatalog.G_CLIMATE)
        assertEquals("空调 24°",HomeDockCatalog.suggestTitle(air,JSONObject().put("temperature","24")))
        assertEquals("开启空调",HomeDockCatalog.suggestTitle(air,JSONObject()))
        val rapid=HomeDockCatalog.Choice("stspFeature:rapid_cool","快速降温",HomeDockCatalog.G_JETOUR)
        assertEquals("快速降温",HomeDockCatalog.suggestTitle(rapid,JSONObject().put("enabled",1L)))
        assertEquals("关闭快速降温",HomeDockCatalog.suggestTitle(rapid,JSONObject().put("enabled",0L)))
        val flap=HomeDockCatalog.Choice("stspFeature:charging_flap","充电口盖",HomeDockCatalog.G_JETOUR)
        assertEquals("打开充电口盖",HomeDockCatalog.suggestTitle(flap,JSONObject().put("enabled",1L)))
        assertEquals("关闭充电口盖",HomeDockCatalog.suggestTitle(flap,JSONObject().put("enabled",0L)))
        val limit=HomeDockCatalog.Choice("stspFeature:charge_limit","充电上限",HomeDockCatalog.G_JETOUR)
        assertEquals("充电上限 80%",HomeDockCatalog.suggestTitle(limit,JSONObject().put("soc",80L)))
        val window=HomeDockCatalog.Choice("window","车窗",HomeDockCatalog.G_BODY)
        assertEquals("关车窗",HomeDockCatalog.suggestTitle(window,JSONObject().put("controlType","0")))
        assertEquals("开窗",HomeDockCatalog.suggestTitle(window,JSONObject().put("controlType","1")))
        assertEquals("车窗通风",HomeDockCatalog.suggestTitle(window,JSONObject().put("controlType","2")))
    }

    @Test fun welcomeLightDropsModeWhenOffAndRequiresItWhenOn() {
        val car=jetour()
        val welcome=HomeDockCatalog.Choice("stspFeature:welcome_light","迎宾灯效",HomeDockCatalog.G_JETOUR)
        val fields=HomeDockCatalog.setupFields(welcome,car)
        assertEquals(listOf("enabled","mode"),fields.map {it.key})
        assertEquals("1",fields[1].values[fields[1].defaultIndex])
        val on=HomeDockCatalog.buildParams(welcome.action,fields,fields.map {it.defaultIndex})
        assertTrue(on.get("enabled") is Number && on.get("mode") is Number)
        ConfiguredControl.validate(ConfiguredControl(title="迎宾灯效",action="stspFeature:welcome_light",parameters=on),"2")
        val off=HomeDockCatalog.buildParams(welcome.action,fields,listOf(fields[0].values.indexOf("0"),0))
        assertFalse("关闭时不应携带灯效方案",off.has("mode"))
        assertEquals("关闭迎宾灯效",HomeDockCatalog.suggestTitle(welcome,off))
        ConfiguredControl.validate(ConfiguredControl(title="关闭迎宾灯效",action="stspFeature:welcome_light",parameters=off),"2")
    }

    @Test fun steeringWheelHeatingOfferedWithOnOffAndOptionalLevel() {
        val car=jetour()
        val choices=HomeDockCatalog.choices(car,"2",stsp)
        val wheel=choices.firstOrNull {it.action=="steering_wheel_control"}
        assertTrue("首页按钮与组合应可选方向盘加热",wheel!=null)
        wheel!!
        assertEquals("方向盘加热",wheel.title)
        assertTrue(wheel.needsSetup)
        assertEquals("1",wheel.parameters.optString("controlType"))
        val fields=HomeDockCatalog.setupFields(wheel,car)
        assertEquals(listOf("controlType","level"),fields.map {it.key})
        assertEquals("1",fields[0].values[fields[0].defaultIndex])
        assertEquals("",fields[1].values[fields[1].defaultIndex])
        val on=HomeDockCatalog.buildParams(wheel.action,fields,fields.map {it.defaultIndex})
        assertEquals("1",on.getString("controlType"))
        assertFalse("默认不携带档位",on.has("level"))
        assertEquals("方向盘加热",HomeDockCatalog.suggestTitle(wheel,on))
        assertTrue(HomeDockCatalog.validateChoice(wheel.action,"方向盘加热",on,"2")==null)
        val geared=HomeDockCatalog.buildParams(wheel.action,fields,listOf(fields[0].defaultIndex,fields[1].values.indexOf("2")))
        assertEquals(2L,geared.get("level"))
        assertEquals("方向盘加热·2档",HomeDockCatalog.suggestTitle(wheel,geared))
        assertTrue(HomeDockCatalog.validateChoice(wheel.action,"方向盘加热·2档",geared,"2")==null)
        val off=HomeDockCatalog.buildParams(wheel.action,fields,listOf(fields[0].values.indexOf("0"),0))
        assertFalse(off.has("level"))
        assertEquals("关闭方向盘加热",HomeDockCatalog.suggestTitle(wheel,off))
        assertTrue(HomeDockCatalog.validateChoice(wheel.action,"关闭方向盘加热",off,"2")==null)
        assertTrue("场景选择器同样可选",SceneCatalog.choices(car,"2",stsp).any {it.action=="steering_wheel_control"})
        assertTrue("场景步骤参数校验通过",SceneCatalog.validate(SceneStep("steering_wheel_control","方向盘加热",on),"2")==null)
        val ntsp=jetour().put("_jetourPlatform","0")
        assertFalse("NTSP 老平台不提供",HomeDockCatalog.choices(ntsp,"2",stsp).any {it.action=="steering_wheel_control"})
    }
}
