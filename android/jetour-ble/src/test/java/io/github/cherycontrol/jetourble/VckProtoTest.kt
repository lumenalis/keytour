package io.github.cherycontrol.jetourble

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 协议向量测试：仓库不包含真实抓包向量（可能含车辆密钥）。
 * 如需运行本组测试，请自行把合法取得的本地向量放到 `src/test/resources/vck_vectors.json`；
 * 缺少该文件时本组测试会被跳过，其余天气/分档/回执测试仍然照常运行。
 */
class VckProtoTest {
    private val vec: JSONObject by lazy {
        val stream = javaClass.getResourceAsStream("/vck_vectors.json")
            ?: error("缺少本地测试向量资源 vck_vectors.json（不入库、不打进 APK）")
        JSONObject(stream.bufferedReader().use { it.readText() })
    }

    private fun needVectors() {
        assumeTrue("未提供本地 vck_vectors.json，跳过协议向量测试", javaClass.getResource("/vck_vectors.json") != null)
    }

    private val vckKey get() = vec.getString("vckKey")
    private val df get() = vec.getString("df")
    private val eDF get() = vec.getString("eDF")
    private val vckinfo get() = vec.getString("vckinfoLocal")

    @Test fun localVckinfoBuilds() {
        needVectors()
        val vin = VckProto.parseIFrame(vec.getString("iFrame")).vin
        assertEquals(vckinfo, VckProto.buildLocalVckinfoHex(vin))
    }

    @Test fun parseIFrame() {
        needVectors()
        val info = VckProto.parseIFrame(vec.getString("iFrame"))
        // 只校验结构与向量文件一致，不写死任何采集样本的字面值
        assertTrue(Regex("[0-9a-f]{16}").matches(info.tRnd))
        assertTrue(info.seid.isNotBlank())
        assertTrue(info.vin.isNotBlank())
        if (vec.has("vin")) assertEquals(vec.getString("vin"), info.vin)
    }

    @Test fun aFrameMatchesCapture() {
        needVectors()
        val info = VckProto.parseIFrame(vec.getString("iFrame"))
        val built = VckProto.computeAFrame(vckKey, df, eDF, vckinfo, info.tRnd)
        assertEquals(vec.getString("aFrame"), built)
    }

    @Test fun sFrameMatchesCapture() {
        needVectors()
        val info = VckProto.parseIFrame(vec.getString("iFrame"))
        val sf = VckProto.buildSFrame(vckKey, info.tRnd, VckProto.hexAscii(info.seid), vec.getString("sRand32"))
        assertEquals(vec.getString("sFrame"), sf.frame)
        assertEquals(8, sf.rand8.length)
    }

    @Test fun sAckAndSessionDerivation() {
        needVectors()
        val info = VckProto.parseIFrame(vec.getString("iFrame"))
        val sack = VckProto.parseSAck(vckKey, vec.getString("sAck"))
        assertEquals(info.tRnd, sack.f1)
        assertTrue(Regex("[0-9a-f]{64}").matches(sack.f6))
        val rand32 = vec.getString("sRand32")
        val sess = VckProto.deriveSession(info.tRnd, rand32.substring(0, 8), rand32, sack.f6)
        assertTrue(sess.ssc.isNotBlank() && sess.sk.length == 64)
        if (vec.has("ssc")) assertEquals(vec.getString("ssc"), sess.ssc)
        if (vec.has("sk")) assertEquals(vec.getString("sk"), sess.sk)
    }

    @Test fun cFramesMatchCaptureAndAllCaptureDecrypts() {
        needVectors()
        val info = VckProto.parseIFrame(vec.getString("iFrame"))
        val sack = VckProto.parseSAck(vckKey, vec.getString("sAck"))
        val rand32 = vec.getString("sRand32")
        val sess = VckProto.deriveSession(info.tRnd, rand32.substring(0, 8), rand32, sack.f6)
        val outC = vec.getJSONArray("outC")
        val inC = vec.getJSONArray("inC")
        assertEquals(19, outC.length())
        assertEquals(19, inC.length())
        assertEquals(outC.getString(1), VckProto.buildCFrame(sess.sk, sess.ssc, 2, 1, 1))
        assertEquals(outC.getString(4), VckProto.buildCFrame(sess.sk, sess.ssc, 8, 2, 2))
        for (i in 0 until outC.length()) {
            val d = VckProto.decryptCAck(sess.sk, sess.ssc, i * 2, outC.getString(i))
            assertEquals(i * 2, d.g)
        }
        for (i in 0 until inC.length()) {
            val d = VckProto.decryptCAck(sess.sk, sess.ssc, i * 2 + 1, inC.getString(i))
            assertEquals(i * 2, d.g)
            assertEquals(100, d.status)
        }
    }

    @Test fun rssiZonesMatchOfficialDefaults() {
        assertEquals(2, VckProto.rssiToZone(-50.0))
        assertEquals(2, VckProto.rssiToZone(-54.0))
        assertEquals(3, VckProto.rssiToZone(-55.0))
        assertEquals(3, VckProto.rssiToZone(-64.9))
        assertEquals(1, VckProto.rssiToZone(-65.0))
        assertEquals(1, VckProto.rssiToZone(-70.0))
        assertEquals(1, VckProto.rssiToZone(-78.0))
        assertEquals(4, VckProto.rssiToZone(-78.1))
    }

