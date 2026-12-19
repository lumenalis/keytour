package io.github.cherycontrol.jetourble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * 附近 BLE 设备扫描（仅用于帮助用户识别本车车机的蓝牙广播名 / MAC）。
 * 不连接设备、不读写任何数据；扫描结果只包含广播里公开的名称、地址与 RSSI。
 */
object BleDiscovery {
    private const val CAR_SERVICE_UUID = "00000001-0010-0080-0080-00805f9b34fb"

    /**
     * 扫描 [durationMs] 毫秒，回调在主线程，返回按「疑似车机 → 信号强弱」排序后的候选。
     * 返回一个取消函数（取消后同样会回调当前已发现的结果）。
     */
    @SuppressLint("MissingPermission")
    fun scan(context: Context, durationMs: Long = 8000L, onResult: (List<BleCandidate>) -> Unit): () -> Unit {
        val main = Handler(Looper.getMainLooper())
        val adapter = try {
            BluetoothAdapter.getDefaultAdapter()
        } catch (_: Throwable) {
            null
        }
        val scanner = try {
            adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        } catch (_: Throwable) {
            null
        }
        if (scanner == null) {
            onResult(emptyList())
            return {}
        }
        val found = LinkedHashMap<String, BleCandidate>()
        var finished = false
        lateinit var callback: ScanCallback
        fun finish() {
            if (finished) return
            finished = true
            try { scanner.stopScan(callback) } catch (_: Throwable) {}
            main.removeCallbacksAndMessages(null)
            onResult(BleCandidate.rank(found.values.toList()))
        }
        callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (finished) return
                val device = result.device ?: return
                val mac = try { device.address } catch (_: Throwable) { return } ?: return
                val name = try {
                    listOfNotNull(result.scanRecord?.deviceName, device.name).firstOrNull { it.isNotBlank() } ?: ""
                } catch (_: Throwable) {
                    ""
                }
                if (name.isBlank()) return
                val uuids = try { result.scanRecord?.serviceUuids } catch (_: Throwable) { null }
                val likely = uuids?.any { it.uuid.toString().equals(CAR_SERVICE_UUID, ignoreCase = true) } ?: false
                val old = found[mac]
                if (old == null || result.rssi > old.rssi) {
                    found[mac] = BleCandidate(name.trim(), mac.uppercase(), result.rssi, likely || (old?.likelyCar ?: false))
                }
            }

            override fun onScanFailed(errorCode: Int) {
                main.post { finish() }
            }
        }
        try {
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner.startScan(null, settings, callback)
        } catch (_: Throwable) {
            onResult(emptyList())
            return {}
        }
        main.postDelayed({ finish() }, durationMs)
        return { main.post { finish() } }
    }
}
