package io.github.cherycontrol

import io.github.cheryvehiclesdk.CommandTicket
import io.github.cheryvehiclesdk.CommandResult
import org.json.JSONObject
import java.util.UUID

data class WidgetRecord(
    val id: Int,val revision: String,val token: String,val vin: String,val name: String,val account: String,
    val temperature: Int=24,val minutes: Int=10,val snapshot: JSONObject=JSONObject(),
    val status: String="点击刷新获取车况",val running: Boolean=false,val armed: String="",val expires: Long=0,val provider: String="chery",val layoutCode: String="",val sticker: String="auto",val stickerCode: String="",val backgroundOpacity: Int=100,val feedback: String="info",val designCode: String=""
) {
    fun json(): String=JSONObject().put("design",designCode).put("backgroundOpacity",backgroundOpacity.coerceIn(0,100)).put("feedback",feedback).put("layoutCode",layoutCode).put("sticker",sticker).put("stickerCode",stickerCode).put("provider",provider).put("id",id).put("revision",revision).put("token",token).put("vin",vin).put("name",name).put("account",account)
        .put("temperature",temperature).put("minutes",minutes).put("snapshot",snapshot).put("status",status).put("running",running).put("armed",armed).put("expires",expires).toString()
    companion object {
        fun parse(text: String): WidgetRecord {
            val j=JSONObject(text)
            val record=WidgetRecord(j.getInt("id"),j.getString("revision"),j.getString("token"),j.getString("vin"),j.getString("name"),j.getString("account"),j.getInt("temperature"),j.getInt("minutes"),j.getJSONObject("snapshot"),j.getString("status"),j.getBoolean("running"),j.getString("armed"),j.getLong("expires"),j.optString("provider","chery"),j.optString("layoutCode"),j.optString("sticker","auto"),j.optString("stickerCode"),j.optInt("backgroundOpacity",100).coerceIn(0,100),j.optString("feedback","info"),j.optString("design"))
            WidgetDesign.parse(record.designCode)
            require(record.provider in listOf("chery","zhiyun","qq","jetour"))
            require(record.layoutCode.toByteArray(Charsets.UTF_8).size<=512 && record.stickerCode.length<=16400 && record.sticker in setOf("auto","none","car","suv","custom"))
            require(record.id>0 && Regex("[A-HJ-NPR-Z0-9]{17}").matches(record.vin) && record.temperature in 16..30 && record.minutes in 5..30)
            require(record.revision.isNotBlank() && record.token.isNotBlank() && record.account.isNotBlank());return record
        }
    }
}
interface WidgetJournal {
    fun publishSnapshot(source: WidgetRecord) {}
    fun read(id: Int): WidgetRecord?
    /** Atomic revision-and-token comparison. The replacement must be durably written before returning true. */
    fun replace(expected: WidgetRecord,replacement: WidgetRecord): Boolean
}
interface WidgetBackend {
    fun restore(): Boolean
    fun account(): String
    fun vehicles(): List<JSONObject>
    fun state(vin: String): JSONObject
    fun pending(): CommandTicket?
    fun submit(action: Action,vin: String,temperature: Int,minutes: Int)
    fun receipt(wait: Boolean): CommandResult
}

