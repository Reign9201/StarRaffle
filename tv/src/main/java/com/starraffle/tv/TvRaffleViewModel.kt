package com.starraffle.tv

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.AndroidUiDispatcher
import com.starraffle.shared.engine.RaffleEngine
import com.starraffle.shared.model.LockMode
import com.starraffle.shared.model.PrizeItem
import com.starraffle.shared.model.RaffleState
import com.starraffle.shared.model.WinRecord
import com.starraffle.shared.storage.MergeNotice
import com.starraffle.shared.storage.RaffleStore
import com.starraffle.shared.sync.WebDavSync
import com.starraffle.shared.update.AppRelease
import com.starraffle.shared.update.AppUpdater
import com.starraffle.tv.audio.TvSoundEngine
import com.starraffle.tv.server.PairRequest
import com.starraffle.tv.server.TvLanServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.floor
import kotlin.math.pow
import kotlin.random.Random

enum class RemoteKey { UP, DOWN, LEFT, RIGHT, OK, MENU, BACK }
enum class HomeFocus { HUB, HISTORY, PARENT }
enum class TvOverlay { WIN, HISTORY, LOCK, PARENT, PAIR, UPDATE }
enum class LockPurpose { PARENT_SETTINGS, REDEEM }
enum class TvUpdateStage { CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, READY, NEED_PERMISSION, ERROR }

data class WinAction(val label: String, val primary: Boolean, val onRun: () -> Unit)

