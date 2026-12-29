package com.starraffle.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starraffle.shared.engine.RaffleEngine
import com.starraffle.shared.model.PrizeTier
import com.starraffle.shared.update.formatFileSize
import com.starraffle.tv.LockPurpose
import com.starraffle.tv.TvRaffleController
import com.starraffle.tv.TvUpdateStage
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.random.Random

@Composable
fun WinCelebrationOverlay(controller: TvRaffleController) {
    val prize = controller.lastWinPrize ?: return
    val isBig = prize.tier.isRare

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD6080A18)),
        contentAlignment = Alignment.Center,
    ) {
        CelebrationSunburst(isBig = isBig)
        ConfettiCanvas(isBig = isBig)

        Column(
            modifier = Modifier
                .width(420.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.verticalGradient(
                        if (isBig) listOf(Color(0xFF47246A), Color(0xFF1F1442))
                        else listOf(Color(0xFF25225C), Color(0xFF17173E)),
                    ),
                )
                .border(2.5.dp, if (isBig) Color(0xFFFFE07D) else TvPalette.Gold, RoundedCornerShape(22.dp))
                .padding(horizontal = 28.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val tierLabel = when {
                prize.tier == PrizeTier.SUPER -> "👑 终极超级大奖！"
                prize.tier == PrizeTier.JACKPOT -> "🏆 超级特等奖！"
                prize.tier == PrizeTier.BIG -> "⭐ 稀有大奖！"
                prize.freeSpin -> "⚡ 好运加倍！"
                else -> "🎉 恭喜中奖"
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isBig) TvPalette.Gold else Color(0x33FFC845))
                    .padding(horizontal = 16.dp, vertical = 5.dp),
            ) {
                BasicText(
                    text = tierLabel,
                    style = tvText(13.sp, if (isBig) TvPalette.GoldOn else TvPalette.Gold, FontWeight.Black),
                )
            }

            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0x1EFFFFFF))
                    .border(1.5.dp, Color(0x38FFFFFF), RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(prize.icon, style = tvText(48.sp))
            }

            Spacer(Modifier.height(14.dp))
            BasicText(prize.name, style = tvText(30.sp, TvPalette.Text, FontWeight.Black, TextAlign.Center))
            Spacer(Modifier.height(8.dp))
            BasicText(
                text = if (prize.freeSpin) "这次不扣机会，马上再转一次！" else "已记入领奖记录，找爸爸妈妈兑现吧",
                style = tvText(13.sp, TvPalette.Muted, FontWeight.Medium, TextAlign.Center),
            )

            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                controller.winActions.forEachIndexed { idx, action ->
                    TvActionButton(
                        label = action.label,
                        primary = action.primary,
                        focused = controller.winFocusIndex == idx,
                    )
                }
            }
        }
    }
}

private data class ConfettiPiece(
    val x0: Float,
    val y0: Float,
    val vx: Float,
    val vy: Float,
    val size: Float,
    val color: Color,
    val rotSpeed: Float,
)

@Composable
private fun CelebrationSunburst(isBig: Boolean) {
    var deg by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = System.currentTimeMillis()
        while (true) {
            deg = System.currentTimeMillis() - start
            delay(16)
        }
    }
    val angle = (deg * 0.018f) % 360f
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = size.maxDimension * 0.52f
        val rayColor = if (isBig) Color(0x28FFD65A) else Color(0x18FFC845)
        rotate(degrees = angle, pivot = Offset(cx, cy)) {
            val rayCount = 12
            val sweep = 360f / rayCount
            for (i in 0 until rayCount) {
                drawArc(
                    brush = Brush.radialGradient(
                        colors = listOf(rayColor, Color.Transparent),
                        center = Offset(cx, cy),
                        radius = radius,
                    ),
                    startAngle = i * sweep,
                    sweepAngle = sweep * 0.42f,
                    useCenter = true,
                    topLeft = Offset(cx - radius, cy - radius),
                    size = Size(radius * 2f, radius * 2f),
                )
            }
        }
    }
}

