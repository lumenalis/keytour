package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.view.*
import android.widget.*
import org.json.JSONObject
import org.json.JSONArray

class HomeCanvas(private val activity: Activity,val scope: String,private val catalog: ()->Map<String,String>,private val build: (HomeBlock,LinearLayout)->Unit,private val redraw: ()->Unit,private val contentSettings: (HomeBlock)->Unit,private val tagSources: ()->Map<String,String>,private val tagValue: (String)->String,private val paintPage: (Int,Int)->Unit,private val fileAction: (String,String?)->Unit,private val sampleValues: ()->Map<String,String>) {
 private val ui=UiKit(activity)
 private val prefs=activity.getSharedPreferences("home_canvas_v1",Context.MODE_PRIVATE)
 private var draft: MutableList<HomeBlock>?=null
 private var draftPage: HomeStyle?=null
 private fun pageStyle()=draftPage ?: runCatching {prefs.getString(scope+".page",null)?.let {HomeStyle.parse(JSONObject(it))} ?: HomeStyle()}.getOrElse {corrupt=true;HomeStyle()}
 var editing=false;private set
 private val fallback by lazy {HomeBlock.defaults()}
 private var corrupt=false
 private fun load(): List<HomeBlock> {val raw=prefs.getString(scope,null) ?: return fallback;return runCatching {HomeBlock.decode(raw)}.getOrElse {corrupt=true;fallback}}
 private fun items()=draft?.toList() ?: load()
 fun state(): String?=if(editing) JSONObject().put("blocks",JSONArray(HomeBlock.encode(items()))).put("page",pageStyle().json()).toString() else null
 fun restore(raw: String) {runCatching {if(raw.trim().startsWith("[")) HomeBlock.decode(raw) to pageStyle() else JSONObject(raw).let {HomeBlock.decode(it.getJSONArray("blocks").toString()) to HomeStyle.parse(it.getJSONObject("page"))}}.onSuccess {draft=it.first.toMutableList();draftPage=it.second;editing=true}}
 private fun commit() {val value=HomeBlock.encode(items());pageStyle().validate();check(prefs.edit().putString(scope,value).putString(scope+".page",pageStyle().json().toString()).commit());draft=null;draftPage=null;editing=false;redraw()}
 private fun change(block: HomeBlock,replacement: HomeBlock?) {val list=items().toMutableList();val index=list.indexOfFirst {it.id==block.id};if(index<0)return;if(replacement==null)list.removeAt(index) else list[index]=replacement;draft=list;redraw()}
 fun exit() {if(!editing)return;AlertDialog.Builder(activity).setTitle("退出主页编辑？").setMessage("未保存的布局调整将被放弃。").setNegativeButton("继续编辑",null).setPositiveButton("放弃更改") {_,_->draft=null;draftPage=null;editing=false;redraw()}.show()}
 fun begin() {if(!editing) {draft=load().toMutableList();draftPage=pageStyle();editing=true};redraw()}
 fun render(parent: LinearLayout) {
  val page=pageStyle().resolved(tagValue);val base=if(page.color.isBlank())ui.bg else Color.parseColor(page.color);val alpha=page.opacity/100.0
  val pageBackground=Color.rgb((Color.red(base)*alpha+Color.red(ui.bg)*(1-alpha)).toInt(),(Color.green(base)*alpha+Color.green(ui.bg)*(1-alpha)).toInt(),(Color.blue(base)*alpha+Color.blue(ui.bg)*(1-alpha)).toInt())
  val chrome=if(page.foreground.isNotBlank())Color.parseColor(page.foreground) else if(Color.red(pageBackground)*.299+Color.green(pageBackground)*.587+Color.blue(pageBackground)*.114>160)Color.BLACK else ui.white
  val info=if(page.foreground.isNotBlank() || Color.red(pageBackground)*.299+Color.green(pageBackground)*.587+Color.blue(pageBackground)*.114>160)chrome else ui.secondary
  paintPage(pageBackground,chrome)

  val bar=ui.row();ui.weighted(bar,ui.text(if(editing) "编辑主页" else "我的主页",18f,chrome,true))
  if(editing) {
   bar.addView(ui.action("取消") {draft=null;draftPage=null;editing=false;redraw()}.apply {layoutParams=LinearLayout.LayoutParams(-2,-2)});ui.gap(bar,8)
   bar.addView(ui.action("保存",true) {runCatching {commit()}.onFailure {Toast.makeText(activity,"保存失败，请重试",Toast.LENGTH_LONG).show()}}.apply {layoutParams=LinearLayout.LayoutParams(-2,-2)})
  }
  parent.addView(bar);ui.space(parent,16)
  if(corrupt) {ui.label(parent,"布局配置无法读取，暂用默认布局；保存前不会覆盖原配置。",12f,ui.orange);ui.space(parent,12)}
  if(editing) {
   val actions=ui.row();ui.weighted(actions,ui.action("添加组件",true) {library()});ui.gap(actions,8);ui.weighted(actions,ui.action("布局方案") {templates()});parent.addView(actions);ui.space(parent,10)
   ui.label(parent,"点按卡片编辑；长按拖动排序。编辑期间暂停所有卡片操作，保存后生效。",12f,info);ui.space(parent,16)
  }
  val names=catalog();val list=items();if(list.isEmpty()) {ui.label(parent,if(editing) "从“添加组件”开始搭建主页。" else "主页还没有组件，可在“设置与账号 → 实验功能 → 主页 DIY”中编辑。",14f,info);return}
  var row=ui.row().apply {gravity=Gravity.TOP};var used=0
  fun flush() {if(used>0) {if(used<12) row.addView(Space(activity),LinearLayout.LayoutParams(0,1,(12-used).toFloat()));parent.addView(row);ui.space(parent,12)};row=ui.row().apply {gravity=Gravity.TOP};used=0}
  list.forEach {block->
   val paint=block.style().resolved(tagValue);if(paint.hidden && !editing)return@forEach
   val span=if(block.kind in setOf("overview","custom","legacy_custom","window_status","tyres")) 12 else if(activity.resources.configuration.screenWidthDp<360 || activity.resources.configuration.fontScale>1.15f) maxOf(6,block.span) else block.span
   if(used+span>12)flush()
   val shell=ui.column().apply {minimumHeight=ui.dp(block.height);setPadding(ui.dp(block.padding),ui.dp(block.padding),ui.dp(block.padding),ui.dp(block.padding));val color=if(paint.color.isBlank()) ui.card else Color.parseColor(paint.color);background=ui.shape(Color.argb(paint.opacity*255/100,Color.red(color),Color.green(color),Color.blue(color)),block.radius,if(paint.border.isBlank())Color.TRANSPARENT else Color.parseColor(paint.border))}
   val name=block.title.ifBlank {names[block.kind] ?: "暂不可用组件"}
   val host=ui.column()
   if(block.title.isNotBlank()) {ui.label(host,block.title,14f,ui.white,true);ui.space(host,8)}
   build(block,host)
   // Outer card owns appearance; clear only the immediate nested presentation surface.
   if(block.kind !in setOf("custom","legacy_custom","window_status","tyres")) for(i in 0 until host.childCount) {val child=host.getChildAt(i);if(child is android.view.ViewGroup) child.background=null}
   fun appearance(v: View) {
    if(paint.foreground.isNotBlank()) {if(v is TextView)v.setTextColor(Color.parseColor(paint.foreground));if(v is ImageView && v.contentDescription.isNullOrBlank())v.imageTintList=android.content.res.ColorStateList.valueOf(Color.parseColor(paint.foreground))}
    if(v is ViewGroup) {if(paint.color.isNotBlank() || paint.opacity!=100)v.background=null;for(i in 0 until v.childCount)appearance(v.getChildAt(i))}
   };appearance(host)
   if(editing && paint.hidden) {ui.label(host,"当前条件下已隐藏 · 编辑态仍可见",12f,ui.orange);ui.space(host,6)}
   fun scale(v: View) {if(v is TextView)v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,v.textSize*block.font/100f);if(v is ViewGroup) for(i in 0 until v.childCount)scale(v.getChildAt(i))}
   scale(host)
   val layered=FrameLayout(activity).apply {minimumHeight=ui.dp((block.height-block.padding*2).coerceAtLeast(0));clipChildren=true}
   layered.addView(host,FrameLayout.LayoutParams(-1,-2));HomeTagLayers.add(activity,layered,block.tags,tagValue)
   if(editing) {
    lateinit var gestures: GestureDetector
    val stack=object: FrameLayout(activity) {
     override fun onInterceptTouchEvent(event: MotionEvent)=true
     override fun onTouchEvent(event: MotionEvent): Boolean {gestures.onTouchEvent(event);return true}
    }.apply {contentDescription="编辑$name"}
    ui.interactive(stack) {configure(block)}
    gestures=GestureDetector(activity,object: GestureDetector.SimpleOnGestureListener() {
     override fun onDown(event: MotionEvent)=true
     override fun onSingleTapUp(event: MotionEvent): Boolean {stack.performClick();return true}
     override fun onLongPress(event: MotionEvent) {stack.startDragAndDrop(android.content.ClipData.newPlainText("home-block",block.id),View.DragShadowBuilder(shell),block.id,0)}
    })
    stack.addView(layered,FrameLayout.LayoutParams(-1,-2))
    fun disable(v: View) {v.isEnabled=false;v.isFocusable=false;v.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;if(v is ViewGroup)for(i in 0 until v.childCount)disable(v.getChildAt(i))};disable(layered)
    shell.addView(stack)
    ui.space(shell,8);val footer=ui.row();val label=ui.text("$name · 编辑",11f,ui.mint,true).apply {minHeight=ui.dp(48);gravity=Gravity.CENTER_VERTICAL};ui.weighted(footer,label);ui.interactive(label) {configure(block)}
    footer.addView(ui.action("标签") {editTags(block)}.apply {textSize=12f;contentDescription="编辑"+name+"的标签";layoutParams=LinearLayout.LayoutParams(-2,-2)});shell.addView(footer)
    shell.setOnDragListener {_,event->when(event.action) {DragEvent.ACTION_DRAG_STARTED->event.localState is String;DragEvent.ACTION_DROP->{val id=event.localState as? String;val next=items().toMutableList();val source=next.firstOrNull {it.id==id};if(source!=null && id!=block.id) {draft=HomeBlock.moved(next,source.id,block.id).toMutableList();redraw()};true};else->true}}
   } else {shell.addView(layered);shell.setOnLongClickListener {begin();true}}
   if(used>0)ui.gap(row,10)
   row.addView(shell,LinearLayout.LayoutParams(0,-2,span.toFloat()));used+=span
  };flush()
 }
 private fun editTags(block: HomeBlock) {HomeTagLayers.editor(activity,block,tagSources(),tagValue,{host->build(block,host)}) {tags->change(block,block.copy(tags=tags))}}
 private fun library() {
  val options=catalog().toList();AlertDialog.Builder(activity).setTitle("组件库 · 可重复添加").setItems(options.map {it.second}.toTypedArray()) {_,i->if(items().size>=80) Toast.makeText(activity,"最多添加80个组件",Toast.LENGTH_LONG).show() else {draft=(items()+HomeBlock(kind=options[i].first,span=if(options[i].first in setOf("range","fuel","battery","electric_range","odometer","average","lock","air","engine","find")) 6 else 12)).toMutableList();redraw()}}.setNeutralButton("配置更多车控") {_,_->contentSettings(HomeBlock(kind="legacy_custom"))}.setNegativeButton("关闭",null).show()
 }
 fun importDocument(raw: ByteArray) {
  val doc=runCatching {HomeLayoutDocument.decode(raw)}.getOrElse {Toast.makeText(activity,it.message ?: "无法读取布局文件",Toast.LENGTH_LONG).show();return}
  AlertDialog.Builder(activity).setTitle("导入网页布局？").setMessage("${doc.blocks.size}个组件、${doc.blocks.sumOf {it.tags.size}}个标签。将替换当前主页草稿，保存主页后生效。文件中的预览车况不会写入App车况；自定义车控内容仍使用本机配置。").setNegativeButton("取消",null).setPositiveButton("应用到草稿") {_,_->draft=doc.blocks.toMutableList();draftPage=doc.page;editing=true;redraw()}.show()
 }
 private fun exportDocument() {runCatching {HomeLayoutDocument.encode(items(),pageStyle(),catalog(),tagSources(),sampleValues())}.fold({fileAction("export",it)},{Toast.makeText(activity,it.message ?: "导出失败",Toast.LENGTH_LONG).show()})}
 private fun templates() {
  AlertDialog.Builder(activity).setTitle("布局方案").setItems(arrayOf("恢复默认布局","清空画布","主页背景与条件","导出布局与车况（电脑编辑）","导入网页布局")) {_,i->if(i==3) exportDocument() else if(i==4) fileAction("import",null) else if(i==2) HomeStyleEditor(activity,pageStyle(),tagSources(),tagValue,page=true) {style->draftPage=style;redraw()}.show() else AlertDialog.Builder(activity).setTitle(if(i==0) "使用默认布局？" else "清空所有主页组件？").setMessage("只调整本次编辑草稿，不删除自定义车控配置；保存后才生效。").setNegativeButton("取消",null).setPositiveButton("确定") {_,_->draft=if(i==0) HomeBlock.defaults().toMutableList() else mutableListOf();redraw()}.show()}.show()
 }
 private fun editStyle(block: HomeBlock) {HomeStyleEditor(activity,block.style(),tagSources(),tagValue,build={host->build(block,host)}) {style->change(block,block.copy(color=style.base.color,opacity=style.base.opacity,border=style.base.border,foreground=style.base.foreground,hidden=style.base.hidden,rules=style.rules))}.show()}
 private fun configure(block: HomeBlock) {
  ui.sheet(activity,"编辑组件") {body,dialog->
   body.addView(ui.action("条件样式 · ${block.rules.size}条规则") {dialog.dismiss();editStyle(block)});ui.space(body,12)
   val title=EditText(activity).apply {setText(block.title);hint="自定义标题（可留空）";setTextColor(ui.white);setHintTextColor(ui.secondary);filters=arrayOf(android.text.InputFilter.LengthFilter(40))};body.addView(title);ui.space(body,16)
   var span=block.span;var height=block.height;var radius=block.radius;var padding=block.padding;var font=block.font;var opacity=block.opacity;var color=block.color
   fun slider(name: String,min: Int,max: Int,value: Int,change: (Int)->Unit) {val label=ui.text("$name $value",13f);body.addView(label);body.addView(SeekBar(activity).apply {this.max=max-min;progress=value-min;contentDescription=name;setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {override fun onProgressChanged(s: SeekBar?,v: Int,user: Boolean) {label.text="$name ${v+min}";change(v+min)};override fun onStartTrackingTouch(s: SeekBar?){};override fun onStopTrackingTouch(s: SeekBar?) {}})})}
   slider("宽度（12列）",3,12,span) {span=it};slider("最小高度（内容多时自动增高）",0,400,height) {height=it};slider("圆角",0,36,radius) {radius=it};slider("内边距",0,24,padding) {padding=it};slider("字号比例 %",80,150,font) {font=it};slider("底色不透明度 %",0,100,opacity) {opacity=it}
   body.addView(ui.action("背景调色板") {WidgetColorPicker.show(activity,if(color.isBlank()) ui.card else Color.parseColor(color),{}, {color=it},{})});ui.space(body,8)
   body.addView(ui.action("使用主题默认底色") {color=""});ui.space(body,8)
   val order=ui.row();listOf(-1 to "向前移动",1 to "向后移动").forEach {(delta,label)->ui.weighted(order,ui.action(label) {val next=items().toMutableList();val i=next.indexOfFirst {it.id==block.id};val j=(i+delta).coerceIn(0,next.lastIndex);java.util.Collections.swap(next,i,j);draft=next;dialog.dismiss();redraw()})};body.addView(order);ui.space(body,12)
   if(block.kind in setOf("custom","legacy_custom") || block.kind.startsWith("control:")) {ui.label(body,"车控内容独立保存；取消主页编辑仅撤销布局调整。",12f,ui.secondary);ui.space(body,8);body.addView(ui.action("设置车控内容") {dialog.dismiss();contentSettings(block)});ui.space(body,12)}
   body.addView(ui.action("自由标签 · ${block.tags.size}个") {val edited=block.copy(title=title.text.toString().trim(),span=span,height=height,radius=radius,padding=padding,font=font,opacity=opacity,color=color);dialog.dismiss();HomeTagLayers.editor(activity,edited,tagSources(),tagValue,{host->build(edited,host)}) {tags->change(block,edited.copy(tags=tags))}});ui.space(body,12)
   body.addView(ui.action("应用到草稿",true) {dialog.dismiss();change(block,block.copy(title=title.text.toString().trim(),span=span,height=height,radius=radius,padding=padding,font=font,opacity=opacity,color=color))});ui.space(body,8)
   body.addView(ui.action("删除此组件") {dialog.dismiss();change(block,null)})
  }
 }
}
