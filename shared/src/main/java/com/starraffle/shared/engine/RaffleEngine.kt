package com.starraffle.shared.engine

import com.starraffle.shared.model.ChanceEvent
import com.starraffle.shared.model.PrizeItem
import com.starraffle.shared.model.RaffleConfig
import com.starraffle.shared.model.RaffleState
import com.starraffle.shared.model.WinRecord
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random

object RaffleEngine {
    private val defaultRandom = SecureRandom()

    fun activePrizes(config: RaffleConfig): List<PrizeItem> {
        val enabled = config.prizes.filter { it.enabled }
        return if (enabled.size >= 4) enabled else config.prizes.take(4)
    }

    fun effectiveWeight(prize: PrizeItem, equalProbability: Boolean): Int =
        if (equalProbability) 1 else prize.weight.coerceAtLeast(1)

    fun probabilityPercent(prize: PrizeItem, active: List<PrizeItem>, equalProbability: Boolean): Double {
        if (!prize.enabled) return 0.0
        val total = active.sumOf { effectiveWeight(it, equalProbability) }.coerceAtLeast(1)
        return effectiveWeight(prize, equalProbability) * 100.0 / total
    }

    fun pickPrizeIndex(config: RaffleConfig, random: Random = defaultRandom): Int {
        val active = activePrizes(config)
        val total = active.sumOf { effectiveWeight(it, config.equalProbability) }.coerceAtLeast(1)
        var cursor = random.nextInt(total)
        active.forEachIndexed { index, item ->
            cursor -= effectiveWeight(item, config.equalProbability)
            if (cursor < 0) return index
        }
        return active.lastIndex
    }

    /** 按时间顺序结算流水，确保单步不会跌到负数，离线合并后结果稳定 */
    fun remainingChances(events: List<ChanceEvent>): Int {
        var balance = 0
        val sorted = events.sortedWith(compareBy<ChanceEvent> { it.createdAt }.thenBy { it.id })
        for (e in sorted) {
            balance = if (e.reason == REASON_CLEAR) 0 else (balance + e.delta).coerceAtLeast(0)
        }
        return balance
    }

    fun todayDateKey(nowMillis: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))

    /**
     * 每日首次打开自动发放默认次数。
     * 使用固定编号 `daily_YYYY-MM-DD`，电视和手机同一天都打开时合并只算一次，不会重复发放。
     */
    fun ensureDailyGrant(
        state: RaffleState,
        deviceId: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): RaffleState {
        val daily = state.config.dailyAutoChances
        if (daily <= 0) return state
        val dailyId = "daily_${todayDateKey(nowMillis)}"
        if (state.chanceEvents.any { it.id == dailyId }) return state
        val event = ChanceEvent(
            id = dailyId,
            delta = daily,
            reason = REASON_DAILY,
            deviceId = deviceId,
            createdAt = nowMillis,
            note = "每日自动发放",
        )
        return state.copy(chanceEvents = state.chanceEvents + event)
    }

    fun unsettledMoneyCents(records: List<WinRecord>): Int =
        records.filter { it.moneyCents > 0 && it.moneySettledAt == null }.sumOf { it.moneyCents }

    fun totalMoneyCents(records: List<WinRecord>): Int =
        records.sumOf { it.moneyCents }

    fun pendingRedeemCount(records: List<WinRecord>): Int =
        records.count { !it.isRedeemed }

    const val REASON_DAILY = "daily"
    const val REASON_SPIN = "spin"
    const val REASON_PARENT_GRANT = "parent_grant"
    const val REASON_CLEAR = "clear"
}
