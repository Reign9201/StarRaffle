package com.starraffle.shared.sync

import com.starraffle.shared.model.ChanceEvent
import com.starraffle.shared.model.DefaultPrizes
import com.starraffle.shared.model.LockMode
import com.starraffle.shared.model.PrizeItem
import com.starraffle.shared.model.PrizeTier
import com.starraffle.shared.model.RaffleConfig
import com.starraffle.shared.model.RaffleState
import com.starraffle.shared.model.WebDavAccount
import com.starraffle.shared.model.WinRecord
import org.json.JSONArray
import org.json.JSONObject

object RaffleJson {
    fun encodeState(state: RaffleState): JSONObject = JSONObject()
        .put("version", 1)
        .put("config", encodeConfig(state.config))
        .put("chanceEvents", JSONArray().apply { state.chanceEvents.forEach { put(encodeEvent(it)) } })
        .put("winRecords", JSONArray().apply { state.winRecords.forEach { put(encodeRecord(it)) } })
        .apply {
            if (state.recordsClearedBefore > 0L) put("recordsClearedBefore", state.recordsClearedBefore)
            if (state.deletedRecordIds.isNotEmpty()) put("deletedRecordIds", JSONArray(state.deletedRecordIds.toList()))
        }

    fun decodeState(raw: String): RaffleState = decodeState(JSONObject(raw))

    fun decodeState(json: JSONObject): RaffleState {
        val config = json.optJSONObject("config")?.let(::decodeConfig) ?: RaffleConfig()
        val events = mutableListOf<ChanceEvent>()
        val eventArr = json.optJSONArray("chanceEvents")
        if (eventArr != null) {
            for (i in 0 until eventArr.length()) {
                eventArr.optJSONObject(i)?.let { obj ->
                    val ev = decodeEvent(obj)
                    if (ev.id.isNotBlank()) events.add(ev)
                }
            }
        }
        val records = mutableListOf<WinRecord>()
        val recArr = json.optJSONArray("winRecords")
        if (recArr != null) {
            for (i in 0 until recArr.length()) {
                recArr.optJSONObject(i)?.let { obj ->
                    val rec = decodeRecord(obj)
                    if (rec.id.isNotBlank()) records.add(rec)
                }
            }
        }
        val clearedBefore = json.optLong("recordsClearedBefore", 0L).coerceAtLeast(0L)
        val deletedIds = LinkedHashSet<String>()
        val delArr = json.optJSONArray("deletedRecordIds")
        if (delArr != null) {
            for (i in 0 until delArr.length()) {
                val id = delArr.optString(i, "")
                if (id.isNotBlank()) deletedIds.add(id)
            }
        }
        return RaffleState(
            config = config,
            chanceEvents = events,
            winRecords = records.filter { it.createdAt > clearedBefore && it.id !in deletedIds },
            recordsClearedBefore = clearedBefore,
            deletedRecordIds = deletedIds,
        )
    }

    fun encodeConfig(c: RaffleConfig): JSONObject = JSONObject()
        .put("prizes", JSONArray().apply { c.prizes.forEach { put(encodePrize(it)) } })
        .put("equalProbability", c.equalProbability)
        .put("dailyAutoChances", c.dailyAutoChances)
        .put("unlimitedChances", c.unlimitedChances)
        .put("chargeSpinEnabled", c.chargeSpinEnabled)
        .put("soundEnabled", c.soundEnabled)
        .put("lockMode", c.lockMode.name)
        .put("parentPin", c.parentPin)
        .put("dpadSecret", JSONArray(c.dpadSecret))
        .put("updatedAt", c.updatedAt)

