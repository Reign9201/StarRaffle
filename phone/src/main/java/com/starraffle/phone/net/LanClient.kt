package com.starraffle.phone.net

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.starraffle.shared.model.RaffleState
import com.starraffle.shared.model.WebDavAccount
import com.starraffle.shared.sync.LanProtocol
import com.starraffle.shared.sync.RaffleJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class DiscoveredTv(
    val serviceName: String,
    val host: String,
    val port: Int,
)

data class PairedTv(
    val name: String,
    val host: String,
    val port: Int,
    val token: String,
)

/**
 * 手机端局域网客户端：
 * 1. 通过 Android NSD 自动发现同一 Wi-Fi 下的客厅电视（`_starraffle._tcp.`），免输 IP。
 * 2. 支持一键向电视发起配对（电视弹「允许连接」确认框），也支持粘贴二维码链接直接连。
 * 3. 调用 `/api/sync` 与电视双向合并流水与配置，调用 `/api/webdav` 一键发送坚果云账号给电视。
 */
class LanClient(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("star_raffle_phone_lan", Context.MODE_PRIVATE)
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(50, TimeUnit.SECONDS) // 配对等待电视端确认最多 45 秒
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val resolveLock = Any()
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    private val _discovered = MutableStateFlow<List<DiscoveredTv>>(emptyList())
    val discovered: StateFlow<List<DiscoveredTv>> = _discovered.asStateFlow()

    private val _paired = MutableStateFlow(loadPaired())
    val paired: StateFlow<PairedTv?> = _paired.asStateFlow()

    fun startDiscovery() {
        val nsd = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        if (discoveryListener != null) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { stopDiscovery() }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                _discovered.value = _discovered.value.filterNot { it.serviceName == serviceInfo.serviceName }
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("starraffle")) return
                enqueueResolve(nsd, serviceInfo)
            }
        }
        discoveryListener = listener
        runCatching { nsd.discoverServices(LanProtocol.NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    /** Android NsdManager 在部分系统上同时只能执行一个 resolveService，串行排队可避免 FAILURE_ALREADY_ACTIVE 丢设备 */
    @Suppress("DEPRECATION")
    private fun enqueueResolve(nsd: NsdManager, info: NsdServiceInfo) {
        val next = synchronized(resolveLock) {
            if (resolveQueue.none { it.serviceName == info.serviceName }) {
                resolveQueue.addLast(info)
            }
            if (resolving) return
            resolving = true
            resolveQueue.removeFirstOrNull()
        } ?: return
        resolveNext(nsd, next)
    }

    @Suppress("DEPRECATION")
    private fun resolveNext(nsd: NsdManager, target: NsdServiceInfo) {
        fun advance() {
            val next = synchronized(resolveLock) {
                val polled = resolveQueue.removeFirstOrNull()
                if (polled == null) resolving = false
                polled
            }
            if (next != null) resolveNext(nsd, next)
        }

        val started = runCatching {
            nsd.resolveService(
                target,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                        advance()
                    }

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host?.hostAddress
                        if (host != null) {
                            val tv = DiscoveredTv(info.serviceName, host, info.port)
                            val current = _discovered.value.filterNot { it.host == host && it.port == info.port }
                            val updatedList = current + tv
                            _discovered.value = updatedList
                            // 若已配对过且 IP 变动：优先按名称匹配或局域网内仅有一台电视时自动更新 IP
                            _paired.value?.let { old ->
                                val nameMatches = info.serviceName.contains(old.name.take(12), ignoreCase = true)
                                if (old.host != host && old.port == info.port && (nameMatches || updatedList.size == 1)) {
                                    savePaired(old.copy(host = host))
                                }
                            }
                        }
                        advance()
                    }
                },
            )
        }.isSuccess
        if (!started) advance()
    }

    fun stopDiscovery() {
        val nsd = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        discoveryListener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discoveryListener = null
        synchronized(resolveLock) {
            resolveQueue.clear()
            resolving = false
        }
    }

    suspend fun requestPair(host: String, port: Int): Result<Pair<PairedTv, RaffleState>> = withContext(Dispatchers.IO) {
        runCatching {
            val phoneName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "家长手机" }
            val body = JSONObject().put("name", phoneName).toString()
            val req = Request.Builder()
                .url("http://$host:$port${LanProtocol.PATH_PAIR}")
                .post(body.toRequestBody(jsonMedia))
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException(text.ifBlank { "电视端拒绝或超时（HTTP ${resp.code}）" })
                val obj = JSONObject(text)
                val pairedTv = PairedTv(
                    name = obj.optString("name", "客厅电视"),
                    host = host,
                    port = port,
                    token = obj.getString("token"),
                )
                savePaired(pairedTv)
                val tvState = RaffleJson.decodeState(obj.getJSONObject("state"))
                pairedTv to tvState
            }
        }
    }

    /** 支持直接粘贴电视二维码地址（如 `http://192.168.x.x:8792/?t=xxxx`）完成配对 */
    suspend fun pairByQrUrl(rawUrl: String): Result<Pair<PairedTv, RaffleState>> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(rawUrl.trim())
            val host = uri.host ?: throw IllegalArgumentException("链接里没有找到电视 IP 地址")
            val port = if (uri.port > 0) uri.port else LanProtocol.DEFAULT_PORT
            val token = uri.getQueryParameter("t")?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("链接缺少配对令牌 ?t=...")
            val candidate = PairedTv(name = "客厅电视", host = host, port = port, token = token)
            val req = Request.Builder()
                .url("http://$host:$port${LanProtocol.PATH_STATE}")
                .header(LanProtocol.HEADER_TOKEN, token)
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("连接电视失败（HTTP ${resp.code}）")
                val obj = JSONObject(resp.body?.string().orEmpty())
                val finalTv = candidate.copy(name = obj.optString("deviceName", "客厅电视"))
                savePaired(finalTv)
                finalTv to RaffleJson.decodeState(obj.getJSONObject("state"))
            }
        }
    }

    suspend fun syncWithTv(localState: RaffleState): Result<RaffleState> = withContext(Dispatchers.IO) {
        runCatching {
            val tv = _paired.value ?: throw IOException("尚未配对电视")
            val payload = RaffleJson.encodeState(localState).toString()
            val req = Request.Builder()
                .url("http://${tv.host}:${tv.port}${LanProtocol.PATH_SYNC}")
                .header(LanProtocol.HEADER_TOKEN, tv.token)
                .post(payload.toRequestBody(jsonMedia))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("同步失败（HTTP ${resp.code}）")
                val obj = JSONObject(resp.body?.string().orEmpty())
                RaffleJson.decodeState(obj.getJSONObject("state"))
            }
        }
    }

    suspend fun pushWebDavToTv(account: WebDavAccount): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val tv = _paired.value ?: throw IOException("请先连接客厅电视")
            val payload = RaffleJson.encodeWebDav(account).toString()
            val req = Request.Builder()
                .url("http://${tv.host}:${tv.port}${LanProtocol.PATH_WEBDAV}")
                .header(LanProtocol.HEADER_TOKEN, tv.token)
                .post(payload.toRequestBody(jsonMedia))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("发送到电视失败（HTTP ${resp.code}）")
            }
        }
    }

    fun clearPairing() {
        prefs.edit().remove("paired_json").apply()
        _paired.value = null
    }

    private fun savePaired(tv: PairedTv) {
        val obj = JSONObject()
            .put("name", tv.name)
            .put("host", tv.host)
            .put("port", tv.port)
            .put("token", tv.token)
        prefs.edit().putString("paired_json", obj.toString()).apply()
        _paired.value = tv
    }

    private fun loadPaired(): PairedTv? {
        val raw = prefs.getString("paired_json", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            PairedTv(o.getString("name"), o.getString("host"), o.getInt("port"), o.getString("token"))
        }.getOrNull()
    }
}
