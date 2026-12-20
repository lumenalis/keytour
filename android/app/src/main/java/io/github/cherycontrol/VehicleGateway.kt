package io.github.cherycontrol
import android.content.Context
import io.github.cheryvehiclesdk.CommandTicket
import io.github.cheryvehiclesdk.CommandResult
import org.json.JSONObject

interface VehicleGateway {
 val pending: CommandTicket?
 fun restore(): Boolean
 fun accountTag(): String
 fun login(phone: String,secret: String,sms: Boolean)
 fun imageChallenge(phone: String): String {error("当前服务没有图片验证码") }
 fun unbindLocalVehicle(vin: String) {error("当前服务不支持移除本地绑定") }
 fun bindAuthorizedVehicle(vin: String) {error("当前服务不支持手动绑定") }
 fun submitChargePlan(vin: String,plan: QQChargePlan) {error("当前服务不支持预约充电") }
 /** 经官方云端 STSP 直接下发慢充预约时间窗（`charge_schedule`，单次），无需自建后端；返回最终回执。 */
 fun submitChargeSchedule(vin: String,startMinute: Int,durationMinutes: Int): CommandResult {error("当前服务不支持直接云端预约充电")}
 fun smsSlider(phone: String,slider: io.github.cheryvehiclesdk.SliderSession) {error("当前服务不支持滑块验证")}
 fun sms(phone: String,slider: JSONObject?)
 fun sendDeviceCode(phone: String) {error("当前服务不支持设备验证")}
 fun verifyDevice(phone: String,code: String) {error("当前服务不支持设备验证")}
 fun vehicles(): List<JSONObject>
 fun state(vin: String): JSONObject
 fun location(vin: String): Pair<Double,Double>
 fun mapLocation(vin: String): VehicleLocation {val p=location(vin);return VehicleLocation(p.first,p.second)}
 fun submit(action: Action,vin: String,temperature: Int,minutes: Int)
 fun submitConfigured(control: ConfiguredControl,vin: String) {error("此服务暂不支持自定义操作")}
 fun readData(key: String,vin: String,parameters: JSONObject=JSONObject()): Any? {require(parameters.length()==0);if(key=="state") return state(vin);error("当前平台不支持此数据")}
 /** 用当前登录账号从官方云端领取本车离线蓝牙钥匙材料（仅本人账号名下车辆；返回原始字段，由调用方本地派生并加密保存）。 */
 fun pullOfflineKeyMaterial(vin: String): JSONObject {error("当前服务不支持从云端领取蓝牙钥匙")}
 fun receipt(wait: Boolean): CommandResult
 fun dismissPending(expected: CommandTicket)
 fun logout()
}
object VehicleProviders {
 fun active(c: Context)="jetour" // 通用开源版：固定捷途车控，不提供车辆服务切换
 fun title(provider: String)=when(provider) {"jetour"->"捷途汽车";"zhiyun"->"智云互联";"qq"->"奇瑞QQ";else->"奇瑞汽车"}
 fun service(c: Context,provider: String=active(c)): VehicleGateway=when(provider) {"jetour"->JetourVehicleService.shared(c);"zhiyun"->ZhiyunVehicleService.shared(c);"qq"->QQVehicleService.shared(c);else->VehicleService.shared(c)}
}
