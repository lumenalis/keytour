package io.github.cherycontrol

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private typealias V3 = Car3DModel.V3
private typealias Face = Car3DModel.Face

/**
 * 首页 3D 车模舞台（Canvas 软件渲染低多边形 SUV，几何模型在 [Car3DModel]）：
 * - 左右拖动 360° 旋转、上下拖动俯仰（需先横向起手，避免与页面纵向滚动冲突），松手带惯性；
 * - 车门 / 尾门 / 车窗开合与车灯随车况快照联动；
 * - photoMode 时把上传照片或默认车图渲染为可 360° 旋转的立体卡片（不联动车门）。
 */
class Car3DView(
    context: Context,
    private val vin: String,
    snapshot: JSONObject,
    private val lightTheme: Boolean,
    private val photoMode: Boolean = false,
    photo: Bitmap? = null,
    private val interactive: Boolean = true
) : View(context) {
    private class Cam(val pos: V3, val f: V3, val r: V3, val u: V3, val focal: Float, val cx: Float, val cy: Float)

    private val density = resources.displayMetrics.density
    private val prefs = context.getSharedPreferences("car_3d_stage", Context.MODE_PRIVATE)
    private val prefsKey = (if (photoMode) "photo:" else "model:") + vin
    private val photoBitmap: Bitmap? = photo
    private var faces: List<Face> = emptyList()
    private var px: Array<FloatArray> = emptyArray()
    private var py: Array<FloatArray> = emptyArray()
    private var depth = FloatArray(0)
    private var headGlowPts: List<V3> = emptyList()
    private var tailGlowPts: List<V3> = emptyList()
    private var lampsOn = false

    private var yaw: Float = prefs.getFloat(prefsKey + ":yaw", if (photoMode) 0f else 0.62f)
    private var elev: Float = prefs.getFloat(prefsKey + ":elev", 0.30f).coerceIn(0.04f, 0.95f)
    private var spin = 0f
    private var lastFrame = 0L
    private var dragging = false
    private var decided = false
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var velocity: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val path = Path()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.7f * density }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9.5f * density }
    private val hintBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val spinRunnable = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            val now = SystemClock.uptimeMillis()
            val dt = if (lastFrame == 0L) 0.016f else ((now - lastFrame) / 1000f).coerceIn(0.004f, 0.05f)
            lastFrame = now
            yaw += spin * dt
            spin *= exp(-4.0f * dt)
            invalidate()
            if (abs(spin) > 0.02f) postOnAnimation(this) else { spin = 0f; saveAngle() }
        }
    }

    init {
        isFocusable = true
        contentDescription = if (photoMode) "车辆照片，可左右拖动 360° 旋转查看"
        else "3D 车模，可左右拖动 360° 旋转查看，车门、尾门、车窗与车灯随车况联动"
        if (!photoMode) {
            val state = stateFromSnapshot(snapshot)
            val scene = Car3DModel.build(lightTheme, state)
            faces = scene.faces
            headGlowPts = scene.headGlowPts
            tailGlowPts = scene.tailGlowPts
            lampsOn = scene.lampsOn
            px = Array(faces.size) { FloatArray(faces[it].pts.size) }
            py = Array(faces.size) { FloatArray(faces[it].pts.size) }
            depth = FloatArray(faces.size)
        }
    }

    private fun stateFromSnapshot(snapshot: JSONObject): Car3DModel.State {
        val readings = runCatching { VehicleClosures.readings(snapshot, true) }.getOrDefault(emptyList())
        fun isOpen(id: String) = readings.firstOrNull { it.id == id }?.state == "open"
        val doors = mapOf(
            "frontLeft" to isOpen("frontLeftDoor"), "frontRight" to isOpen("frontRightDoor"),
            "backLeft" to isOpen("backLeftDoor"), "backRight" to isOpen("backRightDoor")
        )
        val windows = mapOf(
            "frontLeft" to isOpen("frontLeftWindow"), "frontRight" to isOpen("frontRightWindow"),
            "backLeft" to isOpen("backLeftWindow"), "backRight" to isOpen("backRightWindow")
        )
        val engineOn = snapshot.optString("engineState") == "1"
        val lightValues = listOf(
            "lightState", "headLight", "headLamp", "lowBeam", "highBeam", "positionLamp",
            "lightStatus", "lights", "headlights", "exteriorLight", "lightSwitch"
        ).mapNotNull { key -> snapshot.opt(key)?.takeIf { it != JSONObject.NULL }?.toString()?.trim()?.lowercase() }
        val lightsOn = lightValues.any { it in setOf("1", "on", "true", "open", "opened", "low", "high") }
        return Car3DModel.State(doors = doors, windows = windows, trunkOpen = isOpen("trunk"), lampsOn = lightsOn || engineOn)
    }

    // ======================= 绘制 =======================

    private fun makeCam(w: Float, h: Float, yaw: Float, elev: Float, targetY: Float, focal: Float): Cam {
        val ce = cos(elev); val se = sin(elev)
        val dist = 6.4f
        val pos = V3(dist * ce * sin(yaw), targetY + dist * se, dist * ce * cos(yaw))
        val target = V3(0f, targetY, 0f)
        val f = normalize(V3(target.x - pos.x, target.y - pos.y, target.z - pos.z))
        val r = normalize(cross(f, V3(0f, 1f, 0f)))
        val u = cross(r, f)
        return Cam(pos, f, r, u, focal, w * 0.5f, h * 0.55f)
    }

    private fun normalize(v: V3): V3 {
        val len = sqrt(v.x * v.x + v.y * v.y + v.z * v.z).coerceAtLeast(1e-6f)
        return V3(v.x / len, v.y / len, v.z / len)
    }

    private fun cross(a: V3, b: V3) = V3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    )

    private fun dot(a: V3, b: V3) = a.x * b.x + a.y * b.y + a.z * b.z

    private fun shaded(color: Int, factor: Float): Int {
        val a = Color.alpha(color)
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.argb(a, r, g, b)
    }

    private fun projectPoint(cam: Cam, p: V3): FloatArray? {
        val dx = p.x - cam.pos.x; val dy = p.y - cam.pos.y; val dz = p.z - cam.pos.z
        val zc = dx * cam.f.x + dy * cam.f.y + dz * cam.f.z
        if (zc <= 0.06f) return null
        val persp = cam.focal / zc
        val xc = dx * cam.r.x + dy * cam.r.y + dz * cam.r.z
        val yc = dx * cam.u.x + dy * cam.u.y + dz * cam.u.z
        return floatArrayOf(cam.cx + xc * persp, cam.cy - yc * persp, zc)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (photoMode) drawPhoto(canvas, w, h) else drawModel(canvas, w, h)
        if (interactive) drawHint(canvas, w, h)
    }

    private fun drawShadow(canvas: Canvas, w: Float, h: Float) {
        val radius = max(w, h) * 0.46f
        val alpha = if (lightTheme) 0x45 else 0x78
        glowPaint.shader = RadialGradient(
            w * 0.5f, h * 0.85f, radius,
            intArrayOf(Color.argb(alpha, 0, 0, 0), Color.argb(alpha / 2, 0, 0, 0), 0x00000000),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawOval(RectF(w * 0.12f, h * 0.74f, w * 0.88f, h * 0.95f), glowPaint)
        glowPaint.shader = null
    }

    private fun drawModel(canvas: Canvas, w: Float, h: Float) {
        drawShadow(canvas, w, h)
        val focal = min(w * 1.02f, h * 2.05f)
        val cam = makeCam(w, h, yaw, elev, 0.82f, focal)
        val n = faces.size
        if (n == 0 || px.size != n) return
        val lightDir = normalize(V3(-0.45f, 0.82f, 0.50f))
        for (i in 0 until n) {
            val face = faces[i]
            val xs = px[i]; val ys = py[i]
            var sumZ = 0f
            for (j in face.pts.indices) {
                val p = face.pts[j]
                val dx = p.x - cam.pos.x; val dy = p.y - cam.pos.y; val dz = p.z - cam.pos.z
                val zc = dx * cam.f.x + dy * cam.f.y + dz * cam.f.z
                val persp = cam.focal / max(zc, 0.05f)
                val xc = dx * cam.r.x + dy * cam.r.y + dz * cam.r.z
                val yc = dx * cam.u.x + dy * cam.u.y + dz * cam.u.z
                xs[j] = cam.cx + xc * persp
                ys[j] = cam.cy - yc * persp
                sumZ += zc
            }
            depth[i] = sumZ / face.pts.size
        }
        val order = (0 until n).sortedByDescending { depth[it] }
        for (i in order) {
            val face = faces[i]
            val pts = face.pts
            val count = pts.size
            if (count < 3) continue
            val xs = px[i]; val ys = py[i]
            var color = face.color
            if (!face.emissive) {
                val p0 = pts[0]; val p1 = pts[1]; val p2 = pts[2]
                var normal = normalize(cross(
                    V3(p1.x - p0.x, p1.y - p0.y, p1.z - p0.z),
                    V3(p2.x - p0.x, p2.y - p0.y, p2.z - p0.z)
                ))
                var cx = 0f; var cy = 0f; var cz = 0f
                for (p in pts) { cx += p.x; cy += p.y; cz += p.z }
                cx /= count; cy /= count; cz /= count
                val toCam = V3(cam.pos.x - cx, cam.pos.y - cy, cam.pos.z - cz)
                if (dot(normal, toCam) < 0f) normal = V3(-normal.x, -normal.y, -normal.z)
                val diff = max(0f, dot(normal, lightDir))
                val alpha = Color.alpha(color)
                val factor = if (alpha < 255) (0.85f + 0.35f * diff).coerceIn(0.62f, 1.25f)
                else (0.58f + 0.52f * diff).coerceIn(0.32f, 1.22f)
                color = shaded(color, factor)
            }
            path.reset()
            path.moveTo(xs[0], ys[0])
            for (j in 1 until count) path.lineTo(xs[j], ys[j])
            path.close()
            fillPaint.color = color
            canvas.drawPath(path, fillPaint)
            edgePaint.color = color
            canvas.drawPath(path, edgePaint)
        }
        // 车灯辉光（仅可见面绘制）
        if (lampsOn) {
            if (cos(yaw) > 0.12f) headGlowPts.forEach { drawGlow(canvas, cam, it, 0xFFFFF0C8.toInt()) }
            if (cos(yaw) < -0.12f) tailGlowPts.forEach { drawGlow(canvas, cam, it, 0xFFFF3B30.toInt()) }
        }
    }

    private fun drawGlow(canvas: Canvas, cam: Cam, p: V3, color: Int) {
        val pr = projectPoint(cam, p) ?: return
        val radius = 24f * density
        val r = Color.red(color); val g = Color.green(color); val b = Color.blue(color)
        glowPaint.shader = RadialGradient(
            pr[0], pr[1], radius,
            intArrayOf(Color.argb(170, r, g, b), Color.argb(72, r, g, b), Color.argb(0, r, g, b)),
            floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(pr[0], pr[1], radius, glowPaint)
        glowPaint.shader = null
        glowPaint.color = Color.argb(235, 255, 255, 255)
        canvas.drawCircle(pr[0], pr[1], 2.2f * density, glowPaint)
    }

    private fun drawPhoto(canvas: Canvas, w: Float, h: Float) {
        val bmp = photoBitmap ?: return
        drawShadow(canvas, w, h)
        val focal = min(w * 1.02f, h * 2.05f)
        val cam = makeCam(w, h, yaw, 0.12f, 1.0f, focal)
        val cols = 18; val rows = 2
        val targetH = 1.95f
        val aspect = bmp.width.toFloat() / maxOf(1, bmp.height).toFloat()
        var planeW = targetH * aspect
        var planeH = targetH
        if (planeW > 3.9f) { planeW = 3.9f; planeH = planeW / aspect }
        val verts = FloatArray((cols + 1) * (rows + 1) * 2)
        var idx = 0
        for (r in 0..rows) {
            val v = r.toFloat() / rows
            for (c in 0..cols) {
                val u = c.toFloat() / cols
                val p = V3((u - 0.5f) * planeW, 1.0f + (0.5f - v) * planeH, 0f)
                val dx = p.x - cam.pos.x; val dy = p.y - cam.pos.y; val dz = p.z - cam.pos.z
                val zc = dx * cam.f.x + dy * cam.f.y + dz * cam.f.z
                val persp = cam.focal / max(zc, 0.05f)
                val xc = dx * cam.r.x + dy * cam.r.y + dz * cam.r.z
                val yc = dx * cam.u.x + dy * cam.u.y + dz * cam.u.z
                verts[idx++] = cam.cx + xc * persp
                verts[idx++] = cam.cy - yc * persp
            }
        }
        val meshPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmapMesh(bmp, cols, rows, verts, 0, null, 0, meshPaint)
        // 背面/侧转时压暗，增强立体感
        val facing = cos(yaw)
        val shadeAlpha = ((1f - abs(facing).coerceIn(0f, 1f)) * 110f + if (facing < 0f) 55f else 0f).toInt().coerceIn(0, 170)
        if (shadeAlpha > 6) {
            val c0 = 0; val c1 = cols * 2
            val c2 = (rows * (cols + 1) + cols) * 2
            val c3 = (rows * (cols + 1)) * 2
            path.reset()
            path.moveTo(verts[c0], verts[c0 + 1])
            path.lineTo(verts[c1], verts[c1 + 1])
            path.lineTo(verts[c2], verts[c2 + 1])
            path.lineTo(verts[c3], verts[c3 + 1])
            path.close()
            fillPaint.color = Color.argb(shadeAlpha, 0, 0, 0)
            canvas.drawPath(path, fillPaint)
        }
    }

    private fun drawHint(canvas: Canvas, w: Float, h: Float) {
        val text = if (photoMode) "左右拖动 360° 旋转照片" else "左右拖动 360° 旋转看车"
        val tw = textPaint.measureText(text)
        val padX = 8f * density; val padY = 4f * density
        val left = w - tw - padX * 2 - 8f * density
        val top = h - textPaint.textSize - padY * 2 - 4f * density
        val bg = if (lightTheme) 0xCCF4F7FA.toInt() else 0xB3121A24.toInt()
        val fg = if (lightTheme) 0xCC3A4756.toInt() else 0xCCB7C8D8.toInt()
        hintBgPaint.color = bg
        canvas.drawRoundRect(RectF(left, top, left + tw + padX * 2, top + textPaint.textSize + padY * 2), 99f, 99f, hintBgPaint)
        textPaint.color = fg
        canvas.drawText(text, left + padX, top + padY + textPaint.textSize * 0.86f, textPaint)
    }

    // ======================= 手势 =======================

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stopSpin()
                downX = event.x; downY = event.y; lastX = event.x; lastY = event.y
                dragging = false; decided = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(event) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event)
                if (!decided) {
                    val tx = event.x - downX; val ty = event.y - downY
                    if (abs(tx) > touchSlop || abs(ty) > touchSlop) {
                        decided = true
                        if (abs(tx) > abs(ty) * 0.85f) {
                            dragging = true
                            parent?.requestDisallowInterceptTouchEvent(true)
                            lastX = event.x; lastY = event.y
                        } else {
                            dragging = false
                            parent?.requestDisallowInterceptTouchEvent(false)
                            return false
                        }
                    } else return true
                }
                if (dragging) {
                    val dx = event.x - lastX; val dy = event.y - lastY
                    yaw -= dx * 0.011f
                    if (!photoMode) elev = (elev + dy * 0.004f).coerceIn(0.04f, 0.95f)
                    lastX = event.x; lastY = event.y
                    invalidate()
                    return true
                }
                return false
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    val v = velocity
                    if (v != null) {
                        v.computeCurrentVelocity(1000)
                        val vx = v.xVelocity
                        if (abs(vx) > 350f) {
                            spin = (-vx * 0.00032f).coerceIn(-9f, 9f)
                            lastFrame = 0L
                            postOnAnimation(spinRunnable)
                        }
                    }
                    saveAngle()
                } else performClick()
                endTouch()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) saveAngle()
                endTouch()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun endTouch() {
        dragging = false
        parent?.requestDisallowInterceptTouchEvent(false)
        velocity?.recycle()
        velocity = null
    }

    private fun stopSpin() {
        removeCallbacks(spinRunnable)
        spin = 0f
    }

    private fun saveAngle() {
        prefs.edit().putFloat(prefsKey + ":yaw", yaw).putFloat(prefsKey + ":elev", elev).apply()
    }

    override fun onDetachedFromWindow() {
        stopSpin()
        velocity?.recycle(); velocity = null
        super.onDetachedFromWindow()
    }
}
