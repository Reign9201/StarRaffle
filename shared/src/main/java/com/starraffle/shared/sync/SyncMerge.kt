package com.starraffle.shared.sync

import com.starraffle.shared.engine.RaffleEngine
import com.starraffle.shared.model.ChanceEvent
import com.starraffle.shared.model.RaffleState
import com.starraffle.shared.model.WinRecord

/**
 * 双端防冲突合并引擎（TV 与手机共享）：
 * 1. 奖品与规则配置：比较 `updatedAt`，时间更新的一方生效。
 * 2. 抽奖次数流水：按唯一 `id` 取并集，不互相覆盖；超上限裁剪时自动折叠旧流水余额，避免剩余次数漂移。
 * 3. 中奖记录：按唯一 `id` 取并集；核销与结账时间单向生效；超上限裁剪时优先保留所有未兑现和未结零花钱记录。
 */
object SyncMerge {
    internal const val MAX_EVENTS = 1500
    internal const val MAX_RECORDS = 800
    private const val MAX_DELETED_IDS = 600

    fun merge(local: RaffleState, remote: RaffleState): RaffleState {
        val mergedConfig = if (remote.config.updatedAt > local.config.updatedAt) {
            remote.config
        } else {
            local.config
        }

        val eventMap = LinkedHashMap<String, ChanceEvent>()
        local.chanceEvents.forEach { if (it.id.isNotBlank()) eventMap[it.id] = it }
        remote.chanceEvents.forEach { if (it.id.isNotBlank()) eventMap.putIfAbsent(it.id, it) }
        val sortedEvents = eventMap.values
            .sortedWith(compareBy<ChanceEvent> { it.createdAt }.thenBy { it.id })
        val mergedEvents = pruneEventsPreservingBalance(sortedEvents)

        val clearedBefore = maxOf(local.recordsClearedBefore, remote.recordsClearedBefore)
        val deletedIds = LinkedHashSet<String>()
        local.deletedRecordIds.forEach { if (it.isNotBlank()) deletedIds.add(it) }
        remote.deletedRecordIds.forEach { if (it.isNotBlank()) deletedIds.add(it) }
        val boundedDeletedIds = if (deletedIds.size > MAX_DELETED_IDS) {
            deletedIds.toList().takeLast(MAX_DELETED_IDS).toCollection(LinkedHashSet())
        } else {
            deletedIds
        }

        val recordMap = LinkedHashMap<String, WinRecord>()
        local.winRecords.forEach {
            if (it.id.isNotBlank() && it.createdAt > clearedBefore && it.id !in boundedDeletedIds) {
                recordMap[it.id] = it
            }
        }
        remote.winRecords.forEach { r ->
            if (r.id.isBlank() || r.createdAt <= clearedBefore || r.id in boundedDeletedIds) return@forEach
            val existing = recordMap[r.id]
            recordMap[r.id] = if (existing == null) {
                r
            } else {
                existing.copy(
                    redeemedAt = minNonNull(existing.redeemedAt, r.redeemedAt),
                    moneySettledAt = minNonNull(existing.moneySettledAt, r.moneySettledAt),
                )
            }
        }
        val sortedRecords = recordMap.values
            .sortedWith(compareByDescending<WinRecord> { it.createdAt }.thenBy { it.id })
        val mergedRecords = pruneRecordsPreservingActive(sortedRecords)

        return RaffleState(
            config = mergedConfig,
            chanceEvents = mergedEvents,
            winRecords = mergedRecords,
            recordsClearedBefore = clearedBefore,
            deletedRecordIds = boundedDeletedIds,
        )
    }

    /**
     * 超出 [MAX_EVENTS] 时裁剪最旧流水：把被裁剪区间的最终余额折叠成一条确定性结转事件，
     * 确保 `remainingChances()` 在裁剪前后完全一致，不会因为丢掉早期发放流水而余额归零或跳变。
     */
    private fun pruneEventsPreservingBalance(sorted: List<ChanceEvent>): List<ChanceEvent> {
        if (sorted.size <= MAX_EVENTS) return sorted
        val cutIndex = sorted.size - (MAX_EVENTS - 1)
        val dropped = sorted.subList(0, cutIndex)
        val kept = sorted.subList(cutIndex, sorted.size)
        val carryBalance = RaffleEngine.remainingChances(dropped)
        if (carryBalance <= 0) return kept
        val lastDropped = dropped.last()
        val carryEvent = ChanceEvent(
            id = "carry_${lastDropped.createdAt}_${lastDropped.id}",
            delta = carryBalance,
            reason = RaffleEngine.REASON_PARENT_GRANT,
            deviceId = "merge",
            createdAt = lastDropped.createdAt,
            note = "历史余额结转",
        )
        return listOf(carryEvent) + kept
    }

    /** 超出 [MAX_RECORDS] 时，优先保留全部「未兑现」或「未结零花钱」记录，仅裁剪最旧的已结清记录。 */
    private fun pruneRecordsPreservingActive(sorted: List<WinRecord>): List<WinRecord> {
        if (sorted.size <= MAX_RECORDS) return sorted
        val active = sorted.filter { !it.isRedeemed || (it.moneyCents > 0 && it.moneySettledAt == null) }
        val completed = sorted.filter { it.isRedeemed && (it.moneyCents == 0 || it.moneySettledAt != null) }
        val roomForCompleted = (MAX_RECORDS - active.size).coerceAtLeast(0)
        return (active + completed.take(roomForCompleted))
            .sortedWith(compareByDescending<WinRecord> { it.createdAt }.thenBy { it.id })
    }

    private fun minNonNull(a: Long?, b: Long?): Long? = when {
        a == null -> b
        b == null -> a
        else -> minOf(a, b)
    }
}
