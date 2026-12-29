package com.starraffle.shared.sync

import com.starraffle.shared.model.ChanceEvent
import com.starraffle.shared.model.RaffleState
import com.starraffle.shared.model.WinRecord

/**
 * 双端防冲突合并引擎（TV 与手机共享）：
 * 1. 奖品与规则配置：比较 `updatedAt`，时间更新的一方生效。
 * 2. 抽奖次数流水：按唯一 `id` 取并集，不互相覆盖，避免离线发次数或抽奖被吞掉。
 * 3. 中奖记录：按唯一 `id` 取并集；核销时间与零花钱结账时间均为单向生效（任意一端标过已兑现即保留）。
 */
object SyncMerge {
    private const val MAX_EVENTS = 1500
    private const val MAX_RECORDS = 800

    fun merge(local: RaffleState, remote: RaffleState): RaffleState {
        val mergedConfig = if (remote.config.updatedAt > local.config.updatedAt) {
            remote.config
        } else {
            local.config
        }

        val eventMap = LinkedHashMap<String, ChanceEvent>()
        local.chanceEvents.forEach { eventMap[it.id] = it }
        remote.chanceEvents.forEach { eventMap.putIfAbsent(it.id, it) }
        val mergedEvents = eventMap.values
            .sortedWith(compareBy<ChanceEvent> { it.createdAt }.thenBy { it.id })
            .takeLast(MAX_EVENTS)

        val recordMap = LinkedHashMap<String, WinRecord>()
        local.winRecords.forEach { recordMap[it.id] = it }
        remote.winRecords.forEach { r ->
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
        val mergedRecords = recordMap.values
            .sortedWith(compareByDescending<WinRecord> { it.createdAt }.thenBy { it.id })
            .take(MAX_RECORDS)

        return RaffleState(
            config = mergedConfig,
            chanceEvents = mergedEvents,
            winRecords = mergedRecords,
        )
    }

    private fun minNonNull(a: Long?, b: Long?): Long? = when {
        a == null -> b
        b == null -> a
        else -> minOf(a, b)
    }
}