class TvRaffleController(
    context: Context,
    private val scope: CoroutineScope,
    private val onExitApp: () -> Unit,
) {
    val store = RaffleStore(context, devicePrefix = "tv")
    val updater = AppUpdater(context, platform = "tv")
    private val sound = TvSoundEngine(context)
    private val webDavSync = WebDavSync()

    val lanServer = TvLanServer(
        context = context,
        store = store,
        onPairRequest = ::showPairRequest,
        onPairTimeout = ::dismissPairIfMatch,
        onMergeNotice = ::handleRemoteMergeNotice,
        onWebDavReceived = {
            showBanner("📱 已接收手机发送的 WebDAV 账号，正在同步…")
            syncWebDavAsync(showFeedback = true)
        },
    )

    var raffleState by mutableStateOf(store.state.value)
        private set
    var webDavAccount by mutableStateOf(store.webDav.value)
        private set

    // 主舞台与浮层焦点
    var overlay by mutableStateOf<TvOverlay?>(null)
        private set
    var homeFocus by mutableStateOf(HomeFocus.HUB)
        private set
    var hubBumpTick by mutableIntStateOf(0)
        private set

    // 转盘物理状态
    var wheelAngleDeg by mutableFloatStateOf(0f)
        private set
    var spinning by mutableStateOf(false)
        private set
    var bulbPhase by mutableIntStateOf(0)
        private set
    var winSliceIndex by mutableIntStateOf(-1)
        private set
    var winFlashOn by mutableStateOf(false)
        private set
    var pointerBounceDeg by mutableFloatStateOf(0f)
        private set

    // 长按蓄力状态
    var charging by mutableStateOf(false)
        private set
    var chargeProgress by mutableFloatStateOf(0f)
        private set
    private var chargeJob: Job? = null

    // 中奖庆典与防剧透隐藏（落盘立即生效，但旋转结束前不在右侧栏提前露底）
    var lastWinPrize by mutableStateOf<PrizeItem?>(null)
        private set
    var pendingRevealRecordId by mutableStateOf<String?>(null)
        private set
    var winFocusIndex by mutableIntStateOf(0)
        private set
    var winActions by mutableStateOf<List<WinAction>>(emptyList())
        private set

    // 领奖记录墙（3×3 分页浏览）
    var historyPendingOnly by mutableStateOf(true)
        private set
    var historyFocusOnTabs by mutableStateOf(false)
        private set
    var historyTabFocus by mutableIntStateOf(0)
        private set
    var historyPage by mutableIntStateOf(0)
        private set
    var historyGridFocus by mutableIntStateOf(0)
        private set

    // 家长验证锁（默认 4 位数字密码）
    var lockPurpose by mutableStateOf(LockPurpose.PARENT_SETTINGS)
        private set
    private var pendingRedeemRecordId: String? = null
    var pinInput by mutableStateOf("")
        private set
    var pinPadFocus by mutableIntStateOf(0) // 0..11: 1..9, 清空(9), 0(10), 退格(11)
        private set
    var lockError by mutableStateOf("")
        private set
    private var pinResetJob: Job? = null

    // 家长设置
    var parentFocus by mutableIntStateOf(0)
        private set
    var qrBitmap by mutableStateOf<Bitmap?>(null)
        private set
    var qrUrlText by mutableStateOf("")
        private set

    // 手机配对弹窗
    var activePairRequest by mutableStateOf<PairRequest?>(null)
        private set
    var pairFocusAllow by mutableStateOf(true)
        private set

    // 应用内升级状态
    var updateStage by mutableStateOf(TvUpdateStage.UP_TO_DATE)
        private set
    var updateRelease by mutableStateOf<AppRelease?>(null)
        private set
    var updateProgress by mutableIntStateOf(0)
        private set
    var updateMessage by mutableStateOf("")
        private set
    var updateFocusPrimary by mutableStateOf(true)
        private set
    private var updateFile: File? = null
    private var updateJob: Job? = null

    // 顶部横幅提示 & 返回退出防误触
    var bannerMessage by mutableStateOf<String?>(null)
        private set
    private var bannerJob: Job? = null
    private var lastBackAt = 0L
    private var idleBulbJob: Job? = null

    init {
        scope.launch {
            store.state.collectLatest { st ->
                raffleState = st
                sound.enabled = st.config.soundEnabled
            }
        }
        scope.launch {
            store.webDav.collectLatest { webDavAccount = it }
        }
        idleBulbJob = scope.launch {
            while (true) {
                delay(550)
                if (!spinning && winSliceIndex < 0) {
                    bulbPhase = (bulbPhase + 1) % 24
                }
            }
        }
    }

    fun onStart() {
        store.refreshDailyGrant()
        lanServer.begin()
        refreshQr()
        syncWebDavAsync(showFeedback = false)
        if (updateStage == TvUpdateStage.NEED_PERMISSION && updater.canInstallPackages()) {
            updateStage = TvUpdateStage.READY
            updateMessage = "安装权限已开启，按 OK 立即安装"
        }
        checkUpdateSilentlyIfDue()
    }

    fun onStop() {
        cancelCharge()
    }

    fun onDestroy() {
        updateJob?.cancel()
        idleBulbJob?.cancel()
        pinResetJob?.cancel()
        activePairRequest?.decision?.complete(false)
        activePairRequest = null
        lanServer.shutdown()
        store.flushPendingSync()
        updater.release()
        sound.release()
    }

    fun activePrizes(): List<PrizeItem> = RaffleEngine.activePrizes(raffleState.config)
    fun remainingChances(): Int = RaffleEngine.remainingChances(raffleState.chanceEvents)
    fun visibleRecords(): List<WinRecord> =
        pendingRevealRecordId?.let { hideId -> raffleState.winRecords.filterNot { it.id == hideId } }
            ?: raffleState.winRecords
    fun filteredHistory(): List<WinRecord> =
        if (historyPendingOnly) visibleRecords().filter { !it.isRedeemed } else visibleRecords()

    fun historyPageCount(): Int {
        val total = filteredHistory().size
        return if (total == 0) 1 else (total + HISTORY_PAGE_SIZE - 1) / HISTORY_PAGE_SIZE
    }

    fun currentHistoryPageItems(): List<WinRecord> {
        val all = filteredHistory()
        val maxPage = (historyPageCount() - 1).coerceAtLeast(0)
        val safePage = historyPage.coerceIn(0, maxPage)
        val start = safePage * HISTORY_PAGE_SIZE
        return if (start < all.size) all.subList(start, minOf(start + HISTORY_PAGE_SIZE, all.size)) else emptyList()
    }

    fun beginOkChargeIfEligible(): Boolean {
        if (spinning || overlay != null || homeFocus != HomeFocus.HUB) return false
        val cfg = raffleState.config
        if (!cfg.chargeSpinEnabled) return false
        if (!cfg.unlimitedChances && remainingChances() <= 0) return false

        charging = false
        chargeProgress = 0f
        chargeJob?.cancel()
        chargeJob = scope.launch {
            delay(240)
            charging = true
            val start = System.currentTimeMillis()
            var lastStep = -1
            while (charging) {
                val p = ((System.currentTimeMillis() - start) / 1400f).coerceIn(0f, 1f)
                chargeProgress = p
                val step = (p * 5f).toInt()
                if (step != lastStep) {
                    lastStep = step
                    sound.playChargeStep(p)
                }
                delay(16)
            }
        }
        return true
    }

    fun releaseOkFromCharge() {
        val wasCharging = charging
        val power = chargeProgress.coerceIn(0.35f, 1f)
        cancelCharge()
        if (wasCharging) {
            startSpin(power)
        } else {
            onKey(RemoteKey.OK)
        }
    }

    private fun cancelCharge() {
        chargeJob?.cancel()
        chargeJob = null
        charging = false
        chargeProgress = 0f
    }

    fun onKey(key: RemoteKey) {
        if (spinning) return // 旋转中防误触锁定

        when (overlay) {
            TvOverlay.PAIR -> handlePairKey(key)
            TvOverlay.UPDATE -> handleUpdateKey(key)
            TvOverlay.WIN -> handleWinKey(key)
            TvOverlay.LOCK -> handleLockKey(key)
            TvOverlay.HISTORY -> handleHistoryKey(key)
            TvOverlay.PARENT -> handleParentKey(key)
            null -> handleHomeKey(key)
        }
    }

    private fun handleHomeKey(key: RemoteKey) {
        if (key == RemoteKey.MENU) {
            openLock(LockPurpose.PARENT_SETTINGS)
            return
        }
        when (homeFocus) {
            HomeFocus.HUB -> when (key) {
                RemoteKey.UP -> { homeFocus = HomeFocus.HISTORY; sound.playFocus() }
                RemoteKey.LEFT, RemoteKey.RIGHT -> hubBumpTick++
                RemoteKey.OK -> startSpin(0.35f)
                RemoteKey.BACK -> {
                    val now = System.currentTimeMillis()
                    if (now - lastBackAt < 2200L) onExitApp()
                    else {
                        lastBackAt = now
                        showBanner("再按一次返回退出星星大转盘")
                    }
                }
                else -> Unit
            }
            HomeFocus.HISTORY -> when (key) {
                RemoteKey.RIGHT -> { homeFocus = HomeFocus.PARENT; sound.playFocus() }
                RemoteKey.DOWN, RemoteKey.BACK -> { homeFocus = HomeFocus.HUB; sound.playFocus() }
                RemoteKey.OK -> openHistory()
                else -> Unit
            }
            HomeFocus.PARENT -> when (key) {
                RemoteKey.LEFT -> { homeFocus = HomeFocus.HISTORY; sound.playFocus() }
                RemoteKey.DOWN, RemoteKey.BACK -> { homeFocus = HomeFocus.HUB; sound.playFocus() }
                RemoteKey.OK -> openLock(LockPurpose.PARENT_SETTINGS)
                else -> Unit
            }
        }
    }

    fun startSpin(power: Float = 0.35f) {
        if (spinning) return
        val commit = store.spinAndCommit()
        if (commit == null) {
            showBanner("今日抽奖次数用完啦，请家长发次数")
            return
        }
        syncWebDavAsync(showFeedback = false)

        val prizes = activePrizes()
        val n = prizes.size.coerceAtLeast(1)
        val sweep = 360f / n
        val jitter = (Random.nextFloat() - 0.5f) * sweep * 0.52f
        val targetMod = (((-commit.prizeIndex * sweep + jitter) % 360f) + 360f) % 360f
        val currentMod = ((wheelAngleDeg % 360f) + 360f) % 360f
        val extraTurns = 6 + (power * 4f).toInt()
        val delta = extraTurns * 360f + ((targetMod - currentMod + 360f) % 360f)

        val startAngle = wheelAngleDeg
        val pullBackDeg = 9f
        val overshootDeg = 2.6f
        val pullBackMs = 170L
        val mainSpinMs = 4650L + (power * 850L).toLong()
        val settleMs = 360L
        pendingRevealRecordId = commit.record?.id
        spinning = true
        winSliceIndex = -1
        winFlashOn = false
        sound.playSpinStart()

        scope.launch(AndroidUiDispatcher.Main) {
            var t0 = 0L
            var lastFrameNs = 0L
            var lastPeg = floor((startAngle + sweep / 2f) / sweep).toInt()
            var lastBulbMs = 0L
            var pointerAngle = 0f
            var pointerVel = 0f

            while (true) {
                val frameNow = withFrameNanos { it }
                if (t0 == 0L) {
                    t0 = frameNow
                    lastFrameNs = frameNow
                }
                val dt = ((frameNow - lastFrameNs) / 1_000_000_000f).coerceIn(0.004f, 0.033f)
                lastFrameNs = frameNow
                val elapsedMs = (frameNow - t0) / 1_000_000L

                val speedRatio: Float
                when {
                    // 阶段 1：实体感反向蓄力回拉（Anticipation）
                    elapsedMs < pullBackMs -> {
                        val p = elapsedMs.toFloat() / pullBackMs
                        val backEase = kotlin.math.sin(p * Math.PI * 0.5).toFloat()
                        wheelAngleDeg = startAngle - pullBackDeg * backEase
                        speedRatio = 0.25f
                    }
                    // 阶段 2：爆发加速 + 长尾惯性滑行至微过冲点
                    elapsedMs < pullBackMs + mainSpinMs -> {
                        val t = ((elapsedMs - pullBackMs).toFloat() / mainSpinMs).coerceIn(0f, 1f)
                        val ease = 1f - (1f - t).toDouble().pow(4.6).toFloat()
                        wheelAngleDeg = (startAngle - pullBackDeg) + (delta + pullBackDeg + overshootDeg) * ease
                        speedRatio = (1f - t).toDouble().pow(2.2).toFloat().coerceIn(0f, 1f)
                    }
                    // 阶段 3：末端弹簧微回正停稳（Overshoot Settle）
                    elapsedMs < pullBackMs + mainSpinMs + settleMs -> {
                        val s = ((elapsedMs - pullBackMs - mainSpinMs).toFloat() / settleMs).coerceIn(0f, 1f)
                        val settleEase = 1f - (1f - s) * (1f - s)
                        wheelAngleDeg = startAngle + delta + overshootDeg * (1f - settleEase)
                        speedRatio = 0f
                    }
                    else -> {
                        wheelAngleDeg = startAngle + delta
                        break
                    }
                }

                // 二阶物理阻尼弹簧指针：铆钉拨过给真实角速度冲量，自然弹回轻颤
                val curPeg = floor((wheelAngleDeg + sweep / 2f) / sweep).toInt()
                if (curPeg != lastPeg && elapsedMs >= pullBackMs && elapsedMs < pullBackMs + mainSpinMs) {
                    lastPeg = curPeg
                    pointerAngle = (pointerAngle + 15f + speedRatio * 12f).coerceAtMost(34f)
                    pointerVel = 120f + speedRatio * 180f
                    sound.playTick(speedRatio)
                }
                val springAccel = -290f * pointerAngle - 19f * pointerVel
                pointerVel += springAccel * dt
                pointerAngle = (pointerAngle + pointerVel * dt).coerceIn(-6f, 36f)
                pointerBounceDeg = pointerAngle

                val bulbInterval = (60 + ((1f - speedRatio) * 155).toLong())
                if (elapsedMs - lastBulbMs >= bulbInterval) {
                    lastBulbMs = elapsedMs
                    bulbPhase = (bulbPhase + 1) % 24
                }
            }

            pointerBounceDeg = 0f
            winSliceIndex = commit.prizeIndex
            repeat(6) { step ->
                winFlashOn = step % 2 == 0
                delay(110)
            }
            winFlashOn = false
            winSliceIndex = -1
            pendingRevealRecordId = null
            spinning = false
            openWinOverlay(commit.prize)
        }
    }

    private fun openWinOverlay(prize: PrizeItem) {
        lastWinPrize = prize
        val canAgain = raffleState.config.unlimitedChances || remainingChances() > 0
        winActions = when {
            prize.freeSpin -> listOf(
                WinAction("立即再抽一次", primary = true) { overlay = null; startSpin(0.4f) },
            )
            canAgain -> listOf(
                WinAction("收下，再抽一次", primary = true) { overlay = null; startSpin(0.35f) },
                WinAction("收下奖励", primary = false) { overlay = null },
            )
            else -> listOf(
                WinAction("开心收下", primary = true) { overlay = null },
            )
        }
        winFocusIndex = 0
        overlay = TvOverlay.WIN
        sound.playWin(prize.tier.isRare)
    }

    private fun handleWinKey(key: RemoteKey) {
        when (key) {
            RemoteKey.LEFT -> if (winFocusIndex > 0) { winFocusIndex--; sound.playFocus() }
            RemoteKey.RIGHT -> if (winFocusIndex < winActions.lastIndex) { winFocusIndex++; sound.playFocus() }
            RemoteKey.OK -> winActions.getOrNull(winFocusIndex)?.onRun?.invoke()
            RemoteKey.BACK -> overlay = null
            else -> Unit
        }
    }

    fun openHistory() {
        historyPendingOnly = true
        historyTabFocus = 0
        historyPage = 0
        val list = currentHistoryPageItems()
        historyFocusOnTabs = list.isEmpty()
        historyGridFocus = 0
        overlay = TvOverlay.HISTORY
    }

    private fun handleHistoryKey(key: RemoteKey) {
        if (key == RemoteKey.BACK) { overlay = null; return }
        val totalPages = historyPageCount()
        historyPage = historyPage.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
        val list = currentHistoryPageItems()
        if (!historyFocusOnTabs && list.isNotEmpty()) {
            historyGridFocus = historyGridFocus.coerceIn(0, list.lastIndex)
        }
        if (historyFocusOnTabs) {
            when (key) {
                RemoteKey.LEFT -> if (historyTabFocus > 0) {
                    historyTabFocus = 0; historyPendingOnly = true; historyPage = 0; historyGridFocus = 0; sound.playFocus()
                }
                RemoteKey.RIGHT -> if (historyTabFocus < 1) {
                    historyTabFocus = 1; historyPendingOnly = false; historyPage = 0; historyGridFocus = 0; sound.playFocus()
                }
                RemoteKey.DOWN -> if (filteredHistory().isNotEmpty()) {
                    historyFocusOnTabs = false; historyGridFocus = 0; sound.playFocus()
                }
                RemoteKey.OK -> {
                    historyPendingOnly = (historyTabFocus == 0)
                    historyPage = 0
                    historyGridFocus = 0
                }
                else -> Unit
            }
        } else {
            when (key) {
                RemoteKey.LEFT -> when {
                    historyGridFocus % 3 > 0 -> { historyGridFocus--; sound.playFocus() }
                    historyPage > 0 -> {
                        historyPage--
                        historyGridFocus = minOf(currentHistoryPageItems().lastIndex, (historyGridFocus / 3) * 3 + 2).coerceAtLeast(0)
                        sound.playFocus()
                    }
                }
                RemoteKey.RIGHT -> when {
                    historyGridFocus % 3 < 2 && historyGridFocus + 1 < list.size -> { historyGridFocus++; sound.playFocus() }
                    historyPage + 1 < totalPages -> {
                        historyPage++
                        historyGridFocus = minOf(currentHistoryPageItems().lastIndex, (historyGridFocus / 3) * 3).coerceAtLeast(0)
                        sound.playFocus()
                    }
                }
                RemoteKey.UP -> when {
                    historyGridFocus >= 3 -> { historyGridFocus -= 3; sound.playFocus() }
                    historyPage > 0 -> {
                        historyPage--
                        val prevItems = currentHistoryPageItems()
                        historyGridFocus = minOf(prevItems.lastIndex, 6 + (historyGridFocus % 3)).coerceAtLeast(0)
                        sound.playFocus()
                    }
                    else -> { historyFocusOnTabs = true; sound.playFocus() }
                }
                RemoteKey.DOWN -> when {
                    historyGridFocus + 3 < list.size -> { historyGridFocus += 3; sound.playFocus() }
                    historyPage + 1 < totalPages -> {
                        historyPage++
                        val nextItems = currentHistoryPageItems()
                        historyGridFocus = minOf(nextItems.lastIndex, historyGridFocus % 3).coerceAtLeast(0)
                        sound.playFocus()
                    }
                }
                RemoteKey.OK -> {
                    val rec = list.getOrNull(historyGridFocus) ?: return
                    if (!rec.isRedeemed) openLock(LockPurpose.REDEEM, rec.id)
                    else showBanner("这项奖励已经兑现过啦")
                }
                else -> Unit
            }
        }
    }

    fun onDigitKey(digit: Int) {
        if (overlay != TvOverlay.LOCK || digit !in 0..9) return
        appendPinDigit(digit.toString())
    }

    private fun openLock(purpose: LockPurpose, redeemId: String? = null) {
        pinResetJob?.cancel()
        lockPurpose = purpose
        pendingRedeemRecordId = redeemId
        pinInput = ""
        pinPadFocus = 0
        lockError = ""
        overlay = TvOverlay.LOCK
    }

    private fun handleLockKey(key: RemoteKey) {
        when (key) {
            RemoteKey.BACK -> {
                pinResetJob?.cancel()
                if (pinInput.isNotEmpty()) {
                    pinInput = pinInput.dropLast(1)
                    lockError = ""
                    sound.playFocus()
                } else {
                    overlay = if (lockPurpose == LockPurpose.REDEEM) TvOverlay.HISTORY else null
                }
            }
            RemoteKey.LEFT -> if (pinPadFocus % 3 > 0) { pinPadFocus--; sound.playFocus() }
            RemoteKey.RIGHT -> if (pinPadFocus % 3 < 2) { pinPadFocus++; sound.playFocus() }
            RemoteKey.UP -> if (pinPadFocus >= 3) { pinPadFocus -= 3; sound.playFocus() }
            RemoteKey.DOWN -> if (pinPadFocus <= 8) { pinPadFocus += 3; sound.playFocus() }
            RemoteKey.OK -> {
                when (pinPadFocus) {
                    in 0..8 -> appendPinDigit((pinPadFocus + 1).toString())
                    9 -> { pinResetJob?.cancel(); pinInput = ""; lockError = ""; sound.playFocus() }
                    10 -> appendPinDigit("0")
                    11 -> {
                        pinResetJob?.cancel()
                        if (pinInput.isNotEmpty()) pinInput = pinInput.dropLast(1)
                        lockError = ""
                        sound.playFocus()
                    }
                }
            }
            else -> Unit
        }
    }

    private fun appendPinDigit(digit: String) {
        if (pinInput.length >= 4) return
        pinResetJob?.cancel()
        sound.playFocus()
        lockError = ""
        val next = pinInput + digit
        pinInput = next
        if (next.length == 4) {
            val expected = raffleState.config.parentPin
            if (next == expected) {
                onLockPassed()
            } else {
                lockError = "密码不对，请重新输入"
                pinResetJob = scope.launch {
                    delay(260)
                    pinInput = ""
                }
            }
        }
    }

    private fun onLockPassed() {
        if (lockPurpose == LockPurpose.REDEEM) {
            val id = pendingRedeemRecordId
            val rec = if (id != null) store.redeemRecord(id) else null
            if (rec != null) {
                showBanner("已核销「${rec.prizeName}」")
                syncWebDavAsync(showFeedback = false)
            }
            openHistory()
        } else {
            parentFocus = 0
            refreshQr()
            overlay = TvOverlay.PARENT
        }
    }

    data class ParentSettingRow(
        val label: String,
        val value: String,
        val onLeftRight: ((Int) -> Unit)? = null,
        val onTrigger: () -> Unit,
    )

    fun parentRows(): List<ParentSettingRow> {
        val cfg = raffleState.config
        val rem = remainingChances()
        return listOf(
            ParentSettingRow("给孩子增加抽奖机会", "+1 次（当前 ${if (cfg.unlimitedChances) "无限" else "${rem}次"}）") {
                store.grantChances(1, "家长电视端发放")
                showBanner("已增加 1 次抽奖机会")
                syncWebDavAsync(false)
            },
            ParentSettingRow("奖励连发", "+3 次") {
                store.grantChances(3, "家长电视端连发")
                showBanner("已增加 3 次抽奖机会")
                syncWebDavAsync(false)
            },
            ParentSettingRow(
                label = "不限次数模式",
                value = if (cfg.unlimitedChances) "已开启" else "已关闭",
                onLeftRight = {
                    store.updateConfig { it.copy(unlimitedChances = !it.unlimitedChances) }
                    syncWebDavAsync(false)
                },
            ) {
                store.updateConfig { it.copy(unlimitedChances = !it.unlimitedChances) }
                syncWebDavAsync(false)
            },
            ParentSettingRow(
                label = "每日自动发放次数",
                value = "${cfg.dailyAutoChances} 次 / 天",
                onLeftRight = { delta ->
                    store.updateConfig { it.copy(dailyAutoChances = (it.dailyAutoChances + delta + 6) % 6) }
                    syncWebDavAsync(false)
                },
            ) {
                store.updateConfig { it.copy(dailyAutoChances = (it.dailyAutoChances + 1) % 6) }
                syncWebDavAsync(false)
            },
            ParentSettingRow(
                label = "中奖概率模式",
                value = if (cfg.equalProbability) "完全均等" else "默认阶梯（大奖低概率）",
                onLeftRight = {
                    store.updateConfig { it.copy(equalProbability = !it.equalProbability) }
                    syncWebDavAsync(false)
                },
            ) {
                store.updateConfig { it.copy(equalProbability = !it.equalProbability) }
                syncWebDavAsync(false)
            },
            ParentSettingRow(
                label = "长按 OK 蓄力抽奖",
                value = if (cfg.chargeSpinEnabled) "已开启" else "已关闭",
                onLeftRight = { store.updateConfig { it.copy(chargeSpinEnabled = !it.chargeSpinEnabled) } },
            ) {
                store.updateConfig { it.copy(chargeSpinEnabled = !it.chargeSpinEnabled) }
            },
            ParentSettingRow(
                label = "转盘与中奖音效",
                value = if (cfg.soundEnabled) "已开启" else "已静音",
                onLeftRight = { store.updateConfig { it.copy(soundEnabled = !it.soundEnabled) } },
            ) {
                store.updateConfig { it.copy(soundEnabled = !it.soundEnabled) }
            },
            ParentSettingRow(
                "家长管理密码",
                if (cfg.parentPin == com.starraffle.shared.model.RaffleConfig.DEFAULT_PARENT_PIN) "初始 1234 · 手机端可修改" else "4 位密码已自定义",
            ) {
                showBanner("可在手机家长端「转盘设置 → 规则与云同步」修改 4 位密码")
            },
            ParentSettingRow(
                "WebDAV 云同步",
                if (webDavAccount.isConfigured && webDavAccount.enabled) "已开启 · 按 OK 立即同步" else "未配置（手机 App 可一键发送）",
            ) {
                if (webDavAccount.isConfigured) syncWebDavAsync(showFeedback = true)
                else showBanner("在 Android 手机端配好坚果云后可一键发到电视")
            },
            ParentSettingRow(
                "检查应用更新",
                updateRelease?.let { "发现新版 v${it.versionName} ›" } ?: "当前 v${updater.installedVersionName}",
            ) {
                openUpdateManualCheck()
            },
        )
    }

    private fun checkUpdateSilentlyIfDue() {
        if (!updater.shouldCheckAutomatically()) return
        scope.launch {
            runCatching { updater.check() }.getOrNull()?.let { rel ->
                updateRelease = rel
                if (!updater.isPostponed(rel)) {
                    showBanner("⬆️ 发现新版本 v${rel.versionName}，可在家长设置中升级")
                }
            }
        }
    }

    private fun openUpdateManualCheck() {
        updateJob?.cancel()
        updateStage = TvUpdateStage.CHECKING
        updateMessage = "正在连接 GitHub Releases 检查更新…"
        updateFocusPrimary = true
        overlay = TvOverlay.UPDATE
        updateJob = scope.launch {
            runCatching { updater.check() }
                .onSuccess { rel ->
                    updateRelease = rel
                    if (rel == null) {
                        updateStage = TvUpdateStage.UP_TO_DATE
                        updateMessage = "星星大转盘 v${updater.installedVersionName} 已是最新版本"
                    } else {
                        val cached = updater.downloadedFile(rel)
                        if (cached != null) {
                            updateFile = cached
                            updateProgress = 100
                            updateStage = TvUpdateStage.READY
                            updateMessage = "新版本 v${rel.versionName} 已下载并通过校验"
                        } else {
                            updateStage = TvUpdateStage.AVAILABLE
                            updateMessage = rel.notes.ifBlank { "发现新版本 v${rel.versionName}" }
                        }
                    }
                    updateFocusPrimary = true
                }
                .onFailure { err ->
                    updateStage = TvUpdateStage.ERROR
                    updateMessage = err.message ?: "检查更新失败，请检查网络"
                    updateFocusPrimary = true
                }
        }
    }

    private fun startTvDownload() {
        val rel = updateRelease ?: return
        updateJob?.cancel()
        updateStage = TvUpdateStage.DOWNLOADING
        updateProgress = 0
        updateMessage = "正在下载 v${rel.versionName}（支持断点续传）…"
        updateJob = scope.launch {
            try {
                val file = updater.download(rel) { pct -> updateProgress = pct }
                updateFile = file
                updateProgress = 100
                updateStage = TvUpdateStage.READY
                updateMessage = "下载并校验完成，准备安装 v${rel.versionName}"
                updateFocusPrimary = true
            } catch (_: CancellationException) {
                // 用户按返回键暂停，保留 .part 断点文件
            } catch (err: Exception) {
                updateStage = TvUpdateStage.ERROR
                updateMessage = err.message ?: "下载失败，已保留断点"
                updateFocusPrimary = true
            }
        }
    }

    private fun triggerTvInstall() {
        val file = updateFile ?: return
        scope.launch {
            val started = runCatching { updater.install(file) }.getOrElse { err ->
                updateStage = TvUpdateStage.ERROR
                updateMessage = "启动安装失败：${err.message ?: "未知错误"}"
                return@launch
            }
            if (!started) {
                updateStage = TvUpdateStage.NEED_PERMISSION
                updateMessage = "请在系统设置中允许「安装未知应用」，返回后再按安装"
                updateFocusPrimary = true
            } else {
                showBanner("已调起系统安装界面")
                overlay = TvOverlay.PARENT
            }
        }
    }

    private fun handleUpdateKey(key: RemoteKey) {
        when (key) {
            RemoteKey.BACK -> {
                if (updateStage == TvUpdateStage.DOWNLOADING || updateStage == TvUpdateStage.CHECKING) {
                    updateJob?.cancel()
                    showBanner("已暂停更新，断点已保留")
                }
                overlay = TvOverlay.PARENT
            }
            RemoteKey.LEFT -> { updateFocusPrimary = true; sound.playFocus() }
            RemoteKey.RIGHT -> { updateFocusPrimary = false; sound.playFocus() }
            RemoteKey.OK -> when (updateStage) {
                TvUpdateStage.UP_TO_DATE -> overlay = TvOverlay.PARENT
                TvUpdateStage.AVAILABLE -> {
                    if (updateFocusPrimary) startTvDownload()
                    else {
                        updateRelease?.let { updater.postpone(it) }
                        overlay = TvOverlay.PARENT
                    }
                }
                TvUpdateStage.READY, TvUpdateStage.NEED_PERMISSION -> {
                    if (updateFocusPrimary) triggerTvInstall() else overlay = TvOverlay.PARENT
                }
                TvUpdateStage.ERROR -> {
                    if (updateFocusPrimary) {
                        if (updateRelease != null) startTvDownload() else openUpdateManualCheck()
                    } else {
                        overlay = TvOverlay.PARENT
                    }
                }
                TvUpdateStage.CHECKING, TvUpdateStage.DOWNLOADING -> {
                    updateJob?.cancel()
                    showBanner("已暂停更新，断点已保留")
                    overlay = TvOverlay.PARENT
                }
            }
            else -> Unit
        }
    }

    private fun handleParentKey(key: RemoteKey) {
        val rows = parentRows()
        when (key) {
            RemoteKey.BACK -> overlay = null
            RemoteKey.UP -> if (parentFocus > 0) { parentFocus--; sound.playFocus() }
            RemoteKey.DOWN -> if (parentFocus < rows.lastIndex) { parentFocus++; sound.playFocus() }
            RemoteKey.OK -> {
                rows.getOrNull(parentFocus)?.onTrigger?.invoke()
                sound.playFocus()
            }
            RemoteKey.LEFT -> rows.getOrNull(parentFocus)?.onLeftRight?.let { it(-1); sound.playFocus() }
            RemoteKey.RIGHT -> rows.getOrNull(parentFocus)?.onLeftRight?.let { it(1); sound.playFocus() }
            else -> Unit
        }
    }

    private fun showPairRequest(request: PairRequest) {
        activePairRequest?.decision?.complete(false)
        activePairRequest = request
        pairFocusAllow = true
        overlay = TvOverlay.PAIR
    }

    private fun dismissPairIfMatch(request: PairRequest) {
        if (activePairRequest === request) {
            activePairRequest = null
            if (overlay == TvOverlay.PAIR) overlay = null
        }
    }

    private fun handlePairKey(key: RemoteKey) {
        when (key) {
            RemoteKey.LEFT -> { pairFocusAllow = true; sound.playFocus() }
            RemoteKey.RIGHT -> { pairFocusAllow = false; sound.playFocus() }
            RemoteKey.OK -> {
                activePairRequest?.decision?.complete(pairFocusAllow)
                activePairRequest = null
                overlay = null
                if (pairFocusAllow) showBanner("📱 家长手机已配对连接")
            }
            RemoteKey.BACK -> {
                activePairRequest?.decision?.complete(false)
                activePairRequest = null
                overlay = null
            }
            else -> Unit
        }
    }

    private fun handleRemoteMergeNotice(notice: MergeNotice) {
        when {
            notice.praiseNote == "__CLEAR__" -> showBanner("📱 家长已清空今日剩余抽奖次数")
            notice.addedGrantCount > 0 -> {
                val praise = notice.praiseNote?.takeIf { it.isNotBlank() }
                val text = if (praise != null) {
                    "📱 「$praise」送来 +${notice.addedGrantCount} 次抽奖机会！"
                } else {
                    "📱 爸爸/妈妈送来 +${notice.addedGrantCount} 次抽奖机会！"
                }
                showBanner(text)
                sound.playWin(false)
            }
            notice.configUpdated -> showBanner("📱 手机端已更新转盘奖品与概率")
            notice.redeemedCount > 0 -> showBanner("📱 手机端已核销 ${notice.redeemedCount} 项奖励")
        }
    }

    private fun syncWebDavAsync(showFeedback: Boolean) {
        val acc = webDavAccount
        if (!acc.enabled || !acc.isConfigured) return
        scope.launch {
            val res = webDavSync.sync(acc, store.state.value)
            res.onSuccess { merged ->
                val notice = store.mergeRemote(merged)
                if (notice.addedGrantCount > 0) handleRemoteMergeNotice(notice)
                else if (showFeedback) showBanner("☁️ WebDAV 云端同步完成")
            }.onFailure { err ->
                if (showFeedback) showBanner("同步失败：${err.message ?: "请检查网络"}")
            }
        }
    }

    private fun refreshQr() {
        qrUrlText = lanServer.qrUrl() ?: "请连接家庭 Wi-Fi"
        qrBitmap = lanServer.buildQrBitmap(360)
    }

    fun showBanner(text: String) {
        bannerMessage = text
        bannerJob?.cancel()
        bannerJob = scope.launch {
            delay(3200)
            bannerMessage = null
        }
    }

    companion object {
        private const val HISTORY_PAGE_SIZE = 9
    }
}
