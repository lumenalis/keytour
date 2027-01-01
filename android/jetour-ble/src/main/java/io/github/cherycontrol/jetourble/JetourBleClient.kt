package io.github.cherycontrol.jetourble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.PowerManager
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * 捷途部分车型蓝牙数字钥匙 GATT 客户端（Lion/vck 通道）。
 *
 * 连接后自动执行：`H → Y → I → A（现算）→ S（现造）→ S_Ack → SSC/SK`；
 * 会话建立（官方 bleAuthStatus=3）后按官方 PEPS 逻辑：每 100ms 读一次 RSSI，20 点截尾均值，
 * 每 ~1s 发一次 `4f 02 0c <zone>` 位置包（前 3 次固定 zone=3，其后按阈值分档）。
 * C 命令：`4310` + C_Ack(状态 100) + 等 `0x63` 回执（`6308<cmd><status>`），无回执换下一 g 重试（≤3 次）；
 * 发命令前暂停 RSSI 采样（O 位置包照常按 lastZone 保活），命令后 ~200ms 恢复。
 * 驾驶窗口：任何解锁成功（手动/自动/云控兜底）后 O 位置包固定报启动区 zone=2（4f020c02），
 * 上锁成功或断开/重连后恢复官方 RSSI 分档（锁车状态不暴露启动区）。
 */
