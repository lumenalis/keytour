package io.github.cherycontrol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/** 本地 360° 车模外观设置：颜色与开关仅影响本机展示，不参与车控。 */
object Car360 {
 const val FRAMES=36
 /** 打开时停靠的默认角度：第 34 帧（前右 3/4 视角，接近原静态车图朝向）。 */
 const val DEFAULT_INDEX=33
 private const val DEGREES=360f/FRAMES
 val COLORS=listOf("black" to "极夜黑","gray" to "公路灰","silver" to "雪山银","white" to "冰川白","blue" to "深海蓝")
 private val NAMES=COLORS.map {it.first}.toSet()
 private fun prefs(context: Context)=context.getSharedPreferences("appearance",Context.MODE_PRIVATE)
 /** 未手动选择时跟随主题：浅色主题用极夜黑，深色主题用雪山银（黑色车身在深色底上不易辨认）。 */
 fun color(context: Context):String {
  prefs(context).getString("car360Color",null)?.takeIf {it in NAMES}?.let {return it}
  val light=when(prefs(context).getString("displayMode","system")) {"light"->true;"dark"->false;else->context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK != android.content.res.Configuration.UI_MODE_NIGHT_YES}
  return if(light) "black" else "silver"
 }
 fun setColor(context: Context,value: String) {require(value in NAMES);prefs(context).edit().putString("car360Color",value).apply()}
 /** 360° 车模默认关闭（首页显示静态山海 T2 车图），需要时在「车辆图片」页手动开启；仅本机存储。 */
 fun enabled(context: Context):Boolean=prefs(context).getBoolean("car360Enabled",false)
 fun setEnabled(context: Context,value: Boolean) {prefs(context).edit().putBoolean("car360Enabled",value).apply()}
 /** 角度（度）归一到对应帧序号（0..35）。 */
 fun indexFor(degrees: Float):Int=(((degrees%360f)+360f)%360f/DEGREES).roundToInt()%FRAMES
}

/**
 * 本地 360° 序列帧车模（36 帧，每帧 10°）：横向拖动旋转、松手惯性、静止缓慢自转。
 * 只绘制内置素材并处理手势，不读取车辆数据、不发送任何车控指令。
 */
class Car360View(context: Context,private val color: String):View(context) {
 private val appContext=context.applicationContext
 private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
 private val dst=RectF()
 private val main=Handler(Looper.getMainLooper())
 private val touchSlop=ViewConfiguration.get(context).scaledTouchSlop
 private var shown:Bitmap?=null
 private var wanted=-1
 private var angle=Car360.DEFAULT_INDEX*360f/Car360.FRAMES
 private var dragging=false
 private var downX=0f
 private var downY=0f
 private var downAngle=0f
 private var flingRate=0f
 private var velocity:VelocityTracker?=null
 private var attached=false
 private var ready=false

 init {
  setWillNotDraw(false)
  contentDescription="360° 车模，左右拖动旋转"
  ready=true
 }

 override fun onAttachedToWindow() {super.onAttachedToWindow();attached=true;show(Car360.indexFor(angle));startAutoSpin(AUTO_FIRST_MS)}
 override fun onDetachedFromWindow() {attached=false;stopTimers();velocity?.recycle();velocity=null;super.onDetachedFromWindow()}
 override fun onVisibilityChanged(changedView: View,visibility: Int) {super.onVisibilityChanged(changedView,visibility);if(!ready) return;if(visibility==VISIBLE) startAutoSpin(AUTO_RESUME_MS) else stopTimers()}
 override fun onWindowVisibilityChanged(visibility: Int) {super.onWindowVisibilityChanged(visibility);if(!ready) return;if(visibility==VISIBLE) startAutoSpin(AUTO_RESUME_MS) else stopTimers()}

 override fun onDraw(canvas: Canvas) {
  val bitmap=shown ?: return
  if(width<=0 || height<=0) return
  val scale=minOf(width.toFloat()/bitmap.width,height.toFloat()/bitmap.height)
  val w=bitmap.width*scale;val h=bitmap.height*scale
  val left=(width-w)/2f;val top=(height-h)/2f
  dst.set(left,top,left+w,top+h)
  canvas.drawBitmap(bitmap,null,dst,paint)
 }

