package io.github.cherycontrol

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 下载站上的一个可用更新（已通过格式校验，尚未下载）。 */
data class UpdateOffer(
    val versionCode: Long,
    val versionName: String,
    val notes: String,
    val size: Long,
    val sha256: String,
    val file: String,
    val iv: ByteArray
) {
    fun toJson(): String = JSONObject()
        .put("versionCode", versionCode).put("versionName", versionName).put("notes", notes)
        .put("size", size).put("sha256", sha256).put("file", file)
        .put("iv", Base64.getEncoder().encodeToString(iv)).toString()

    companion object {
        fun fromJson(text: String): UpdateOffer? = runCatching {
            val j = JSONObject(text)
            UpdateOffer(
                versionCode = j.getLong("versionCode"), versionName = j.getString("versionName"),
                notes = j.optString("notes"), size = j.getLong("size"), sha256 = j.getString("sha256"),
                file = j.getString("file"), iv = Base64.getDecoder().decode(j.getString("iv"))
            )
        }.getOrNull()
    }
}

enum class UpdateIssue(val description: String) {
    NETWORK("网络连接失败，请检查网络后重试。"),
    SERVER("更新服务返回异常，请稍后重试。"),
    MANIFEST("更新信息格式异常，已停止本次更新。"),
    SIZE("更新包大小与更新记录不一致，请重新下载。"),
    DECRYPT("更新包解密失败，请重新下载。"),
    HASH("更新包校验失败，请重新下载。"),
    APK("下载的安装包无法解析，请重新下载。"),
    PACKAGE("安装包应用标识与当前应用不一致，已拒绝安装。"),
    VERSION("安装包版本与更新信息不一致，请重新下载。"),
    SIGNATURE("安装包签名与当前应用不一致，已拒绝安装。")
}

class UpdateException(val issue: UpdateIssue) : IllegalArgumentException(issue.description)

object UpdateFeedback {
    fun message(error: Throwable): String = when (error) {
        is UpdateException -> error.issue.description
        is CancellationException -> "已取消"
        is java.net.UnknownHostException -> "网络不可用或无法连接更新服务，请检查网络后重试。"
        is java.net.SocketTimeoutException -> "连接更新服务超时，请检查网络后重试。"
        is javax.net.ssl.SSLException -> "无法建立安全连接，请检查系统时间或网络后重试。"
        is java.io.IOException -> "网络连接中断，请检查网络后重试。"
        else -> "更新未完成，请稍后重试。"
    }
}

/** 更新协议：清单元数据写死在固定下载站，APK 以 AES-256-GCM 密文存放，由本应用解密并做多重校验。 */
object UpdateProtocol {
    const val ORIGIN = "https://keytour-download.app.workbuddy.host"
    const val SHARE_CODE = "KD4VSQJCWG"
    const val MANIFEST_FILE = "update.json"
    const val SCHEMA = 1
    const val MAX_MANIFEST_BYTES = 65536
    const val MIN_APK_BYTES = 1024L * 1024L
    const val MAX_APK_BYTES = 120L * 1024L * 1024L
    const val GCM_TAG_BYTES = 16
    private const val CONTENT_KEY_B64 = "hGePNnOUZgJppdU2TD0fnDLQzjZ11KZttbS63FPWTKA="
    private val VERSION_RE = Regex("[0-9]+(\\.[0-9]+){1,3}")
    private val HASH_RE = Regex("[0-9a-f]{64}")
    private val FILE_RE = Regex("upd-[0-9a-f]{16,32}\\.bin")
    private val PACKAGE_RE = Regex("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+")

    fun contentKey(): ByteArray = Base64.getDecoder().decode(CONTENT_KEY_B64)
    fun manifestURL(): String = "$ORIGIN/$MANIFEST_FILE?sharecode=$SHARE_CODE"
    fun blobURL(offer: UpdateOffer): String = "$ORIGIN/${offer.file}?sharecode=$SHARE_CODE"

