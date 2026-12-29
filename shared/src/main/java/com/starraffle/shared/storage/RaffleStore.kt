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
import java.util.UUID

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
 * 所有写操作都在同步锁内先落盘（临时文件替换）再通知 [state]。
 */
class RaffleStore(context: Context, private val devicePrefix: String) {
    private val appContext = context.applicationContext
    private val stateFile = File(appContext.filesDir, "star_raffle_state.json")
    private val prefs = appContext.getSharedPreferences("star_raffle_meta", Context.MODE_PRIVATE)
    private val lock = Any()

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
            config = if (!clearAll && cur.config.unlimitedChances) {
                cur.config.copy(unlimitedChances = false, updatedAt = now)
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
                rec.copy(redeemedAt = now).also { target = it }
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
        val loaded = runCatching {
            if (stateFile.exists()) RaffleJson.decodeState(stateFile.readText()) else RaffleState()
        }.getOrDefault(RaffleState())
        val withDaily = RaffleEngine.ensureDailyGrant(loaded, deviceId)
        if (!stateFile.exists() || withDaily != loaded) {
            runCatching { writeAtomically(withDaily) }
        }
        return withDaily
    }

    private fun persistAndEmit(next: RaffleState) {
        writeAtomically(next)
        _state.value = next
    }

    private fun writeAtomically(next: RaffleState) {
        val tmp = File(appContext.filesDir, "star_raffle_state.tmp")
        tmp.writeText(RaffleJson.encodeState(next).toString())
        if (!tmp.renameTo(stateFile)) {
            stateFile.writeText(RaffleJson.encodeState(next).toString())
            tmp.delete()
        }
    }
}
