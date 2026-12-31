package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONObject

/** Production RemoteViews are scaled as a whole in preview, without control capabilities. */
class WidgetDesignEditor(private val activity: Activity,previewParent: LinearLayout,contentParent: LinearLayout,appearanceParent: LinearLayout,private val id: Int,old: WidgetRecord?,state: Bundle?,private val current: ()->WidgetTemplate,private val applyTemplate: (WidgetTemplate)->Unit) {
 private val ui=UiKit(activity)
 private val widgets=WidgetEditorUi(activity)
 private val actualStyle=VehicleWidgetProvider.style(activity,id)
 var design=runCatching {WidgetDesign.parse(state?.getString("draftDesign") ?: old?.designCode.orEmpty())}.getOrDefault(WidgetDesign.defaults(actualStyle));private set
 private var colorDraft: String?=null
 private fun previewDesign()=colorDraft?.let {design.copy(backgroundColor=it)} ?: design
 private var previewStyle=state?.getString("previewStyle") ?: actualStyle
 private val compactWindow=activity.resources.configuration.screenHeightDp<500
 private var collapsed=state?.getBoolean("previewCollapsed") ?: false
 private val preview=FrameLayout(activity)
 private val warning=ui.text("",11f,ui.secondary).apply {maxLines=2}
 private val refreshers=mutableListOf<()->Unit>()
 private val handler=android.os.Handler(android.os.Looper.getMainLooper())
 private val update=Runnable {refreshNow()}
 private val templates=activity.getSharedPreferences("widget_templates",Context.MODE_PRIVATE)
 init {
  if(old?.designCode.isNullOrBlank() && state?.getString("draftDesign")==null) design=WidgetDesign.defaults(actualStyle)
  val actions=linkedMapOf<String,()->Unit>()
  fun button(title: String,click: ()->Unit) {actions[title]=click}
  button("选择预设模板") {val all=WidgetTemplate.presets(actualStyle,VehicleProviders.active(activity));AlertDialog.Builder(activity).setTitle("选择起点").setItems(all.keys.toTypedArray()) {_,index->apply(all.values.elementAt(index))}.show()}
  button("复制其他组件的样式") {
   val records=WidgetStore.ids(activity).filter {it!=id}.mapNotNull {runCatching {WidgetStore(activity).read(it)}.getOrNull()}
   if(records.isEmpty()) {toast("没有其他已配置组件");return@button}
   AlertDialog.Builder(activity).setTitle("仅复制样式，不改变绑定车辆").setItems(records.map {"组件 #${it.id} · ${it.name}"}.toTypedArray()) {_,i->
    val r=records[i];val style=VehicleWidgetProvider.style(activity,r.id)
    runCatching {apply(WidgetTemplate(r.layoutCode.ifBlank {WidgetCustomization.encode(WidgetCustomization.defaults(style))},if(r.designCode.isBlank()) WidgetDesign.defaults(style) else WidgetDesign.parse(r.designCode),r.backgroundOpacity,r.sticker,r.stickerCode))}.onFailure {toast(it.message ?: "组件样式无效")}
   }.show()
  }
  button("保存为我的模板") {
   val name=EditText(activity).apply {hint="模板名称";filters=arrayOf(android.text.InputFilter.LengthFilter(24))}
   val d=AlertDialog.Builder(activity).setTitle("保存样式模板").setView(name).setNegativeButton("取消",null).setPositiveButton("保存",null).create()
   d.setOnShowListener {d.getButton(-1).setOnClickListener {try {val key=name.text.toString().trim();require(key.isNotEmpty()) {"请填写名称"};val t=current().copy(design=design);val saved=saved();require(saved.has(key) || saved.length()<16) {"最多保存 16 套，请先删除旧模板"};saved.put(key,t.encode());check(templates.edit().putString("saved",saved.toString()).commit());d.dismiss();toast("模板已保存")} catch(e: Exception) {toast(e.message ?: "保存失败")}}};d.show()
  }
  button("使用 / 删除我的模板") {
   val saved=saved();val names=saved.keys().asSequence().toList()
   if(names.isEmpty()) {toast("还没有保存模板");return@button}
   AlertDialog.Builder(activity).setTitle("我的模板").setItems(names.toTypedArray()) {_,i->val name=names[i]
    AlertDialog.Builder(activity).setTitle(name).setItems(arrayOf("应用","删除")) {_,choice->if(choice==0) runCatching {apply(WidgetTemplate.parse(saved.getString(name)))}.onFailure {toast("模板无效")} else {saved.remove(name);templates.edit().putString("saved",saved.toString()).apply()}}.show()
   }.show()
  }
  button("复制完整模板码") {try {val code=current().copy(design=design).encode();(activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("组件模板",code));toast("已复制外观与按钮配置，不含账号和车辆信息")} catch(e: Exception) {toast(e.message ?: "配置无效")}}
  button("导入完整模板码") {
   val field=EditText(activity).apply {hint="粘贴 chery-widget-v1:…";maxLines=4;filters=arrayOf(android.text.InputFilter.LengthFilter(24576))}
   val d=AlertDialog.Builder(activity).setTitle("导入组件模板").setView(field).setNegativeButton("取消",null).setPositiveButton("导入",null).create()
   d.setOnShowListener {d.getButton(-1).setOnClickListener {try {apply(WidgetTemplate.parse(field.text.toString().trim()));d.dismiss()} catch(e: Exception) {field.error=e.message ?: "模板码无效"}}};d.show()
  }

  val header=ui.row();ui.weighted(header,ui.text("效果预览",13f,ui.secondary,true))
  fun smallButton(title: String,click: ()->Unit): TextView = ui.text(title,12f,ui.mint,true).apply {gravity=Gravity.CENTER;minimumHeight=ui.dp(44);setPadding(ui.dp(10),0,ui.dp(10),0);ui.interactive(this,click=click)}
  header.addView(smallButton("模板") {val choices=actions.keys.toList();AlertDialog.Builder(activity).setTitle("模板与分享").setItems(choices.toTypedArray()) {_,i->actions.getValue(choices[i])()}.show()})
  header.addView(smallButton("放大") {enlarge()})
  val collapse=smallButton(if(collapsed) "展开" else "收起") {};collapse.setOnClickListener {collapsed=!collapsed;collapse.text=if(collapsed) "展开" else "收起";refreshers.forEach {it()};refresh()};if(!compactWindow) header.addView(collapse);previewParent.addView(header)
  val sizeRow=ui.row();val sizeButtons=mutableListOf<TextView>()
  listOf("small" to "2×2","wide" to "4×2","full" to "4×3").forEach {(kind,title)->
   val button=widgets.chip(title,kind==previewStyle) {previewStyle=kind;refreshers.forEach {it()};refresh()}
   sizeButtons.add(button);sizeRow.addView(button,LinearLayout.LayoutParams(0,ui.dp(36),1f).apply {setMargins(ui.dp(2),0,ui.dp(2),0)})
   refreshers.add {button.isSelected=previewStyle==kind;button.setTextColor(if(button.isSelected) ui.mint else ui.secondary);button.background=ui.shape(if(button.isSelected) 0xff263b2e.toInt() else ui.card,10);button.contentDescription="$title，${if(button.isSelected) "当前预览" else "切换预览"}"}
  }
  previewParent.addView(sizeRow);ui.space(previewParent,8)
  val previewHeight=if(activity.resources.configuration.screenHeightDp<500) 86 else 144
  previewParent.addView(preview,LinearLayout.LayoutParams(-1,ui.dp(previewHeight)))
  ui.interactive(preview) {enlarge()};preview.contentDescription="放大小组件预览，不执行车辆控制"
  ui.space(previewParent,6);previewParent.addView(warning)
  refreshers.add {sizeRow.visibility=if(collapsed || compactWindow) View.GONE else View.VISIBLE;preview.visibility=if(collapsed || compactWindow) View.GONE else View.VISIBLE;warning.visibility=if(collapsed || compactWindow) View.GONE else View.VISIBLE}

  val metrics=widgets.section(contentParent,"车况信息","最多选择 3 项；状态卡下显示为续航下方的附加小字行，经典样式下替换主区车况。")
  val metricButtons=mutableMapOf<String,TextView>()
  WidgetDesign.metricTitles.entries.toList().chunked(3).forEach {items->
   val row=ui.row()
   items.forEach {(key,title)->val chip=widgets.chip(title,key in design.metrics) {
    val next=design.metrics.toMutableList();if(key in next) next.remove(key) else if(next.size<3) next.add(key) else {toast("最多显示三项车况");return@chip}
    design=design.copy(metrics=next);refreshers.forEach {it()};refresh()
   };metricButtons[key]=chip;row.addView(chip,LinearLayout.LayoutParams(0,-2,1f).apply {setMargins(ui.dp(3),ui.dp(3),ui.dp(3),ui.dp(3))})};metrics.addView(row)
  }
  refreshers.add {metricButtons.forEach {(key,chip)->val active=key in design.metrics;chip.isSelected=active;chip.setTextColor(if(active) ui.mint else ui.secondary);chip.background=ui.shape(if(active) 0xff263b2e.toInt() else ui.card,12,if(active) ui.mint else 0xff39413e.toInt());chip.contentDescription="${WidgetDesign.metricTitles[key]}，${if(active) "已选择" else "未选择"}"}}
  val layout=widgets.section(appearanceParent,"按钮布局")
  fun select(parent: LinearLayout,label: String,values: List<String>,titles: List<String>,read: ()->String,write: (String)->Unit) {
   refreshers.add(widgets.choice(parent,label,titles,{values.indexOf(read()).coerceAtLeast(0)},{write(values[it]);refreshers.forEach {update->update()};refresh()}))
  }
  select(layout,"每行按钮",listOf("0","1","2","3","4"),listOf("自动适配","1 个","2 个","3 个","4 个"),{design.columns.toString()},{design=design.copy(columns=it.toInt())});ui.line(layout)
  select(layout,"按钮大小",listOf("compact","normal","large"),listOf("紧凑横排","标准卡片","宽松大卡片"),{design.buttonSize},{design=design.copy(buttonSize=it)})
  val colors=widgets.section(appearanceParent,"色彩与圆角")
  val colorRow=ui.row().apply {minimumHeight=ui.dp(52)}
  ui.weighted(colorRow,ui.text("背景颜色",14f))
  val swatch=View(activity);colorRow.addView(swatch,LinearLayout.LayoutParams(ui.dp(24),ui.dp(24)));ui.gap(colorRow,10)
  val colorLabel=ui.text("",13f,ui.mint);colorRow.addView(colorLabel);ui.gap(colorRow,6);colorRow.addView(ui.icon(R.drawable.ic_chevron,16,ui.secondary));colors.addView(colorRow)
  refreshers.add {val names=mapOf("forest" to "深林绿","slate" to "石板灰","blue" to "午夜蓝","warm" to "暖棕");colorLabel.text=design.backgroundColor.ifBlank {names.getValue(design.theme)};swatch.background=ui.shape(design.backgroundRGB(),6,0xff829087.toInt());colorRow.contentDescription="背景颜色，${colorLabel.text}，打开调色板"}
  ui.interactive(colorRow) {
   WidgetColorPicker.show(activity,design.backgroundRGB(),{hex->colorDraft=hex;refresh()},{hex->
    val selected=WidgetDesign.colors.entries.firstOrNull {it.value==WidgetDesign(backgroundColor=hex).backgroundRGB()}
    design=if(selected==null) design.copy(backgroundColor=hex) else design.copy(theme=selected.key,backgroundColor="")
    colorDraft=null;refreshers.forEach {it()};refresh()
   },{colorDraft=null;refresh()})
  }
  fun slider(parent: LinearLayout,label: String,min: Int,max: Int,read: ()->Int,write: (Int)->Unit) {ui.space(parent,8);refreshers.add(widgets.slider(parent,label,min,max,read,{write(it);refresh()}))}
  slider(colors,"圆角",0,28,{design.radius},{design=design.copy(radius=it)})
  slider(colors,"按钮背景不透明度 %",0,100,{design.buttonOpacity},{design=design.copy(buttonOpacity=it)})
  val text=widgets.section(appearanceParent,"文字与间距")
  slider(text,"按钮字号",9,14,{design.font},{design=design.copy(font=it)})
  slider(text,"按钮间距",0,8,{design.gap},{design=design.copy(gap=it)})
  // 图案位置/大小只在「经典样式」生效；状态卡由「车辆与车图」的车图来源决定，主区位置固定，避免一改就隐藏主区。
  val pictureHost=ui.column();appearanceParent.addView(pictureHost)
  val picture=widgets.section(pictureHost,"图案排版","仅「经典样式」使用：车辆图案和 PNG 在「车辆与车图」中选择。")
  select(picture,"图案位置",listOf("auto","header","above","below","none"),listOf("自动","标题旁","按钮上方","按钮下方","隐藏"),{design.stickerPosition},{design=design.copy(stickerPosition=it)})
  slider(picture,"图案大小 %",50,100,{design.stickerScale},{design=design.copy(stickerScale=it)})
  refreshers.add {pictureHost.visibility=if(design.mode=="classic") View.VISIBLE else View.GONE}
  ui.space(pictureHost,0)
  ui.space(appearanceParent,12);ui.label(appearanceParent,"操作确认、执行进度和失败提示始终保留。",12f,ui.secondary)
  refreshers.forEach {it()};refresh()
 }
 private fun toast(s: String) {Toast.makeText(activity,s,Toast.LENGTH_LONG).show()}
 private fun saved()=runCatching {JSONObject(templates.getString("saved","{}")!!)}.getOrDefault(JSONObject())
 private fun apply(template: WidgetTemplate) {template.validate();design=template.design;applyTemplate(template);refreshers.forEach {it()};refresh()}
 /** 切换样式模式：状态卡（默认，外观只换皮）或经典样式（旧行为）。 */
 fun setMode(value: String) {if(design.mode==value) return;design=design.copy(mode=value);refreshers.forEach {it()};refresh()}
 fun refresh() {handler.removeCallbacks(update);handler.postDelayed(update,100)}
 private fun size()=if(previewStyle==actualStyle) VehicleWidgetProvider.dimensions(activity,id,actualStyle) else (if(previewStyle=="small") 170 else 350) to (if(previewStyle=="full") 300 else 220)
 private fun record(t: WidgetTemplate)=WidgetRecord(id,"preview","preview","LVTDEMA1234567890","我的爱车 · 预览","preview",snapshot=JSONObject().put("mileageSurplus",528).put("oilSurplus",76).put("electricitySurplus",68).put("doorLock","0").put("airState","1").put("engineState","0"),status="示意车况 · 不执行控制",layoutCode=t.layout,sticker=t.sticker,stickerCode=t.stickerCode,backgroundOpacity=t.opacity,designCode=t.design.json().toString())
 private fun draw(target: FrameLayout) {
  val t=current().copy(design=previewDesign());val size=size()
  val view=VehicleWidgetProvider.views(activity,id,record(t),previewStyle,size).apply(activity,target)
  target.removeAllViews();target.addView(view,FrameLayout.LayoutParams(ui.dp(size.first),ui.dp(size.second)))
  fun fit() {if(target.width<=0 || target.height<=0) return;val scale=minOf(1f,target.width.toFloat()/ui.dp(size.first),target.height.toFloat()/ui.dp(size.second));view.pivotX=0f;view.pivotY=0f;view.scaleX=scale;view.scaleY=scale;view.translationX=(target.width-ui.dp(size.first)*scale)/2;view.translationY=(target.height-ui.dp(size.second)*scale)/2}
  view.viewTreeObserver.addOnGlobalLayoutListener(object: android.view.ViewTreeObserver.OnGlobalLayoutListener {override fun onGlobalLayout() {if(target.width>0 && target.height>0) {view.viewTreeObserver.removeOnGlobalLayoutListener(this);fit()}}})
  target.post {fit()}
  target.descendantFocusability=android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
 }
 private fun refreshNow() {
  if(activity.isDestroyed) return
  try {
   val t=current().copy(design=previewDesign());val size=size();val values=WidgetCustomization.parse(t.layout,"full");val status=design.mode!="classic";val plan=design.plan(previewStyle,values.size,size.first,size.second)
   val cap=WidgetDesign.statusCapacity(previewStyle)
   val (text,bad)=when {
    status && values.size>cap -> "状态卡下此尺寸最多 $cap 个按钮，请切到「经典样式」或减少按钮" to true
    status && !design.statusFits(previewStyle,values.size,size.first,size.second) -> "当前尺寸放不下，请减少按钮或调小字号/间距" to true
    !status && !plan.fits -> "当前尺寸放不下，请减项或调整按钮大小" to true
    !status && plan.adjusted -> "已自动减少每行数量，避免挤压" to false
    else -> "示意车况 · 点按预览可放大" to false
   }
   warning.text=text
   warning.setTextColor(if(!bad) ui.secondary else ui.orange)
   if(!collapsed && !compactWindow) draw(preview)
  } catch(e: Exception) {warning.text="请检查配置："+(e.message ?: "预览不可用")}
 }
 private fun enlarge() {
  val frame=FrameLayout(activity);val available=(activity.resources.displayMetrics.heightPixels*.60f).toInt()
  val dialog=AlertDialog.Builder(activity).setTitle("小组件效果预览").setView(frame).setPositiveButton("完成",null).create()
  dialog.setOnShowListener {frame.layoutParams=frame.layoutParams.apply {height=minOf(available,ui.dp(size().second))};runCatching {draw(frame)}.onFailure {toast("请先检查组件配置")}};dialog.show()
 }
 fun validate(layout: String): String {
  val values=WidgetCustomization.parse(layout,actualStyle);val size=VehicleWidgetProvider.dimensions(activity,id,actualStyle)
  fun fits(d: WidgetDesign)=if(d.mode=="classic") d.plan(actualStyle,values.size,size.first,size.second).fits else d.statusFits(actualStyle,values.size,size.first,size.second)
  // 尺寸偏紧时自动收紧按钮样式，而不是直接拒绝保存；仍放不下时由组件提示用户，可拉大组件或减少按钮。
  // 状态卡下按钮数量超过上限时无法靠收紧样式解决，保持原样让用户自行移除或切到经典样式。
  var candidate=design
  val overCap=candidate.mode!="classic" && values.size>WidgetDesign.statusCapacity(actualStyle)
  if(!overCap) {
   if(!fits(candidate)) candidate=candidate.copy(buttonSize="compact",font=minOf(candidate.font,10),gap=minOf(candidate.gap,1))
   if(!fits(candidate)) candidate=candidate.copy(font=9,gap=0,radius=minOf(candidate.radius,16))
  }
  design=candidate
  return candidate.validate().json().toString()
 }
 fun save(out: Bundle) {out.putString("draftDesign",design.json().toString());out.putString("previewStyle",previewStyle);out.putBoolean("previewCollapsed",collapsed)}
}
