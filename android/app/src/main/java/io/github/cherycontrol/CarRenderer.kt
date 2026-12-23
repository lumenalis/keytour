package io.github.cherycontrol

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 纯 Kotlin 软件光栅化渲染器（不依赖 Android 图形 API）：
 * - 逐像素 Phong 着色 + 金属漆环境反射 + 高光 + 菲涅尔玻璃；
 * - Z-Buffer 消隐、透视校正插值；
 * - 车灯辉光叠加（带深度遮挡检查）。
 * 输出 ARGB 像素，可在 JVM 单测里直接渲染成 PNG 核对效果。
 */
object CarRenderer {
    private data class Mat(
        val r: Float, val g: Float, val b: Float,
        val metallic: Float,   // 0 塑料/橡胶 .. 1 金属漆/镀铬
        val gloss: Float,      // 高光强度
        val emissive: Float,   // >0 自发光
        val tintEnv: Float     // 环境反射强度
    )

    // 必须与 Car3DModel 中的材质索引顺序一致
    private val MATS = arrayOf(
        Mat(0.430f, 0.465f, 0.510f, 0.80f, 1.00f, 0f, 0.92f), // 0 PAINT 星云银金属漆
        Mat(0.030f, 0.032f, 0.036f, 0.00f, 0.28f, 0f, 0.35f), // 1 BLACK_PLASTIC 哑光黑包围
        Mat(0.038f, 0.052f, 0.070f, 0.00f, 1.00f, 0f, 1.00f), // 2 GLASS 隐私玻璃
        Mat(0.020f, 0.022f, 0.025f, 0.00f, 0.45f, 0f, 0.50f), // 3 GLOSS_BLACK 亮黑格栅
        Mat(0.520f, 0.550f, 0.590f, 0.90f, 0.90f, 0f, 1.00f), // 4 CHROME 镀铬
        Mat(0.018f, 0.019f, 0.021f, 0.00f, 0.08f, 0f, 0.10f), // 5 TIRE 轮胎
        Mat(0.560f, 0.590f, 0.630f, 0.85f, 0.80f, 0f, 0.90f), // 6 RIM 轮毂
        Mat(0.060f, 0.066f, 0.074f, 0.40f, 0.30f, 0f, 0.45f), // 7 RIM_DARK 轮毂内衬
        Mat(0.045f, 0.047f, 0.052f, 0.00f, 0.10f, 0f, 0.20f), // 8 INTERIOR 内饰
        Mat(0.090f, 0.080f, 0.074f, 0.05f, 0.20f, 0f, 0.30f), // 9 SEAT 座椅
        Mat(0.540f, 0.620f, 0.740f, 0.30f, 0.75f, 0f, 0.60f), // 10 PLATE 牌照
        Mat(0.640f, 0.690f, 0.760f, 0.90f, 0.90f, 0f, 1.00f), // 11 LAMP_OFF 熄灯灯罩
        Mat(1.000f, 0.985f, 0.940f, 0.00f, 0.00f, 1.70f, 0f), // 12 LAMP_ON 大灯
        Mat(0.900f, 0.960f, 1.000f, 0.00f, 0.00f, 1.90f, 0f), // 13 DRL_ON 日行灯
        Mat(0.560f, 0.600f, 0.660f, 0.80f, 0.70f, 0f, 0.80f), // 14 DRL_OFF
        Mat(0.360f, 0.030f, 0.035f, 0.10f, 0.70f, 0f, 0.70f), // 15 TAIL_OFF 尾灯
        Mat(1.000f, 0.150f, 0.100f, 0.00f, 0.00f, 1.60f, 0f), // 16 TAIL_ON
        Mat(0.950f, 0.930f, 0.860f, 0.00f, 0.00f, 1.20f, 0f), // 17 FOG_ON
        Mat(0.420f, 0.440f, 0.470f, 0.80f, 0.70f, 0f, 0.80f), // 18 FOG_OFF
        Mat(0.330f, 0.020f, 0.030f, 0.10f, 0.60f, 0f, 0.50f), // 19 REFLECTOR 红色反光片
        Mat(0.050f, 0.052f, 0.058f, 0.30f, 0.50f, 0f, 0.45f)  // 20 SATIN 深色饰件（行李架/踏板）
    )