/** No Android lifecycle dependency: widget events never retry or recreate an uncertain command. */
class WidgetEngine(private val journal: WidgetJournal,private val backend: WidgetBackend,private val now: ()->Long=System::currentTimeMillis,private val changed: ()->Unit={}) {
    companion object {
        val controls=setOf(Action.LOCK,Action.UNLOCK,Action.AIR_ON,Action.AIR_OFF,Action.FIND,Action.CLOSE,Action.START,Action.STOP,Action.VENT,Action.OPEN,Action.TAIL_OPEN,Action.TAIL_CLOSE)
        val operations=controls.map {it.name}.toSet()+WidgetToggle.pairs.map {"SET_${it.name}"}+setOf("REFRESH","RECEIPT")
    }
    fun run(id: Int,revision: String,token: String,operation: String,confirm: Boolean) {
        val initial=journal.read(id) ?: return
        if(initial.revision!=revision || initial.token!=token || operation !in operations) return
        var record=initial
        fun save(next: WidgetRecord) {
            val styled=next.copy(feedback=when { next.running->"running"; next.armed.isNotBlank()->"confirm"; next.status.startsWith("车辆执行成功")->"success"; next.status.startsWith("车辆执行失败")->"error"; next.status.startsWith("车况已刷新")->"success"; else->"info" })
            check(journal.replace(record,styled)) {"组件配置已变化，请使用新组件"}
            record=styled;runCatching {changed()}
        }
        fun publish(source: WidgetRecord=record) {
            try {journal.publishSnapshot(source)} catch(_: Exception) {
                // A sibling cache failure must not turn a confirmed vehicle result into a failed command.
                runCatching {save(record.copy(status=record.status+"；部分组件同步失败，请刷新"))}
            }
            runCatching {changed()}
        }
        try {
            check(backend.restore()) {"请先打开 App 登录"}
            check(backend.account()==record.account) {"账号已更换，请重新绑定组件"}
            if(operation=="RECEIPT") {
                val ticket=backend.pending()
                if(ticket==null || ticket.vin!=record.vin) {save(record.copy(status=if(ticket==null) "没有待确认指令" else "另一车辆有未确认指令，请在对应组件或 App 查询"));return}
            }
            val action=controls.firstOrNull {it.name==operation.removePrefix("SET_")}
            val stsp=if(action!=null) {
                val car=backend.vehicles().singleOrNull {it.optString("vin")==record.vin} ?: error("车辆已解绑")
                VehiclePresentation.requireAction(action,car)
                car.optString("platform")=="2"
            } else false
            if(action!=null && backend.pending()!=null) {save(record.copy(status="有未确认指令，请点「查询回执」",armed="",expires=0));return}
            if(action!=null && record.running) {save(record.copy(status="上次操作已中断，请先刷新或查询回执",armed="",expires=0));return}
            if(operation.startsWith("SET_") && action!=null) {
                val car=backend.vehicles().singleOrNull {it.optString("vin")==record.vin} ?: error("车辆已解绑，请重新配置组件")
                check(car.optString("platform") in listOf("0","1","2","zhiyun","qq")) {"此车辆平台暂不支持"}
                VehiclePresentation.requireAction(action,car)
                save(record.copy(running=true,status="正在核对车况…"))
                val fresh=backend.state(record.vin)
                val next=WidgetToggle.next(WidgetToggle.group(action),fresh)
                if(next!=action) {
                    save(record.copy(running=false,snapshot=fresh,token=UUID.randomUUID().toString(),armed="",expires=0,status=if(next==null) "车辆状态未知，未发送指令，请稍后刷新" else "车况已变化，已更新按钮，请重新点击"));publish();return
                }
                save(record.copy(snapshot=fresh,running=false))
                publish(record.copy(status="车况已同步"))
            }
            if(action in listOf(Action.START,Action.STOP)) {
                val car=backend.vehicles().singleOrNull {it.optString("vin")==record.vin} ?: error("车辆已解绑，请重新配置组件")
                VehiclePresentation.requireAction(action!!,car)
            }
            if(record.provider=="qq" && action!=null) {
                val car=backend.vehicles().singleOrNull {it.optString("vin")==record.vin} ?: error("车辆已解绑")
                VehiclePresentation.requireAction(action,car)
            }
            if(action!=null && (confirm || stsp || (record.provider=="zhiyun" && action==Action.AIR_OFF)) && (record.armed!=operation || now()>=record.expires)) {
                save(record.copy(armed=operation,expires=now()+20000,status=(if(record.provider=="zhiyun" && action==Action.AIR_OFF) "可能同时熄火；" else "")+(if(stsp) "STSP实验适配，不设置运行时长；" else "")+"20 秒内再点「${action.title}」确认发送"));return
            }
            // Revalidate ownership and platform before consuming a control capability.
            val car=backend.vehicles().singleOrNull {it.optString("vin")==record.vin} ?: error("车辆已解绑，请重新配置组件")
            check(car.optString("platform") in listOf("0","1","2","zhiyun","qq")) {"此车辆平台暂不支持"}
            if(action!=null) VehiclePresentation.requireAction(action,car)
            // Consumed before any submit: redelivered or stale PendingIntents cannot resend.
            save(record.copy(token=UUID.randomUUID().toString(),armed="",expires=0,running=true,status=when(operation) {"REFRESH"->"正在刷新车况…";"RECEIPT"->"正在查询原回执…";else->"正在发送「${action!!.title}」…"}))
            if(operation=="REFRESH") {
                val state=backend.state(record.vin)
                save(record.copy(snapshot=state,running=false,status=if(backend.pending()!=null) "车况已刷新；仍有未确认指令" else "车况已刷新"));publish();return
            }
            if(action!=null) {
                backend.submit(action,record.vin,record.temperature,record.minutes)
                save(record.copy(status="已受理，等待最终回执…"))
            }
            val result=backend.receipt(action!=null)
            var snapshot=record.snapshot
            var message=VehicleService.resultMessage(result)
            if(result.status in listOf("success","failed")) {
                try {snapshot=backend.state(record.vin)} catch(e: SessionExpiredException) {throw e} catch(_: Exception) {snapshot=JSONObject();message+="；车况刷新失败，请刷新"}
            }
            save(record.copy(snapshot=snapshot,running=false,status=message))
            if(result.status in listOf("success","failed")) publish()
        } catch(e: Exception) {
            // Only update the still-current revision; never overwrite a newly configured widget.
            val latest=journal.read(id)
            if(latest?.revision==record.revision && latest.token==record.token) {
                val reason=when(e) {
                    is SessionExpiredException -> VehicleService.message(e)
                    is IllegalStateException -> e.message ?: "请刷新组件后重试"
                    else -> VehicleService.message(e)
                }
                runCatching {journal.replace(latest,latest.copy(running=false,armed="",expires=0,status=reason.take(220),feedback="error"));changed()}
            }
        }
    }
}