@Composable
private fun ConfettiCanvas(isBig: Boolean) {
    val pieces = remember(isBig) {
        val count = if (isBig) 95 else 48
        val colors = listOf(Color(0xFFFFD65A), Color(0xFFFF5C77), Color(0xFF38BDF8), Color(0xFF34D399), Color(0xFFA78BFA))
        List(count) {
            ConfettiPiece(
                x0 = 0.5f + (Random.nextFloat() - 0.5f) * 0.2f,
                y0 = 0.45f + (Random.nextFloat() - 0.5f) * 0.12f,
                vx = (Random.nextFloat() - 0.5f) * (if (isBig) 0.95f else 0.72f),
                vy = -(0.35f + Random.nextFloat() * (if (isBig) 0.75f else 0.55f)),
                size = 6f + Random.nextFloat() * 7f,
                color = colors[it % colors.size],
                rotSpeed = (Random.nextFloat() - 0.5f) * 320f,
            )
        }
    }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = System.currentTimeMillis()
        while (elapsedMs < 3600L) {
            elapsedMs = System.currentTimeMillis() - start
            delay(16)
        }
    }
    val t = elapsedMs / 1000f
    Canvas(modifier = Modifier.fillMaxSize()) {
        val alpha = (1f - t / 3.4f).coerceIn(0f, 1f)
        if (alpha <= 0f) return@Canvas
        pieces.forEach { p ->
            val x = (p.x0 + p.vx * t) * size.width
            val y = (p.y0 + p.vy * t + 0.42f * t * t) * size.height
            if (y in -20f..(size.height + 20f)) {
                rotate(p.rotSpeed * t, pivot = Offset(x, y)) {
                    drawRect(
                        color = p.color.copy(alpha = alpha),
                        topLeft = Offset(x - p.size / 2f, y - p.size / 3f),
                        size = Size(p.size, p.size * 0.6f),
                    )
                }
            }
        }
    }
}

@Composable
fun HistoryOverlay(controller: TvRaffleController) {
    val all = controller.raffleState.winRecords
    val pendingCount = all.count { !it.isRedeemed }
    val shown = controller.currentHistoryPageItems()
    val totalPages = controller.historyPageCount()
    val curPage = (controller.historyPage + 1).coerceIn(1, totalPages)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD6080A18)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(780.dp)
                .height(440.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF1B1F48), Color(0xFF131635))))
                .border(1.5.dp, TvPalette.Border, RoundedCornerShape(20.dp))
                .padding(24.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText("🎁 领奖记录", style = tvText(22.sp, TvPalette.Text, FontWeight.Black))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TabPill(
                        label = "待兑现 ($pendingCount)",
                        selected = controller.historyPendingOnly,
                        focused = controller.historyFocusOnTabs && controller.historyTabFocus == 0,
                    )
                    TabPill(
                        label = "全部记录 (${all.size})",
                        selected = !controller.historyPendingOnly,
                        focused = controller.historyFocusOnTabs && controller.historyTabFocus == 1,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            if (shown.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("目前没有待兑现的奖励啦 🎉", style = tvText(16.sp, TvPalette.Muted, FontWeight.Bold))
                }
            } else {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    for (row in 0 until 3) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(11.dp),
                        ) {
                            for (col in 0 until 3) {
                                val idx = row * 3 + col
                                val item = shown.getOrNull(idx)
                                if (item != null) {
                                    val focused = !controller.historyFocusOnTabs && controller.historyGridFocus == idx
                                    val scale by animateFloatAsState(if (focused) 1.04f else 1f, tween(130), label = "hc")
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(94.dp)
                                            .scale(scale)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (focused) Color(0x2EFFC845) else TvPalette.PanelSoft)
                                            .border(
                                                width = if (focused) 2.dp else 1.dp,
                                                color = if (focused) TvPalette.Gold else TvPalette.Border,
                                                shape = RoundedCornerShape(14.dp),
                                            )
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            BasicText(item.icon, style = tvText(22.sp))
                                            Spacer(Modifier.width(8.dp))
                                            BasicText(
                                                text = item.prizeName,
                                                style = tvText(14.sp, TvPalette.Text, FontWeight.ExtraBold),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.Bottom,
                                        ) {
                                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                BasicText("中奖 ${formatTimeShort(item.createdAt)}", style = tvText(9.5.sp, TvPalette.Muted))
                                                item.redeemedAt?.let { rt ->
                                                    BasicText("核销 ${formatTimeShort(rt)}", style = tvText(9.5.sp, TvPalette.MintText, FontWeight.SemiBold))
                                                }
                                            }
                                            StatusBadge(redeemed = item.isRedeemed)
                                        }
                                    }
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BasicText("选中「待兑现」奖励按 OK，家长验证后可盖章核销", style = tvText(11.sp, TvPalette.Muted, FontWeight.Normal))
                val pageHint = if (totalPages > 1) "第 $curPage / $totalPages 页 · 方向键翻页 · 返回键退出" else "按返回键回到转盘"
                BasicText(pageHint, style = tvText(11.sp, TvPalette.Gold, FontWeight.Medium))
            }
        }
    }
}

