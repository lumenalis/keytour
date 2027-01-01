package io.github.cherycontrol.jetourble

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** 0x0e 自动重拉离线钥匙限频状态（上次时间 / 当日次数）的本地偏好文件名。 */
private const val REFRESH_PREFS = "jetour_ble_refresh"

/**
 * 蓝牙数字钥匙总控：连接生命周期、钥匙材料下发、手动解锁/上锁（BLE 优先 + 云控兜底）、
 * 无感状态机（走近自动解锁 / 远离自动上锁）、日志环形缓冲。UI 只需轮询/订阅本对象。
 */
object KeyManager {
    interface Observer { fun onKeyChanged() }

    @Volatile var state: String = "IDLE"; private set
    @Volatile var detail: String = ""; private set
    @Volatile var rssi: Int = 0; private set
    @Volatile var avg: Double = 0.0; private set
    @Volatile var zone: Int = 0; private set
    @Volatile var pepsSent: Int = 0; private set
    @Volatile var lastCommand: String = ""; private set
    @Volatile var cloudBusy: Boolean = false; private set
    @Volatile var autoLockState: String = "unknown"; private set      // unknown / unlocked / locked
    @Volatile var driveMode: Boolean = false; private set             // 解锁后驾驶窗口：O 位置包固定报启动区
    @Volatile var serviceRunning: Boolean = false; private set
    @Volatile var busy: Boolean = false; private set                  // 正在执行解锁/上锁

    private val logs = ArrayDeque<String>()
    private val logLock = Any()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private const val LOG_FILE = "key-logs.txt"
    private const val LOG_FILE_MAX_BYTES = 512 * 1024L

