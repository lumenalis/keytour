package io.github.cherycontrol

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 首页 3D 车模的纯 Kotlin 几何模型（不依赖 Android 图形 API，可在 JVM 单测中离线渲染校验）。
 * 车头朝 +Z，车宽沿 X，车高沿 Y；单位约等于米。
 *
 * 造型：硬派方盒子 SUV（近似山海 T2）：圆角车身放样、悬浮式车顶、隐私玻璃、黑色轮眉、五辐轮毂、
 * 金属漆车身；四门 / 尾门 / 车窗 / 大灯 / 尾灯随车况联动。
 */
object Car3DModel {
    data class V3(val x: Float, val y: Float, val z: Float)
    class Mesh(val pos: FloatArray, val nrm: FloatArray, val tri: IntArray, val mat: IntArray)
    data class State(
        val doors: Map<String, Boolean> = emptyMap(),
        val windows: Map<String, Boolean> = emptyMap(),
        val trunkOpen: Boolean = false,
        val lampsOn: Boolean = false
    )
    data class Scene(
        val mesh: Mesh,
        val glows: List<CarRenderer.Glow>,
        val lampsOn: Boolean
    )

    private const val PAINT = CarRenderer.M_PAINT
    private const val BLACK = CarRenderer.M_BLACK
    private const val GLASS = CarRenderer.M_GLASS
    private const val GLOSS = CarRenderer.M_GLOSS
    private const val CHROME = CarRenderer.M_CHROME
    private const val TIRE = CarRenderer.M_TIRE
    private const val RIM = CarRenderer.M_RIM
    private const val RIM_DARK = CarRenderer.M_RIM_DARK
    private const val INTERIOR = CarRenderer.M_INTERIOR
    private const val SEAT = CarRenderer.M_SEAT
    private const val PLATE = CarRenderer.M_PLATE
    private const val LAMP_OFF = CarRenderer.M_LAMP_OFF
    private const val LAMP_ON = CarRenderer.M_LAMP_ON
    private const val DRL_ON = CarRenderer.M_DRL_ON
    private const val DRL_OFF = CarRenderer.M_DRL_OFF
    private const val TAIL_OFF = CarRenderer.M_TAIL_OFF
    private const val TAIL_ON = CarRenderer.M_TAIL_ON
    private const val FOG_ON = CarRenderer.M_FOG_ON
    private const val FOG_OFF = CarRenderer.M_FOG_OFF
    private const val REFLECT = CarRenderer.M_REFLECT
    private const val SATIN = CarRenderer.M_SATIN

