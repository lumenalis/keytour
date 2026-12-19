package io.github.cherycontrol

import java.security.MessageDigest

/** SHA-256 十六进制摘要：用于本机缓存键与匿名账号标识，不可逆。 */
object Hashing {
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
}