 override fun onTouchEvent(event: MotionEvent): Boolean {
  when(event.actionMasked) {
   MotionEvent.ACTION_DOWN->{
    dragging=false;downX=event.x;downY=event.y;downAngle=angle;flingRate=0f;stopTimers()
    velocity?.recycle();velocity=VelocityTracker.obtain().also {it.addMovement(event)}
    parent?.requestDisallowInterceptTouchEvent(false)
    return true
   }
   MotionEvent.ACTION_MOVE->{
    velocity?.addMovement(event)
    val dx=event.x-downX;val dy=event.y-downY
    if(!dragging && abs(dx)>touchSlop && abs(dx)>abs(dy)*1.15f) {
     dragging=true;downX=event.x;downY=event.y;downAngle=angle
     parent?.requestDisallowInterceptTouchEvent(true)
    }
    if(dragging) setAngle(downAngle-(event.x-downX)/dragSpan()*HALF_TURN)
    return true
   }
   MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
    val tracker=velocity;velocity=null
    if(dragging && event.actionMasked==MotionEvent.ACTION_UP && tracker!=null) {
     tracker.addMovement(event);tracker.computeCurrentVelocity(1000)
     val rate=-tracker.xVelocity/dragSpan()*HALF_TURN
     if(abs(rate)>FLING_MIN) startFling(rate.coerceIn(-FLING_MAX,FLING_MAX)) else startAutoSpin(AUTO_RESUME_MS)
    } else startAutoSpin(AUTO_RESUME_MS)
    tracker?.recycle()
    dragging=false
    parent?.requestDisallowInterceptTouchEvent(false)
    return true
   }
  }
  return super.onTouchEvent(event)
 }

 /** 半屏宽度对应 180°，一帧 10°。 */
 private fun dragSpan():Float=width.coerceAtLeast(1)*0.5f
 private fun setAngle(degrees: Float) {
  angle=((degrees%360f)+360f)%360f
  show(Car360.indexFor(angle))
 }
 private fun show(index: Int) {
  wanted=index
  val cached=cache.get(key(color,index))
  if(cached!=null) {shown=cached;invalidate()} else fetch(appContext,color,index) {bitmap->if(wanted==index) {shown=bitmap;invalidate()}}
  prefetch(appContext,color,(index+1)%Car360.FRAMES)
 }
 private fun stopTimers() {main.removeCallbacks(flingTick);main.removeCallbacks(autoTick)}
 private fun startAutoSpin(delay: Long) {
  stopTimers()
  if(!attached) return
  main.postDelayed(autoTick,delay)
 }
 private val autoTick=object:Runnable {
  override fun run() {
   if(!attached || dragging) return
   if(isShown) setAngle(angle+360f/Car360.FRAMES)
   main.postDelayed(this,AUTO_STEP_MS)
  }
 }
 private fun startFling(rate: Float) {
  stopTimers();flingRate=rate
  main.postDelayed(flingTick,TICK_MS)
 }
 private val flingTick=object:Runnable {
  override fun run() {
   flingRate*=FLING_DECAY
   if(abs(flingRate)<FLING_STOP) {flingRate=0f;startAutoSpin(AUTO_RESUME_MS);return}
   setAngle(angle+flingRate*TICK_MS/1000f)
   main.postDelayed(this,TICK_MS)
  }
 }

 companion object {
  private const val HALF_TURN=180f
  private const val AUTO_STEP_MS=420L
  private const val AUTO_FIRST_MS=1100L
  private const val AUTO_RESUME_MS=3200L
  private const val TICK_MS=16L
  private const val FLING_DECAY=0.92f
  private const val FLING_MIN=24f
  private const val FLING_STOP=8f
  private const val FLING_MAX=1440f
  /** 960×419 ARGB_8888 单帧约 1.6 MB，缓存上限约 16 MB。 */
  private const val CACHE_BYTES=16*1024*1024

  private val cache=object:LruCache<String,Bitmap>(CACHE_BYTES) {
   override fun sizeOf(key: String,value: Bitmap):Int=value.byteCount
  }
  private val pending=HashMap<String, MutableList<(Bitmap)->Unit>>()
  private val mainHandler=Handler(Looper.getMainLooper())
  private val decoder=Executors.newSingleThreadExecutor {r->Thread(r,"car360-decode").apply {isDaemon=true}}

  private fun key(color: String,index: Int)="$color:$index"
  private fun prefetch(context: Context,color: String,index: Int) {fetch(context,color,index) {}}
  private fun fetch(context: Context,color: String,index: Int,onReady: (Bitmap)->Unit) {
   val key=key(color,index)
   cache.get(key)?.let {onReady(it);return}
   val waiters=pending.getOrPut(key) {mutableListOf()}
   val first=waiters.isEmpty();waiters.add(onReady)
   if(!first) return
   val assets=context.applicationContext.assets
   decoder.execute {
    val bitmap:Bitmap?=try {
     assets.open("car360/$color/"+String.format(Locale.US,"%03d",index+1)+".webp").use {BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply {inPreferredConfig=Bitmap.Config.ARGB_8888;inScaled=false})}
    } catch(_: Exception) {null}
    mainHandler.post {
     val targets=pending.remove(key).orEmpty()
     if(bitmap!=null) cache.put(key,bitmap)
     targets.forEach {callback->if(bitmap!=null) runCatching {callback(bitmap)}}
    }
   }
  }
 }
}