    // 与 Car3DModel 常量保持一致
    const val M_PAINT = 0; const val M_BLACK = 1; const val M_GLASS = 2; const val M_GLOSS = 3
    const val M_CHROME = 4; const val M_TIRE = 5; const val M_RIM = 6; const val M_RIM_DARK = 7
    const val M_INTERIOR = 8; const val M_SEAT = 9; const val M_PLATE = 10; const val M_LAMP_OFF = 11
    const val M_LAMP_ON = 12; const val M_DRL_ON = 13; const val M_DRL_OFF = 14; const val M_TAIL_OFF = 15
    const val M_TAIL_ON = 16; const val M_FOG_ON = 17; const val M_FOG_OFF = 18; const val M_REFLECT = 19
    const val M_SATIN = 20

    // 灯光方向（世界坐标，车头 +Z）
    private const val LX = -0.46f; private const val LY = 0.78f; private const val LZ = 0.52f
    private const val LX2 = 0.78f; private const val LY2 = 0.40f; private const val LZ2 = -0.48f

    data class Glow(val x: Float, val y: Float, val z: Float, val r: Float, val g: Float, val b: Float, val radius: Float)

    /**
     * 渲染入口。out 长度必须为 outW*outH，结果写入并返回（ARGB，未覆盖处透明）。
     * targetY / dist / focal 与视图相机参数保持一致，便于在 View 中复用。
     */
    fun render(
        mesh: Car3DModel.Mesh,
        outW: Int, outH: Int,
        yaw: Float, elev: Float,
        lightTheme: Boolean = true,
        glows: List<Glow> = emptyList(),
        out: IntArray = IntArray(outW * outH),
        zbufIn: FloatArray? = null
    ): IntArray {
        out.fill(0)
        val zbuf = if (zbufIn != null && zbufIn.size == outW * outH) zbufIn else FloatArray(outW * outH)
        zbuf.fill(Float.MAX_VALUE)
        val cx = outW * 0.5f
        val cy = outH * 0.56f
        val dist = 6.7f
        val targetY = 0.86f
        val focal = min(outW * 1.04f, outH * 2.02f)
        val ce = cos(elev); val se = sin(elev)
        val camX = dist * ce * sin(yaw)
        val camY = targetY + dist * se
        val camZ = dist * ce * cos(yaw)
        // f = normalize(target - cam)
        var fx = -camX; var fy = targetY - camY; var fz = -camZ
        run {
            val l = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-6f)
            fx /= l; fy /= l; fz /= l
        }
        // r = normalize(cross(f, up))
        var rx = -fz; var ry = 0f; var rz = fx
        run {
            val l = sqrt(rx * rx + rz * rz).coerceAtLeast(1e-6f)
            rx /= l; rz /= l
        }
        // u = cross(r, f)
        val ux = ry * fz - rz * fy
        val uy = rz * fx - rx * fz
        val uz = rx * fy - ry * fx

        val nv = mesh.pos.size / 3
        val sx = FloatArray(nv); val sy = FloatArray(nv); val vx = FloatArray(nv); val vz = FloatArray(nv)
        val px = mesh.pos; val pn = mesh.nrm
        for (i in 0 until nv) {
            val x = px[i * 3]; val y = px[i * 3 + 1]; val z = px[i * 3 + 2]
            val dx = x - camX; val dy = y - camY; val dz = z - camZ
            val zc = dx * fx + dy * fy + dz * fz
            vz[i] = zc
            val xc = dx * rx + dy * ry + dz * rz
            val yc = dx * ux + dy * uy + dz * uz
            if (zc > 0.15f) {
                val p = focal / zc
                sx[i] = cx + xc * p
                sy[i] = cy - yc * p
                vx[i] = 1f / zc
            } else {
                sx[i] = 0f; sy[i] = 0f; vx[i] = 0f
            }
        }

