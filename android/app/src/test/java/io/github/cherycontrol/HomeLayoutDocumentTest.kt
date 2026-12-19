package io.github.cherycontrol
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
class HomeLayoutDocumentTest {
 @Test fun roundTripAndPreviewNeverBecomesRuntimeState() {val blocks=listOf(HomeBlock(kind="sticker",tags=listOf(HomeTag(source="fuel"))));val raw=HomeLayoutDocument.encode(blocks,HomeStyle(),mapOf("sticker" to "贴纸"),mapOf("fuel" to "油量"),mapOf("fuel" to "76 %"));val doc=HomeLayoutDocument.decode(raw.toByteArray());assertEquals(blocks,doc.blocks);assertEquals(HomeStyle(),doc.page);assertFalse(JSONObject(raw).has("scope"));assertTrue(raw.contains("76 %"))}
 @Test fun rejectForeignAndOversizedFiles() {val good=JSONObject(HomeLayoutDocument.encode(emptyList(),HomeStyle(),emptyMap(),emptyMap(),emptyMap()));for(j in listOf(JSONObject(good.toString()).put("platform","ios"),JSONObject(good.toString()).put("schema_version",2),JSONObject(good.toString()).put("format","wrong")))assertThrows(IllegalArgumentException::class.java) {HomeLayoutDocument.decode(j.toString().toByteArray())};assertThrows(IllegalArgumentException::class.java) {HomeLayoutDocument.decode(ByteArray(HomeLayoutDocument.LIMIT+1))}}
 @Test fun credentialAndLocationFieldsExcludedFromSnapshot() {for(k in listOf("raw:accessToken","raw:password","raw:latitude","raw:vin","raw:mobile"))assertFalse(HomeLayoutDocument.previewFieldAllowed(k));assertTrue(HomeLayoutDocument.previewFieldAllowed("fuel"));assertTrue(HomeLayoutDocument.previewFieldAllowed("raw:drivingState"));assertTrue(HomeLayoutDocument.previewFieldAllowed("vin"))}
}
