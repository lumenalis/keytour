package io.github.cherycontrol

import android.app.Application
import io.github.cherycontrol.jetourble.OfficialCloud
import io.github.cherycontrol.jetourble.OfflineKeyRefresh
import io.github.cherycontrol.jetourble.SecurePrefs
import org.json.JSONObject

/**
 * 应用入口：只做与账号无关的本地默认值初始化，并注册两个扩展点：
 * ① 官方云端控车（蓝牙兜底 / 蓝牙断开补上锁 / 页面云端按钮）；② 0x0e 自动重拉离线钥匙。
 * 纯电续航折算基准（ev_full_km）因车型/电池版本而异，默认 206 km，用户可在「蓝牙数字钥匙 → 设置」中修改。
 */
class KeyTourApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val km = getSharedPreferences("preferences", MODE_PRIVATE).getInt("ev_full_km", 206).coerceIn(50, 1200)
        VehiclePresentation.evFullKm = km.toDouble()
        OfflineKeyRefresh.handler = OfflineKeyRefresh.Handler { vin -> refreshOfflineKey(vin) }
        OfficialCloud.handler = object : OfficialCloud.Handler {
            /** 用当前登录的本人捷途账号经官方云端 STSP 下发解锁/上锁并等待最终回执（无需任何自建后端）。 */
            override fun control(vin: String, kind: String): OfficialCloud.Result {
                return try {
                    val svc = VehicleProviders.service(applicationContext)
                    val action = if (kind == "unlock") Action.UNLOCK else Action.LOCK
                    svc.submit(action, vin, 24, 10)
                    val result = svc.receipt(true)
                    val ok = result.status == "success"
                    OfficialCloud.Result(ok, if (ok) "车辆执行成功" else VehicleService.resultMessage(result))
                } catch (e: Throwable) {
                    val m = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    OfficialCloud.Result(false, if (m.contains("请先处理未确认指令")) "官方云端有未确认指令，请先到首页处理回执" else m)
                }
            }

            override fun state(vin: String): JSONObject = VehicleProviders.service(applicationContext).state(vin)
        }
    }

    /**
     * 0x0e（车端不认可当前离线钥匙）时，用当前登录的本人账号重新拉取本车离线钥匙：
     * 官方 `getPullOfflineVk` 原始字段 → 本地派生 → 与本机已存材料比较，有变化才覆盖保存（仅本机加密）。
     * 不含云端账号/密钥内置逻辑，未登录或车辆不属于当前账号时直接失败返回。
     */
    private fun refreshOfflineKey(vin: String): OfflineKeyRefresh.Result {
        return try {
            val raw = VehicleProviders.service(applicationContext).pullOfflineKeyMaterial(vin)
            val parsed = KeyMaterialImport.parse(raw.toString(), vin)
            val prefs = SecurePrefs(applicationContext)
            val old = prefs.material()
            // 云端离线钥匙响应不含车机蓝牙名/MAC：保留本机已选好的值
            if (parsed.optString("bleName").isBlank() && old?.bleName?.isNotBlank() == true) parsed.put("bleName", old.bleName)
            if (parsed.optString("bleMac").isBlank() && old?.bleMac?.isNotBlank() == true) parsed.put("bleMac", old.bleMac)
            val changed = old == null ||
                old.keyId != parsed.optString("keyId") ||
                old.material.vckKeyHex != parsed.optString("vckKey") ||
                old.material.dfHex != parsed.optString("df") ||
                old.material.eDFHex != parsed.optString("eDF") ||
                old.material.vckinfoHex != parsed.optString("vckinfo")
            if (changed) prefs.saveMaterial(parsed)
            OfflineKeyRefresh.Result(true, changed, parsed.optString("keyId"), "")
        } catch (e: Throwable) {
            OfflineKeyRefresh.Result(false, false, "", e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName)
        }
    }
}
