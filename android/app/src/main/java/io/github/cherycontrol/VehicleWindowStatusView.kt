package io.github.cherycontrol

import android.app.Activity
import android.view.Gravity
import android.widget.LinearLayout
import org.json.JSONObject

object VehicleWindowStatusView {
 fun render(activity: Activity,parent: LinearLayout,snapshot: JSONObject) {
  val readings=VehicleWindows.readings(snapshot);if(readings.isEmpty()) return
  val ui=UiKit(activity)
  readings.chunked(2).forEach {pair->
   val row=ui.row()
   pair.forEachIndexed {i,r->
    if(i>0) ui.gap(row,8)
    val card=ui.panel(12,ui.card,12).apply {minimumHeight=ui.dp(68);contentDescription="${r.position}车窗，${r.label}"}
    ui.label(card,r.position+"车窗",11f,ui.secondary,true);ui.space(card,4)
    ui.label(card,r.label,14f,if(r.attention) ui.orange else ui.secondary,true).apply {maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END}
    ui.weighted(row,card)
   }
   parent.addView(row);ui.space(parent,8)
  }
  ui.label(parent,"车辆最近上报状态，控制结果以回执及刷新后的车况为准。",11f,ui.secondary);ui.space(parent,12)
 }
}
