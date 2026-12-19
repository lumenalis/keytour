package io.github.cherycontrol

import io.github.cherycontrol.jetourble.VckProto
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 材料导入只做本地格式校验与派生，测试使用合成数据，不包含任何真实车辆材料。 */
class KeyMaterialImportTest {
    private val vin = "LTESTV0N000000001"
    private val hex64 = "11".repeat(32)
    private val hex64b = "22".repeat(32)
    private val hex64c = "33".repeat(32)

    @Test fun acceptsDirectMaterialAndKeepsScanFields() {
        val text = JSONObject()
            .put("vin", vin)
            .put("vckKey", hex64.uppercase())
            .put("df", hex64b)
            .put("eDF", hex64c)
            .put("vckinfo", "aabbccddeeff00112233")
            .put("keyId", "k1")
            .put("bleName", "abc123")
            .put("bleMac", "aa:bb:cc:dd:ee:ff")
            .toString()
        val out = KeyMaterialImport.parse(text, "")
        assertEquals(vin, out.getString("vin"))
        assertEquals(hex64, out.getString("vckKey"))
        assertEquals(hex64b, out.getString("df"))
        assertEquals(hex64c, out.getString("eDF"))
        assertEquals("aabbccddeeff00112233", out.getString("vckinfo"))
        assertEquals("ABC123", out.getString("bleName"))
        assertEquals("AA:BB:CC:DD:EE:FF", out.getString("bleMac"))
        assertEquals("k1", out.getString("keyId"))
    }

    @Test fun derivesFromOfflineKeyFieldsLocally() {
        val cloudVckinfo = "66".repeat(40)
        val text = JSONObject()
            .put("sk", hex64)
            .put("vck", hex64b)
            .put("eDF", hex64c)
            .put("cloudVckinfo", cloudVckinfo)
            .toString()
        val out = KeyMaterialImport.parse(text, vin)
        val expected = VckProto.deriveKeyMaterial(hex64, hex64b, hex64c, cloudVckinfo, vin)
        assertEquals(expected.vckKeyHex, out.getString("vckKey"))
        assertEquals(expected.dfHex, out.getString("df"))
        assertEquals(expected.eDFHex, out.getString("eDF"))
        assertEquals(expected.vckinfoHex, out.getString("vckinfo"))
        assertEquals(VckProto.buildLocalVckinfoHex(vin), out.getString("vckinfo"))
        assertFalse(out.has("bleName"))
        assertFalse(out.has("bleMac"))
    }

    @Test fun acceptsCloudPullOfflineVkResponse() {
        val cloudVckinfo = "66".repeat(40)
        val text = JSONObject()
            .put("key_id", "S_00000_fixture")
            .put("sk", hex64)
            .put("vck", hex64b)
            .put("eDF", hex64c)
            .put("vckinfo", cloudVckinfo)
            .toString()
        val out = KeyMaterialImport.parse(text, vin)
        val expected = VckProto.deriveKeyMaterial(hex64, hex64b, hex64c, cloudVckinfo, vin)
        assertEquals(vin, out.getString("vin"))
        assertEquals(expected.vckKeyHex, out.getString("vckKey"))
        assertEquals(expected.dfHex, out.getString("df"))
        assertEquals(hex64c, out.getString("eDF"))
        assertEquals(expected.vckinfoHex, out.getString("vckinfo"))
        assertEquals("S_00000_fixture", out.getString("keyId"))
    }

    @Test fun rejectsInvalidInputWithoutEchoingSecrets() {
        val cases = listOf(
            "" to "JSON",
            "not-json" to "JSON",
            JSONObject().put("vin", "BADVIN").put("vckKey", hex64).put("df", hex64b).put("eDF", hex64c).put("vckinfo", "aabbccddeeff00112233").toString() to "VIN",
            JSONObject().put("vin", vin).put("vckKey", "zz").put("df", hex64b).put("eDF", hex64c).put("vckinfo", "aabbccddeeff00112233").toString() to "vckKey",
            JSONObject().put("vin", vin).put("vckKey", hex64).put("df", hex64b).put("eDF", hex64c).put("vckinfo", "aabbccddeeff00112233").put("bleMac", "not-a-mac").toString() to "bleMac",
            JSONObject().put("vin", vin).put("sk", "12").put("vck", hex64b).put("eDF", hex64c).put("cloudVckinfo", "aabb").toString() to "sk"
        )
        for ((text, keyword) in cases) {
            val error = runCatching { KeyMaterialImport.parse(text, "") }.exceptionOrNull()
            assertTrue("expected error for $keyword", error is IllegalArgumentException)
            assertTrue("message should mention $keyword: ${error?.message}", error!!.message.orEmpty().contains(keyword))
            assertFalse(error.message.orEmpty().contains(hex64))
            assertFalse(error.message.orEmpty().contains(hex64b))
        }
    }
}