        // 预计算颜色/材质常量
        val tri = mesh.tri; val tm = mesh.mat
        val triCount = tm.size

        for (t in 0 until triCount) {
            val i0 = tri[t * 3]; val i1 = tri[t * 3 + 1]; val i2 = tri[t * 3 + 2]
            val z0 = vz[i0]; val z1 = vz[i1]; val z2 = vz[i2]
            if (z0 < 0.2f || z1 < 0.2f || z2 < 0.2f) continue
            val x0 = sx[i0]; val y0 = sy[i0]; val x1 = sx[i1]; val y1 = sy[i1]; val x2 = sx[i2]; val y2 = sy[i2]
            var area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
            if (abs(area) < 1e-4f) continue
            var minX = floor(min(x0, min(x1, x2))).toInt()
            var maxX = floor(max(x0, max(x1, x2))).toInt() + 1
            var minY = floor(min(y0, min(y1, y2))).toInt()
            var maxY = floor(max(y0, max(y1, y2))).toInt() + 1
            if (maxX < 0 || maxY < 0 || minX >= outW || minY >= outH) continue
            if (minX < 0) minX = 0; if (minY < 0) minY = 0
            if (maxX > outW) maxX = outW; if (maxY > outH) maxY = outH
            val mi = tm[t]
            val m = MATS[mi]
            val flip = area < 0f // 让内部权重恒正
            if (flip) area = -area
            val invArea = 1f / area
            // 材质常量
            val mr = m.r; val mg = m.g; val mb = m.b
            val metal = m.metallic; val glossK = m.gloss; val emissive = m.emissive; val tintEnv = m.tintEnv
            // 视角相关常量：面法线方向仅用于双面翻转
            val nx0 = pn[i0 * 3]; val ny0 = pn[i0 * 3 + 1]; val nz0 = pn[i0 * 3 + 2]
            val nx1 = pn[i1 * 3]; val ny1 = pn[i1 * 3 + 1]; val nz1 = pn[i1 * 3 + 2]
            val nx2 = pn[i2 * 3]; val ny2 = pn[i2 * 3 + 1]; val nz2 = pn[i2 * 3 + 2]
            val p0x = px[i0 * 3]; val p0y = px[i0 * 3 + 1]; val p0z = px[i0 * 3 + 2]
            val p1x = px[i1 * 3]; val p1y = px[i1 * 3 + 1]; val p1z = px[i1 * 3 + 2]
            val p2x = px[i2 * 3]; val p2y = px[i2 * 3 + 1]; val p2z = px[i2 * 3 + 2]
            val iv0 = vx[i0]; val iv1 = vx[i1]; val iv2 = vx[i2]
            // 不按绕序剔除：统一用 Z-Buffer + 双面法线翻转，避免网格绕序差异造成缺面

            for (py in minY until maxY) {
                val fyPix = py + 0.5f
                val rowBase = py * outW
                for (pix in minX until maxX) {
                    val fxPix = pix + 0.5f
                    // 重心权重（边函数）
                    var w0 = (x1 - fxPix) * (y2 - fyPix) - (y1 - fyPix) * (x2 - fxPix)
                    var w1 = (x2 - fxPix) * (y0 - fyPix) - (y2 - fyPix) * (x0 - fxPix)
                    var w2 = (x0 - fxPix) * (y1 - fyPix) - (y0 - fyPix) * (x1 - fxPix)
                    if (flip) { w0 = -w0; w1 = -w1; w2 = -w2 }
                    if (w0 < 0f || w1 < 0f || w2 < 0f) continue
                    val a0 = w0 * iv0; val a1 = w1 * iv1; val a2 = w2 * iv2
                    val sum = a0 + a1 + a2
                    if (sum <= 1e-9f) continue
                    val iz = sum * invArea
                    val z = 1f / iz
                    val idx = rowBase + pix
                    if (z >= zbuf[idx]) continue
                    zbuf[idx] = z
                    val b0 = a0 / sum; val b1 = a1 / sum; val b2 = a2 / sum

                    // 插值法线与位置
                    var nx = nx0 * b0 + nx1 * b1 + nx2 * b2
                    var ny = ny0 * b0 + ny1 * b1 + ny2 * b2
                    var nz = nz0 * b0 + nz1 * b1 + nz2 * b2
                    val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                    nx /= nl; ny /= nl; nz /= nl
                    val pxw = p0x * b0 + p1x * b1 + p2x * b2
                    val pyw = p0y * b0 + p1y * b1 + p2y * b2
                    val pzw = p0z * b0 + p1z * b1 + p2z * b2
                    // 视线
                    var vdx = camX - pxw; var vdy = camY - pyw; var vdz = camZ - pzw
                    val vl = sqrt(vdx * vdx + vdy * vdy + vdz * vdz).coerceAtLeast(1e-5f)
                    vdx /= vl; vdy /= vl; vdz /= vl
                    // 双面兼容：法线背向镜头则翻转
                    val nv = nx * vdx + ny * vdy + nz * vdz
                    if (nv < 0f) { nx = -nx; ny = -ny; nz = -nz }
                    val ndv = abs(nv)

                    if (emissive > 0f) {
                        val r = mr * emissive; val g = mg * emissive; val b = mb * emissive
                        out[idx] = pack(r, g, b)
                        continue
                    }

                    // 漫反射光照
                    val d1 = max(0f, nx * LX + ny * LY + nz * LZ)
                    val d2 = max(0f, nx * LX2 + ny * LY2 + nz * LZ2)
                    val d3 = max(0f, nx * 0.16f + ny * 0.30f + nz * 0.94f)
                    val hemi = ny * 0.5f + 0.5f
                    val ambR = (0.16f + (0.60f - 0.16f) * hemi)
                    val ambG = (0.17f + (0.64f - 0.17f) * hemi)
                    val ambB = (0.19f + (0.72f - 0.19f) * hemi)
                    val diffLightR = ambR * 0.55f + 1.00f * d1 + 0.34f * d2 + 0.26f * d3
                    val diffLightG = ambG * 0.55f + 0.98f * d1 + 0.38f * d2 + 0.27f * d3
                    val diffLightB = ambB * 0.55f + 0.95f * d1 + 0.46f * d2 + 0.29f * d3

                    // 环境反射向量
                    val rl = 2f * ndv
                    val erx = rl * nx - vdx; val ery = rl * ny - vdy; val erz = rl * nz - vdz
                    // 程序化摄影棚环境：天空渐变 + 顶部柔光箱 + 两侧条形灯
                    var envR: Float; var envG: Float; var envB: Float
                    run {
                        val t = (ery * 0.5f + 0.5f).coerceIn(0f, 1f)
                        val s = t * t * (3f - 2f * t)
                        var br = 0.060f + (0.62f - 0.060f) * s
                        var bg = 0.066f + (0.69f - 0.066f) * s
                        var bb = 0.080f + (0.80f - 0.080f) * s
                        // 地平线柔光带（侧向玻璃/车身漆面可见）
                        val hz = 1f - ((ery - 0.10f) / 0.22f) * ((ery - 0.10f) / 0.22f)
                        if (hz > 0f && lightTheme) { br += hz * 0.18f; bg += hz * 0.20f; bb += hz * 0.24f }
                        // 顶部大柔光箱
                        val top = max(0f, ery) 
                        val box = top * top * top * top * top * top
                        br += box * 0.85f; bg += box * 0.88f; bb += box * 0.94f
                        // 主光条（左前上）
                        val strip1 = max(0f, erx * LX + ery * LY + erz * LZ)
                        val s1 = strip1 * strip1; val s1b = s1 * s1 * s1
                        br += s1b * 1.55f; bg += s1b * 1.55f; bb += s1b * 1.60f
                        // 补光条（右后上）
                        val strip2 = max(0f, erx * LX2 + ery * LY2 + erz * LZ2)
                        val s2 = strip2 * strip2; val s2b = s2 * s2 * s2
                        br += s2b * 0.80f; bg += s2b * 0.88f; bb += s2b * 1.05f
                        // 两侧摄影棚灯箱（让侧窗与侧面漆面有反射层次）
                        val sl1 = max(0f, erx * 0.82f + ery * 0.30f + erz * 0.48f)
                        val sl2 = max(0f, -erx * 0.78f + ery * 0.28f - erz * 0.56f)
                        val sl3 = max(0f, erx * 0.55f + ery * 0.42f - erz * 0.72f)
                        val side = sl1 * sl1 * sl1 * sl1 * 0.72f + sl2 * sl2 * sl2 * sl2 * 0.50f + sl3 * sl3 * sl3 * sl3 * 0.42f
                        br += side * 0.86f; bg += side * 0.92f; bb += side * 1.02f
                        // 正前方柔光板（提升前脸/引擎盖正视角的金属质感）
                        val sl4 = max(0f, erz * 0.94f + ery * 0.22f + erx * 0.18f)
                        val front = sl4 * sl4 * sl4 * sl4 * 0.62f
                        br += front * 0.92f; bg += front * 0.97f; bb += front * 1.06f
                        // 地面反射
                        val gnd = max(0f, -ery)
                        val g2 = gnd * gnd * gnd
                        val bgR2 = if (lightTheme) 0.80f else 0.35f
                        val bgG2 = if (lightTheme) 0.82f else 0.37f
                        val bgB2 = if (lightTheme) 0.86f else 0.44f
                        br += g2 * (bgR2 - br) * 0.55f; bg += g2 * (bgG2 - bg) * 0.55f; bb += g2 * (bgB2 - bb) * 0.55f
                        envR = br.coerceAtMost(1.18f); envG = bg.coerceAtMost(1.22f); envB = bb.coerceAtMost(1.34f)
                    }

                    // 高光（Blinn-Phong，两盏灯）
                    val h1x = LX + vdx; val h1y = LY + vdy; val h1z = LZ + vdz
                    val h1l = sqrt(h1x * h1x + h1y * h1y + h1z * h1z).coerceAtLeast(1e-5f)
                    val nh1 = max(0f, (nx * h1x + ny * h1y + nz * h1z) / h1l)
                    val h2x = LX2 + vdx; val h2y = LY2 + vdy; val h2z = LZ2 + vdz
                    val h2l = sqrt(h2x * h2x + h2y * h2y + h2z * h2z).coerceAtLeast(1e-5f)
                    val nh2 = max(0f, (nx * h2x + ny * h2y + nz * h2z) / h2l)
                    val fres = 0.04f + 0.96f * (1f - ndv).pow(5)

                    var r: Float; var g: Float; var b: Float
                    if (mi == M_GLASS) {
                        // 隐私玻璃：深色底 + 强环境反射（天空/柔光条）+ 锐利高光
                        val difK = 0.50f
                        val reflK = 0.46f + 0.36f * fres
                        val sp = nh1.pow(260f) * 1.25f + nh2.pow(120f) * 0.40f
                        r = mr * diffLightR * difK + envR * reflK * 0.68f + sp * 0.92f
                        g = mg * diffLightG * difK + envG * reflK * 0.78f + sp * 0.96f
                        b = mb * diffLightB * difK + envB * reflK * 0.94f + sp * 1.05f
                    } else if (metal > 0.05f) {
                        // 金属/漆面：漫反射减弱 + 环境反射着色 + 清漆高光
                        val difK = (1f - metal * 0.78f)
                        val difR = mr * diffLightR * difK
                        val difG = mg * diffLightG * difK
                        val difB = mb * diffLightB * difK
                        val reflK = tintEnv * (0.38f + 0.60f * fres + 0.32f * metal)
                        // 漆面反射带底色，金属饰件偏中性
                        val tr = mr * 0.55f + 0.45f * 0.82f
                        val tg = mg * 0.55f + 0.45f * 0.85f
                        val tb = mb * 0.55f + 0.45f * 0.90f
                        val sp1 = nh1.pow(110f) * 1.5f + nh1.pow(14f) * 0.20f
                        r = difR + envR * reflK * tr + sp1 * (0.55f + 0.45f * mr)
                        g = difG + envG * reflK * tg + sp1 * (0.55f + 0.45f * mg)
                        b = difB + envB * reflK * tb + sp1 * (0.55f + 0.45f * mb)
                        val sp2 = nh2.pow(80f) * glossK * 0.45f
                        r += sp2 * 0.85f; g += sp2 * 0.92f; b += sp2 * 1.05f
                    } else {
                        val gl = glossK
                        val difR = mr * diffLightR
                        val difG = mg * diffLightG
                        val difB = mb * diffLightB
                        val reflK = tintEnv * (0.06f + 0.90f * fres) * (0.25f + 0.75f * gl)
                        val spec1 = nh1.pow(160f) * (0.4f + 1.6f * gl) + nh1.pow(18f) * 0.10f * gl
                        val spec2 = nh2.pow(90f) * 0.35f * gl
                        r = difR + envR * reflK + spec1 + spec2 * 0.85f
                        g = difG + envG * reflK + spec1 + spec2 * 0.92f
                        b = difB + envB * reflK + spec1 + spec2 * 1.05f
                    }
                    // 电影感色调映射（柔和压高光，避免纯白死块）
                    r = r / (1f + r * 0.22f); g = g / (1f + g * 0.22f); b = b / (1f + b * 0.22f)
                    r = shoulder(r); g = shoulder(g); b = shoulder(b)
                    out[idx] = pack(r, g, b)
                }
            }
        }

