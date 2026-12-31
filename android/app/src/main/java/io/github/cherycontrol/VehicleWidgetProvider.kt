package io.github.cherycontrol
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.net.Uri
import android.widget.RemoteViews

open class VehicleWidgetProvider: AppWidgetProvider() {
 override fun onUpdate(c: Context,m: AppWidgetManager,ids: IntArray) {runCatching {WidgetRefreshSchedule.ensure(c)};ids.forEach {runCatching {render(c,it)}}}
 override fun onAppWidgetOptionsChanged(c: Context,m: AppWidgetManager,id: Int,options: Bundle) {render(c,id)}
 override fun onDeleted(c: Context,ids: IntArray) {ids.forEach {runCatching {WidgetStore(c).remove(it)}};runCatching {WidgetRefreshSchedule.ensure(c)}}
 companion object {
  val providers=listOf(VehicleWidgetProvider::class.java,VehicleSmallWidgetProvider::class.java,VehicleWideWidgetProvider::class.java)
  fun owns(c: Context,id: Int)=AppWidgetManager.getInstance(c).getAppWidgetInfo(id)?.provider in providers.map {android.content.ComponentName(c,it)}
  fun style(c: Context,id: Int): String {
   val manager=AppWidgetManager.getInstance(c)
   val provider=manager.getAppWidgetInfo(id)?.provider?.className
   if(provider==VehicleSmallWidgetProvider::class.java.name) return "small"
   if(provider==VehicleWideWidgetProvider::class.java.name) return "wide"
   val options=manager.getAppWidgetOptions(id)
   return if(options.containsKey(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) && options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)<180) "wide" else "full"
  }
  fun renderAll(c: Context) {WidgetStore.ids(c).forEach {render(c,it)}}
  fun render(c: Context,id: Int) {
   if(!owns(c,id)) return
   AppWidgetManager.getInstance(c).updateAppWidget(id,views(c,id))
  }
  fun dimensions(c: Context,id: Int,style: String): Pair<Int,Int> {
   val options=AppWidgetManager.getInstance(c).getAppWidgetOptions(id)
   val landscape=c.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
   return (options.getInt(if(landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf {it>0} ?: if(style=="small") 170 else 350) to
    (options.getInt(if(landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf {it>0} ?: if(style=="full") 300 else 220)
  }
  private fun rowLayoutFor(height: Int): Int = when(height) {
   28->R.layout.widget_dynamic_row_28;36->R.layout.widget_dynamic_row;40->R.layout.widget_dynamic_row_40;48->R.layout.widget_dynamic_row_48
   56->R.layout.widget_dynamic_row_56;64->R.layout.widget_dynamic_row_64;72->R.layout.widget_dynamic_row_72;80->R.layout.widget_dynamic_row_80
   else->R.layout.widget_dynamic_row
  }
  fun views(c: Context,id: Int,draft: WidgetRecord?=null,previewStyle: String?=null,previewSize: Pair<Int,Int>?=null): RemoteViews {
   val preview=previewStyle!=null
   val r=draft ?: runCatching {WidgetStore(c).read(id)}.getOrNull()
   val inactive=!preview && r!=null && VehicleProviders.active(c)!=r.provider
   val valid=r!=null && (preview || WidgetFollow.matches(r,runCatching {WidgetFollow.target(c)}.getOrNull()) && runCatching {VehicleProviders.active(c)==r.provider && WidgetStore.currentAccount(c,r.provider)==r.account}.getOrDefault(false))
   val pending=if(valid && !preview) runCatching {WidgetStore.pending(c)}.getOrNull() else null
   val style=previewStyle ?: style(c,id);val legacy=r?.layoutCode.isNullOrBlank()
   val savedDesign=if(r?.designCode.isNullOrBlank()) null else runCatching {WidgetDesign.parse(r!!.designCode)}.getOrNull()
   val design=savedDesign ?: WidgetDesign()
   // 0.6.23：默认「状态卡」——外观只换皮肤，电量/续航/进度条/车图主区始终保留；「经典样式」保留旧渲染作为手动模式。
   val statusCard=design.mode!="classic"
   val size=previewSize ?: dimensions(c,id,style)
   var layoutError=""
   val all=try {if(legacy) WidgetCustomization.defaults(style).filter {WidgetCustomization.available(it,r?.provider ?: "chery")} else WidgetCustomization.parse(r!!.layoutCode,"full")} catch(_: Exception) {layoutError="布局码无效，请点击齿轮重新配置";emptyList()}
   val capPlan=design.plan(style,all.size,size.first,size.second)
   val selected=if(statusCard) all.take(minOf(WidgetCustomization.capacity(style),WidgetDesign.statusCapacity(style))) else all.take(capPlan.capacity)
   if(all.size>selected.size) layoutError=if(statusCard) "状态卡最多 ${selected.size} 个按钮，已隐藏 ${all.size-selected.size} 项" else "仅显示前 ${selected.size}/${all.size} 项，请拉大组件"
   val plan=design.plan(style,selected.size,size.first,size.second)
   val dense=if(statusCard) false else WidgetDesign.dense(style,selected.size,plan.showHero,false)
   val small=style=="small"
   val v=RemoteViews(c.packageName,if(small) R.layout.widget_dynamic_small else R.layout.widget_dynamic)
   val opacity=(r?.backgroundOpacity ?: 100).coerceIn(0,100)
   val base=design.backgroundRGB()
   val fill=android.graphics.Color.argb(opacity*255/100,android.graphics.Color.red(base),android.graphics.Color.green(base),android.graphics.Color.blue(base))
   val lightBg=design.lightBackground()
   // 默认深林绿且圆角 24：继续用 XML 渐变 drawable；换色/改圆角时用长边 ≤200px 的小位图（约 100–160 KB），避免与车图叠加超过 RemoteViews 上限。
   val plainBg=statusCard && design.radius==24 && design.backgroundColor.isEmpty() && design.theme=="forest"
   if(plainBg) {
    v.setImageViewResource(R.id.widget_background_image,R.drawable.widget_background)
    if(opacity<100) runCatching {v.setInt(R.id.widget_background_image,"setImageAlpha",opacity*255/100)}
   } else if(statusCard) {
    v.setImageViewBitmap(R.id.widget_background_image,WidgetArtwork.bounded(size.first,size.second,design.radius,fill,if(lightBg) 0x33000000 else 0x2834D399,.8f,200f))
   } else {
    v.setImageViewBitmap(R.id.widget_background_image,WidgetArtwork.rounded(size.first,size.second,design.radius,fill))
   }
   fun tinted(res: Int,color: Int): android.graphics.Bitmap? {
    val drawable=c.getDrawable(res)?.mutate() ?: return null
    val bitmap=android.graphics.Bitmap.createBitmap(48,48,android.graphics.Bitmap.Config.ARGB_8888)
    drawable.setTint(color);drawable.setBounds(0,0,48,48);drawable.draw(android.graphics.Canvas(bitmap))
    return bitmap
   }
   if(statusCard) {
    v.setTextColor(R.id.widget_title,design.legible(0xfff1f7f3.toInt()))
    v.setTextColor(R.id.widget_state,design.legible(0xffb9cec2.toInt()))
    v.setTextColor(R.id.widget_climate,design.legible(0xff8ba99a.toInt()))
    v.setTextColor(R.id.widget_receipt,design.legible(0xffb6efc8.toInt()))
    if(!plainBg) {
     tinted(R.drawable.widget_ic_refresh,design.legible(0xffb6efc8.toInt()))?.let {v.setImageViewBitmap(R.id.widget_refresh,it)}
     tinted(R.drawable.widget_ic_edit,design.legible(0xff9cb4a5.toInt()))?.let {v.setImageViewBitmap(R.id.widget_edit,it)}
    }
   } else {
    v.setTextColor(R.id.widget_title,design.legible(0xfff1f7f3.toInt()));v.setTextColor(R.id.widget_compact_state,design.legible(0xffa7b7ae.toInt()))
    v.setTextColor(R.id.widget_state,design.legible(0xfff1f7f3.toInt()));v.setTextColor(R.id.widget_climate,design.legible(0xffa7b7ae.toInt()));v.setTextColor(R.id.widget_receipt,design.legible(0xffb6efc8.toInt()))
    tinted(R.drawable.widget_ic_refresh,design.legible(0xffb6efc8.toInt()))?.let {v.setImageViewBitmap(R.id.widget_refresh,it)}
   }
   val setup=Intent(c,WidgetConfigureActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id).setData(Uri.parse("chery-widget://configure/$id"))
   // 整卡点击进入 App 的「爱车」页；齿轮进入编辑页；刷新/回执/车控按钮保持各自动作。
   val openApp=Intent(c,MainActivity::class.java).putExtra("studioTab","home").setData(Uri.parse("chery-widget://open/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
   if(!preview) {
    val setupPending=PendingIntent.getActivity(c,id,setup,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val openPending=PendingIntent.getActivity(c,id+5000,openApp,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val primary=if(valid) openPending else setupPending
    v.setOnClickPendingIntent(R.id.widget_root,primary)
    v.setOnClickPendingIntent(R.id.widget_title,primary)
    v.setOnClickPendingIntent(R.id.widget_edit,setupPending)
   }
   v.setTextViewText(R.id.widget_title,if(valid) {if(statusCard) r!!.name.ifBlank {"爱车"} else if(small) "爱车 · ${r!!.vin.takeLast(4)}" else r!!.name} else if(inactive) VehicleProviders.title(r!!.provider)+" · 暂未启用" else "点击绑定爱车")
   v.setViewVisibility(R.id.widget_live_dot,if(statusCard && valid) android.view.View.VISIBLE else android.view.View.GONE)
   val snap=if(valid) r!!.snapshot else org.json.JSONObject()
   val chargeRaw=snap.optString("chargeStatus").trim()
   val charging=valid && chargeRaw=="1"
   val plugged=valid && chargeRaw=="2"
   val socText=if(valid) VehiclePresentation.battery(snap) else "—"
   val socNum=socText.toDoubleOrNull()
   val range=if(valid) VehiclePresentation.combinedRange(snap) else "—"
   v.setTextViewText(R.id.widget_state,if(small) "$range km" else "综合续航 $range km")
   v.setTextViewText(R.id.widget_compact_state,"综合续航 $range km")
   val climateDefault=if(valid) "空调 ${r!!.temperature}℃ · ${r.minutes} 分钟 · 缓存车况" else "登录后绑定车辆"
   v.setTextViewText(R.id.widget_climate,climateDefault)
   if(statusCard) {
    v.setViewVisibility(R.id.widget_hero,android.view.View.VISIBLE)
    v.setViewVisibility(R.id.widget_compact_state,android.view.View.GONE)
   } else {
    v.setViewVisibility(R.id.widget_hero,android.view.View.GONE)
    v.setViewVisibility(R.id.widget_compact_state,if((style=="wide" && selected.size<=4) || dense) android.view.View.VISIBLE else android.view.View.GONE)
   }
   v.setViewVisibility(R.id.widget_refresh,if(legacy || statusCard) android.view.View.VISIBLE else android.view.View.GONE)
   v.setViewVisibility(R.id.widget_receipt,if(legacy || statusCard) android.view.View.VISIBLE else android.view.View.GONE)
   if(statusCard) {
    v.setTextViewText(R.id.widget_soc,socText)
    v.setTextViewText(R.id.widget_soc_unit,if(socNum!=null) "%" else "")
    v.setTextViewText(R.id.widget_soc_label,"电量")
    v.setViewVisibility(R.id.widget_soc_label,if(small) android.view.View.GONE else android.view.View.VISIBLE)
    v.setTextColor(R.id.widget_soc,design.legible(0xfff4fbf8.toInt()))
    v.setTextColor(R.id.widget_soc_unit,design.legible(0xffa7f3d0.toInt()))
    v.setTextColor(R.id.widget_soc_label,design.legible(0xff8fae9f.toInt()))
    val barWidth=(size.first-(if(small) 22 else 28)).coerceAtLeast(40)
    if(socNum!=null && socNum in 0.0..100.0) {
     val accent=if(socNum<20) 0xFFF59E0B.toInt() else 0xFF34D399.toInt()
     v.setImageViewBitmap(R.id.widget_charge_bar,WidgetArtwork.chargeBar(barWidth,8,socNum.toFloat(),charging,accent))
     v.setViewVisibility(R.id.widget_charge_bar,android.view.View.VISIBLE)
     v.setContentDescription(R.id.widget_charge_bar,if(charging) "动力电池充电中 ${socText}%" else "动力电池电量 ${socText}%")
    } else v.setViewVisibility(R.id.widget_charge_bar,android.view.View.GONE)
    val lock=snap.optString("doorLock")
    v.setTextViewText(R.id.widget_lock_chip,when(lock) {"0"->"已锁车";"1"->"未锁车";else->"锁车未知"})
    v.setTextColor(R.id.widget_lock_chip,if(lock=="1") design.legible(0xffffd08b.toInt()) else design.legible(0xffd9e9df.toInt()))
    v.setViewVisibility(R.id.widget_lock_chip,if(valid && !small) android.view.View.VISIBLE else android.view.View.GONE)
    v.setTextViewText(R.id.widget_charge_chip,if(charging) "⚡ 充电中" else if(plugged) "已插枪" else "")
    v.setTextColor(R.id.widget_charge_chip,design.legible(0xffa7f3d0.toInt()))
    v.setViewVisibility(R.id.widget_charge_chip,if(valid && (charging || plugged)) android.view.View.VISIBLE else android.view.View.GONE)
    // 车况信息改为续航下方的附加小字行（最多 3 项）；未选时沿用默认空调参数行。
    val metricLine=if(design.metrics.isNotEmpty()) design.metrics.joinToString(" · ") {WidgetDesign.metric(it,snap)} else climateDefault
    if(valid && style=="full" && !small && metricLine.isNotBlank()) {
     v.setTextViewText(R.id.widget_climate,metricLine)
     v.setViewVisibility(R.id.widget_climate,android.view.View.VISIBLE)
    } else v.setViewVisibility(R.id.widget_climate,android.view.View.GONE)
   } else {
    v.setViewVisibility(R.id.widget_soc,android.view.View.GONE);v.setViewVisibility(R.id.widget_soc_unit,android.view.View.GONE);v.setViewVisibility(R.id.widget_soc_label,android.view.View.GONE)
    v.setViewVisibility(R.id.widget_charge_bar,android.view.View.GONE);v.setViewVisibility(R.id.widget_lock_chip,android.view.View.GONE);v.setViewVisibility(R.id.widget_charge_chip,android.view.View.GONE);v.setViewVisibility(R.id.widget_live_dot,android.view.View.GONE);v.setViewVisibility(R.id.widget_climate,android.view.View.GONE)
   }
   var status=if(valid) {if(pending!=null && !r!!.running) {if(pending.vin==r.vin) "有未确认指令 · 点此查询回执" else "另一车辆有未确认指令"} else r!!.status} else if(inactive) "请在 App 切换到${VehicleProviders.title(r!!.provider)}" else "需要登录或重新绑定车辆"
   if(layoutError.isNotEmpty() && valid && pending==null) status=layoutError
   fun actionIntent(key: String,operation: String): PendingIntent {
    val i=Intent(c,WidgetCommandService::class.java).setData(Uri.parse("chery-widget://action/$id/${r!!.revision}/${r.token}/$key/$operation")).putExtra("id",id).putExtra("revision",r.revision).putExtra("token",r.token).putExtra("operation",operation)
    return PendingIntent.getForegroundService(c,0,i,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
   }
   if(valid && !preview) {
    v.setOnClickPendingIntent(R.id.widget_refresh,actionIntent("header","REFRESH"))
    v.setOnClickPendingIntent(R.id.widget_receipt,actionIntent("footer","RECEIPT"))
    // A pending command remains queryable even when the user removed the receipt button.
    v.setOnClickPendingIntent(R.id.widget_status,actionIntent("status",if(pending!=null) "RECEIPT" else "REFRESH"))
   }
   val group=mapOf("toggleLock" to "LOCK","toggleAir" to "AIR","toggleEngine" to "ENGINE")
   val columns=if(statusCard) {if(design.columns==0) WidgetCustomization.columns(selected.size,style) else plan.columns.coerceAtLeast(1)} else plan.columns
   val defaultGeometry=design.buttonLookDefault(style)
   val compactGeometry=statusCard && (defaultGeometry || small)
   // 状态卡：默认（或只改了背景/圆角）沿用紧凑行高与默认磁贴；改了字号/间距/按钮大小/透明度才重排按钮并生成小磁贴位图。
   val skinButtons=if(statusCard) !(defaultGeometry && design.buttonOpacity==100 && plainBg && design.radius==24) else true
   val rowLayout=if(compactGeometry) rowLayoutFor(if(small) 28 else 36) else rowLayoutFor(if(statusCard) design.statusRowHeight() else design.rowHeight())
   val cellLayout=if(compactGeometry) (if(small) R.layout.widget_dynamic_cell_small else R.layout.widget_dynamic_cell) else when(design.buttonSize) {
    "large"->R.layout.widget_dynamic_cell_large;"compact"->R.layout.widget_dynamic_cell_small;else->if(statusCard) R.layout.widget_dynamic_cell else if(small || dense || style=="small") R.layout.widget_dynamic_cell_small else R.layout.widget_dynamic_cell
   }
   v.removeAllViews(R.id.widget_grid)
   selected.chunked(columns.coerceAtLeast(1)).forEach {row->
    val rv=RemoteViews(c.packageName,rowLayout)
    row.forEach {key->
     val cell=RemoteViews(c.packageName,cellLayout)
     val next=if(valid && key in group) WidgetToggle.next(group.getValue(key),r!!.snapshot) else null
     val op=if(key in group) next?.let {"SET_${it.name}"} ?: "REFRESH" else WidgetCustomization.explicit.getValue(key)
     val armed=valid && pending==null && r!!.armed==op && System.currentTimeMillis()<r.expires
     val label=if(armed) {if(style=="small") "确认" else "再点确认"} else next?.let(WidgetToggle::label) ?: WidgetCustomization.actions.getValue(key).removeSuffix("开关")
     val unsupported=r!=null && (!WidgetCustomization.available(key,r.provider) || (!preview && !WidgetFollow.available(key,runCatching {WidgetFollow.target(c)}.getOrNull())))
     val readOnly=key in setOf("refresh","receipt")
     val enabled=valid && !unsupported && (pending==null || readOnly) && (!r!!.running || (!VehicleExecution.isBusy && readOnly))
     cell.setTextViewText(R.id.widget_dynamic_label,label)
     if(statusCard) {
      if(!defaultGeometry) {
       cell.setTextViewTextSize(R.id.widget_dynamic_label,android.util.TypedValue.COMPLEX_UNIT_SP,(if(small) minOf(design.font,11) else design.font).toFloat())
       if(!compactGeometry) {
        val gap=(design.gap*c.resources.displayMetrics.density).toInt()
        cell.setViewPadding(R.id.widget_dynamic_cell,gap,gap,gap,gap)
       }
      }
     } else {
      cell.setTextViewTextSize(R.id.widget_dynamic_label,android.util.TypedValue.COMPLEX_UNIT_SP,design.font.toFloat())
      val gap=(design.gap*c.resources.displayMetrics.density).toInt()
      cell.setViewPadding(R.id.widget_dynamic_cell,gap,gap,gap,gap)
     }
     cell.setContentDescription(R.id.widget_dynamic_cell,if(unsupported) "当前车辆不支持此操作" else if(key in group && next==null) "$label 状态未知，点击刷新" else label)
     val icon=when(key) {
      "refresh"->R.drawable.widget_ic_refresh;"receipt"->R.drawable.ic_info
      "toggleAir","airOn","airOff"->R.drawable.widget_ic_fan
      "toggleEngine","engineStart","engineStop"->R.drawable.widget_ic_power
      "findCar"->R.drawable.widget_ic_find
      "windowOpen","windowVent","windowClose"->R.drawable.widget_ic_window
      "tailgateOpen","tailgateClose"->R.drawable.ic_car
      "unlock"->R.drawable.widget_ic_unlock
      "toggleLock"->if(next==Action.LOCK) R.drawable.widget_ic_unlock else R.drawable.widget_ic_lock
      else->R.drawable.widget_ic_lock
     }
     cell.setImageViewResource(R.id.widget_dynamic_icon,icon)
     val stateOn=when(key) {"toggleLock"->r?.snapshot?.optString("doorLock")=="0";"toggleAir"->r?.snapshot?.optString("airState")=="0";"toggleEngine"->r?.snapshot?.optString("engineState")=="1";else->false}
     if(skinButtons) {
      val fillColor=android.graphics.Color.argb(design.buttonOpacity*255/100,if(armed) 102 else if(stateOn) 60 else 34,if(armed) 79 else if(stateOn) 104 else 50,if(armed) 30 else if(stateOn) 74 else 43)
      val alpha=design.buttonOpacity/100f
      fun blend(channel: (Int)->Int)=(channel(fillColor)*alpha+channel(base)*(1-alpha)).toInt()
      val tileBase=android.graphics.Color.rgb(blend(android.graphics.Color::red),blend(android.graphics.Color::green),blend(android.graphics.Color::blue))
      val tileDesign=design.copy(backgroundColor=String.format(java.util.Locale.ROOT,"#%06X",tileBase and 0xffffff))
      val ink=tileDesign.legible(if(armed) 0xffffda8b.toInt() else if(stateOn) 0xffa7f3bd.toInt() else 0xffd9e9df.toInt())
      cell.setTextColor(R.id.widget_dynamic_label,ink)
      val tintedIcon=android.graphics.Bitmap.createBitmap(48,48,android.graphics.Bitmap.Config.ARGB_8888)
      c.getDrawable(icon)?.mutate()?.apply {setTint(ink);setBounds(0,0,48,48);draw(android.graphics.Canvas(tintedIcon))}
      cell.setImageViewBitmap(R.id.widget_dynamic_icon,tintedIcon)
      val tileWidth=((size.first-16)/row.size-4-design.gap*2).coerceAtLeast(1)
      val heightForTile=when {statusCard && compactGeometry->if(small) 28 else 36;statusCard->design.statusRowHeight();else->design.rowHeight()}
      val tileHeight=(heightForTile-design.gap*2).coerceAtLeast(1)
      val border=if(armed) 0xffffda8b.toInt() else if(stateOn) 0xff9eefb5.toInt() else 0x6634443d
      val tile=if(statusCard) WidgetArtwork.bounded(tileWidth,tileHeight,design.radius,fillColor,border,if(armed || stateOn) 1.2f else .7f,120f) else WidgetArtwork.rounded(tileWidth,tileHeight,design.radius,fillColor,border,if(armed || stateOn) 1.2f else .7f)
      cell.setImageViewBitmap(R.id.widget_cell_background,tile)
     } else {
      cell.setTextColor(R.id.widget_dynamic_label,if(armed) 0xffffda8b.toInt() else if(stateOn) 0xffa7f3bd.toInt() else 0xffd9e9df.toInt())
      cell.setImageViewResource(R.id.widget_cell_background,if(armed || stateOn) R.drawable.widget_tile_active else R.drawable.widget_tile)
     }
     cell.setBoolean(R.id.widget_dynamic_cell,"setEnabled",enabled);cell.setFloat(R.id.widget_dynamic_cell,"setAlpha",if(enabled) 1f else .35f)
     if(valid && !preview) cell.setOnClickPendingIntent(R.id.widget_dynamic_cell,actionIntent(key,op))
     rv.addView(R.id.widget_dynamic_row,cell)
    }
    v.addView(R.id.widget_grid,rv)
   }
   if(statusCard) {
    for(view in listOf(R.id.widget_header_sticker,R.id.widget_large_sticker,R.id.widget_medium_sticker,R.id.widget_top_sticker,R.id.widget_bottom_sticker)) v.setViewVisibility(view,android.view.View.GONE)
    // 状态卡车图来源：自动（跟随首页：360 车模当前色默认帧或默认车图）/ 默认 SUV / 轿车 / 自定义 PNG（等比缩小）/ 不显示。
    val kind=r?.sticker ?: "auto"
    val customBmp=if(kind=="custom") r?.stickerCode?.let {runCatching {WidgetStickerImage.widgetBitmap(it,118,68)}.getOrNull()} else null
    if(small) {
     v.setViewVisibility(R.id.widget_hero_sticker,android.view.View.GONE)
    } else when {
     kind=="none" -> v.setViewVisibility(R.id.widget_hero_sticker,android.view.View.GONE)
     kind=="custom" -> if(customBmp!=null) {v.setViewVisibility(R.id.widget_hero_sticker,android.view.View.VISIBLE);v.setImageViewBitmap(R.id.widget_hero_sticker,customBmp)} else v.setViewVisibility(R.id.widget_hero_sticker,android.view.View.GONE)
     kind=="car" -> {v.setViewVisibility(R.id.widget_hero_sticker,android.view.View.VISIBLE);v.setImageViewResource(R.id.widget_hero_sticker,R.drawable.widget_sedan)}
     else -> {
      val provider=r?.provider ?: "chery";val vin=r?.vin.orEmpty()
      val suvRes=if(provider=="jetour") R.drawable.studio_t2 else R.drawable.studio_suv
      val customPhoto=provider=="jetour" && vin.isNotBlank() && VehicleStickers.file(c,provider,vin).let {it.length() in 1..1048576}
      val bmp=runCatching {
       if(kind=="auto" && provider=="jetour" && Car360.enabled(c) && vin.isNotBlank() && !customPhoto)
        WidgetArtwork.vehicleBitmapFromAssets(c,"car360/${Car360.color(c)}/"+String.format(java.util.Locale.US,"%03d",Car360.DEFAULT_INDEX+1)+".webp",118,68)
       else WidgetArtwork.vehicleBitmap(c,suvRes,118,68)
      }.getOrNull()
      if(bmp!=null) {v.setViewVisibility(R.id.widget_hero_sticker,android.view.View.VISIBLE);v.setImageViewBitmap(R.id.widget_hero_sticker,bmp)}
      else {v.setViewVisibility(R.id.widget_hero_sticker,android.view.View.VISIBLE);v.setImageViewResource(R.id.widget_hero_sticker,if(provider=="jetour") R.drawable.studio_t2 else R.drawable.widget_car)}
     }
    }
    if(kind=="custom" && customBmp==null && valid && pending==null) status+="；PNG 贴纸码无效，请重新配置"
   } else {
    val sticker=when(r?.sticker ?: "auto") {"auto"->if(style=="full") "suv" else "none";else->r!!.sticker}
    val custom=if(sticker=="custom") runCatching {WidgetStickerImage.bitmap(r!!.stickerCode)}.getOrNull() else null
    val showSticker=sticker in setOf("car","suv") || custom!=null
    if(sticker=="custom" && custom==null && valid && pending==null) status+="；PNG 贴纸码无效，请重新配置"
    val large=selected.isEmpty();val medium=style!="full" && selected.size in 1..2
    v.setViewVisibility(R.id.widget_hero_sticker,android.view.View.GONE)
    v.setViewVisibility(R.id.widget_large_sticker,if(large && showSticker && !small) android.view.View.VISIBLE else android.view.View.GONE)
    v.setViewVisibility(R.id.widget_medium_sticker,if(medium && showSticker) android.view.View.VISIBLE else android.view.View.GONE)
    v.setViewVisibility(R.id.widget_header_sticker,if(!small && (style!="full" || dense) && !large && !medium && showSticker) android.view.View.VISIBLE else android.view.View.GONE)
    for(view in listOf(R.id.widget_large_sticker,R.id.widget_medium_sticker,R.id.widget_header_sticker,R.id.widget_top_sticker,R.id.widget_bottom_sticker)) {
     when {
      custom!=null -> v.setImageViewBitmap(view,custom)
      else -> v.setImageViewResource(view,if(sticker=="car") R.drawable.widget_sedan else R.drawable.widget_car)
     }
    }
    val metricText=design.metrics.joinToString(" · ") {WidgetDesign.metric(it,if(valid) r!!.snapshot else org.json.JSONObject())}
    v.setViewVisibility(R.id.widget_compact_state,if(metricText.isBlank()) android.view.View.GONE else android.view.View.VISIBLE)
    v.setTextViewText(R.id.widget_compact_state,metricText)
    for(view in listOf(R.id.widget_header_sticker,R.id.widget_hero_sticker,R.id.widget_medium_sticker,R.id.widget_large_sticker,R.id.widget_top_sticker,R.id.widget_bottom_sticker)) v.setViewVisibility(view,android.view.View.GONE)
    val stickerView=when(design.stickerPosition) {"none"->null;"header"->R.id.widget_header_sticker;"above"->R.id.widget_top_sticker;"below"->R.id.widget_bottom_sticker;else->if(selected.isEmpty()) R.id.widget_large_sticker else R.id.widget_header_sticker}
    if(showSticker && stickerView!=null) {
     v.setViewVisibility(stickerView,android.view.View.VISIBLE)
     if(custom!=null) v.setImageViewBitmap(stickerView,custom) else v.setImageViewResource(stickerView,if(sticker=="car") R.drawable.widget_sedan else R.drawable.widget_car)
     val padding=((100-design.stickerScale)*.24f*c.resources.displayMetrics.density).toInt()
     v.setViewPadding(stickerView,padding,padding,padding,padding)
    }
   }
   val feedback=when {r?.running==true->"running"; pending!=null->"pending";r?.armed?.isNotBlank()==true && System.currentTimeMillis()<r.expires->"confirm";else->r?.feedback ?: "info"}
   val feedbackColor=if(lightBg) when(feedback) {"running"->0xff145c87.toInt();"success"->0xff176b40.toInt();"error"->0xffa32626.toInt();"pending","confirm"->0xff865500.toInt();else->0xff34473a.toInt()} else when(feedback) {"running"->0xff9bddff.toInt();"success"->0xffa7f3bd.toInt();"error"->0xffffaaa5.toInt();"pending","confirm"->0xffffda8b.toInt();else->0xffcbd8d0.toInt()}
   val color=if(statusCard) feedbackColor else design.legible(feedbackColor)
   val prefix=when(feedback) {"running"->"◌ ";"success"->"✓ ";"error"->"! ";"pending","confirm"->"! ";else->""}
   if(small) {
    val showFooter=!valid || pending!=null || r?.running==true || !r?.armed.isNullOrBlank() || r?.feedback=="error" || layoutError.isNotEmpty()
    v.setViewVisibility(R.id.widget_footer,if(showFooter) android.view.View.VISIBLE else android.view.View.GONE)
   }
   v.setTextViewText(R.id.widget_status,prefix+status+(if(r!=null) (if(small) " · "+WidgetFreshness.label(r.snapshot) else "\n"+WidgetFreshness.label(r.snapshot)) else ""))
   v.setTextColor(R.id.widget_status,if(valid && r!=null && !r.running && r.armed.isEmpty() && pending==null && WidgetFreshness.expired(r.snapshot)) (if(statusCard) design.legible(0xffffbf77.toInt()) else design.legible(0xffffbf77.toInt())) else color)
   v.setViewVisibility(R.id.widget_progress,if(r?.running==true) android.view.View.VISIBLE else android.view.View.GONE)
   return v
  }
 }
}
class VehicleSmallWidgetProvider: VehicleWidgetProvider()
class VehicleWideWidgetProvider: VehicleWidgetProvider()
