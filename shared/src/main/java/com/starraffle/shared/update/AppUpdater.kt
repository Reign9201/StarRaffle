package com.starraffle.shared.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Properties
import java.util.concurrent.TimeUnit

data class AppRelease(
    val versionKey: Long = 0L,
    val versionName: String = "",
    val notes: String = "",
    val size: Long = 0L,
    val sha256: String = "",
    val url: String = "",
)

internal data class ReleaseAsset(
    val abi: String,
    val name: String,
    val url: String,
    val size: Long,
    val sha256: String,
)

/**
 * 基于 GitHub Releases 的应用内升级器（TV 端与手机端共用）：
 * - 读取 `Reign9201/StarRaffle` 的正式 Release（跳过草稿与预发布），按语义版本号比较；
 * - 资产命名约定：`starraffle-tv-<versionName>.apk` / `starraffle-phone-<versionName>.apk`（亦兼容 `-arm64`/`-v7a`）；
 * - 支持 HTTP Range 断点续传、已校验缓存复用、SHA-256 完整性校验；
 * - 安装优先走 PackageInstaller 会话，失败时自动回退 FileProvider 查看器方式。
 */
class AppUpdater(
    private val context: Context,
    private val platform: String,
    private val repository: String = DEFAULT_REPO,
    private val apiBase: String = "https://api.github.com",
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences("star_raffle_updates", Context.MODE_PRIVATE)
    private val downloadMutex = Mutex()
    private val receiverLock = Any()
    private var statusReceiver: BroadcastReceiver? = null

    fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < 26 || appContext.packageManager.canRequestPackageInstalls()

    val installedVersionName: String
        get() = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName.orEmpty()
        }.getOrDefault("1.0.0").ifBlank { "1.0.0" }

    val installedKey: Long
        get() = versionKey(installedVersionName)

    var autoCheckEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK, true)
        set(value) {
            prefs.edit().apply {
                putBoolean(KEY_AUTO_CHECK, value)
                if (value) remove(KEY_CHECKED_AT)
            }.apply()
        }

    fun shouldCheckAutomatically(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!autoCheckEnabled || repository.isBlank()) return false
        return nowMillis - prefs.getLong(KEY_CHECKED_AT, 0L) >= AUTO_CHECK_INTERVAL_MS
    }

    fun isPostponed(release: AppRelease): Boolean =
        prefs.getLong(KEY_POSTPONED, 0L) == release.versionKey

    fun postpone(release: AppRelease) {
        prefs.edit().putLong(KEY_POSTPONED, release.versionKey).apply()
    }

    /** 检查是否有高于当前版本的正式发布包；无更新返回 null，网络错误抛出异常。 */
    suspend fun check(): AppRelease? = withContext(Dispatchers.IO) {
        cleanup()
        val url = apiBase.toHttpUrl().newBuilder()
            .addPathSegments("repos")
            .addPathSegments(repository)
            .addPathSegments("releases")
            .addQueryParameter("per_page", "10")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .build()
        val found = client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@use null
            if (!resp.isSuccessful) throw IOException("检查更新失败（HTTP ${resp.code}）")
            parseRelease(resp.body?.string().orEmpty(), platform, installedKey, deviceAbiTag())
        }
        prefs.edit().putLong(KEY_CHECKED_AT, System.currentTimeMillis()).apply()
        if (found != null) rememberPending(found) else clearPending()
        found
    }

    fun pendingRelease(): AppRelease? {
        val raw = prefs.getString(KEY_PENDING, null) ?: return null
        val rel = runCatching { decodeRelease(JSONObject(raw)) }.getOrNull()
        if (rel == null || rel.versionKey <= installedKey || rel.url.isBlank()) {
            clearPending()
            return null
        }
        return rel
    }

    fun downloadedFile(release: AppRelease): File? =
        cachedPackage(release, platform, installedKey, File(appContext.filesDir, UPDATE_DIR))

    /** 下载安装包并校验 SHA-256；支持断点续传与已校验缓存复用。 */
    suspend fun download(release: AppRelease, onProgress: (Int) -> Unit): File = downloadMutex.withLock {
        withContext(Dispatchers.IO) {
            rememberPending(release)
            cleanup()
            downloadPackage(
                client = client,
                release = release,
                platform = platform,
                directory = File(appContext.filesDir, UPDATE_DIR),
            ) { pct ->
                withContext(Dispatchers.Main) { onProgress(pct) }
            }
        }
    }

    /** 清理已安装版本或过期的更新缓存与断点文件。 */
    fun cleanup() {
        val keepKey = pendingRelease()?.versionKey
        val dir = File(appContext.filesDir, UPDATE_DIR)
        dir.listFiles()?.forEach { file ->
            val match = updateFilePattern.find(file.name) ?: return@forEach
            val filePlatform = match.groupValues[1]
            val key = match.groupValues[2].toLongOrNull() ?: return@forEach
            if (filePlatform != platform || key <= installedKey || key != keepKey) {
                file.delete()
            }
        }
    }

    /**
     * 拉起系统安装流程。
     * 返回 `false` 表示缺少「安装未知应用」权限，已自动打开系统授权页，用户返回后可重试。
     */
    suspend fun install(file: File): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !appContext.packageManager.canRequestPackageInstalls()) {
            val opened = runCatching {
                appContext.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${appContext.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.isSuccess
            if (opened) return false
        }

        val sessionOk = withContext(Dispatchers.IO) {
            runCatching { installViaSession(file) }.getOrDefault(false)
        }
        if (sessionOk) return true

        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.files", file)
        appContext.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return true
    }

    fun release() {
        synchronized(receiverLock) {
            statusReceiver?.let { runCatching { appContext.unregisterReceiver(it) } }
            statusReceiver = null
        }
    }

    private fun installViaSession(file: File): Boolean {
        val installer = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            session.openWrite(file.name, 0, file.length()).use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
                session.fsync(out)
            }
            registerInstallReceiver()
            val action = "${appContext.packageName}.$INSTALL_STATUS_ACTION"
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val callback = PendingIntent.getBroadcast(
                appContext,
                sessionId,
                Intent(action).setPackage(appContext.packageName),
                flags,
            )
            session.commit(callback.intentSender)
            return true
        } catch (_: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            return false
        } finally {
            session.close()
        }
    }

    private fun registerInstallReceiver() {
        synchronized(receiverLock) {
            statusReceiver?.let { runCatching { appContext.unregisterReceiver(it) } }
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    synchronized(receiverLock) {
                        runCatching { appContext.unregisterReceiver(this) }
                        if (statusReceiver === this) statusReceiver = null
                    }
                    val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                    if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                        IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let { confirm ->
                            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            ctx.startActivity(confirm)
                        }
                    }
                }
            }
            statusReceiver = receiver
            val filter = IntentFilter("${appContext.packageName}.$INSTALL_STATUS_ACTION")
            if (Build.VERSION.SDK_INT >= 33) {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                appContext.registerReceiver(receiver, filter)
            }
        }
    }

    private fun rememberPending(release: AppRelease) {
        prefs.edit().putString(KEY_PENDING, encodeRelease(release).toString()).apply()
    }

    private fun clearPending() {
        prefs.edit().remove(KEY_PENDING).apply()
    }

    private fun deviceAbiTag(): String? =
        Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "armeabi-v7a" }
            ?.let { if (it == "arm64-v8a") "arm64" else "v7a" }

    companion object {
        const val DEFAULT_REPO = "Reign9201/StarRaffle"
        private const val UPDATE_DIR = "updates"
        private const val KEY_AUTO_CHECK = "auto_check"
        private const val KEY_CHECKED_AT = "checked_at"
        private const val KEY_POSTPONED = "postponed_key"
        private const val KEY_PENDING = "pending_release"
        private const val INSTALL_STATUS_ACTION = "STAR_RAFFLE_INSTALL_STATUS"
        private const val AUTO_CHECK_INTERVAL_MS = 24 * 3_600_000L
    }
}

