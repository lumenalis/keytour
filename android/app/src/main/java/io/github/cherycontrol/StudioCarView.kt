package io.github.cherycontrol
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.widget.*
import org.json.JSONObject

/** Local car presentation and wheel anchors only; this view never sends vehicle commands. */
class StudioCarView(context: Context,provider: String,vin: String,snapshot: JSONObject,calibrating: Boolean=false,car: JSONObject=JSONObject().put("platform",provider),onCustomize: (()->Unit)?=null): FrameLayout(context) {
 private val ui=UiKit(context)
 init {
  background=android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
  // 0.6.20 之前的锚点是相对整个视图的比例，且裁边后的车图按 FIT_CENTER 居中后与视图比例不一致会跑位；
  // 改为 v2 键：锚点统一按“车图实际显示矩形”存标签中心比例，旧版拖过的值作废并回到新的默认四角。
  val prefs=context.getSharedPreferences("studio_wheel_anchors_v2",Context.MODE_PRIVATE)
  val custom=VehicleStickers.load(context,provider,vin)?.let {removeStudioBackground(it)}
  val car360=custom==null && provider=="jetour" && Car360.enabled(context)
  val imageAspect: Float=when {
   car360->Car360View.FRAME_WIDTH.toFloat()/Car360View.FRAME_HEIGHT
   custom!=null->custom.width.toFloat()/custom.height.coerceAtLeast(1)
   else->context.getDrawable(defaultImage(provider,ui.light))?.let {if(it.intrinsicWidth>0 && it.intrinsicHeight>0) it.intrinsicWidth.toFloat()/it.intrinsicHeight else 1074f/518f} ?: (1074f/518f)
  }
  if(car360) {
   // 捷途默认车图：本地 360° 序列帧车模，仅手动横向拖动旋转（不自动旋转）；导入自定义照片后仍显示静态照片。
   addView(Car360View(context,Car360.color(context)),LayoutParams(-1,-1))
  } else {
   val image=ImageView(context).apply {if(custom!=null)setImageBitmap(custom) else setImageResource(defaultImage(provider,ui.light));scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription="爱车车图"}
   // 车图只做轻微拖动反馈；点按不再触发更换图片，避免首页误触。更换入口保留在 设置 / 扩展与工具 → 车辆图片。
   addView(image,LayoutParams(-1,-1))
   if(!calibrating) {var startX=0f;var startY=0f
    image.setOnTouchListener {_,event->when(event.actionMasked) {
     MotionEvent.ACTION_DOWN->{startX=event.rawX;startY=event.rawY;true}
     MotionEvent.ACTION_MOVE->{image.translationX=((event.rawX-startX)*.08f).coerceIn(-ui.dp(12).toFloat(),ui.dp(12).toFloat());image.translationY=((event.rawY-startY)*.04f).coerceIn(-ui.dp(6).toFloat(),ui.dp(6).toFloat());true}
     MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{image.animate().translationX(0f).translationY(0f).setDuration(220).start();true};else->false}
    }
   }
  }

  val unit=context.getSharedPreferences("appearance",Context.MODE_PRIVATE).getString("pressureUnit","bar") ?: "bar"
  // 默认标签锚点：标签中心在车图显示矩形内的比例，四角布局（前左/前右/后左/后右轮）随车图缩放保持一致。
  val anchors=StudioCarLayout.DEFAULT_ANCHORS
  val badges=mutableListOf<android.view.View>()
  val coords=mutableListOf<Pair<Float,Float>>()
  val pad=ui.dp(8).toFloat()
  val compactFont=context.resources.configuration.fontScale>1.12f
  fun layoutBadges() {
   if(width<=0 || height<=0 || badges.isEmpty()) return
   val rect=StudioCarLayout.imageRect(width.toFloat(),height.toFloat(),imageAspect)
   val xs=FloatArray(badges.size)
   val ys=FloatArray(badges.size)
   for(i in badges.indices) {
    val b=badges[i]
    val p=StudioCarLayout.badgeTopLeft(rect,coords[i],b.width.toFloat(),b.height.toFloat(),pad)
    xs[i]=p.first
    ys[i]=p.second
   }
   if(!calibrating && badges.size==4) {
    val gap=ui.dp(6).toFloat()
    fun separateVertical(topIdx: Int,bottomIdx: Int) {
     val topB=badges[topIdx];val botB=badges[bottomIdx]
     if(topB.width==0 || botB.width==0) return
     val xOverlap=xs[topIdx]<xs[bottomIdx]+botB.width+gap && xs[bottomIdx]<xs[topIdx]+topB.width+gap
     val yOverlap=ys[topIdx]+topB.height+gap>ys[bottomIdx] && ys[bottomIdx]+botB.height+gap>ys[topIdx]
     if(xOverlap && yOverlap) {
      val upper=if(ys[topIdx]<=ys[bottomIdx]) topIdx else bottomIdx
      val lower=if(upper==topIdx) bottomIdx else topIdx
      val needed=badges[upper].height+gap-(ys[lower]-ys[upper])
      if(needed>0f) {
       ys[upper]=(ys[upper]-needed/2f).coerceAtLeast(pad)
       ys[lower]=(ys[upper]+badges[upper].height+gap).coerceAtMost((height-badges[lower].height-pad).coerceAtLeast(pad))
       ys[upper]=(ys[lower]-badges[upper].height-gap).coerceAtLeast(pad)
      }
     }
    }
    separateVertical(0,1)
    separateVertical(2,3)
   }
   for(i in badges.indices) {
    badges[i].translationX=xs[i]
    badges[i].translationY=ys[i]
   }
  }
  val stageBadges=HomeTopLayoutStore.load(context).stageBadges
  val visibleBadges=if(calibrating) stageBadges else stageBadges.filter { it.enabled }
  visibleBadges.forEachIndexed {index,cfg->
   val anchorIndex=when(cfg.id) {"frontLeft"->0;"frontRight"->1;"backLeft"->2;else->3}
   val key="$provider:$vin:${cfg.id}";val a=anchors[anchorIndex]
   var x=prefs.getFloat(key+":x",a.first).takeIf {it.isFinite()}?.coerceIn(0f,1f) ?: a.first;var y=prefs.getFloat(key+":y",a.second).takeIf {it.isFinite()}?.coerceIn(0f,1f) ?: a.second
   val resolved=HomeTopLayoutStore.resolveStageBadge(cfg,car,snapshot,unit,ui,context.getSharedPreferences("appearance",Context.MODE_PRIVATE).getBoolean("showTyreTemperature",true))
   val badge=ui.column().apply {
    val hPad=ui.dp(if(compactFont) 6 else 8);val vPad=ui.dp(if(compactFont) 4 else 5)
    setPadding(hPad,vPad,hPad,vPad)
    val badgeBg=android.graphics.Color.argb(if(ui.light) 236 else 226,android.graphics.Color.red(ui.card),android.graphics.Color.green(ui.card),android.graphics.Color.blue(ui.card))
    background=ui.shape(badgeBg,10,if(resolved.isWarning)ui.orange else ui.border)
    elevation=ui.dp(2).toFloat();contentDescription=resolved.subtitleText
   }
   val topRow=ui.row().apply {gravity=Gravity.CENTER_VERTICAL}
   val dot=android.view.View(context).apply {background=ui.shape(resolved.dotColor,99)}
   topRow.addView(dot,LinearLayout.LayoutParams(ui.dp(5),ui.dp(5)));ui.gap(topRow,4)
   ui.label(topRow,resolved.valueText,if(compactFont) 10f else 11f,if(resolved.isWarning)ui.orange else ui.white,true).apply {maxLines=1}
   if(resolved.unitText.isNotEmpty()) {ui.gap(topRow,2);ui.label(topRow,resolved.unitText,8.5f,ui.secondary).apply {maxLines=1}}
   badge.addView(topRow)
   ui.label(badge,resolved.subtitleText,if(compactFont) 8f else 8.5f,ui.secondary).apply {maxLines=1}
   badges.add(badge);coords.add(x to y);badge.visibility=VISIBLE
   addView(badge,LayoutParams(-2,-2))
   badge.addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_->layoutBadges()}
   if(calibrating) {var downX=0f;var downY=0f;var startX=0f;var startY=0f
    badge.setOnTouchListener {_,event->when(event.actionMasked) {
     MotionEvent.ACTION_DOWN->{parent?.requestDisallowInterceptTouchEvent(true);downX=event.rawX;downY=event.rawY;startX=badge.translationX;startY=badge.translationY;true}
     MotionEvent.ACTION_MOVE->{val rect=StudioCarLayout.imageRect(width.toFloat(),height.toFloat(),imageAspect);val a=StudioCarLayout.anchorFromTopLeft(rect,startX+event.rawX-downX,startY+event.rawY-downY,badge.width.toFloat(),badge.height.toFloat());x=a.first;y=a.second;coords[index]=x to y;layoutBadges();true}
     MotionEvent.ACTION_UP->{prefs.edit().putFloat(key+":x",x).putFloat(key+":y",y).apply();parent?.requestDisallowInterceptTouchEvent(false);true}
     MotionEvent.ACTION_CANCEL->{parent?.requestDisallowInterceptTouchEvent(false);true};else->false}
    }
   } else if(onCustomize!=null) {
    badge.isLongClickable=true
    badge.setOnLongClickListener { onCustomize(); true }
   }
  }
  addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_->layoutBadges()}
 }

 companion object {
  /** Built-in car artwork: Jetour models default to the Shanhai T2 illustration; other providers fall back to the upstream MIT vector. */
  fun defaultImage(provider: String,light: Boolean): Int=when {provider=="jetour"->R.drawable.studio_t2;light->R.drawable.studio_suv_light;else->R.drawable.studio_suv}
  /** Keys out uniform studio backgrounds (e.g. #222428 / #EEF1F5 / white) so one custom car photo blends into both Light & Dark themes. */
  fun removeStudioBackground(src: android.graphics.Bitmap): android.graphics.Bitmap {
   val w=src.width;val h=src.height
   if(w<8 || h<8) return src
   val pixels=IntArray(w*h)
   src.getPixels(pixels,0,w,0,0,w,h)
   val corners=listOf(pixels[0],pixels[w-1],pixels[(h-1)*w],pixels[(h-1)*w+(w-1)])
   if(corners.count {android.graphics.Color.alpha(it)<20}>=3) return src
   val samples=listOf(pixels[2*w+2],pixels[2*w+(w-3)],pixels[(h-3)*w+2],pixels[(h-3)*w+(w-3)])
   val avgR=samples.sumOf {android.graphics.Color.red(it)}/4
   val avgG=samples.sumOf {android.graphics.Color.green(it)}/4
   val avgB=samples.sumOf {android.graphics.Color.blue(it)}/4
   val consistent=samples.all {p->kotlin.math.abs(android.graphics.Color.red(p)-avgR)+kotlin.math.abs(android.graphics.Color.green(p)-avgG)+kotlin.math.abs(android.graphics.Color.blue(p)-avgB)<55}
   if(!consistent) return src
   val visited=BooleanArray(w*h)
   val queue=IntArray(w*h)
   var head=0;var tail=0
   fun enqueue(idx: Int) {if(!visited[idx]) {visited[idx]=true;queue[tail++]=idx}}
   for(x in 0 until w) {enqueue(x);enqueue((h-1)*w+x)}
   for(y in 1 until h-1) {enqueue(y*w);enqueue(y*w+(w-1))}
   while(head<tail) {
    val idx=queue[head++]
    val p=pixels[idx]
    val dist=kotlin.math.abs(android.graphics.Color.red(p)-avgR)+kotlin.math.abs(android.graphics.Color.green(p)-avgG)+kotlin.math.abs(android.graphics.Color.blue(p)-avgB)
    if(dist<48) {
     pixels[idx]=android.graphics.Color.TRANSPARENT
     val x=idx%w;val y=idx/w
     if(x>0) enqueue(idx-1)
     if(x+1<w) enqueue(idx+1)
     if(y>0) enqueue(idx-w)
     if(y+1<h) enqueue(idx+w)
    } else if(dist<84) {
     val a=((dist-48)/36f*android.graphics.Color.alpha(p)).toInt().coerceIn(0,255)
     pixels[idx]=android.graphics.Color.argb(a,android.graphics.Color.red(p),android.graphics.Color.green(p),android.graphics.Color.blue(p))
    }
   }
   return android.graphics.Bitmap.createBitmap(pixels,w,h,android.graphics.Bitmap.Config.ARGB_8888)
  }
 }
}
