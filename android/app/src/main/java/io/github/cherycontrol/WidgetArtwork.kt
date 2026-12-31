package io.github.cherycontrol

import android.content.Context
import android.graphics.*

object WidgetArtwork {
 private val vehicleCache=HashMap<String,Bitmap>()

 /** W1 深林绿卡片背景：斜向渐变 + 右上角绿色柔光，只用于默认（未自定义）小组件。 */
 fun card(width: Int,height: Int,radius: Int): Bitmap {
  val scale=minOf(2f,960f/maxOf(width,height).coerceAtLeast(1))
  val w=(width*scale).toInt().coerceAtLeast(1);val h=(height*scale).toInt().coerceAtLeast(1)
  val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap)
  val paint=Paint(Paint.ANTI_ALIAS_FLAG);val r=radius*scale
  val path=Path().apply {addRoundRect(0f,0f,w.toFloat(),h.toFloat(),r,r,Path.Direction.CW)}
  canvas.save();canvas.clipPath(path)
  paint.shader=LinearGradient(0f,0f,w.toFloat(),h.toFloat(),intArrayOf(0xFF18342C.toInt(),0xFF10251F.toInt(),0xFF0A1714.toInt()),floatArrayOf(0f,.48f,1f),Shader.TileMode.CLAMP)
  canvas.drawRect(0f,0f,w.toFloat(),h.toFloat(),paint)
  paint.shader=RadialGradient(w*.84f,h*.06f,w*.58f,intArrayOf(Color.argb(58,52,211,153),Color.argb(0,52,211,153)),null,Shader.TileMode.CLAMP)
  canvas.drawRect(0f,0f,w.toFloat(),h.toFloat(),paint)
  canvas.restore()
  paint.shader=null;paint.style=Paint.Style.STROKE;paint.strokeWidth=scale;paint.color=Color.argb(40,52,211,153)
  canvas.drawRoundRect(.5f*scale,.5f*scale,w-.5f*scale,h-.5f*scale,r,r,paint)
  return bitmap
 }

 /** 小组件内的电量/充电进度条位图（静态图，RemoteViews 不能跑动画；充电中绘制高亮头部）。 */
 fun chargeBar(width: Int,height: Int,percent: Float,charging: Boolean,accent: Int): Bitmap {
  val scale=minOf(2f,960f/maxOf(width,1))
  val w=(width*scale).toInt().coerceAtLeast(2);val h=(height*scale).toInt().coerceAtLeast(2)
  val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap)
  val r=h/2f;val paint=Paint(Paint.ANTI_ALIAS_FLAG)
  paint.color=Color.argb(46,255,255,255);canvas.drawRoundRect(0f,0f,w.toFloat(),h.toFloat(),r,r,paint)
  val fraction=(percent/100f).coerceIn(0f,1f)
  if(fraction>0f) {
   val fw=(w*fraction).coerceAtLeast(h.toFloat())
   val rect=RectF(0f,0f,fw,h.toFloat())
   paint.shader=LinearGradient(0f,0f,fw,0f,Color.rgb(110,231,183),accent,Shader.TileMode.CLAMP)
   canvas.drawRoundRect(rect,r,r,paint)
   if(charging) {
    canvas.save();canvas.clipPath(Path().apply {addRoundRect(rect,r,r,Path.Direction.CW)})
    paint.shader=LinearGradient(fw-h*4.2f,0f,fw,0f,intArrayOf(0x00FFFFFF,0x66FFFFFF),null,Shader.TileMode.CLAMP)
    canvas.drawRect(0f,0f,fw,h.toFloat(),paint);canvas.restore()
    paint.shader=null;paint.color=Color.argb(235,255,255,255)
    canvas.drawCircle((fw-r).coerceAtLeast(r),h/2f,r*.42f,paint)
   }
  }
  return bitmap
 }

 /** 内置车图（studio_* WebP）按目标尺寸下采样并缓存，避免把整张原图塞进 RemoteViews。 */
 fun vehicleBitmap(context: Context,resId: Int,maxWidth: Int,maxHeight: Int): Bitmap? {
  val key="res/$resId/$maxWidth/$maxHeight"
  vehicleCache[key]?.let {if(!it.isRecycled) return it}
  val dm=context.resources.displayMetrics
  val targetW=(maxWidth*dm.density).toInt().coerceAtLeast(1);val targetH=(maxHeight*dm.density).toInt().coerceAtLeast(1)
  val bounds=BitmapFactory.Options().apply {inJustDecodeBounds=true}
  BitmapFactory.decodeResource(context.resources,resId,bounds)
  val sample=sampleFor(bounds.outWidth,bounds.outHeight,targetW,targetH)
  val decoded=BitmapFactory.decodeResource(context.resources,resId,BitmapFactory.Options().apply {inSampleSize=sample;inScaled=false}) ?: return null
  return fitAndCache(key,decoded,targetW,targetH)
 }

 /** 360° 车模（assets/car360/<颜色>/<帧>.webp）按目标尺寸下采样并缓存，让桌面小组件与首页车模同源。 */
 fun vehicleBitmapFromAssets(context: Context,path: String,maxWidth: Int,maxHeight: Int): Bitmap? {
  val key="asset/$path/$maxWidth/$maxHeight"
  vehicleCache[key]?.let {if(!it.isRecycled) return it}
  val dm=context.resources.displayMetrics
  val targetW=(maxWidth*dm.density).toInt().coerceAtLeast(1);val targetH=(maxHeight*dm.density).toInt().coerceAtLeast(1)
  return runCatching {
   val bounds=BitmapFactory.Options().apply {inJustDecodeBounds=true}
   context.assets.open(path).use {BitmapFactory.decodeStream(it,null,bounds)}
   val sample=sampleFor(bounds.outWidth,bounds.outHeight,targetW,targetH)
   val decoded=context.assets.open(path).use {BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply {inSampleSize=sample;inScaled=false})} ?: return@runCatching null
   fitAndCache(key,decoded,targetW,targetH)
  }.getOrNull()
 }

 private fun sampleFor(width: Int,height: Int,targetW: Int,targetH: Int): Int {
  var sample=1
  while(width>0 && height>0 && width/(sample*2)>=targetW && height/(sample*2)>=targetH) sample*=2
  return sample
 }

 private fun fitAndCache(key: String,decoded: Bitmap,targetW: Int,targetH: Int): Bitmap {
  val ratio=minOf(targetW.toFloat()/decoded.width,targetH.toFloat()/decoded.height,1f)
  val out=Bitmap.createBitmap((decoded.width*ratio).toInt().coerceAtLeast(1),(decoded.height*ratio).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
  Canvas(out).drawBitmap(decoded,null,Rect(0,0,out.width,out.height),Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
  decoded.recycle();vehicleCache[key]=out
  return out
 }

 /** Render at the final aspect ratio so rounded corners and outlines never stretch. */
 fun rounded(width: Int,height: Int,radius: Int,fill: Int,border: Int?=null,stroke: Float=1f): Bitmap =
  roundedScaled(width,height,radius,fill,border,stroke,minOf(2f,960f/maxOf(width,height).coerceAtLeast(1)))

 /**
  * 状态卡换肤用：长边不超过 [maxDim] 像素的圆角位图。
  * 状态卡同时包含车图、电量进度条和按钮磁贴，背景/磁贴必须保持小体积，避免叠加后超过 RemoteViews 传输上限而丢图。
  */
 fun bounded(width: Int,height: Int,radius: Int,fill: Int,border: Int?=null,stroke: Float=1f,maxDim: Float=200f): Bitmap =
  roundedScaled(width,height,radius,fill,border,stroke,minOf(2f,maxDim/maxOf(width,height).coerceAtLeast(1)).coerceAtLeast(.2f))

 private fun roundedScaled(width: Int,height: Int,radius: Int,fill: Int,border: Int?,stroke: Float,scale: Float): Bitmap {
  val w=(width*scale).toInt().coerceAtLeast(2);val h=(height*scale).toInt().coerceAtLeast(2)
  val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap)
  val inset=if(border==null) 0f else stroke*scale/2
  val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=fill}
  val r=radius*scale
  canvas.drawRoundRect(inset,inset,w-inset,h-inset,r,r,paint)
  if(border!=null) {paint.color=border;paint.style=Paint.Style.STROKE;paint.strokeWidth=stroke*scale;canvas.drawRoundRect(inset,inset,w-inset,h-inset,r,r,paint)}
  return bitmap
 }
}
