package io.github.cherycontrol

import android.graphics.*

object WidgetArtwork {
 /** Render at the final aspect ratio so rounded corners and outlines never stretch. */
 fun rounded(width: Int,height: Int,radius: Int,fill: Int,border: Int?=null,stroke: Float=1f): Bitmap {
  val scale=minOf(2f,960f/maxOf(width,height).coerceAtLeast(1))
  val w=(width*scale).toInt().coerceAtLeast(1);val h=(height*scale).toInt().coerceAtLeast(1)
  val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap)
  val inset=if(border==null) 0f else stroke*scale/2
  val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=fill}
  val r=radius*scale
  canvas.drawRoundRect(inset,inset,w-inset,h-inset,r,r,paint)
  if(border!=null) {paint.color=border;paint.style=Paint.Style.STROKE;paint.strokeWidth=stroke*scale;canvas.drawRoundRect(inset,inset,w-inset,h-inset,r,r,paint)}
  return bitmap
 }
}
