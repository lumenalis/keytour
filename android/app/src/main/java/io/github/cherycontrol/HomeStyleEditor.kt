package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.text.*
import android.view.*
import android.widget.*

class HomeStyleEditor(private val a: Activity,private val initial: HomeStyle,private val sources: Map<String,String>,private val value: (String)->String,private val page: Boolean=false,private val build: ((LinearLayout)->Unit)?=null,private val title: String?=null,private val apply: (HomeStyle)->Unit) {
 private val ui=UiKit(a)
 private var style=initial
 private var selected=-1
 private var preview=-2
 private val dialog=object: Dialog(a) {@Deprecated("Platform back callback") override fun onBackPressed() {exit()}}
 private lateinit var frame: FrameLayout
 private lateinit var body: LinearLayout
 private lateinit var selectors: LinearLayout
 private lateinit var previewChoice: Spinner
 private lateinit var hidden: TextView
 private val texts=linkedMapOf<TextView,android.content.res.ColorStateList>()
 private val icons=linkedMapOf<ImageView,android.content.res.ColorStateList?>()
 private fun button(name: String,action: ()->Unit)=ui.action(name,false,true,action).apply {textSize=13f;minHeight=ui.dp(48);setPadding(ui.dp(10),ui.dp(8),ui.dp(10),ui.dp(8));layoutParams=LinearLayout.LayoutParams(-2,-2)}
 fun show() {
  dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
  val shell=ui.column().apply {setBackgroundColor(ui.bg)}
  val head=ui.row().apply {setPadding(ui.dp(16),ui.dp(8),ui.dp(16),ui.dp(8))};head.addView(ui.iconButton(R.drawable.ic_back,"退出条件样式") {exit()});ui.gap(head,10);ui.weighted(head,ui.text(title ?: if(page) "主页背景" else "组件条件样式",19f,ui.white,true));head.addView(button("完成") {runCatching {style.validate()}.fold({dialog.dismiss();apply(style)},{Toast.makeText(a,it.message ?: "请检查规则",Toast.LENGTH_LONG).show()})});shell.addView(head)
  frame=FrameLayout(a).apply {background=ui.shape(ui.card);clipChildren=true;clipToOutline=true}
  shell.addView(frame,LinearLayout.LayoutParams(-1,ui.dp(130)).apply {setMargins(ui.dp(16),0,ui.dp(16),0)})
  val content=ui.column().apply {setPadding(ui.dp(12),ui.dp(12),ui.dp(12),ui.dp(12))}
  if(build!=null)build.invoke(content) else {ui.label(content,"主页背景预览",18f,ui.white,true);ui.space(content,12);ui.label(content,"主页底色独立设置，不改各组件自己的配色。",13f,ui.secondary)}
  fun prepare(v: View) {v.isEnabled=false;v.isFocusable=false;v.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;if(v is TextView)texts[v]=v.textColors;if(v is ImageView && v.contentDescription.isNullOrBlank())icons[v]=v.imageTintList;if(v is ViewGroup) {v.background=null;for(i in 0 until v.childCount)prepare(v.getChildAt(i))}}
  prepare(content);frame.addView(content,FrameLayout.LayoutParams(-1,-1));hidden=ui.text("此条件下组件隐藏",16f,ui.orange,true).apply {gravity=Gravity.CENTER;background=ui.shape(ui.bg)};frame.addView(hidden,FrameLayout.LayoutParams(-1,-1))
  previewChoice=Spinner(a);shell.addView(previewChoice,LinearLayout.LayoutParams(-1,ui.dp(48)).apply {setMargins(ui.dp(16),0,ui.dp(16),0)})
  selectors=ui.row();shell.addView(HorizontalScrollView(a).apply {addView(selectors);isHorizontalScrollBarEnabled=false;setPadding(ui.dp(16),0,ui.dp(16),0)},LinearLayout.LayoutParams(-1,ui.dp(48)))
  body=ui.column().apply {setPadding(ui.dp(20),ui.dp(12),ui.dp(20),ui.dp(24))};shell.addView(ScrollView(a).apply {addView(body);isVerticalScrollBarEnabled=false},LinearLayout.LayoutParams(-1,0,1f))
  dialog.setContentView(shell);dialog.setCanceledOnTouchOutside(false);dialog.window?.apply {setBackgroundDrawableResource(android.R.color.transparent);setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);if(android.os.Build.VERSION.SDK_INT>=30)setDecorFitsSystemWindows(false)}
  val callbacks=object: android.app.Application.ActivityLifecycleCallbacks {
   override fun onActivityDestroyed(activity: Activity) {if(activity===a)dialog.dismiss()}
   override fun onActivityCreated(activity: Activity,s: android.os.Bundle?){};override fun onActivityStarted(activity: Activity){};override fun onActivityResumed(activity: Activity){};override fun onActivityPaused(activity: Activity){};override fun onActivityStopped(activity: Activity){};override fun onActivitySaveInstanceState(activity: Activity,s: android.os.Bundle){}
  };a.application.registerActivityLifecycleCallbacks(callbacks);dialog.setOnDismissListener {a.application.unregisterActivityLifecycleCallbacks(callbacks)}
  ui.fitSystemBars(a,shell)
  if(android.os.Build.VERSION.SDK_INT>=30)shell.setOnApplyWindowInsetsListener {v,insets->val bars=insets.getInsets(WindowInsets.Type.systemBars());val ime=insets.getInsets(WindowInsets.Type.ime());val typing=insets.isVisible(WindowInsets.Type.ime());v.setPadding(bars.left,bars.top,bars.right,maxOf(bars.bottom,ime.bottom));frame.layoutParams=frame.layoutParams.apply {height=ui.dp(if(typing)64 else 130)};selectors.visibility=if(typing)View.GONE else View.VISIBLE;insets}
  dialog.show();dialog.window?.setLayout(-1,-1);refresh()
 }
 private fun exit() {if(style==initial)dialog.dismiss() else AlertDialog.Builder(a).setTitle("放弃样式修改？").setNegativeButton("继续编辑",null).setPositiveButton("放弃修改") {_,_->dialog.dismiss()}.show()}
 private fun paint()=if(selected<0)style.base else style.rules[selected].paint
 private fun changePaint(change: (HomePaint)->HomePaint) {if(selected<0)style=style.copy(base=change(style.base)) else style=style.copy(rules=style.rules.mapIndexed {i,r->if(i==selected)r.copy(paint=change(r.paint)) else r});preview=selected;previewChoice.setSelection(preview+2);draw()}
 private fun changeRule(change: (HomeStyleRule)->HomeStyleRule) {style=style.copy(rules=style.rules.mapIndexed {i,r->if(i==selected)change(r) else r});draw()}
 private fun draw() {
  val p=when {preview==-1->style.base;preview in style.rules.indices->style.rules[preview].paint;else->style.resolved(value)}
  val c=if(p.color.isBlank()) if(page)ui.bg else ui.card else Color.parseColor(p.color);val alpha=p.opacity/100.0;val visible=if(page)Color.rgb((Color.red(c)*alpha+Color.red(ui.bg)*(1-alpha)).toInt(),(Color.green(c)*alpha+Color.green(ui.bg)*(1-alpha)).toInt(),(Color.blue(c)*alpha+Color.blue(ui.bg)*(1-alpha)).toInt()) else Color.argb(p.opacity*255/100,Color.red(c),Color.green(c),Color.blue(c));frame.background=ui.shape(visible,16,if(p.border.isBlank())Color.TRANSPARENT else Color.parseColor(p.border))
  texts.forEach {(v,c)->v.setTextColor(if(p.foreground.isBlank()) {if(page)android.content.res.ColorStateList.valueOf(if(Color.red(visible)*.299+Color.green(visible)*.587+Color.blue(visible)*.114>160)Color.BLACK else ui.white) else c} else android.content.res.ColorStateList.valueOf(Color.parseColor(p.foreground)))};icons.forEach {(v,c)->v.imageTintList=if(p.foreground.isBlank())c else android.content.res.ColorStateList.valueOf(Color.parseColor(p.foreground))};hidden.visibility=if(p.hidden && !page)View.VISIBLE else View.GONE
 }
 private fun refresh() {
  previewChoice.adapter=ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,listOf("预览：当前车况","预览：默认样式")+style.rules.indices.map {"预览：规则 ${it+1}（不改变车况）"});previewChoice.setSelection((preview+2).coerceIn(0,style.rules.size+1));previewChoice.onItemSelectedListener=object: AdapterView.OnItemSelectedListener {override fun onNothingSelected(p: AdapterView<*>?){};override fun onItemSelected(p: AdapterView<*>?,v: View?,i: Int,id: Long) {preview=i-2;draw()}}
  selectors.removeAllViews();selectors.addView(button("默认样式") {selected=-1;preview=-1;refresh()}.apply {if(selected<0)background=ui.shape(ui.accentSurface,10,ui.mint)});style.rules.forEachIndexed {i,r->ui.gap(selectors,6);selectors.addView(button("规则 ${i+1}${if(!r.enabled) " · 停用" else ""}") {selected=i;preview=i;refresh()}.apply {if(selected==i)background=ui.shape(ui.accentSurface,10,ui.mint)})};ui.gap(selectors,6);selectors.addView(button("添加规则") {if(style.rules.size>=8)Toast.makeText(a,"最多8条规则",Toast.LENGTH_SHORT).show() else {val key=sources.keys.firstOrNull() ?: "lock";style=style.copy(rules=style.rules+HomeStyleRule(source=key,expected=value(key).take(160),paint=style.base.copy(color="#35271E")));selected=style.rules.lastIndex;preview=selected;refresh()}})
  body.removeAllViews();ui.label(body,"按顺序采用第一条命中的规则；未命中时使用默认样式。",12f,ui.secondary);ui.space(body,12)
  if(selected>=0)ruleControls()
  val p=paint();val colorRow=ui.row();listOf("默认" to "","深色" to "#1C2122","橙色" to "#35271E","红色" to "#482629").forEach {(title,color)->ui.weighted(colorRow,button(title) {changePaint {it.copy(color=color)};refresh()})};body.addView(colorRow);ui.space(body,10)
  body.addView(button("底色调色板") {WidgetColorPicker.show(a,if(paint().color.isBlank())ui.card else Color.parseColor(paint().color),{}, {color->changePaint {it.copy(color=color)};refresh()},{})})
  slider("底色不透明度 %",0,100,p.opacity) {v->changePaint {it.copy(opacity=v)}}
  val row=ui.row();ui.weighted(row,button("边框颜色") {WidgetColorPicker.show(a,if(paint().border.isBlank())ui.mint else Color.parseColor(paint().border),{}, {c->changePaint {it.copy(border=c)};refresh()},{})});ui.gap(row,6);ui.weighted(row,button("无边框") {changePaint {it.copy(border="")};refresh()});if(!page)body.addView(row)
  val text=ui.row();ui.weighted(text,button(if(page) "顶部文字颜色" else "文字与图标颜色") {WidgetColorPicker.show(a,if(paint().foreground.isBlank())ui.white else Color.parseColor(paint().foreground),{}, {c->changePaint {it.copy(foreground=c)};refresh()},{})});ui.gap(text,6);ui.weighted(text,button("恢复原色") {changePaint {it.copy(foreground="")};refresh()});body.addView(text)
  if(!page)body.addView(Switch(a).apply {this.text=if(title=="标签条件样式") "隐藏此标签（编辑时仍可见）" else "隐藏此组件（编辑时仍可见）";setTextColor(ui.white);isChecked=p.hidden;setOnCheckedChangeListener {_,v->changePaint {it.copy(hidden=v)}}})
  draw()
 }
 private fun slider(name: String,min: Int,max: Int,value: Int,change: (Int)->Unit) {val label=ui.text("$name $value",13f);body.addView(label);body.addView(SeekBar(a).apply {this.max=max-min;progress=value-min;contentDescription=name;setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {override fun onProgressChanged(s: SeekBar?,v: Int,user: Boolean){label.text="$name ${v+min}";if(user)change(v+min)};override fun onStartTrackingTouch(s: SeekBar?){};override fun onStopTrackingTouch(s: SeekBar?) {}})})}
 private fun ruleControls() {
  val r=style.rules[selected];val available=LinkedHashMap(sources).apply {if(!containsKey(r.source))put(r.source,r.source+"（未上报）")};val keys=available.keys.toList()
  body.addView(Switch(a).apply {text="启用这条规则";setTextColor(ui.white);isChecked=r.enabled;setOnCheckedChangeListener {_,v->changeRule {it.copy(enabled=v)}}})
  ui.label(body,"车况字段",12f,ui.secondary);body.addView(Spinner(a).apply {adapter=ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,available.values.toList());setSelection(keys.indexOf(r.source));onItemSelectedListener=object: AdapterView.OnItemSelectedListener {override fun onNothingSelected(p: AdapterView<*>?){};override fun onItemSelected(p: AdapterView<*>?,v: View?,i: Int,id: Long) {if(style.rules.getOrNull(selected)?.id==r.id && style.rules.getOrNull(selected)?.source!=keys[i]) {changeRule {it.copy(source=keys[i])};refresh()}}}})
  val operators=HomeStyleRule.operators.keys.toList();body.addView(Spinner(a).apply {adapter=ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,HomeStyleRule.operators.values.toList());setSelection(operators.indexOf(r.operator));onItemSelectedListener=object: AdapterView.OnItemSelectedListener {override fun onNothingSelected(p: AdapterView<*>?){};override fun onItemSelected(p: AdapterView<*>?,v: View?,i: Int,id: Long) {if(style.rules.getOrNull(selected)?.id==r.id && style.rules.getOrNull(selected)?.operator!=operators[i]) {changeRule {it.copy(operator=operators[i])};refresh()}}}})
  if(r.operator !in setOf("present","missing")) {val input=EditText(a).apply {setText(r.expected);hint=if(r.operator in setOf("eq","ne")) "比较文本" else "纯数字阈值，如 20";setTextColor(ui.white);setHintTextColor(ui.secondary);filters=arrayOf(InputFilter.LengthFilter(160));setSingleLine();addTextChangedListener(object: TextWatcher {override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int){};override fun afterTextChanged(s: Editable?){};override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int){if(style.rules.getOrNull(selected)?.id==r.id)changeRule {it.copy(expected=s.toString().trim())}}})};body.addView(input);body.addView(button("填入当前车况值") {val v=value(style.rules[selected].source);input.setText(if(style.rules[selected].operator in setOf("eq","ne"))v.take(160) else HomeStyleRule.numeric(style.rules[selected].source,v)?.toPlainString().orEmpty())})}
  ui.label(body,"油量/电量阈值单位为 %，里程为 km；原始字段使用其原单位。未上报不参与普通比较。",11f,ui.secondary)
  val order=ui.row();listOf(-1 to "优先匹配",1 to "延后匹配").forEach {(delta,title)->ui.weighted(order,button(title) {val list=style.rules.toMutableList();val target=(selected+delta).coerceIn(0,list.lastIndex);java.util.Collections.swap(list,selected,target);style=style.copy(rules=list);selected=target;preview=selected;refresh()})};body.addView(order)
  body.addView(button("删除这条规则") {style=style.copy(rules=style.rules.filterIndexed {i,_->i!=selected});selected=-1;preview=-1;refresh()});ui.space(body,12)
 }
}
