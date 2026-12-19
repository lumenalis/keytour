package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.widget.*
import java.util.Locale

/** RGB color only; the widget's existing independent opacity remains authoritative. */
object WidgetColorPicker {
 fun show(activity: Activity,initial: Int,onPreview: (String)->Unit,onApply: (String)->Unit,onCancel: ()->Unit,title: String="背景调色板",sampleLabel: String="组件底色预览",help: String="拖动色板调节饱和度和明暗。透明度仍在外观页单独调整。") {
  val ui=UiKit(activity)
  val hsv=FloatArray(3);Color.colorToHSV(initial,hsv)
  val body=ui.column().apply {setPadding(ui.dp(20),ui.dp(8),ui.dp(20),ui.dp(8))}
  val scroll=ScrollView(activity).apply {addView(body)}
  val sample=ui.text(sampleLabel,15f,ui.white,true).apply {gravity=Gravity.CENTER;minHeight=ui.dp(52)};body.addView(sample)
  ui.space(body,12)
  val hex=EditText(activity).apply {setSingleLine();hint="#RRGGBB";textSize=14f;filters=arrayOf(android.text.InputFilter.LengthFilter(9));inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS;imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_DONE;contentDescription="颜色十六进制，格式 #RRGGBB"}
  var updating=false
  lateinit var plane: ColorPlane
  val hue=SeekBar(activity).apply {max=360;contentDescription="色相";splitTrack=false;progressDrawable=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(Color.RED,Color.YELLOW,Color.GREEN,Color.CYAN,Color.BLUE,Color.MAGENTA,Color.RED)).apply {cornerRadius=ui.dp(8).toFloat()}}
  fun value()=String.format(Locale.ROOT,"#%06X",Color.HSVToColor(hsv) and 0xffffff)
  fun update(notify: Boolean,writeHex: Boolean=true) {
   val color=Color.HSVToColor(hsv);sample.background=ui.shape(color,14)
   val light=WidgetDesign(backgroundColor=value()).lightBackground();sample.setTextColor(if(light) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
   hue.thumbTintList=ColorStateList.valueOf(Color.HSVToColor(floatArrayOf(hsv[0],1f,1f)))
   updating=true;hue.progress=hsv[0].toInt();if(writeHex) {hex.setText(value());hex.setSelection(hex.text.length);hex.error=null};updating=false
   plane.invalidate();if(notify) onPreview(value())
  }
  plane=ColorPlane(activity,hsv) {update(true)}
  body.addView(plane,LinearLayout.LayoutParams(-1,ui.dp(if(activity.resources.configuration.screenHeightDp<500) 100 else 156)))
  ui.space(body,8);ui.label(body,"色相",12f,ui.secondary);body.addView(hue,LinearLayout.LayoutParams(-1,ui.dp(44)))
  hue.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {override fun onProgressChanged(b: SeekBar?,v: Int,user: Boolean) {if(user && !updating) {hsv[0]=v.toFloat();update(true)}};override fun onStartTrackingTouch(b: SeekBar?) {};override fun onStopTrackingTouch(b: SeekBar?) {}})
  ui.label(body,"常用颜色",12f,ui.secondary)
  val palette=listOf(0xff141e1c.toInt(),0xff222936.toInt(),0xff14263d.toInt(),0xff35271e.toInt(),0xff6d365e.toInt(),0xffa7d9bd.toInt(),0xfff4ecd7.toInt(),Color.WHITE)
  palette.chunked(4).forEach {colors->val row=ui.row();colors.forEach {color->
   val swatch=View(activity).apply {background=ui.shape(color,12,0xff839087.toInt());contentDescription="选择颜色 "+String.format(Locale.ROOT,"#%06X",color and 0xffffff);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO}
   val touch=FrameLayout(activity).apply {contentDescription=swatch.contentDescription;ui.interactive(this) {Color.colorToHSV(color,hsv);update(true)};addView(swatch,FrameLayout.LayoutParams(-1,ui.dp(32),Gravity.CENTER).apply {setMargins(ui.dp(4),0,ui.dp(4),0)})}
   row.addView(touch,LinearLayout.LayoutParams(0,ui.dp(48),1f))
  };body.addView(row)}
  ui.space(body,8);ui.label(body,"颜色代码",12f,ui.secondary);body.addView(hex)
  ui.label(body,help,11f,ui.secondary)
  hex.addTextChangedListener(object: TextWatcher {override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int) {};override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int) {if(!updating && Regex("#[0-9a-fA-F]{6}").matches(s.toString())) {Color.colorToHSV(Color.parseColor(s.toString()),hsv);update(true,false)}};override fun afterTextChanged(s: Editable?) {}})
  var applied=false
  val dialog=AlertDialog.Builder(activity).setTitle(title).setView(scroll).setNegativeButton("取消",null).setPositiveButton("应用",null).create()
  dialog.setOnDismissListener {if(!applied) onCancel()}
  dialog.setOnShowListener {
   dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
   dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
    if(!Regex("#[0-9a-fA-F]{6}").matches(hex.text.toString())) {hex.error="请输入完整的 #RRGGBB 颜色";return@setOnClickListener}
    applied=true;onApply(hex.text.toString().uppercase(Locale.ROOT));dialog.dismiss()
   }
   val decor=dialog.window!!.decorView
   decor.viewTreeObserver.addOnGlobalLayoutListener {
    val visible=Rect();decor.getWindowVisibleDisplayFrame(visible)
    val height=minOf(ui.dp(374),maxOf(ui.dp(24),visible.height()-ui.dp(156)))
    if(scroll.layoutParams.height!=height) scroll.layoutParams=scroll.layoutParams.apply {this.height=height}
   }
  }
  update(false);dialog.show()
 }

 private class ColorPlane(activity: Activity,private val hsv: FloatArray,private val changed: ()->Unit): View(activity) {
  private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
  private val density=resources.displayMetrics.density
  init {contentDescription="饱和度与明暗色板，左右调整饱和度，上下调整明暗";isFocusable=true;if(android.os.Build.VERSION.SDK_INT<28) setLayerType(LAYER_TYPE_SOFTWARE,null)}
  override fun onDraw(canvas: Canvas) {
   val hue=Color.HSVToColor(floatArrayOf(hsv[0],1f,1f))
   paint.style=Paint.Style.FILL;paint.shader=ComposeShader(LinearGradient(0f,0f,width.toFloat(),0f,Color.WHITE,hue,Shader.TileMode.CLAMP),LinearGradient(0f,0f,0f,height.toFloat(),Color.WHITE,Color.BLACK,Shader.TileMode.CLAMP),PorterDuff.Mode.MULTIPLY)
   canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint);paint.shader=null
   val x=hsv[1]*width;val y=(1-hsv[2])*height
   paint.style=Paint.Style.STROKE;paint.strokeWidth=3*density;paint.color=Color.BLACK;canvas.drawCircle(x,y,7*density,paint)
   paint.strokeWidth=1.5f*density;paint.color=Color.WHITE;canvas.drawCircle(x,y,7*density,paint)
  }
  override fun onTouchEvent(event: MotionEvent): Boolean {
   if(event.actionMasked==MotionEvent.ACTION_CANCEL) {parent.requestDisallowInterceptTouchEvent(false);return true}
   if(event.actionMasked in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP)) {
    parent.requestDisallowInterceptTouchEvent(event.actionMasked!=MotionEvent.ACTION_UP)
    hsv[1]=(event.x/width.coerceAtLeast(1)).coerceIn(0f,1f);hsv[2]=(1-event.y/height.coerceAtLeast(1)).coerceIn(0f,1f);invalidate();changed()
    if(event.actionMasked==MotionEvent.ACTION_UP) performClick();return true
   };return super.onTouchEvent(event)
  }
  override fun performClick(): Boolean {super.performClick();return true}
  override fun onKeyDown(keyCode: Int,event: KeyEvent): Boolean {
   when(keyCode) {KeyEvent.KEYCODE_DPAD_LEFT->hsv[1]=(hsv[1]-.03f).coerceAtLeast(0f);KeyEvent.KEYCODE_DPAD_RIGHT->hsv[1]=(hsv[1]+.03f).coerceAtMost(1f);KeyEvent.KEYCODE_DPAD_UP->hsv[2]=(hsv[2]+.03f).coerceAtMost(1f);KeyEvent.KEYCODE_DPAD_DOWN->hsv[2]=(hsv[2]-.03f).coerceAtLeast(0f);else->return super.onKeyDown(keyCode,event)}
   changed();invalidate();return true
  }
 }
}