    // ======================= 基础向量 =======================
    private fun add(a: V3, b: V3) = V3(a.x + b.x, a.y + b.y, a.z + b.z)
    private fun sub(a: V3, b: V3) = V3(a.x - b.x, a.y - b.y, a.z - b.z)
    private fun mul(a: V3, k: Float) = V3(a.x * k, a.y * k, a.z * k)
    private fun dot(a: V3, b: V3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: V3, b: V3) = V3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)
    private fun norm(v: V3): V3 {
        val l = sqrt(v.x * v.x + v.y * v.y + v.z * v.z).coerceAtLeast(1e-6f)
        return V3(v.x / l, v.y / l, v.z / l)
    }
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    // ======================= 网格构建器 =======================
    private class MB {
        val pos = ArrayList<Float>()
        val nrm = ArrayList<Float>()
        val tri = ArrayList<Int>()
        val mat = ArrayList<Int>()

        fun vert(p: V3, n: V3): Int {
            pos.add(p.x); pos.add(p.y); pos.add(p.z)
            nrm.add(n.x); nrm.add(n.y); nrm.add(n.z)
            return pos.size / 3 - 1
        }
        fun triN(a: V3, na: V3, b: V3, nb: V3, c: V3, nc: V3, m: Int) {
            val i = vert(a, na); val j = vert(b, nb); val k = vert(c, nc)
            tri.add(i); tri.add(j); tri.add(k); mat.add(m)
        }
        fun quadN(a: V3, na: V3, b: V3, nb: V3, c: V3, nc: V3, d: V3, nd: V3, m: Int) {
            triN(a, na, b, nb, c, nc, m)
            triN(a, na, c, nc, d, nd, m)
        }
        fun quad(a: V3, b: V3, c: V3, d: V3, m: Int) {
            val n = norm(cross(sub(b, a), sub(c, a)))
            quadN(a, n, b, n, c, n, d, n, m)
        }
        fun tri(a: V3, b: V3, c: V3, m: Int) {
            val n = norm(cross(sub(b, a), sub(c, a)))
            triN(a, n, b, n, c, n, m)
        }
        fun append(src: MB, tp: ((V3) -> V3)? = null, tn: ((V3) -> V3)? = null) {
            val base = pos.size / 3
            val count = src.pos.size / 3
            for (i in 0 until count) {
                val p = V3(src.pos[i * 3], src.pos[i * 3 + 1], src.pos[i * 3 + 2])
                val n = V3(src.nrm[i * 3], src.nrm[i * 3 + 1], src.nrm[i * 3 + 2])
                val pp = if (tp != null) tp(p) else p
                val nn = if (tn != null) tn(n) else n
                pos.add(pp.x); pos.add(pp.y); pos.add(pp.z)
                nrm.add(nn.x); nrm.add(nn.y); nrm.add(nn.z)
            }
            for (t in src.tri.indices) tri.add(src.tri[t] + base)
            mat.addAll(src.mat)
        }
        fun toMesh(): Mesh = Mesh(
            pos.toFloatArray(), nrm.toFloatArray(),
            tri.toIntArray(), mat.toIntArray()
        )
    }

    private fun quad(mb: MB, a: V3, b: V3, c: V3, d: V3, m: Int) = mb.quad(a, b, c, d, m)

    private fun addBox(mb: MB, x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, m: Int) {
        val a = V3(x0, y0, z0); val b = V3(x1, y0, z0); val c = V3(x1, y1, z0); val d = V3(x0, y1, z0)
        val e = V3(x0, y0, z1); val f = V3(x1, y0, z1); val g = V3(x1, y1, z1); val h = V3(x0, y1, z1)
        mb.quad(a, b, c, d, m) // -Z
        mb.quad(e, f, g, h, m) // +Z
        mb.quad(a, b, f, e, m) // -Y
        mb.quad(d, c, g, h, m) // +Y
        mb.quad(a, d, h, e, m) // -X
        mb.quad(b, c, g, f, m) // +X
    }

    // ======================= 车身轮廓函数 =======================
    private const val HALF_LEN = 2.22f

    /** 车宽一半：中部最宽 0.985，前后收窄 */
    private fun widthAt(z: Float): Float {
        val t = when {
            z > 1.86f -> (z - 1.86f) / 0.36f
            z < -1.86f -> (-1.86f - z) / 0.36f
            else -> 0f
        }.coerceIn(0f, 1f)
        val k = if (z > 0) 0.105f else 0.065f
        return 0.985f * (1f - k * t * t)
    }

    /** 车身下沿高度（前后微抬，接近离去角） */
    private fun bottomAt(z: Float): Float {
        val t = (abs(z) / HALF_LEN).coerceIn(0f, 1f)
        return 0.335f + 0.085f * (t * t * t * t)
    }

    /** 引擎盖 / 腰线 / 尾门肩部上沿高度 */
    private fun deckAt(z: Float): Float = when {
        z > 1.95f -> 0.975f + ((2.22f - z) / 0.27f).coerceIn(0f, 1f) * 0.050f
        z > 0.95f -> 1.025f + ((1.95f - z) / 1.00f).coerceIn(0f, 1f) * 0.085f
        z > -1.86f -> 1.112f
        else -> 1.112f - (( -1.86f - z) / 0.36f).coerceIn(0f, 1f) * 0.070f
    }

    /** 车顶高度（座舱区域） */
    private fun roofYAt(z: Float): Float = when {
        z >= 0.50f -> {
            val t = ((1.060f - z) / 0.560f).coerceIn(0f, 1f)
            1.128f + 0.624f * t.pow(0.94f)
        }
        z >= -1.86f -> 1.752f - 0.010f * ((0.50f - z) / 2.36f).pow(2f)
        else -> 1.750f - 0.040f * ((-1.86f - z) / 0.34f).coerceIn(0f, 1f)
    }

    /** 车顶半宽（风挡上沿向车顶收窄） */
    private fun roofWAt(z: Float): Float = when {
        z > 0.50f -> lerp(0.900f, 0.845f, ((1.060f - z) / 0.560f).coerceIn(0f, 1f))
        z > -1.86f -> 0.845f
        else -> 0.845f - 0.030f * ((-1.86f - z) / 0.34f).coerceIn(0f, 1f)
    }

    /** 座舱侧面上沿（门框腰线处）半宽 */
    private const val GREENHOUSE_BASE_W = 0.900f

    /** 车身侧面外轮廓 X（含腰线鼓包），用于生成车门与把手贴合面 */
    private fun bodyX(z: Float, y: Float): Float {
        val w = widthAt(z)
        val yd = deckAt(z)
        return if (y <= yd) {
            val t = ((y - 0.64f) / 0.50f).coerceIn(-1.2f, 1.2f)
            w * (1f - 0.045f * t * t)
        } else {
            val ry = roofYAt(z)
            val t = ((y - yd) / max(0.08f, ry - yd)).coerceIn(0f, 1f)
            val x = lerp(GREENHOUSE_BASE_W, roofWAt(z), t) - 0.012f * sin(t * PI.toFloat())
            x + 0.010f
        }
    }

    // ======================= 放样曲面（车身 / 座舱） =======================
    private fun loftNormals(stations: List<List<V3>>): Array<Array<V3>> {
        val ns = stations.size
        val np = stations[0].size
        val out = Array(ns) { Array(np) { V3(0f, 1f, 0f) } }
        for (s in 0 until ns) {
            val ring = stations[s]
            var cx = 0f; var cy = 0f; var cz = 0f
            for (p in ring) { cx += p.x; cy += p.y; cz += p.z }
            cx /= np; cy /= np; cz /= np
            val centre = V3(cx, cy, cz)
            for (p in 0 until np) {
                val prevP = ring[(p - 1 + np) % np]
                val nextP = ring[(p + 1) % np]
                val tv = sub(nextP, prevP)
                val a = stations[max(0, s - 1)][p]
                val b = stations[min(ns - 1, s + 1)][p]
                val ts = sub(b, a)
                var n = norm(cross(tv, ts))
                val dir = sub(ring[p], centre)
                if (dot(n, dir) < 0f) n = mul(n, -1f)
                out[s][p] = n
            }
        }
        return out
    }

    /**
     * 闭合环形截面放样；matFn(xMid,yMid,zMid,segMid)→材质
     */
    private fun loftClosed(
        mb: MB, stations: List<List<V3>>, matFn: (Float, Float, Float) -> Int
    ) {
        val ns = stations.size
        val np = stations[0].size
        val norms = loftNormals(stations)
        for (s in 0 until ns - 1) {
            for (p in 0 until np) {
                val q = (p + 1) % np
                val a = stations[s][p]; val b = stations[s][q]
                val c = stations[s + 1][q]; val d = stations[s + 1][p]
                val mx = (a.x + b.x + c.x + d.x) * 0.25f
                val my = (a.y + b.y + c.y + d.y) * 0.25f
                val mz = (a.z + b.z + c.z + d.z) * 0.25f
                val m = matFn(mx, my, mz)
                mb.quadN(a, norms[s][p], b, norms[s][q], c, norms[s + 1][q], d, norms[s + 1][p], m)
            }
        }
    }

    /**
     * 开弧放样（座舱上半部）：stations[s] 为从左到右的一串点；外法线以每站中心向外。
     */
    private fun loftOpen(
        mb: MB, stations: List<List<V3>>, matFn: (Float, Float, Float, Int) -> Int
    ) {
        val ns = stations.size
        val np = stations[0].size
        val norms = Array(ns) { Array(np) { V3(0f, 1f, 0f) } }
        for (s in 0 until ns) {
            val ring = stations[s]
            // 用首尾点中点下方作为参考中心（向车顶外侧翻转）
            val cx = 0f
            val cy = (ring.first().y + 0.05f)
            val cz = ring.first().z
            val centre = V3(cx, cy, cz)
            for (p in 0 until np) {
                val prevP = ring[max(0, p - 1)]
                val nextP = ring[min(np - 1, p + 1)]
                val tv = sub(nextP, prevP)
                val a = stations[max(0, s - 1)][p]
                val b = stations[min(ns - 1, s + 1)][p]
                val ts = sub(b, a)
                var n = norm(cross(tv, ts))
                val dir = sub(ring[p], centre)
                if (dot(n, dir) < 0f) n = mul(n, -1f)
                norms[s][p] = n
            }
        }
        for (s in 0 until ns - 1) {
            for (p in 0 until np - 1) {
                val a = stations[s][p]; val b = stations[s][p + 1]
                val c = stations[s + 1][p + 1]; val d = stations[s + 1][p]
                val mx = (a.x + b.x + c.x + d.x) * 0.25f
                val my = (a.y + b.y + c.y + d.y) * 0.25f
                val mz = (a.z + b.z + c.z + d.z) * 0.25f
                val m = matFn(mx, my, mz, p)
                mb.quadN(a, norms[s][p], b, norms[s][p + 1], c, norms[s + 1][p + 1], d, norms[s + 1][p], m)
            }
        }
    }

    /** 网格曲面（doors / tailgate / 任意矩形网格），法线由相邻点差分平滑，朝向 center 反方向 */
    private fun addGrid(
        mb: MB, grid: Array<Array<V3>>, center: V3, matFn: (Int, Int, Float, Float, Float) -> Int
    ) {
        val rows = grid.size; val cols = grid[0].size
        val nrm = Array(rows) { Array(cols) { V3(0f, 1f, 0f) } }
        for (r in 0 until rows) for (c in 0 until cols) {
            val r0 = grid[max(0, r - 1)][c]; val r1 = grid[min(rows - 1, r + 1)][c]
            val c0 = grid[r][max(0, c - 1)]; val c1 = grid[r][min(cols - 1, c + 1)]
            var n = norm(cross(sub(c1, c0), sub(r1, r0)))
            if (dot(n, sub(grid[r][c], center)) < 0f) n = mul(n, -1f)
            nrm[r][c] = n
        }
        for (r in 0 until rows - 1) for (c in 0 until cols - 1) {
            val a = grid[r][c]; val b = grid[r][c + 1]; val cc = grid[r + 1][c + 1]; val d = grid[r + 1][c]
            val mx = (a.x + b.x + cc.x + d.x) * 0.25f
            val my = (a.y + b.y + cc.y + d.y) * 0.25f
            val mz = (a.z + b.z + cc.z + d.z) * 0.25f
            val m = matFn(r, c, mx, my, mz)
            mb.quadN(a, nrm[r][c], b, nrm[r][c + 1], cc, nrm[r + 1][c + 1], d, nrm[r + 1][c], m)
        }
    }

    // ======================= 构建整车 =======================
    fun build(lightTheme: Boolean, state: State): Scene {
        val mb = MB()
        val lampsOn = state.lampsOn

        // ---------- 1. 下车身（放样） ----------
        val bodyZ = floatArrayOf(
            2.22f, 2.19f, 2.12f, 1.98f, 1.80f, 1.60f, 1.42f, 1.22f, 1.00f, 0.72f, 0.40f,
            0.00f, -0.40f, -0.72f, -1.00f, -1.22f, -1.42f, -1.60f, -1.80f, -1.98f, -2.12f, -2.19f, -2.22f
        )
        fun bodyRing(z: Float): List<V3> {
            val w = widthAt(z)
            val yb = bottomAt(z)
            val yd = deckAt(z)
            val right = listOf(
                V3(0f, yb, z),
                V3(w * 0.50f, yb, z),
                V3(w * 0.84f, yb + 0.025f, z),
                V3(w * 0.972f, yb + 0.13f, z),
                V3(w, 0.62f, z),
                V3(w * 0.990f, yd - 0.20f, z),
                V3(w * 0.962f, yd - 0.045f, z),
                V3(w * 0.865f, yd + 0.012f, z),
                V3(w * 0.50f, yd + 0.030f, z),
                V3(0f, yd + 0.036f, z)
            )
            val pts = ArrayList<V3>(18)
            pts.addAll(right)
            for (i in 8 downTo 1) pts.add(V3(-right[i].x, right[i].y, right[i].z))
            return pts
        }
        val bodyStations = bodyZ.map { bodyRing(it) }
        loftClosed(mb, bodyStations) { mx, my, mz ->
            val yd = deckAt(mz)
            val w = widthAt(mz)
            val side = abs(mx) > w * 0.72f && my > 0.44f && my < yd - 0.06f
            val inFrontDoor = mz > -0.24f && mz < 0.86f
            val inRearDoor = mz > -0.98f && mz < -0.24f
            when {
                my < 0.44f -> BLACK
                my < 0.53f && abs(mx) > w * 0.6f -> BLACK
                side && (inFrontDoor || inRearDoor) -> INTERIOR
                else -> PAINT
            }
        }
        // 前后端盖（前脸/车尾）
        run {
            val front = bodyStations.first()
            val yb = bottomAt(2.22f); val yd = deckAt(2.22f)
            val c = V3(0f, (yb + yd) * 0.5f, 2.22f)
            for (i in 0 until front.size) {
                val a = front[i]; val b = front[(i + 1) % front.size]
                val my = (a.y + b.y + c.y) / 3f
                mb.tri(a, b, c, if (my < 0.42f) BLACK else PAINT)
            }
            val rear = bodyStations.last()
            val ybr = bottomAt(-2.22f); val ydr = deckAt(-2.22f)
            val rc = V3(0f, (ybr + ydr) * 0.5f, -2.22f)
            for (i in 0 until rear.size) {
                val a = rear[i]; val b = rear[(i + 1) % rear.size]
                val mx = (a.x + b.x + rc.x) / 3f
                val my = (a.y + b.y + rc.y) / 3f
                val insideGate = abs(mx) < 0.805f && my > 0.60f
                mb.tri(a, b, rc, if (insideGate) INTERIOR else if (my < 0.42f) BLACK else PAINT)
            }
        }

        // ---------- 2. 座舱（车顶 + 玻璃 + 立柱） ----------
        val gz = floatArrayOf(1.03f, 0.96f, 0.88f, 0.79f, 0.70f, 0.60f, 0.51f, 0.36f, 0.14f, -0.12f, -0.40f, -0.72f, -1.00f, -1.30f, -1.60f, -1.86f, -1.98f, -2.10f, -2.212f)
        fun greenhouseRing(z: Float): List<V3> {
            val baseY = deckAt(z) - 0.010f
            val ry = roofYAt(z)
            val rw = roofWAt(z)
            val gw = GREENHOUSE_BASE_W
            val ym = baseY + (ry - baseY) * 0.52f
            val xm = lerp(gw, rw, 0.52f) + 0.010f
            val right = listOf(
                V3(-gw, baseY, z),
                V3(-xm, ym, z),
                V3(-rw - 0.004f, ry - 0.052f, z),
                V3(-rw * 0.70f, ry - 0.004f, z),
                V3(0f, ry + 0.012f, z)
            )
            val pts = ArrayList<V3>(9)
            pts.addAll(right)
            for (i in 3 downTo 0) pts.add(V3(-right[i].x, right[i].y, z))
            return pts
        }
        val greenStations = gz.map { greenhouseRing(it) }
        loftOpen(mb, greenStations) { mx, my, mz, seg ->
            val windshield = mz > 0.50f
            val quarter = mz < -1.02f && mz > -1.86f
            val rearPillar = mz <= -1.86f
            val inFrontDoor = mz > -0.24f && mz < 0.86f
            val inRearDoor = mz > -0.98f && mz < -0.24f
            val roofSeg = seg in 2..5
            when {
                windshield -> if (roofSeg) GLASS else PAINT
                roofSeg -> PAINT
                rearPillar -> PAINT
                inFrontDoor || inRearDoor -> INTERIOR
                quarter -> GLASS
                else -> PAINT
            }
        }
        // B / C 柱（车身固定黑色立柱，分隔车窗）
        for (side in listOf(-1, 1)) {
            for (pz in floatArrayOf(-0.24f, -0.98f)) {
                val half = if (pz > -0.5f) 0.055f else 0.045f
                val zs = floatArrayOf(pz - half, pz, pz + half)
                val ys = floatArrayOf(1.112f, 1.30f, 1.52f, 1.72f)
                val pil = Array(zs.size) { zi ->
                    val z = zs[zi]
                    Array(ys.size) { yi ->
                        val y = ys[yi]
                        val t = ((y - deckAt(z)) / max(0.06f, roofYAt(z) - deckAt(z))).coerceIn(0f, 1f)
                        val x = lerp(GREENHOUSE_BASE_W, roofWAt(z), t) + 0.014f
                        V3(side * x, y, z)
                    }
                }
                addGrid(mb, pil, V3(side * -0.5f, 0.85f, 0f)) { _, _, _, _, _ -> GLOSS }
            }
        }
        // 车顶后扰流板
        addBox(mb, -0.825f, 0.825f, 1.735f, 1.770f, -1.985f, -1.86f, PAINT)

        // ---------- 3. 内饰（开门/开尾门可见） ----------
        addBox(mb, -0.78f, 0.78f, 0.40f, 0.47f, -1.78f, 0.86f, INTERIOR)             // 地板
        addBox(mb, -0.76f, 0.76f, 0.90f, 1.07f, 0.66f, 0.92f, INTERIOR)              // 仪表台
        for (sx in floatArrayOf(-0.36f, 0.36f)) {
            addBox(mb, sx - 0.23f, sx + 0.23f, 0.52f, 0.70f, -0.10f, 0.46f, SEAT)    // 前排坐垫
            addBox(mb, sx - 0.22f, sx + 0.22f, 0.68f, 1.36f, -0.30f, -0.10f, SEAT)   // 前排靠背
            addBox(mb, sx - 0.11f, sx + 0.11f, 1.34f, 1.54f, -0.27f, -0.13f, SEAT)   // 头枕
        }
        addBox(mb, -0.71f, 0.71f, 0.50f, 0.68f, -1.42f, -0.72f, SEAT)                // 后排坐垫
        addBox(mb, -0.71f, 0.71f, 0.66f, 1.34f, -1.62f, -1.42f, SEAT)                // 后排靠背
        for (sx in floatArrayOf(-0.50f, 0f, 0.50f)) {
            addBox(mb, sx - 0.11f, sx + 0.11f, 1.32f, 1.50f, -1.59f, -1.45f, SEAT)   // 后排头枕
        }
        addBox(mb, -0.74f, 0.74f, 0.58f, 0.96f, -1.95f, -1.78f, INTERIOR)           // 后备箱隔板

        // ---------- 4. 座椅 / 车门（可开） ----------
        fun addDoor(side: Int, zFront: Float, zRear: Float, open: Boolean, glassDown: Boolean) {
            val sub = MB()
            val zSamples = floatArrayOf(zFront, lerp(zFront, zRear, 0.34f), lerp(zFront, zRear, 0.68f), zRear)
            val ySamples = floatArrayOf(0.50f, 0.62f, 0.76f, 0.90f, 1.02f, 1.108f)
            // 门外板（贴合车身侧面曲率，略凸出）
            val outer = Array(zSamples.size) { zi ->
                Array(ySamples.size) { yi ->
                    val z = zSamples[zi]; val y = ySamples[yi]
                    V3(side * (bodyX(z, y) + 0.014f), y, z)
                }
            }
            addGrid(sub, outer, V3(side * -0.5f, 0.80f, 0f)) { _, _, mx, my, mz ->
                if (my < 0.56f) BLACK else PAINT
            }
            // 门内板
            val inner = Array(zSamples.size) { zi ->
                Array(ySamples.size) { yi ->
                    val p = outer[zi][yi]; V3(p.x - side * 0.055f, p.y, p.z)
                }
            }
            addGrid(sub, inner, V3(side * -0.5f, 0.80f, 0f)) { _, _, _, _, _ -> INTERIOR }
            // 门四周封边
            fun strip(p: List<V3>, q: List<V3>, m: Int) {
                for (i in 0 until p.size - 1) sub.quad(p[i], p[i + 1], q[i + 1], q[i], m)
            }
            strip(outer[0].toList(), inner[0].toList(), PAINT)
            strip(outer[outer.size - 1].toList(), inner[inner.size - 1].toList(), PAINT)
            strip(outer.map { it[0] }, inner.map { it[0] }, BLACK)
            strip(outer.map { it[it.size - 1] }, inner.map { it[it.size - 1] }, PAINT)
            // 车窗玻璃（可降下）
            val gzs = floatArrayOf(zFront, lerp(zFront, zRear, 0.5f), zRear)
            val glass = Array(gzs.size) { zi ->
                val z = gzs[zi]
                val baseY = deckAt(z) + 0.008f
                val topY = if (glassDown) max(baseY + 0.06f, roofYAt(z) - 0.48f) else roofYAt(z) - 0.046f
                Array(3) { yi ->
                    val t = yi / 2f
                    val y = lerp(baseY, topY, t)
                    val x = lerp(GREENHOUSE_BASE_W, roofWAt(z), ((y - deckAt(z)) / max(0.06f, roofYAt(z) - deckAt(z))).coerceIn(0f, 1f)) + 0.012f
                    V3(side * x, y, z)
                }
            }
            addGrid(sub, glass, V3(side * -0.5f, 0.80f, 0f)) { _, _, _, _, _ -> GLASS }
            // 门缝勾线（前后边缘细暗条）+ 腰线窗台饰条
            for (ez in floatArrayOf(zFront - 0.005f, zRear + 0.005f)) {
                val xa = bodyX(ez, 0.56f) + 0.018f; val xb = bodyX(ez, 1.09f) + 0.018f
                sub.quad(
                    V3(side * xa, 0.53f, ez - 0.007f), V3(side * xa, 0.53f, ez + 0.007f),
                    V3(side * xb, 1.105f, ez + 0.007f), V3(side * xb, 1.105f, ez - 0.007f), GLOSS
                )
            }
            run {
                val za = zRear + 0.012f; val zb = zFront - 0.012f
                val xa = bodyX(za, 1.105f) + 0.018f; val xb = bodyX(zb, 1.105f) + 0.018f
                sub.quad(
                    V3(side * xa, 1.098f, za), V3(side * xb, 1.098f, zb),
                    V3(side * xb, 1.128f, zb), V3(side * xa, 1.128f, za), GLOSS
                )
            }
            // 门把手（镀铬条）
            val hz = zRear + 0.24f
            val hx = bodyX(hz, 1.00f) + 0.014f
            addBox(sub, minOf(side * (hx + 0.004f), side * (hx + 0.040f)), maxOf(side * (hx + 0.004f), side * (hx + 0.040f)),
                0.995f, 1.032f, hz - 0.085f, hz + 0.085f, CHROME)

            // 开门旋转（铰链在车门前缘竖直轴）
            val theta = if (open) Math.toRadians(58.0).toFloat() else 0f
            val phi = -side * theta
            val c = cos(phi); val s = sin(phi)
            val hx0 = side * 0.955f
            val hingeZ = zFront
            val tp: (V3) -> V3 = { p ->
                if (theta == 0f) p else {
                    val dx = p.x - hx0; val dz = p.z - hingeZ
                    V3(hx0 + dx * c + dz * s, p.y, hingeZ - dx * s + dz * c)
                }
            }
            val tn: (V3) -> V3 = { n ->
                if (theta == 0f) n else V3(n.x * c + n.z * s, n.y, -n.x * s + n.z * c)
            }
            mb.append(sub, tp, tn)
        }
        addDoor(-1, 0.86f, -0.24f, state.doors["frontLeft"] == true, state.windows["frontLeft"] == true)
        addDoor(1, 0.86f, -0.24f, state.doors["frontRight"] == true, state.windows["frontRight"] == true)
        addDoor(-1, -0.24f, -0.98f, state.doors["backLeft"] == true, state.windows["backLeft"] == true)
        addDoor(1, -0.24f, -0.98f, state.doors["backRight"] == true, state.windows["backRight"] == true)

        // ---------- 5. 尾门（可上掀，含后挡风玻璃 / 牌照） ----------
        run {
            val sub = MB()
            val prof = listOf(
                0.600f to -2.198f, 0.660f to -2.224f, 0.790f to -2.236f, 0.930f to -2.242f,
                1.070f to -2.240f, 1.130f to -2.234f, 1.260f to -2.228f, 1.400f to -2.214f,
                1.520f to -2.186f, 1.620f to -2.142f, 1.700f to -2.085f, 1.735f to -2.030f, 1.741f to -1.985f
            )
            val cols = 7
            val grid = Array(prof.size) { ri ->
                val (py, pz) = prof[ri]
                val v = ri / (prof.size - 1f)
                val halfW = lerp(0.780f, 0.755f, v)
                Array(cols) { ci ->
                    val u = ci / (cols - 1f) * 2f - 1f
                    V3(u * halfW, py, pz - 0.024f * (1f - u * u))
                }
            }
            addGrid(sub, grid, V3(0f, 1.05f, -1.72f)) { r, _, mx, _, _ ->
                val rm = (prof[r].first + prof[minOf(prof.size - 1, r + 1)].first) * 0.5f
                if (rm > 1.140f && rm < 1.700f && abs(mx) < 0.655f) GLASS else PAINT
            }
            // 内板
            val innerGrid = Array(prof.size) { ri ->
                val (py, pz) = prof[ri]
                val v = ri / (prof.size - 1f)
                val halfW = lerp(0.760f, 0.735f, v)
                Array(cols) { ci ->
                    val u = ci / (cols - 1f) * 2f - 1f
                    V3(u * halfW, py, pz + 0.045f)
                }
            }
            addGrid(sub, innerGrid, V3(0f, 1.05f, -1.72f)) { _, _, _, _, _ -> INTERIOR }
            // 牌照框 + 牌照（贴在尾门下部）
            val plateZ = -2.262f
            quad(sub, V3(-0.265f, 0.700f, plateZ + 0.004f), V3(0.265f, 0.700f, plateZ + 0.004f), V3(0.265f, 0.880f, plateZ + 0.004f), V3(-0.265f, 0.880f, plateZ + 0.004f), GLOSS)
            quad(sub, V3(-0.235f, 0.720f, plateZ), V3(0.235f, 0.720f, plateZ), V3(0.235f, 0.860f, plateZ), V3(-0.235f, 0.860f, plateZ), PLATE)
            // 尾门把手 / 饰条
            quad(sub, V3(-0.34f, 0.965f, plateZ + 0.010f), V3(0.34f, 0.965f, plateZ + 0.010f), V3(0.34f, 1.005f, plateZ + 0.010f), V3(-0.34f, 1.005f, plateZ + 0.010f), CHROME)
            // 尾门开启旋转（铰链在车顶后缘横轴）
            // 侧开尾门（铰链在左侧），与山海 T2 一致：向右后方摆开
            val theta = if (state.trunkOpen) 1.18f else 0f
            val hx = -0.780f; val hz = -2.090f
            val c = cos(theta); val s = sin(theta)
            val tp: (V3) -> V3 = { p ->
                if (theta == 0f) p else {
                    val dx = p.x - hx; val dz = p.z - hz
                    V3(hx + dx * c + dz * s, p.y, hz - dx * s + dz * c)
                }
            }
            val tn: (V3) -> V3 = { n ->
                if (theta == 0f) n else V3(n.x * c + n.z * s, n.y, -n.x * s + n.z * c)
            }
            mb.append(sub, tp, tn)
        }

        // ---------- 6. 车轮 + 轮眉 ----------
        fun addWheel(side: Int, cz: Float) {
            val cx = side * 0.868f
            val cy = 0.408f
            val rTire = 0.406f
            val rRim = 0.268f
            val xOut = side * 1.006f
            val seg = 30
            fun pt(r: Float, x: Float, ang: Float) = V3(x, cy + sin(ang) * r, cz + cos(ang) * r)
            fun ring(r: Float, x: Float): List<V3> = List(seg) { pt(r, x, it.toFloat() / seg * (2f * PI.toFloat())) }
            // 胎面（圆柱）+ 胎肩
            val rOuter = ring(rTire, side * 0.965f)
            val rOuter2 = ring(rTire, side * 0.845f)
            val rShoulder = ring(rTire * 0.955f, xOut)
            val rInner = ring(rTire * 0.955f, side * 0.80f)
            for (i in 0 until seg) {
                val j = (i + 1) % seg
                quad(mb, rOuter[i], rOuter[j], rOuter2[j], rOuter2[i], TIRE)
                quad(mb, rOuter[i], rOuter[j], rShoulder[j], rShoulder[i], TIRE)
                quad(mb, rOuter2[i], rOuter2[j], rInner[j], rInner[i], TIRE)
            }
            // 外侧胎壁（环带）
            val sideOuter = ring(rTire * 0.955f, xOut)
            val sideInner = ring(rRim * 0.98f, xOut)
            for (i in 0 until seg) {
                val j = (i + 1) % seg
                quad(mb, sideOuter[i], sideOuter[j], sideInner[j], sideInner[i], TIRE)
            }
            // 轮辋底盘 + 轮缘 + 五辐
            val xRim = side * 1.010f
            fun disc(r: Float, x: Float, m: Int, n: Int = 24) {
                val pts = List(n) { pt(r, x, it.toFloat() / n * (2f * PI.toFloat())) }
                val c = V3(x, cy, cz)
                for (i in 0 until n) mb.tri(c, pts[i], pts[(i + 1) % n], m)
            }
            disc(rRim, xRim, RIM_DARK, 24)
            // 外圈亮边
            run {
                val a = ring(rRim, xRim + side * 0.002f)
                val b = ring(rRim * 0.90f, xRim + side * 0.002f)
                for (i in 0 until seg) {
                    val j = (i + 1) % seg
                    quad(mb, a[i], a[j], b[j], b[i], RIM)
                }
            }
            // 五组双辐条
            for (k in 0 until 5) {
                val baseA = k.toFloat() / 5f * 2f * PI.toFloat() + 0.32f
                for (off in floatArrayOf(-0.155f, 0.155f)) {
                    val a0 = baseA + off
                    val x = xRim + side * 0.006f
                    val wIn = 0.030f; val wOut = 0.022f
                    val r0 = 0.072f; val r1 = rRim * 0.88f
                    fun p(r: Float, a: Float, w: Float): V3 =
                        V3(x, cy + r * sin(a) + w * cos(a), cz + r * cos(a) - w * sin(a))
                    val p1 = p(r0, a0, wIn); val p2 = p(r0, a0, -wIn)
                    val p3 = p(r1, a0, wOut); val p4 = p(r1, a0, -wOut)
                    quad(mb, p1, p2, p4, p3, RIM)
                }
            }
            // 中心盖
            disc(0.074f, xRim + side * 0.010f, RIM, 18)
            disc(0.036f, xRim + side * 0.014f, RIM_DARK, 14)

            // 黑色轮眉（外扩拱形）
            val rIn = 0.455f; val rFl = 0.610f
            val xFl = side * 1.072f; val xBody = side * 0.975f
            val arcN = 18
            val aStart = -0.16f; val aEnd = PI.toFloat() + 0.16f
            fun arcPt(r: Float, x: Float, k: Int): V3 {
                val a = lerp(aStart, aEnd, k / arcN.toFloat())
                return V3(x, cy + sin(a) * r, cz + cos(a) * r)
            }
            for (k in 0 until arcN) {
                // 轮眉外侧面
                quad(mb, arcPt(rIn, xFl, k), arcPt(rIn, xFl, k + 1), arcPt(rFl, xFl, k + 1), arcPt(rFl, xFl, k), BLACK)
                // 外缘厚度
                quad(mb, arcPt(rFl, xBody, k), arcPt(rFl, xBody, k + 1), arcPt(rFl, xFl, k + 1), arcPt(rFl, xFl, k), BLACK)
            }
        }
        addWheel(-1, 1.42f); addWheel(1, 1.42f)
        addWheel(-1, -1.42f); addWheel(1, -1.42f)

        // ---------- 7. 外后视镜 ----------
        for (side in listOf(-1, 1)) {
            addBox(mb, minOf(side * 0.945f, side * 1.005f), maxOf(side * 0.945f, side * 1.005f), 1.115f, 1.165f, 0.665f, 0.735f, SATIN)
            addBox(mb, minOf(side * 1.000f, side * 1.145f), maxOf(side * 1.000f, side * 1.145f), 1.155f, 1.305f, 0.600f, 0.755f, PAINT)
            quad(mb,
                V3(side * 1.012f, 1.175f, 0.598f), V3(side * 1.135f, 1.175f, 0.598f),
                V3(side * 1.135f, 1.285f, 0.598f), V3(side * 1.012f, 1.285f, 0.598f), CHROME)
            // 转向灯细条
            quad(mb, V3(side * 1.010f, 1.235f, 0.757f), V3(side * 1.140f, 1.235f, 0.757f),
                V3(side * 1.140f, 1.255f, 0.757f), V3(side * 1.010f, 1.255f, 0.757f), LAMP_OFF)
        }

        // ---------- 8. 车顶行李架 + 侧踏板 ----------
        for (side in listOf(-1, 1)) {
            val x0 = minOf(side * 0.690f, side * 0.765f); val x1 = maxOf(side * 0.690f, side * 0.765f)
            addBox(mb, x0, x1, 1.742f, 1.805f, -1.50f, 0.34f, SATIN)
            // 两个固定脚
            addBox(mb, x0, x1, 1.700f, 1.760f, -1.05f, -0.90f, SATIN)
            addBox(mb, x0, x1, 1.700f, 1.760f, -0.05f, 0.10f, SATIN)
            // 侧踏板
            addBox(mb, minOf(side * 0.930f, side * 1.020f), maxOf(side * 0.930f, side * 1.020f), 0.330f, 0.375f, -1.12f, 1.10f, SATIN)
        }

        // ---------- 9. 前脸：格栅 / 大灯 / 日行灯 / 保险杠 / 雾灯 / 牌照 ----------
        run {
            val zF = 2.242f
            // 格栅底
            quad(mb, V3(-0.46f, 0.775f, zF), V3(0.46f, 0.775f, zF), V3(0.46f, 0.990f, zF), V3(-0.46f, 0.990f, zF), GLOSS)
            // 镀铬横条
            for (gy in floatArrayOf(0.835f, 0.885f, 0.935f)) {
                quad(mb, V3(-0.44f, gy, zF + 0.004f), V3(0.44f, gy, zF + 0.004f), V3(0.44f, gy + 0.018f, zF + 0.004f), V3(-0.44f, gy + 0.018f, zF + 0.004f), CHROME)
            }
            // 格栅竖向暗条
            for (gx in floatArrayOf(-0.30f, -0.15f, 0f, 0.15f, 0.30f)) {
                quad(mb, V3(gx - 0.012f, 0.795f, zF + 0.003f), V3(gx + 0.012f, 0.795f, zF + 0.003f), V3(gx + 0.012f, 0.972f, zF + 0.003f), V3(gx - 0.012f, 0.972f, zF + 0.003f), GLOSS)
            }
            // 车标
            quad(mb, V3(-0.085f, 0.900f, zF + 0.006f), V3(0.085f, 0.900f, zF + 0.006f), V3(0.085f, 0.955f, zF + 0.006f), V3(-0.085f, 0.955f, zF + 0.006f), CHROME)
            for (side in listOf(-1, 1)) {
                val x0 = minOf(side * 0.500f, side * 0.825f); val x1 = maxOf(side * 0.500f, side * 0.825f)
                // 灯腔
                quad(mb, V3(x0, 0.815f, zF), V3(x1, 0.815f, zF), V3(x1, 0.995f, zF), V3(x0, 0.995f, zF), GLOSS)
                // 双透镜
                for (lx in floatArrayOf(0.535f, 0.660f)) {
                    val a = minOf(side * lx, side * (lx + 0.108f)); val b = maxOf(side * lx, side * (lx + 0.108f))
                    quad(mb, V3(a, 0.855f, zF + 0.004f), V3(b, 0.855f, zF + 0.004f), V3(b, 0.968f, zF + 0.004f), V3(a, 0.968f, zF + 0.004f),
                        if (lampsOn) LAMP_ON else LAMP_OFF)
                }
                // 日行灯带（下沿）
                val d0 = minOf(side * 0.515f, side * 0.815f); val d1 = maxOf(side * 0.515f, side * 0.815f)
                quad(mb, V3(d0, 0.790f, zF + 0.005f), V3(d1, 0.790f, zF + 0.005f), V3(d1, 0.836f, zF + 0.005f), V3(d0, 0.836f, zF + 0.005f),
                    if (lampsOn) DRL_ON else DRL_OFF)
                // 雾灯
                val f0 = minOf(side * 0.615f, side * 0.695f); val f1 = maxOf(side * 0.615f, side * 0.695f)
                quad(mb, V3(f0, 0.490f, zF + 0.002f), V3(f1, 0.490f, zF + 0.002f), V3(f1, 0.570f, zF + 0.002f), V3(f0, 0.570f, zF + 0.002f),
                    if (lampsOn) FOG_ON else FOG_OFF)
            }
            // 前保险杠（黑色下包围 + 银色护板）
            quad(mb, V3(-0.800f, 0.615f, zF - 0.006f), V3(0.800f, 0.615f, zF - 0.006f), V3(0.735f, 0.345f, zF - 0.006f), V3(-0.735f, 0.345f, zF - 0.006f), BLACK)
            quad(mb, V3(-0.420f, 0.405f, zF + 0.004f), V3(0.420f, 0.405f, zF + 0.004f), V3(0.390f, 0.325f, zF + 0.004f), V3(-0.390f, 0.325f, zF + 0.004f), CHROME)
            // 前牌照
            quad(mb, V3(-0.245f, 0.625f, zF + 0.004f), V3(0.245f, 0.625f, zF + 0.004f), V3(0.245f, 0.775f, zF + 0.004f), V3(-0.245f, 0.775f, zF + 0.004f), GLOSS)
            quad(mb, V3(-0.225f, 0.640f, zF + 0.008f), V3(0.225f, 0.640f, zF + 0.008f), V3(0.225f, 0.760f, zF + 0.008f), V3(-0.225f, 0.760f, zF + 0.008f), PLATE)
        }

        // ---------- 10. 车尾：尾灯 / 后包围 ----------
        run {
            val zR = -2.244f
            for (side in listOf(-1, 1)) {
                val x0 = minOf(side * 0.800f, side * 0.888f); val x1 = maxOf(side * 0.800f, side * 0.888f)
                quad(mb, V3(x0, 0.820f, zR), V3(x1, 0.820f, zR), V3(x1, 1.120f, zR), V3(x0, 1.120f, zR), if (lampsOn) TAIL_ON else TAIL_OFF)
                val ix0 = minOf(side * 0.822f, side * 0.866f); val ix1 = maxOf(side * 0.822f, side * 0.866f)
                quad(mb, V3(ix0, 0.855f, zR - 0.003f), V3(ix1, 0.855f, zR - 0.003f), V3(ix1, 1.085f, zR - 0.003f), V3(ix0, 1.085f, zR - 0.003f),
                    if (lampsOn) LAMP_ON else TAIL_OFF)
                // 后反光片
                val rx0 = minOf(side * 0.500f, side * 0.600f); val rx1 = maxOf(side * 0.500f, side * 0.600f)
                quad(mb, V3(rx0, 0.500f, zR + 0.004f), V3(rx1, 0.500f, zR + 0.004f), V3(rx1, 0.555f, zR + 0.004f), V3(rx0, 0.555f, zR + 0.004f), REFLECT)
            }
            // 后保险杠
            quad(mb, V3(-0.795f, 0.615f, zR), V3(0.795f, 0.615f, zR), V3(0.740f, 0.345f, zR), V3(-0.740f, 0.345f, zR), BLACK)
            quad(mb, V3(-0.400f, 0.405f, zR - 0.004f), V3(0.400f, 0.405f, zR - 0.004f), V3(0.370f, 0.325f, zR - 0.004f), V3(-0.370f, 0.325f, zR - 0.004f), CHROME)
        }

        // ---------- 11. 车灯辉光点 ----------
        val glows = ArrayList<CarRenderer.Glow>()
        if (lampsOn) {
            for (side in listOf(-1, 1)) {
                glows.add(CarRenderer.Glow(side * 0.62f, 0.90f, 2.30f, 1.0f, 0.97f, 0.86f, 0.46f))
                glows.add(CarRenderer.Glow(side * 0.66f, 0.81f, 2.30f, 0.80f, 0.90f, 1.0f, 0.26f))
                glows.add(CarRenderer.Glow(side * 0.655f, 0.53f, 2.30f, 1.0f, 0.93f, 0.75f, 0.28f))
                glows.add(CarRenderer.Glow(side * 0.84f, 0.97f, -2.30f, 1.0f, 0.16f, 0.10f, 0.34f))
            }
        }
        return Scene(mb.toMesh(), glows, lampsOn)
    }
}