private fun encodeRelease(r: AppRelease): JSONObject = JSONObject()
    .put("versionKey", r.versionKey)
    .put("versionName", r.versionName)
    .put("notes", r.notes)
    .put("size", r.size)
    .put("sha256", r.sha256)
    .put("url", r.url)

private fun decodeRelease(json: JSONObject): AppRelease = AppRelease(
    versionKey = json.optLong("versionKey", 0L),
    versionName = json.optString("versionName", ""),
    notes = json.optString("notes", ""),
    size = json.optLong("size", 0L),
    sha256 = json.optString("sha256", ""),
    url = json.optString("url", ""),
)

internal suspend fun downloadPackage(
    client: OkHttpClient,
    release: AppRelease,
    platform: String,
    directory: File,
    onProgress: suspend (Int) -> Unit,
): File = withContext(Dispatchers.IO) {
    directory.mkdirs()
    val target = File(directory, "starraffle-$platform-${release.versionKey}.apk")
    val partial = File(directory, target.name + ".part")
    val metaFile = File(directory, target.name + ".part.meta")

    if (target.isFile && verifyPackage(release, target)) {
        onProgress(100)
        return@withContext target
    }
    target.delete()

    val url = release.url.toHttpUrlOrNull() ?: throw IOException("下载地址无效")
    if (url.scheme != "https" && url.host != "127.0.0.1" && url.host != "localhost") {
        throw IOException("仅允许通过 HTTPS 下载更新安装包")
    }
    var meta = PartialMeta.read(metaFile)
    if (meta != null && !meta.matches(release)) {
        partial.delete()
        metaFile.delete()
        meta = null
    }
    if (!partial.isFile) metaFile.delete()

    var finished = false
    var attempts = 0
    while (!finished && attempts < 2) {
        attempts++
        val from = resumeFrom(partial.length(), release.size)
        if (from == 0L && partial.length() > 0L) {
            partial.delete()
            metaFile.delete()
            meta = null
        }
        if (release.size > 0L && partial.length() == release.size) {
            finished = true
            break
        }
        val request = Request.Builder()
            .url(url)
            .header("Accept-Encoding", "identity")
            .apply {
                if (from > 0L) {
                    header("Range", "bytes=$from-")
                    meta?.ifRange()?.let { header("If-Range", it) }
                }
            }
            .build()

        val call = client.newCall(request)
        val response = try {
            currentCoroutineContext().ensureActive()
            call.execute()
        } catch (err: CancellationException) {
            call.cancel()
            throw err
        } catch (err: IOException) {
            currentCoroutineContext().ensureActive()
            throw IOException("下载中断，已保留断点，稍后可继续", err)
        }
        response.use { resp ->
            when (resp.code) {
                416 -> {
                    if (release.size > 0L && partial.length() >= release.size) finished = true
                    else { partial.delete(); metaFile.delete(); meta = null }
                }
                412 -> {
                    partial.delete(); metaFile.delete(); meta = null
                }
                200, 206 -> {
                    val resume = from > 0L && resp.code == 206
                    if (resume && contentRangeStart(resp.header("Content-Range")) != from) {
                        partial.delete(); metaFile.delete(); meta = null
                    } else {
                        if (from > 0L && !resume) partial.delete()
                        val base = if (resume) from else 0L
                        val body = resp.body ?: throw IOException("响应内容为空")
                        val total = when {
                            release.size > 0L -> release.size
                            base > 0L -> base + body.contentLength().coerceAtLeast(0L)
                            else -> body.contentLength().coerceAtLeast(0L)
                        }
                        val nextMeta = PartialMeta(
                            url = release.url,
                            size = release.size,
                            sha256 = release.sha256.lowercase(),
                            etag = resp.header("ETag").orEmpty(),
                            lastModified = resp.header("Last-Modified").orEmpty(),
                        )
                        nextMeta.write(metaFile)
                        meta = nextMeta

                        var copied = base
                        var lastReported = if (total > 0L) (copied * 100L / total).toInt() else -1
                        if (total > 0L) onProgress(lastReported.coerceIn(0, 100))

                        try {
                            body.byteStream().use { input ->
                                FileOutputStream(partial, resume).use { output ->
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val read = input.read(buf)
                                        if (read < 0) break
                                        output.write(buf, 0, read)
                                        copied += read
                                        val pct = if (total > 0L) (copied * 100L / total).toInt().coerceIn(0, 100) else 0
                                        if (pct != lastReported) {
                                            lastReported = pct
                                            onProgress(pct)
                                        }
                                    }
                                }
                            }
                        } catch (err: CancellationException) {
                            call.cancel()
                            throw err
                        }
                        if (release.size > 0L && partial.length() < release.size) {
                            throw IOException("下载中断，已保留断点，稍后可继续")
                        }
                        if (release.size > 0L && partial.length() > release.size) {
                            partial.delete(); metaFile.delete()
                            throw IOException("下载文件异常，请重试")
                        }
                        finished = true
                    }
                }
                else -> throw IOException("下载失败（HTTP ${resp.code}）")
            }
        }
    }

    if (!finished || !partial.isFile || partial.length() == 0L) {
        throw IOException("下载未完成，请重试")
    }
    if (!partial.renameTo(target)) {
        partial.copyTo(target, overwrite = true)
        partial.delete()
    }
    if (!verifyPackage(release, target)) {
        target.delete(); partial.delete(); metaFile.delete()
        throw IOException("安装包 SHA-256 校验失败，请重新下载")
    }
    metaFile.delete()
    target
}

