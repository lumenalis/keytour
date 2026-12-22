package io.github.cherycontrol

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

class AppUpdateTest {
    private val iv = ByteArray(12) { (it + 1).toByte() }
    private val ivB64 = Base64.getEncoder().encodeToString(iv)
    private val sha = "ab".repeat(32)

    private fun manifest(
        code: Long = 1_000_012L,
        name: String = "0.6.4",
        pkg: String = "com.keytour.carkey",
        file: String = "upd-0123456789abcdef0123.bin",
        size: Long = 2_000_000L,
        digest: String = sha,
        ivValue: String = ivB64,
        notes: String = "修复若干问题\n新增更新提示"
    ) = JSONObject()
        .put("schema", 1).put("package", pkg).put("versionName", name).put("versionCode", code)
        .put("notes", notes).put("size", size).put("sha256", digest).put("file", file).put("iv", ivValue)
        .toString()

    @Test fun resolvesNewerOffer() {
        val offer = UpdateProtocol.resolve(manifest(), 1_000_011L, "com.keytour.carkey")!!
        assertEquals(1_000_012L, offer.versionCode)
        assertEquals("0.6.4", offer.versionName)
        assertEquals(2_000_000L, offer.size)
        assertEquals(sha, offer.sha256)
        assertEquals("upd-0123456789abcdef0123.bin", offer.file)
        assertArrayEquals(iv, offer.iv)
        assertEquals("修复若干问题\n新增更新提示", offer.notes)
    }

    @Test fun returnsNullForSameOrOlderVersion() {
        assertNull(UpdateProtocol.resolve(manifest(), 1_000_012L, "com.keytour.carkey"))
        assertNull(UpdateProtocol.resolve(manifest(), 1_000_013L, "com.keytour.carkey"))
    }

    @Test fun rejectsMalformedManifest() {
        val bad = listOf(
            manifest().replace("\"schema\":1", "\"schema\":2"),
            manifest(pkg = "com.other.app"),
            manifest(file = "../update.bin"),
            manifest(file = "upd-xyz.bin"),
            manifest(file = "pkg-0123456789abcdef0123.bin"),
            manifest(file = "upd-0123.bin"),
            manifest(size = 10L),
            manifest(size = 500L * 1024 * 1024),
            manifest(digest = "AB".repeat(32)),
            manifest(digest = "abc"),
            manifest(ivValue = Base64.getEncoder().encodeToString(ByteArray(11))),
            manifest(ivValue = "not-base64!!"),
            manifest(name = "0.6.4 beta"),
            manifest(name = "0.6.4.4.5"),
            manifest(code = -5L),
            manifest(notes = "x".repeat(4001))
        )
        bad.forEachIndexed { index, text ->
            try {
                UpdateProtocol.resolve(text, 1_000_010L, "com.keytour.carkey")
                fail("清单 #$index 应被拒绝")
            } catch (_: IllegalArgumentException) {}
        }
    }

    @Test fun stripsControlCharactersFromNotes() {
        val offer = UpdateProtocol.resolve(manifest(notes = " 第一行\u0000\u0007\r\n第二行 "), 1L, "com.keytour.carkey")!!
        assertEquals("第一行\n第二行", offer.notes)
    }

    @Test fun urlsUsePinnedOriginAndShareCode() {
        assertEquals("https://keytour-download.app.workbuddy.host/update.json?sharecode=KD4VSQJCWG", UpdateProtocol.manifestURL())
        val offer = UpdateProtocol.resolve(manifest(), 1_000_010L, "com.keytour.carkey")!!
        assertEquals("https://keytour-download.app.workbuddy.host/upd-0123456789abcdef0123.bin?sharecode=KD4VSQJCWG", UpdateProtocol.blobURL(offer))
    }

    @Test fun offerJsonRoundTrip() {
        val offer = UpdateProtocol.resolve(manifest(), 1_000_010L, "com.keytour.carkey")!!
        val restored = UpdateOffer.fromJson(offer.toJson())!!
        assertEquals(offer.versionCode, restored.versionCode)
        assertEquals(offer.versionName, restored.versionName)
        assertEquals(offer.size, restored.size)
        assertEquals(offer.sha256, restored.sha256)
        assertEquals(offer.file, restored.file)
        assertEquals(offer.notes, restored.notes)
        assertArrayEquals(offer.iv, restored.iv)
        assertNull(UpdateOffer.fromJson("not json"))
        assertNull(UpdateOffer.fromJson("{}"))
    }

    @Test fun contentKeyIsAes256() {
        assertEquals(32, UpdateProtocol.contentKey().size)
    }

    @Test fun decryptsOnlyWithMatchingKeyAndIntactCiphertext() {
        val key = UpdateProtocol.contentKey()
        val plain = ByteArray(200_000) { ((it * 31 + 7) % 251).toByte() }
        val encrypted = UpdateCrypto.encrypt(key, iv, plain)
        assertEquals(plain.size + UpdateProtocol.GCM_TAG_BYTES, encrypted.size)
        assertArrayEquals(plain, UpdateCrypto.decrypt(key, iv, encrypted))
        assertEquals(UpdateCrypto.sha256(plain), UpdateCrypto.sha256(plain.copyOf()))

        val tampered = encrypted.copyOf(); tampered[100] = (tampered[100].toInt() xor 1).toByte()
        try { UpdateCrypto.decrypt(key, iv, tampered); fail("篡改密文不应通过解密") } catch (_: Exception) {}

        val otherKey = ByteArray(32) { 7 }
        try { UpdateCrypto.decrypt(otherKey, iv, encrypted); fail("错误密钥不应通过解密") } catch (_: Exception) {}
    }

    @Test fun sha256MatchesKnownVector() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", UpdateCrypto.sha256("abc".toByteArray()))
        assertTrue(UpdateFeedback.message(UpdateException(UpdateIssue.SIGNATURE)).contains("签名"))
        assertEquals("已取消", UpdateFeedback.message(java.util.concurrent.CancellationException("x")))
    }
}
