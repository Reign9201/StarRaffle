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
    fun jsonRoundTripPreservesStateAndMigratesLegacyCoinIcon() {
        val state = RaffleState(
            config = RaffleConfig(parentPin = "2580", updatedAt = 999L),
            chanceEvents = listOf(ChanceEvent("e1", 3, RaffleEngine.REASON_DAILY, "tv", 10L)),
            winRecords = listOf(WinRecord("w1", "p05", "奖励 0.5 元", "0.5 元", "💴", 50, PrizeTier.NORMAL, "tv", 20L, redeemedAt = 30L)),
        )
        val encoded = RaffleJson.encodeState(state).toString()
        val decoded = RaffleJson.decodeState(encoded)
        assertEquals(state, decoded)
        assertEquals("2580", decoded.config.parentPin)

        // 模拟旧版本保存的 🪙 记录，反序列化后自动转为 💴
        val legacyJson = encoded.replace("💴", "🪙")
        val migrated = RaffleJson.decodeState(legacyJson)
        assertEquals("💴", migrated.winRecords.first().icon)
        assertEquals("💴", migrated.config.prizes.first { it.id == "p05" }.icon)
    }

    @Test
    fun syncMergePruningPreservesChanceBalanceAndUnredeemedRecords() {
        // 构造 1600 条流水：前 100 条累计发放 +25 次，后 1500 条交替 +1 / -1（净变化 0），最终余额应始终保持 25
        val events = mutableListOf<ChanceEvent>()
        for (i in 0 until 25) {
            events.add(ChanceEvent("grant_$i", 1, RaffleEngine.REASON_PARENT_GRANT, "phone", 1000L + i))
        }
        for (i in 0 until 1560) {
            val delta = if (i % 2 == 0) 1 else -1
            val reason = if (delta > 0) RaffleEngine.REASON_PARENT_GRANT else RaffleEngine.REASON_SPIN
            events.add(ChanceEvent("ev_$i", delta, reason, "tv", 5000L + i))
        }
        val expectedBalance = RaffleEngine.remainingChances(events)
        assertEquals(25, expectedBalance)

        // 构造 850 条中奖记录：最老的 5 条仍是未兑现或未结现金，裁剪时必须完整保留
        val records = mutableListOf<WinRecord>()
        for (i in 0 until 5) {
            records.add(
                WinRecord("old_unredeemed_$i", "p5", "奖励 5 元", "5 元", "💸", 500, PrizeTier.BIG, "tv", 100L + i, redeemedAt = null),
            )
        }
        for (i in 0 until 845) {
            records.add(
                WinRecord("done_$i", "snack", "奖励 1 包零食", "1 包零食", "🍿", 0, PrizeTier.GOOD, "tv", 10_000L + i, redeemedAt = 20_000L + i),
            )
        }

        val merged = SyncMerge.merge(RaffleState(chanceEvents = events, winRecords = records), RaffleState())
        assertEquals(expectedBalance, RaffleEngine.remainingChances(merged.chanceEvents))
        assertTrue(merged.chanceEvents.size <= SyncMerge.MAX_EVENTS)
        assertEquals(SyncMerge.MAX_RECORDS, merged.winRecords.size)
        for (i in 0 until 5) {
            assertTrue("old_unredeemed_$i 应被保留", merged.winRecords.any { it.id == "old_unredeemed_$i" })
        }
    }

    @Test
    fun jsonDecodeSkipsBlankIdEntries() {
        val raw = """
            {
              "version": 1,
              "chanceEvents": [
                {"id": "", "delta": 99, "reason": "parent_grant", "deviceId": "x", "createdAt": 1},
                {"id": "ok_1", "delta": 2, "reason": "parent_grant", "deviceId": "x", "createdAt": 2}
              ],
              "winRecords": [
                {"id": " ", "prizeId": "p1", "prizeName": "坏数据", "createdAt": 1},
                {"id": "w_ok", "prizeId": "p1", "prizeName": "奖励 1 元", "icon": "💰", "moneyCents": 100, "createdAt": 2}
              ]
            }
        """.trimIndent()
        val decoded = RaffleJson.decodeState(raw)
        assertEquals(1, decoded.chanceEvents.size)
        assertEquals(2, RaffleEngine.remainingChances(decoded.chanceEvents))
        assertEquals(1, decoded.winRecords.size)
        assertEquals("w_ok", decoded.winRecords.first().id)
    }

    @Test
    fun deletedPendingAndClearedWatermarkNeverResurrectOnMerge() {
        val pendingOld = WinRecord("w_pend", "p1", "奖励 1 元", "1 元", "💰", 100, PrizeTier.NORMAL, "tv", 1000L)
        val redeemedOld = WinRecord("w_done", "snack", "奖励 1 包零食", "1 包零食", "🍿", 0, PrizeTier.GOOD, "tv", 1100L, redeemedAt = 1200L)
        val tvBefore = RaffleState(winRecords = listOf(redeemedOld, pendingOld))

        // 场景 1：手机端删除待兑现记录（墓碑），与电视旧数据合并后不会复活，且已兑现记录完整保留
        val phoneDeletedPending = RaffleState(
            winRecords = listOf(redeemedOld),
            deletedRecordIds = setOf("w_pend"),
        )
        val merged1 = SyncMerge.merge(phoneDeletedPending, tvBefore)
        assertEquals(1, merged1.winRecords.size)
        assertEquals("w_done", merged1.winRecords.first().id)
        assertTrue("w_pend" in merged1.deletedRecordIds)

        // 场景 2：手机端清空全部记录（水位线 2000L），电视端旧记录丢弃，但清空之后新抽中的 3000L 记录正常保留
        val freshWin = WinRecord("w_new", "p2", "奖励 2 元", "2 元", "💵", 200, PrizeTier.NORMAL, "tv", 3000L)
        val tvWithFresh = RaffleState(winRecords = listOf(freshWin, redeemedOld, pendingOld))
        val phoneCleared = RaffleState(winRecords = emptyList(), recordsClearedBefore = 2000L)
        val merged2 = SyncMerge.merge(phoneCleared, tvWithFresh)
        assertEquals(1, merged2.winRecords.size)
        assertEquals("w_new", merged2.winRecords.first().id)
        assertEquals(2000L, merged2.recordsClearedBefore)

        // JSON 往返保留水位线和删除墓碑
        val roundTrip = RaffleJson.decodeState(RaffleJson.encodeState(merged1).toString())
        assertEquals(merged1, roundTrip)
    }
}