@Composable
fun ParentLockOverlay(controller: TvRaffleController) {
    val isDefaultPin = controller.raffleState.config.parentPin == com.starraffle.shared.model.RaffleConfig.DEFAULT_PARENT_PIN
    val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "清空", "0", "退格")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD9080A18)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(380.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF1F2352), Color(0xFF141738))))
                .border(2.dp, Color(0x80FFC845), RoundedCornerShape(22.dp))
                .padding(horizontal = 28.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(
                text = if (controller.lockPurpose == LockPurpose.REDEEM) "🔒 输入密码核销" else "🔒 家长密码验证",
                style = tvText(19.sp, TvPalette.Text, FontWeight.Black),
            )
            Spacer(Modifier.height(5.dp))
            BasicText(
                text = if (isDefaultPin) "请输入 4 位密码（初始 1234）" else "请输入 4 位家长管理密码",
                style = tvText(11.sp, TvPalette.Muted, FontWeight.Medium),
            )

            Spacer(Modifier.height(14.dp))

            // 4 位掩码圆点
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                for (i in 0 until 4) {
                    val filled = i < controller.pinInput.length
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (filled) Color(0x38FFC845) else TvPalette.PanelSoft)
                            .border(1.5.dp, if (filled) TvPalette.Gold else TvPalette.Border, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (filled) {
                            Box(
                                modifier = Modifier
                                    .size(11.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(TvPalette.Gold),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // 3×4 遥控器数字键盘
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in 0 until 4) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (c in 0 until 3) {
                            val idx = r * 3 + c
                            val focused = controller.pinPadFocus == idx
                            val label = keys[idx]
                            val isAction = idx == 9 || idx == 11
                            val scale by animateFloatAsState(if (focused) 1.06f else 1f, tween(110), label = "pk")
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .scale(scale)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(if (focused) TvPalette.Gold else TvPalette.PanelSoft)
                                    .border(
                                        width = 1.5.dp,
                                        color = if (focused) Color(0xFFFFF7D6) else TvPalette.Border,
                                        shape = RoundedCornerShape(11.dp),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(
                                    text = label,
                                    style = tvText(
                                        size = if (isAction) 12.sp else 18.sp,
                                        color = if (focused) TvPalette.GoldOn else TvPalette.Text,
                                        weight = FontWeight.Black,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            BasicText(
                text = controller.lockError.ifEmpty { "方向键选择或直接按遥控器数字键" },
                style = tvText(
                    size = 11.sp,
                    color = if (controller.lockError.isNotEmpty()) Color(0xFFFF7B93) else TvPalette.Faint,
                    weight = FontWeight.Bold,
                ),
            )
        }
    }
}

@Composable
fun ParentSettingsOverlay(controller: TvRaffleController) {
    val rows = controller.parentRows()
    val prizes = controller.activePrizes()
    val cfg = controller.raffleState.config
    val sortedByProb = prizes.sortedByDescending { RaffleEngine.effectiveWeight(it, cfg.equalProbability) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD9080A18)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(800.dp)
                .height(456.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF1B1F48), Color(0xFF131635))))
                .border(1.5.dp, TvPalette.Border, RoundedCornerShape(20.dp))
                .padding(22.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText("⚙️ 家长设置", style = tvText(20.sp, TvPalette.Text, FontWeight.Black))
                BasicText("方向键选择 · OK 切换 · 返回关闭", style = tvText(11.sp, TvPalette.Muted, FontWeight.Normal))
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // 左列：遥控器快捷设置（可滚动列表，始终保持舒适行高并跟随焦点自动滚动）
                val listState = rememberLazyListState()
                LaunchedEffect(controller.parentFocus) {
                    listState.animateScrollToItem(controller.parentFocus.coerceIn(0, rows.lastIndex.coerceAtLeast(0)))
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1.15f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    itemsIndexed(rows) { idx, row ->
                        val focused = controller.parentFocus == idx
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (focused) Color(0x30FFC845) else TvPalette.PanelSoft)
                                .border(
                                    width = if (focused) 1.5.dp else 1.dp,
                                    color = if (focused) TvPalette.Gold else TvPalette.Border,
                                    shape = RoundedCornerShape(11.dp),
                                )
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            BasicText(row.label, style = tvText(13.sp, TvPalette.Text, FontWeight.Bold))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (focused) TvPalette.Gold else Color(0x38000000))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                BasicText(
                                    text = row.value,
                                    style = tvText(11.sp, if (focused) TvPalette.GoldOn else TvPalette.Gold, FontWeight.ExtraBold),
                                )
                            }
                        }
                    }
                }

                // 右列：手机扫码二维码 + 12 格当前概率一览
                Column(
                    modifier = Modifier
                        .weight(0.85f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0x10FFFFFF))
                        .border(1.dp, TvPalette.Border, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BasicText("📱 手机扫码改奖品与概率", style = tvText(14.sp, TvPalette.Text, FontWeight.ExtraBold))
                        Spacer(Modifier.height(2.dp))
                        BasicText("同一 Wi-Fi 免装 App，或用手机伴侣自动连", style = tvText(10.sp, TvPalette.Muted))
                    }

                    Box(
                        modifier = Modifier
                            .size(116.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .padding(6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = controller.qrBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            BasicText("未连 Wi-Fi", style = tvText(11.sp, Color.DarkGray))
                        }
                    }

                    BasicText(
                        text = controller.qrUrlText,
                        style = tvText(10.sp, TvPalette.Sky, FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    // 12 项实时概率一览（2 列 × 6 行）
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val pairs = sortedByProb.take(12).chunked(2)
                        pairs.forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                pair.forEach { item ->
                                    val pct = RaffleEngine.probabilityPercent(item, prizes, cfg.equalProbability)
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(TvPalette.PanelSoft)
                                            .padding(horizontal = 6.dp, vertical = 3.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        BasicText(
                                            text = "${item.icon} ${item.shortName}",
                                            style = tvText(9.5.sp, TvPalette.Text, FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        BasicText(
                                            text = String.format(Locale.US, "%.1f%%", pct),
                                            style = tvText(9.5.sp, TvPalette.Gold, FontWeight.Bold),
                                        )
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PhonePairOverlay(controller: TvRaffleController) {
    val req = controller.activePairRequest ?: return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD9080A18)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF1F2352), Color(0xFF141738))))
                .border(2.dp, TvPalette.Gold, RoundedCornerShape(20.dp))
                .padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText("📱 手机请求连接", style = tvText(21.sp, TvPalette.Text, FontWeight.Black))
            Spacer(Modifier.height(10.dp))
            BasicText(
                text = "「${req.phoneName}」想连接到星星大转盘管理奖品与同步记录，是否允许？",
                style = tvText(14.sp, TvPalette.Muted, FontWeight.Medium, TextAlign.Center),
            )
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                TvActionButton("允许连接", primary = true, focused = controller.pairFocusAllow)
                TvActionButton("拒绝", primary = false, focused = !controller.pairFocusAllow)
            }
        }
    }
}

