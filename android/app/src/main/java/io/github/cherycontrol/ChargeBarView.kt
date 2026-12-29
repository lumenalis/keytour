package io.github.cherycontrol

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * 首页动力电池进度/充电进度条。
 * 非充电状态为静态圆角进度条；充电中（chargeStatus=1）在填充区叠加流动高光与头部呼吸点，
 * 只由本地动画驱动，不发送任何车控指令。
 */
class ChargeBarView(context: Context,private val percent: Float,private val charging: Boolean,private val accent: Int,private val trackColor: Int=Color.argb(46,255,255,255)) : View(context) {
    private val density=resources.displayMetrics.density
    private val trackPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=trackColor}
    private val fillPaint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val shimmerPaint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val headPaint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect=RectF()
    private val headRect=RectF()
    private var phase=0f
    private var animator: ValueAnimator?=null

    init {
        if(charging) {
            animator=ValueAnimator.ofFloat(0f,1f).apply {
                duration=1600L;repeatCount=ValueAnimator.INFINITE;repeatMode=ValueAnimator.RESTART;interpolator=LinearInterpolator()
                addUpdateListener {phase=it.animatedValue as Float;invalidate()}
            }
        }
    }

    override fun onAttachedToWindow() {super.onAttachedToWindow();if(charging) animator?.start()}
    override fun onDetachedFromWindow() {animator?.cancel();animator=null;super.onDetachedFromWindow()}
    override fun onVisibilityChanged(changedView: View,visibility: Int) {
        super.onVisibilityChanged(changedView,visibility)
        if(animator==null) return
        if(visibility==VISIBLE) animator?.start() else animator?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        val w=width.toFloat();val h=height.toFloat()
        if(w<=0f || h<=0f) return
        val radius=h/2f
        canvas.drawRoundRect(0f,0f,w,h,radius,radius,trackPaint)
        val fraction=(percent/100f).coerceIn(0f,1f)
        if(fraction<=0f) return
        val fillWidth=(w*fraction).coerceAtLeast(h.coerceAtMost(w))
        val end=accent
        val start=Color.rgb(110,231,183)
        fillPaint.shader=LinearGradient(0f,0f,fillWidth,0f,start,end,Shader.TileMode.CLAMP)
        rect.set(0f,0f,fillWidth,h)
        canvas.drawRoundRect(rect,radius,radius,fillPaint)
        if(charging) {
            canvas.save()
            canvas.clipPath(android.graphics.Path().apply {addRoundRect(rect,radius,radius,android.graphics.Path.Direction.CW)})
            val band=h*2.6f
            val x=-band+phase*(fillWidth+band)
            shimmerPaint.shader=LinearGradient(x,0f,x+band,0f,intArrayOf(0x00FFFFFF,0x66FFFFFF,0x00FFFFFF),floatArrayOf(0f,.5f,1f),Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,fillWidth,h,shimmerPaint)
            canvas.restore()
            // 填充末端的呼吸点，提示正在充电
            val pulse=(kotlin.math.sin(phase*Math.PI*2).toFloat()+1f)/2f
            val r=radius*(0.55f+0.25f*pulse)
            val cx=(fillWidth-radius).coerceAtLeast(radius)
            headPaint.color=Color.argb((120+110*pulse).toInt(),255,255,255)
            canvas.drawCircle(cx,h/2f,r,headPaint)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int,heightMeasureSpec: Int) {
        val width=MeasureSpec.getSize(widthMeasureSpec)
        val height=MeasureSpec.getSize(heightMeasureSpec).takeIf {it>0} ?: (if(charging) 10 else 6).times(density).toInt()
        setMeasuredDimension(width,height)
    }
}
