package com.starraffle.tv.server

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.starraffle.shared.engine.RaffleEngine
import com.starraffle.shared.storage.MergeNotice
import com.starraffle.shared.storage.RaffleStore
import com.starraffle.shared.sync.LanProtocol
import com.starraffle.shared.sync.RaffleJson
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.MessageDigest
import java.security.SecureRandom

data class PairRequest(
    val phoneName: String,
    val decision: CompletableDeferred<Boolean> = CompletableDeferred(),
)

/**
 * TV 端局域网服务：
 * 1. 通过 Android NSD 广播 `_starraffle._tcp.`，手机伴侣 App 自动发现，无需输 IP。
 * 2. `/` 提供免安装手机网页，扫码即可改奖品、调千分制概率和发次数。
 * 3. `/api/sync` 支持 TV 与 Android 手机 App 的双向防冲突流水合并。
 * 4. `/api/pair` 触发电视端弹窗确认配对；`/api/webdav` 接收手机一键发送的 WebDAV 账号。
 */
class TvLanServer(
    private val context: Context,
    private val store: RaffleStore,
    private val onPairRequest: (PairRequest) -> Unit,
    private val onPairTimeout: (PairRequest) -> Unit,
    private val onMergeNotice: (MergeNotice) -> Unit,
    private val onWebDavReceived: () -> Unit,
) : NanoHTTPD(LanProtocol.DEFAULT_PORT) {

    private val prefs = context.getSharedPreferences("star_raffle_lan", Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val retryRunnable = Runnable { begin() }
    private var nsdListener: NsdManager.RegistrationListener? = null
    @Volatile
    private var started = false
    @Volatile
    private var destroyed = false

    val token: String = prefs.getString("token", null) ?: run {
        val alphabet = "abcdefghjkmnpqrstuvwxyz23456789"
        val rnd = SecureRandom()
        val generated = (1..10).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
        prefs.edit().putString("token", generated).apply()
        generated
    }

    @Synchronized
    fun begin() {
        if (started || destroyed) return
        mainHandler.removeCallbacks(retryRunnable)
        runCatching { start(SOCKET_READ_TIMEOUT, false) }
            .onSuccess {
                started = true
                registerNsd()
            }
            .onFailure { err ->
                Log.w(TAG, "LAN server start failed, retry in 2s", err)
                if (!destroyed) mainHandler.postDelayed(retryRunnable, 2000L)
            }
    }

    @Synchronized
    fun shutdown() {
        destroyed = true
        mainHandler.removeCallbacks(retryRunnable)
        unregisterNsd()
        if (started) {
            runCatching { stop() }
            started = false
        }
    }

    fun qrUrl(): String? {
        val ip = localIpv4() ?: return null
        return "http://$ip:${LanProtocol.DEFAULT_PORT}/?t=$token"
    }

    fun buildQrBitmap(sizePx: Int = 360): Bitmap? {
        val url = qrUrl() ?: return null
        return runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8")
            val matrix = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.parseColor("#141838") else Color.WHITE
                }
            }
            Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            }
        }.getOrNull()
    }

    override fun serve(session: IHTTPSession): Response = runCatching {
        val path = session.uri.trimEnd('/').ifEmpty { "/" }
        when {
            path == "/" || path == "/index.html" -> serveAsset("web/index.html", "text/html; charset=utf-8")
            path == LanProtocol.PATH_INFO -> jsonResponse(infoPayload())
            path == LanProtocol.PATH_PAIR && session.method == Method.POST -> handlePair(readBody(session))
            !authorized(session) -> newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "需要扫码或配对授权")
            path == LanProtocol.PATH_STATE -> jsonResponse(statePayload())
            path == LanProtocol.PATH_SYNC && session.method == Method.POST -> handleSync(readBody(session))
            path == LanProtocol.PATH_GRANT && session.method == Method.POST -> handleGrant(readBody(session))
            path == LanProtocol.PATH_REDEEM && session.method == Method.POST -> handleRedeem(readBody(session))
            path == LanProtocol.PATH_SETTLE && session.method == Method.POST -> handleSettle()
            path == LanProtocol.PATH_CONFIG && session.method == Method.POST -> handleConfig(readBody(session))
            path == LanProtocol.PATH_WEBDAV && session.method == Method.POST -> handleWebDav(readBody(session))
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not Found")
        }
    }.getOrElse { err ->
        Log.e(TAG, "serve error", err)
        newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, err.message ?: "error")
    }

    private fun authorized(session: IHTTPSession): Boolean {
        val given = session.parameters["t"]?.firstOrNull()
            ?: session.headers[LanProtocol.HEADER_TOKEN.lowercase()]
            ?: return false
        return MessageDigest.isEqual(given.toByteArray(Charsets.UTF_8), token.toByteArray(Charsets.UTF_8))
    }

    private fun infoPayload(): JSONObject = JSONObject()
        .put("name", tvDeviceName())
        .put("deviceId", store.deviceId)
        .put("port", LanProtocol.DEFAULT_PORT)

    private fun statePayload(): JSONObject {
        val cur = store.state.value
        return JSONObject()
            .put("deviceName", tvDeviceName())
            .put("remainingChances", RaffleEngine.remainingChances(cur.chanceEvents))
            .put("unsettledMoneyCents", RaffleEngine.unsettledMoneyCents(cur.winRecords))
            .put("pendingRedeemCount", RaffleEngine.pendingRedeemCount(cur.winRecords))
            .put("state", RaffleJson.encodeState(cur))
    }

    private fun handlePair(raw: String): Response {
        val phoneName = runCatching { JSONObject(raw).optString("name") }
            .getOrNull()
            .orEmpty()
            .ifBlank { "家长手机" }
            .take(24)
        val req = PairRequest(phoneName)
        mainHandler.post { onPairRequest(req) }
        val decision = runBlocking { withTimeoutOrNull(PAIR_TIMEOUT_MS) { req.decision.await() } }
        if (decision == null) {
            req.decision.complete(false)
            mainHandler.post { onPairTimeout(req) }
        }
        return if (decision == true) {
            jsonResponse(
                JSONObject()
                    .put("token", token)
                    .put("name", tvDeviceName())
                    .put("state", RaffleJson.encodeState(store.state.value)),
            )
        } else {
            newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "电视端未允许连接")
        }
    }

    private fun handleSync(raw: String): Response {
        val incoming = RaffleJson.decodeState(raw)
        val notice = store.mergeRemote(incoming)
        if (notice.addedGrantCount > 0 || notice.configUpdated || notice.redeemedCount > 0) {
            mainHandler.post { onMergeNotice(notice) }
        }
        return jsonResponse(statePayload())
    }

    private fun handleGrant(raw: String): Response {
        val body = JSONObject(raw)
        val clear = body.optBoolean("clear", false)
        val delta = body.optInt("delta", 1).coerceIn(1, 20)
        val note = body.optString("note", "").take(24)
        store.grantChances(delta = delta, note = note, clearAll = clear)
        mainHandler.post {
            onMergeNotice(
                MergeNotice(
                    addedGrantCount = if (clear) 0 else delta,
                    praiseNote = if (clear) "__CLEAR__" else note.ifBlank { null },
                    configUpdated = false,
                    redeemedCount = 0,
                ),
            )
        }
        return jsonResponse(statePayload())
    }

    private fun handleRedeem(raw: String): Response {
        val id = JSONObject(raw).optString("recordId")
        val redeemed = store.redeemRecord(id)
        if (redeemed != null) {
            mainHandler.post { onMergeNotice(MergeNotice(0, null, false, 1)) }
        }
        return jsonResponse(statePayload())
    }

    private fun handleSettle(): Response {
        val cents = store.settleAllMoney()
        if (cents > 0) {
            mainHandler.post { onMergeNotice(MergeNotice(0, null, false, 1)) }
        }
        return jsonResponse(statePayload())
    }

    private fun handleConfig(raw: String): Response {
        val cfg = RaffleJson.decodeConfig(JSONObject(raw))
        store.updateConfig { cfg }
        mainHandler.post { onMergeNotice(MergeNotice(0, null, true, 0)) }
        return jsonResponse(statePayload())
    }

    private fun handleWebDav(raw: String): Response {
        val account = RaffleJson.decodeWebDav(JSONObject(raw))
        store.saveWebDav(account)
        mainHandler.post { onWebDavReceived() }
        return jsonResponse(JSONObject().put("ok", true))
    }

    private fun readBody(session: IHTTPSession): String {
        val len = session.headers["content-length"]?.toIntOrNull()?.coerceIn(0, 2 * 1024 * 1024) ?: 0
        if (len == 0) return ""
        val buf = ByteArray(len)
        var offset = 0
        while (offset < len) {
            val read = session.inputStream.read(buf, offset, len - offset)
            if (read <= 0) break
            offset += read
        }
        return String(buf, 0, offset, Charsets.UTF_8)
    }

    private fun serveAsset(assetPath: String, mime: String): Response {
        val html = context.assets.open(assetPath).bufferedReader().use { it.readText() }
        return newFixedLengthResponse(Response.Status.OK, mime, html)
    }

    private fun jsonResponse(obj: JSONObject): Response =
        newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", obj.toString())

    private fun registerNsd() {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "${LanProtocol.NSD_SERVICE_PREFIX}-${Build.MODEL.take(12)}"
            serviceType = LanProtocol.NSD_SERVICE_TYPE
            port = LanProtocol.DEFAULT_PORT
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        nsdListener = listener
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    private fun unregisterNsd() {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsdListener?.let { runCatching { nsd.unregisterService(it) } }
        nsdListener = null
    }

    private fun tvDeviceName(): String = Build.MODEL.ifBlank { "客厅电视" }

    private fun localIpv4(): String? = runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces()?.toList()
            ?.filter { it.isUp && !it.isLoopback }
            ?: return@runCatching null
        val preferred = interfaces.filterNot { iface ->
            val n = iface.name.lowercase()
            n.startsWith("tun") || n.startsWith("tap") || n.startsWith("ppp") || n.startsWith("dummy") || n.startsWith("rmnet")
        }
        fun firstIpv4(list: List<NetworkInterface>): String? = list
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?.hostAddress
        firstIpv4(preferred) ?: firstIpv4(interfaces)
    }.getOrNull()

    companion object {
        private const val TAG = "TvLanServer"
        private const val PAIR_TIMEOUT_MS = 45_000L
    }
}