internal data class PartialMeta(
    val url: String = "",
    val size: Long = 0L,
    val sha256: String = "",
    val etag: String = "",
    val lastModified: String = "",
) {
    fun matches(release: AppRelease): Boolean {
        if (url != release.url) return false
        if (release.size > 0L && size != release.size) return false
        if (release.sha256.isNotBlank() && sha256.isNotBlank() && !release.sha256.equals(sha256, ignoreCase = true)) return false
        return true
    }

    fun ifRange(): String? = etag.takeIf { it.startsWith("\"") } ?: lastModified.takeIf { it.isNotBlank() }

    fun write(file: File) {
        val props = Properties().apply {
            setProperty("url", url)
            setProperty("size", size.toString())
            setProperty("sha256", sha256)
            setProperty("etag", etag)
            setProperty("lastModified", lastModified)
        }
        val tmp = File(file.parentFile ?: return, file.name + ".tmp")
        tmp.outputStream().use { props.store(it, null) }
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    companion object {
        fun read(file: File): PartialMeta? {
            if (!file.isFile) return null
            return runCatching {
                val p = Properties()
                file.inputStream().use { p.load(it) }
                PartialMeta(
                    url = p.getProperty("url").orEmpty(),
                    size = p.getProperty("size").orEmpty().toLongOrNull() ?: 0L,
                    sha256 = p.getProperty("sha256").orEmpty(),
                    etag = p.getProperty("etag").orEmpty(),
                    lastModified = p.getProperty("lastModified").orEmpty(),
                )
            }.getOrNull()
        }
    }
}

internal fun cachedPackage(release: AppRelease, platform: String, installedKey: Long, directory: File): File? {
    if (release.versionKey <= installedKey) return null
    val file = File(directory, "starraffle-$platform-${release.versionKey}.apk")
    return file.takeIf { it.isFile && verifyPackage(release, it) }
}

internal fun verifyPackage(release: AppRelease, file: File): Boolean = when {
    release.sha256.isNotBlank() -> runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                md.update(buf, 0, read)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }.equals(release.sha256, ignoreCase = true)
    }.getOrDefault(false)
    release.size > 0L -> file.length() == release.size
    else -> file.length() > 0L
}

