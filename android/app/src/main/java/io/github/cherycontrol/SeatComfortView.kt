package io.github.cherycontrol
import android.app.Activity
import android.app.Dialog
import android.widget.*
import org.json.JSONObject

object SeatComfortView {
 val seats=ControlParameterOptions.seats
 fun control(seat: String,heating: Boolean,value: String,platform: String="0"): ConfiguredControl {
  val key=seat+if(heating)"Heating" else "Airy"
  require(seat in seats && key in ControlParameterOptions.seatKeys(platform) && value in (0..if(seat.startsWith("thr"))4 else 3).map {it.toString()}) {"当前平台不支持该座位、模式或档位"}
  return ConfiguredControl(title=seats.getValue(seat)+(if(heating)"加热" else "通风"),action="seat",parameters=JSONObject().put(key,value))
 }
 fun show(a: Activity,vehicle: String,enabled: Boolean,send: (ConfiguredControl)->Unit,platform: String="0"): Dialog {
  val ui=UiKit(a)
  return ui.sheet(a,"座椅舒适") {body,dialog->
   ui.label(body,vehicle,13f,ui.secondary);ui.space(body,16)
   ui.label(body,"舒适模式",13f,ui.secondary,true);ui.space(body,6)
   val mode=ui.spinner(listOf("座椅加热","座椅通风"));body.addView(mode,LinearLayout.LayoutParams(-1,ui.dp(48)))
   ui.space(body,14);ui.label(body,"选择座位",13f,ui.secondary,true);ui.space(body,6)
   val seat=ui.spinner();body.addView(seat,LinearLayout.LayoutParams(-1,ui.dp(48)))
   ui.space(body,14);ui.label(body,"档位",13f,ui.secondary,true);ui.space(body,6)
   val grade=ui.spinner();body.addView(grade,LinearLayout.LayoutParams(-1,ui.dp(48)))
   var keys=emptyList<String>()
   fun grades() {val max=if(keys.getOrNull(seat.selectedItemPosition)?.startsWith("thr")==true)4 else 3;grade.adapter=ui.spinnerAdapter((0..max).map {ControlParameterOptions.grade(it.toString())})}
   fun seatsForMode() {val suffix=if(mode.selectedItemPosition==0)"Heating" else "Airy";keys=seats.keys.filter {it+suffix in ControlParameterOptions.seatKeys(platform)};seat.adapter=ui.spinnerAdapter(keys.map {seats.getValue(it)});grades()}
   fun changed(work: ()->Unit)=object:AdapterView.OnItemSelectedListener {override fun onNothingSelected(p:AdapterView<*>?){};override fun onItemSelected(p:AdapterView<*>?,v:android.view.View?,position:Int,id:Long)=work()}
   mode.onItemSelectedListener=changed(::seatsForMode);seat.onItemSelectedListener=changed(::grades);seatsForMode()
   ui.space(body,16);ui.label(body,if(platform=="2")"STSP 不设置运行时长，不承诺自动关闭；后排通风和三排座椅暂不支持。" else "按所选座位单独设置；功能需车辆硬件支持，以最终回执为准。",12f,ui.secondary);ui.space(body,18)
   body.addView(ui.action("核对并继续",true,enabled) {val c=runCatching {control(keys[seat.selectedItemPosition],mode.selectedItemPosition==0,grade.selectedItemPosition.toString(),platform)}.getOrElse {Toast.makeText(a,it.message,Toast.LENGTH_LONG).show();return@action};dialog.dismiss();send(c)})
  }
 }
}
