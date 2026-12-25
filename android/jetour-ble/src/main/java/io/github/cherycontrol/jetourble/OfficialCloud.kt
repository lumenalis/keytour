package io.github.cherycontrol.jetourble

import org.json.JSONObject

/**
 * 官方云端控车兜底扩展点（BLE 未就绪 / BLE 失败 / 蓝牙断开后补上锁 / 手动云端解锁上锁都走这里）。
 *
 * `jetour-ble` 模块不依赖官方 SDK；由 app 层在启动时注册 [handler]：
 * 用当前已登录的本人捷途账号经官方云端 STSP 下发解锁 / 上锁并等待最终回执。
 * 不再需要任何自建后端。
 */
object OfficialCloud {
    data class Result(val ok: Boolean, val message: String = "")

    interface Handler {
        /** 经官方云端下发解锁（kind="unlock"）或上锁（kind="lock"）并等待回执；可在任意工作线程调用，可抛异常。 */
        fun control(vin: String, kind: String): Result
        /** 查询官方云端车况快照（原样 JSON）；可在任意工作线程调用，可抛异常。 */
        fun state(vin: String): JSONObject
    }

    @Volatile
    var handler: Handler? = null
}