        // 车灯辉光（带深度遮挡）
        if (glows.isNotEmpty()) {
            for (gl in glows) {
                val dx = gl.x - camX; val dy = gl.y - camY; val dz = gl.z - camZ
                val zc = dx * fx + dy * fy + dz * fz
                if (zc < 0.3f) continue
                val xc = dx * rx + dy * ry + dz * rz
                val yc = dx * ux + dy * uy + dz * uz
                val gx = cx + xc * focal / zc
                val gy = cy - yc * focal / zc
                val rad = gl.radius * (focal / zc) * 0.22f
                if (rad <= 0.5f) continue
                val x0 = max(0, floor(gx - rad).toInt()); val x1 = min(outW - 1, floor(gx + rad).toInt())
                val y0 = max(0, floor(gy - rad).toInt()); val y1 = min(outH - 1, floor(gy + rad).toInt())
                if (x0 > x1 || y0 > y1) continue
                for (py in y0..y1) for (pix in x0..x1) {
                    val ddx = pix + 0.5f - gx; val ddy = py + 0.5f - gy
                    val d2 = ddx * ddx + ddy * ddy
                    if (d2 > rad * rad) continue
                    val idx = py * outW + pix
                    // 仅当该像素深度接近灯面（未被车身遮挡）时叠加辉光
                    val zb = zbuf[idx]
                    if (zb < zc - 0.45f) continue
                    val k = (1f - sqrt(d2) / rad).coerceIn(0f, 1f)
                    val kk = k * k * 0.62f
                    val cur = out[idx]
                    val cr = ((cur ushr 16) and 255) / 255f
                    val cg = ((cur ushr 8) and 255) / 255f
                    val cb = (cur and 255) / 255f
                    val nr = (cr + gl.r * kk).coerceAtMost(1f)
                    val ng = (cg + gl.g * kk).coerceAtMost(1f)
                    val nb = (cb + gl.b * kk).coerceAtMost(1f)
                    out[idx] = pack(nr, ng, nb)
                }
            }
        }
        return out
    }

    /** 高光软肩：>0.86 的部分压缩到 0.85..0.96，避免大块纯白 */
    private fun shoulder(x: Float): Float {
        if (x <= 0.86f) return x
        return 0.86f + 0.10f * (1f - kotlin.math.exp(-(x - 0.86f) / 0.10f))
    }

    private fun pack(r: Float, g: Float, b: Float): Int {
        val cr = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val cg = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val cb = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (0xFF shl 24) or (cr shl 16) or (cg shl 8) or cb
    }
}
