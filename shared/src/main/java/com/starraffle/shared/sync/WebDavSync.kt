package com.starraffle.shared.sync

import com.starraffle.shared.model.RaffleState
import com.starraffle.shared.model.WebDavAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 可选 WebDAV 网盘同步（如坚果云）：
 * 拉取远端 `StarRaffle/raffle-sync.json`，通过 [SyncMerge] 与本地合并后再写回，
 * 离线操作不会互相覆盖；内部通过互斥锁串行化同步，避免并发读写竞态。
 */
class WebDavSync(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build(),
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val syncMutex = Mutex()

    suspend fun verify(account: WebDavAccount): Result<Unit> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            runCatching {
                require(account.isConfigured) { "请填写完整地址、账号和应用密码" }
                validateBaseUrl(account)
                ensureFolder(account)
            }
        }
    }

    suspend fun sync(account: WebDavAccount, local: RaffleState): Result<RaffleState> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            runCatching {
                require(account.isConfigured) { "WebDAV 未配置" }
                validateBaseUrl(account)
                ensureFolder(account)
                val remote = download(account)
                val merged = if (remote != null) SyncMerge.merge(local, remote) else local
                // 若合并结果与远端完全一致，跳过无意义的重复上传
                if (remote == null || merged != remote) {
                    upload(account, merged)
                }
                merged
            }
        }
    }

    private fun validateBaseUrl(account: WebDavAccount) {
        val parsed = account.url.trim().toHttpUrlOrNull()
        require(parsed != null && (parsed.scheme == "https" || parsed.scheme == "http")) {
            "WebDAV 地址格式不正确，请以 https:// 开头"
        }
    }

    private fun folderUrl(account: WebDavAccount): String =
        account.url.trimEnd('/') + "/StarRaffle/"

    private fun fileUrl(account: WebDavAccount): String =
        folderUrl(account) + "raffle-sync.json"

    private fun authHeader(account: WebDavAccount): String =
        Credentials.basic(account.username.trim(), account.password)

    private fun ensureFolder(account: WebDavAccount) {
        val req = Request.Builder()
            .url(folderUrl(account))
            .header("Authorization", authHeader(account))
            .method("MKCOL", null)
            .build()
        client.newCall(req).execute().use { resp ->
            // 201 创建成功，405/301/200 已存在均视为正常
            if (resp.code !in listOf(200, 201, 204, 301, 405)) {
                throw IOException("WebDAV 认证或目录检查失败（HTTP ${resp.code}）")
            }
        }
    }

    private fun download(account: WebDavAccount): RaffleState? {
        val req = Request.Builder()
            .url(fileUrl(account))
            .header("Authorization", authHeader(account))
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) throw IOException("读取网盘失败（HTTP ${resp.code}）")
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return null
            return RaffleJson.decodeState(body)
        }
    }

    private fun upload(account: WebDavAccount, state: RaffleState) {
        val payload = RaffleJson.encodeState(state).toString()
        val req = Request.Builder()
            .url(fileUrl(account))
            .header("Authorization", authHeader(account))
            .put(payload.toRequestBody(jsonMedia))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 201 && resp.code != 204) {
                throw IOException("上传网盘失败（HTTP ${resp.code}）")
            }
        }
    }
}
