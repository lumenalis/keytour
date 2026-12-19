package io.github.cherycontrol
import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.*
import org.junit.Test
class VehicleStickerIntegrationTest {
 private fun bytes(bitmap: Bitmap,format: Bitmap.CompressFormat=Bitmap.CompressFormat.PNG)=java.io.ByteArrayOutputStream().also {bitmap.compress(format,100,it)}.toByteArray()
 @Test fun importsActualBytesPreservesRatioAndTransparencyAndBounds() {
  val input=Bitmap.createBitmap(1280,640,Bitmap.Config.ARGB_8888)
  input.setPixel(640,320,Color.RED)
  val result=VehicleStickers.decode(bytes(input));assertEquals(512,result.width);assertEquals(256,result.height);assertEquals(0,Color.alpha(result.getPixel(0,0)))
  assertTrue(VehicleStickers.decode(bytes(input,Bitmap.CompressFormat.JPEG)).width<=512)
  assertThrows(IllegalArgumentException::class.java) {VehicleStickers.decode(ByteArray(2097153))}
  assertThrows(IllegalArgumentException::class.java) {VehicleStickers.decode("not an image".toByteArray())}
  assertThrows(IllegalArgumentException::class.java) {VehicleStickers.decode(bytes(Bitmap.createBitmap(4097,1,Bitmap.Config.ARGB_8888)))}
 }
 @Test fun importerSavesPerVehicleAndKeepsOldImageOnInvalidInput() {
  val inst=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation();val c=inst.targetContext
  val vin="LZZZZZZZZZZZZZZZZ";val file=VehicleStickers.file(c,"chery",vin);val previous=file.takeIf {it.exists()}?.readBytes()
  val input=java.io.File(c.cacheDir,"sticker-synthetic.png");input.writeBytes(bytes(Bitmap.createBitmap(320,160,Bitmap.Config.ARGB_8888)))
  val activity=inst.startActivitySync(android.content.Intent(c,VehicleStickerActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("vin",vin).putExtra("provider","chery").putExtra("name","合成测试车")) as VehicleStickerActivity
  val callback=VehicleStickerActivity::class.java.getDeclaredMethod("onActivityResult",Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,android.content.Intent::class.java).apply {isAccessible=true}
  fun waitDone() {val end=System.currentTimeMillis()+5000;while(System.currentTimeMillis()<end) {var done=false;inst.runOnMainSync {done=VehicleStickerActivity::class.java.getDeclaredField("busy").apply {isAccessible=true}.get(activity)==false};if(done)return;Thread.sleep(20)};fail("Import did not complete")}
  try {
   inst.runOnMainSync {callback.invoke(activity,42,android.app.Activity.RESULT_OK,android.content.Intent().setData(android.net.Uri.fromFile(input)))}
   waitDone();assertEquals(320,VehicleStickers.load(c,"chery",vin)!!.width);assertNull(VehicleStickers.load(c,"qq",vin));val saved=file.readBytes()
   input.writeBytes(ByteArray(2097153));inst.runOnMainSync {callback.invoke(activity,42,android.app.Activity.RESULT_OK,android.content.Intent().setData(android.net.Uri.fromFile(input)))}
   waitDone();assertArrayEquals(saved,file.readBytes())
   fun find(v: android.view.View): android.view.View? {if(v is android.widget.TextView && v.text.toString()=="恢复默认车图") return v;if(v is android.view.ViewGroup) for(n in 0 until v.childCount) find(v.getChildAt(n))?.let {return it};return null}
   inst.runOnMainSync {find(activity.window.decorView)!!.performClick()};assertFalse(file.exists())
  } finally {inst.runOnMainSync {activity.finish()};input.delete();if(previous!=null) {file.parentFile!!.mkdirs();file.writeBytes(previous)} else file.delete()}
 }

}
