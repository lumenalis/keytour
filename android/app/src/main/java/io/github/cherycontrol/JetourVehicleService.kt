package io.github.cherycontrol
import android.content.Context
import io.github.cheryvehiclesdk.*
import org.json.JSONObject

class JetourVehicleService(private val context:Context):VehicleGateway {
 private val store=SecureStore(context)
 private val device=store.read("jetour.device") ?: java.util.UUID.randomUUID().toString().also {store.write("jetour.device",it)}
 private val transport=JetourDiagnosticTransport()
 private val account=JetourAccountClient(device,transport)
 private var session=store.read("jetour.session")?.let(::JSONObject)
 private var client:JetourSTSPClient?=null
 private var cars=listOf<JSONObject>()
 override var pending:CommandTicket?=store.read("jetour.ticket")?.let {val j=JSONObject(it);CommandTicket(j.getString("vin"),j.getString("seq"),j.getString("action"),accepted=j.optBoolean("accepted",true),platform=j.optInt("platform",2))};private set
 private fun save(t:CommandTicket) {pending=t;store.write("jetour.ticket",JSONObject().put("vin",t.vin).put("seq",t.seq).put("action",t.action).put("platform",t.platform).put("accepted",t.accepted).toString())}
 private fun clear() {store.write("jetour.ticket",null);pending=null}
 private fun c()=client ?: error("请重新登录捷途账号")
 override fun restore():Boolean {client=session?.let {JetourSTSPClient.fromSession(Config.bundled(context),it,transport)};return client!=null}
 override fun accountTag()=tag(session?.optString("local_phone").orEmpty())
 override fun login(phone:String,secret:String,sms:Boolean) {check(pending==null) {"请先处理未确认指令"};val next=if(sms)account.loginSMS(phone,secret) else account.login(phone,secret);next.put("local_phone",phone);store.write("jetour.session",next.toString());session=next;restore()}
 override fun sms(phone:String,slider:JSONObject?) {account.sendSMS(phone,slider)}
 override fun vehicles():List<JSONObject> {cars=c().vehicles().map {val raw=listOf("vehicleName","carName","modelName","seriesName").map(it::optString).firstOrNull {n->n.isNotBlank()} ?: "我的捷途";JSONObject(it.toString()).put("_jetourPlatform",it.optString("platform")).put("platform","2").put("vehicleName",JetourDisplayName.resolve(it.optString("vin"),it.optString("modelCode"),it.optString("materDesc"),raw)).put("_provider","jetour")};return cars}
 override fun state(vin:String):JSONObject {
  val row=vehicles().single {it.getString("vin")==vin}
  val raw=c().state(vin)
  return if(row.optString("_jetourPlatform")=="0") raw.put("_healthProtocol","ntsp") else JetourTelemetry.normalize(raw).put("_healthProtocol","stsp")
 }
 /** 车辆位置：STSP 上报的经纬度为车机 GPS 原始坐标（WGS84），附带车辆上报时间。 */
 override fun mapLocation(vin:String):VehicleLocation = jetourLocation(state(vin),vin)
 override fun location(vin:String):Pair<Double,Double> {val s=state(vin);return s.getDouble("lat") to s.getDouble("lon")}
 @Synchronized override fun pullOfflineKeyMaterial(vin:String):JSONObject {
  if(client==null) restore()
  val row=vehicles().singleOrNull {it.optString("vin")==vin} ?: error("车辆不属于当前账号，请重新登录并选中本车")
  return c().pullOfflineVk(row.getString("vin")).put("vin",vin)
 }
 /**
  * 直接经官方云端 STSP 下发单次慢充预约时间窗（`charge_schedule`：enabled=1、repeat=0）。
  * 不经过任何自建后端；需要当前账号已登录、已保存六位控车密码，且车辆为支持预约充电的 STSP 平台。
  */
 @Synchronized override fun submitChargeSchedule(vin:String,startMinute:Int,durationMinutes:Int):CommandResult {
  check(pending==null) {"请先处理未确认指令，禁止重复发送"}
  require(startMinute in 0..1439 && durationMinutes in 1..1440) {"预约时间窗参数无效"}
  val row=vehicles().singleOrNull {it.optString("vin")==vin} ?: error("车辆不属于当前账号")
  check(row.optString("_jetourPlatform")!="0") {"当前车辆平台暂不支持直接预约充电"}
  val code=store.read(codeKey(vin)).orEmpty()
  require(Regex("[0-9]{6}").matches(code)) {"请先在「车辆」页设置捷途六位控车密码"}
  val model=JetourModelCode.resolve(vin,row) {c().permissions(vin)}
  val params=JSONObject().put("enabled",1).put("repeat",0).put("start_minute",startMinute).put("duration_minutes",durationMinutes)
  try {
   val ticket=logSubmit("charge_schedule","charge_schedule",2) {c().submitFeature(vin,"charge_schedule",params,model,code,::save)}
   save(ticket)
  } catch(e:STSPException) {clear();throw e}
    catch(e:JetourNTSPException) {clear();throw e}
  return receipt(true)
 }
 override fun readData(key:String,vin:String,parameters:JSONObject):Any? {require(parameters.length()==0);return when(key){"state"->state(vin);"permissions"->c().permissions(vin);"scenes"->c().scenes(vin);else->error("捷途暂不支持该查询")}}
 override fun submit(action:Action,vin:String,temperature:Int,minutes:Int) {
  require(temperature in 16..30 && minutes in 5..30)
  val (name,params)=JetourControlMapping.basic(action,temperature,minutes)
  send(name,params,vin,action)
 }
 override fun submitConfigured(control:ConfiguredControl,vin:String) {
  ConfiguredControl.basics[control.action]?.let { require(control.parameters.length()==0);submit(it,vin,24,10);return }
  check(StatefulControl.group(control.action)==null) {"状态开关须先核对车况再执行"}
  send(control.action,control.parameters,vin,null,control)
 }
 /** 记录一次提交的结果（不含请求体/密钥）：成功时记录是否取得回执编号 sendId；失败时记录失败分类与云端回执码。 */
 private fun <T> logSubmit(name:String,feature:String?,platform:Int,block:()->T):T {
  val started=System.nanoTime()/1_000_000
  try {
   val result=block()
   val ticket=result as? CommandTicket
   DiagnosticLog.current?.record("jetour.command.submit",JSONObject().put("action",name.take(80)).put("feature",feature.orEmpty()).put("platform",platform)
    .put("has_send_id",ticket?.seq?.isNotBlank()==true).put("accepted",ticket?.accepted ?: true).put("elapsed_ms",System.nanoTime()/1_000_000-started))
   return result
  } catch(e: Exception) {
   val kind=when(e) {is STSPException->"stsp_rejected";is JetourNTSPException->"ntsp_rejected";is CheryException->e.kind.ifBlank {"chery_error"};else->e.javaClass.simpleName}
   val code=when(e) {is STSPException->e.code;is JetourNTSPException->e.code;is CheryException->e.code;else->""}
   val sent=pending!=null
   DiagnosticLog.current?.record("jetour.command.submit_failed",JSONObject().put("action",name.take(80)).put("feature",feature.orEmpty()).put("platform",platform)
    .put("failure",kind.take(40)).put("cloud_code",code.filter {it.isLetterOrDigit() || it=='_' || it=='-'}.take(40))
    .put("request_sent",sent).put("has_send_id",false).put("elapsed_ms",System.nanoTime()/1_000_000-started))
   throw e
  }
 }
 @Synchronized private fun send(name:String,params:JSONObject,vin:String,basic:Action?=null,configured:ConfiguredControl?=null) {
  check(pending==null) {"请先处理未确认指令，禁止重复发送"}
  val row=vehicles().singleOrNull {it.optString("vin")==vin} ?: error("车辆不属于当前账号")
  if(basic!=null) VehiclePresentation.requireAction(basic,row) else VehiclePresentation.configured(configured!!,row)
  val code=store.read(codeKey(vin)).orEmpty()
  require(code.isEmpty() || Regex("[0-9]{6}").matches(code))
  try {
   val feature=STSPFeatureOptions.feature(name)
   val ticket=if(row.optString("_jetourPlatform")=="0") {
    check(code.isNotEmpty()) {"请先在车辆页面设置捷途六位控车密码"}
    logSubmit(name,null,0) {c().verifyNTSPControlPassword(vin,code);c().submitNTSPCommand(vin,name,params,::save)}
   } else {
    val model=JetourModelCode.resolve(vin,row) {c().permissions(vin)}
    logSubmit(name,feature,2) {
     if(feature!=null)c().submitFeature(vin,feature,STSPFeatureOptions.normalized(name,params),model,code,::save)
     else c().submitControl(vin,name,params,model,code,::save)
    }
   }
   save(ticket)
  } catch(e:STSPException) {clear();throw e}
    catch(e:JetourNTSPException) {clear();throw e}
 }
 private fun codeKey(vin:String)="jetour.controlCode."+Hashing.sha256Hex((accountTag()+"|"+vin).toByteArray())
 /** 保存本车六位控车密码（仅本机按账号+VIN 加密保存，随官方云端车控请求发送；不再同步任何自建后端）。返回 true 表示已保存。 */
 fun setControlCode(vin:String,code:String?):Boolean {check(vehicles().any {it.optString("vin")==vin});require(code==null || Regex("[0-9]{6}").matches(code));store.write(codeKey(vin),code);DiagnosticLog.current?.record("jetour.control_code.saved",JSONObject().put("configured",code!=null).put("length",code?.length ?: 0));return code!=null}
 override fun receipt(wait:Boolean):CommandResult {
  val t=pending ?: error("没有待确认指令");check(t.seq.isNotBlank()) {"未取得云端受理编号（sendId），请核实车况，禁止重发"}
  val started=System.nanoTime()/1_000_000
  return (if(wait)c().waitForCommand(t) else c().commandResult(t)).also {
   DiagnosticLog.current?.record("jetour.command.receipt",JSONObject().put("vin",t.vin).put("seq",t.seq).put("action",t.action).put("status",it.status).put("message",it.message.take(240)).put("reasons",it.reasons).put("elapsed_ms",System.nanoTime()/1_000_000-started))
   if(it.status in setOf("success","failed"))clear()
  }
 }
 override fun dismissPending(expected:CommandTicket) {check(pending==expected);clear()}
 override fun logout() {store.write("jetour.session",null);session=null;client=null;cars=emptyList()}
 companion object {
  /** 从已取得的车况状态解析位置（与 mapLocation 同源，不额外发网络请求）；无有效坐标或与车辆不匹配时返回 null。 */
  fun locationFromState(s:JSONObject,vin:String):VehicleLocation?=runCatching {jetourLocation(s,vin)}.getOrNull()
  private fun tag(phone:String)=Hashing.sha256Hex((phone+"|jetour").toByteArray())
  fun storedAccount(store:CredentialStore):String? {
   val saved=store.read("jetour.session")?.let(::JSONObject) ?: return null
   if(saved.optString("sdk_token").isBlank()) return null
   return saved.optString("local_phone").takeIf {it.isNotBlank()}?.let(::tag)
  }
  @Volatile private var instance:JetourVehicleService?=null;@Synchronized fun shared(c:Context)=instance ?: JetourVehicleService(c.applicationContext).also {instance=it}}
}

/** 捷途车况状态中的位置解析：STSP 经纬度为车机 GPS 原始坐标（WGS84），上报时间取 acquisitionTime/uploadTime。 */
private fun jetourLocation(s:JSONObject,vin:String):VehicleLocation {
 val p=VehicleLocation.parse(s,vin)
 val ms=listOf("acquisitionTime","uploadTime").firstNotNullOfOrNull {k->s.optString(k).trim().toLongOrNull()?.let {if(it>1_000_000_000_000L) it else if(it>1_000_000_000L) it*1000 else null}}
 val at=ms?.let {java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",java.util.Locale.CHINA).format(java.util.Date(it))} ?: p.reportedAt
 return p.copy(system=VehicleCoordinateSystem.WGS84,reportedAt=at)
}
