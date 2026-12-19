package io.github.cherycontrol.jetourble

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 捷途部分车型（Lion/vck 通道）BLE 数字钥匙协议。
 *
 * 依据公开渠道的协议分析与互操作研究实现；所有运算均为纯函数，仓库不包含任何真实车辆的抓包或密钥。
 * 全部为纯 JVM 字节运算（AES-256-CBC / SHA-256 / protobuf 子集），可单测。
 */
object VckProto {
    const val CMD_H = "4802fefd"
    const val CMD_Y = "5903590000"
    const val CMD_I = "4903490000"

    const val ZONE_LOCK_OR_START_PE = 1  // PE 解锁区
    const val ZONE_START_PS = 2          // PS 启动区
    const val ZONE_PSPE = 3              // PSPE 解锁+启动区
    const val ZONE_FAR = 4               // 远

    private val ZERO_IV = ByteArray(16)
    private val random = SecureRandom()

    data class IFrame(val tRnd: String, val seid: String, val vin: String, val sn: String)
    data class SFrame(val frame: String, val rand8: String, val rand32: String)
    data class SAck(val f1: String, val f2: String, val f3: String, val f4: String, val f6: String, val plain: String)
    data class Session(val ssc: String, val sk: String)
    data class CAck(val g: Int, val status: Int, val raw: String)
    data class Receipt(val cmd: Int, val status: Int) { val ok: Boolean get() = status == 0x01 }

    data class KeyMaterial(
        val vckKeyHex: String,
        val dfHex: String,
        val eDFHex: String,
        val vckinfoHex: String,
        val vin: String = ""
    )

