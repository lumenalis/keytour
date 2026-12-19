package io.github.cherycontrol

import android.app.Application

/**
 * 应用入口：只做与账号无关的本地默认值初始化。
 * 纯电续航折算基准（ev_full_km）因车型/电池版本而异，默认 206 km，用户可在「蓝牙数字钥匙 → 设置」中修改。
 */
class ShanxingApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val km = getSharedPreferences("preferences", MODE_PRIVATE).getInt("ev_full_km", 206).coerceIn(50, 1200)
        VehiclePresentation.evFullKm = km.toDouble()
    }
}
