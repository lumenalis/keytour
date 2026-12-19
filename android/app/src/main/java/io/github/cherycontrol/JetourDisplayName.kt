package io.github.cherycontrol

import java.util.Locale

/** 车型显示名：只影响本机界面展示，不参与任何控制协议参数、不内置任何车辆识别码。 */
object JetourDisplayName {
    private const val T2_LONG = "山海 T2 加长版"

    fun resolve(vin: String, modelCode: String, materDesc: String, fallback: String): String {
        val code = modelCode.trim().uppercase(Locale.ROOT)
        val desc = materDesc.uppercase(Locale.ROOT)
        // 仅按车型/配置描述识别，不再按 VIN 特判任何个人车辆。
        val isT2Long = code == "T1JPHEV-FL1" ||
            (desc.contains("T1J") && desc.contains("PHEV") && (desc.contains("6XL") || desc.contains("7座")))
        return if (isT2Long) T2_LONG else fallback
    }
}