/**
 * 解析 GitHub Releases JSON，返回高于 [installedKey] 的最新稳定版（跳过 draft 与 prerelease）。
 */
internal fun parseRelease(
    body: String,
    platform: String,
    installedKey: Long,
    deviceAbi: String?,
): AppRelease? {
    val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
    for (i in 0 until arr.length()) {
        val rel = arr.optJSONObject(i) ?: continue
        if (rel.optBoolean("draft", false) || rel.optBoolean("prerelease", false)) continue
        val versionName = rel.optString("tag_name", "").trim().removePrefix("v").removePrefix("V")
        val key = versionKey(versionName)
        if (key <= installedKey || key == 0L) continue

        val rawBody = rel.optString("body", "")
        val cleanNotes = rawBody.replace(Regex("<!--[\\s\\S]*?-->"), "").trim().take(800)
        val assets = rel.optJSONArray("assets") ?: continue

        val candidates = mutableListOf<ReleaseAsset>()
        for (j in 0 until assets.length()) {
            val a = assets.optJSONObject(j) ?: continue
            val name = a.optString("name", "")
            val abi = assetAbiTag(name, platform) ?: continue
            val url = a.optString("browser_download_url", "").ifBlank { continue }
            val size = a.optLong("size", 0L)
            val digest = a.optString("digest", "").lowercase().removePrefix("sha256:")
            val sha256 = digest.ifBlank { bodyHash(rawBody, name) }.lowercase()
            candidates.add(ReleaseAsset(abi, name, url, size, sha256))
        }
        val chosen = candidates.firstOrNull { it.abi == deviceAbi }
            ?: candidates.firstOrNull { it.abi == UNIVERSAL_ABI }
            ?: candidates.singleOrNull()
            ?: continue

        return AppRelease(
            versionKey = key,
            versionName = versionName,
            notes = cleanNotes,
            size = chosen.size,
            sha256 = chosen.sha256,
            url = chosen.url,
        )
    }
    return null
}

