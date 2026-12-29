package com.starraffle.shared.model

enum class PrizeTier {
    NORMAL,
    GOOD,
    BONUS,
    BIG,
    JACKPOT,
    SUPER;

    val isRare: Boolean
        get() = this == BIG || this == JACKPOT || this == SUPER

    companion object {
        fun fromName(raw: String?): PrizeTier =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NORMAL
    }
}

enum class LockMode {
    PIN,
    MATH,
    DPAD;

    companion object {
        fun fromName(raw: String?): LockMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PIN
    }
}

data class PrizeItem(
    val id: String,
    val name: String,
    val shortName: String,
    val icon: String,
    val weight: Int,
    val moneyCents: Int = 0,
    val tier: PrizeTier = PrizeTier.NORMAL,
    val freeSpin: Boolean = false,
    val enabled: Boolean = true,
)

data class ChanceEvent(
    val id: String,
    val delta: Int,
    val reason: String,
    val deviceId: String,
    val createdAt: Long,
    val note: String = "",
)

data class WinRecord(
    val id: String,
    val prizeId: String,
    val prizeName: String,
    val shortName: String,
    val icon: String,
    val moneyCents: Int,
    val tier: PrizeTier,
    val deviceId: String,
    val createdAt: Long,
    val redeemedAt: Long? = null,
    val moneySettledAt: Long? = null,
) {
    val isRedeemed: Boolean get() = redeemedAt != null
}

data class RaffleConfig(
    val prizes: List<PrizeItem> = DefaultPrizes.list,
    val equalProbability: Boolean = false,
    val dailyAutoChances: Int = 3,
    val unlimitedChances: Boolean = false,
    val chargeSpinEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val lockMode: LockMode = LockMode.PIN,
    val parentPin: String = DEFAULT_PARENT_PIN,
    val dpadSecret: List<String> = listOf("UP", "UP", "DOWN", "DOWN"),
    val updatedAt: Long = 1L,
) {
    companion object {
        const val DEFAULT_PARENT_PIN = "1234"
    }
}

data class RaffleState(
    val config: RaffleConfig = RaffleConfig(),
    val chanceEvents: List<ChanceEvent> = emptyList(),
    val winRecords: List<WinRecord> = emptyList(),
    /** 清理水位线：创建时间 <= 此时间戳的中奖记录在双端合并时自动丢弃，防止旧数据同步复活 */
    val recordsClearedBefore: Long = 0L,
    /** 单项/批量删除墓碑集合：记录被删除的中奖记录 ID，双端合并时自动过滤 */
    val deletedRecordIds: Set<String> = emptySet(),
)

data class WebDavAccount(
    val url: String = DEFAULT_JIANGUOYUN_URL,
    val username: String = "",
    val password: String = "",
    val enabled: Boolean = false,
) {
    val isConfigured: Boolean
        get() = url.isNotBlank() && username.isNotBlank() && password.isNotBlank()

    companion object {
        const val DEFAULT_JIANGUOYUN_URL = "https://dav.jianguoyun.com/dav/"
    }
}

