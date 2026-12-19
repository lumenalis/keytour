package io.github.cherycontrol

import android.content.Context
import android.view.MotionEvent
import android.view.HapticFeedbackConstants
import android.widget.ScrollView
import kotlin.math.abs

/** Pull-to-refresh is read-only and coexists with horizontal long-press climate adjustment. */
class RefreshScrollView(context: Context): ScrollView(context) {
    var canRefresh: ()->Boolean={false}
    var onRefresh: ()->Unit={}
    private var downY=0f
    private var downX=0f
    private var beganAtTop=false
    private var pulling=false
    private val density=resources.displayMetrics.density
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {downY=event.y;downX=event.x;beganAtTop=scrollY==0;pulling=false}
            MotionEvent.ACTION_MOVE -> {
                val dy=event.y-downY
                if(beganAtTop && canRefresh() && dy>72*density && dy>abs(event.x-downX)*1.5f) {pulling=true;return true}
            }
        }
        return super.onInterceptTouchEvent(event)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if(event.actionMasked==MotionEvent.ACTION_DOWN) {
            downY=event.y;downX=event.x;beganAtTop=scrollY==0;pulling=false
        }
        val dy=(event.y-downY).coerceAtLeast(0f)
        if(!pulling && event.actionMasked==MotionEvent.ACTION_MOVE && beganAtTop && canRefresh() && dy>72*density && dy>abs(event.x-downX)*1.5f) pulling=true
        if(!pulling) return super.onTouchEvent(event)
        when(event.actionMasked) {
            MotionEvent.ACTION_MOVE -> getChildAt(0)?.translationY=(dy/3).coerceAtMost(64*density)
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                pulling=false;getChildAt(0)?.animate()?.translationY(0f)?.setDuration(180)?.start()
                if(event.actionMasked==MotionEvent.ACTION_UP && dy>96*density && canRefresh()) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);onRefresh()
                }
            }
        };return true
    }
}
