package io.github.cherycontrol

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** 离线校验 3D 车模几何与画家算法，输出 SVG 供人工/截图核对（不依赖 Android）。 */
class Car3DModelRenderTest {
    private data class Cam(val pos: Car3DModel.V3, val f: Car3DModel.V3, val r: Car3DModel.V3, val u: Car3DModel.V3, val focal: Float, val cx: Float, val cy: Float)

    private fun norm(v: Car3DModel.V3): Car3DModel.V3 {
        val l = sqrt(v.x * v.x + v.y * v.y + v.z * v.z).coerceAtLeast(1e-6f)
        return Car3DModel.V3(v.x / l, v.y / l, v.z / l)
    }
    private fun cross(a: Car3DModel.V3, b: Car3DModel.V3) = Car3DModel.V3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)
    private fun dot(a: Car3DModel.V3, b: Car3DModel.V3) = a.x * b.x + a.y * b.y + a.z * b.z

    private fun cam(w: Float, h: Float, yaw: Float, elev: Float): Cam {
        val ce = cos(elev); val se = sin(elev); val dist = 6.4f; val ty = 0.82f
        val pos = Car3DModel.V3(dist * ce * sin(yaw), ty + dist * se, dist * ce * cos(yaw))
        val f = norm(Car3DModel.V3(-pos.x, ty - pos.y, -pos.z))
        val r = norm(cross(f, Car3DModel.V3(0f, 1f, 0f)))
        val u = cross(r, f)
        return Cam(pos, f, r, u, min(w * 1.02f, h * 2.05f), w * 0.5f, h * 0.55f)
    }

    private fun renderPanel(scene: Car3DModel.Scene, w: Float, h: Float, yaw: Float, elev: Float, ox: Float, oy: Float, sb: StringBuilder, light: Boolean) {
        val cam = cam(w, h, yaw, elev)
        sb.append("<g transform='translate(${ox},${oy})'>")
        sb.append("<rect width='$w' height='$h' rx='18' fill='");
        sb.append(if (light) "#eef2f6" else "#0c131c"); sb.append("'/>")
        val shadowAlpha = if (light) 0.16 else 0.42
        sb.append("<ellipse cx='${w * 0.5}' cy='${h * 0.86}' rx='${w * 0.33}' ry='${h * 0.10}' fill='rgba(0,0,0,$shadowAlpha)'/>")
        val lightDir = norm(Car3DModel.V3(-0.45f, 0.82f, 0.50f))
        data class Proj(val face: Car3DModel.Face, val pts: List<Pair<Float, Float>>, val depth: Float)
        val projected = ArrayList<Proj>(scene.faces.size)
        for (face in scene.faces) {
            val pts = ArrayList<Pair<Float, Float>>(face.pts.size)
            var sum = 0f
            for (p in face.pts) {
                val dx = p.x - cam.pos.x; val dy = p.y - cam.pos.y; val dz = p.z - cam.pos.z
                val zc = dx * cam.f.x + dy * cam.f.y + dz * cam.f.z
                val persp = cam.focal / max(zc, 0.05f)
                val xc = dx * cam.r.x + dy * cam.r.y + dz * cam.r.z
                val yc = dx * cam.u.x + dy * cam.u.y + dz * cam.u.z
                pts.add((cam.cx + xc * persp) to (cam.cy - yc * persp))
                sum += zc
            }
            projected.add(Proj(face, pts, sum / face.pts.size))
        }
        for (pr in projected.sortedByDescending { it.depth }) {
            val face = pr.face
            var color = face.color
            if (!face.emissive) {
                val p0 = face.pts[0]; val p1 = face.pts[1]; val p2 = face.pts[2]
                var n = norm(cross(
                    Car3DModel.V3(p1.x - p0.x, p1.y - p0.y, p1.z - p0.z),
                    Car3DModel.V3(p2.x - p0.x, p2.y - p0.y, p2.z - p0.z)
                ))
                var cx = 0f; var cy = 0f; var cz = 0f
                for (p in face.pts) { cx += p.x; cy += p.y; cz += p.z }
                cx /= face.pts.size; cy /= face.pts.size; cz /= face.pts.size
                if (dot(n, Car3DModel.V3(cam.pos.x - cx, cam.pos.y - cy, cam.pos.z - cz)) < 0f) n = Car3DModel.V3(-n.x, -n.y, -n.z)
                val diff = max(0f, dot(n, lightDir))
                val alpha = (color ushr 24) and 255
                val fac = if (alpha < 255) (0.85f + 0.35f * diff).coerceIn(0.62f, 1.25f)
                else (0.58f + 0.52f * diff).coerceIn(0.32f, 1.22f)
                val r = (((color shr 16) and 255) * fac).roundToInt().coerceIn(0, 255)
                val g = (((color shr 8) and 255) * fac).roundToInt().coerceIn(0, 255)
                val b = ((color and 255) * fac).roundToInt().coerceIn(0, 255)
                color = (alpha shl 24) or (r shl 16) or (g shl 8) or b
            }
            val a = ((color ushr 24) and 255) / 255f
            val r = (color shr 16) and 255; val g = (color shr 8) and 255; val b = color and 255
            val sbPts = StringBuilder()
            for ((x, y) in pr.pts) sbPts.append("${"%.2f".format(java.util.Locale.US, x)},${"%.2f".format(java.util.Locale.US, y)} ")
            sb.append("<polygon points='${sbPts.toString().trim()}' fill='rgb($r,$g,$b)' fill-opacity='${"%.3f".format(java.util.Locale.US, a)}' stroke='rgb($r,$g,$b)' stroke-opacity='${"%.3f".format(java.util.Locale.US, a)}' stroke-width='0.8'/>")
        }
        if (scene.lampsOn) {
            fun glow(pts: List<Car3DModel.V3>, color: String) {
                for (p in pts) {
                    val dx = p.x - cam.pos.x; val dy = p.y - cam.pos.y; val dz = p.z - cam.pos.z
                    val zc = dx * cam.f.x + dy * cam.f.y + dz * cam.f.z
                    if (zc <= 0.06f) continue
                    val persp = cam.focal / zc
                    val xc = dx * cam.r.x + dy * cam.r.y + dz * cam.r.z
                    val yc = dx * cam.u.x + dy * cam.u.y + dz * cam.u.z
                    val x = cam.cx + xc * persp; val y = cam.cy - yc * persp
                    sb.append("<circle cx='$x' cy='$y' r='26' fill='$color' fill-opacity='0.28'/>")
                    sb.append("<circle cx='$x' cy='$y' r='3' fill='#ffffff' fill-opacity='0.9'/>")
                }
            }
            if (cos(yaw) > 0.12f) glow(scene.headGlowPts, "#fff1c9")
            if (cos(yaw) < -0.12f) glow(scene.tailGlowPts, "#ff3b30")
        }
        sb.append("</g>")
    }

    @Test
    fun renderPreviewSvg() {
        val closed = Car3DModel.build(false, Car3DModel.State(lampsOn = false))
        val open = Car3DModel.build(false, Car3DModel.State(
            doors = mapOf("frontLeft" to true, "frontRight" to true, "backLeft" to true, "backRight" to true),
            windows = mapOf("frontLeft" to true, "frontRight" to true),
            trunkOpen = true, lampsOn = true
        ))
        assertTrue(closed.faces.size > 150)
        assertTrue(open.faces.size == closed.faces.size)

        val W = 520f; val H = 340f; val gap = 16f
        val cols = 2; val rows = 3
        val totalW = cols * W + (cols + 1) * gap
        val totalH = rows * H + (rows + 1) * gap
        val sb = StringBuilder()
        sb.append("<svg xmlns='http://www.w3.org/2000/svg' width='${totalW.toInt()}' height='${totalH.toInt()}' viewBox='0 0 $totalW $totalH'>")
        sb.append("<rect width='$totalW' height='$totalH' fill='#05090f'/>")
        renderPanel(closed, W, H, 0.62f, 0.30f, gap, gap, sb, false)
        renderPanel(closed, W, H, 2.45f, 0.32f, gap * 2 + W, gap, sb, false)
        renderPanel(closed, W, H, 0f, 0.18f, gap, gap * 2 + H, sb, false)
        renderPanel(closed, W, H, 3.14f, 0.22f, gap * 2 + W, gap * 2 + H, sb, false)
        renderPanel(open, W, H, 0.95f, 0.30f, gap, gap * 3 + H * 2, sb, true)
        renderPanel(open, W, H, 3.55f, 0.34f, gap * 2 + W, gap * 3 + H * 2, sb, true)
        sb.append("</svg>")
        val out = File("build/car3d-preview.svg")
        out.parentFile?.mkdirs()
        out.writeText(sb.toString())
        println("car3d preview -> ${out.absolutePath}")
    }
}
