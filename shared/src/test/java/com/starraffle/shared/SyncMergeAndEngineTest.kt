package com.starraffle.shared

import com.starraffle.shared.engine.RaffleEngine
import com.starraffle.shared.model.ChanceEvent
import com.starraffle.shared.model.DefaultPrizes
import com.starraffle.shared.model.PrizeTier
import com.starraffle.shared.model.RaffleConfig
import com.starraffle.shared.model.RaffleState
import com.starraffle.shared.model.WinRecord
import com.starraffle.shared.model.formatYuan
import com.starraffle.shared.sync.RaffleJson
import com.starraffle.shared.sync.SyncMerge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergeAndEngineTest {

    @Test
    fun defaultPrizesMatchConfirmedWeightsAndMonotonicOrder() {
        val prizes = DefaultPrizes.list
        assertEquals(12, prizes.size)
        assertEquals(1000, prizes.sumOf { it.weight })

        val byId = prizes.associateBy { it.id }
        // 零花钱严格递减
        assertTrue(byId.getValue("p05").weight > byId.getValue("p1").weight)
        assertTrue(byId.getValue("p1").weight > byId.getValue("p2").weight)
        assertTrue(byId.getValue("p2").weight > byId.getValue("p5").weight)
        assertTrue(byId.getValue("p5").weight > byId.getValue("p10").weight)
        // 娱乐时间严格递减：电视10分 > 电视15分 > 电视20分 > 游戏30分
        assertTrue(byId.getValue("tv10").weight > byId.getValue("tv15").weight)
        assertTrue(byId.getValue("tv15").weight > byId.getValue("tv20").weight)
        assertTrue(byId.getValue("tv20").weight > byId.getValue("game30").weight)
        // 零食 > 电视15分 > 电视20分 > 5元 > 游戏30分 > 10元 > 肯德基
        assertTrue(byId.getValue("snack").weight > byId.getValue("tv15").weight)
        assertTrue(byId.getValue("tv20").weight > byId.getValue("p5").weight)
        assertTrue(byId.getValue("p5").weight > byId.getValue("game30").weight)
        assertTrue(byId.getValue("game30").weight > byId.getValue("p10").weight)
        assertTrue(byId.getValue("p10").weight > byId.getValue("kfc").weight)
    }

    @Test
    fun offlineTwoWayMergePreservesBothDevicesChanges() {
        val baseDaily = ChanceEvent("daily_2026-12-29", 3, RaffleEngine.REASON_DAILY, "tv_1", 1000L)
        val oldWin = WinRecord("win_old", "snack", "奖励 1 包零食", "1 包零食", "🍿", 0, PrizeTier.GOOD, "tv_1", 900L)

        // 电视离线抽了 1 次，中了 0.5 元
        val tvSpin = ChanceEvent("ev_spin_1", -1, RaffleEngine.REASON_SPIN, "tv_1", 2000L)
        val tvWin = WinRecord("win_new", "p05", "奖励 0.5 元", "0.5 元", "💴", 50, PrizeTier.NORMAL, "tv_1", 2000L)
        val tvState = RaffleState(
            config = RaffleConfig(updatedAt = 100L),
            chanceEvents = listOf(baseDaily, tvSpin),
            winRecords = listOf(tvWin, oldWin),
        )

        // 手机离线给孩子发了 +2 次、核销了旧零食，并更新了配置
        val phoneGrant = ChanceEvent("ev_grant_1", 2, RaffleEngine.REASON_PARENT_GRANT, "phone_1", 2100L, "写完作业")
        val phoneState = RaffleState(
            config = RaffleConfig(dailyAutoChances = 2, updatedAt = 300L),
            chanceEvents = listOf(baseDaily, phoneGrant),
            winRecords = listOf(oldWin.copy(redeemedAt = 2200L)),
        )

        val merged = SyncMerge.merge(tvState, phoneState)

        // 3 - 1 + 2 = 4 次，不丢不吞
        assertEquals(4, RaffleEngine.remainingChances(merged.chanceEvents))
        // 两条记录都在，旧零食保持已兑现
        assertEquals(2, merged.winRecords.size)
        assertTrue(merged.winRecords.first { it.id == "win_old" }.isRedeemed)
        // 配置取更新的手机端
        assertEquals(2, merged.config.dailyAutoChances)
        // 0.5 元格式化正确
        assertEquals("0.5", formatYuan(RaffleEngine.unsettledMoneyCents(merged.winRecords)))
    }

    @Test
    fun jsonRoundTripPreservesState() {
        val state = RaffleState(
            config = RaffleConfig(parentPin = "2580", updatedAt = 999L),
            chanceEvents = listOf(ChanceEvent("e1", 3, RaffleEngine.REASON_DAILY, "tv", 10L)),
            winRecords = listOf(WinRecord("w1", "p05", "奖励 0.5 元", "0.5 元", "🪙", 50, PrizeTier.NORMAL, "tv", 20L, redeemedAt = 30L)),
        )
        val encoded = RaffleJson.encodeState(state).toString()
        val decoded = RaffleJson.decodeState(encoded)
        assertEquals(state, decoded)
        assertEquals("2580", decoded.config.parentPin)
    }
}
