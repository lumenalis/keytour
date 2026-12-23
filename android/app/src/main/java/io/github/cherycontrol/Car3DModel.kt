package io.github.cherycontrol

/**
 * 首页 3D 车模的纯 Kotlin 几何模型（不依赖 Android 图形 API，可在 JVM 单测中离线渲染校验）。
 * 车头朝 +Z，车宽沿 X，车高沿 Y；单位约等于米。
 */
object Car3DModel {
    data class V3(val x: Float, val y: Float, val z: Float)
    data class Face(val pts: List<V3>, val color: Int, val emissive: Boolean = false)
    data class State(
        val doors: Map<String, Boolean> = emptyMap(),
        val windows: Map<String, Boolean> = emptyMap(),
        val trunkOpen: Boolean = false,
        val lampsOn: Boolean = false
    )
    data class Scene(
        val faces: List<Face>,
        val headGlowPts: List<V3>,
        val tailGlowPts: List<V3>,
        val lampsOn: Boolean
    )

    private const val BODY_LIGHT = 0xFF2E3946.toInt()
    private const val BODY_DARK_THEME = 0xFF232B35.toInt()
    private const val BODY_DARK = 0xFF171D24.toInt()
    private const val TRIM = 0xFF0D1116.toInt()
    private const val GLASS = 0xCC152431.toInt()
    private const val TIRE = 0xFF0B0E11.toInt()
    private const val RIM = 0xFF4E5865.toInt()
    private const val RIM_DARK = 0xFF222931.toInt()
    private const val RIM_LIGHT = 0xFF758291.toInt()
    private const val SEAT = 0xFF2A3039.toInt()
    private const val LAMP_OFF = 0xFF93A2B1.toInt()
    private const val LAMP_ON = 0xFFFFF3D4.toInt()
    private const val TAIL_OFF = 0xFF78161F.toInt()
    private const val TAIL_ON = 0xFFFF3B30.toInt()

