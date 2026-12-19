package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Base64
import android.widget.*

object QQImageDialog {
 fun demo(): Bitmap=Bitmap.createBitmap(200,72,Bitmap.Config.ARGB_8888).also {b->Canvas(b).apply {drawColor(0xffeeeeee.toInt());drawText("DEMO",20f,51f,Paint().apply {color=0xff142921.toInt();textSize=42f})}}
 fun decode(raw: String): Bitmap {
  require(raw.length<=400000) {"图片验证码过大"}
  val value=if(raw.startsWith("data:image/png;base64,")) raw.substringAfter(',') else if(raw.startsWith("data:image/jpeg;base64,")) raw.substringAfter(',') else raw
  val bytes=Base64.decode(value,Base64.DEFAULT);require(bytes.size<=262144)
  val options=BitmapFactory.Options().apply {inJustDecodeBounds=true};BitmapFactory.decodeByteArray(bytes,0,bytes.size,options);require(options.outWidth in 1..1024 && options.outHeight in 1..512)
  return BitmapFactory.decodeByteArray(bytes,0,bytes.size) ?: error("图片验证码无法显示")
 }
 fun show(a: Activity,image: Bitmap,onSend: (String)->Unit): Dialog {
  val ui=UiKit(a);val body=ui.column().apply {setPadding(ui.dp(20),ui.dp(10),ui.dp(20),ui.dp(10))}
  ui.label(body,"请人工输入图片中的字符。点击发送才会请求一次短信，不会自动识别或重发。",13f,ui.secondary)
  val picture=ImageView(a).apply {setImageBitmap(image);adjustViewBounds=true;contentDescription="QQ图片验证码"};body.addView(picture,LinearLayout.LayoutParams(-1,ui.dp(100)))
  val input=EditText(a).apply {hint="图片验证码";setSingleLine();filters=arrayOf(android.text.InputFilter.LengthFilter(12))};body.addView(input)
  val d=AlertDialog.Builder(a).setTitle("QQ图片验证").setView(ScrollView(a).apply {addView(body)}).setNegativeButton("取消",null).setPositiveButton("发送短信",null).create()
  d.setOnShowListener {d.getButton(-1).setOnClickListener {val code=input.text.toString().trim();if(!Regex("[A-Za-z0-9]{1,12}").matches(code)) input.error="请填写图片中的字符" else {d.getButton(-1).isEnabled=false;input.setText("");d.dismiss();onSend(code)}}}
  d.setOnDismissListener {input.setText("");picture.setImageDrawable(null)};d.show();return d
 }
}
