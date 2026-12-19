package io.github.cherycontrol.jetourble

/**
 * 附近 BLE 设备候选（仅蓝牙名 / MAC / 信号强度，均为扫描可见的公开广播信息）。
 * `likelyCar` 表示广播中包含本车数字钥匙的 GATT 服务 UUID（用于把疑似车机排在前面）。
 */
data class BleCandidate(
    val name: String,
    val mac: String,
    val rssi: Int,
    val likelyCar: Boolean = false
) {
    companion object {
        /** 排序：疑似车机优先，其次信号更强（RSSI 越接近 0 越强），最后按名称稳定排序。 */
        fun rank(list: List<BleCandidate>): List<BleCandidate> =
            list.sortedWith(
                compareByDescending<BleCandidate> { it.likelyCar }
                    .thenByDescending { it.rssi }
                    .thenBy { it.name }
            )
    }
}
