package io.github.cherycontrol
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
class WidgetCustomizationTest {
 private fun chunk(name: String,data: ByteArray): ByteArray {val out=ByteArrayOutputStream();DataOutputStream(out).use {it.writeInt(data.size);val type=name.toByteArray(Charsets.US_ASCII);it.write(type);it.write(data);it.writeInt(CRC32().apply {update(type);update(data)}.value.toInt())};return out.toByteArray()}
 private fun png(width: Int=1,height: Int=1,animated: Boolean=false): ByteArray {
  val h=ByteArrayOutputStream();DataOutputStream(h).use {it.writeInt(width);it.writeInt(height);it.write(byteArrayOf(8,6,0,0,0))}
  val pixels=ByteArrayOutputStream();DeflaterOutputStream(pixels).use {it.write(byteArrayOf(0,0,0,0,0))}
  return byteArrayOf(137.toByte(),80,78,71,13,10,26,10)+chunk("IHDR",h.toByteArray())+(if(animated) chunk("acTL",ByteArray(8)) else byteArrayOf())+chunk("IDAT",pixels.toByteArray())+chunk("IEND",byteArrayOf())
 }
 @Test fun portableCodesRetainOrderAndDeduplicate() {assertEquals(listOf("receipt","lock","airOn","refresh"),WidgetCustomization.parse("receipt,lock,airOn,refresh,lock","small"));assertEquals(listOf("toggleEngine","toggleLock"),WidgetCustomization.parse("toggleEngine,toggleLock","small"))}
 @Test fun invalidOrOversizedCodesNeverRestoreUnexpectedButtons() {for(c in listOf("lock,http://evil","lock,"+"x".repeat(600),"lock,unlock,airOn,airOff,refresh")) assertThrows(IllegalArgumentException::class.java) {WidgetCustomization.parse(c,"small")};assertEquals(emptyList<String>(),WidgetCustomization.parse("-","full"));assertEquals(14,WidgetCustomization.capacity("full"));assertEquals(8,WidgetCustomization.capacity("wide"))}
 @Test fun allPortableIosActionsHaveExplicitSupportedRouting() {assertEquals(14,WidgetCustomization.explicit.size);assertTrue(WidgetCustomization.explicit.values.all {it in WidgetEngine.operations});assertEquals(listOf("windowClose","refresh"),WidgetCustomization.parse("windowClose,refresh","small"))}
 @Test fun pngCodeRoundTripsWithoutPathsOrNetwork() {val bytes=png();val code=WidgetPngCode.encode(bytes);assertTrue(code.startsWith("chery-png:"));assertArrayEquals(bytes,WidgetPngCode.decode(code));assertNull(WidgetPngCode.decode("https://example.com/test.png"));assertNull(WidgetPngCode.decode("file:///private/image.png"))}
 @Test fun pngRejectsAnimationCorruptionTruncationAndExcessDimensions() {assertNull(WidgetPngCode.dimensions(png(animated=true),1024));assertNull(WidgetPngCode.dimensions(png(1025),1024));assertNull(WidgetPngCode.decode("chery-png:invalid!"));val corrupted=png().apply {this[30]=0};assertNull(WidgetPngCode.dimensions(corrupted,1024));assertNull(WidgetPngCode.dimensions(png().dropLast(1).toByteArray(),1024));assertNull(WidgetPngCode.dimensions(png()+byteArrayOf(1),1024));assertNull(WidgetPngCode.decode("chery-png:"+"A".repeat(17000)))}
 @Test fun jetourHidesTogglesWithoutStateEvidence() {
  assertFalse(WidgetCustomization.available("toggleAir","jetour"));assertFalse(WidgetCustomization.available("toggleEngine","jetour"))
  assertTrue(WidgetCustomization.available("toggleLock","jetour"));assertTrue(WidgetCustomization.available("airOn","jetour"));assertTrue(WidgetCustomization.available("refresh","jetour"))
  val defaults=WidgetCustomization.defaults("full").filter {WidgetCustomization.available(it,"jetour")}
  assertEquals(listOf("toggleLock","findCar","windowVent","windowClose"),defaults)
 }
 @Test fun customizationPersistsAndSurvivesSiblingSync() {val source=WidgetRecord(1,"r1","t1","LVTDEMA1234567890","car","account",snapshot=JSONObject().put("engineState","1"));val customized=source.copy(id=2,revision="r2",token="t2",layoutCode="receipt,lock",sticker="custom",stickerCode=WidgetPngCode.encode(png()),temperature=29);val roundTrip=WidgetRecord.parse(customized.json());assertEquals(customized.layoutCode,roundTrip.layoutCode);val synced=WidgetStateSync.sibling(roundTrip,source)!!;assertEquals(customized.stickerCode,synced.stickerCode);assertEquals("receipt,lock",synced.layoutCode);assertEquals(29,synced.temperature)}
}