    // ---------- 基础转换 ----------

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filterNot { it.isWhitespace() }.let { if (it.length % 2 == 1) "0$it" else it }
        require(clean.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) { "非法十六进制" }
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    fun bytesToHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            sb.append("0123456789abcdef"[v ushr 4]).append("0123456789abcdef"[v and 0x0f])
        }
        return sb.toString()
    }

    fun ascii(s: String): ByteArray = s.toByteArray(Charsets.US_ASCII)

    fun hexAscii(s: String): String = bytesToHex(ascii(s))

    fun concat(vararg parts: ByteArray): ByteArray {
        var total = 0
        for (p in parts) total += p.size
        val out = ByteArray(total)
        var pos = 0
        for (p in parts) {
            System.arraycopy(p, 0, out, pos, p.size)
            pos += p.size
        }
        return out
    }

    private fun randomDigits(n: Int): String {
        val sb = StringBuilder(n)
        repeat(n) { sb.append(random.nextInt(10)) }
        return sb.toString()
    }

    private fun le32(n: Int): ByteArray = byteArrayOf(
        (n and 0xff).toByte(),
        ((n ushr 8) and 0xff).toByte(),
        ((n ushr 16) and 0xff).toByte(),
        ((n ushr 24) and 0xff).toByte()
    )

    // ---------- protobuf 子集 ----------

    private fun varint(n: Int): ByteArray {
        var v = n
        val out = ArrayList<Byte>()
        while (true) {
            val b = v and 0x7f
            v = v ushr 7
            if (v != 0) out.add((b or 0x80).toByte()) else {
                out.add(b.toByte())
                return out.toByteArray()
            }
        }
    }

    private fun pbVar(no: Int, value: Int): ByteArray = concat(varint((no shl 3) or 0), varint(value))

    private fun pbLen(no: Int, data: ByteArray): ByteArray =
        concat(varint((no shl 3) or 2), varint(data.size), data)

    /** 解析 protobuf 子集；varint 字段为 Long，length-delimited 字段为 ByteArray；遇 0 字节（补零）停止。 */
    fun pbParse(u8: ByteArray): Map<Int, Any> {
        val out = HashMap<Int, Any>()
        var i = 0
        fun rd(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                if (i >= u8.size) throw IllegalArgumentException("pb 越界")
                val c = u8[i++].toInt() and 0xff
                result = result or ((c and 0x7f).toLong() shl shift)
                shift += 7
                if (c and 0x80 == 0) return result
            }
        }
        while (i < u8.size) {
            if (u8[i].toInt() == 0) break
            val tag = rd().toInt()
            val no = tag ushr 3
            val wt = tag and 7
            when (wt) {
                0 -> out[no] = rd()
                2 -> {
                    val ln = rd().toInt()
                    if (ln < 0 || i + ln > u8.size) throw IllegalArgumentException("pb 长度越界")
                    out[no] = u8.copyOfRange(i, i + ln)
                    i += ln
                }
                else -> throw IllegalArgumentException("pb 不支持 wire $wt")
            }
        }
        return out
    }

    // ---------- 密码学 ----------

    private fun aesCbc(encrypt: Boolean, key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        require(key.size == 32) { "vckKey/SK 必须为 32 字节" }
        require(iv.size == 16) { "IV 必须为 16 字节" }
        require(data.isNotEmpty() && data.size % 16 == 0) { "数据长度必须是 16 的倍数: ${data.size}" }
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(
            if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec(iv)
        )
        return cipher.doFinal(data)
    }

    fun sha256(vararg parts: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        for (p in parts) md.update(p)
        return md.digest()
    }

    fun deriveVckKey(skHex: String, vckHex: String): String =
        bytesToHex(aesCbc(false, hexToBytes(skHex), ZERO_IV, hexToBytes(vckHex)))

    fun dfOfCloudVckinfo(cloudVckinfoHex: String): String =
        bytesToHex(sha256(hexToBytes(cloudVckinfoHex)))

    /** 本地重拼的 A 帧 field5（45B）：1="0" 2=VIN 3="0" 4/5=固定时间窗 6=8 */
    fun buildLocalVckinfoHex(vin: String): String {
        val body = concat(
            pbLen(1, ascii("0")),
            pbLen(2, ascii(vin)),
            pbLen(3, ascii("0")),
            pbLen(4, ascii("20000101T000000")),
            pbLen(5, ascii("20370101T000000")),
            pbVar(6, 8)
        )
        return bytesToHex(body)
    }

    /** 由云端离线钥匙（sk/vck/eDF/云端 vckinfo 89B）+ VIN 派生 App 使用材料。 */
    fun deriveKeyMaterial(skHex: String, vckHex: String, eDFHex: String, cloudVckinfoHex: String, vin: String): KeyMaterial =
        KeyMaterial(
            vckKeyHex = deriveVckKey(skHex, vckHex),
            dfHex = dfOfCloudVckinfo(cloudVckinfoHex),
            eDFHex = eDFHex,
            vckinfoHex = buildLocalVckinfoHex(vin),
            vin = vin
        )

    // ---------- 帧构造 / 解析 ----------

    fun parseIFrame(hex: String): IFrame {
        val h = hex.lowercase().trim()
        require(h.startsWith("494b")) { "不是 I 响应: ${h.take(8)}" }
        val d = pbParse(hexToBytes(h.substring(4)))
        val tRnd = (d[1] as? ByteArray)?.let(::bytesToHex) ?: ""
        val seid = (d[5] as? ByteArray)?.toString(Charsets.US_ASCII) ?: ""
        val vin = (d[4] as? ByteArray)?.toString(Charsets.US_ASCII) ?: ""
        val sn = (d[6] as? ByteArray)?.let(::bytesToHex) ?: ""
        return IFrame(tRnd, seid, vin, sn)
    }

    /** 由车端当次 tRnd 现算 A 帧：0x41 + len + protobuf。 */
    fun computeAFrame(vckKeyHex: String, dfHex: String, eDFHex: String, vckinfoHex: String, tRndHex: String): String {
        val block = ByteArray(16)
        val trnd = hexToBytes(tRndHex)
        require(trnd.size == 8) { "tRnd 必须是 8 字节" }
        System.arraycopy(trnd, 0, block, 0, 8)
        val ack = aesCbc(true, hexToBytes(vckKeyHex), ZERO_IV, block)
        val body = concat(
            byteArrayOf(0x08, 0x01),
            pbLen(2, hexToBytes(dfHex)),
            pbLen(3, hexToBytes(eDFHex)),
            pbLen(4, ack),
            pbLen(5, hexToBytes(vckinfoHex))
        )
        return bytesToHex(concat(byteArrayOf(0x41, (body.size and 0xff).toByte()), body))
    }

    fun computeAFrame(mat: KeyMaterial, tRndHex: String): String =
        computeAFrame(mat.vckKeyHex, mat.dfHex, mat.eDFHex, mat.vckinfoHex, tRndHex)

    /** 现造 S 帧：S_ORG 明文补齐 128B，AES-256-CBC(vckKey, IV=0)，前缀 53 80。 */
    fun buildSFrame(vckKeyHex: String, tRndHex: String, seidHex: String, fixedRand32: String? = null): SFrame {
        val r32 = fixedRand32 ?: randomDigits(32)
        require(r32.length == 32) { "rand32 必须 32 位" }
        val r8 = r32.substring(0, 8)
        val body = concat(
            pbLen(1, hexToBytes(tRndHex)),
            pbLen(2, hexToBytes(seidHex)),
            pbLen(3, ascii(r8)),
            pbLen(4, ascii("00000000")),
            pbLen(5, ascii(r32)),
            pbLen(6, ascii(r32))
        )
        require(body.size <= 128) { "S 明文超长: ${body.size}" }
        val pt = ByteArray(128)
        System.arraycopy(body, 0, pt, 0, body.size)
        val ct = aesCbc(true, hexToBytes(vckKeyHex), ZERO_IV, pt)
        return SFrame("5380" + bytesToHex(ct), r8, r32)
    }

    /** 解析 S_Ack（5360 + 96B 密文），取 f1~f6（hex）。 */
    fun parseSAck(vckKeyHex: String, ackHex: String): SAck {
        val h = ackHex.lowercase().trim()
        require(h.startsWith("5360")) { "不是 S_Ack: ${h.take(8)}" }
        val ct = hexToBytes(h.substring(4))
        require(ct.size == 96) { "S_Ack 密文长度异常: ${ct.size}" }
        val pt = aesCbc(false, hexToBytes(vckKeyHex), ZERO_IV, ct)
        val d = pbParse(pt)
        fun f(no: Int) = (d[no] as? ByteArray)?.let(::bytesToHex) ?: ""
        return SAck(f(1), f(2), f(3), f(4), f(6), bytesToHex(pt))
    }

    /** SSC = rand8(ASCII 8B) || tRnd(8B)；SK = SHA256(f6(32B) || rand32(ASCII 32B) || 00000001)。 */
    fun deriveSession(tRndHex: String, rand8: String, rand32: String, sackF6Hex: String): Session {
        val ssc = concat(ascii(rand8), hexToBytes(tRndHex))
        val sk = sha256(hexToBytes(sackF6Hex), ascii(rand32), byteArrayOf(0, 0, 0, 1))
        return Session(bytesToHex(ssc), bytesToHex(sk))
    }

    /** C 帧：AES-256-CBC(SK, iv=SHA256(LE32(g)||SSC)[:16], COMMAND_ORG 补零 16B)。 */
    fun buildCFrame(skHex: String, sscHex: String, g: Int, cmd1: Int, cmd2: Int): String {
        val body = concat(
            pbVar(1, g),
            pbVar(2, cmd1),
            pbLen(3, byteArrayOf(cmd2.toByte())),
            pbVar(4, 1)
        )
        require(body.size <= 16) { "命令明文超长: ${body.size}" }
        val pt = ByteArray(16)
        System.arraycopy(body, 0, pt, 0, body.size)
        val iv = sha256(le32(g), hexToBytes(sscHex)).copyOfRange(0, 16)
        val ct = aesCbc(true, hexToBytes(skHex), iv, pt)
        return "4310" + bytesToHex(ct)
    }

    /** 解 C_Ack（或同格式 OUT C 帧）：g 为用于 IV 的计数器（应答用奇数），g/status 取明文 f1/f2。 */
    fun decryptCAck(skHex: String, sscHex: String, g: Int, ackHex: String): CAck {
        val h = ackHex.lowercase().trim()
        require(h.startsWith("4310")) { "不是 C_Ack: ${h.take(8)}" }
        val ct = hexToBytes(h.substring(4))
        require(ct.size == 16) { "C_Ack 密文长度异常: ${ct.size}" }
        val iv = sha256(le32(g), hexToBytes(sscHex)).copyOfRange(0, 16)
        val pt = aesCbc(false, hexToBytes(skHex), iv, ct)
        val d = pbParse(pt)
        val outG = (d[1] as? Long)?.toInt() ?: -1
        val status = (d[2] as? Long)?.toInt() ?: -1
        return CAck(outG, status, bytesToHex(pt))
    }

    /** O 通道 PEPS 位置包：4f 02 0c <zone>。 */
    fun pepsFrame(zone: Int): String {
        require(zone in 1..4) { "非法 zone: $zone" }
        return "4f020c" + "%02x".format(zone)
    }

    /** 0x63 回执：63 08 <cmd> <status>（查询 0x14、解锁 0x01、上锁 0x02；status 01 成功 / 02 异常）。 */
    fun parseReceipt(hex: String): Receipt? {
        val h = hex.lowercase().trim()
        if (h.length < 8 || !h.startsWith("6308")) return null
        val b = hexToBytes(h.substring(0, 8))
        return Receipt(cmd = b[2].toInt() and 0xff, status = b[3].toInt() and 0xff)
    }

    /**
     * 决定当前 O 位置包应报的分区：
     * - 驾驶窗口（解锁成功后）：固定报启动区 zone=2，保证车机允许启动；
     * - 否则官方逻辑：前 3 次固定 zone=3（解锁+启动区），之后按 RSSI 分档。
     */
    fun pepsZone(count: Int, avg: Double, driveMode: Boolean = false): Int = when {
        driveMode -> ZONE_START_PS
        count <= 3 -> ZONE_PSPE
        else -> rssiToZone(avg)
    }

    /** 官方 RSSI → zone 分档（默认 PS_Max=-54 / PE_MIN=-65 / PE_MAX=-78）。 */
    fun rssiToZone(
        rssi: Double,
        psMax: Double = -54.0,
        peMin: Double = -65.0,
        peMax: Double = -78.0
    ): Int = when {
        rssi < 0 && rssi >= psMax -> ZONE_START_PS
        rssi < peMax -> ZONE_FAR
        rssi > peMin -> ZONE_PSPE
        else -> ZONE_LOCK_OR_START_PE
    }
}
