package io.github.cherycontrol.jetourble

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.os.Build
import kotlin.math.sqrt

/**
 * 运动传感器监听（省电加速 / 静止降频的信号源，无位置、无轨迹、不存步数、不上传任何内容）。
 *
 * 优先级：
 * 1. `TYPE_STEP_DETECTOR`（硬件计步，每次迈步回调一次，极低功耗）+ `TYPE_SIGNIFICANT_MOTION`
 *    （静止→运动时触发一次，报告后重新武装，兜底「手机揣兜里第一次迈步」）；
 * 2. 无 `ACTIVITY_RECOGNITION` 权限或设备无计步器 → 低频加速度计回退（200ms，线性加速度阈值 + 去抖）；
 * 3. 都没有 → [Mode.NONE]，调用方维持默认窗口扫描间隔。
 *
 * 只对外暴露「最近一次运动时间」由 [JetourBleClient] 计算分档；[stop] 时注销全部监听。
 */
class MotionMonitor(context: Context, private val onMotion: () -> Unit) : SensorEventListener {
    enum class Mode { STEP_AND_MOTION, STEP_ONLY, SIGNIFICANT_ONLY, ACCEL_FALLBACK, NONE }

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    @Volatile private var running = false
    @Volatile private var usingAccel = false
    @Volatile private var sigMotion: Sensor? = null
    @Volatile private var mode: Mode = Mode.NONE
        private set
    private val triggerLock = Any()
    @Volatile private var lastTriggerAt = 0L
    @Volatile private var lastAccelAt = 0L

    // 加速度计回退：低通估计重力分量，线性加速度超过阈值视为在动
    private var accelInit = false
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f

    private val triggerListener = object : TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent?) {
            if (!running) return
            reportMotion()
            // 显著运动是一次性触发器，报告后需重新武装
            sensorManager?.let { armSignificant(it) }
        }
    }

    fun start() {
        if (running) return
        val mgr = sensorManager ?: run { mode = Mode.NONE; return }
        running = true
        lastTriggerAt = System.currentTimeMillis()
        val canActivity = hasActivityPermission()
        var stepOk = false
        var sigOk = false
        if (canActivity) {
            val step = try { mgr.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) } catch (_: Throwable) { null }
            if (step != null) {
                stepOk = try { mgr.registerListener(this, step, SensorManager.SENSOR_DELAY_NORMAL) } catch (_: Throwable) { false }
            }
            val sig = try { mgr.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION) } catch (_: Throwable) { null }
            if (sig != null) {
                sigMotion = sig
                sigOk = armSignificant(mgr)
            }
        }
        mode = when {
            stepOk && sigOk -> Mode.STEP_AND_MOTION
            stepOk -> Mode.STEP_ONLY
            sigOk -> Mode.SIGNIFICANT_ONLY
            else -> startAccelFallback(mgr)
        }
        if (mode == Mode.NONE) running = false
    }

    fun stop() {
        running = false
        usingAccel = false
        try { sensorManager?.unregisterListener(this) } catch (_: Throwable) {}
        val sig = sigMotion
        sigMotion = null
        if (sig != null) {
            try { sensorManager?.cancelTriggerSensor(triggerListener, sig) } catch (_: Throwable) {}
        }
    }

    /** 供日志/诊断展示的当前传感模式说明（不含任何用户数据）。 */
    fun describe(): String = when (mode) {
        Mode.STEP_AND_MOTION -> "🚶 运动传感器：计步 + 显著运动（走动时加速扫描，静止 45s 后降频）"
        Mode.STEP_ONLY -> "🚶 运动传感器：计步（走动时加速扫描，静止 45s 后降频）"
        Mode.SIGNIFICANT_ONLY -> "🚶 运动传感器：显著运动（启动移动时加速扫描，静止 45s 后降频）"
        Mode.ACCEL_FALLBACK -> "🚶 运动传感器：未授权「身体活动」或无计步器 → 低频加速度计（5Hz）回退检测"
        Mode.NONE -> "运动传感器不可用 → 维持默认窗口扫描间隔"
    }

    private fun hasActivityPermission(): Boolean =
        Build.VERSION.SDK_INT < 29 ||
            appContext.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    private fun armSignificant(mgr: SensorManager): Boolean {
        val s = sigMotion ?: return false
        if (!running) return false
        return try { mgr.requestTriggerSensor(triggerListener, s) } catch (_: Throwable) { false }
    }

    private fun startAccelFallback(mgr: SensorManager): Mode {
        val accel = try { mgr.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) } catch (_: Throwable) { null }
            ?: return Mode.NONE
        return try {
            if (mgr.registerListener(this, accel, ACCEL_PERIOD_US)) {
                usingAccel = true
                accelInit = false
                Mode.ACCEL_FALLBACK
            } else Mode.NONE
        } catch (_: Throwable) { Mode.NONE }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!running) return
        when (event.sensor.type) {
            Sensor.TYPE_STEP_DETECTOR -> reportMotion()
            Sensor.TYPE_ACCELEROMETER -> {
                if (!usingAccel) return
                val v = event.values
                if (v == null || v.size < 3) return
                val x = v[0]; val y = v[1]; val z = v[2]
                if (!accelInit) {
                    gx = x; gy = y; gz = z; accelInit = true
                    return
                }
                gx = ACCEL_GRAVITY_ALPHA * gx + (1 - ACCEL_GRAVITY_ALPHA) * x
                gy = ACCEL_GRAVITY_ALPHA * gy + (1 - ACCEL_GRAVITY_ALPHA) * y
                gz = ACCEL_GRAVITY_ALPHA * gz + (1 - ACCEL_GRAVITY_ALPHA) * z
                val dx = x - gx; val dy = y - gy; val dz = z - gz
                val linear = sqrt(dx * dx + dy * dy + dz * dz)
                if (linear >= ACCEL_THRESHOLD) {
                    val now = System.currentTimeMillis()
                    if (now - lastAccelAt >= ACCEL_DEBOUNCE_MS) {
                        lastAccelAt = now
                        reportMotion()
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun reportMotion() {
        val now = System.currentTimeMillis()
        synchronized(triggerLock) {
            if (now - lastTriggerAt < MOTION_DEBOUNCE_MS) return
            lastTriggerAt = now
        }
        try { onMotion() } catch (_: Throwable) {}
    }

    private companion object {
        const val ACCEL_PERIOD_US = 200_000     // 5 Hz：回退检测足够，耗电远低于连续采样
        const val ACCEL_THRESHOLD = 1.6f        // 线性加速度阈值（m/s²），步行走动会明显超过
        const val ACCEL_GRAVITY_ALPHA = 0.8f
        const val ACCEL_DEBOUNCE_MS = 1_500L
        const val MOTION_DEBOUNCE_MS = 300L
    }
}
