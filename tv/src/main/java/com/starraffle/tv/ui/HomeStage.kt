package com.starraffle.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starraffle.shared.engine.RaffleEngine
import com.starraffle.shared.model.formatYuan
import com.starraffle.tv.HomeFocus
import com.starraffle.tv.TvOverlay
import com.starraffle.tv.TvRaffleController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * TV 主舞台（960×540dp 固定逻辑画布，四周 48dp 安全边距）。
 */
@Composable
fun TvRaffleRoot(controller: TvRaffleController) {
    val state = controller.raffleState
    val shownRecords = controller.visibleRecords()
    val prizes = controller.activePrizes()
    val remaining = controller.remainingChances()
    val pendingCount = RaffleEngine.pendingRedeemCount(shownRecords)
    val unsettledYuan = formatYuan(RaffleEngine.unsettledMoneyCents(shownRecords))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(TvPalette.SkyTop, TvPalette.SkyMid, TvPalette.SkyBottom),
                ),
            ),
    ) {
        // 静态星点背景
        StarfieldBackdrop()

        // 主内容区（48dp 安全边距）
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 26.dp),
        ) {
            // 顶部极简导航栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFFFFD65A), Color(0xFFFF8A3D)))),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("⭐", style = tvText(17.sp))
                    }
                    Spacer(Modifier.width(10.dp))
                    BasicText("星星大转盘", style = tvText(20.sp, TvPalette.Text, FontWeight.ExtraBold))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TopNavPill(
                        icon = "🎁",
                        label = "领奖记录",
                        badge = pendingCount,
                        focused = controller.overlay == null && controller.homeFocus == HomeFocus.HISTORY,
                    )
                    TopNavPill(
                        icon = "🔒",
                        label = "家长设置",
                        badge = 0,
                        focused = controller.overlay == null && controller.homeFocus == HomeFocus.PARENT,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // 中部主区：左侧 12 格大转盘 + 右侧伴随面板
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // 转盘区
                Box(
                    modifier = Modifier.size(430.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    RaffleWheelCanvas(
                        prizes = prizes,
                        rotationProvider = { controller.wheelAngleDeg },
                        bulbPhaseProvider = { controller.bulbPhase },
                        winSliceIndex = controller.winSliceIndex,
                        winFlashOn = controller.winFlashOn,
                        pointerBounceProvider = { controller.pointerBounceDeg },
                        modifier = Modifier.size(418.dp),
                    )
                    SpinCenterHub(
                        focused = controller.overlay == null && controller.homeFocus == HomeFocus.HUB,
                        spinning = controller.spinning,
                        charging = controller.charging,
                        chargeProgress = controller.chargeProgress,
                        disabled = !state.config.unlimitedChances && remaining <= 0,
                        chargeEnabled = state.config.chargeSpinEnabled,
                    )
                }

                // 右侧伴随信息栏
                Column(
                    modifier = Modifier
                        .width(390.dp)
                        .fillMaxHeight()
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 今日机会卡
                    PanelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText("今日抽奖机会", style = tvText(13.sp, TvPalette.Muted, FontWeight.Bold))
                            BasicText(
                                text = if (state.config.unlimitedChances) "无限模式" else "剩 $remaining 次",
                                style = tvText(13.sp, TvPalette.Gold, FontWeight.ExtraBold),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        if (state.config.unlimitedChances) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0x2834D399))
                                    .border(1.dp, Color(0x7034D399), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                            ) {
                                BasicText("∞ 畅玩不限次数", style = tvText(14.sp, TvPalette.MintText, FontWeight.ExtraBold))
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val slots = maxOf(5, remaining).coerceAtMost(8)
                                for (i in 0 until slots) {
                                    val lit = i < remaining
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(if (lit) Color(0x38FFC845) else Color(0x0DFFFFFF))
                                            .border(
                                                1.dp,
                                                if (lit) Color(0xA6FFC845) else Color(0x18FFFFFF),
                                                RoundedCornerShape(9.dp),
                                            )
                                            .alpha(if (lit) 1f else 0.35f),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BasicText("⭐", style = tvText(16.sp))
                                    }
                                }
                            }
                        }
                    }

                    // 存钱罐统计
                    PanelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            StatTile(
                                label = "已攒零花钱",
                                value = "¥ $unsettledYuan",
                                valueColor = TvPalette.Gold,
                                modifier = Modifier.weight(1f),
                            )
                            StatTile(
                                label = "待兑现奖励",
                                value = "$pendingCount 项",
                                valueColor = Color(0xFFFF8AA0),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    // 最近中奖（最多 3 条）
                    PanelCard(modifier = Modifier.weight(1f)) {
                        BasicText("最近中奖", style = tvText(13.sp, TvPalette.Muted, FontWeight.Bold))
                        Spacer(Modifier.height(8.dp))
                        val recent = shownRecords.take(3)
                        if (recent.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText("按 OK 转动转盘，赢取第一份奖励", style = tvText(12.sp, TvPalette.Faint, FontWeight.Medium))
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                recent.forEach { rec ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(TvPalette.PanelSoft)
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        BasicText(rec.icon, style = tvText(17.sp))
                                        Spacer(Modifier.width(9.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            BasicText(
                                                text = rec.prizeName,
                                                style = tvText(13.sp, TvPalette.Text, FontWeight.Bold),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val recTime = rec.redeemedAt?.let { rt ->
                                                "中奖 ${formatTimeShort(rec.createdAt)} · 核销 ${formatTimeShort(rt)}"
                                            } ?: "中奖 ${formatTimeShort(rec.createdAt)}"
                                            BasicText(
                                                text = recTime,
                                                style = tvText(9.5.sp, TvPalette.Muted, FontWeight.Normal),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        StatusBadge(redeemed = rec.isRedeemed)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 底部极简遥控器提示
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicText(
                    "OK 短按开转 / 长按蓄力   ·   ↑ 领奖记录与家长设置",
                    style = tvText(11.sp, TvPalette.Faint, FontWeight.Medium),
                )
                BasicText(
                    "菜单键 家长设置   ·   返回键 返回",
                    style = tvText(11.sp, TvPalette.Faint, FontWeight.Medium),
                )
            }
        }

        // 浮层路由
        when (controller.overlay) {
            TvOverlay.WIN -> WinCelebrationOverlay(controller)
            TvOverlay.HISTORY -> HistoryOverlay(controller)
            TvOverlay.LOCK -> ParentLockOverlay(controller)
            TvOverlay.PARENT -> ParentSettingsOverlay(controller)
            TvOverlay.PAIR -> PhonePairOverlay(controller)
            TvOverlay.UPDATE -> TvUpdateOverlay(controller)
            null -> Unit
        }

        // 顶部表扬 / 同步通知横幅
        AnimatedVisibility(
            visible = controller.bannerMessage != null,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 68.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xF2181C42))
                    .border(1.5.dp, TvPalette.Gold, RoundedCornerShape(999.dp))
                    .padding(horizontal = 22.dp, vertical = 9.dp),
            ) {
                BasicText(
                    text = controller.bannerMessage.orEmpty(),
                    style = tvText(14.sp, TvPalette.Text, FontWeight.Bold),
                )
            }
        }
    }
}

@Composable
private fun StarfieldBackdrop() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        for (i in 0 until 40) {
            val x = ((i * 197 + 43) % 1000) / 1000f * size.width
            val y = ((i * 113 + 29) % 1000) / 1000f * size.height
            val r = (1.0f + (i % 3) * 0.7f).dp.toPx()
            drawCircle(
                color = Color(0xFFFFF7D6).copy(alpha = 0.20f + (i % 4) * 0.12f),
                radius = r,
                center = Offset(x, y),
            )
        }
    }
}