    fun build(lightTheme: Boolean, state: State): Scene {
        val body = if (lightTheme) BODY_LIGHT else BODY_DARK_THEME
        val faces = ArrayList<Face>()
        var headGlowPts: List<V3> = emptyList()
        var tailGlowPts: List<V3> = emptyList()
        val lampsOn = state.lampsOn

        fun addFace(pts: List<V3>, color: Int, emissive: Boolean = false) {
            faces.add(Face(pts, color, emissive))
        }
        fun addQuad(a: V3, b: V3, c: V3, d: V3, color: Int, emissive: Boolean = false) {
            addFace(listOf(a, b, c, d), color, emissive)
        }
        fun addBox(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, color: Int, emissive: Boolean = false) {
            val a = V3(x0, y0, z0); val b = V3(x1, y0, z0); val c = V3(x1, y1, z0); val d = V3(x0, y1, z0)
            val e = V3(x0, y0, z1); val f = V3(x1, y0, z1); val g = V3(x1, y1, z1); val h = V3(x0, y1, z1)
            addQuad(a, b, c, d, color, emissive)
            addQuad(e, f, g, h, color, emissive)
            addQuad(a, b, f, e, color, emissive)
            addQuad(d, c, g, h, color, emissive)
            addQuad(a, d, h, e, color, emissive)
            addQuad(b, c, g, f, color, emissive)
        }
        fun roofY(z: Float): Float {
            val t = ((0.34f - z) / (0.34f + 1.90f)).coerceIn(0f, 1f)
            return 1.70f + t * 0.03f
        }

        // 车身主体（沿车长放样的多边形截面）
        val rings = listOf(
            floatArrayOf(-2.26f, 0.80f, 0.61f, 1.05f),
            floatArrayOf(-2.06f, 0.93f, 0.48f, 1.12f),
            floatArrayOf(-1.05f, 0.96f, 0.44f, 1.10f),
            floatArrayOf(0.80f, 0.96f, 0.44f, 1.05f),
            floatArrayOf(1.92f, 0.93f, 0.48f, 0.96f),
            floatArrayOf(2.26f, 0.83f, 0.59f, 0.87f)
        )
        fun ringPoints(r: FloatArray): List<V3> {
            val z = r[0]; val w = r[1]; val yb = r[2]; val yt = r[3]
            return listOf(V3(-w, yb, z), V3(w, yb, z), V3(w, yt, z), V3(-w, yt, z))
        }
        for (i in 0 until rings.size - 1) {
            val a = ringPoints(rings[i]); val b = ringPoints(rings[i + 1])
            addQuad(a[0], a[1], b[1], b[0], BODY_DARK)
            addQuad(a[3], a[2], b[2], b[3], body)
            addQuad(a[0], b[0], b[3], a[3], body)
            addQuad(a[1], b[1], b[2], a[2], body)
        }
        val rearRing = ringPoints(rings.first()); addQuad(rearRing[0], rearRing[1], rearRing[2], rearRing[3], BODY_DARK)
        val frontRing = ringPoints(rings.last()); addQuad(frontRing[0], frontRing[1], frontRing[2], frontRing[3], body)

        // 车轮
        fun addWheel(cx: Float, cy: Float, cz: Float, side: Int, r: Float) {
            val outerX = cx + side * 0.16f
            val innerX = cx - side * 0.14f
            val n = 18
            val outer = ArrayList<V3>(n); val inner = ArrayList<V3>(n)
            for (i in 0 until n) {
                val a = (i.toFloat() / n) * (2.0 * Math.PI).toFloat()
                val y = cy + kotlin.math.sin(a) * r; val z = cz + kotlin.math.cos(a) * r
                outer.add(V3(outerX, y, z)); inner.add(V3(innerX, y, z))
            }
            for (i in 0 until n) {
                val j = (i + 1) % n
                addFace(listOf(outer[i], outer[j], inner[j], inner[i]), TIRE)
            }
            addFace(outer, TIRE)
            val rimR = r * 0.62f
            val rimX = outerX + side * 0.012f
            fun disc(x: Float, radius: Float, color: Int) {
                val pts = ArrayList<V3>(n)
                for (i in 0 until n) {
                    val a = (i.toFloat() / n) * (2.0 * Math.PI).toFloat()
                    pts.add(V3(x, cy + kotlin.math.sin(a) * radius, cz + kotlin.math.cos(a) * radius))
                }
                addFace(pts, color)
            }
            disc(rimX, rimR, RIM_DARK)
            disc(rimX + side * 0.004f, rimR * 0.86f, RIM)
            disc(rimX + side * 0.008f, r * 0.16f, RIM_DARK)
            for (k in 0 until 5) {
                val a = (k.toFloat() / 5f) * (2.0 * Math.PI).toFloat() + 0.35f
                val dirY = kotlin.math.sin(a); val dirZ = kotlin.math.cos(a)
                val perpY = kotlin.math.cos(a); val perpZ = -kotlin.math.sin(a)
                val w = r * 0.085f
                val r0 = r * 0.16f; val r1 = rimR * 0.88f
                val x = rimX + side * 0.010f
                val p1 = V3(x, cy + dirY * r0 + perpY * w, cz + dirZ * r0 + perpZ * w)
                val p2 = V3(x, cy + dirY * r0 - perpY * w, cz + dirZ * r0 - perpZ * w)
                val p3 = V3(x, cy + dirY * r1 - perpY * w * 0.8f, cz + dirZ * r1 - perpZ * w * 0.8f)
                val p4 = V3(x, cy + dirY * r1 + perpY * w * 0.8f, cz + dirZ * r1 + perpZ * w * 0.8f)
                addFace(listOf(p1, p2, p3, p4), RIM_LIGHT)
            }
        }
        addWheel(-0.80f, 0.42f, 1.42f, -1, 0.40f)
        addWheel(0.80f, 0.42f, 1.42f, 1, 0.40f)
        addWheel(-0.80f, 0.42f, -1.42f, -1, 0.40f)
        addWheel(0.80f, 0.42f, -1.42f, 1, 0.40f)

        // 座舱与车顶
        addQuad(V3(-0.80f, 1.70f, 0.34f), V3(0.80f, 1.70f, 0.34f), V3(0.83f, 1.73f, -1.90f), V3(-0.83f, 1.73f, -1.90f), body)
        addQuad(V3(-0.80f, 1.685f, 0.34f), V3(0.80f, 1.685f, 0.34f), V3(0.83f, 1.715f, -1.90f), V3(-0.83f, 1.715f, -1.90f), TRIM)
        addQuad(V3(-0.845f, 1.075f, 0.89f), V3(0.845f, 1.075f, 0.89f), V3(0.775f, 1.675f, 0.37f), V3(-0.775f, 1.675f, 0.37f), GLASS)
        addQuad(V3(-0.775f, 1.675f, 0.37f), V3(0.775f, 1.675f, 0.37f), V3(0.80f, 1.705f, 0.34f), V3(-0.80f, 1.705f, 0.34f), BODY_DARK)
        for (side in listOf(-1, 1)) {
            addQuad(
                V3(side * 0.885f, 1.065f, 0.90f), V3(side * 0.795f, 1.075f, 0.89f),
                V3(side * 0.725f, 1.675f, 0.37f), V3(side * 0.815f, 1.70f, 0.35f), body
            )
        }
        for (side in listOf(-1, 1)) {
            addQuad(
                V3(side * 0.930f, 1.100f, -1.52f), V3(side * 0.930f, 1.100f, -1.86f),
                V3(side * 0.805f, 1.725f, -1.88f), V3(side * 0.805f, 1.705f, -1.54f), GLASS
            )
            addQuad(
                V3(side * 0.935f, 1.100f, -1.86f), V3(side * 0.935f, 1.100f, -2.16f),
                V3(side * 0.790f, 1.700f, -2.04f), V3(side * 0.805f, 1.715f, -1.88f), body
            )
        }

        // 四门（含玻璃、门把手；按车况开启）
        fun addDoor(side: Int, zFront: Float, zRear: Float, hingeZ: Float, open: Boolean, glassDown: Boolean) {
            val angle = if (open) Math.toRadians(58.0).toFloat() else 0f
            val c = kotlin.math.cos(angle); val s = kotlin.math.sin(angle)
            fun t(p: V3): V3 {
                if (angle == 0f) return p
                val localX = (p.x - side * 0.93f) * side
                val dz = p.z - hingeZ
                val rx = localX * c - dz * s
                val rz = localX * s + dz * c
                return V3(side * (0.93f + rx), p.y, hingeZ + rz)
            }
            val xo = side * 0.965f; val xi = side * 0.920f
            val y0 = 0.44f; val y1 = 1.085f
            addFace(listOf(t(V3(xo, y0, zFront)), t(V3(xo, y0, zRear)), t(V3(xo, y1, zRear)), t(V3(xo, y1, zFront))), body)
            addFace(listOf(t(V3(xi, y0, zFront)), t(V3(xi, y0, zRear)), t(V3(xi, y1, zRear)), t(V3(xi, y1, zFront))), BODY_DARK)
            addFace(listOf(t(V3(xo, y0, zFront)), t(V3(xi, y0, zFront)), t(V3(xi, y0, zRear)), t(V3(xo, y0, zRear))), TRIM)
            addFace(listOf(t(V3(xo, y1, zFront)), t(V3(xi, y1, zFront)), t(V3(xi, y1, zRear)), t(V3(xo, y1, zRear))), BODY_DARK)
            addFace(listOf(t(V3(xo, y0, zFront)), t(V3(xi, y0, zFront)), t(V3(xi, y1, zFront)), t(V3(xo, y1, zFront))), BODY_DARK)
            addFace(listOf(t(V3(xo, y0, zRear)), t(V3(xi, y0, zRear)), t(V3(xi, y1, zRear)), t(V3(xo, y1, zRear))), BODY_DARK)

            val zf = zFront - 0.05f; val zr = zRear + 0.05f
            val drop = if (glassDown) 0.46f else 0f
            val yTopF = maxOf(roofY(zf) - drop, 1.105f)
            val yTopR = maxOf(roofY(zr) - drop, 1.105f)
            if (yTopF > 1.115f || yTopR > 1.115f) {
                addFace(listOf(
                    t(V3(side * 0.925f, 1.095f, zf)), t(V3(side * 0.925f, 1.095f, zr)),
                    t(V3(side * 0.800f, yTopR, zr)), t(V3(side * 0.800f, yTopF, zf))
                ), GLASS)
            }
            addFace(listOf(
                t(V3(side * 0.932f, y1, zFront)), t(V3(side * 0.932f, y1, zFront - 0.06f)),
                t(V3(side * 0.805f, roofY(zFront - 0.06f), zFront - 0.06f)), t(V3(side * 0.805f, roofY(zFront), zFront))
            ), BODY_DARK)
            addFace(listOf(
                t(V3(side * 0.985f, 0.975f, zRear + 0.18f)), t(V3(side * 0.985f, 0.975f, zRear + 0.34f)),
                t(V3(side * 0.985f, 1.02f, zRear + 0.34f)), t(V3(side * 0.985f, 1.02f, zRear + 0.18f))
            ), 0xFF3A4552.toInt())
        }
        for (side in listOf(-1, 1)) {
            val frontKey = if (side < 0) "frontLeft" else "frontRight"
            val rearKey = if (side < 0) "backLeft" else "backRight"
            addDoor(side, 0.84f, -0.285f, 0.84f, state.doors[frontKey] == true, state.windows[frontKey] == true)
            addDoor(side, -0.285f, -1.50f, -0.285f, state.doors[rearKey] == true, state.windows[rearKey] == true)
        }

        // 尾门（含后挡风玻璃，可上掀）
        val trunkAngle = if (state.trunkOpen) Math.toRadians(52.0).toFloat() else 0f
        val hingeY = 1.735f; val hingeZ = -1.90f
        val tailTransform: (V3) -> V3 = { v ->
            if (trunkAngle == 0f) v else {
                val yr = v.y - hingeY; val zr = v.z - hingeZ
                val c = kotlin.math.cos(trunkAngle); val s = kotlin.math.sin(trunkAngle)
                V3(v.x, hingeY + yr * c - zr * s, hingeZ + yr * s + zr * c)
            }
        }
        fun tailFace(pts: List<V3>, color: Int) = addFace(pts.map(tailTransform), color)
        tailFace(listOf(V3(-0.825f, 1.11f, -2.17f), V3(0.825f, 1.11f, -2.17f), V3(0.775f, 1.70f, -1.91f), V3(-0.775f, 1.70f, -1.91f)), GLASS)
        tailFace(listOf(V3(-0.88f, 1.05f, -2.18f), V3(0.88f, 1.05f, -2.18f), V3(0.86f, 1.12f, -2.17f), V3(-0.86f, 1.12f, -2.17f)), body)
        tailFace(listOf(V3(-0.90f, 1.08f, -2.16f), V3(-0.825f, 1.11f, -2.17f), V3(-0.775f, 1.70f, -1.91f), V3(-0.86f, 1.71f, -1.90f)), body)
        tailFace(listOf(V3(0.90f, 1.08f, -2.16f), V3(0.825f, 1.11f, -2.17f), V3(0.775f, 1.70f, -1.91f), V3(0.86f, 1.71f, -1.90f)), body)
        addBox(-0.82f, 0.82f, 1.71f, 1.765f, -2.00f, -1.86f, BODY_DARK)

        // 车顶行李架与横杆
        for (side in listOf(-1, 1)) {
            val x0 = minOf(side * 0.64f, side * 0.72f); val x1 = maxOf(side * 0.64f, side * 0.72f)
            addBox(x0, x1, 1.73f, 1.79f, -1.50f, 0.02f, 0xFF3C4755.toInt())
        }
        addBox(-0.71f, 0.71f, 1.79f, 1.82f, -1.18f, -1.10f, 0xFF3C4755.toInt())
        addBox(-0.71f, 0.71f, 1.79f, 1.82f, -0.28f, -0.20f, 0xFF3C4755.toInt())

        // 车内 / 座椅 / 仪表台 / 后备箱
        addBox(-0.80f, 0.80f, 0.44f, 0.61f, -1.72f, 0.72f, 0xFF14191F.toInt())
        addBox(-0.82f, 0.82f, 0.94f, 1.12f, 0.58f, 0.90f, 0xFF171C23.toInt())
        for (sx in listOf(-0.38f, 0.38f)) {
            addBox(sx - 0.25f, sx + 0.25f, 0.62f, 0.90f, -0.05f, 0.45f, SEAT)
            addBox(sx - 0.24f, sx + 0.24f, 0.88f, 1.48f, -0.20f, -0.05f, SEAT)
            addBox(sx - 0.13f, sx + 0.13f, 1.46f, 1.62f, -0.20f, -0.08f, 0xFF1F242C.toInt())
        }
        addBox(-0.72f, 0.72f, 0.62f, 0.90f, -1.30f, -0.62f, SEAT)
        addBox(-0.72f, 0.72f, 0.88f, 1.46f, -1.44f, -1.30f, SEAT)
        addBox(-0.74f, 0.74f, 0.84f, 0.98f, -2.10f, -1.44f, 0xFF1B2027.toInt())

        // 后视镜
        for (side in listOf(-1, 1)) {
            addBox(minOf(side * 0.98f, side * 1.10f), maxOf(side * 0.98f, side * 1.10f), 1.13f, 1.22f, 0.52f, 0.62f, body)
            addBox(minOf(side * 0.92f, side * 1.00f), maxOf(side * 0.92f, side * 1.00f), 1.11f, 1.17f, 0.55f, 0.61f, TRIM)
        }

        // 前脸：格栅 / 大灯 / DRL / 雾灯 / 牌照 / 下护板
        addQuad(V3(-0.44f, 0.70f, 2.272f), V3(0.44f, 0.70f, 2.272f), V3(0.44f, 0.86f, 2.272f), V3(-0.44f, 0.86f, 2.272f), 0xFF0B0F14.toInt())
        for (k in 0..2) {
            val gy = 0.735f + k * 0.042f
            addQuad(V3(-0.41f, gy, 2.275f), V3(0.41f, gy, 2.275f), V3(0.41f, gy + 0.014f, 2.275f), V3(-0.41f, gy + 0.014f, 2.275f), 0xFF2C3642.toInt())
        }
        val headPts = ArrayList<V3>()
        for (side in listOf(-1, 1)) {
            addQuad(V3(side * 0.47f, 0.74f, 2.272f), V3(side * 0.68f, 0.74f, 2.272f), V3(side * 0.68f, 0.86f, 2.272f), V3(side * 0.47f, 0.86f, 2.272f), if (lampsOn) LAMP_ON else LAMP_OFF, lampsOn)
            addQuad(V3(side * 0.56f, 0.76f, 2.275f), V3(side * 0.70f, 0.76f, 2.275f), V3(side * 0.70f, 0.84f, 2.275f), V3(side * 0.56f, 0.84f, 2.275f), if (lampsOn) 0xFFFFFFFF.toInt() else 0xFF5E6A78.toInt(), lampsOn)
            addQuad(V3(side * 0.47f, 0.695f, 2.273f), V3(side * 0.79f, 0.695f, 2.273f), V3(side * 0.79f, 0.735f, 2.273f), V3(side * 0.47f, 0.735f, 2.273f), if (lampsOn) 0xFFEAF4FF.toInt() else 0xFF5F6C79.toInt(), lampsOn)
            addQuad(V3(side * 0.59f, 0.595f, 2.273f), V3(side * 0.70f, 0.595f, 2.273f), V3(side * 0.70f, 0.655f, 2.273f), V3(side * 0.59f, 0.655f, 2.273f), if (lampsOn) 0xFFFFF1CC.toInt() else 0xFF4A5561.toInt(), lampsOn)
            if (lampsOn) headPts.add(V3(side * 0.63f, 0.80f, 2.30f))
        }
        headGlowPts = headPts
        addQuad(V3(-0.55f, 0.585f, 2.274f), V3(0.55f, 0.585f, 2.274f), V3(0.55f, 0.635f, 2.274f), V3(-0.55f, 0.635f, 2.274f), 0xFF77828D.toInt())
        addQuad(V3(-0.21f, 0.64f, 2.276f), V3(0.21f, 0.64f, 2.276f), V3(0.21f, 0.72f, 2.276f), V3(-0.21f, 0.72f, 2.276f), 0xFFD3DBE2.toInt())

        // 车尾：尾灯 / 牌照 / 下护板
        val tailPts = ArrayList<V3>()
        for (side in listOf(-1, 1)) {
            addQuad(V3(side * 0.59f, 0.83f, -2.272f), V3(side * 0.80f, 0.83f, -2.272f), V3(side * 0.80f, 1.00f, -2.272f), V3(side * 0.59f, 1.00f, -2.272f), if (lampsOn) TAIL_ON else TAIL_OFF, lampsOn)
            addQuad(V3(side * 0.63f, 0.86f, -2.274f), V3(side * 0.68f, 0.86f, -2.274f), V3(side * 0.68f, 1.02f, -2.274f), V3(side * 0.63f, 1.02f, -2.274f), if (lampsOn) 0xFFFFB4AE.toInt() else 0xFF5C1017.toInt(), lampsOn)
            if (lampsOn) tailPts.add(V3(side * 0.70f, 0.92f, -2.30f))
        }
        tailGlowPts = tailPts
        addQuad(V3(-0.60f, 0.555f, -2.273f), V3(0.60f, 0.555f, -2.273f), V3(0.60f, 0.625f, -2.273f), V3(-0.60f, 0.625f, -2.273f), 0xFF707B87.toInt())
        addQuad(V3(-0.22f, 0.68f, -2.275f), V3(0.22f, 0.68f, -2.275f), V3(0.22f, 0.80f, -2.275f), V3(-0.22f, 0.80f, -2.275f), 0xFFCFD7DF.toInt())

        return Scene(faces, headGlowPts, tailGlowPts, lampsOn)
    }
}