    fun decodeConfig(json: JSONObject): RaffleConfig {
        val prizes = mutableListOf<PrizeItem>()
        val arr = json.optJSONArray("prizes")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { prizes.add(decodePrize(it)) }
            }
        }
        val secretArr = json.optJSONArray("dpadSecret")
        val secret = if (secretArr != null && secretArr.length() == 4) {
            (0 until 4).map { secretArr.optString(it, "UP") }
        } else {
            listOf("UP", "UP", "DOWN", "DOWN")
        }
        val pin = json.optString("parentPin", RaffleConfig.DEFAULT_PARENT_PIN)
            .filter { it.isDigit() }
            .take(4)
            .takeIf { it.length == 4 }
            ?: RaffleConfig.DEFAULT_PARENT_PIN
        return RaffleConfig(
            prizes = if (prizes.size >= 4) prizes else DefaultPrizes.list,
            equalProbability = json.optBoolean("equalProbability", false),
            dailyAutoChances = json.optInt("dailyAutoChances", 3).coerceIn(0, 10),
            unlimitedChances = json.optBoolean("unlimitedChances", false),
            chargeSpinEnabled = json.optBoolean("chargeSpinEnabled", true),
            soundEnabled = json.optBoolean("soundEnabled", true),
            lockMode = LockMode.fromName(json.optString("lockMode")),
            parentPin = pin,
            dpadSecret = secret,
            updatedAt = json.optLong("updatedAt", 1L),
        )
    }

    fun encodePrize(p: PrizeItem): JSONObject = JSONObject()
        .put("id", p.id)
        .put("name", p.name)
        .put("shortName", p.shortName)
        .put("icon", p.icon)
        .put("weight", p.weight)
        .put("moneyCents", p.moneyCents)
        .put("tier", p.tier.name)
        .put("freeSpin", p.freeSpin)
        .put("enabled", p.enabled)

    fun decodePrize(json: JSONObject): PrizeItem {
        val id = json.optString("id").ifBlank { "custom_${System.nanoTime()}" }
        val icon = normalizeLegacyIcon(json.optString("icon", "🎁"))
        return PrizeItem(
            id = id,
            name = json.optString("name", "神秘奖励"),
            shortName = json.optString("shortName").ifBlank { json.optString("name", "奖励").take(5) },
            icon = icon,
            weight = json.optInt("weight", 50).coerceIn(1, 1000),
            moneyCents = json.optInt("moneyCents", 0).coerceAtLeast(0),
            tier = PrizeTier.fromName(json.optString("tier")),
            freeSpin = json.optBoolean("freeSpin", false),
            enabled = json.optBoolean("enabled", true),
        )
    }

    fun encodeEvent(e: ChanceEvent): JSONObject = JSONObject()
        .put("id", e.id)
        .put("delta", e.delta)
        .put("reason", e.reason)
        .put("deviceId", e.deviceId)
        .put("createdAt", e.createdAt)
        .put("note", e.note)

    fun decodeEvent(json: JSONObject): ChanceEvent = ChanceEvent(
        id = json.optString("id"),
        delta = json.optInt("delta", 0),
        reason = json.optString("reason", ""),
        deviceId = json.optString("deviceId", ""),
        createdAt = json.optLong("createdAt", 0L),
        note = json.optString("note", ""),
    )

    fun encodeRecord(r: WinRecord): JSONObject = JSONObject()
        .put("id", r.id)
        .put("prizeId", r.prizeId)
        .put("prizeName", r.prizeName)
        .put("shortName", r.shortName)
        .put("icon", r.icon)
        .put("moneyCents", r.moneyCents)
        .put("tier", r.tier.name)
        .put("deviceId", r.deviceId)
        .put("createdAt", r.createdAt)
        .apply {
            if (r.redeemedAt != null) put("redeemedAt", r.redeemedAt)
            if (r.moneySettledAt != null) put("moneySettledAt", r.moneySettledAt)
        }

    fun decodeRecord(json: JSONObject): WinRecord = WinRecord(
        id = json.optString("id"),
        prizeId = json.optString("prizeId"),
        prizeName = json.optString("prizeName"),
        shortName = json.optString("shortName").ifBlank { json.optString("prizeName").take(5) },
        icon = normalizeLegacyIcon(json.optString("icon", "🎁")),
        moneyCents = json.optInt("moneyCents", 0).coerceAtLeast(0),
        tier = PrizeTier.fromName(json.optString("tier")),
        deviceId = json.optString("deviceId", ""),
        createdAt = json.optLong("createdAt", 0L),
        redeemedAt = if (json.has("redeemedAt") && !json.isNull("redeemedAt")) json.optLong("redeemedAt") else null,
        moneySettledAt = if (json.has("moneySettledAt") && !json.isNull("moneySettledAt")) json.optLong("moneySettledAt") else null,
    )

    /** 兼容旧版本：部分安卓字体缺少 Unicode 13.0 的 🪙，奖品配置与历史中奖记录统一迁移为 💴 */
    private fun normalizeLegacyIcon(raw: String): String =
        if (raw == "🪙") "💴" else raw

    fun encodeWebDav(account: WebDavAccount): JSONObject = JSONObject()
        .put("url", account.url)
        .put("username", account.username)
        .put("password", account.password)
        .put("enabled", account.enabled)

    fun decodeWebDav(json: JSONObject): WebDavAccount = WebDavAccount(
        url = json.optString("url", WebDavAccount.DEFAULT_JIANGUOYUN_URL),
        username = json.optString("username", ""),
        password = json.optString("password", ""),
        enabled = json.optBoolean("enabled", false),
    )
}
