package io.github.cherycontrol
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
class JetourModelCodeTest {
 private val vin="LVVTEST0000000001"
 @Test fun validListCodeAvoidsPermissionsQuery() {assertEquals("F26",JetourModelCode.resolve(vin,JSONObject().put("vin",vin).put("modelCode"," F26 ")) {error("Must not query")})}
 @Test fun missingOrInvalidCodeQueriesPermissionsOnce() {for(value in listOf<Any>("", "  ", "unknown", "UNKNOWN", "0", "65535", "0xFFFF", "null", true, JSONObject.NULL)) {var calls=0;val code=JetourModelCode.resolve(vin,JSONObject().put("vin",vin).put("modelCode",value)) {calls++;JSONObject().put("vin",vin).put("modelCode","F26")};assertEquals("F26",code);assertEquals(1,calls)}}
 @Test fun numericCodeIsAcceptedAsText() {assertEquals("12",JetourModelCode.parse(JSONObject().put("modelCode",12)));assertEquals("3456789012",JetourModelCode.parse(JSONObject().put("modelCode",3456789012L)))}
 @Test fun printableAsciiCodeIsAccepted() {for(v in listOf("T1JPHEV-FL1","a/b","Veh+9#x","x".repeat(128),"a b","T1P PHEV"))assertEquals(v,JetourModelCode.parse(JSONObject().put("modelCode",v)))}
 @Test fun invalidValuesRemainRejected() {for(v in listOf<Any>("x".repeat(129),"\n","  \t ","unknown","0","65535","0xffff","null","",true,JSONObject.NULL))assertNull(JetourModelCode.parse(JSONObject().put("modelCode",v)))}
 @Test fun shanhaiL9PermissionsCodeWithSpaceIsResolved() {var calls=0;val code=JetourModelCode.resolve(vin,JSONObject().put("vin",vin)) {calls++;JSONObject().put("vin",vin).put("modelCode","T1P PHEV")};assertEquals("T1P PHEV",code);assertEquals(1,calls)}
 @Test fun numericListCodeAvoidsPermissionsQuery() {var calls=0;assertEquals("3107",JetourModelCode.resolve(vin,JSONObject().put("vin",vin).put("modelCode",3107)) {calls++;error("Must not query")});assertEquals(0,calls)}
 @Test fun bothSourcesMissingStops() {assertTrue(runCatching {JetourModelCode.resolve(vin,JSONObject().put("vin",vin)) {JSONObject()}}.isFailure)}
 @Test fun wrongVehicleStops() {assertTrue(runCatching {JetourModelCode.resolve(vin,JSONObject().put("vin","OTHER").put("modelCode","F26")) {error("No query")}}.isFailure);assertTrue(runCatching {JetourModelCode.resolve(vin,JSONObject().put("vin",vin)) {JSONObject().put("vin","OTHER").put("modelCode","F26")}}.isFailure)}
 @Test fun permissionsFailureIsNotHiddenOrRetried() {var calls=0;assertTrue(runCatching {JetourModelCode.resolve(vin,JSONObject().put("vin",vin)) {calls++;error("query failed")}}.isFailure);assertEquals(1,calls)}
}
