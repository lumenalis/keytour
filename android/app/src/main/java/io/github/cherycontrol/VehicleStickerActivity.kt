package io.github.cherycontrol
import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.content.Context
import android.graphics.*
import android.view.Gravity
import android.widget.*
import java.io.File

object VehicleStickers {
 fun file(c: Context,provider: String,vin: String)=File(c.filesDir,"vehicle-stickers/"+Hashing.sha256Hex((provider+":"+vin).toByteArray())+".png")
 fun load(c: Context,provider: String,vin: String)=runCatching {val p=file(c,provider,vin);if(p.length() in 1..1048576) BitmapFactory.decodeFile(p.absolutePath) else null}.getOrNull()
 fun decode(bytes: ByteArray): Bitmap {
  require(bytes.size in 1..2097152)
  val png=bytes.size>=8 && bytes.copyOfRange(0,8).contentEquals(byteArrayOf(137.toByte(),80,78,71,13,10,26,10))
  val jpeg=bytes.size>=3 && bytes[0]==255.toByte() && bytes[1]==216.toByte() && bytes[2]==255.toByte()
  require(png || jpeg)
  if(png) {var pos=8;while(pos+12<=bytes.size) {val length=java.nio.ByteBuffer.wrap(bytes,pos,4).int;require(length>=0 && length<=bytes.size-pos-12);val type=String(bytes,pos+4,4,Charsets.US_ASCII);require(type!="acTL");pos+=12+length;if(type=="IEND")break}}
  val bounds=BitmapFactory.Options().apply {inJustDecodeBounds=true};BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
  require(bounds.outWidth in 1..4096 && bounds.outHeight in 1..4096 && bounds.outMimeType in setOf("image/png","image/jpeg"))
  var sample=1;while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1024)sample*=2
  val bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply {inSampleSize=sample}) ?: error("解码失败")
  val exif=runCatching {android.media.ExifInterface(java.io.ByteArrayInputStream(bytes)).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,1)}.getOrDefault(1)
  val matrix=Matrix().apply {when(exif) {2->setScale(-1f,1f);3->setRotate(180f);4->setScale(1f,-1f);5->{setRotate(90f);postScale(-1f,1f)};6->setRotate(90f);7->{setRotate(270f);postScale(-1f,1f)};8->setRotate(270f)}}
  val oriented=Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true)
  val ratio=minOf(1f,512f/maxOf(oriented.width,oriented.height))
  return Bitmap.createScaledBitmap(oriented,(oriented.width*ratio).toInt().coerceAtLeast(1),(oriented.height*ratio).toInt().coerceAtLeast(1),true)
 }
}
class VehicleStickerActivity: Activity() {
 private val ui by lazy {UiKit(this)}
 private lateinit var vin: String
 private lateinit var provider: String
 private var message=""
 private var busy=false
 private val worker=java.util.concurrent.Executors.newSingleThreadExecutor()
 override fun onDestroy() {worker.shutdownNow();super.onDestroy()}
 override fun onCreate(state: Bundle?) {super.onCreate(state);vin=intent.getStringExtra("vin").orEmpty();provider=intent.getStringExtra("provider").orEmpty();if(!Regex("[A-HJ-NPR-Z0-9]{17}").matches(vin) || provider !in setOf("chery","jetour","qq","zhiyun")) {finish();return};render()}
 private fun defaultLabel()=if(provider=="jetour") "恢复默认山海 T2 车图" else "恢复默认车图"
 private fun changed() {getSharedPreferences("appearance",0).edit().putLong("stickerRevision",System.currentTimeMillis()).apply()}
 private fun render() {
  val body=ui.column().apply {setPadding(ui.dp(20),ui.dp(16),ui.dp(20),ui.dp(24))};val scroll=ScrollView(this).apply {setBackgroundColor(ui.bg);addView(body)};setContentView(scroll);ui.fitSystemBars(this,scroll)
  val head=ui.row();head.addView(ui.iconButton(R.drawable.ic_back,"返回") {finish()});ui.gap(head,12);head.addView(ui.text("车辆图片",23f,ui.white,true));body.addView(head);ui.space(body,20)
  ui.label(body,intent.getStringExtra("name") ?: "当前车辆",17f);ui.space(body,16)
  val preview=ui.panel(14,ui.tileSurface,18)
  preview.addView(ImageView(this).apply {scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription="车辆图片预览";val image=VehicleStickers.load(this@VehicleStickerActivity,provider,vin);if(image!=null)setImageBitmap(image) else setImageResource(StudioCarView.defaultImage(provider,ui.light))},LinearLayout.LayoutParams(-1,ui.dp(180)))
  body.addView(preview);ui.space(body,16)
  val appearance=getSharedPreferences("appearance",0)
  val photoMode=appearance.getBoolean("carStagePhotoMode",true)
  ui.label(body,"首页展示方式",14f,ui.secondary,true);ui.space(body,8)
  val modeRow=ui.row().apply {background=ui.shape(ui.tileSurface,12,ui.border);setPadding(ui.dp(4),ui.dp(4),ui.dp(4),ui.dp(4))}
  listOf(true to "照片 360°", false to "3D 车模").forEachIndexed {idx,(mode,title)->
   if(idx>0) ui.gap(modeRow,4)
   val active=photoMode==mode
   val btn=ui.text(title,14f,if(active) ui.accentText else ui.secondary,active).apply {gravity=Gravity.CENTER;minHeight=ui.dp(42);setPadding(ui.dp(8),ui.dp(8),ui.dp(8),ui.dp(8));if(active) background=ui.shape(ui.mint,9)}
   ui.interactive(btn) {appearance.edit().putBoolean("carStagePhotoMode",mode).apply();changed();render()}
   ui.weighted(modeRow,btn)
  }
  body.addView(modeRow);ui.space(body,8)
  ui.label(body,if(photoMode) "首页当前：照片 360°（默认）。显示内置山海 T2 原车图或你上传的车辆照片，可左右拖动 360° 旋转查看；照片不会随车门/车灯变化。"
  else "首页当前：3D 车模（可选）。所有车型使用内置 3D 车模，可左右拖动 360° 旋转并上下俯仰查看，车门、尾门、车窗开合与车灯会随车况联动；上传的照片仍保留用于下方预览和桌面小组件，切回「照片 360°」即可在首页查看。",12.5f,ui.secondary);ui.space(body,16)
  ui.label(body,"默认使用内置的捷途山海 T2 车图。也可以导入自己的车辆照片：支持单帧 PNG / JPEG，不超过 2 MB，宽高不超过 4096；建议横向车辆图，纯色或透明背景会自动去底。图片按最长边缩至 512 像素，每辆车独立保存在本机，不上传。",14f,ui.secondary);ui.space(body,20)
  body.addView(ui.action("从相册 / 文件选择图片",true,!busy) {startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {type="image/*";addCategory(Intent.CATEGORY_OPENABLE)},42)});ui.space(body,12)
  body.addView(ui.action(defaultLabel(),false,!busy) {VehicleStickers.file(this,provider,vin).delete();changed();message=if(provider=="jetour") "已恢复默认山海 T2 车图" else "已恢复默认车图";render()});ui.space(body,12);ui.label(body,message,14f,ui.secondary)
 }
 @Deprecated("Platform callback") override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
  super.onActivityResult(requestCode,resultCode,data);if(requestCode!=42 || resultCode!=RESULT_OK) return
  if(busy) return
  val uri=data?.data ?: return
  busy=true;message="正在读取并处理图片…";render()
  worker.execute {
  try {
   val bytes=contentResolver.openInputStream(uri)!!.use {input->val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192);while(true) {val n=input.read(buffer);if(n<0)break;require(out.size()+n<=2097152);out.write(buffer,0,n)};out.toByteArray()}
   val bitmap=VehicleStickers.decode(bytes);val out=java.io.ByteArrayOutputStream();require(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));require(out.size()<=1048576)
   if(isDestroyed || isFinishing || Thread.currentThread().isInterrupted) return@execute
   val file=VehicleStickers.file(this,provider,vin);file.parentFile!!.mkdirs();val atomic=android.util.AtomicFile(file);val stream=atomic.startWrite();try {stream.write(out.toByteArray());atomic.finishWrite(stream)}catch(e: Exception) {atomic.failWrite(stream);throw e}
   changed();message=if(getSharedPreferences("appearance",0).getBoolean("carStagePhotoMode",true)) "车辆图片已更新，返回首页即可查看 360° 旋转照片。" else "车辆图片已更新，当前首页显示 3D 车模；可在「首页展示方式」切到「照片 360°」查看。"
  } catch(_: Exception) {message="导入失败，请选择符合格式、大小和尺寸要求的单帧PNG或JPEG。"}
  runOnUiThread {if(!isDestroyed && !isFinishing) {busy=false;render()}}
  }
 }
}