    @Test fun receiptsAndPepsFrame() {
        val q1 = VckProto.parseReceipt("63081401000000000000")
        assertNotNull(q1); assertEquals(0x14, q1!!.cmd); assertTrue(q1.ok)
        val q2 = VckProto.parseReceipt("63081402000000000000")
        assertNotNull(q2); assertEquals(0x14, q2!!.cmd); assertFalse(q2.ok)
        val u = VckProto.parseReceipt("63080101000000000000")
        assertEquals(0x01, u!!.cmd); assertTrue(u.ok)
        val l = VckProto.parseReceipt("63080201000000000000")
        assertEquals(0x02, l!!.cmd); assertTrue(l.ok)
        assertEquals("4f020c03", VckProto.pepsFrame(3))
        assertEquals("4f020c02", VckProto.pepsFrame(2))
        assertEquals("4f020c01", VckProto.pepsFrame(1))
        assertEquals("4f020c04", VckProto.pepsFrame(4))
    }

    @Test fun pepsZoneDriveModeOverridesRssi() {
        // 官方分档：前 3 次固定 3，之后按 RSSI（-70 → 解锁区 1，-50 → 启动区 2）
        assertEquals(3, VckProto.pepsZone(1, -70.0))
        assertEquals(3, VckProto.pepsZone(3, -50.0))
        assertEquals(1, VckProto.pepsZone(4, -70.0))
        assertEquals(2, VckProto.pepsZone(4, -50.0))
        assertEquals(4, VckProto.pepsZone(20, -90.0))
        // 驾驶窗口：不论次数与 RSSI 固定启动区 2
        assertEquals(2, VckProto.pepsZone(1, -70.0, driveMode = true))
        assertEquals(2, VckProto.pepsZone(4, -70.0, driveMode = true))
        assertEquals(2, VckProto.pepsZone(99, -90.0, driveMode = true))
        assertEquals("4f020c02", VckProto.pepsFrame(VckProto.pepsZone(99, -90.0, true)))
    }

    private fun asciiHex(s: String): String =
        s.toByteArray(Charsets.US_ASCII).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun syntheticIFrame(field3: String): String {
        val body = "0a08" + "9fae00f46f81987f" +
            "1210" + asciiHex("20261222T214422Z") +
            field3 +
            "2211" + asciiHex("LVTDEMA1234567890") +
            "2a10" + asciiHex("0123456789abcdef") +
            "3206aabbccddeeff"
        val len = body.length / 2
        return "49" + "%02x".format(len) + body
    }

    @Test fun parseIFrameAcceptsModelSpecificLength() {
        // 普通车机 field3=0x04 → 负载 75B，帧头 494b；山海 L7 的 field3=0xffff3f → 负载 77B，帧头 494d；
        // 再长一点的 field3 → 负载 79B，帧头 494f：任意长度字节都应可解析
        val normal = syntheticIFrame("1804")
        val l7 = syntheticIFrame("18ffff3f")
        val longer = syntheticIFrame("18ffffffff0f")
        assertTrue(normal.startsWith("494b"))
        assertTrue(l7.startsWith("494d"))
        assertTrue(longer.startsWith("494f"))
        for (frame in listOf(normal, l7, longer)) {
            assertTrue(VckProto.frameComplete(frame))
            val info = VckProto.parseIFrame(frame)
            assertEquals("9fae00f46f81987f", info.tRnd)
            assertEquals("LVTDEMA1234567890", info.vin)
            assertEquals("0123456789abcdef", info.seid)
        }
    }

    @Test fun shortCStatusAndFrameChecks() {
        assertEquals(3, VckProto.parseShortCStatus("430103"))
        assertEquals(0, VckProto.parseShortCStatus("430100"))
        assertEquals(null, VckProto.parseShortCStatus("4310abcd"))
        assertTrue(VckProto.isShortCFrame("430103"))
        assertFalse(VckProto.isShortCFrame("4310000000000000000000000000000000"))
        assertFalse(VckProto.frameComplete("494b00"))
        assertTrue(VckProto.frameComplete("590100"))
        // A 应答按 payload 取状态字节，不依赖总长度
        assertEquals(0, VckProto.parseAStatus("410100"))
        assertEquals(1, VckProto.parseAStatus("410101"))
        assertEquals(0, VckProto.parseAStatus("410100aabb"))
        // L9 实测失败帧：A 认证被车端拒绝 0x0e，且同样按 payload 取状态字节、不依赖总长度
        assertEquals(0x0e, VckProto.parseAStatus("41010e"))
        assertEquals(0x0e, VckProto.parseAStatus("41040e445566"))
        // C 应答只认命令首字节 43 与 16 字节密文，长度字节不写死
        val sk = "00".repeat(32)
        val ssc = "11".repeat(16)
        val c = VckProto.buildCFrame(sk, ssc, 2, 100, 3)
        val ack = VckProto.decryptCAck(sk, ssc, 2, "43ee" + c.substring(4))
        assertEquals(100, ack.status)
    }
}