@Composable
fun TvUpdateOverlay(controller: TvRaffleController) {
    val stage = controller.updateStage
    val rel = controller.updateRelease
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD9080A18)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF1F2352), Color(0xFF141738))))
                .border(2.dp, TvPalette.Gold, RoundedCornerShape(22.dp))
                .padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val title = when (stage) {
                TvUpdateStage.CHECKING -> "⬆️ 正在检查更新"
                TvUpdateStage.UP_TO_DATE -> "✅ 已是最新版本"
                TvUpdateStage.AVAILABLE -> "🎉 发现新版本 v${rel?.versionName.orEmpty()}"
                TvUpdateStage.DOWNLOADING -> "⬇️ 正在下载 v${rel?.versionName.orEmpty()}"
                TvUpdateStage.READY -> "✅ 安装包已就绪"
                TvUpdateStage.NEED_PERMISSION -> "🔐 需要安装权限"
                TvUpdateStage.ERROR -> "⚠️ 更新遇到问题"
            }
            BasicText(title, style = tvText(20.sp, TvPalette.Text, FontWeight.Black))

            if (rel != null && rel.size > 0L && stage == TvUpdateStage.AVAILABLE) {
                Spacer(Modifier.height(4.dp))
                BasicText("安装包大小：${formatFileSize(rel.size)}", style = tvText(11.sp, TvPalette.Gold, FontWeight.Bold))
            }

            Spacer(Modifier.height(12.dp))
            BasicText(
                text = controller.updateMessage,
                style = tvText(13.sp, TvPalette.Muted, FontWeight.Medium, TextAlign.Center),
            )

            if (stage == TvUpdateStage.DOWNLOADING) {
                Spacer(Modifier.height(16.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(TvPalette.PanelSoft),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((controller.updateProgress / 100f).coerceIn(0f, 1f))
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(TvPalette.Gold),
                    )
                }
                Spacer(Modifier.height(8.dp))
                BasicText("${controller.updateProgress}% · 按返回键可暂停（保留断点）", style = tvText(11.sp, TvPalette.Gold, FontWeight.Bold))
            }

            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                when (stage) {
                    TvUpdateStage.CHECKING, TvUpdateStage.DOWNLOADING -> {
                        TvActionButton("取消并返回", primary = false, focused = true)
                    }
                    TvUpdateStage.UP_TO_DATE -> {
                        TvActionButton("知道了", primary = true, focused = true)
                    }
                    TvUpdateStage.AVAILABLE -> {
                        TvActionButton("立即更新", primary = true, focused = controller.updateFocusPrimary)
                        TvActionButton("稍后再说", primary = false, focused = !controller.updateFocusPrimary)
                    }
                    TvUpdateStage.READY -> {
                        TvActionButton("立即安装", primary = true, focused = controller.updateFocusPrimary)
                        TvActionButton("稍后", primary = false, focused = !controller.updateFocusPrimary)
                    }
                    TvUpdateStage.NEED_PERMISSION -> {
                        TvActionButton("继续安装", primary = true, focused = controller.updateFocusPrimary)
                        TvActionButton("取消", primary = false, focused = !controller.updateFocusPrimary)
                    }
                    TvUpdateStage.ERROR -> {
                        TvActionButton("重试", primary = true, focused = controller.updateFocusPrimary)
                        TvActionButton("关闭", primary = false, focused = !controller.updateFocusPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun TvActionButton(label: String, primary: Boolean, focused: Boolean) {
    val scale by animateFloatAsState(if (focused) 1.07f else 1f, tween(130), label = "btn")
    Box(
        modifier = Modifier
            .scale(scale)
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                when {
                    focused -> TvPalette.Gold
                    primary -> TvPalette.Coral
                    else -> Color(0x20FFFFFF)
                },
            )
            .border(
                width = 1.5.dp,
                color = if (focused) Color(0xFFFFF7D6) else TvPalette.Border,
                shape = RoundedCornerShape(20.dp),
            )
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = tvText(14.sp, if (focused) TvPalette.GoldOn else Color.White, FontWeight.ExtraBold))
    }
}

@Composable
private fun TabPill(label: String, selected: Boolean, focused: Boolean) {
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(
                when {
                    focused -> TvPalette.Gold
                    selected -> Color(0x30FFC845)
                    else -> TvPalette.PanelSoft
                },
            )
            .border(
                1.dp,
                when {
                    focused -> Color(0xFFFFF7D6)
                    selected -> Color(0x80FFC845)
                    else -> Color.Transparent
                },
                RoundedCornerShape(15.dp),
            )
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            style = tvText(
                12.sp,
                when {
                    focused -> TvPalette.GoldOn
                    selected -> TvPalette.Gold
                    else -> TvPalette.Muted
                },
                FontWeight.ExtraBold,
            ),
        )
    }
}
