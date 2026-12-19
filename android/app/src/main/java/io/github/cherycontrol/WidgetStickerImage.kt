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
}