    /** 解析并校验更新清单；同一版本或更旧版本返回 null。任何字段不合规都抛出 IllegalArgumentException。 */
    fun resolve(manifestText: String, currentCode: Long, packageName: String): UpdateOffer? {
        require(manifestText.toByteArray(Charsets.UTF_8).size <= MAX_MANIFEST_BYTES) { "更新信息过大" }
        val root = JSONObject(manifestText)
        require(root.optInt("schema", -1) == SCHEMA) { "更新信息版本不受支持" }
        require(PACKAGE_RE.matches(packageName) && root.optString("package") == packageName) { "更新信息包名不匹配" }
        val code = root.optLong("versionCode", -1L)
        require(code in 1..Int.MAX_VALUE.toLong()) { "版本号格式异常" }
        val name = if (root.isNull("versionName")) "" else root.optString("versionName")
        require(VERSION_RE.matches(name) && name.length <= 24) { "版本名格式异常" }
        val size = root.optLong("size", -1L)
        require(size in MIN_APK_BYTES..MAX_APK_BYTES) { "更新包大小异常" }
        val sha = if (root.isNull("sha256")) "" else root.optString("sha256")
        require(HASH_RE.matches(sha)) { "更新包摘要格式异常" }
        val file = if (root.isNull("file")) "" else root.optString("file")
        require(FILE_RE.matches(file)) { "更新包文件名异常" }
        val ivText = if (root.isNull("iv")) "" else root.optString("iv")
        val iv = runCatching { Base64.getDecoder().decode(ivText) }.getOrNull()
        require(iv != null && iv.size == 12) { "更新包参数异常" }
        val rawNotes = if (root.isNull("notes")) "" else root.optString("notes")
        require(rawNotes.length <= 4000) { "更新说明过长" }
        val notes = rawNotes.filter { it == '\n' || !it.isISOControl() }.trim()
        if (code <= currentCode) return null
        return UpdateOffer(code, name, notes, size, sha, file, iv!!)
    }
}

object UpdateCrypto {
    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 255) }

    fun decrypt(key: ByteArray, iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    fun encrypt(key: ByteArray, iv: ByteArray, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return cipher.doFinal(plaintext)
    }
}

/** 匿名 HTTPS 客户端：不携带任何账号凭据，不跟随重定向，可随时取消。 */
class UpdateClient {
    @Volatile private var connection: HttpURLConnection? = null
    @Volatile private var cancelled = false

    fun cancel() {
        cancelled = true
        runCatching { connection?.disconnect() }
    }

    private fun active() {
        if (cancelled || Thread.currentThread().isInterrupted) throw CancellationException("已取消")
    }

    private fun open(url: String, readTimeoutMs: Int): HttpURLConnection {
        active()
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.useCaches = false
        conn.connectTimeout = 12000
        conn.readTimeout = readTimeoutMs
        conn.requestMethod = "GET"
        conn.setRequestProperty("Accept", "*/*")
        conn.setRequestProperty("Accept-Encoding", "identity")
        conn.setRequestProperty("Cache-Control", "no-cache")
        connection = conn
        return conn
    }

    fun fetchManifest(): String {
        val conn = open(UpdateProtocol.manifestURL(), 12000)
        try {
            active()
            if (conn.responseCode != 200) throw UpdateException(UpdateIssue.SERVER)
            if (conn.contentLengthLong > UpdateProtocol.MAX_MANIFEST_BYTES) throw UpdateException(UpdateIssue.MANIFEST)
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buffer = ByteArray(4096)
                while (true) {
                    active()
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > UpdateProtocol.MAX_MANIFEST_BYTES) throw UpdateException(UpdateIssue.MANIFEST)
                    out.write(buffer, 0, n)
                }
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        } finally {
            runCatching { conn.disconnect() }
            connection = null
        }
    }

    fun fetchOffer(currentCode: Long, packageName: String): UpdateOffer? {
        val manifest = fetchManifest()
        return try {
            UpdateProtocol.resolve(manifest, currentCode, packageName)
        } catch (e: Exception) {
            throw UpdateException(UpdateIssue.MANIFEST)
        }
    }

    /** 下载加密包 → 本机 AES-GCM 解密 → 校验大小与 SHA-256 → 写出明文 APK。progress 回调 0..100。 */
    fun download(offer: UpdateOffer, destination: File, progress: (Int) -> Unit) {
        val conn = open(UpdateProtocol.blobURL(offer), 30000)
        try {
            if (conn.responseCode != 200) throw UpdateException(UpdateIssue.SERVER)
            val expected = offer.size + UpdateProtocol.GCM_TAG_BYTES
            val declared = conn.contentLengthLong
            if (declared != -1L && declared != expected) throw UpdateException(UpdateIssue.SIZE)
            val buffer = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val chunk = ByteArray(65536)
                var lastReport = 0L
                while (true) {
                    active()
                    val n = input.read(chunk)
                    if (n < 0) break
                    if (buffer.size() + n > expected) throw UpdateException(UpdateIssue.SIZE)
                    buffer.write(chunk, 0, n)
                    val now = System.nanoTime()
                    if (now - lastReport > 150_000_000L || buffer.size().toLong() == expected) {
                        lastReport = now
                        progress((buffer.size() * 100L / expected).toInt().coerceIn(0, 100))
                    }
                }
            }
            active()
            val cipherText = buffer.toByteArray()
            if (cipherText.size.toLong() != expected) throw UpdateException(UpdateIssue.SIZE)
            val plain = try {
                UpdateCrypto.decrypt(UpdateProtocol.contentKey(), offer.iv, cipherText)
            } catch (e: Exception) {
                throw UpdateException(UpdateIssue.DECRYPT)
            }
            if (plain.size.toLong() != offer.size) throw UpdateException(UpdateIssue.SIZE)
            if (UpdateCrypto.sha256(plain) != offer.sha256) throw UpdateException(UpdateIssue.HASH)
            try {
                destination.parentFile?.mkdirs()
                destination.writeBytes(plain)
            } catch (e: java.io.IOException) {
                runCatching { destination.delete() }
                throw UpdateException(UpdateIssue.SIZE)
            }
        } catch (e: Exception) {
            runCatching { destination.delete() }
            throw e
        } finally {
            runCatching { conn.disconnect() }
            connection = null
        }
    }
}