/**
 * 资产名匹配：
 * - 通用包：`starraffle-tv-1.0.1.apk` / `starraffle-phone-1.0.1.apk` → `universal`
 * - 分 ABI 包：`starraffle-phone-1.0.1-arm64.apk` / `-v7a.apk` → `arm64` / `v7a`
 */
internal fun assetAbiTag(name: String, platform: String): String? {
    val p = Regex.escape(platform)
    Regex("^starraffle-$p-[\\w.]+-(arm64|v7a)\\.apk$").find(name)?.let { return it.groupValues[1] }
    if (Regex("^starraffle-$p-[\\w.]+\\.apk$").matches(name)) return UNIVERSAL_ABI
    return null
}

internal fun versionKey(version: String): Long {
    val match = Regex("^[vV]?(\\d+)\\.(\\d+)\\.(\\d+)").find(version.trim()) ?: return 0L
    val (major, minor, patch) = match.destructured
    return major.toLong() * 10000L + minor.toLong() * 100L + patch.toLong()
}

internal fun bodyHash(notes: String, assetName: String): String =
    Regex(Regex.escape(assetName) + "\\s+sha256[:=]\\s*([0-9a-fA-F]{64})").find(notes)?.groupValues?.get(1).orEmpty()

internal fun contentRangeStart(value: String?): Long? =
    Regex("^bytes\\s+(\\d+)-").find(value.orEmpty().trim())?.groupValues?.get(1)?.toLongOrNull()

internal fun resumeFrom(partialLength: Long, totalSize: Long): Long = when {
    partialLength <= 0L -> 0L
    totalSize > 0L && partialLength > totalSize -> 0L
    else -> partialLength
}

fun formatFileSize(bytes: Long): String = when {
    bytes <= 0L -> ""
    bytes < 1024 * 1024 -> "${(bytes / 1024).coerceAtLeast(1)} KB"
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

internal val updateFilePattern = Regex("starraffle-([a-z]+)-(\\d+)\\.apk(?:\\.part(?:\\.meta(?:\\.tmp)?)?)?$")
private const val UNIVERSAL_ABI = "universal"