@SuppressLint("MissingPermission")
class JetourBleClient(
    context: Context,
    private val mat: VckProto.KeyMaterial,
    private val bleMac: String,
    private val bleNamePrefix: String,
    private val listener: Listener
) {
    interface Listener {
        fun onState(state: State, detail: String)
        fun onLog(line: String)
        fun onRssi(rssi: Int, avg: Double, zone: Int, sent: Boolean, pepsSent: Int)
        /** 每来一个 RSSI 样本回调一次（约 10Hz）：fastAvg 为最近约 0.8 秒截尾快均值，供走近判定。 */
        fun onSample(rssi: Int, avg: Double, fastAvg: Double) {}

        /**
         * A 认证被车端拒绝（status 非 0，如 0x0e）时在握手线程同步回调。
         * 返回 true 表示上层已接管恢复流程（如正在自动重拉离线钥匙），本次失败后不要立即自动重连。
         */
        fun onAuthRejected(status: Int, raw: String): Boolean = false
    }

    enum class State { IDLE, WAITING, SCANNING, CONNECTING, DISCOVERING, HANDSHAKING, READY, AUTH_ONLY, DISCONNECTED, ERROR }

    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? = BluetoothAdapter.getDefaultAdapter()

    @Volatile
    var state: State = State.IDLE
        private set

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null
    private var currentDevice: BluetoothDevice? = null
    private var activeScanner: android.bluetooth.le.BluetoothLeScanner? = null
    private var activeScanCallback: ScanCallback? = null
    private var fallbackScanCallback: ScanCallback? = null
    private var windowScanCallback: ScanCallback? = null
    @Volatile private var lowPowerMode = false
    @Volatile private var autoArmed = false
    // ---- 运动传感器自适应（低功耗待机时的窗口分档） ----
    @Volatile private var motionMonitor: MotionMonitor? = null
    @Volatile private var lastMotionAt = 0L
    @Volatile private var lastLevel = PowerPolicy.MotionLevel.NORMAL
    @Volatile private var windowStartedAt = 0L
    private var windowFuture: ScheduledFuture<*>? = null

    private val notifyQ = LinkedBlockingQueue<ByteArray>()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "jetour-ble-worker").apply { isDaemon = true } }
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "jetour-ble-tick").apply { isDaemon = true } }
    private var pepsFuture: ScheduledFuture<*>? = null
    private val handshakeStarted = AtomicBoolean(false)
    private val notifyRequested = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    @Volatile private var wantConnected = false
    private val connecting = AtomicBoolean(false)

    // ---- 会话 ----
    @Volatile private var sk = ""
    @Volatile private var ssc = ""
    private var gsn = 0

    // ---- PEPS / RSSI ----
    private val rssiLock = Any()
    private val rssiWindow = ArrayDeque<Int>()
    @Volatile private var lastRssi = 0
    @Volatile private var lastAvg = 0.0
    @Volatile private var lastZone = 0
    @Volatile private var pepsSent = 0
    @Volatile private var pepsPaused = false
    @Volatile private var tickCount = 0
    @Volatile private var rssiReqPending = false
    @Volatile private var rssiReqAt = 0L
    @Volatile private var rssiFail = 0
    @Volatile private var scanRssi = 0
    @Volatile private var fallbackScanning = false
    @Volatile private var authOnlyRequested = false
    @Volatile private var forceStartZone = false
    @Volatile private var tConnectedAt = 0L
    @Volatile private var tHandshakeStart = 0L
    @Volatile private var tReadyAt = 0L

    // ======================= 对外接口 =======================

    fun setAuthOnly(value: Boolean) {
        authOnlyRequested = value
    }

    /**
     * 低功耗待机模式（start() 前设置）：不连续扫描；挂系统 autoConnect 等车机广播自动建连，
     * 同时用过滤后的低频窗口扫描兜底；连接上后照常握手并进入官方 PEPS 100ms/1s 节奏。
     * 长时间等车（超过快速重试次数）时由 KeyManager 选用，避免持续 LOW_LATENCY 扫描耗电。
     */
    fun setLowPowerMode(on: Boolean) {
        lowPowerMode = on
    }

    /**
     * 驾驶窗口开关：解锁成功 → true（O 位置包固定报启动区 4f020c02，车机允许启动）；
     * 上锁成功/断开 → false（恢复官方 RSSI 分档）。
     */
    fun setDriveMode(on: Boolean, reason: String = "") {
        if (forceStartZone == on) return
        forceStartZone = on
        if (state == State.READY) {
            log(if (on) "🚗 驾驶窗口开启${if (reason.isNotEmpty()) "（$reason）" else ""} → O 位置包改报启动区 4f020c02"
                else "🔒 驾驶窗口结束${if (reason.isNotEmpty()) "（$reason）" else ""} → O 位置包恢复按 RSSI 分档")
        }
    }

    fun start() {
        if (closed.get()) return
        if (state == State.WAITING || state == State.SCANNING || state == State.CONNECTING || state == State.DISCOVERING || state == State.HANDSHAKING) return
        if (wantConnected && gatt != null) return
        wantConnected = true
        if (lowPowerMode) worker.execute { lowPowerWait() } else worker.execute { scanAndConnect() }
    }

    fun disconnect() {
        wantConnected = false
        connecting.set(false)
        autoArmed = false
        stopScan()
        stopWindowScan()
        stopMotionMonitor()
        stopFallbackScan()
        stopPeps()
        try { gatt?.disconnect() } catch (_: Throwable) {}
        try { gatt?.close() } catch (_: Throwable) {}
        gatt = null
        writeChar = null
        notifyChar = null
        sk = ""; ssc = ""
        setState(State.DISCONNECTED, "已断开")
    }

    fun command(name: String, cmd1: Int, cmd2: Int, receiptCmd: Int, cb: (Boolean, String) -> Unit) {
        worker.execute {
            val result = runCommand(name, cmd1, cmd2, receiptCmd)
            cb(result.first, result.second)
        }
    }

    fun release() {
        closed.set(true)
        wantConnected = false
        disconnect()
        worker.shutdownNow()
        scheduler.shutdownNow()
    }

    /** 最近一次 RSSI 统计快照（给 UI 轮询）。 */
    fun snapshot(): Snapshot = Snapshot(state, lastRssi, lastAvg, lastZone, pepsSent, rssiWindow.size)

    data class Snapshot(val state: State, val rssi: Int, val avg: Double, val zone: Int, val pepsSent: Int, val window: Int)

    // ======================= 扫描 / 连接 =======================

    private fun scanAndConnect() {
        if (closed.get() || !wantConnected) return
        val a = adapter
        if (a == null) { fail("设备不支持蓝牙"); return }
        if (!a.isEnabled) { fail("蓝牙未开启"); return }
        val scanner = a.bluetoothLeScanner
        if (scanner == null) { fail("蓝牙扫描服务不可用"); return }
        if (activeScanCallback != null) return
        connecting.set(false)
        setState(State.SCANNING, "扫描 $bleNamePrefix…")
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                val name = scanDeviceName(result, device)
                if (!matchesDevice(device, name)) return
                if (closed.get() || !wantConnected) { stopScan(); return }
                if (!connecting.compareAndSet(false, true)) return
                stopScan()
                currentDevice = device
                log("发现车辆：${name.ifEmpty { device.address }} (${device.address}) RSSI=${result.rssi}")
                connectDevice(device)
            }

            override fun onScanFailed(errorCode: Int) {
                stopScan()
                fail("扫描失败 code=$errorCode")
            }
        }
        activeScanner = scanner
        activeScanCallback = cb
        try {
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            val filters = scanFilters()
            if (filters != null) scanner.startScan(filters, settings, cb) else scanner.startScan(null, settings, cb)
        } catch (e: Throwable) {
            stopScan()
            fail("无法开始扫描：${e.message}")
            return
        }
        scheduler.schedule({
            if (state == State.SCANNING) {
                stopScan()
                fail("15 秒内未发现 $bleNamePrefix 广播（确认车机蓝牙钥匙已激活、手机已授权附近设备）")
            }
        }, 15, TimeUnit.SECONDS)
    }

    private fun stopScan() {
        val s = activeScanner
        val cb = activeScanCallback
        activeScanner = null
        activeScanCallback = null
        if (s != null && cb != null) {
            try { s.stopScan(cb) } catch (_: Throwable) {}
        }
    }

    // ======================= 低功耗待机重连（autoConnect + 周期窗口扫描） =======================

    /**
     * 长时间等车模式：不再连续扫描。
     * 1) 对已知车机 MAC 挂 `connectGatt(autoConnect=true)`，由蓝牙芯片/系统在车机广播出现时自动建连，App 不耗 CPU；
     * 2) 兜底：按亮灭屏与运动传感器档位开窗口扫描（带 MAC 过滤），发现即直连：
     *    亮屏 4s；灭屏走动中 3.5s、默认 15s、静止 ≥45s 后 30s；每次扫描 2.5s；
     * 3) 直到连上或外部调用 disconnect()/release() 才结束，不会「重试 N 次后放弃」。
     */
    private fun lowPowerWait() {
        if (closed.get() || !wantConnected) return
        val a = adapter ?: run { fail("设备不支持蓝牙"); return }
        if (!a.isEnabled) {
            setState(State.WAITING, "蓝牙未开启（开启后自动重连）")
            scheduleWindowScan(5000L)
            return
        }
        setState(State.WAITING, "自动重连 + 周期扫描，靠近自动连上")
        armAutoConnect(a)
        startMotionMonitor()
        scheduleWindowScan(PowerPolicy.WINDOW_SCAN_MS / 2)
    }

    /** 低功耗待机期间监听运动传感器：仅用于窗口扫描分档与「开始走动」时的即时扫描，不采集/上报任何数据。 */
    private fun startMotionMonitor() {
        if (motionMonitor != null) return
        lastMotionAt = System.currentTimeMillis()
        lastLevel = PowerPolicy.MotionLevel.NORMAL
        val m = MotionMonitor(appContext) { onMotionDetected() }
        motionMonitor = m
        m.start()
        log(m.describe())
    }

    private fun stopMotionMonitor() {
        val m = motionMonitor
        motionMonitor = null
        try { m?.stop() } catch (_: Throwable) {}
    }

    private fun onMotionDetected() {
        val now = System.currentTimeMillis()
        lastMotionAt = now
        if (!wantConnected || closed.get() || state != State.WAITING) return
        if (windowScanCallback != null) return   // 窗口扫描进行中：结束后会按最新档位排下一轮
        val level = PowerPolicy.motionLevel(now, lastMotionAt)
        val prev = lastLevel
        lastLevel = level
        if (level == PowerPolicy.MotionLevel.MOVING && prev != PowerPolicy.MotionLevel.MOVING) {
            if (now - windowStartedAt >= PowerPolicy.MOTION_COOLDOWN_MS) {
                scheduleWindowScan(PowerPolicy.MOTION_TRIGGER_DELAY_MS)
            }
        }
    }

    private fun armAutoConnect(a: android.bluetooth.BluetoothAdapter) {
        val mac = bleMac.trim()
        if (!MAC_RE.matches(mac)) {
            log("未记录车机蓝牙地址（bleMac 为空），低功耗待机仅用周期扫描")
            return
        }
        val dev = try { a.getRemoteDevice(mac) } catch (_: Throwable) { null } ?: return
        try {
            val g = dev.connectGatt(appContext, true, gattCallback, BluetoothDevice.TRANSPORT_LE)
            if (g != null) {
                gatt = g
                autoArmed = true
                log("已挂起系统自动重连 autoConnect（$mac），车机广播出现即由系统自动建连")
            } else log("autoConnect 返回空，改用周期扫描")
        } catch (e: Throwable) {
            log("autoConnect 挂起失败：${e.message}（改用周期扫描）")
        }
    }

    /** 低功耗待机节拍：蓝牙被关闭时每 5s 轻量检查；重新打开后重新挂 autoConnect 并继续周期窗口扫描。 */
    private fun lowPowerTick() {
        if (!wantConnected || closed.get() || state != State.WAITING) return
        val a = adapter ?: return
        if (!a.isEnabled) {
            if (autoArmed || gatt != null) { dropGattQuietly(); autoArmed = false }
            if (stateDetail != "蓝牙未开启（开启后自动重连）") setState(State.WAITING, "蓝牙未开启（开启后自动重连）")
            scheduleWindowScan(5000L)
            return
        }
        if (!autoArmed && gatt == null) {
            if (stateDetail != "自动重连 + 周期扫描，靠近自动连上") setState(State.WAITING, "自动重连 + 周期扫描，靠近自动连上")
            armAutoConnect(a)
        }
        runWindowScan()
    }

    @Volatile private var stateDetail = ""

    private fun scheduleWindowScan(delayMs: Long) {
        if (!wantConnected || closed.get() || state != State.WAITING) return
        val prev = windowFuture
        windowFuture = try {
            scheduler.schedule({ lowPowerTick() }, delayMs, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) { null }
        try { prev?.cancel(false) } catch (_: Throwable) {}
    }

    private fun runWindowScan() {
        if (!wantConnected || closed.get() || state != State.WAITING) return
        val a = adapter ?: return
        if (!a.isEnabled) { scheduleWindowScan(5000L); return }
        val scanner = a.bluetoothLeScanner ?: return
        if (windowScanCallback != null) return
        windowStartedAt = System.currentTimeMillis()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                val name = scanDeviceName(result, device)
                if (!matchesDevice(device, name)) return
                if (closed.get() || !wantConnected) return
                if (!connecting.compareAndSet(false, true)) return
                stopWindowScan()
                stopMotionMonitor()
                // 放弃挂起的 autoConnect GATT，改用直连（避免两个 client 抢同一设备）
                dropGattQuietly()
                currentDevice = device
                log("低功耗扫描发现车辆：${name.ifEmpty { device.address }} (${device.address}) RSSI=${result.rssi}，转直连")
                scheduler.schedule({
                    if (closed.get() || !wantConnected) { connecting.set(false); return@schedule }
                    connectDevice(device)
                }, 100, TimeUnit.MILLISECONDS)
            }

            override fun onScanFailed(errorCode: Int) {
                log("低功耗窗口扫描失败 code=$errorCode（autoConnect 仍在等待）")
            }
        }
        windowScanCallback = cb
        try {
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build()
            val filters = scanFilters()
            if (filters != null) scanner.startScan(filters, settings, cb) else scanner.startScan(null, settings, cb)
        } catch (_: Throwable) {
            windowScanCallback = null
            scheduleWindowScan(nextWindowGap())
            return
        }
        scheduler.schedule({
            if (windowScanCallback === cb) {
                stopWindowScan()
                scheduleWindowScan(nextWindowGap())
            }
        }, PowerPolicy.WINDOW_SCAN_MS, TimeUnit.MILLISECONDS)
    }

    private fun stopWindowScan() {
        val cb = windowScanCallback ?: return
        windowScanCallback = null
        try { adapter?.bluetoothLeScanner?.stopScan(cb) } catch (_: Throwable) {}
    }

    private fun nextWindowGap(): Long {
        val screenOn = try {
            (appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: false
        } catch (_: Throwable) { false }
        val now = System.currentTimeMillis()
        val level = PowerPolicy.motionLevel(now, lastMotionAt)
        lastLevel = level
        return PowerPolicy.windowGapMs(screenOn, level)
    }

    /** 丢弃当前挂起的 GATT（多为 autoConnect 等待中的连接）；回调里用 `g !== gatt` 忽略旧对象。 */
    private fun dropGattQuietly() {
        val g = gatt
        gatt = null
        autoArmed = false
        writeChar = null
        notifyChar = null
        try { g?.disconnect() } catch (_: Throwable) {}
        try { g?.close() } catch (_: Throwable) {}
    }

    private fun scanDeviceName(result: ScanResult, device: BluetoothDevice): String {
        val recordName = try { result.scanRecord?.deviceName } catch (_: Throwable) { null }
        val devName = try { device.name } catch (_: Throwable) { null }
        return recordName ?: devName ?: ""
    }

    private fun matchesDevice(device: BluetoothDevice, name: String): Boolean {
        val matchName = bleNamePrefix.isNotEmpty() && name.startsWith(bleNamePrefix)
        val matchMac = bleMac.isNotEmpty() && device.address.equals(bleMac, ignoreCase = true)
        return matchName || matchMac
    }

    /** 有车机 MAC 时交给蓝牙芯片按地址过滤（后台灭屏也能用硬件过滤，减少无关广播回调）。 */
    private fun scanFilters(): List<ScanFilter>? {
        val mac = bleMac.trim()
        if (!MAC_RE.matches(mac)) return null
        return try {
            listOf(ScanFilter.Builder().setDeviceAddress(mac.uppercase()).build())
        } catch (_: Throwable) { null }
    }

    private fun connectDevice(device: BluetoothDevice) {
        if (closed.get() || !wantConnected) { connecting.set(false); return }
        setState(State.CONNECTING, "正在连接 ${device.address}")
        handshakeStarted.set(false)
        notifyRequested.set(false)
        try {
            gatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: Throwable) {
            fail("connectGatt 失败：${e.message}")
            return
        }
        val g = gatt
        if (g == null) { fail("connectGatt 返回空"); return }
        scheduler.schedule({
            if (gatt === g && state == State.CONNECTING) {
                log("⌛ 连接超过 8 秒仍未连上车机 → 放弃本次连接")
                fail("连接超时（8 秒）")
            }
        }, 8000, TimeUnit.MILLISECONDS)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) {
                try { g.close() } catch (_: Throwable) {}
                return
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                stopWindowScan()
                stopMotionMonitor()
                autoArmed = false
                tConnectedAt = System.currentTimeMillis()
                tHandshakeStart = 0L
                tReadyAt = 0L
                log("GATT 已连接（status=$status），发现服务…")
                setState(State.DISCOVERING, "发现服务")
                // 建链/握手阶段用高连接优先级降低每步往返延迟；就绪后切回 BALANCED 省电
                try { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) } catch (_: Throwable) {}
                // 连接成功即开始 100ms RSSI 预热采样（握手期间就攒样本，就绪后能立即发首个 O 包）
                startPeps()
                val ok = try { g.discoverServices() } catch (_: Throwable) { false }
                if (!ok) fail("discoverServices 调用失败")
                else scheduler.schedule({
                    if (gatt === g && (state == State.DISCOVERING || state == State.HANDSHAKING)) {
                        log("⌛ 服务发现/握手超过 6 秒（当前 ${state}）→ 放弃本次连接，重新扫描")
                        fail("服务发现/握手超时")
                    }
                }, 6000, TimeUnit.MILLISECONDS)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                stopWindowScan()
                stopMotionMonitor()
                val wasReady = state == State.READY
                stopPeps()
                sk = ""; ssc = ""
                writeChar = null
                notifyChar = null
                connecting.set(false)
                // 清空 RSSI 样本（避免上一次连接的均值带入下一次判定）
                synchronized(rssiLock) { rssiWindow.clear() }
                lastRssi = 0; lastAvg = 0.0; lastZone = 0; pepsSent = 0; tickCount = 0
                rssiReqPending = false; rssiFail = 0; scanRssi = 0
                try { g.close() } catch (_: Throwable) {}
                if (gatt === g) gatt = null
                if (!wantConnected) setState(State.DISCONNECTED, "已断开")
                else {
                    setState(State.DISCONNECTED, "连接断开（status=$status）")
                    if (wasReady) log("会话断开（车机主动断开或超出范围，status=$status）")
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) { fail("服务发现失败 status=$status"); return }
            val services = g.services.orEmpty()
            var wc: BluetoothGattCharacteristic? = null
            var nc: BluetoothGattCharacteristic? = null
            for (s in services) {
                for (c in s.characteristics) {
                    if (wc == null && shortUuid(c.uuid) == SHORT_WRITE) wc = c
                    if (nc == null && shortUuid(c.uuid) == SHORT_NOTIFY) nc = c
                }
            }
            if (wc == null || nc == null) {
                for (s in services) log("  · 服务 ${s.uuid}：" + s.characteristics.joinToString(", ") { "${it.uuid}(props=${it.properties})" })
                fail("未找到 FFE0/FFE5 特征（服务 ${services.size} 个）"); return
            }
            log("特征就绪：write=${wc.uuid} notify=${nc.uuid}（连接后 ${System.currentTimeMillis() - tConnectedAt} ms）")
            writeChar = wc
            notifyChar = nc
            val mtuOk = try { g.requestMtu(247) } catch (_: Throwable) { false }
            if (!mtuOk) enableNotify(g, nc)
            scheduler.schedule({ enableNotify(g, notifyChar ?: return@schedule) }, 450, TimeUnit.MILLISECONDS)
            scheduler.schedule({ if (!handshakeStarted.get() && gatt === g) startHandshake() }, 1200, TimeUnit.MILLISECONDS)
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (g !== gatt) return
            log("MTU=$mtu（连接后 ${System.currentTimeMillis() - tConnectedAt} ms）")
            enableNotify(g, notifyChar ?: return)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (g !== gatt) return
            if (shortUuid(descriptor.uuid) == SHORT_CCCD) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    log("✓ 已开启 ffe5 通知（CCCD=${descriptor.uuid}）")
                    if (gatt === g) startHandshake()
                } else {
                    log("✗ 订阅通知失败 status=$status，仍尝试握手")
                    startHandshake()
                }
            }
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (g !== gatt) return
            @Suppress("DEPRECATION")
            val value = characteristic.value ?: return
            if (isNotify(characteristic)) notifyQ.offer(value.copyOf())
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (g !== gatt) return
            if (isNotify(characteristic)) notifyQ.offer(value.copyOf())
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (g !== gatt) return
            rssiReqPending = false
            if (status == BluetoothGatt.GATT_SUCCESS && rssi in -127..-1) {
                rssiFail = 0
                addSample(rssi)
            } else {
                rssiFail++
                scanRssi.takeIf { it in -127..-1 }?.let { addSample(it) }
            }
        }
    }

    private fun isNotify(c: BluetoothGattCharacteristic): Boolean =
        shortUuid(c.uuid) == SHORT_NOTIFY || c.uuid == notifyChar?.uuid

    private fun enableNotify(g: BluetoothGatt, nc: BluetoothGattCharacteristic) {
        if (gatt !== g) return
        if (!notifyRequested.compareAndSet(false, true)) return
        try {
            val ok = g.setCharacteristicNotification(nc, true)
            var cccd = nc.getDescriptor(UUID_CCCD)
            if (cccd == null) cccd = nc.descriptors.firstOrNull { shortUuid(it.uuid) == SHORT_CCCD }
            if (cccd == null) {
                log("未找到 CCCD 描述符（desc=${nc.descriptors.joinToString { it.uuid.toString() }}），直接开始握手")
                startHandshake()
                return
            }
            val value = if ((nc.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0 &&
                (nc.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0
            ) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            val wrote = if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = value
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
            log("订阅通知 ffe5：ok=$ok wrote=$wrote（CCCD=${cccd.uuid}）")
            if (!ok || !wrote) startHandshake()
        } catch (e: Throwable) {
            log("订阅通知异常：${e.message}，直接开始握手")
            startHandshake()
        }
    }

    private fun startHandshake() {
        if (!handshakeStarted.compareAndSet(false, true)) return
        worker.execute { handshake() }
    }

    private fun fail(message: String) {
        connecting.set(false)
        // 主动释放本次连接（丢弃本地引用后再断开，回调里 g !== gatt 会被忽略）：
        // 避免超时/失败后旧 GATT 仍占着车机的单连接槽位，导致重连时「连上即断」
        val g = gatt
        gatt = null
        writeChar = null
        notifyChar = null
        stopPeps()
        try { g?.disconnect() } catch (_: Throwable) {}
        try { g?.close() } catch (_: Throwable) {}
        setState(State.ERROR, message)
    }

    private fun setState(s: State, detail: String) {
        if (closed.get() && s != State.DISCONNECTED) return
        state = s
        stateDetail = detail
        listener.onState(s, detail)
    }

    private fun log(line: String) = listener.onLog(line)

    // ======================= 握手 / 会话 =======================

    private fun handshake() {
        try {
            setState(State.HANDSHAKING, "H 握手")
            tHandshakeStart = System.currentTimeMillis()
            val stale = drainNotifyQ()
            if (stale > 0) log("· 握手开始前丢弃 $stale 个残留通知")
            if (step("H 握手", VckProto.CMD_H, "48", 900) == null) throw IllegalStateException("H 无响应")
            if (step("Y 同步", VckProto.CMD_Y, "59", 900) == null) throw IllegalStateException("Y 无响应")
            val iResp = step("I 读车辆信息", VckProto.CMD_I, "49", 1000) ?: throw IllegalStateException("I 无响应")
            val info = VckProto.parseIFrame(iResp)
            if (info.tRnd.length != 16) throw IllegalStateException("I 响应缺 tRnd：$iResp")
            if (info.seid.length != 16) throw IllegalStateException("I 响应缺 SEID：$iResp")
            log("车端 tRnd=${info.tRnd}  SEID=${info.seid}")
            val aFrame = VckProto.computeAFrame(mat, info.tRnd)
            val ar = step("A 认证（现算）", aFrame, "41", 1200) ?: throw IllegalStateException("A 无响应")
            val aStatus = VckProto.parseAStatus(ar)
            if (aStatus != 0) {
                val code = "0x%02x".format(aStatus)
                if (aStatus == 0x0e) {
                    val taken = listener.onAuthRejected(aStatus, ar)
                    log("✗ A 认证被拒 status=$code（车端不认可本机当前离线钥匙/会话）${if (taken) " → 已交由上层自动重拉离线钥匙" else ""}")
                    throw IllegalStateException(
                        if (taken) "A 认证被拒 $code（车端不认可本机当前离线钥匙，正在自动重拉离线钥匙）"
                        else "A 认证被拒 $code（车端不认可本机当前离线钥匙：可能被官方 App/其他钥匙占用或车端钥匙状态已变）"
                    )
                }
                log("✗ A 认证被拒 status=$code")
                throw IllegalStateException("A 认证被拒 $code：$ar")
            }
            log("✅ A 认证通过：$ar")
            if (authOnlyRequested) {
                setState(State.AUTH_ONLY, "只认证通过（未建会话，车机约 5s 后断开）")
                return
            }
            val sf = VckProto.buildSFrame(mat.vckKeyHex, info.tRnd, VckProto.hexAscii(info.seid))
            val sResp = step("S 密钥交换（现造）", sf.frame, "53", 1200) ?: throw IllegalStateException("S 无响应")
            if (sResp.length >= 4 && sResp.substring(2, 4) == "01") {
                throw IllegalStateException("S 密钥交换被拒：$sResp")
            }
            val sack = try {
                VckProto.parseSAck(mat.vckKeyHex, sResp)
            } catch (e: Throwable) {
                throw IllegalStateException("S_Ack 解析失败（${e.message}）")
            }
            if (sack.f6.length != 64) throw IllegalStateException("S_Ack 缺 32B 会话随机 f6")
            log("✅ S_Ack 已解析：f6=${sack.f6}")
            val sess = VckProto.deriveSession(info.tRnd, sf.rand8, sf.rand32, sack.f6)
            sk = sess.sk
            ssc = sess.ssc
            gsn = 0
            log("会话密钥就绪 SSC=${sess.ssc} SK=${sess.sk}")
            // 保留连接/握手期间预热的 RSSI 样本（不再清空），让首个 O 包与走近判定立刻可用
            pepsSent = 0; tickCount = 0; rssiFail = 0
            tReadyAt = System.currentTimeMillis()
            log("⏱ 连接→就绪共 ${tReadyAt - tConnectedAt} ms（其中握手 ${tReadyAt - tHandshakeStart} ms）")
            try { gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED) } catch (_: Throwable) {}
            setState(State.READY, "会话已建立")
            startPeps()
        } catch (e: Throwable) {
            log("握手失败：${e.message}")
            fail("握手失败：${e.message}")
            try { gatt?.disconnect() } catch (_: Throwable) {}
        }
    }

    /**
     * 发送请求并等待响应。`expectCmd` 只匹配响应的**命令首字节**（如 "49"），
     * 第二字节通常是负载长度（或状态/类型），不同车型可能不同，不能写死整段帧头。
     */
    private fun step(label: String, hex: String, expectCmd: String, timeoutMs: Long, retries: Int = 1): String? {
        var attempt = 0
        while (attempt <= retries) {
            attempt++
            val suffix = if (attempt > 1) "（重发 ${attempt - 1}）" else ""
            // 发送前清掉此前遗留的通知：避免把上一步/上一次重发的陈旧响应（如旧 I 帧）当成本步回复
            val stale = drainNotifyQ()
            if (stale > 0) log("· $label 发送前丢弃 $stale 个陈旧通知")
            if (writeHex(hex)) {
                log("→ $label $suffix${abbrev(hex)}")
                val r = waitForCmd(expectCmd, timeoutMs)
                if (r != null) {
                    log("✓ $label 收到响应${if (attempt > 1) "（重发后）" else ""}")
                    return r
                }
                log("✗ $label 超时（${timeoutMs} ms 未收到 $expectCmd 命令响应）$suffix")
            } else {
                log("✗ $label 写入失败$suffix")
            }
            if (attempt <= retries) Thread.sleep(60)
        }
        return null
    }

    /** 丢弃通知队列里已到达但尚未被读取的帧，返回丢弃数量。 */
    private fun drainNotifyQ(): Int {
        var n = 0
        while (notifyQ.poll() != null) n++
        return n
    }

    private fun waitForCmd(cmd: String, timeoutMs: Long): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) return null
            val bytes = notifyQ.poll(left, TimeUnit.MILLISECONDS) ?: return null
            val hex = VckProto.bytesToHex(bytes)
            log("← ${abbrev(hex)}${describe(hex)}")
            if (hex.startsWith(cmd)) return hex
        }
    }

    private val writeLock = Any()

    private fun writeHex(hex: String): Boolean {
        val g = gatt ?: return false
        val c = writeChar ?: return false
        val data = VckProto.hexToBytes(hex)
        synchronized(writeLock) {
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    var st = g.writeCharacteristic(c, data, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                    if (st == BluetoothStatusCodes.SUCCESS) return true
                    Thread.sleep(25)
                    st = g.writeCharacteristic(c, data, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                    if (st == BluetoothStatusCodes.SUCCESS) return true
                    st = g.writeCharacteristic(c, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                    if (st != BluetoothStatusCodes.SUCCESS) log("写入失败 status=$st")
                    return st == BluetoothStatusCodes.SUCCESS
                }
                @Suppress("DEPRECATION")
                c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                @Suppress("DEPRECATION")
                var ok = c.setValue(data) && g.writeCharacteristic(c)
                if (!ok) {
                    Thread.sleep(25)
                    @Suppress("DEPRECATION")
                    ok = c.setValue(data) && g.writeCharacteristic(c)
                }
                if (!ok) {
                    @Suppress("DEPRECATION")
                    c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    @Suppress("DEPRECATION")
                    ok = c.setValue(data) && g.writeCharacteristic(c)
                }
                return ok
            } catch (e: Throwable) {
                log("写入异常：${e.message}")
                return false
            }
        }
    }

    private fun runCommand(name: String, cmd1: Int, cmd2: Int, receiptCmd: Int): Pair<Boolean, String> {
        if (state != State.READY || sk.isEmpty() || ssc.isEmpty()) return false to "BLE 会话未就绪"
        pepsPaused = true
        try {
            var lastDetail = "未执行"
            for (attempt in 1..3) {
                if (state != State.READY) return false to "会话已断开"
                val g = gsn
                gsn += 2
                val ackG = g + 1
                val frame = VckProto.buildCFrame(sk, ssc, g, cmd1, cmd2)
                notifyQ.clear()
                if (!writeHex(frame)) {
                    lastDetail = "C 帧写入失败"
                    Thread.sleep(150)
                    continue
                }
                log("→ $name${if (attempt > 1) "（重试$attempt）" else ""} C帧 g=$g ${abbrev(frame)}")
                val ackHex = waitForCmd("43", 2500)
                if (ackHex == null) {
                    lastDetail = "未收到 43 命令应答"
                    log("✗ $name 未收到 43 命令应答")
                    Thread.sleep(150)
                    continue
                }
                if (VckProto.isShortCFrame(ackHex)) {
                    val st = VckProto.parseShortCStatus(ackHex)
                    lastDetail = "车机短应答拒绝（status=${st?.let { "0x%02x".format(it) } ?: "?"}，会话可能被官方 App/其他钥匙连接占用）"
                    log("✗ $name $lastDetail")
                    return false to lastDetail
                }
                val ack = try {
                    VckProto.decryptCAck(sk, ssc, ackG, ackHex)
                } catch (e: Throwable) {
                    lastDetail = "C_Ack 无法用当前会话解密（会话可能已被其他钥匙连接重置）"
                    log("✗ $name $lastDetail：${e.message}")
                    return false to lastDetail
                }
                log("← C_Ack（请求 g=$g / 应答 g=$ackG）状态=${ack.status}${if (ack.status == 100) "（成功）" else "（非 100）"}")
                if (ack.status != 100) return false to "C_Ack 状态 ${ack.status}"
                val receipt = waitReceipt(receiptCmd, 5000)
                if (receipt != null) {
                    log("✓ $name 回执 63 08 ${"%02x".format(receiptCmd)} ${"%02x".format(receipt.status)}")
                    val tail = CommandFailure.receiptText(receipt.status)?.let { "，$it" } ?: ""
                    return (receipt.status == 1) to if (receipt.status == 1) "回执成功" else "回执异常（status=0x%02x$tail）".format(receipt.status)
                }
                lastDetail = "未等到 0x63 回执"
                log("⚠ $name C_Ack 100 但未等到 0x63 回执，换下一 g 重试")
                Thread.sleep(150)
            }
            return false to lastDetail
        } catch (e: Throwable) {
            return false to (e.message ?: e.javaClass.simpleName)
        } finally {
            try { Thread.sleep(200) } catch (_: InterruptedException) {}
            pepsPaused = false
        }
    }

    private fun waitReceipt(receiptCmd: Int, timeoutMs: Long): VckProto.Receipt? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) return null
            val bytes = notifyQ.poll(left, TimeUnit.MILLISECONDS) ?: return null
            val hex = VckProto.bytesToHex(bytes)
            log("← ${abbrev(hex)}${describe(hex)}")
            val receipt = VckProto.parseReceipt(hex) ?: continue
            if (receipt.cmd == receiptCmd) return receipt
        }
    }

    // ======================= PEPS / RSSI =======================

    private fun startPeps() {
        stopPeps()
        pepsPaused = false
        pepsFuture = scheduler.scheduleAtFixedRate({ pepsTick() }, 0, 100, TimeUnit.MILLISECONDS)
    }

    private fun stopPeps() {
        pepsFuture?.cancel(false)
        pepsFuture = null
        pepsPaused = false
        stopFallbackScan()
    }

    private fun pepsTick() {
        val st = state
        // 连接成功后（发现服务/握手期间）即开始预热 RSSI 采样；只有 READY 才发位置包
        if (st != State.READY && st != State.DISCOVERING && st != State.HANDSHAKING) return
        val now = System.currentTimeMillis()
        if (rssiReqPending && now - rssiReqAt > 260) {
            rssiReqPending = false
            rssiFail++
            scanRssi.takeIf { it in -127..-1 }?.let { addSample(it) }
        }
        if (!pepsPaused && !rssiReqPending) {
            val g = gatt
            if (g != null) {
                rssiReqAt = now
                rssiReqPending = true
                val ok = try { g.readRemoteRssi() } catch (_: Throwable) { false }
                if (!ok) {
                    rssiReqPending = false
                    rssiFail++
                    scanRssi.takeIf { it in -127..-1 }?.let { addSample(it) }
                }
            }
        }
        if (st == State.READY && rssiFail >= 3 && !fallbackScanning && !pepsPaused) startFallbackScan()
        if (st != State.READY || sk.isEmpty()) return
        // 就绪后首个 O 包：等第一个预热样本（或已有样本）立即发出，不再等满 1 秒的 10 个 tick
        if (pepsSent == 0 && !pepsPaused) {
            sendPeps()
            tickCount = 0
            return
        }
        val t = ++tickCount
        if (t % 10 != 0) return
        if (pepsPaused) {
            // 命令期间只停 RSSI 采样，O 位置包沿用上一次分区，保持会话活性
            val keepZone = when {
                forceStartZone -> VckProto.ZONE_START_PS
                lastZone > 0 -> lastZone
                else -> VckProto.ZONE_PSPE
            }
            writeHex(VckProto.pepsFrame(keepZone))
            return
        }
        sendPeps()
    }

    private fun addSample(rssi: Int) {
        synchronized(rssiLock) {
            lastRssi = rssi
            rssiWindow.addLast(rssi)
            while (rssiWindow.size > 20) rssiWindow.removeFirst()
        }
        val a = trimmedAverage()
        if (!a.isNaN()) {
            val fa = fastAverage()
            listener.onSample(rssi, a, if (fa.isNaN()) a else fa)
        }
    }

    /** 最近约 0.8 秒（≤8 个样本）的截尾快均值：走近判定用，滞后比 20 点均值小。 */
    private fun fastAverage(): Double {
        val sorted: List<Int>
        synchronized(rssiLock) {
            if (rssiWindow.isEmpty()) return Double.NaN
            sorted = rssiWindow.sorted()
        }
        val n = sorted.size
        val trim = if (n >= 6) 1 else 0
        var sum = 0
        for (i in trim until n - trim) sum += sorted[i]
        return sum.toDouble() / (n - 2 * trim)
    }

    private fun trimmedAverage(): Double {
        val sorted: List<Int>
        synchronized(rssiLock) {
            if (rssiWindow.isEmpty()) return Double.NaN
            sorted = rssiWindow.sorted()
        }
        val n = sorted.size
        val trim = if (n >= 14) n / 7 else 0
        var sum = 0
        for (i in trim until n - trim) sum += sorted[i]
        return sum.toDouble() / (n - 2 * trim)
    }

    private fun sendPeps() {
        val avg = trimmedAverage()
        if (avg.isNaN()) return
        val count = pepsSent + 1
        val zone = VckProto.pepsZone(count, avg, forceStartZone)
        val frame = VckProto.pepsFrame(zone)
        val ok = writeHex(frame)
        if (!ok) { log("✗ O 位置包写入失败"); return }
        pepsSent = count
        lastZone = zone
        lastAvg = avg
        if (count == 1 && tReadyAt > 0L) {
            log("⏱ 就绪→首个 O 位置包 ${System.currentTimeMillis() - tReadyAt} ms")
        }
        if (count <= 4 || count % 10 == 0) {
            log("→ O 位置包 $frame（第 $count 次 · ${zoneName(zone)} · 均值 ${"%.1f".format(avg)} · 末值 $lastRssi）")
        }
        listener.onRssi(lastRssi, avg, zone, true, count)
    }

    private fun startFallbackScan() {
        val scanner = adapter?.bluetoothLeScanner ?: return
        fallbackScanning = true
        val mac = currentDevice?.address
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                if (dev.address == mac || dev.address.equals(bleMac, ignoreCase = true)) scanRssi = result.rssi
            }
        }
        fallbackScanCallback = cb
        try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
        } catch (_: Throwable) {
            fallbackScanning = false
            return
        }
        scheduler.schedule({ stopFallbackScan() }, 2500, TimeUnit.MILLISECONDS)
    }

    private fun stopFallbackScan() {
        val cb = fallbackScanCallback ?: return
        fallbackScanCallback = null
        fallbackScanning = false
        try { adapter?.bluetoothLeScanner?.stopScan(cb) } catch (_: Throwable) {}
    }

    // ======================= 文本工具 =======================

    private fun abbrev(hex: String): String = if (hex.length > 96) hex.take(96) + "…(${hex.length / 2}B)" else hex

    private fun describe(hex: String): String = when {
        // 按命令首字节识别；第二字节是长度/状态/类型，会随车型与帧内容变化，不能写死
        hex.startsWith("48") && hex.length >= 4 -> "   [H 握手响应]"
        hex.startsWith("59") && hex.length >= 4 -> "   [Y 同步响应]"
        hex.startsWith("49") && hex.length > 8 -> "   [I 车机信息]"
        hex.startsWith("41") && hex.length >= 6 -> {
            val st = runCatching { VckProto.parseAStatus(hex) }.getOrNull()
            when (st) {
                0 -> "   [A 认证响应]（成功）"
                0x0e -> "   [A 认证响应]（被拒 0x0e：车端不认可当前离线钥匙/会话）"
                null -> "   [A 认证响应]（失败）"
                else -> "   [A 认证响应]（失败 status=0x%02x）".format(st)
            }
        }
        hex.startsWith("53") ->
            if (hex.length >= 4 && hex.substring(2, 4) == "01") "   [S 帧被拒]" else "   [S_Ack 会话应答]"
        hex.startsWith("43") ->
            if (VckProto.isShortCFrame(hex)) "   [C 命令短应答]" else "   [C_Ack 命令应答]"
        hex.startsWith("630801") -> "   [解锁回执]"
        hex.startsWith("630802") -> "   [上锁回执]"
        hex.startsWith("630814") -> "   [查询回执]"
        hex.startsWith("6321") -> "   [车机断开通知]"
        hex.startsWith("63") -> "   [0x63 回执]"
        hex.startsWith("51") && hex.length > 60 -> "   [Q 遥测]"
        else -> ""
    }

    fun zoneName(zone: Int): String = when (zone) {
        VckProto.ZONE_LOCK_OR_START_PE -> "PE 解锁区"
        VckProto.ZONE_START_PS -> "PS 启动区"
        VckProto.ZONE_PSPE -> "PSPE 解锁+启动区"
        VckProto.ZONE_FAR -> "远"
        else -> "未知"
    }

    companion object {
        // 本车车机特征用的是自定义基址 0010-0080-0080-00805f9b34fb（由设备侧实际发现，见 JetourBleClient 常量）
        val UUID_SERVICE: UUID = UUID.fromString("00000001-0010-0080-0080-00805f9b34fb")
        val UUID_WRITE: UUID = UUID.fromString("0000ffe0-0010-0080-0080-00805f9b34fb")
        val UUID_NOTIFY: UUID = UUID.fromString("0000ffe5-0010-0080-0080-00805f9b34fb")
        val UUID_CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val SHORT_WRITE = 0xFFE0
        const val SHORT_NOTIFY = 0xFFE5
        const val SHORT_CCCD = 0x2902
        /** 取 128 位 UUID 的 16 位短值（time_low 低 16 位），不依赖基址。 */
        fun shortUuid(u: UUID): Int = ((u.mostSignificantBits ushr 32) and 0xFFFFL).toInt()

        internal val MAC_RE = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")
    }
}
