package com.starraffle.phone

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.starraffle.phone.net.DiscoveredTv
import com.starraffle.phone.net.LanClient
import com.starraffle.phone.net.PairedTv
import com.starraffle.shared.engine.RaffleEngine
import com.starraffle.shared.model.DefaultPrizes
import com.starraffle.shared.model.LockMode
import com.starraffle.shared.model.PrizeItem
import com.starraffle.shared.model.RaffleState
import com.starraffle.shared.model.WebDavAccount
import com.starraffle.shared.storage.RaffleStore
import com.starraffle.shared.sync.WebDavSync
import com.starraffle.shared.update.AppRelease
import com.starraffle.shared.update.AppUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.io.File

enum class PhoneUpdateStage { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, READY, NEED_PERMISSION, ERROR }

class PhoneController(
    context: Context,
    private val scope: CoroutineScope,
) {
    val store = RaffleStore(context, devicePrefix = "phone")
    val lan = LanClient(context)
    val updater = AppUpdater(context, platform = "phone")
    private val webDavSync = WebDavSync()

    var raffleState by mutableStateOf(store.state.value)
        private set
    var webDavAccount by mutableStateOf(store.webDav.value)
        private set
    var discoveredTvs by mutableStateOf<List<DiscoveredTv>>(emptyList())
        private set
    var pairedTv by mutableStateOf<PairedTv?>(lan.paired.value)
        private set
    var tvOnline by mutableStateOf(false)
        private set
    var pairingBusy by mutableStateOf(false)
        private set
    var statusBanner by mutableStateOf<String?>(null)
        private set
    private val securityPrefs = context.applicationContext.getSharedPreferences("star_raffle_phone_security", Context.MODE_PRIVATE)
    var phoneLockPolicyMinutes by mutableStateOf(securityPrefs.getInt(KEY_LOCK_POLICY, DEFAULT_LOCK_POLICY_MINUTES))
        private set
    var isLocked by mutableStateOf(computeInitialLocked(securityPrefs))
        private set
    private var backgroundedAt = 0L

    // 应用内升级状态
    var updateStage by mutableStateOf(PhoneUpdateStage.IDLE)
        private set
    var availableRelease by mutableStateOf<AppRelease?>(null)
        private set
    var updateProgress by mutableStateOf(0)
        private set
    var updateStatusText by mutableStateOf("")
        private set
    var autoCheckUpdate by mutableStateOf(updater.autoCheckEnabled)
        private set
    private var downloadedApk: File? = null
    private var updateJob: Job? = null

    private var heartbeatJob: Job? = null
    private var bannerJob: Job? = null
    private val tvSyncMutex = Mutex()

    init {
        scope.launch { store.state.collectLatest { raffleState = it } }
        scope.launch { store.webDav.collectLatest { webDavAccount = it } }
        scope.launch { lan.discovered.collectLatest { discoveredTvs = it } }
        scope.launch { lan.paired.collectLatest { pairedTv = it } }
    }

    fun onStart() {
        val now = System.currentTimeMillis()
        when (phoneLockPolicyMinutes) {
            0 -> Unit // 不自动锁定；若家长手动点了「锁定」，保持锁定状态直到输密码
            -1 -> if (backgroundedAt > 0L) isLocked = true
            else -> {
                val lastActive = securityPrefs.getLong(KEY_LAST_ACTIVE_AT, 0L)
                if (!isLocked && lastActive > 0L && now - lastActive >= phoneLockPolicyMinutes * 60_000L) {
                    isLocked = true
                }
            }
        }
        backgroundedAt = 0L
        store.refreshDailyGrant()
        lan.startDiscovery()
        startSyncHeartbeat()
        syncWebDav(showToast = false)
        if (updateStage == PhoneUpdateStage.NEED_PERMISSION && updater.canInstallPackages()) {
            updateStage = PhoneUpdateStage.READY
            updateStatusText = "安装权限已开启，可点击立即安装"
        }
        if (updater.shouldCheckAutomatically()) checkUpdate(manual = false)
    }

    fun onStop() {
        val now = System.currentTimeMillis()
        backgroundedAt = now
        if (!isLocked) {
            securityPrefs.edit().putLong(KEY_LAST_ACTIVE_AT, now).apply()
        }
        heartbeatJob?.cancel()
        heartbeatJob = null
        lan.stopDiscovery()
    }

    fun onDestroy() {
        updateJob?.cancel()
        store.flushPendingSync()
        updater.release()
    }

    fun toggleAutoCheckUpdate() {
        val next = !autoCheckUpdate
        updater.autoCheckEnabled = next
        autoCheckUpdate = next
    }

    fun checkUpdate(manual: Boolean = true) {
        if (updateStage == PhoneUpdateStage.CHECKING || updateStage == PhoneUpdateStage.DOWNLOADING) return
        updateJob?.cancel()
        if (manual) {
            updateStage = PhoneUpdateStage.CHECKING
            updateStatusText = "正在检查 GitHub Releases…"
        }
        updateJob = scope.launch {
            runCatching { updater.check() }
                .onSuccess { rel ->
                    availableRelease = rel
                    if (rel == null) {
                        updateStage = if (manual) PhoneUpdateStage.UP_TO_DATE else PhoneUpdateStage.IDLE
                        updateStatusText = "当前 v${updater.installedVersionName} 已是最新版本"
                        if (manual) notify("当前已是最新版本 v${updater.installedVersionName}")
                    } else {
                        val cached = updater.downloadedFile(rel)
                        if (cached != null) {
                            downloadedApk = cached
                            updateProgress = 100
                            updateStage = PhoneUpdateStage.READY
                            updateStatusText = "v${rel.versionName} 已下载完成，可直接安装"
                        } else {
                            updateStage = PhoneUpdateStage.AVAILABLE
                            updateStatusText = rel.notes.ifBlank { "发现新版本 v${rel.versionName}" }
                        }
                        if (!manual && !updater.isPostponed(rel)) {
                            notify("发现新版本 v${rel.versionName}，可在设置中升级")
                        }
                    }
                }
                .onFailure { err ->
                    if (manual) {
                        updateStage = PhoneUpdateStage.ERROR
                        updateStatusText = err.message ?: "检查更新失败，请检查网络"
                    }
                }
        }
    }

    fun downloadAndInstallUpdate() {
        val rel = availableRelease ?: return
        updateJob?.cancel()
        updateStage = PhoneUpdateStage.DOWNLOADING
        updateProgress = 0
        updateStatusText = "正在下载 v${rel.versionName}…"
        updateJob = scope.launch {
            try {
                val file = updater.download(rel) { pct -> updateProgress = pct }
                downloadedApk = file
                updateProgress = 100
                updateStage = PhoneUpdateStage.READY
                updateStatusText = "下载并校验完成，正在调起安装…"
                installReadyUpdate()
            } catch (_: CancellationException) {
                updateStage = PhoneUpdateStage.AVAILABLE
                updateStatusText = "已暂停下载，断点已保留"
            } catch (err: Exception) {
                updateStage = PhoneUpdateStage.ERROR
                updateStatusText = err.message ?: "下载失败，已保留断点"
            }
        }
    }

    fun cancelUpdateDownload() {
        if (updateStage == PhoneUpdateStage.DOWNLOADING) {
            updateJob?.cancel()
            updateStage = PhoneUpdateStage.AVAILABLE
            updateStatusText = "已暂停下载，断点已保留"
        }
    }

    fun installReadyUpdate() {
        val file = downloadedApk ?: availableRelease?.let { updater.downloadedFile(it) } ?: return
        scope.launch {
            val started = runCatching { updater.install(file) }.getOrElse { err ->
                updateStage = PhoneUpdateStage.ERROR
                updateStatusText = "调起安装失败：${err.message ?: "未知错误"}"
                return@launch
            }
            if (!started) {
                updateStage = PhoneUpdateStage.NEED_PERMISSION
                updateStatusText = "请在系统设置允许「安装未知应用」，返回后再点安装"
            }
        }
    }

    fun verifyPin(candidate: String): Boolean {
        val ok = candidate == raffleState.config.parentPin
        if (ok) {
            isLocked = false
            securityPrefs.edit().putLong(KEY_LAST_ACTIVE_AT, System.currentTimeMillis()).apply()
        }
        return ok
    }

    fun setPhoneLockPolicy(minutes: Int) {
        phoneLockPolicyMinutes = minutes
        val editor = securityPrefs.edit().putInt(KEY_LOCK_POLICY, minutes)
        if (minutes == 0) {
            isLocked = false
        } else if (!isLocked) {
            editor.putLong(KEY_LAST_ACTIVE_AT, System.currentTimeMillis())
        }
        editor.apply()
        val msg = when (minutes) {
            0 -> "已关闭手机端密码（电视端仍保留 4 位密码）"
            -1 -> "已设为每次离开手机 App 自动锁定"
            else -> "已设为离开 $minutes 分钟后自动锁定"
        }
        notify(msg)
    }

    fun lockNow() {
        securityPrefs.edit().putLong(KEY_LAST_ACTIVE_AT, 0L).apply()
        isLocked = true
    }

    fun updateParentPin(newPin: String): Boolean {
        val clean = newPin.filter { it.isDigit() }
        if (clean.length != 4) {
            notify("请输入 4 位数字密码")
            return false
        }
        store.updateConfig { it.copy(parentPin = clean, lockMode = LockMode.PIN) }
        notify("4 位管理密码已更新并同步到电视")
        pushEverywhere()
        return true
    }

    private fun startSyncHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (true) {
                if (pairedTv != null && !isLocked) {
                    syncWithTvNow(silent = true)
                }
                delay(4500L)
            }
        }
    }

    fun unpairTv() {
        lan.clearPairing()
        tvOnline = false
        notify("已断开电视配对")
    }

    fun connectToDiscoveredTv(tv: DiscoveredTv) {
        if (pairingBusy) return
        pairingBusy = true
        notify("已向客厅电视发送请求，请在电视上按 OK 允许连接")
        scope.launch {
            val res = lan.requestPair(tv.host, tv.port)
            pairingBusy = false
            res.onSuccess { (paired, tvState) ->
                store.mergeRemote(tvState)
                tvOnline = true
                notify("已连接到「${paired.name}」并完成数据同步")
                syncWithTvNow(silent = true)
            }.onFailure { err ->
                notify("连接失败：${err.message ?: "请确认电视和手机在同一 Wi-Fi"}")
            }
        }
    }

    fun connectByQrUrl(url: String) {
        if (pairingBusy) return
        pairingBusy = true
        scope.launch {
            val res = lan.pairByQrUrl(url)
            pairingBusy = false
            res.onSuccess { (paired, tvState) ->
                store.mergeRemote(tvState)
                tvOnline = true
                notify("已连接到「${paired.name}」")
                syncWithTvNow(silent = true)
            }.onFailure { err ->
                notify("链接无效：${err.message ?: "请检查二维码地址"}")
            }
        }
    }

    fun syncWithTvNow(silent: Boolean = false) {
        scope.launch {
            if (silent && !tvSyncMutex.tryLock()) return@launch
            if (!silent) tvSyncMutex.lock()
            try {
                val res = lan.syncWithTv(store.state.value)
                res.onSuccess { merged ->
                    store.mergeRemote(merged)
                    tvOnline = true
                    if (!silent) notify("已与电视完成双向同步")
                }.onFailure {
                    tvOnline = false
                    if (!silent) notify("电视当前离线，改动已保存在本地，开机自动同步")
                }
            } finally {
                tvSyncMutex.unlock()
            }
        }
    }

    fun grantChances(delta: Int, note: String) {
        store.grantChances(delta = delta, note = note.trim())
        notify(if (tvOnline) "已发放 +$delta 次机会并同步到电视" else "已记录 +$delta 次（电视开机后自动同步）")
        pushEverywhere()
    }

    fun clearChances() {
        store.grantChances(delta = 0, note = "家长手机端清零", clearAll = true)
        notify("已清空今日剩余次数")
        pushEverywhere()
    }

    fun redeem(recordId: String) {
        val rec = store.redeemRecord(recordId)
        if (rec == null) {
            notify("这项奖励已兑现或已被清理")
            return
        }
        notify("已核销「${rec.prizeName}」")
        pushEverywhere()
    }

    fun settleAllMoney() {
        val cents = store.settleAllMoney()
        if (cents > 0) {
            notify("零花钱已结账，状态已同步")
            pushEverywhere()
        } else {
            notify("目前没有待结账的零花钱")
        }
    }

    fun redeemAllPending() {
        val count = store.redeemAllPending()
        if (count > 0) {
            notify("已一键核销 $count 项待兑现奖励")
            pushEverywhere()
        } else {
            notify("目前没有待兑现的奖励")
        }
    }

    fun deleteAllPendingRecords() {
        val count = store.deleteAllPendingRecords()
        if (count > 0) {
            notify("已删除 $count 项待兑现记录并同步到电视")
            pushEverywhere()
        } else {
            notify("目前没有待兑现的记录")
        }
    }

    fun clearAllWinRecords() {
        val count = store.clearAllWinRecords()
        if (count > 0) {
            notify("已清空全部 $count 条中奖记录并同步到电视")
            pushEverywhere()
        } else {
            notify("中奖记录已经是空的")
        }
    }

    fun toggleUnlimited() {
        store.updateConfig { it.copy(unlimitedChances = !it.unlimitedChances) }
        pushEverywhere()
    }

    fun toggleEqualProbability() {
        store.updateConfig { it.copy(equalProbability = !it.equalProbability) }
        pushEverywhere()
    }

    fun toggleSound() {
        store.updateConfig { it.copy(soundEnabled = !it.soundEnabled) }
        pushEverywhere()
    }

    fun toggleChargeSpin() {
        store.updateConfig { it.copy(chargeSpinEnabled = !it.chargeSpinEnabled) }
        pushEverywhere()
    }

    fun setDailyAutoChances(count: Int) {
        store.updateConfig { it.copy(dailyAutoChances = count.coerceIn(0, 5)) }
        pushEverywhere()
    }

    fun setLockMode(mode: LockMode) {
        store.updateConfig { it.copy(lockMode = mode) }
        pushEverywhere()
    }

    fun togglePrizeEnabled(prizeId: String) {
        val cur = raffleState.config.prizes
        val target = cur.firstOrNull { it.id == prizeId } ?: return
        if (target.enabled && cur.count { it.enabled } <= 4) {
            notify("转盘至少需要保留 4 个奖品")
            return
        }
        store.updateConfig { cfg ->
            cfg.copy(prizes = cfg.prizes.map { if (it.id == prizeId) it.copy(enabled = !it.enabled) else it })
        }
        pushEverywhere()
    }

    fun updatePrizeWeight(prizeId: String, newWeight: Int) {
        store.updateConfig { cfg ->
            cfg.copy(
                equalProbability = false,
                prizes = cfg.prizes.map { if (it.id == prizeId) it.copy(weight = newWeight.coerceIn(1, 300)) else it },
            )
        }
        pushEverywhere()
    }

    fun updatePrizeMeta(prizeId: String, name: String, shortName: String, icon: String) {
        store.updateConfig { cfg ->
            cfg.copy(
                prizes = cfg.prizes.map {
                    if (it.id == prizeId) it.copy(
                        name = name.trim().ifBlank { it.name },
                        shortName = shortName.trim().ifBlank { name.trim().take(5) },
                        icon = icon.trim().ifBlank { it.icon },
                    ) else it
                },
            )
        }
        notify("奖品已更新")
        pushEverywhere()
    }

    fun toggleExtraLibraryPrize(item: PrizeItem) {
        val exists = raffleState.config.prizes.any { it.id == item.id }
        store.updateConfig { cfg ->
            val next = if (exists) {
                if (cfg.prizes.size <= 4) cfg.prizes else cfg.prizes.filterNot { it.id == item.id }
            } else {
                cfg.prizes + item.copy(enabled = true)
            }
            cfg.copy(prizes = next)
        }
        notify(if (exists) "已从转盘移除「${item.shortName}」" else "已添加「${item.shortName}」到转盘")
        pushEverywhere()
    }

    fun resetDefaultPrizes() {
        store.updateConfig { cfg ->
            cfg.copy(
                prizes = DefaultPrizes.list,
                equalProbability = false,
            )
        }
        notify("已恢复默认 12 格奖品与阶梯概率")
        pushEverywhere()
    }

    fun saveAndTestWebDav(account: WebDavAccount, sendToTv: Boolean) {
        scope.launch {
            notify("正在验证 WebDAV 账号…")
            val verify = webDavSync.verify(account)
            verify.onFailure { err ->
                notify("验证失败：${err.message ?: "请检查地址与密码"}")
                return@launch
            }
            val saved = account.copy(enabled = true)
            store.saveWebDav(saved)
            val syncRes = webDavSync.sync(saved, store.state.value)
            syncRes.onSuccess { store.mergeRemote(it) }
            if (sendToTv && pairedTv != null) {
                lan.pushWebDavToTv(saved)
                    .onSuccess { notify("WebDAV 已同步，并已一键发送到电视") }
                    .onFailure { notify("手机端 WebDAV 已开启（电视未在线，下次连接后再发）") }
            } else {
                notify("WebDAV 云同步已开启并完成同步")
            }
        }
    }

    fun syncWebDav(showToast: Boolean) {
        val acc = webDavAccount
        if (!acc.enabled || !acc.isConfigured) return
        scope.launch {
            webDavSync.sync(acc, store.state.value)
                .onSuccess { merged ->
                    store.mergeRemote(merged)
                    if (showToast) notify("☁️ 云端同步完成")
                }
                .onFailure { err ->
                    if (showToast) notify("云端同步失败：${err.message ?: "网络异常"}")
                }
        }
    }

    private fun pushEverywhere() {
        if (pairedTv != null) syncWithTvNow(silent = true)
        syncWebDav(showToast = false)
    }

    fun remainingChances(): Int = RaffleEngine.remainingChances(raffleState.chanceEvents)

    private fun notify(msg: String) {
        statusBanner = msg
        bannerJob?.cancel()
        bannerJob = scope.launch {
            delay(2800)
            statusBanner = null
        }
    }

    companion object {
        private const val KEY_LOCK_POLICY = "phone_lock_policy_minutes"
        private const val KEY_LAST_ACTIVE_AT = "phone_last_active_at"
        private const val DEFAULT_LOCK_POLICY_MINUTES = 30

        private fun computeInitialLocked(prefs: android.content.SharedPreferences): Boolean {
            val policy = prefs.getInt(KEY_LOCK_POLICY, DEFAULT_LOCK_POLICY_MINUTES)
            if (policy == 0) return false
            if (policy < 0) return true
            val lastActive = prefs.getLong(KEY_LAST_ACTIVE_AT, 0L)
            if (lastActive <= 0L) return true
            return (System.currentTimeMillis() - lastActive) >= policy * 60_000L
        }
    }
}
