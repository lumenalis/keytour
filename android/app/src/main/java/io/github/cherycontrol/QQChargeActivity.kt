package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.content.pm.ApplicationInfo
import android.view.View
import android.widget.*
import org.json.JSONObject

/** One daily plan only; no automatic switch changes, deletion or experimental immediate charging. */
class QQChargeActivity: Activity() {
 private val ui by lazy {UiKit(this)}
 private val vin get()=intent.getStringExtra("vin").orEmpty()
 private val preview get()=applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE!=0 && intent.getBooleanExtra("preview",false)
 private var owner: String?=null
 private var busy=false
 private var generation=0
 private var foreground=false
 private var current: String="尚未查询"
 private var message=""
 private var available=false
 override fun onCreate(state: Bundle?) {super.onCreate(state);render();read()}
 override fun onResume() {super.onResume();foreground=true
  if(!preview && owner!=null && (VehicleProviders.active(this)!="qq" || WidgetStore.currentAccount(this,"qq")!=owner)) {current="已清除旧账号预约";available=false;message="账号已变化，请返回车库重新打开";render()}
 }
 override fun onPause() {foreground=false;generation++;current="请重新刷新预约";available=false;super.onPause()}
 private fun service(): VehicleGateway {
  check(VehicleProviders.active(this)=="qq") {"请先切换到QQ账号"}
  val service=VehicleProviders.service(this,"qq");check(service.restore()) {"请先登录QQ账号"}
  val account=service.accountTag();if(owner==null) owner=account else check(owner==account) {"账号已变化，请重新打开预约充电"}
  check(service.vehicles().any {it.optString("vin")==vin}) {"车辆不属于当前QQ绑定"};return service
 }
 private fun run(title: String,work: ()->Unit,done: ()->Unit={}) {
  if(busy || VehicleExecution.isBusy) return
  val epoch=generation
  busy=true;message=title;render()
  var failure: Exception?=null
  VehicleExecution.execute({try {work()} catch(e: Exception) {failure=e}},{runOnUiThread {if(!isDestroyed && !isFinishing) {busy=false;if(epoch!=generation) {current="页面已变化，请刷新核对或返回App查询原回执";available=false;if(foreground) render();return@runOnUiThread};failure?.let {message=VehicleService.message(it);available=false};render();if(failure==null) done()}}})
 }
 private fun read() {
  if(!Regex("[A-HJ-NPR-Z0-9]{17}").matches(vin)) {message="车辆无效，请返回车库";render();return}
  current="尚未取得最新预约";available=false
  run("正在查询预约…",{
   current=if(preview) "演示预约：每天23:00至次日07:00（非真实车辆）" else format(service().readData("charge",vin))
   available=true;message="仅查询，不会修改预约或开始充电。"
  })
 }
 private fun format(value: Any?)=when(value) {is JSONObject->value.toString(2);is org.json.JSONArray->value.toString(2);else->value?.toString() ?: "null"}.take(64000)
 private fun render() {
  val body=ui.column().apply {setPadding(ui.dp(20),ui.dp(16),ui.dp(20),ui.dp(28))};val scroll=ScrollView(this).apply {setBackgroundColor(ui.bg);addView(body)};setContentView(scroll);ui.fitSystemBars(this,scroll)
  val row=ui.row();row.addView(ui.iconButton(R.drawable.ic_back,"返回车库") {finish()});ui.gap(row,12);row.addView(ui.text("QQ预约充电",23f,ui.white,true));body.addView(row);ui.space(body,20)
  ui.label(body,"VIN尾号 ${vin.takeLast(4)}",13f,ui.mint,true);ui.space(body,12)
  ui.label(body,message,14f,if(available) ui.secondary else ui.orange);ui.space(body,18)
  val card=ui.panel(16);ui.label(card,"当前服务端预约",16f,ui.white,true);ui.space(card,10);card.addView(ui.text(current,13f,ui.secondary).apply {setTextIsSelectable(true)});body.addView(card);ui.space(body,16)
  body.addView(ui.action("刷新预约",false,!busy) {read()});ui.space(body,10)
  body.addView(ui.action("设置每天单条预约",true,!busy && available) {edit()});ui.space(body,14)
  ui.label(body,"设置会用一条每天重复的计划替换现有预约，不保留其他计划或目标电量。关闭预约不等于停止当前充电。立即充电启停尚未确认可用，未开放。",13f,ui.secondary)
 }
 private fun edit() {
  if(!available || busy) return
  val epoch=generation;val expectedOwner=owner
  val body=ui.column().apply {setPadding(ui.dp(20),ui.dp(12),ui.dp(20),ui.dp(12))}
  ui.label(body,"新计划（尚未保存）· 每天重复",15f,ui.white,true)
  val start=EditText(this).apply {hint="开始时间 HH:mm";setText("23:00");setSingleLine()};val end=EditText(this).apply {hint="结束时间 HH:mm，早于开始时间视为次日";setText("07:00");setSingleLine()};body.addView(start);body.addView(end)
  val total=CheckBox(this).apply {text="启用预约总开关";isChecked=true;setTextColor(ui.white)};val plan=CheckBox(this).apply {text="启用这条计划";isChecked=true;setTextColor(ui.white)};body.addView(total);body.addView(plan)
  val ack=CheckBox(this).apply {text="我了解会替换现有预约及其他参数";setTextColor(ui.orange)};body.addView(ack)
  ui.label(body,"仅每天重复的时间修改已有实车验证；关闭开关分支尚未实车验证。",12f,ui.secondary)
  val d=AlertDialog.Builder(this).setTitle("编辑单条预约").setView(ScrollView(this).apply {addView(body)}).setNegativeButton("取消",null).setPositiveButton("核对并替换",null).create()
  d.setOnShowListener {d.getButton(-1).setOnClickListener {
   try {
    val p=QQChargePlan(start.text.toString().trim(),end.text.toString().trim(),total.isChecked,plan.isChecked);p.validate();require(ack.isChecked) {"请先确认替换范围"}
    check(epoch==generation && expectedOwner==owner) {"页面或账号已变化，请重新打开"};d.dismiss()
    AlertDialog.Builder(this).setTitle("确认替换QQ预约？").setMessage("VIN尾号 ${vin.takeLast(4)}\n每天 ${p.start} 至 ${p.end}\n总开关：${if(p.enabled) "开启" else "关闭"}，计划：${if(p.planEnabled) "启用" else "停用"}\n会替换现有预约，不是新增多条计划。").setNegativeButton("取消",null).setPositiveButton("确认发送") {_,_->
     if(epoch!=generation || expectedOwner!=owner || busy) return@setPositiveButton
     run("正在提交并查询原回执…",{
      if(preview) {current="演示：每天 ${p.start} 至 ${p.end}";message="演示保存，未发送真实控制";return@run}
      val s=service();check(s.pending==null) {"请先返回App处理未确认回执"};s.submitChargePlan(vin,p);val receipt=s.receipt(true);message=VehicleService.resultMessage(receipt)
      if(receipt.status=="success") {try {current=format(s.readData("charge",vin))} catch(_: Exception) {current="回执成功，但未能读回预约；请手动刷新确认"}} else if(receipt.status!="failed") current="提交结果未确认，请返回App查询原回执，勿重发"
      runCatching {VehicleWidgetProvider.renderAll(this)}
     })
    }.show()
   } catch(e: Exception) {start.error=e.message ?: "请核对预约参数"}
  }};d.show()
 }
}