    private const val AUTO_UNLOCK_RETRY_MS = 2_500L
    private var app: Context? = null
    private var cfg: BleConfig? = null
    private var secure: SecurePrefs? = null
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "jetour-key-io").apply { isDaemon = true } }
    /** 官方云端请求单独串行执行，避免等待回执时阻塞日志落盘等 io 任务。 */
    private val cloudIo = Executors.newSingleThreadExecutor { r -> Thread(r, "jetour-key-cloud").apply { isDaemon = true } }
    private var client: JetourBleClient? = null
    @Volatile private var keepAlive = false
    private var reconnectAttempts = 0
    private val reconnectPending = AtomicBoolean(false)
    @Volatile private var preferLowPower = false   // 远距待机后直接进低功耗等待，不再连续扫描
    private var farSince = 0L                        // 已锁车 + RSSI 持续远距的起始时间
    @Volatile private var linkGen = 0
    private var lastAutoAt = 0L
    /** 蓝牙断开补上锁的会话令牌：重新连接/断开/再次断开都会作废先前的定时检查。 */
    @Volatile private var linkLostLockToken = 0
    /** 一轮断连补上锁正在等待或执行（防止每次断连都重开新轮）。 */
    @Volatile private var cloudLockRound = false
    /** 本次离开已尝试满或车端明确拒绝（车门未关/启动中）；重新连上或解锁成功后恢复。 */
    @Volatile private var cloudLockBlocked = false
    /** 最近一次连上（READY）的时间：用于重连后自动上锁保护窗口。 */
    @Volatile private var readyAt = 0L
    @Volatile private var nearSeenSinceReady = false
    @Volatile private var lockGraceLogged = false
    /** 自动解锁已暂停（车端非远程模式，或连续失败达到上限）；离开近场/重新连上后恢复。 */
    @Volatile private var unlockBlocked = false
    @Volatile private var unlockFailCount = 0
    // 0x0e 自动重拉离线钥匙（限频见 KeyRefreshPolicy）
    private val refreshLock = Any()
    @Volatile private var refreshInFlight = false
    private var refreshSeq = 0
    private var autoState = AutoRecovery.State()
    // 自动解锁失败后 2.5 秒重试（不必等满整段冷却）；自动上锁失败仍按冷却间隔重试
    private val unlockFailRetryAt = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var fastAvg: Double = 0.0
    private var nearStreak = 0
    private var farStreak = 0
    private val observers = CopyOnWriteArrayList<Observer>()

    // ======================= 初始化 / 配置 =======================

    fun init(context: Context) {
        if (app != null) return
        val c = context.applicationContext
        app = c
        cfg = BleConfig(c)
        cfg!!.migrate()
        secure = SecurePrefs(c)
        loadLogs(c)
    }

    fun config(): BleConfig {
        init(app ?: error("KeyManager 未初始化"))
        return cfg!!
    }

    fun hasMaterial(): Boolean = secure?.material() != null

    fun clearMaterial() {
        init(app ?: return)
        secure!!.clearMaterial()
        addLog("已清除本机钥匙材料")
        notifyObservers()
    }

    fun materialInfo(): String {
        val ex = secure?.material() ?: return "未获取"
        val name = scanPrefix(ex).ifBlank { "未设置" }
        val mac = scanMac(ex).ifBlank { "未设置" }
        // 不回显密钥内容，只显示 VIN 尾号与扫描匹配信息。
        return "VIN=…${ex.material.vin.takeLast(6)} · 蓝牙名 $name · MAC $mac"
    }

    /** 广播名前缀：设置项优先（原样作前缀）；否则取材料 bleName 的前 3 位（兼容旧材料格式）。 */
    private fun scanPrefix(ex: SecurePrefs.KeyMaterialEx): String {
        val override = cfg?.bleName?.trim().orEmpty()
        if (override.isNotEmpty()) return override
        val name = ex.bleName.trim()
        return if (name.length > 3) name.take(3) else name
    }

    /** 车机 MAC：设置项优先，其次材料 bleMac。 */
    private fun scanMac(ex: SecurePrefs.KeyMaterialEx): String =
        cfg?.bleMac?.trim().orEmpty().ifBlank { ex.bleMac.trim() }

    fun addObserver(o: Observer) { observers.addIfAbsent(o) }
    fun removeObserver(o: Observer) { observers.remove(o) }

    private fun notifyObservers() {
        if (Looper.myLooper() == Looper.getMainLooper()) observers.forEach { it.onKeyChanged() }
        else main.post { observers.forEach { it.onKeyChanged() } }
    }

    fun addLog(line: String) {
        val ts = fmt.format(Date())
        val entry = "$ts  $line"
        synchronized(logLock) {
            logs.addLast(entry)
            while (logs.size > 1500) logs.removeFirst()
        }
        persistLog(entry)
    }

    fun logs(): List<String> = synchronized(logLock) { logs.toList() }
    fun clearLogs() {
        synchronized(logLock) { logs.clear() }
        app?.let { c -> io.execute { try { File(c.filesDir, LOG_FILE).writeText("") } catch (_: Throwable) {} } }
        notifyObservers()
    }

    /** 读取上次保存的实时日志（最多 1500 行）；文件损坏或不存在时忽略。 */
    private fun loadLogs(c: Context) {
        try {
            val f = File(c.filesDir, LOG_FILE)
            if (!f.isFile) return
            val lines = f.readLines().filter { it.isNotBlank() }.takeLast(1500)
            if (lines.isEmpty()) return
            synchronized(logLock) {
                logs.clear()
                lines.forEach { logs.addLast(it) }
            }
        } catch (_: Throwable) {}
    }

    /** 追加写入应用私有目录；超过上限时用当前内存中的环形缓冲重写，保证重启后仍可查看/分享。 */
    private fun persistLog(entry: String) {
        val c = app ?: return
        io.execute {
            try {
                val f = File(c.filesDir, LOG_FILE)
                if (f.length() > LOG_FILE_MAX_BYTES) {
                    f.writeText(synchronized(logLock) { logs.joinToString("\n", postfix = "\n") })
                } else {
                    f.appendText(entry + "\n")
                }
            } catch (_: Throwable) {}
        }
    }

    private fun setState(s: String, d: String) {
        state = s; detail = d; notifyObservers()
    }

    /** 更新无感状态机，并同步公开的 autoLockState（供 UI / 云控兜底判断）。 */
    private fun updateAuto(s: AutoRecovery.State) {
        autoState = s
        autoLockState = s.autoLockState
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    // ======================= 0x0e 自动重拉离线钥匙 =======================

    private fun isRefreshInFlight(): Boolean = synchronized(refreshLock) { refreshInFlight }

    private fun currentVin(): String {
        val fromCfg = cfg?.vin?.trim()?.uppercase().orEmpty()
        if (fromCfg.length == 17) return fromCfg
        return secure?.material()?.material?.vin?.trim()?.uppercase().orEmpty()
    }

    private fun loadRefreshPolicy(): KeyRefreshPolicy.State {
        val c = app ?: return KeyRefreshPolicy.State()
        val p = c.getSharedPreferences(REFRESH_PREFS, Context.MODE_PRIVATE)
        return KeyRefreshPolicy.State(
            dayKey = p.getString("day", "") ?: "",
            count = p.getInt("count", 0),
            lastAt = p.getLong("lastAt", 0L)
        )
    }

    private fun saveRefreshPolicy(s: KeyRefreshPolicy.State) {
        val c = app ?: return
        c.getSharedPreferences(REFRESH_PREFS, Context.MODE_PRIVATE).edit()
            .putString("day", s.dayKey)
            .putInt("count", s.count)
            .putLong("lastAt", s.lastAt)
            .commit()
    }

    /**
     * A 认证被车端拒绝（0x0e：车端不认可本机当前离线钥匙/会话）。
     * 在握手线程同步调用：允许重拉时立即占用 `refreshInFlight` 并异步拉取，返回 true 让上层接管后续重连节奏；
     * 未接入重拉或已限频时返回 false（按常规节奏重连）。
     */
    private fun handleAuthRejected(status: Int, raw: String): Boolean {
        if (status != 0x0e) return false
        val handler = OfflineKeyRefresh.handler
        if (handler == null) {
            addLog("⚠ A 认证被拒 0x0e：车端不认可本机当前离线钥匙；未接入自动重拉（请先登录捷途账号），稍后重试或先用官方 App 激活钥匙")
            return false
        }
        val vin = currentVin()
        if (vin.length != 17) {
            addLog("⚠ A 认证被拒 0x0e：缺少 17 位 VIN，无法自动重拉离线钥匙")
            return false
        }
        val now = System.currentTimeMillis()
        if (!KeyRefreshPolicy.allowed(loadRefreshPolicy(), now)) {
            addLog("⚠ A 认证被拒 0x0e：自动重拉离线钥匙已限频（间隔 10 分钟、每天最多 ${KeyRefreshPolicy.MAX_PER_DAY} 次），本次不重拉；请稍后重试或先用官方 App 解锁/激活钥匙")
            return false
        }
        var seq = -1
        synchronized(refreshLock) {
            if (refreshInFlight) {
                addLog("0x0e：已在进行自动重拉离线钥匙，等待结果…")
                return true
            }
            refreshInFlight = true
            refreshSeq++
            seq = refreshSeq
        }
        val rl = KeyRefreshPolicy.next(loadRefreshPolicy(), now)
        saveRefreshPolicy(rl)
        addLog("⚠ A 认证被拒 0x0e：车端不认可本机当前离线钥匙 → 自动从云端重拉本车离线钥匙（今日第 ${rl.count}/${KeyRefreshPolicy.MAX_PER_DAY} 次）…")
        io.execute {
            val r = try {
                handler.pull(vin)
            } catch (e: Throwable) {
                OfflineKeyRefresh.Result(false, false, "", e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName)
            }
            main.post { onRefreshFinished(seq, r) }
        }
        main.postDelayed({
            val timedOut = synchronized(refreshLock) {
                if (refreshSeq == seq && refreshInFlight) { refreshInFlight = false; refreshSeq++; true } else false
            }
            if (timedOut) {
                addLog("⚠ 自动重拉离线钥匙超时（${KeyRefreshPolicy.PULL_TIMEOUT_MS / 1000} 秒无结果），改按常规重连")
                if (keepAlive && state != "READY") scheduleReconnect(linkGen)
            }
        }, KeyRefreshPolicy.PULL_TIMEOUT_MS)
        return true
    }

    private fun onRefreshFinished(seq: Int, r: OfflineKeyRefresh.Result) {
        val valid = synchronized(refreshLock) {
            if (refreshSeq == seq && refreshInFlight) {
                refreshInFlight = false; refreshSeq++; true
            } else false
        }
        if (!valid) return
        if (!r.ok) {
            addLog("✗ 自动重拉离线钥匙失败：${r.message.ifBlank { "未知错误" }}")
            if (keepAlive && state != "READY") scheduleReconnect(linkGen)
            return
        }
        val keyId = r.keyId.ifBlank { "—" }
        val wait = KeyRefreshPolicy.RECONNECT_DELAY_MS / 1000
        if (r.changed) {
            addLog("✓ 已重拉离线钥匙（keyId=$keyId，材料已更新）→ $wait 秒后用新材料重连")
        } else {
            addLog("⚠ 已重拉离线钥匙但材料未变化（keyId=$keyId）：问题可能在车端钥匙状态/会话被官方 App 或其他钥匙占用；$wait 秒后重连一次，若仍 0x0e 请先用官方 App 解锁/激活，或关闭官方 App 蓝牙钥匙后再试")
        }
        if (!keepAlive) return
        val gen = linkGen
        main.postDelayed({
            if (!keepAlive || gen != linkGen || state == "READY") return@postDelayed
            val ex = secure?.material() ?: return@postDelayed
            reconnectAttempts = 0
            launch(ex, authOnly = false)
        }, KeyRefreshPolicy.RECONNECT_DELAY_MS)
    }

    // ======================= 驾驶窗口（启动区） =======================

    /** 解锁成功 → 驾驶窗口开（车机看到启动区，允许启动）；上锁成功/断开 → 关闭恢复 RSSI 分档。 */
    private fun applyDriveMode(on: Boolean, reason: String) {
        if (driveMode == on) return
        driveMode = on
        if (state == "READY") client?.setDriveMode(on, reason)
        notifyObservers()
    }

    // ======================= 连接生命周期 =======================

    fun startLink(authOnly: Boolean = false) {
        init(app ?: return)
        val ex = secure!!.material()
        if (ex == null) {
            state = "NO_MATERIAL"; detail = "缺少钥匙材料"; addLog("⚠ 缺少钥匙材料：请先在蓝牙钥匙页点「一键领取本车钥匙」或导入本车材料"); notifyObservers(); return
        }
        if (scanPrefix(ex).isEmpty() && scanMac(ex).isEmpty()) {
            state = "NO_MATERIAL"; detail = "缺少车机蓝牙名或 MAC"
            addLog("⚠ 缺少车机蓝牙名称/MAC：请在设置里填写车机蓝牙广播名（或导入含 bleName/bleMac 的材料），避免误连其他设备")
            notifyObservers(); return
        }
        keepAlive = true
        linkLostLockToken++
        cloudLockRound = false
        cloudLockBlocked = false
        reconnectAttempts = 0
        reconnectPending.set(false)
        preferLowPower = false
        farSince = 0L
        updateAuto(AutoRecovery.State()); fastAvg = 0.0; nearStreak = 0; farStreak = 0
        driveMode = false
        readyAt = 0L; nearSeenSinceReady = false; lockGraceLogged = false
        unlockBlocked = false; unlockFailCount = 0; unlockFailRetryAt.set(0L)
        launch(ex, authOnly)
    }

    private fun launch(ex: SecurePrefs.KeyMaterialEx, authOnly: Boolean, lowPower: Boolean = false) {
        val c = app ?: return
        val old = client
        client = null
        try { old?.release() } catch (_: Throwable) {}
        reconnectPending.set(false)
        // 重新建链：允许重新尝试自动解锁；重连保护窗口重新计时，补上锁的「已尝试/被拒绝」记录保留到真正 READY 或解锁成功
        readyAt = 0L; nearSeenSinceReady = false; lockGraceLogged = false
        unlockBlocked = false; unlockFailCount = 0; unlockFailRetryAt.set(0L)
        if (autoState != AutoRecovery.State()) {
            val before = autoState
            updateAuto(AutoRecovery.onLinkReset(before))
            nearStreak = 0; farStreak = 0; lastAutoAt = 0L; unlockFailRetryAt.set(0L)
            if (before.autoLockState == "unlocked") addLog("无感状态复位：连接重建后允许重新走近解锁（若仍未上锁，远处会再试上锁）")
        }
        linkGen++
        val myGen = linkGen
        val prefix = scanPrefix(ex)
        val mac = scanMac(ex)
        var self: JetourBleClient? = null
        val l = object : JetourBleClient.Listener {
            private fun alive(): Boolean = self != null && client === self && myGen == linkGen
            override fun onState(s: JetourBleClient.State, d: String) {
                if (!alive()) return
                state = s.name
                detail = d
                if (s == JetourBleClient.State.READY) {
                    reconnectAttempts = 0; reconnectPending.set(false)
                    preferLowPower = false; farSince = 0L
                    // 连上即作废待发的云端补上锁，并恢复本次离开的补锁机会；重连保护窗口重新计时
                    readyAt = System.currentTimeMillis()
                    nearSeenSinceReady = false
                    lockGraceLogged = false
                    linkLostLockToken++
                    cloudLockRound = false
                    cloudLockBlocked = false
                    unlockBlocked = false; unlockFailCount = 0; unlockFailRetryAt.set(0L)
                }
                if (s == JetourBleClient.State.DISCONNECTED || s == JetourBleClient.State.ERROR) {
                    rssi = 0; avg = 0.0; zone = 0
                    driveMode = false
                    farSince = 0L
                    if (s == JetourBleClient.State.DISCONNECTED) onLinkLost()
                    if (keepAlive) {
                        if (isRefreshInFlight()) addLog("正在自动重拉离线钥匙，暂缓重连…")
                        else scheduleReconnect(myGen)
                    }
                }
                notifyObservers()
            }
            override fun onAuthRejected(status: Int, raw: String): Boolean {
                if (!alive()) return false
                return handleAuthRejected(status, raw)
            }
            override fun onLog(line: String) { if (alive()) addLog(line) }
            override fun onRssi(r: Int, a: Double, z: Int, sent: Boolean, peps: Int) {
                if (!alive()) return
                rssi = r; avg = a; zone = z; pepsSent = peps
                if (sent) main.post { if (alive()) farIdleCheck() }
            }
            override fun onSample(r: Int, a: Double, fa: Double) {
                if (!alive()) return
                rssi = r; avg = a; fastAvg = fa
                main.post { if (alive()) autoCheck() }
            }
        }
        val cl = JetourBleClient(c, ex.material, mac, prefix, l)
        self = cl
        cl.setAuthOnly(authOnly)
        cl.setLowPowerMode(lowPower)
        client = cl
        addLog(if (lowPower) "低功耗待机：挂起系统自动重连 + 周期扫描（靠近自动连上，不再连续扫描）"
        else "开始扫描广播名 ${prefix.ifEmpty { mac }}…（VIN=…${ex.material.vin.takeLast(6)}）")
        cl.start()
    }

    fun disconnect() {
        keepAlive = false
        linkLostLockToken++
        cloudLockRound = false
        cloudLockBlocked = false
        reconnectPending.set(false)
        preferLowPower = false
        farSince = 0L
        linkGen++
        updateAuto(AutoRecovery.State()); fastAvg = 0.0; nearStreak = 0; farStreak = 0
        driveMode = false
        readyAt = 0L; nearSeenSinceReady = false; lockGraceLogged = false
        unlockBlocked = false; unlockFailCount = 0; unlockFailRetryAt.set(0L)
        val cl = client
        client = null
        try { cl?.disconnect(); cl?.release() } catch (_: Throwable) {}
        rssi = 0; avg = 0.0; zone = 0; pepsSent = 0
        setState("IDLE", "已断开")
    }

    fun commandUnlock(cb: ((Boolean, String) -> Unit)? = null) = doCommand("解锁", 1, 1, 1, "unlock", cb)
    fun commandLock(cb: ((Boolean, String) -> Unit)? = null) = doCommand("上锁", 2, 2, 2, "lock", cb)

    private fun doCommand(
        name: String, cmd1: Int, cmd2: Int, receiptCmd: Int, kind: String,
        cb: ((Boolean, String) -> Unit)?
    ) {
        if (busy) { cb?.invoke(false, "正在执行其他命令"); return }
        busy = true
        lastCommand = "$name：发送中…"
        notifyObservers()
        val done: (Boolean, String) -> Unit = { ok, msg ->
            onMain {
                busy = false
                lastCommand = "$name：${if (ok) "成功" else "失败"}（$msg）"
                if (ok) {
                    updateAuto(if (kind == "unlock") AutoRecovery.onUnlockOk(autoState) else AutoRecovery.onLockOk())
                    lastAutoAt = System.currentTimeMillis()
                    applyDriveMode(kind == "unlock", "${name}成功")
                    if (kind == "unlock") onUnlockConfirmed()
                }
                notifyObservers()
                cb?.invoke(ok, msg)
            }
        }
        val cl = client
        if (cl == null || state != "READY") {
            addLog("$name：BLE 未就绪（$state）→ 官方云端兜底")
            cloudAction(kind, name) { ok, cmsg ->
                done(ok, if (ok) "云端 $cmsg" else "云端失败：${CommandFailure.human(cmsg)}")
            }
            return
        }
        cl.command(name, cmd1, cmd2, receiptCmd) { ok, msg ->
            if (ok) {
                addLog("🎉 ${name}成功（$msg）")
                done(true, msg)
            } else {
                val human = CommandFailure.human(msg)
                addLog("⚠ BLE ${name}失败：$human")
                if (CommandFailure.skipCloudFallback(kind, msg)) {
                    // 车端明确拒绝（非远程模式 / 上锁时车门未关）：云端结果相同，不再兜底白等一轮
                    addLog("$name：车端明确拒绝（$human），跳过官方云端兜底")
                    done(false, human)
                } else if (OfficialCloud.handler != null) {
                    addLog("$name：BLE 失败 → 官方云端兜底")
                    cloudAction(kind, name) { cok, cmsg ->
                        done(cok, if (cok) "云端 $cmsg" else "BLE $human；云端 ${CommandFailure.human(cmsg)}")
                    }
                } else {
                    done(false, human)
                }
            }
        }
    }

    /** 已确认解锁（自动/手动/云端）：恢复自动解锁暂停状态，并让下一次离开重新允许云端补上锁。 */
    private fun onUnlockConfirmed() {
        unlockBlocked = false
        unlockFailCount = 0
        unlockFailRetryAt.set(0L)
        linkLostLockToken++
        cloudLockRound = false
        cloudLockBlocked = false
    }

    // ======================= 官方云端控车（兜底/手动） =======================

    /**
     * 经官方云端下发解锁/上锁（使用当前登录的本人捷途账号，无需自建后端）。
     * 供 BLE 未就绪/失败兜底、蓝牙断开补上锁与页面「云端解锁/云端上锁」共用。
     */
    fun cloudAction(kind: String, name: String, done: (Boolean, String) -> Unit) {
        val handler = OfficialCloud.handler
        if (handler == null) { addLog("云控不可用：请先登录官方捷途账号"); done(false, "请先登录官方捷途账号"); return }
        val vin = currentVin()
        if (vin.length != 17) { addLog("云控不可用：未获取到本车 VIN（请先登录账号并选中本车）"); done(false, "未获取到本车 VIN"); return }
        if (cloudBusy) { addLog("云控已有请求进行中"); done(false, "云控忙"); return }
        cloudBusy = true
        addLog("☁ 官方云端$name（VIN…${vin.takeLast(6)}）…")
        notifyObservers()
        cloudIo.execute {
            val r = try {
                handler.control(vin, kind)
            } catch (e: Throwable) {
                OfficialCloud.Result(false, e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName)
            }
            cloudBusy = false
            val detail = r.message.ifBlank { "—" }
            addLog("☁ 官方云端$name：${if (r.ok) "成功" else "未成功"}（${if (r.ok) detail else CommandFailure.human(detail)}）")
            main.post {
                if (r.ok) {
                    updateAuto(if (kind == "unlock") AutoRecovery.onUnlockOk(autoState) else AutoRecovery.onLockOk())
                    applyDriveMode(kind == "unlock", "云端${name}成功")
                    if (kind == "unlock") onUnlockConfirmed()
                }
                lastCommand = "云端$name：${if (r.ok) "成功" else "失败"}（$detail）"
                notifyObservers()
                done(r.ok, detail)
            }
        }
    }

    /** 查询官方云端车况（用于蓝牙页「云端车况」）。 */
    fun cloudState(done: (Boolean, JSONObject) -> Unit) {
        val handler = OfficialCloud.handler
        if (handler == null) { done(false, JSONObject().put("error", "请先登录官方捷途账号")); return }
        val vin = currentVin()
        if (vin.length != 17) { done(false, JSONObject().put("error", "未获取到本车 VIN")); return }
        if (cloudBusy) { done(false, JSONObject().put("error", "云控忙")); return }
        cloudBusy = true
        notifyObservers()
        cloudIo.execute {
            var state: JSONObject? = null
            var error: String? = null
            try { state = handler.state(vin) } catch (e: Throwable) {
                error = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            }
            cloudBusy = false
            if (error != null) addLog("☁ 官方车况查询失败：$error") else addLog("☁ 官方车况查询成功")
            main.post {
                notifyObservers()
                if (error != null) done(false, JSONObject().put("error", error)) else done(true, state ?: JSONObject())
            }
        }
    }

    // ======================= 自动重连 =======================

    /**
     * 自动重连：永不放弃。
     * 前 [PowerPolicy.FAST_RETRIES] 次快速扫描（覆盖走动/干扰造成的短时断开）；
     * 之后转入低功耗待机（系统 autoConnect + 过滤后的低频窗口扫描），连上后自动恢复官方 PEPS 节奏。
     * 远距待机（已锁车且长时间 RSSI 很低）触发的断开直接进低功耗待机，不再做连续扫描。
     */
    private fun scheduleReconnect(gen: Int) {
        if (!keepAlive || gen != linkGen) return
        if (!reconnectPending.compareAndSet(false, true)) return
        reconnectAttempts++
        val attempt = reconnectAttempts
        val lowPower = PowerPolicy.lowPower(attempt, preferLowPower)
        val delay = PowerPolicy.firstDelayMs(attempt, lowPower)
        if (lowPower) {
            addLog("转入低功耗重连（第 $attempt 次）：系统自动重连 + 周期扫描，${"%.1f".format(delay / 1000.0)} 秒后启动")
        } else {
            addLog("${delay / 1000} 秒后快速重连（第 $attempt 次）")
        }
        main.postDelayed({
            reconnectPending.set(false)
            if (gen != linkGen || !keepAlive) return@postDelayed
            if (state == "DISCONNECTED" || state == "ERROR") {
                val ex = secure?.material() ?: return@postDelayed
                launch(ex, authOnly = false, lowPower = lowPower)
            }
        }, delay)
    }

    /**
     * 蓝牙断开时的自动上锁兜底：断开瞬间若车辆处于解锁（或待补锁）状态且用户开启了「远离自动上锁」，
     * 先等 [CloudLockFallback.GRACE_MS]：期间重新连上（READY）则交给正常无感逻辑；仍未连上则用官方云端补上锁。
     * 注意：不能用 autoLockState 判断到点状态——重连的 launch() 会把它复位成 unknown，导致补锁被跳过。
     */
    private fun onLinkLost() {
        val c = cfg ?: return
        if (!CloudLockFallback.armedOnLinkLost(autoState, c.autoEnabled, c.autoLock, keepAlive)) return
        if (!CloudLockFallback.canOpenRound(cloudLockRound, cloudLockBlocked)) {
            if (cloudLockRound) addLog("自动：蓝牙再次断开，已有一轮补上锁在等待/执行，不重复开新轮")
            else addLog("自动：本次离开已尝试过云端补上锁，不再因反复断连重开（重新连上或解锁后恢复）")
            return
        }
        val token = ++linkLostLockToken
        cloudLockRound = true
        addLog("自动：蓝牙断开时车辆处于解锁状态 → ${CloudLockFallback.GRACE_MS / 1000} 秒后若仍未连上，由官方云端补上锁")
        scheduleCloudLock(token, CloudLockFallback.GRACE_MS, 0, 0)
    }

    private fun scheduleCloudLock(token: Int, delayMs: Long, probes: Int, attempts: Int) {
        main.postDelayed({
            if (token != linkLostLockToken || !keepAlive) return@postDelayed
            if (!CloudLockFallback.stillNeeded(state, autoLockState)) { cloudLockRound = false; return@postDelayed }
            // 扫描/连接/发现/握手期间不抢发云端锁车：刚回到车旁先等连上；连上（READY）会立即作废本轮
            if (CloudLockFallback.isLinking(state)) {
                if (CloudLockFallback.shouldWait(state, probes)) {
                    scheduleCloudLock(token, CloudLockFallback.PROBE_DELAY_MS, probes + 1, attempts)
                } else {
                    cloudLockRound = false
                    addLog("自动：蓝牙持续处于重连中（$state），本轮不补上锁；重新连上或下次断连后再判定")
                }
                return@postDelayed
            }
            addLog("自动：蓝牙断开后仍未连上（$state）→ 官方云端补上锁")
            cloudAction("lock", "补上锁") { ok, msg ->
                if (token != linkLostLockToken) return@cloudAction
                val human = CommandFailure.human(msg)
                if (ok) {
                    cloudLockRound = false
                    addLog("✅ 自动：蓝牙断开后已由官方云端补上锁")
                } else if (CommandFailure.noAutoRetry(msg)) {
                    cloudLockRound = false
                    cloudLockBlocked = true
                    addLog("✗ 自动：蓝牙断开补上锁被车端明确拒绝（$human）；本次离开不再自动补锁，重新连上或解锁后恢复")
                } else if (attempts + 1 < CloudLockFallback.MAX_ATTEMPTS) {
                    addLog("⚠ 自动：蓝牙断开补上锁未成功（$human）→ ${CloudLockFallback.RETRY_MS / 1000} 秒后再试一次")
                    if (token == linkLostLockToken) scheduleCloudLock(token, CloudLockFallback.RETRY_MS, 0, attempts + 1)
                } else {
                    cloudLockRound = false
                    cloudLockBlocked = true
                    addLog("✗ 自动：蓝牙断开补上锁已尝试 ${attempts + 1} 次仍失败（$human）；本次离开不再自动重试，请手动确认车辆已上锁，重新连上或解锁后恢复")
                }
            }
        }, delayMs)
    }

    // ======================= 无感（走近解锁 / 远离上锁） =======================

    private fun autoCheck() {
        val c = cfg ?: return
        if (!c.autoEnabled || state != "READY" || busy) return
        if (avg == 0.0) return
        val fa = if (fastAvg != 0.0) fastAvg else avg
        // 连上后是否见过一次稳定近场（重连保护：见过近场或等够保护时间后才允许自动上锁）
        if (fa >= c.nearRssi || avg >= c.nearRssi) nearSeenSinceReady = true
        // 自动解锁暂停后：明显离开近场（带滞回）才恢复，避免在阈值边缘反复触发
        if (unlockBlocked && AutoUnlockGuard.canRelease(fa, avg, c.nearRssi)) {
            unlockBlocked = false
            unlockFailCount = 0
            unlockFailRetryAt.set(0L)
            addLog("自动：已离开近场（快均值 ${"%.1f".format(fa)}），恢复走近自动解锁")
        }
        val canUnlock = AutoRecovery.canUnlock(c.autoUnlock, autoState) && !unlockBlocked
        val canLock = AutoRecovery.canLock(c.autoLock, autoState)
        val gate = AutoGate.next(nearStreak, farStreak, fa, avg, c.nearRssi, c.farRssi, canUnlock, canLock)
        nearStreak = gate.nearStreak; farStreak = gate.farStreak
        val action = gate.action ?: return
        val now = System.currentTimeMillis()
        if (action == "lock" && !ReconnectLockGuard.allowLock(now, readyAt, nearSeenSinceReady)) {
            // 刚连上 RSSI 常偏弱：不立刻判定远离，等稳定近场或保护时间过后再上锁（保留触发进度）
            farStreak = AutoGate.FAR_CONFIRM - 1
            if (!lockGraceLogged) {
                lockGraceLogged = true
                addLog("自动：重连保护中（连上不足 ${ReconnectLockGuard.GRACE_MS / 1000} 秒且尚未见到稳定近场）→ 暂不自动上锁")
            }
            return
        }
        val retryAt = if (action == "unlock") unlockFailRetryAt.get() else 0L
        if (retryAt > 0L) {
            // 上次自动解锁失败：只等 2.5 秒就允许重试（不受 12 秒冷却限制）
            if (now < retryAt) return
            unlockFailRetryAt.set(0L)
        } else if (now - lastAutoAt < c.autoCooldownSec * 1000L) return
        if (action == "unlock") {
            updateAuto(AutoRecovery.onAutoUnlockStart(autoState))
            lastAutoAt = now
            addLog("自动：RSSI 快均值 ${"%.1f".format(fa)} ≥ ${c.nearRssi} 连续 ${AutoGate.NEAR_CONFIRM} 个样本 → 判定走近，自动解锁")
            doCommand("自动解锁", 1, 1, 1, "unlock") { ok, msg ->
                if (!ok) {
                    updateAuto(AutoRecovery.onAutoUnlockFail(autoState))
                    nearStreak = 0
                    val nonRemote = CommandFailure.isNonRemote(msg)
                    val g = AutoUnlockGuard.onFail(unlockFailCount, nonRemote)
                    unlockFailCount = g.fails
                    if (g.blocked) {
                        unlockBlocked = true
                        unlockFailRetryAt.set(0L)
                        val why = if (nonRemote) CommandFailure.human(msg) else "连续失败 ${AutoUnlockGuard.MAX_FAILS} 次（${CommandFailure.human(msg)}）"
                        addLog("自动解锁已暂停：$why；等离开近场或重新连接后再试")
                    } else {
                        unlockFailRetryAt.set(System.currentTimeMillis() + AUTO_UNLOCK_RETRY_MS)
                        addLog("自动解锁未成功（${CommandFailure.human(msg)}），已复位走近状态，${AUTO_UNLOCK_RETRY_MS / 1000} 秒后若仍在车旁重试（$unlockFailCount/${AutoUnlockGuard.MAX_FAILS}）")
                    }
                } else {
                    unlockBlocked = false; unlockFailCount = 0; unlockFailRetryAt.set(0L)
                }
            }
        } else {
            lastAutoAt = now
            addLog("自动：RSSI 均值 ${"%.1f".format(avg)} ≤ ${c.farRssi} 连续 ${AutoGate.FAR_CONFIRM} 个样本 → 判定远离，自动上锁")
            doCommand("自动上锁", 2, 2, 2, "lock") { ok, _ ->
                if (ok) {
                    farStreak = 0
                } else {
                    farStreak = 0
                    val f = AutoRecovery.onAutoLockFail(autoState)
                    updateAuto(f.state)
                    val tail = when (f.stage) {
                        "retry" -> "保持解锁状态，稍后重试（连续第 ${f.fails} 次）"
                        "reset-armed" -> "已复位走近状态，远处会再试一次上锁，走近时会重新解锁"
                        else -> "已复位等待走近重新解锁（请确认车门 / 尾门 / 引擎盖已关好）"
                    }
                    addLog("自动上锁未成功：$tail")
                }
            }
        }
    }

    // ======================= 远距待机（省电） =======================

    /**
     * 已锁车且 RSSI 均值持续处于远区（≤ -82，持续 90 秒）→ 主动断开 GATT：
     * 释放 BLE 连接、100ms 采样与 CPU 唤醒锁，交给低功耗待机（autoConnect + 周期扫描）。
     * 走近车时自动重连后恢复原有 RSSI 分档与无感阈值，不改变解锁/上锁行为。
     */
    private fun farIdleCheck() {
        if (state != "READY") { farSince = 0L; return }
        if (autoLockState == "unlocked" || autoState.lockRetryArmed) { farSince = 0L; return }
        val a = avg
        val now = System.currentTimeMillis()
        if (a <= PowerPolicy.FAR_SLEEP_RSSI && a > -120.0) {
            if (farSince == 0L) farSince = now
            if (PowerPolicy.shouldSleepFar(a, true, now - farSince)) {
                farSince = 0L
                preferLowPower = true
                addLog("📴 远距待机：车已锁且 RSSI 均值 ${"%.1f".format(a)} 持续 ${PowerPolicy.FAR_SLEEP_HOLD_MS / 1000} 秒 ≤ ${PowerPolicy.FAR_SLEEP_RSSI.toInt()} → 断开蓝牙释放连接，转低功耗等待（走近自动重连）")
                try { client?.disconnect() } catch (_: Throwable) {}
            }
        } else if (a > PowerPolicy.FAR_SLEEP_RSSI + 4.0) {
            farSince = 0L
        }
    }

    // ======================= 服务状态 =======================

    fun setServiceRunning(running: Boolean) {
        serviceRunning = running
        notifyObservers()
    }

    fun zoneName(z: Int): String = when (z) {
        VckProto.ZONE_LOCK_OR_START_PE -> "1 · PE 解锁区"
        VckProto.ZONE_START_PS -> "2 · PS 启动区"
        VckProto.ZONE_PSPE -> "3 · PSPE 解锁+启动区"
        VckProto.ZONE_FAR -> "4 · 远区"
        else -> "—"
    }

    fun stateText(): String = when (state) {
        "IDLE" -> "未连接"
        "WAITING" -> "低功耗待机中"
        "SCANNING" -> "扫描中…"
        "CONNECTING" -> "连接中…"
        "DISCOVERING" -> "发现服务…"
        "HANDSHAKING" -> "认证握手…"
        "READY" -> "已连接 · 会话就绪"
        "AUTH_ONLY" -> "已连接 · 只认证"
        "DISCONNECTED" -> "已断开"
        "ERROR" -> "连接失败"
        "NO_MATERIAL" -> "缺少钥匙材料"
        else -> state
    }
}
