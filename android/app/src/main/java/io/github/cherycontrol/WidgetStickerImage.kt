package io.github.cherycontrol
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import java.io.ByteArrayOutputStream

object WidgetStickerImage {
 fun importPng(input: ByteArray): String {
  require(input.size<=WidgetPngCode.maxInput && WidgetPngCode.dimensions(input,1024)!=null) {"请选择不超过 512 KB、1024×1024 的单帧 PNG"}
  val original=BitmapFactory.decodeByteArray(input,0,input.size) ?: error("PNG 图片无法解码")
  try {
   for(edge in listOf(256,192,128,96,64)) {
    val scale=minOf(1.0,edge.toDouble()/maxOf(original.width,original.height))
    val image=Bitmap.createBitmap(maxOf(1,(original.width*scale).toInt()),maxOf(1,(original.height*scale).toInt()),Bitmap.Config.ARGB_8888)
    try {
     Canvas(image).drawBitmap(original,null,android.graphics.Rect(0,0,image.width,image.height),Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
     val out=ByteArrayOutputStream();check(image.compress(Bitmap.CompressFormat.PNG,100,out))
     if(out.size()<=WidgetPngCode.maxBytes) return WidgetPngCode.encode(out.toByteArray())
    } finally {image.recycle()}
   }
   error("图片细节过多，请简化后再导入")
  } finally {original.recycle()}
 }
 fun bitmap(code: String): Bitmap?=WidgetPngCode.decode(code)?.let {BitmapFactory.decodeByteArray(it,0,it.size)}
 /**
  * 小组件主区用的自定义 PNG：按 2× 目标尺寸降采样并缓存（约 236×136 像素），
  * 避免 1024×1024 原图进入 RemoteViews 后超过传输上限导致整张卡片更新失败。
  */
 private val widgetCache=HashMap<String,Bitmap>()
 fun widgetBitmap(code: String,maxWidthDp: Int,maxHeightDp: Int): Bitmap? {
  val bytes=WidgetPngCode.decode(code) ?: return null
  val key="$maxWidthDp/$maxHeightDp/${bytes.size}/${code.hashCode()}"
  synchronized(widgetCache) {widgetCache[key]?.let {if(!it.isRecycled) return it}}
  return runCatching {
   val bounds=BitmapFactory.Options().apply {inJustDecodeBounds=true}
   BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
   val targetW=(maxWidthDp*2).coerceAtLeast(1);val targetH=(maxHeightDp*2).coerceAtLeast(1)
   var sample=1
   while(bounds.outWidth>0 && bounds.outHeight>0 && bounds.outWidth/(sample*2)>=targetW && bounds.outHeight/(sample*2)>=targetH) sample*=2
   val decoded=BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply {inSampleSize=sample;inScaled=false}) ?: return null
   val ratio=minOf(targetW.toFloat()/decoded.width,targetH.toFloat()/decoded.height,1f)
   val outW=(decoded.width*ratio).toInt().coerceAtLeast(1);val outH=(decoded.height*ratio).toInt().coerceAtLeast(1)
   val out=Bitmap.createBitmap(outW,outH,Bitmap.Config.ARGB_8888)
   Canvas(out).drawBitmap(decoded,null,android.graphics.Rect(0,0,outW,outH),Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
   decoded.recycle()
   synchronized(widgetCache) {if(widgetCache.size>6) widgetCache.clear();widgetCache[key]=out}
   out
  }.getOrNull()
 }
}
