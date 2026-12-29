package com.starraffle.shared.storage

import android.content.Context
import com.starraffle.shared.engine.RaffleEngine
import com.starraffle.shared.model.ChanceEvent
import com.starraffle.shared.model.PrizeItem
import com.starraffle.shared.model.RaffleConfig
import com.starraffle.shared.model.RaffleState
import com.starraffle.shared.model.WebDavAccount
import com.starraffle.shared.model.WinRecord
import com.starraffle.shared.sync.RaffleJson
import com.starraffle.shared.sync.SyncMerge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

data class SpinCommitResult(
    val prizeIndex: Int,
    val prize: PrizeItem,
    val record: WinRecord?,
)

data class MergeNotice(
    val addedGrantCount: Int,
    val praiseNote: String?,
    val configUpdated: Boolean,
    val redeemedCount: Int,
)

/**
 * 本地原子持久化状态仓库（TV 与手机端共用）。
 * - 内存状态在同步锁内立即更新并通知 [state]，避免主线程阻塞在闪存 `fsync` 上造成掉帧或 ANR；
 * - 磁盘持久化通过单线程串行 I/O 队列按序落盘（备份 `.bak` + 临时文件 `fsync` + 原子重命名），并自动合并连续写入。
 */
class RaffleStore(context: Context, private val devicePrefix: String) {
    private val appContext = context.applicationContext
    private val stateFile = File(appContext.filesDir, "star_raffle_state.json")
    private val backupFile = File(appContext.filesDir, "star_raffle_state.bak")
    private val prefs = appContext.getSharedPreferences("star_raffle_meta", Context.MODE_PRIVATE)
    private val lock = Any()
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "starraffle-store-io").apply { isDaemon = true }
    }
    private val pendingWrite = AtomicReference<RaffleState?>(null)

    val deviceId: String = prefs.getString("device_id", null) ?: run {
        val id = "${devicePrefix}_${UUID.randomUUID().toString().take(8)}"
        prefs.edit().putString("device_id", id).apply()
        id
    }

    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<RaffleState> = _state.asStateFlow()

    private val _webDav = MutableStateFlow(loadWebDav())
    val webDav: StateFlow<WebDavAccount> = _webDav.asStateFlow()

    fun refreshDailyGrant(): Boolean = synchronized(lock) {
        val cur = _state.value
        val next = RaffleEngine.ensureDailyGrant(cur, deviceId)
        if (next === cur) return false
        persistAndEmit(next)
        true
    }

    fun spinAndCommit(): SpinCommitResult? = synchronized(lock) {
        val cur = RaffleEngine.ensureDailyGrant(_state.value, deviceId)
        val remaining = RaffleEngine.remainingChances(cur.chanceEvents)
        if (!cur.config.unlimitedChances && remaining <= 0) return null

        val active = RaffleEngine.activePrizes(cur.config)
        val winIndex = RaffleEngine.pickPrizeIndex(cur.config)
        val prize = active[winIndex]
        val now = System.currentTimeMillis()

        val nextEvents = if (!cur.config.unlimitedChances && !prize.freeSpin) {
            cur.chanceEvents + ChanceEvent(
                id = "ev_${now}_${UUID.randomUUID().toString().take(6)}",
                delta = -1,
                reason = RaffleEngine.REASON_SPIN,
                deviceId = deviceId,
                createdAt = now,
                note = "抽奖：${prize.shortName}",
            )
        } else {
            cur.chanceEvents
        }

        val record = if (!prize.freeSpin) {
            WinRecord(
                id = "win_${now}_${UUID.randomUUID().toString().take(6)}",
                prizeId = prize.id,
                prizeName = prize.name,
                shortName = prize.shortName,
                icon = prize.icon,
                moneyCents = prize.moneyCents,
                tier = prize.tier,
                deviceId = deviceId,
                createdAt = now,
            )
        } else {
            null
        }

        val nextRecords = if (record != null) listOf(record) + cur.winRecords else cur.winRecords
        persistAndEmit(cur.copy(chanceEvents = nextEvents, winRecords = nextRecords))
        SpinCommitResult(winIndex, prize, record)
    }

    fun grantChances(delta: Int, note: String = "", clearAll: Boolean = false): Int = synchronized(lock) {
        val cur = _state.value
        val now = System.currentTimeMillis()
        val event = if (clearAll) {
            ChanceEvent(
                id = "ev_${now}_${UUID.randomUUID().toString().take(6)}",
                delta = 0,
                reason = RaffleEngine.REASON_CLEAR,
                deviceId = deviceId,
                createdAt = now,
                note = note.ifBlank { "家长清空剩余次数" },
            )
        } else {
            ChanceEvent(
                id = "ev_${now}_${UUID.randomUUID().toString().take(6)}",
                delta = delta,
                reason = RaffleEngine.REASON_PARENT_GRANT,
                deviceId = deviceId,
                createdAt = now,
                note = note,
            )
        }
        val next = cur.copy(
            config = if (cur.config.unlimitedChances) {
                // 无论是「清零」还是手动发放具体次数，都关闭无限次模式，确保结果符合家长预期
                cur.config.copy(
                    unlimitedChances = false,
                    updatedAt = maxOf(now, cur.config.updatedAt + 1L),
                )
            } else {
                cur.config
            },
            chanceEvents = cur.chanceEvents + event,
        )
        persistAndEmit(next)
        RaffleEngine.remainingChances(next.chanceEvents)
    }

    fun redeemRecord(recordId: String): WinRecord? = synchronized(lock) {
        val cur = _state.value
        val now = System.currentTimeMillis()
        var target: WinRecord? = null
        val updated = cur.winRecords.map { rec ->
            if (rec.id == recordId && rec.redeemedAt == null) {
                rec.copy(
                    redeemedAt = now,
                    moneySettledAt = if (rec.moneyCents > 0) (rec.moneySettledAt ?: now) else rec.moneySettledAt,
                ).also { target = it }
            } else {
                rec
            }
        }
        if (target != null) {
            persistAndEmit(cur.copy(winRecords = updated))
        }
        target
    }

    fun settleAllMoney(): Int = synchronized(lock) {
        val cur = _state.value
        val now = System.currentTimeMillis()
        var settledCents = 0
        val updated = cur.winRecords.map { rec ->
            if (rec.moneyCents > 0 && rec.moneySettledAt == null) {
                settledCents += rec.moneyCents
                rec.copy(
                    moneySettledAt = now,
                    redeemedAt = rec.redeemedAt ?: now,
                )
            } else {
                rec
            }
        }
        if (settledCents > 0) {
            persistAndEmit(cur.copy(winRecords = updated))
        }
        settledCents
    }

    /** 一键将所有「待兑现」奖品标为已兑现（含零花钱一并结清），保留历史记录。 */
    fun redeemAllPending(): Int = synchronized(lock) {
        val cur = _state.value
        val now = System.currentTimeMillis()
        var count = 0
        val updated = cur.winRecords.map { rec ->
            if (!rec.isRedeemed || (rec.moneyCents > 0 && rec.moneySettledAt == null)) {
                count++
                rec.copy(
                    redeemedAt = rec.redeemedAt ?: now,
                    moneySettledAt = if (rec.moneyCents > 0) (rec.moneySettledAt ?: now) else rec.moneySettledAt,
                )
            } else {
                rec
            }
        }
        if (count > 0) {
            persistAndEmit(cur.copy(winRecords = updated))
        }
        count
    }

    /** 彻底删除所有「待兑现」记录（保留已兑现历史），写入删除墓碑避免双端同步复活。 */
    fun deleteAllPendingRecords(): Int = synchronized(lock) {
        val cur = _state.value
        val pendingIds = cur.winRecords.filter { !it.isRedeemed }.map { it.id }
        if (pendingIds.isEmpty()) return 0
        val nextDeleted = (cur.deletedRecordIds + pendingIds).toList().takeLast(600).toCollection(LinkedHashSet())
        val kept = cur.winRecords.filter { it.isRedeemed }
        persistAndEmit(cur.copy(winRecords = kept, deletedRecordIds = nextDeleted))
        pendingIds.size
    }

    /** 彻底清空全部中奖记录与账本（适合清理调试测试数据），推进清理水位线防止旧数据同步复活。 */
    fun clearAllWinRecords(): Int = synchronized(lock) {
        val cur = _state.value
        val count = cur.winRecords.size
        val now = System.currentTimeMillis()
        val maxCreated = cur.winRecords.maxOfOrNull { it.createdAt } ?: 0L
        val watermark = maxOf(now, maxCreated, cur.recordsClearedBefore)
        if (count == 0 && watermark == cur.recordsClearedBefore) return 0
        persistAndEmit(
            cur.copy(
                winRecords = emptyList(),
                recordsClearedBefore = watermark,
                deletedRecordIds = emptySet(),
            ),
        )
        count
    }

    fun updateConfig(transform: (RaffleConfig) -> RaffleConfig) = synchronized(lock) {
        val cur = _state.value
        val now = maxOf(System.currentTimeMillis(), cur.config.updatedAt + 1L)
        val nextConfig = transform(cur.config).copy(updatedAt = now)
        persistAndEmit(cur.copy(config = nextConfig))
    }

    fun mergeRemote(remote: RaffleState): MergeNotice = synchronized(lock) {
        val before = _state.value
        val merged = SyncMerge.merge(before, remote)

        val beforeIds = before.chanceEvents.mapTo(HashSet()) { it.id }
        val newGrants = merged.chanceEvents.filter {
            it.id !in beforeIds && it.reason == RaffleEngine.REASON_PARENT_GRANT && it.delta > 0
        }
        val addedGrantCount = newGrants.sumOf { it.delta }
        val praiseNote = newGrants.lastOrNull { it.note.isNotBlank() }?.note

        val beforeRedeemed = before.winRecords.count { it.isRedeemed }
        val afterRedeemed = merged.winRecords.count { it.isRedeemed }
        val configUpdated = merged.config.updatedAt > before.config.updatedAt

        if (merged != before) {
            persistAndEmit(merged)
        }
        MergeNotice(
            addedGrantCount = addedGrantCount,
            praiseNote = praiseNote,
            configUpdated = configUpdated,
            redeemedCount = (afterRedeemed - beforeRedeemed).coerceAtLeast(0),
        )
    }

    fun saveWebDav(account: WebDavAccount) = synchronized(lock) {
        prefs.edit().putString("webdav_json", RaffleJson.encodeWebDav(account).toString()).apply()
        _webDav.value = account
    }

    private fun loadWebDav(): WebDavAccount {
        val raw = prefs.getString("webdav_json", null) ?: return WebDavAccount()
        return runCatching { RaffleJson.decodeWebDav(JSONObject(raw)) }.getOrDefault(WebDavAccount())
    }

    private fun loadInitial(): RaffleState {
        val loaded = readValidState(stateFile)
            ?: readValidState(backupFile)
            ?: RaffleState()
        // 若用户从未手动编辑过默认奖品（updatedAt == 1L），覆盖升级时平滑刷新为最新默认 12 格
        val migrated = if (loaded.config.updatedAt <= 1L && loaded.config.prizes.any { it.id == "sticker" }) {
            loaded.copy(config = loaded.config.copy(prizes = com.starraffle.shared.model.DefaultPrizes.list))
        } else {
            loaded
        }
        val withDaily = RaffleEngine.ensureDailyGrant(migrated, deviceId)
        if (!stateFile.exists() || withDaily != loaded) {
            runCatching { writeAtomically(withDaily) }
        }
        return withDaily
    }

    private fun readValidState(file: File): RaffleState? {
        if (!file.isFile || file.length() == 0L) return null
        return runCatching { RaffleJson.decodeState(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    private fun persistAndEmit(next: RaffleState) {
        _state.value = next
        pendingWrite.set(next)
        ioExecutor.execute {
            val snapshot = pendingWrite.getAndSet(null) ?: return@execute
            runCatching { writeAtomically(snapshot) }
        }
    }

    /** 退出前确保最后一次内存变更已安全刷盘 */
    fun flushPendingSync() {
        runCatching {
            ioExecutor.submit {
                val snapshot = pendingWrite.getAndSet(null) ?: return@submit
                runCatching { writeAtomically(snapshot) }
            }.get()
        }
    }

    /**
     * 抗断电原子写入：
     * 1. 先把上一份确认完好的主文件备份到 `.bak` 并刷盘；
     * 2. 把新内容写入 `.tmp` 并调用 `fd.sync()` 强制落盘到闪存（避免电视直接拔电源丢缓存）；
     * 3. 通过原子 `renameTo` 替换主文件。
     */
    private fun writeAtomically(next: RaffleState) {
        val bytes = RaffleJson.encodeState(next).toString().toByteArray(Charsets.UTF_8)
        if (stateFile.isFile && stateFile.length() > 0L) {
            runCatching { writeAndSync(backupFile, stateFile.readBytes()) }
        }
        val tmp = File(appContext.filesDir, "star_raffle_state.tmp")
        writeAndSync(tmp, bytes)
        if (!tmp.renameTo(stateFile)) {
            writeAndSync(stateFile, bytes)
            tmp.delete()
        }
    }

    private fun writeAndSync(file: File, bytes: ByteArray) {
        FileOutputStream(file).use { fos ->
            fos.write(bytes)
            fos.flush()
            fos.fd.sync()
        }
    }
}