/** 交给系统安装器之前的最后一道校验：包名、版本、签名都必须与当前应用一致。 */
object UpdateVerifier {
    private fun certs(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners
        else @Suppress("DEPRECATION") info.signatures
        return signatures?.map { UpdateCrypto.sha256(it.toByteArray()) }?.toSet() ?: emptySet()
    }

    fun verify(context: Context, apk: File, offer: UpdateOffer) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val installed = runCatching { pm.getPackageInfo(context.packageName, flags) }.getOrNull()
            ?: throw UpdateException(UpdateIssue.APK)
        if (!apk.isFile) throw UpdateException(UpdateIssue.APK)
        val candidate = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: throw UpdateException(UpdateIssue.APK)
        if (candidate.packageName != context.packageName) throw UpdateException(UpdateIssue.PACKAGE)
        val code = if (Build.VERSION.SDK_INT >= 28) candidate.longVersionCode
        else @Suppress("DEPRECATION") candidate.versionCode.toLong()
        if (code != offer.versionCode || candidate.versionName != offer.versionName) throw UpdateException(UpdateIssue.VERSION)
        val mine = certs(installed)
        val theirs = certs(candidate)
        if (mine.isEmpty() || theirs.isEmpty() || mine != theirs) throw UpdateException(UpdateIssue.SIGNATURE)
    }
}

/** 更新检查与本地缓存：打开 App 时静默检查一次，结果写入 SharedPreferences 供首页提示。 */
object UpdateCenter {
    private const val PREFS = "app_update"
    private const val KEY_OFFER = "offer"
    private const val KEY_IGNORED = "ignoredCode"
    private const val MIN_INTERVAL_MS = 10 * 60 * 1000L
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val checking = AtomicBoolean(false)
    private val callbacks = mutableListOf<(UpdateOffer?) -> Unit>()
    @Volatile private var lastAttemptAt = 0L
    @Volatile var lastError: String? = null
        private set
    @Volatile var lastFinishedAt = 0L
        private set

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun currentCode(context: Context): Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrDefault(0L)

    fun currentVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: ""

    private fun load(context: Context): UpdateOffer? {
        val raw = prefs(context).getString(KEY_OFFER, null) ?: return null
        val parsed = UpdateOffer.fromJson(raw) ?: return null
        return if (parsed.versionCode > currentCode(context)) parsed else null
    }

    fun available(context: Context): UpdateOffer? = load(context)

    /** 首页提示用：有可更新版本且未被用户忽略。 */
    fun bannerOffer(context: Context): UpdateOffer? {
        val offer = load(context) ?: return null
        return if (prefs(context).getLong(KEY_IGNORED, -1L) == offer.versionCode) null else offer
    }

    fun ignore(context: Context, versionCode: Long) {
        prefs(context).edit().putLong(KEY_IGNORED, versionCode).apply()
    }

    /**
     * 检查更新。force=false 时 10 分钟内不重复发起网络请求；已有检查进行中则合并回调。
     * callback 始终在主线程触发。
     */
    fun check(context: Context, force: Boolean = false, callback: ((UpdateOffer?) -> Unit)? = null) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        synchronized(callbacks) {
            if (callback != null) callbacks.add(callback)
            if (checking.get()) return
            if (!force && now - lastAttemptAt < MIN_INTERVAL_MS) {
                val pending = callbacks.toList(); callbacks.clear()
                val cached = load(app)
                main.post { pending.forEach { runCatching { it(cached) } } }
                return
            }
            checking.set(true)
        }
        lastAttemptAt = now
        executor.execute {
            var result: UpdateOffer? = load(app)
            var error: String? = null
            try {
                val fresh = UpdateClient().fetchOffer(currentCode(app), app.packageName)
                result = fresh
                val editor = prefs(app).edit()
                if (fresh == null) editor.remove(KEY_OFFER) else editor.putString(KEY_OFFER, fresh.toJson())
                editor.apply()
            } catch (e: Exception) {
                error = UpdateFeedback.message(e)
            }
            lastError = error
            lastFinishedAt = System.currentTimeMillis()
            val pending: List<(UpdateOffer?) -> Unit>
            synchronized(callbacks) {
                pending = callbacks.toList(); callbacks.clear(); checking.set(false)
            }
            main.post { pending.forEach { runCatching { it(result) } } }
        }
    }
}
