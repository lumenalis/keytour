package io.github.cheryvehiclesdk
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class EnergyTest {
    @Test fun sharedVectors() {
        val rows=JSONObject(javaClass.getResourceAsStream("/energy_vectors.json")!!.bufferedReader().use {it.readText()}).getJSONArray("cases")
        for(i in 0 until rows.length()) {
            val row=rows.getJSONObject(i);val raw=row.getJSONObject("state");val before=raw.toString()
            val actual=raw.energy.toJson();val expected=row.getJSONObject("expected")
            for(k in listOf("battery_percent","electric_range")) {
                assertEquals(row.getString("name"),expected.isNull(k),actual.isNull(k))
                if(!expected.isNull(k)) assertEquals(expected.getDouble(k),actual.getDouble(k),0.00001)
            }
            assertEquals(before,raw.toString())
        }
    }
    @Test fun validEmptyBattery() {assertEquals(0.0,JSONObject().put("electricitySurplus","0").energy.batteryPercent!!,0.0)}
}