object DefaultPrizes {
    /**
     * 12 格默认奖品清单（千分制总权重 = 1000）：
     * - 四项大奖均匀分布在 12点 / 3点 / 6点 / 9点（索引 0, 3, 6, 9），总占比 3.5%
     * - 严格遵循「奖项越大，概率越低」：
     *   零花钱 0.5元(24%) > 1元(19%) > 2元(12%) > 5元(1.8%) > 10元(0.5%)
     *   娱乐时间 电视10分(17%) > 电视15分(5.5%) > 电视20分(3.0%) > 游戏30分(0.9%)
     */
    val list: List<PrizeItem> = listOf(
        PrizeItem(id = "kfc", name = "奖励肯德基一份", shortName = "肯德基", icon = "🍗", weight = 3, moneyCents = 0, tier = PrizeTier.SUPER),
        PrizeItem(id = "p05", name = "奖励 0.5 元", shortName = "0.5 元", icon = "💴", weight = 240, moneyCents = 50, tier = PrizeTier.NORMAL),
        PrizeItem(id = "tv10", name = "看电视 10 分钟", shortName = "电视10分", icon = "📺", weight = 170, moneyCents = 0, tier = PrizeTier.NORMAL),
        PrizeItem(id = "game30", name = "玩游戏 30 分钟", shortName = "游戏30分", icon = "🎮", weight = 9, moneyCents = 0, tier = PrizeTier.JACKPOT),
        PrizeItem(id = "p1", name = "奖励 1 元", shortName = "1 元", icon = "💰", weight = 190, moneyCents = 100, tier = PrizeTier.NORMAL),
        PrizeItem(id = "again", name = "免费再来一次", shortName = "再来一次", icon = "⚡", weight = 70, moneyCents = 0, tier = PrizeTier.BONUS, freeSpin = true),
        PrizeItem(id = "p10", name = "奖励 10 元", shortName = "10 元", icon = "🧧", weight = 5, moneyCents = 1000, tier = PrizeTier.JACKPOT),
        PrizeItem(id = "p2", name = "奖励 2 元", shortName = "2 元", icon = "💵", weight = 120, moneyCents = 200, tier = PrizeTier.NORMAL),
        PrizeItem(id = "tv15", name = "看电视 15 分钟", shortName = "电视15分", icon = "📽️", weight = 55, moneyCents = 0, tier = PrizeTier.GOOD),
        PrizeItem(id = "p5", name = "奖励 5 元", shortName = "5 元", icon = "💸", weight = 18, moneyCents = 500, tier = PrizeTier.BIG),
        PrizeItem(id = "snack", name = "奖励 1 包零食", shortName = "1 包零食", icon = "🍿", weight = 90, moneyCents = 0, tier = PrizeTier.GOOD),
        PrizeItem(id = "tv20", name = "看电视 20 分钟", shortName = "电视20分", icon = "🎬", weight = 30, moneyCents = 0, tier = PrizeTier.GOOD),
    )

    /** 备选奖品库：家长可在手机端一键加入或替换上转盘 */
    val extraLibrary: List<PrizeItem> = listOf(
        PrizeItem(id = "sticker_lib", name = "贴纸 / 小文具 1 份", shortName = "贴纸文具", icon = "🎨", weight = 35, tier = PrizeTier.GOOD),
        PrizeItem(id = "story", name = "多听 1 个睡前故事", shortName = "睡前故事", icon = "📖", weight = 90, tier = PrizeTier.NORMAL),
        PrizeItem(id = "dinner", name = "晚餐点 1 道菜", shortName = "晚餐点菜", icon = "🍽️", weight = 50, tier = PrizeTier.GOOD),
        PrizeItem(id = "late15", name = "晚睡 15 分钟券", shortName = "晚睡15分", icon = "🌙", weight = 35, tier = PrizeTier.GOOD),
        PrizeItem(id = "movie", name = "选 1 部家庭电影", shortName = "家庭电影", icon = "🎞️", weight = 40, tier = PrizeTier.GOOD),
        PrizeItem(id = "icecream", name = "1 个冰淇淋 / 甜点", shortName = "冰淇淋", icon = "🍦", weight = 45, tier = PrizeTier.GOOD),
        PrizeItem(id = "wishstar", name = "心愿星星 +1 颗", shortName = "心愿星+1", icon = "🌟", weight = 60, tier = PrizeTier.GOOD),
        PrizeItem(id = "skip", name = "免做一次小任务", shortName = "免小任务", icon = "🛡️", weight = 25, tier = PrizeTier.BIG),
        PrizeItem(id = "mystery", name = "神秘盲盒大奖", shortName = "神秘盲盒", icon = "🎁", weight = 6, tier = PrizeTier.JACKPOT),
    )
}

fun formatYuan(cents: Int): String {
    if (cents <= 0) return "0"
    val whole = cents / 100
    val rem = cents % 100
    return when {
        rem == 0 -> "$whole"
        rem % 10 == 0 -> "$whole.${rem / 10}"
        else -> "$whole.${rem.toString().padStart(2, '0')}"
    }
}
