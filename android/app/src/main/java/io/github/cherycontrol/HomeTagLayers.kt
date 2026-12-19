package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.view.*
import android.widget.*

/** Transparent, non-interactive runtime labels. Position is relative to remaining space. */
object HomeTagLayers {
 fun add(a: Activity,frame: FrameLayout,tags: List<HomeTag>,value: (String)->String,selectedId: String?=null,edit: ((HomeTag)->Unit)?=null,moved: ((HomeTag)->Unit)?=null) {
  val ui=UiKit(a)
  tags.forEach {tag->if(edit!=null || tag.visible(value)) {
   val paint=tag.style().resolved(value)
   val label=ui.text(tag.prefix+value(tag.source),tag.size.toFloat(),Color.parseColor(paint.foreground.ifBlank {tag.color}),true).apply {alpha=if(edit==null) tag.alpha/100f else maxOf(.35f,tag.alpha/100f);maxLines=3;ellipsize=android.text.TextUtils.TruncateAt.END;setPadding(ui.dp(6),ui.dp(3),ui.dp(6),ui.dp(3));val c=if(paint.color.isBlank()) ui.card else Color.parseColor(paint.color);background=ui.shape(Color.argb(paint.opacity*255/100,Color.red(c),Color.green(c),Color.blue(c)),6);if(paint.border.isNotBlank())foreground=ui.shape(Color.TRANSPARENT,6,Color.parseColor(paint.border));contentDescription=text.toString();if(edit!=null && tag.id==selectedId)foreground=ui.shape(Color.TRANSPARENT,6,ui.mint)}
   frame.addView(label,FrameLayout.LayoutParams(-1,-2))
   var current=tag
   fun place() {label.x=((frame.width-label.width).coerceAtLeast(0)*current.x).toFloat();label.y=((frame.height-label.height).coerceAtLeast(0)*current.y).toFloat()}
   fun resize() {val w=(frame.width*current.width/100).coerceAtLeast(1);if(label.layoutParams.width!=w)label.layoutParams=label.layoutParams.apply {width=w};label.post {place()}}
   val frameListener=View.OnLayoutChangeListener {_,_,_,_,_,_,_,_,_->frame.post {resize()}}
   val labelListener=View.OnLayoutChangeListener {_,_,_,_,_,_,_,_,_->place()}
   frame.addOnLayoutChangeListener(frameListener);label.addOnLayoutChangeListener(labelListener)
   label.addOnAttachStateChangeListener(object: View.OnAttachStateChangeListener {
    override fun onViewAttachedToWindow(v: View) {}
    override fun onViewDetachedFromWindow(v: View) {frame.removeOnLayoutChangeListener(frameListener);label.removeOnLayoutChangeListener(labelListener)}
   });frame.post {resize()}
   if(edit!=null) {
    label.isFocusable=true;label.setOnClickListener {edit(current)}
    var downX=0f;var downY=0f;var startX=0f;var startY=0f;var dragged=false
    label.setOnTouchListener {v,event->when(event.actionMasked) {
     MotionEvent.ACTION_DOWN->{downX=event.rawX;downY=event.rawY;startX=v.x;startY=v.y;dragged=false;v.parent.requestDisallowInterceptTouchEvent(true);true}
     MotionEvent.ACTION_MOVE->{val dx=event.rawX-downX;val dy=event.rawY-downY;if(kotlin.math.abs(dx)+kotlin.math.abs(dy)>ui.dp(5))dragged=true;if(!current.locked) {val maxX=(frame.width-v.width).coerceAtLeast(0);val maxY=(frame.height-v.height).coerceAtLeast(0);v.x=(startX+dx).coerceIn(0f,maxX.toFloat());v.y=(startY+dy).coerceIn(0f,maxY.toFloat());current=current.copy(x=if(maxX==0)0.0 else (v.x/maxX).toDouble(),y=if(maxY==0)0.0 else (v.y/maxY).toDouble())};true}
     MotionEvent.ACTION_UP->{v.parent.requestDisallowInterceptTouchEvent(false);if(dragged && !current.locked)moved?.invoke(current) else if(!dragged)v.performClick();true}
     MotionEvent.ACTION_CANCEL->{v.parent.requestDisallowInterceptTouchEvent(false);place();true}
     else->false}}
   }
  }}
 }
 fun editor(a: Activity,block: HomeBlock,sources: Map<String,String>,value: (String)->String,build: (LinearLayout)->Unit,apply: (List<HomeTag>)->Unit) {
  HomeTagEditor(a,block,sources,value,build,apply).show()
 }
}
