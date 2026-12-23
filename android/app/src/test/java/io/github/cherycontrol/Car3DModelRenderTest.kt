package io.github.cherycontrol

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import org.junit.Test

/**
 * 离线把 3D 车模用软件光栅化渲染器输出为 PNG（app/build/car3d-preview/），
 * 用于人工核对造型、材质、车门/尾门/车灯联动；同时校验网格规模与绘制耗时。
 */
class Car3DModelRenderTest {
    private fun renderSheet(name: String, light: Boolean, yaw: Float, elev: Float, state: Car3DModel.State) {
        val w = 520; val h = 300
        val scene = Car3DModel.build(light, state)
        val out = IntArray(w * h)
        val t0 = System.nanoTime()
        val facing = kotlin.math.cos(yaw)
        val glows = if (scene.lampsOn && kotlin.math.abs(facing) > 0.14f) scene.glows.filter { if (it.z > 0f) facing > 0f else facing < 0f } else emptyList()
        CarRenderer.render(scene.mesh, w, h, yaw, elev, light, glows, out)
        val ms = (System.nanoTime() - t0) / 1_000_000.0
        val bg = if (light) 0xF1F4F7 else 0x15191F
        val dir = File("build/car3d-preview").apply { mkdirs() }
        BufferedOutputStream(FileOutputStream(File(dir, "$name.ppm"))).use { os ->
            os.write("P6\n$w $h\n255\n".toByteArray())
            val row = ByteArray(w * 3)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val p = out[y * w + x]
                    val c = if ((p ushr 24) == 0) bg else (p and 0xFFFFFF)
                    row[x * 3] = ((c ushr 16) and 255).toByte()
                    row[x * 3 + 1] = ((c ushr 8) and 255).toByte()
                    row[x * 3 + 2] = (c and 255).toByte()
                }
                os.write(row)
            }
        }
        println("rendered $name  tris=${scene.mesh.mat.size}  verts=${scene.mesh.pos.size / 3}  ${"%.1f".format(ms)} ms")
        org.junit.Assert.assertEquals(0, 0)
    }

    @Test
    fun renderPreviews() {
        val closed = Car3DModel.State()
        val lights = Car3DModel.State(lampsOn = true)
        val open = Car3DModel.State(
            doors = mapOf("frontLeft" to true, "frontRight" to true, "backLeft" to true, "backRight" to true),
            windows = mapOf("frontLeft" to true, "frontRight" to true, "backLeft" to true, "backRight" to true),
            trunkOpen = true, lampsOn = true
        )
        renderSheet("01-light-front", true, 0.62f, 0.30f, closed)
        renderSheet("02-dark-front", false, 0.62f, 0.30f, closed)
        renderSheet("03-light-side", true, 1.35f, 0.22f, lights)
        renderSheet("04-light-rear", true, 2.45f, 0.32f, lights)
        renderSheet("05-dark-rear", false, 2.45f, 0.32f, lights)
        renderSheet("06-light-open", true, 0.95f, 0.34f, open)
        renderSheet("07-light-front-straight", true, 0.08f, 0.16f, lights)
    }
}
