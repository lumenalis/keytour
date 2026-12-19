package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.*

/** Shared controls for the widget editor, using the app's existing garage palette. */
class WidgetEditorUi(val activity: Activity) {
 val ui=UiKit(activity)
 fun section(parent: LinearLayout,title: String,hint: String=""): LinearLayout {
  ui.space(parent,16);ui.label(parent,title,14f,ui.white,true)
  if(hint.isNotBlank()) {ui.space(parent,5);ui.label(parent,hint,12f,ui.secondary)}
  ui.space(parent,10)
  return ui.panel(14,ui.card,18).also {parent.addView(it)}
 }
 fun action(title: String,primary: Boolean=false,click: ()->Unit)=ui.action(title,primary,click=click).apply {textSize=14f;minimumHeight=ui.dp(48)}
 fun choice(parent: LinearLayout,label: String,titles: List<String>,selected: ()->Int,changed: (Int)->Unit): ()->Unit {
  val row=ui.row().apply {minimumHeight=ui.dp(52);setPadding(ui.dp(2),ui.dp(6),ui.dp(2),ui.dp(6))}
  ui.weighted(row,ui.text(label,14f,ui.white))
  val value=ui.text("",13f,ui.mint).apply {gravity=Gravity.END;maxLines=2}
  row.addView(value,LinearLayout.LayoutParams(ui.dp(145),-2));ui.gap(row,4);row.addView(ui.icon(R.drawable.ic_chevron,16,ui.secondary))
  val update={value.text=titles[selected().coerceIn(titles.indices)];row.contentDescription="$label，${value.text}";Unit}
  ui.interactive(row) {AlertDialog.Builder(activity).setTitle(label).setSingleChoiceItems(titles.toTypedArray(),selected()) {dialog,index->changed(index);update();dialog.dismiss()}.setNegativeButton("取消",null).show()}
  parent.addView(row);update();return update
 }
 fun slider(parent: LinearLayout,label: String,min: Int,max: Int,read: ()->Int,write: (Int)->Unit): ()->Unit {
  val row=ui.row();ui.weighted(row,ui.text(label,14f));val value=ui.text("",13f,ui.mint,true);row.addView(value);parent.addView(row)
  val bar=SeekBar(activity).apply {this.max=max-min;progressTintList=ColorStateList.valueOf(ui.mint);thumbTintList=ColorStateList.valueOf(ui.mint);minimumHeight=ui.dp(44)}
  parent.addView(bar,LinearLayout.LayoutParams(-1,ui.dp(44)))
  var syncing=false
  bar.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {override fun onProgressChanged(b: SeekBar?,v: Int,user: Boolean) {value.text=(v+min).toString();bar.contentDescription="$label，${v+min}";if(!syncing && user) write(v+min)};override fun onStartTrackingTouch(b: SeekBar?) {};override fun onStopTrackingTouch(b: SeekBar?) {}})
  val update={syncing=true;bar.progress=read()-min;value.text=read().toString();bar.contentDescription="$label，${read()}";syncing=false;Unit};update();return update
 }
 fun chip(text: String,selected: Boolean,click: ()->Unit)=ui.text(text,13f,if(selected) ui.mint else ui.secondary,true).apply {
  gravity=Gravity.CENTER;minimumHeight=ui.dp(44);setPadding(ui.dp(8),ui.dp(8),ui.dp(8),ui.dp(8))
  background=ui.shape(if(selected) 0xff263b2e.toInt() else ui.card,12,if(selected) ui.mint else 0xff39413e.toInt())
  isSelected=selected;contentDescription="$text，${if(selected) "已选择" else "未选择"}";ui.interactive(this,click=click)
 }
}
