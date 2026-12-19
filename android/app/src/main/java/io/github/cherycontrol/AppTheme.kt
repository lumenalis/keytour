package io.github.cherycontrol

import android.content.Context
import android.graphics.Color
import kotlin.math.pow

object ThemeRGB {
 const val DEFAULT="9EF0B5"
 fun normalize(raw: String): String? = raw.trim().removePrefix("#").takeIf {Regex("[0-9a-fA-F]{6}").matches(it)}?.uppercase(java.util.Locale.ROOT)
 fun usesDarkText(hex: String): Boolean {
  val color=(normalize(hex) ?: DEFAULT).toLong(16).toInt()
  fun linear(v: Int): Double {val x=v/255.0;return if(x<=0.04045) x/12.92 else ((x+0.055)/1.055).pow(2.4)}
  val l=.2126*linear((color shr 16) and 255)+.7152*linear((color shr 8) and 255)+.0722*linear(color and 255)
  return l>=0.36
 }
}
object AppTheme {
 private fun prefs(c: Context)=c.getSharedPreferences("appearance",Context.MODE_PRIVATE)
 fun hex(c: Context)=ThemeRGB.normalize(prefs(c).getString("accent","") ?: "") ?: ThemeRGB.DEFAULT
 fun color(c: Context)=Color.parseColor("#"+hex(c))
 fun save(c: Context,value: String) {val clean=ThemeRGB.normalize(value) ?: error("请输入6位RGB颜色");check(prefs(c).edit().putString("accent",clean).commit())}
}
