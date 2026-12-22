package io.github.cherycontrol.jetourble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.graphics.drawable.Icon

/**
 * 蓝牙数字钥匙前台服务：保活进程 + 常驻通知（显示连接状态/RSSI/分区，可直接解锁/上锁）。
 * 无感（走近解锁/远离上锁）与自动重连均在 KeyManager 内完成，服务被停止时一并断开。
 *
 * 省电：CPU 唤醒锁只在真正建立 BLE 会话（READY）期间持有，断开/低功耗待机立即释放；
 * 待机阶段由系统 autoConnect（蓝牙控制器级）负责等车机广播，不靠 App 持续扫描或持锁。
 */
class JetourKeyService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var lockLong = false
    private val main = Handler(Looper.getMainLooper())

    private val observer = object : KeyManager.Observer {
        override fun onKeyChanged() { updateNotification(); syncWakeLock() }
    }

    private val renewWake = Runnable {
        if (KeyManager.state == "READY") acquireWakeLock() else releaseWakeLock()
    }

    override fun onCreate() {
        super.onCreate()
        KeyManager.init(applicationContext)
        createChannel()
        try {
            startForeground(NOTIF_ID, buildNotification())
        } catch (e: Throwable) {
            KeyManager.addLog("前台服务启动失败：${e.message}（请确认已授予蓝牙/通知权限）")
            stopSelf()
            return
        }
        KeyManager.setServiceRunning(true)
        KeyManager.addObserver(observer)
        syncWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        KeyManager.init(applicationContext)
        when (intent?.action) {
            ACTION_UNLOCK -> KeyManager.commandUnlock()
            ACTION_LOCK -> KeyManager.commandLock()
            ACTION_STOP -> {
                KeyManager.disconnect()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val s = KeyManager.state
                if (KeyManager.config().autoConnect && (s == "IDLE" || s == "DISCONNECTED" || s == "ERROR" || s == "NO_MATERIAL")) {
                    KeyManager.startLink()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        KeyManager.removeObserver(observer)
        releaseWakeLock()
        KeyManager.setServiceRunning(false)
        KeyManager.disconnect()
        super.onDestroy()
    }

    // ======================= CPU 唤醒锁（仅会话期间持有） =======================

    private fun syncWakeLock() {
        when (KeyManager.state) {
            "READY" -> acquireWakeLock()
            // 建链/重连窗口：短暂持锁，防止息屏后 postDelayed 重连定时器被系统休眠拖延数秒到几十秒
            "DISCONNECTED", "ERROR", "SCANNING", "CONNECTING", "DISCOVERING", "HANDSHAKING" -> holdLinkWake()
            else -> releaseWakeLock()
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) {
            if (lockLong) return
            releaseWakeLock()
        }
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jetour-ble:key").apply {
                setReferenceCounted(false)
                acquire(WAKE_TIMEOUT_MS)
            }
            lockLong = true
            main.removeCallbacks(renewWake)
            main.postDelayed(renewWake, WAKE_RENEW_MS)
            KeyManager.addLog("🔋 会话已就绪：持有 CPU 唤醒锁（断开/待机即释放）")
        } catch (_: Throwable) {}
    }

    /** 建链/重连窗口短暂持锁（[LINK_WAKE_MS] 自动过期）；重连定时器到点时 CPU 不会睡着。 */
    private fun holdLinkWake() {
        if (wakeLock?.isHeld == true) {
            if (!lockLong) return
            releaseWakeLock()
        }
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jetour-ble:key-link").apply {
                setReferenceCounted(false)
                acquire(LINK_WAKE_MS)
            }
            lockLong = false
            main.removeCallbacks(renewWake)
            KeyManager.addLog("🔋 重连/建链窗口：短暂持有 CPU 唤醒锁（${LINK_WAKE_MS / 1000}s，自动释放）")
        } catch (_: Throwable) {}
    }

    private fun releaseWakeLock() {
        main.removeCallbacks(renewWake)
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Throwable) {}
        wakeLock = null
        lockLong = false
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(CHANNEL_ID, "蓝牙数字钥匙", NotificationManager.IMPORTANCE_LOW).apply {
            description = "蓝牙数字钥匙连接状态与快捷车控"
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, packageManager.getLaunchIntentForPackage(packageName) ?: Intent(),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val unlock = PendingIntent.getService(
            this, 1, Intent(this, JetourKeyService::class.java).setAction(ACTION_UNLOCK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val lock = PendingIntent.getService(
            this, 2, Intent(this, JetourKeyService::class.java).setAction(ACTION_LOCK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 3, Intent(this, JetourKeyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = when (KeyManager.state) {
            "READY" -> "已就绪 · RSSI ${KeyManager.rssi}（均值 ${"%.1f".format(KeyManager.avg)}）· ${KeyManager.zoneName(KeyManager.zone)}"
            "AUTH_ONLY" -> "只认证完成"
            else -> KeyManager.stateText() + (if (KeyManager.detail.isNotEmpty()) " · ${KeyManager.detail}" else "")
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("蓝牙数字钥匙")
            .setContentText(text)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.stat_sys_data_bluetooth), "解锁", unlock).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.stat_sys_data_bluetooth), "上锁", lock).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.stat_sys_data_bluetooth), "停止", stop).build())
            .build()
    }

    private fun updateNotification() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification())
        } catch (_: Throwable) {}
    }

    companion object {
        const val CHANNEL_ID = "jetour_key"
        const val NOTIF_ID = 0x4b45
        const val ACTION_START = "io.github.cherycontrol.jetourble.START"
        const val ACTION_UNLOCK = "io.github.cherycontrol.jetourble.UNLOCK"
        const val ACTION_LOCK = "io.github.cherycontrol.jetourble.LOCK"
        const val ACTION_STOP = "io.github.cherycontrol.jetourble.STOP"
        private const val WAKE_TIMEOUT_MS = 12 * 60 * 60 * 1000L
        private const val WAKE_RENEW_MS = 10 * 60 * 60 * 1000L
        private const val LINK_WAKE_MS = 10_000L

        fun start(context: Context) {
            val i = Intent(context, JetourKeyService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, JetourKeyService::class.java).setAction(ACTION_STOP))
        }
    }
}
