package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.widget.*

class WidgetCustomizationEditor(private val activity: Activity,parent: LinearLayout,id: Int,old: WidgetRecord?,state: Bundle?,previewParent: LinearLayout,tabsParent: LinearLayout,binding: View) {
 private val ui=UiKit(activity)
 private val widgets=WidgetEditorUi(activity)
 private val style=VehicleWidgetProvider.style(activity,id)
 private var designer: WidgetDesignEditor?=null
 private var selectedPage=(state?.getInt("editorPage") ?: 0).coerceIn(0,2)
 private val originalLayout=old?.layoutCode.orEmpty()
 private val selected=runCatching {WidgetCustomization.parse(state?.getString("draftLayout") ?: old?.layoutCode.orEmpty(),"full")}.getOrDefault(emptyList()).toMutableList().apply {if(state?.getString("draftLayout")==null && old?.layoutCode.isNullOrBlank()) {clear();addAll(WidgetCustomization.defaults(style).filter {WidgetCustomization.available(it,VehicleProviders.active(activity))})}}
 private var opacityValue=(state?.getInt("draftOpacity") ?: old?.backgroundOpacity ?: 100).coerceIn(0,100)
 private var stickerKind=state?.getString("draftSticker") ?: old?.sticker ?: "auto"
 private var pngCode=state?.getString("draftStickerCode") ?: old?.stickerCode.orEmpty()
 private val rows=ui.column()
 private val count=ui.text("",12f,ui.secondary)
 private val image=ImageView(activity).apply {scaleType=ImageView.ScaleType.FIT_CENTER}
 private val message=ui.text("",12f,ui.secondary)
 private val refreshers=mutableListOf<()->Unit>()
 private val pages=List(3) {ui.column()}
 private val modes=listOf("status" to "状态卡 · 推荐","classic" to "经典样式")
 private val modeChips=mutableListOf<TextView>()
 private var autoUpgradeNote: TextView?=null
 @Volatile private var importing=false
 private fun isStatus()=(designer?.design?.mode ?: "status")!="classic"
 private fun capNow()=if(isStatus()) WidgetDesign.statusCapacity(style) else WidgetCustomization.capacity(style)
 private fun syncModeUi() {
  val current=designer?.design?.mode ?: "status"
  modeChips.forEachIndexed {i,chip->
   val active=modes[i].first==current
   chip.isSelected=active
   chip.setTextColor(if(active) ui.mint else ui.secondary)
   chip.background=ui.shape(if(active) 0xff263b2e.toInt() else ui.card,12,if(active) ui.mint else 0xff39413e.toInt())
   chip.contentDescription="样式：${modes[i].second}${if(active) "，当前" else ""}"
  }
  autoUpgradeNote?.visibility=if(current=="status") View.VISIBLE else View.GONE
 }
 init {
  val tabs=ui.row();val titles=listOf("内容","外观","车辆与车图");val tabViews=mutableListOf<TextView>()
  fun showPage(page: Int) {selectedPage=page;pages.forEachIndexed {i,v->v.visibility=if(i==page) View.VISIBLE else View.GONE};tabViews.forEachIndexed {i,v->v.isSelected=i==page;v.setTextColor(if(i==page) ui.bg else ui.secondary);v.background=ui.shape(if(i==page) ui.mint else ui.card,12);v.contentDescription="${titles[i]}，${if(i==page) "当前页" else "切换分页"}"};(parent.parent as? ScrollView)?.scrollTo(0,0)}
  // 样式模式放在最上面：状态卡（默认，主区始终保留）/ 经典样式（旧行为，手动选择）。
  ui.label(tabsParent,"样式",12f,ui.secondary,true);ui.space(tabsParent,6)
  val modeRow=ui.row()
  modes.forEachIndexed {i,(key,title)->
   val chip=widgets.chip(title,false) {if(designer?.design?.mode!=key) {designer?.setMode(key);syncModeUi();redraw();updateImage()}}
   modeChips.add(chip)
   modeRow.addView(chip,LinearLayout.LayoutParams(0,ui.dp(40),1f).apply {setMargins(ui.dp(2),0,ui.dp(2),0)})
  }
  tabsParent.addView(modeRow);ui.space(tabsParent,4)
  val note=ui.label(tabsParent,"已自动切换为状态卡，旧的颜色、圆角与按钮参数继续沿用；经典设置仍保留在「经典样式」中。",11f,ui.secondary).apply {visibility=View.GONE}
  autoUpgradeNote=note;ui.space(tabsParent,4)
  titles.forEachIndexed {i,title->val v=widgets.chip(title,i==selectedPage) {showPage(i)};tabViews.add(v);tabs.addView(v,LinearLayout.LayoutParams(0,ui.dp(44),1f).apply {setMargins(ui.dp(2),0,ui.dp(2),0)})};tabsParent.addView(tabs)
  pages.forEach {parent.addView(it)}
  val buttons=widgets.section(pages[0],"控制按钮","长按拖动排序，或点击右侧菜单调整。")
  buttons.addView(count);ui.space(buttons,8);buttons.addView(rows)
  buttons.addView(widgets.action("添加控制按钮") {addAction()})
  buttons.addView(widgets.action("合并成对开关按钮") {
   val merged=WidgetCustomization.mergeSwitches(selected)
   if(merged.size==selected.size) Toast.makeText(activity,"没有成对开关；可直接添加车锁、空调或发动机开关",Toast.LENGTH_LONG).show()
   else AlertDialog.Builder(activity).setTitle("合并为状态开关？").setMessage("${selected.size} 个按钮将变为 ${merged.size} 个；其他布局和外观保留。点击保存到桌面后生效。").setNegativeButton("取消",null).setPositiveButton("合并") {_,_->selected.clear();selected.addAll(merged);redraw()}.show()
  });redraw()
  val opacity=widgets.section(pages[1],"组件背景","只改变背景透明度，文字和图标保持清晰。")
  refreshers.add(widgets.slider(opacity,"不透明度 %",0,100,{opacityValue},{opacityValue=it;designer?.refresh()}))
  designer=WidgetDesignEditor(activity,previewParent,pages[0],pages[1],id,old,state,{template()}) {t->
   selected.clear();selected.addAll(WidgetCustomization.parse(t.layout,"full"));opacityValue=t.opacity;stickerKind=t.sticker;pngCode=t.stickerCode
   refreshers.forEach {it()};redraw();updateImage();syncModeUi()
  }
  // 旧版保存过自定义外观的组件：现在默认按状态卡重绘，顶部提示一次（切到经典样式后隐藏）。
  val oldDesign=old?.designCode?.takeIf {it.isNotBlank()}?.let {runCatching {WidgetDesign.parse(it)}.getOrNull()}
  if(oldDesign!=null && oldDesign.mode=="status" && !WidgetDesign.isDefaultAppearance(oldDesign,style=="small")) autoUpgradeNote?.visibility=View.VISIBLE
  syncModeUi()
  val advanced=widgets.section(pages[0],"布局码")
  advanced.addView(widgets.action("导入 / 复制布局码") {layoutCodeDialog()})
  pages[2].addView(binding)
  val art=widgets.section(pages[2],"车辆车图","状态卡下显示在电量右侧；经典样式下可按「外观 → 图案排版」调整位置与大小。")
  val kinds=listOf("auto","none","car","suv","custom")
  refreshers.add(widgets.choice(art,"车辆图案",listOf("自动（跟随首页）","不显示","轿车","SUV","自定义 PNG"),{kinds.indexOf(stickerKind).coerceAtLeast(0)},{stickerKind=kinds[it];updateImage();designer?.refresh()}))
  art.addView(image,LinearLayout.LayoutParams(-1,ui.dp(72)));art.addView(message);ui.space(art,8)
  art.addView(widgets.action("从文件选择 PNG") {activity.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png"),904)})
  ui.space(art,8);art.addView(widgets.action("导入 / 复制贴纸码") {stickerCodeDialog()})
  ui.space(art,8);ui.label(art,"透明 PNG 最大 512 KB、1024×1024。图片保存在本机。",11f,ui.secondary)
  showPage(selectedPage);updateImage()
 }
 private fun template()=WidgetTemplate(WidgetCustomization.encode(selected),designer?.design ?: WidgetDesign.defaults(style),opacityValue,stickerKind,if(stickerKind=="custom") pngCode else "")
 fun differsFrom(old: WidgetRecord?): Boolean {
  if(old==null) return true
  return runCatching {
   val original=WidgetTemplate(old.layoutCode.ifBlank {WidgetCustomization.encode(WidgetCustomization.defaults(style))},if(old.designCode.isBlank()) WidgetDesign.defaults(style) else WidgetDesign.parse(old.designCode),old.backgroundOpacity,old.sticker,if(old.sticker=="custom") old.stickerCode else "")
   template().encode()!=original.encode()
  }.getOrDefault(true)
 }
 fun designCode()=designer!!.validate(template().layout)
 private fun toast(text: String) {Toast.makeText(activity,text,Toast.LENGTH_LONG).show()}
 private fun addAction() {
  val cap=capNow()
  if(selected.size>=cap) {
   if(isStatus() && style!="small") {
    AlertDialog.Builder(activity).setTitle("状态卡最多 $cap 个按钮")
     .setMessage("状态卡会始终显示电量、续航、进度条和车图，在 4×3 上最多放 $cap 个按钮（4×2 为 4 个）。要添加更多按钮，可切换到「经典样式」（会隐藏电量主区）。")
     .setNegativeButton("取消",null)
     .setPositiveButton("切到经典并继续") {_,_->designer?.setMode("classic");syncModeUi();redraw();updateImage();addAction()}
     .show()
   } else toast("当前尺寸最多 $cap 个按钮")
   return
  }
  val options=WidgetCustomization.actions.keys.filter {it !in selected && WidgetCustomization.available(it,VehicleProviders.active(activity))}
  AlertDialog.Builder(activity).setTitle("添加控制按钮").setItems(options.map {WidgetCustomization.actions.getValue(it)}.toTypedArray()) {_,index->selected.add(options[index]);redraw()}.setNegativeButton("取消",null).show()
 }
 private fun move(from: Int,to: Int) {if(from !in selected.indices || to !in selected.indices || from==to)return;val value=selected.removeAt(from);selected.add(to,value);redraw()}
 private fun redraw() {
  designer?.refresh();val cap=capNow();val status=isStatus()
  count.text="${selected.size} 个按钮 · 最多 $cap（${if(status) "状态卡" else "经典样式"}）"+(if(selected.size>cap) " · 超出部分不显示，请移除或切经典" else "")
  rows.removeAllViews()
  if(selected.isEmpty()) {ui.label(rows,"暂未添加按钮，可作为纯展示组件。",12f,ui.secondary);ui.space(rows,12)}
  selected.forEachIndexed {i,key->
   val row=ui.row().apply {minimumHeight=ui.dp(52)}
   row.addView(ui.text((i+1).toString(),12f,ui.mint,true),LinearLayout.LayoutParams(ui.dp(28),-2))
   ui.weighted(row,ui.text(WidgetCustomization.actions.getValue(key),14f))
   val menu=ui.iconButton(R.drawable.ic_down,"${WidgetCustomization.actions[key]}操作菜单") {}
   menu.setOnClickListener {val popup=PopupMenu(activity,menu);popup.menu.add("上移").isEnabled=i>0;popup.menu.add("下移").isEnabled=i<selected.lastIndex;popup.menu.add("移除");popup.setOnMenuItemClickListener {item->when(item.title) {"上移"->move(selected.indexOf(key),selected.indexOf(key)-1);"下移"->move(selected.indexOf(key),selected.indexOf(key)+1);else->{selected.remove(key);redraw()}};true};popup.show()};row.addView(menu)
   row.setOnLongClickListener {it.startDragAndDrop(ClipData.newPlainText("widget-order",key),View.DragShadowBuilder(it),key,0);true}
   row.setOnDragListener {_,event->when(event.action) {DragEvent.ACTION_DRAG_STARTED->event.localState is String;DragEvent.ACTION_DROP->{(event.localState as? String)?.let {move(selected.indexOf(it),selected.indexOf(key))};true};else->true}}
   rows.addView(row);if(i<selected.lastIndex) ui.line(rows,28)
  }
 }
 private fun copy(title: String,text: String) {(activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(title,text));toast("已复制$title")}
 private fun layoutCodeDialog() {
  val input=EditText(activity).apply {setText(WidgetCustomization.encode(selected));maxLines=4;filters=arrayOf(android.text.InputFilter.LengthFilter(513))}
  val dialog=AlertDialog.Builder(activity).setTitle("按钮布局码").setMessage("兼容 iOS 布局码，仅修改按钮内容与顺序。").setView(input).setNeutralButton("复制当前") {_,_->copy("布局码",WidgetCustomization.encode(selected))}.setNegativeButton("取消",null).setPositiveButton("应用",null).create()
  dialog.setOnShowListener {dialog.getButton(-1).setOnClickListener {try {val values=WidgetCustomization.parse(input.text.toString(),style);selected.clear();selected.addAll(values);redraw();dialog.dismiss()} catch(e: Exception) {input.error=e.message ?: "布局码无效"}}};dialog.show()
 }
 private fun stickerCodeDialog() {
  val input=EditText(activity).apply {hint="chery-png:…";setText(pngCode);maxLines=4;filters=arrayOf(android.text.InputFilter.LengthFilter(16400))}
  val dialog=AlertDialog.Builder(activity).setTitle("PNG 贴纸码").setView(input).setNeutralButton("复制当前") {_,_->if(WidgetPngCode.decode(pngCode)!=null) copy("贴纸码",pngCode) else toast("请先选择有效 PNG")}.setNegativeButton("取消",null).setPositiveButton("应用",null).create()
  dialog.setOnShowListener {dialog.getButton(-1).setOnClickListener {val value=input.text.toString().trim();if(WidgetPngCode.decode(value)==null || WidgetStickerImage.bitmap(value)==null) input.error="贴纸码无效，请检查 PNG" else {pngCode=value;stickerKind="custom";refreshers.forEach {it()};updateImage();designer?.refresh();dialog.dismiss()}}};dialog.show()
 }
 private fun updateImage() {
  val mode=designer?.design?.mode ?: "status"
  image.visibility=if(stickerKind=="none") View.GONE else View.VISIBLE
  if(stickerKind=="custom") {val bitmap=runCatching {WidgetStickerImage.bitmap(pngCode)}.getOrNull();image.setImageBitmap(bitmap);message.text=if(bitmap==null) "请从文件选择 PNG，或导入贴纸码" else "透明 PNG 已就绪"}
  else {image.setImageResource(if(stickerKind=="car") R.drawable.widget_sedan else R.drawable.widget_car);message.text=when {stickerKind=="none"->"已隐藏车辆图案";mode=="classic"->"图案位置与大小可在「外观」中调整";else->"状态卡自动跟随首页车图（360 车模或默认车图）；位置与大小仅在「经典样式」可调"}}
 }
 fun values(): Triple<String,String,String> {
  check(!importing) {"图片正在导入，请稍候"}
  val code=if(originalLayout.isBlank() && selected==WidgetCustomization.defaults(style)) "" else WidgetCustomization.encode(selected);WidgetCustomization.parse(code,style)
  if(stickerKind=="custom") {require(WidgetPngCode.decode(pngCode)!=null) {"请选择有效 PNG"};val bitmap=WidgetStickerImage.bitmap(pngCode) ?: error("PNG 无法解码");bitmap.recycle()}
  return Triple(code,stickerKind,if(stickerKind=="custom") pngCode else "")
 }
 fun backgroundOpacity()=opacityValue
 fun save(out: Bundle) {designer?.save(out);out.putInt("editorPage",selectedPage);out.putInt("draftOpacity",opacityValue);out.putString("draftLayout",WidgetCustomization.encode(selected));out.putString("draftSticker",stickerKind);out.putString("draftStickerCode",pngCode)}
 fun import(uri: Uri) {
  if(importing) return
  if(uri.scheme!="content") {toast("请通过文件选择器选择 PNG");return};importing=true;message.text="正在处理 PNG…"
  Thread {
   try {
    val bytes=activity.contentResolver.openInputStream(uri)?.use {input->val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
     while(out.size()<=WidgetPngCode.maxInput) {val n=input.read(buffer,0,minOf(buffer.size,WidgetPngCode.maxInput+1-out.size()));if(n<0)break;out.write(buffer,0,n)}
     out.toByteArray()} ?: error("无法读取文件")
    val code=WidgetStickerImage.importPng(bytes)
    activity.runOnUiThread {if(!activity.isDestroyed) {pngCode=code;stickerKind="custom";refreshers.forEach {it()};updateImage();designer?.refresh()}}
   } catch(e: Exception) {activity.runOnUiThread {if(!activity.isDestroyed) {message.text=e.message ?: "PNG 导入失败";toast(message.text.toString())}}}
   finally {importing=false}
  }.start()
 }
}