@Composable
private fun TopNavPill(icon: String, label: String, badge: Int, focused: Boolean) {
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, tween(150), label = "nav")
    Row(
        modifier = Modifier
            .scale(scale)
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(if (focused) TvPalette.Gold else Color(0x18FFFFFF))
            .border(1.5.dp, if (focused) Color(0xFFFFF5CC) else TvPalette.Border, RoundedCornerShape(17.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BasicText(icon, style = tvText(13.sp))
        BasicText(label, style = tvText(13.sp, if (focused) TvPalette.GoldOn else TvPalette.Text, FontWeight.ExtraBold))
        if (badge > 0) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (focused) TvPalette.GoldOn else TvPalette.Coral)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                BasicText("$badge", style = tvText(10.sp, if (focused) TvPalette.Gold else Color.White, FontWeight.ExtraBold))
            }
        }
    }
}

@Composable
private fun SpinCenterHub(
    focused: Boolean,
    spinning: Boolean,
    charging: Boolean,
    chargeProgress: Float,
    disabled: Boolean,
    chargeEnabled: Boolean,
) {
    val scale by animateFloatAsState(
        targetValue = when {
            charging -> 1.02f
            focused -> 1.09f
            else -> 1f
        },
        animationSpec = tween(150),
        label = "hub",
    )

    Box(
        modifier = Modifier
            .scale(scale)
            .size(106.dp),
        contentAlignment = Alignment.Center,
    ) {
        // 蓄力圆环
        if (charging) {
            Canvas(modifier = Modifier.size(106.dp)) {
                drawArc(
                    color = Color(0x40FFFFFF),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = 5.dp.toPx()),
                )
                drawArc(
                    color = TvPalette.Gold,
                    startAngle = -90f,
                    sweepAngle = 360f * chargeProgress,
                    useCenter = false,
                    style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }

        val bgBrush = if (disabled && !spinning) {
            Brush.radialGradient(listOf(Color(0xFF686A8C), Color(0xFF494B69)))
        } else {
            Brush.radialGradient(listOf(Color(0xFFFF8AA0), Color(0xFFFF4F70), TvPalette.CoralDeep))
        }

        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(bgBrush)
                .border(
                    width = if (focused) 4.dp else 3.dp,
                    color = if (focused) TvPalette.Gold else Color(0xFFFFF4D2),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val mainLabel = when {
                    charging -> "蓄力\n${(chargeProgress * 100).toInt()}%"
                    spinning -> "好运\n来啦"
                    disabled -> "抽完\n啦"
                    else -> "开始\n抽奖"
                }
                val subLabel = when {
                    charging -> "松手开转"
                    spinning -> "转动中"
                    disabled -> "请家长加次"
                    chargeEnabled -> "按 OK / 长按"
                    else -> "按 OK 转"
                }
                BasicText(mainLabel, style = tvText(16.sp, Color.White, FontWeight.Black, TextAlign.Center))
                Spacer(Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x36000000))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    BasicText(subLabel, style = tvText(8.5.sp, Color(0xFFFFF8EB), FontWeight.Bold))
                }
            }
        }
    }
}

@Composable
internal fun PanelCard(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(TvPalette.Panel)
            .border(1.dp, TvPalette.Border, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 13.dp),
        content = content,
    )
}

@Composable
private fun StatTile(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(TvPalette.PanelSoft)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        BasicText(label, style = tvText(11.sp, TvPalette.Muted, FontWeight.SemiBold))
        Spacer(Modifier.height(4.dp))
        BasicText(value, style = tvText(22.sp, valueColor, FontWeight.Black))
    }
}

@Composable
internal fun StatusBadge(redeemed: Boolean) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (redeemed) Color(0x2834D399) else Color(0x2EFFC845))
            .border(
                1.dp,
                if (redeemed) Color(0x6634D399) else Color(0x66FFC845),
                RoundedCornerShape(8.dp),
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        BasicText(
            text = if (redeemed) "已兑现" else "待兑现",
            style = tvText(10.sp, if (redeemed) TvPalette.MintText else TvPalette.Gold, FontWeight.Bold),
        )
    }
}

internal fun formatTimeShort(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))
