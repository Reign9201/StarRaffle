package com.starraffle.phone.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starraffle.phone.PhoneController
import com.starraffle.phone.PhoneUpdateStage
import com.starraffle.shared.engine.RaffleEngine
import com.starraffle.shared.model.DefaultPrizes
import com.starraffle.shared.model.PrizeItem
import com.starraffle.shared.model.PrizeTier
import com.starraffle.shared.model.RaffleConfig
import com.starraffle.shared.model.WebDavAccount
import com.starraffle.shared.model.WinRecord
import com.starraffle.shared.model.formatYuan
import com.starraffle.shared.update.formatFileSize
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneApp(controller: PhoneController) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showTvSheet by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(controller.statusBanner) {
        controller.statusBanner?.let { snackbar.showSnackbar(it) }
    }

    PhoneTheme {
        if (controller.isLocked) {
            PhonePinLockScreen(
                isDefaultPin = controller.raffleState.config.parentPin == RaffleConfig.DEFAULT_PARENT_PIN,
                onVerify = controller::verifyPin,
            )
            return@PhoneTheme
        }

        if (showQrScanner) {
            QrScannerScreen(
                onClose = { showQrScanner = false },
                onScanned = { scanned ->
                    showQrScanner = false
                    controller.connectByQrUrl(scanned)
                },
            )
            return@PhoneTheme
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PhoneColors.Bg),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 现代沉浸顶部头（浅色通透，直接承接状态栏）
                TopModernHeader(
                    title = when (selectedTab) {
                        0 -> "星星大转盘"
                        1 -> "兑现账本"
                        else -> "转盘设置"
                    },
                    online = controller.pairedTv != null && controller.tvOnline,
                    pairedName = controller.pairedTv?.name,
                    discoveredCount = controller.discoveredTvs.size,
                    onClickTvPill = { showTvSheet = true },
                    onClickScan = { showQrScanner = true },
                    onClickSync = {
                        controller.syncWithTvNow(silent = false)
                        controller.syncWebDav(showToast = true)
                    },
                )

                // 主内容区
                Box(modifier = Modifier.weight(1f)) {
                    when (selectedTab) {
                        0 -> QuickControlTab(controller)
                        1 -> LedgerTab(controller)
                        else -> SettingsTab(controller)
                    }
                }

                // 现代极简底栏
                ModernBottomBar(
                    selected = selectedTab,
                    pendingCount = RaffleEngine.pendingRedeemCount(controller.raffleState.winRecords),
                    onSelect = { selectedTab = it },
                )
            }

            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 78.dp, start = 16.dp, end = 16.dp),
            )
        }

        if (showTvSheet) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showTvSheet = false },
                sheetState = sheetState,
                containerColor = Color.White,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            ) {
                TvConnectionSheetContent(
                    controller = controller,
                    onOpenScanner = {
                        showTvSheet = false
                        showQrScanner = true
                    },
                    onDismiss = { showTvSheet = false },
                )
            }
        }
    }
}

@Composable
private fun TopModernHeader(
    title: String,
    online: Boolean,
    pairedName: String?,
    discoveredCount: Int,
    onClickTvPill: () -> Unit,
    onClickScan: () -> Unit,
    onClickSync: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            fontSize = 26.sp,
            fontWeight = FontWeight.Black,
            color = PhoneColors.Ink,
            letterSpacing = (-0.3).sp,
        )

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 电视状态胶囊
            val dotColor = when {
                online -> PhoneColors.Mint
                discoveredCount > 0 -> PhoneColors.Gold
                else -> PhoneColors.InkFaint
            }
            val pillLabel = when {
                online -> pairedName?.take(8) ?: "电视在线"
                discoveredCount > 0 -> "发现电视"
                pairedName != null -> "电视离线"
                else -> "连接电视"
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White)
                    .border(1.dp, PhoneColors.CardBorder, RoundedCornerShape(999.dp))
                    .clickable(onClick = onClickTvPill)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Text(pillLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Ink)
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = PhoneColors.InkFaint, modifier = Modifier.size(16.dp))
            }

            // 快捷摄像头扫码按钮
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(1.dp, PhoneColors.CardBorder, CircleShape)
                    .clickable(onClick = onClickScan),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.QrCodeScanner, contentDescription = "扫码连接", tint = PhoneColors.Ink, modifier = Modifier.size(18.dp))
            }

            // 同步按钮
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(1.dp, PhoneColors.CardBorder, CircleShape)
                    .clickable(onClick = onClickSync),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "同步", tint = PhoneColors.Ink, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun ModernBottomBar(selected: Int, pendingCount: Int, onSelect: (Int) -> Unit) {
    Surface(
        color = Color.White,
        shadowElevation = 10.dp,
        border = BorderStroke(0.5.dp, PhoneColors.CardBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(64.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BottomNavItem(
                label = "快捷控制",
                icon = if (selected == 0) Icons.Rounded.AutoAwesome else Icons.Outlined.AutoAwesome,
                selected = selected == 0,
                badge = 0,
                onClick = { onSelect(0) },
                modifier = Modifier.weight(1f),
            )
            BottomNavItem(
                label = "兑现账本",
                icon = if (selected == 1) Icons.Rounded.AccountBalanceWallet else Icons.Outlined.AccountBalanceWallet,
                selected = selected == 1,
                badge = pendingCount,
                onClick = { onSelect(1) },
                modifier = Modifier.weight(1f),
            )
            BottomNavItem(
                label = "转盘设置",
                icon = if (selected == 2) Icons.Rounded.Tune else Icons.Outlined.Tune,
                selected = selected == 2,
                badge = 0,
                onClick = { onSelect(2) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BottomNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badge: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = if (selected) PhoneColors.Coral else PhoneColors.InkSecondary
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(23.dp))
            if (badge > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clip(CircleShape)
                        .background(PhoneColors.Coral)
                        .padding(horizontal = 5.dp),
                ) {
                    Text(
                        text = if (badge > 9) "9+" else "$badge",
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
            color = tint,
        )
    }
}

// ── Tab 1：快捷控制 ──────────────────────────────────────────────────────────
@Composable
private fun QuickControlTab(controller: PhoneController) {
    val state = controller.raffleState
    val remaining = controller.remainingChances()
    val pending = state.winRecords.filter { !it.isRedeemed }
    val unsettledYuan = formatYuan(RaffleEngine.unsettledMoneyCents(state.winRecords))
    var praiseNote by remember { mutableStateOf("认真写完作业") }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showRecordsCleanup by remember { mutableStateOf(false) }
    var confirmingRedeem by remember { mutableStateOf<WinRecord?>(null) }
    val presets = listOf("认真写完作业", "主动收拾玩具", "早睡表现棒", "认真练字读书", "主动帮做家务")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. 星空渐变英雄卡片（剩余次数 + 星星可视化 + 零花钱概览）
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(14.dp, RoundedCornerShape(24.dp), ambientColor = Color(0x401B1D48), spotColor = Color(0x551B1D48))
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(PhoneColors.HeroStart, PhoneColors.HeroMid, PhoneColors.HeroEnd),
                        ),
                    )
                    .padding(20.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("今日剩余抽奖机会", color = Color(0xFFD6D5F2), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0x1FFFFFFF))
                                .clickable { controller.toggleUnlimited() }
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (state.config.unlimitedChances) PhoneColors.Mint else Color(0x66FFFFFF)),
                            )
                            Text(
                                text = if (state.config.unlimitedChances) "无限次 · 开" else "无限次",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (state.config.unlimitedChances) "∞" else "$remaining",
                            color = Color.White,
                            fontSize = 48.sp,
                            fontWeight = FontWeight.Black,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            lineHeight = 48.sp,
                        )
                        Text(
                            text = if (state.config.unlimitedChances) "畅玩不限次数" else "次",
                            color = Color(0xFFE6E4FA),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }

                    // 星星直观指示条
                    if (!state.config.unlimitedChances) {
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            val totalSlots = maxOf(5, remaining).coerceAtMost(8)
                            for (i in 0 until totalSlots) {
                                val lit = i < remaining
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (lit) Color(0x38FFC845) else Color(0x14FFFFFF))
                                        .border(
                                            1.dp,
                                            if (lit) Color(0x99FFC845) else Color(0x1EFFFFFF),
                                            RoundedCornerShape(9.dp),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(if (lit) "⭐" else "☆", fontSize = 15.sp, color = Color(0x80FFFFFF))
                                }
                            }
                        }
                    }

                    // 底部数据条
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x18FFFFFF))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("未结零花钱", color = Color(0xFFC5C3E6), fontSize = 12.sp)
                            Text("¥ $unsettledYuan", color = PhoneColors.Gold, fontSize = 15.sp, fontWeight = FontWeight.Black)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("待兑现", color = Color(0xFFC5C3E6), fontSize = 12.sp)
                            Text("${pending.size} 项", color = Color(0xFFFF8AA0), fontSize = 15.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }
        }

        // 2. 发放抽奖次数卡片（宽敞不折行 + 柔和表扬语）
        item {
            ModernCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("发放抽奖机会", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = PhoneColors.Ink)
                    Text(
                        text = "清零",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PhoneColors.InkSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showClearConfirm = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Spacer(Modifier.height(14.dp))

                // 三枚横向宽敞大按钮（绝不折行）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GrantActionButton(
                        label = "+1 次",
                        sub = "小表扬",
                        gradient = listOf(Color(0xFFFF6B8B), PhoneColors.Coral),
                        onClick = { controller.grantChances(1, praiseNote) },
                        modifier = Modifier.weight(1f),
                    )
                    GrantActionButton(
                        label = "+2 次",
                        sub = "表现棒",
                        gradient = listOf(Color(0xFF4740A6), PhoneColors.Indigo),
                        onClick = { controller.grantChances(2, praiseNote) },
                        modifier = Modifier.weight(1f),
                    )
                    GrantActionButton(
                        label = "+3 次",
                        sub = "大奖励",
                        gradient = listOf(Color(0xFFF5A623), Color(0xFFE07C10)),
                        onClick = { controller.grantChances(3, praiseNote) },
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(16.dp))

                // 轻盈无框表扬语输入
                Text("附带电视表扬语", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = PhoneColors.InkSecondary)
                Spacer(Modifier.height(8.dp))
                ModernTextField(
                    value = praiseNote,
                    onValueChange = { praiseNote = it.take(24) },
                    placeholder = "输入表扬语，发次数时会在电视弹出",
                )

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presets.forEach { tag ->
                        val active = praiseNote == tag
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) PhoneColors.CoralSoft else PhoneColors.FieldBg)
                                .border(
                                    width = 1.dp,
                                    color = if (active) Color(0x66FF4D6D) else Color.Transparent,
                                    shape = RoundedCornerShape(999.dp),
                                )
                                .clickable { praiseNote = tag }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = tag,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) PhoneColors.Coral else PhoneColors.InkSecondary,
                            )
                        }
                    }
                }
            }
        }

        // 3. 待兑现速览
        item {
            ModernCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("待兑现奖励", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = PhoneColors.Ink)
                    if (pending.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("${pending.size} 项", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Coral)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(PhoneColors.FieldBg)
                                    .clickable { showRecordsCleanup = true }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text("一键清理", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.InkSecondary)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                if (pending.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(PhoneColors.FieldBg)
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(PhoneColors.MintSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("🎉", fontSize = 20.sp)
                        }
                        Column {
                            Text("全部兑现完成啦", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Ink)
                            Text("孩子在电视抽中奖品后会立刻出现在这里", fontSize = 12.sp, color = PhoneColors.InkSecondary)
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        pending.take(4).forEach { rec ->
                            RewardRowItem(
                                icon = rec.icon,
                                name = rec.prizeName,
                                createdAt = rec.createdAt,
                                redeemedAt = rec.redeemedAt,
                                onRedeem = { confirmingRedeem = rec },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(22.dp),
            title = { Text("清空剩余抽奖机会？", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "会把孩子当前剩余的抽奖次数清为 0（若开启了无限次模式也会一并关闭），操作会同步到客厅电视。",
                    fontSize = 13.sp,
                    color = PhoneColors.InkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    controller.clearChances()
                }) { Text("确认清零", fontWeight = FontWeight.Bold, color = PhoneColors.Coral) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            },
        )
    }

    if (showRecordsCleanup) {
        RecordsCleanupDialog(
            pendingCount = pending.size,
            totalCount = state.winRecords.size,
            onRedeemAll = {
                showRecordsCleanup = false
                controller.redeemAllPending()
            },
            onDeletePending = {
                showRecordsCleanup = false
                controller.deleteAllPendingRecords()
            },
            onClearAll = {
                showRecordsCleanup = false
                controller.clearAllWinRecords()
            },
            onDismiss = { showRecordsCleanup = false },
        )
    }

    confirmingRedeem?.let { target ->
        RedeemConfirmDialog(
            record = target,
            onConfirm = {
                confirmingRedeem = null
                controller.redeem(target.id)
            },
            onDismiss = { confirmingRedeem = null },
        )
    }
}

@Composable
private fun GrantActionButton(
    label: String,
    sub: String,
    gradient: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .height(68.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(gradient))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black, maxLines = 1)
        Text(sub, color = Color(0xE6FFFFFF), fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

// ── Tab 2：兑现账本 ──────────────────────────────────────────────────────────
@Composable
private fun LedgerTab(controller: PhoneController) {
    val records = controller.raffleState.winRecords
    var filter by remember { mutableIntStateOf(0) }
    val shown = when (filter) {
        0 -> records.filter { !it.isRedeemed }
        1 -> records.filter { it.isRedeemed }
        else -> records
    }
    val unsettledCents = RaffleEngine.unsettledMoneyCents(records)
    val unsettled = formatYuan(unsettledCents)
    val total = formatYuan(RaffleEngine.totalMoneyCents(records))
    val pendingCount = records.count { !it.isRedeemed }
    var showSettleConfirm by remember { mutableStateOf(false) }
    var showCleanupDialog by remember { mutableStateOf(false) }
    var confirmingRedeem by remember { mutableStateOf<WinRecord?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(12.dp, RoundedCornerShape(24.dp), ambientColor = Color(0x331B1D48), spotColor = Color(0x4D1B1D48))
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(PhoneColors.HeroStart, PhoneColors.HeroEnd)))
                    .padding(20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("未结零花钱", color = Color(0xFFD6D5F2), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "¥ $unsettled",
                            color = PhoneColors.Gold,
                            fontSize = 38.sp,
                            fontWeight = FontWeight.Black,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                        Spacer(Modifier.height(2.dp))
                        Text("历史累计已中 ¥ $total", color = Color(0xFFB7B5D9), fontSize = 12.sp)
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(PhoneColors.Gold)
                            .clickable {
                                if (unsettledCents > 0) showSettleConfirm = true
                                else controller.settleAllMoney()
                            }
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        Text("现金结账", color = Color(0xFF2B1800), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }

        // 现代分段控制器
        item {
            ModernSegmentedControl(
                items = listOf(
                    "待兑现 ($pendingCount)",
                    "已兑现 (${records.count { it.isRedeemed }})",
                    "全部 (${records.size})",
                ),
                selectedIndex = filter,
                onSelect = { filter = it },
            )
        }

        if (records.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (pendingCount > 0) "共 $pendingCount 项待兑现" else "全部奖励已兑现",
                        fontSize = 12.sp,
                        color = PhoneColors.InkSecondary,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White)
                            .border(1.dp, PhoneColors.CardBorder, RoundedCornerShape(999.dp))
                            .clickable { showCleanupDialog = true }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text("批量清理", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Coral)
                    }
                }
            }
        }

        if (shown.isEmpty()) {
            item {
                ModernCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("🎁", fontSize = 36.sp)
                        Text("暂时没有这类记录", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Ink)
                        Text("在电视上转出奖励后会实时同步到这里", fontSize = 12.sp, color = PhoneColors.InkSecondary)
                    }
                }
            }
        } else {
            items(shown, key = { it.id }) { rec ->
                ModernCard(padding = 14.dp) {
                    RewardRowItem(
                        icon = rec.icon,
                        name = rec.prizeName,
                        createdAt = rec.createdAt,
                        redeemedAt = rec.redeemedAt,
                        onRedeem = { confirmingRedeem = rec },
                    )
                }
            }
        }
    }

    if (showSettleConfirm) {
        AlertDialog(
            onDismissRequest = { showSettleConfirm = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(22.dp),
            title = { Text("确认零花钱结账？", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "将未结零花钱 ¥ $unsettled 全部标记为已结账并同步到电视，建议在把现金交给孩子后再确认。",
                    fontSize = 13.sp,
                    color = PhoneColors.InkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSettleConfirm = false
                    controller.settleAllMoney()
                }) { Text("确认已结账", fontWeight = FontWeight.Bold, color = PhoneColors.Coral) }
            },
            dismissButton = {
                TextButton(onClick = { showSettleConfirm = false }) { Text("取消") }
            },
        )
    }

    if (showCleanupDialog) {
        RecordsCleanupDialog(
            pendingCount = pendingCount,
            totalCount = records.size,
            onRedeemAll = {
                showCleanupDialog = false
                controller.redeemAllPending()
            },
            onDeletePending = {
                showCleanupDialog = false
                controller.deleteAllPendingRecords()
            },
            onClearAll = {
                showCleanupDialog = false
                controller.clearAllWinRecords()
            },
            onDismiss = { showCleanupDialog = false },
        )
    }

    confirmingRedeem?.let { target ->
        RedeemConfirmDialog(
            record = target,
            onConfirm = {
                confirmingRedeem = null
                controller.redeem(target.id)
            },
            onDismiss = { confirmingRedeem = null },
        )
    }
}

@Composable
private fun RedeemConfirmDialog(
    record: WinRecord,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        shape = RoundedCornerShape(22.dp),
        title = { Text("确认兑现这项奖励？", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(PhoneColors.FieldBg)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(record.icon, fontSize = 24.sp)
                    Column {
                        Text(record.prizeName, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = PhoneColors.Ink)
                        Text("中奖时间：${formatDateTime(record.createdAt)}", fontSize = 12.sp, color = PhoneColors.InkSecondary)
                    }
                }
                Text("确认后将记录当前核销时间，并同步到客厅电视。", fontSize = 12.sp, color = PhoneColors.InkSecondary)
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("确认已兑现", fontWeight = FontWeight.Bold, color = PhoneColors.Coral)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun RecordsCleanupDialog(
    pendingCount: Int,
    totalCount: Int,
    onRedeemAll: () -> Unit,
    onDeletePending: () -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        shape = RoundedCornerShape(22.dp),
        title = { Text("批量清理中奖记录", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (pendingCount > 0) {
                    CleanupOptionCard(
                        title = "全部标为已兑现（$pendingCount 项）",
                        desc = "清掉待兑现提醒与未结零花钱，保留历史记录",
                        accent = PhoneColors.Mint,
                        bg = PhoneColors.MintSoft,
                        onClick = onRedeemAll,
                    )
                    CleanupOptionCard(
                        title = "删除全部待兑现（$pendingCount 项）",
                        desc = "直接删掉未兑现的测试数据，保留已兑现记录，同步不复活",
                        accent = PhoneColors.Indigo,
                        bg = PhoneColors.IndigoSoft,
                        onClick = onDeletePending,
                    )
                }
                if (totalCount > 0) {
                    CleanupOptionCard(
                        title = "清空全部中奖记录（$totalCount 条）",
                        desc = "彻底重置整个奖品账本与零花钱记录，同步到电视和云端不复活",
                        accent = PhoneColors.Coral,
                        bg = PhoneColors.CoralSoft,
                        onClick = onClearAll,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun CleanupOptionCard(
    title: String,
    desc: String,
    accent: Color,
    bg: Color,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = accent)
        Text(desc, fontSize = 12.sp, color = PhoneColors.InkSecondary)
    }
}

@Composable
private fun RewardRowItem(
    icon: String,
    name: String,
    createdAt: Long,
    redeemedAt: Long?,
    onRedeem: () -> Unit,
) {
    val redeemed = redeemedAt != null
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (redeemed) PhoneColors.MintSoft else PhoneColors.GoldSoft),
                contentAlignment = Alignment.Center,
            ) {
                Text(icon, fontSize = 22.sp)
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("中奖 ${formatDateTime(createdAt)}", fontSize = 11.5.sp, color = PhoneColors.InkSecondary, maxLines = 1)
                if (redeemedAt != null) {
                    Text("核销 ${formatDateTime(redeemedAt)}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = PhoneColors.Mint, maxLines = 1)
                }
            }
        }

        Spacer(Modifier.width(8.dp))

        if (redeemed) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(PhoneColors.MintSoft)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = PhoneColors.Mint, modifier = Modifier.size(14.dp))
                Text("已兑现", color = PhoneColors.Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(PhoneColors.CoralSoft)
                    .clickable(onClick = onRedeem)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text("兑现", color = PhoneColors.Coral, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

// ── Tab 3：转盘设置（二级分段：奖品概率 / 规则与云同步） ──────────────────────
@Composable
private fun SettingsTab(controller: PhoneController) {
    val cfg = controller.raffleState.config
    val active = RaffleEngine.activePrizes(cfg)
    var subTab by remember { mutableIntStateOf(0) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var editingPrize by remember { mutableStateOf<PrizeItem?>(null) }
    var showLibrarySheet by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showResetPrizesConfirm by remember { mutableStateOf(false) }

    val webDav = controller.webDavAccount
    var davUrl by remember(webDav) { mutableStateOf(webDav.url) }
    var davUser by remember(webDav) { mutableStateOf(webDav.username) }
    var davPass by remember(webDav) { mutableStateOf(webDav.password) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ModernSegmentedControl(
                items = listOf("奖品与概率 (${cfg.prizes.count { it.enabled }}格)", "规则与云同步"),
                selectedIndex = subTab,
                onSelect = { subTab = it },
            )
        }

        if (subTab == 0) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("点任意奖品展开调权重或改名", fontSize = 12.sp, color = PhoneColors.InkSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(PhoneColors.FieldBg)
                                .clickable { showResetPrizesConfirm = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text("恢复默认", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.InkSecondary)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(PhoneColors.IndigoSoft)
                                .clickable { showLibrarySheet = true }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text("+ 备选奖品库", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Indigo)
                        }
                    }
                }
            }

            item {
                ModernCard(padding = 6.dp) {
                    cfg.prizes.forEachIndexed { idx, prize ->
                        val isExpanded = expandedId == prize.id
                        var sliderWeight by remember(prize.id, prize.weight) { mutableFloatStateOf(prize.weight.toFloat()) }
                        val previewPrize = prize.copy(weight = sliderWeight.toInt().coerceAtLeast(1))
                        val previewActive = active.map { if (it.id == prize.id) previewPrize else it }
                        val pct = RaffleEngine.probabilityPercent(previewPrize, previewActive, cfg.equalProbability)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { expandedId = if (isExpanded) null else prize.id }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(if (prize.tier.isRare) PhoneColors.GoldSoft else PhoneColors.FieldBg),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(prize.icon, fontSize = 19.sp)
                                    }
                                    Column {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = prize.name,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (prize.enabled) PhoneColors.Ink else PhoneColors.InkFaint,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (prize.tier.isRare) {
                                                val tag = when (prize.tier) {
                                                    PrizeTier.SUPER -> "超奖"
                                                    PrizeTier.JACKPOT -> "特奖"
                                                    else -> "大奖"
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(PhoneColors.GoldSoft)
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                ) {
                                                    Text(tag, fontSize = 10.sp, fontWeight = FontWeight.Black, color = PhoneColors.GoldDeep)
                                                }
                                            }
                                        }
                                        // 细概率占比条
                                        Spacer(Modifier.height(4.dp))
                                        Box(
                                            modifier = Modifier
                                                .width(120.dp)
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(PhoneColors.FieldBg),
                                        ) {
                                            val fill = (pct / 30.0).toFloat().coerceIn(0.03f, 1f)
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth(if (prize.enabled) fill else 0f)
                                                    .height(4.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(if (prize.tier.isRare) PhoneColors.Gold else PhoneColors.Coral),
                                            )
                                        }
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = String.format(Locale.US, "%.1f%%", pct),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Black,
                                        color = if (prize.enabled) PhoneColors.Coral else PhoneColors.InkFaint,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = PhoneColors.InkFaint,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = isExpanded,
                                enter = expandVertically(),
                                exit = shrinkVertically(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(PhoneColors.FieldBg)
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("千分制权重：${sliderWeight.toInt()}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.InkSecondary)
                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(Color.White)
                                                    .clickable { editingPrize = prize }
                                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Icon(Icons.Rounded.Edit, contentDescription = null, tint = PhoneColors.Indigo, modifier = Modifier.size(13.dp))
                                                Text("改名", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Indigo)
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(if (prize.enabled) PhoneColors.MintSoft else Color.White)
                                                    .clickable { controller.togglePrizeEnabled(prize.id) }
                                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                            ) {
                                                Text(
                                                    text = if (prize.enabled) "已启用" else "已隐藏",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (prize.enabled) PhoneColors.Mint else PhoneColors.InkSecondary,
                                                )
                                            }
                                        }
                                    }

                                    SleekWeightSlider(
                                        value = sliderWeight,
                                        onValueChange = { sliderWeight = it },
                                        onValueChangeFinished = { controller.updatePrizeWeight(prize.id, sliderWeight.toInt()) },
                                    )
                                }
                            }
                        }

                        if (idx < cfg.prizes.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                thickness = 0.6.dp,
                                color = PhoneColors.Divider,
                            )
                        }
                    }
                }
            }
        } else {
            // 规则与同步子页
            item {
                ModernCard {
                    Text("电视玩法与家长锁", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = PhoneColors.Ink)
                    Spacer(Modifier.height(12.dp))

                    SettingRowSwitch("完全均等概率", "关闭时按奖项大小阶梯控概率", cfg.equalProbability) { controller.toggleEqualProbability() }
                    HorizontalDivider(color = PhoneColors.Divider, thickness = 0.6.dp)
                    SettingRowSwitch("长按 OK 蓄力抽奖", "按住越久转盘初速度越快", cfg.chargeSpinEnabled) { controller.toggleChargeSpin() }
                    HorizontalDivider(color = PhoneColors.Divider, thickness = 0.6.dp)
                    SettingRowSwitch("电视音效", "拨片声与中奖音乐", cfg.soundEnabled) { controller.toggleSound() }
                    HorizontalDivider(color = PhoneColors.Divider, thickness = 0.6.dp)

                    Spacer(Modifier.height(12.dp))
                    Text("每日自动发放次数", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Ink)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 1, 2, 3, 5).forEach { n ->
                            val activeChoice = cfg.dailyAutoChances == n
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(if (activeChoice) PhoneColors.Indigo else PhoneColors.FieldBg)
                                    .clickable { controller.setDailyAutoChances(n) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (n == 0) "不自动" else "${n}次",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (activeChoice) Color.White else PhoneColors.InkSecondary,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = PhoneColors.Divider, thickness = 0.6.dp)
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("家长管理密码（4位）", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Ink)
                            Text(
                                text = if (cfg.parentPin == RaffleConfig.DEFAULT_PARENT_PIN) "当前为初始密码 1234，建议修改" else "已设置自定义 4 位密码（双端通用）",
                                fontSize = 12.sp,
                                color = PhoneColors.InkSecondary,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PhoneColors.IndigoSoft)
                                    .clickable { showPinDialog = true }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Text("改密码", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Indigo)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PhoneColors.FieldBg)
                                    .clickable { controller.lockNow() }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                Text("锁定", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.InkSecondary)
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text("手机端自动锁定", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Ink)
                    Text("电视端始终需要 4 位密码；手机端默认离开 30 分钟后再锁", fontSize = 12.sp, color = PhoneColors.InkSecondary)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            0 to "不锁定",
                            5 to "5分钟",
                            30 to "30分钟",
                            -1 to "每次离开",
                        ).forEach { (minutes, label) ->
                            val selectedPolicy = controller.phoneLockPolicyMinutes == minutes
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(if (selectedPolicy) PhoneColors.Indigo else PhoneColors.FieldBg)
                                    .clickable { controller.setPhoneLockPolicy(minutes) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selectedPolicy) Color.White else PhoneColors.InkSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            item {
                ModernCard {
                    val rel = controller.availableRelease
                    val stage = controller.updateStage
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = PhoneColors.Coral, modifier = Modifier.size(20.dp))
                            Text("应用更新", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = PhoneColors.Ink)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (rel != null) PhoneColors.CoralSoft else PhoneColors.FieldBg)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = if (rel != null) "新版 v${rel.versionName}" else "v${controller.updater.installedVersionName}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (rel != null) PhoneColors.Coral else PhoneColors.InkSecondary,
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    SettingRowSwitch(
                        title = "每日自动检查更新",
                        subtitle = "来自 GitHub Releases，安装前自动校验 SHA-256",
                        checked = controller.autoCheckUpdate,
                    ) { controller.toggleAutoCheckUpdate() }

                    if (controller.updateStatusText.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = controller.updateStatusText,
                            fontSize = 12.sp,
                            color = if (stage == PhoneUpdateStage.ERROR) PhoneColors.Coral else PhoneColors.InkSecondary,
                        )
                    }

                    if (stage == PhoneUpdateStage.DOWNLOADING) {
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(PhoneColors.FieldBg),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth((controller.updateProgress / 100f).coerceIn(0f, 1f))
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(PhoneColors.Coral),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("已下载 ${controller.updateProgress}%", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Coral)
                    }

                    Spacer(Modifier.height(12.dp))
                    val btnLabel = when (stage) {
                        PhoneUpdateStage.CHECKING -> "正在检查…"
                        PhoneUpdateStage.DOWNLOADING -> "暂停下载（${controller.updateProgress}% · 保留断点）"
                        PhoneUpdateStage.AVAILABLE -> "立即下载 v${rel?.versionName.orEmpty()} ${formatFileSize(rel?.size ?: 0L)}"
                        PhoneUpdateStage.READY -> "立即安装 v${rel?.versionName.orEmpty()}"
                        PhoneUpdateStage.NEED_PERMISSION -> "授权后继续安装"
                        PhoneUpdateStage.ERROR -> "重试检查 / 下载"
                        else -> "检查更新"
                    }
                    val enabled = stage != PhoneUpdateStage.CHECKING
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                when {
                                    stage == PhoneUpdateStage.DOWNLOADING -> Brush.linearGradient(listOf(Color(0xFF6B7280), Color(0xFF4B5563)))
                                    rel != null -> Brush.linearGradient(listOf(Color(0xFFFF6B8B), PhoneColors.Coral))
                                    else -> Brush.linearGradient(listOf(PhoneColors.HeroStart, PhoneColors.HeroEnd))
                                },
                            )
                            .clickable(enabled = enabled) {
                                when (stage) {
                                    PhoneUpdateStage.DOWNLOADING -> controller.cancelUpdateDownload()
                                    PhoneUpdateStage.AVAILABLE -> controller.downloadAndInstallUpdate()
                                    PhoneUpdateStage.READY, PhoneUpdateStage.NEED_PERMISSION -> controller.installReadyUpdate()
                                    PhoneUpdateStage.ERROR -> if (rel != null) controller.downloadAndInstallUpdate() else controller.checkUpdate(true)
                                    else -> controller.checkUpdate(true)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(btnLabel.trim(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }

            item {
                ModernCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = PhoneColors.Indigo, modifier = Modifier.size(20.dp))
                        Text("WebDAV 外网云同步（可选）", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = PhoneColors.Ink)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("家里同一 Wi-Fi 默认已自动同步；如需出门在外同步或云备份，可填坚果云账号。", fontSize = 12.sp, color = PhoneColors.InkSecondary)
                    Spacer(Modifier.height(12.dp))
                    ModernTextField(value = davUrl, onValueChange = { davUrl = it }, placeholder = "WebDAV 地址（默认坚果云）", keyboardType = KeyboardType.Uri)
                    Spacer(Modifier.height(8.dp))
                    ModernTextField(value = davUser, onValueChange = { davUser = it }, placeholder = "账号（注册邮箱）", keyboardType = KeyboardType.Email)
                    Spacer(Modifier.height(8.dp))
                    ModernTextField(value = davPass, onValueChange = { davPass = it }, placeholder = "应用密码", password = true, keyboardType = KeyboardType.Password)
                    Spacer(Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(listOf(PhoneColors.HeroStart, PhoneColors.HeroEnd)))
                            .clickable {
                                controller.saveAndTestWebDav(
                                    WebDavAccount(davUrl.trim(), davUser.trim(), davPass, enabled = true),
                                    sendToTv = true,
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("验证保存并发送到电视", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }

    editingPrize?.let { item ->
        var name by remember(item) { mutableStateOf(item.name) }
        var shortName by remember(item) { mutableStateOf(item.shortName) }
        var icon by remember(item) { mutableStateOf(item.icon) }
        AlertDialog(
            onDismissRequest = { editingPrize = null },
            containerColor = Color.White,
            shape = RoundedCornerShape(22.dp),
            title = { Text("编辑奖品", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ModernTextField(value = icon, onValueChange = { icon = it.take(4) }, placeholder = "图标（Emoji）")
                    ModernTextField(value = name, onValueChange = { name = it.take(16) }, placeholder = "完整名称")
                    ModernTextField(value = shortName, onValueChange = { shortName = it.take(6) }, placeholder = "转盘短名（4字内最清晰）")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    controller.updatePrizeMeta(item.id, name, shortName, icon)
                    editingPrize = null
                }) { Text("保存", fontWeight = FontWeight.Bold, color = PhoneColors.Coral) }
            },
            dismissButton = { TextButton(onClick = { editingPrize = null }) { Text("取消") } },
        )
    }

    if (showPinDialog) {
        var newPin by remember { mutableStateOf("") }
        var confirmPin by remember { mutableStateOf("") }
        var pinErr by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(22.dp),
            title = { Text("修改 4 位家长密码", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("修改后手机端与电视端会同步使用新密码", fontSize = 12.sp, color = PhoneColors.InkSecondary)
                    ModernTextField(
                        value = newPin,
                        onValueChange = { newPin = it.filter(Char::isDigit).take(4); pinErr = "" },
                        placeholder = "输入新的 4 位数字密码",
                        password = true,
                        keyboardType = KeyboardType.NumberPassword,
                    )
                    ModernTextField(
                        value = confirmPin,
                        onValueChange = { confirmPin = it.filter(Char::isDigit).take(4); pinErr = "" },
                        placeholder = "再次确认 4 位数字密码",
                        password = true,
                        keyboardType = KeyboardType.NumberPassword,
                    )
                    if (pinErr.isNotEmpty()) {
                        Text(pinErr, fontSize = 12.sp, color = PhoneColors.Coral, fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        newPin.length != 4 -> pinErr = "请输入 4 位纯数字"
                        newPin != confirmPin -> pinErr = "两次输入的密码不一致"
                        controller.updateParentPin(newPin) -> showPinDialog = false
                    }
                }) { Text("保存", fontWeight = FontWeight.Bold, color = PhoneColors.Coral) }
            },
            dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text("取消") } },
        )
    }

    if (showLibrarySheet) {
        AlertDialog(
            onDismissRequest = { showLibrarySheet = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(22.dp),
            title = { Text("备选奖品库", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DefaultPrizes.extraLibrary.forEach { lib ->
                        val added = cfg.prizes.any { it.id == lib.id }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { controller.toggleExtraLibraryPrize(lib) }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${lib.icon} ${lib.name}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = if (added) "已加入" else "+ 添加",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (added) PhoneColors.Mint else PhoneColors.Coral,
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLibrarySheet = false }) { Text("完成") } },
        )
    }

    if (showResetPrizesConfirm) {
        AlertDialog(
            onDismissRequest = { showResetPrizesConfirm = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(22.dp),
            title = { Text("恢复默认奖品与概率？", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "转盘将恢复为初始 12 格奖品和阶梯概率，已中奖的历史记录和零花钱余额不会被清除。",
                    fontSize = 13.sp,
                    color = PhoneColors.InkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showResetPrizesConfirm = false
                    controller.resetDefaultPrizes()
                }) { Text("确认恢复", fontWeight = FontWeight.Bold, color = PhoneColors.Coral) }
            },
            dismissButton = {
                TextButton(onClick = { showResetPrizesConfirm = false }) { Text("取消") }
            },
        )
    }
}

// ── 电视连接底部面板 ──────────────────────────────────────────────────────────
@Composable
private fun TvConnectionSheetContent(
    controller: PhoneController,
    onOpenScanner: () -> Unit,
    onDismiss: () -> Unit,
) {
    var qrInput by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(PhoneColors.IndigoSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Tv, contentDescription = null, tint = PhoneColors.Indigo)
            }
            Column {
                Text("连接客厅电视", fontSize = 18.sp, fontWeight = FontWeight.Black, color = PhoneColors.Ink)
                val sub = if (controller.pairedTv != null && controller.tvOnline) {
                    "已连接 ${controller.pairedTv!!.name}"
                } else {
                    "同一 Wi-Fi 下自动发现，或直接扫码配对"
                }
                Text(sub, fontSize = 12.sp, color = PhoneColors.InkSecondary)
            }
        }

        // 一键摄像头扫码主按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(Brush.linearGradient(listOf(Color(0xFFFF6B8B), PhoneColors.Coral)))
                .clickable(onClick = onOpenScanner),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("扫电视二维码连接", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
        }

        if (controller.discoveredTvs.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                controller.discoveredTvs.forEach { tv ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(PhoneColors.FieldBg)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(tv.serviceName, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Ink)
                            Text("${tv.host}:${tv.port}", fontSize = 12.sp, color = PhoneColors.InkSecondary)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(PhoneColors.Coral)
                                .clickable(enabled = !controller.pairingBusy) {
                                    controller.connectToDiscoveredTv(tv)
                                    onDismiss()
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(if (controller.pairingBusy) "连接中…" else "一键配对", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(PhoneColors.FieldBg)
                    .padding(14.dp),
            ) {
                Text("暂未发现客厅电视，请确认电视已打开「星星大转盘」且与手机在同一 Wi-Fi。", fontSize = 13.sp, color = PhoneColors.InkSecondary)
            }
        }

        Text("或粘贴电视二维码链接", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.InkSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) {
                ModernTextField(value = qrInput, onValueChange = { qrInput = it }, placeholder = "http://192.168.x.x:8792/?t=...")
            }
            Box(
                modifier = Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(PhoneColors.Indigo)
                    .clickable {
                        if (qrInput.isNotBlank()) {
                            controller.connectByQrUrl(qrInput)
                            onDismiss()
                        }
                    }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("连接", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (controller.pairedTv != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "当前已配对：${controller.pairedTv!!.name} (${controller.pairedTv!!.host})",
                    fontSize = 12.sp,
                    color = PhoneColors.InkSecondary,
                )
                Text(
                    text = "解除配对",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = PhoneColors.Coral,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            controller.unpairTv()
                            onDismiss()
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        Spacer(Modifier.height(10.dp))
    }
}

// ── 通用精致基础组件 ──────────────────────────────────────────────────────────
@Composable
private fun ModernCard(
    padding: androidx.compose.ui.unit.Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Color.White)
            .border(0.8.dp, PhoneColors.CardBorder, RoundedCornerShape(22.dp))
            .padding(padding),
        content = content,
    )
}

@Composable
private fun ModernSegmentedControl(items: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFEAEDF5))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .then(if (selected) Modifier.shadow(2.dp, RoundedCornerShape(10.dp), ambientColor = Color(0x1A000000)) else Modifier)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) Color.White else Color.Transparent)
                    .clickable { onSelect(idx) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = if (selected) PhoneColors.Ink else PhoneColors.InkSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ModernTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(PhoneColors.FieldBg)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(placeholder, fontSize = 13.sp, color = PhoneColors.InkFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = PhoneColors.Ink),
            cursorBrush = SolidColor(PhoneColors.Coral),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SettingRowSwitch(title: String, subtitle: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PhoneColors.Ink)
            Text(subtitle, fontSize = 12.sp, color = PhoneColors.InkSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = { onToggle() },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = PhoneColors.Coral,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFFD6DAE6),
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

/** 精致细圆滑块（替代厚重默认 Material3 竖条滑块） */
@Composable
private fun SleekWeightSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    val min = 1f
    val max = 300f
    var widthPx by remember { mutableFloatStateOf(1f) }
    val fraction = ((value - min) / (max - min)).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val f = (offset.x / widthPx).coerceIn(0f, 1f)
                    onValueChange(min + f * (max - min))
                    onValueChangeFinished()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = onValueChangeFinished,
                    onDragCancel = onValueChangeFinished,
                ) { change, _ ->
                    change.consume()
                    val f = (change.position.x / widthPx).coerceIn(0f, 1f)
                    onValueChange(min + f * (max - min))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val trackH = 6.dp.toPx()
            val thumbR = 10.dp.toPx()
            val usableW = (size.width - thumbR * 2f).coerceAtLeast(1f)
            val thumbX = thumbR + fraction * usableW

            drawRoundRect(
                color = Color(0xFFDFE3F0),
                topLeft = Offset(thumbR, cy - trackH / 2f),
                size = Size(usableW, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
            )
            drawRoundRect(
                color = PhoneColors.Coral,
                topLeft = Offset(thumbR, cy - trackH / 2f),
                size = Size((thumbX - thumbR).coerceAtLeast(0f), trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
            )
            drawCircle(color = Color(0x28FF4D6D), radius = thumbR + 4.dp.toPx(), center = Offset(thumbX, cy))
            drawCircle(color = Color.White, radius = thumbR, center = Offset(thumbX, cy))
            drawCircle(color = PhoneColors.Coral, radius = thumbR - 3.dp.toPx(), center = Offset(thumbX, cy))
        }
    }
}

private fun formatDateTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))

/**
 * 手机家长端 4 位密码解锁页（主流现代全屏数字密码键盘，防孩子误拿手机乱发次数或改概率）。
 */
@Composable
private fun PhonePinLockScreen(
    isDefaultPin: Boolean,
    onVerify: (String) -> Boolean,
) {
    var input by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }
    var errorNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(errorNonce) {
        if (errorNonce > 0) {
            kotlinx.coroutines.delay(320)
            if (errorMsg.isNotEmpty()) input = ""
        }
    }

    fun pushDigit(d: String) {
        if (input.length >= 4) return
        errorMsg = ""
        val next = input + d
        input = next
        if (next.length == 4) {
            if (!onVerify(next)) {
                errorMsg = "密码不对，请重试"
                errorNonce++
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PhoneColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Spacer(Modifier.height(12.dp))

        // 顶部锁徽章 + 标题 + 4 位圆点
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .shadow(10.dp, RoundedCornerShape(20.dp), ambientColor = Color(0x331B1D48))
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(listOf(PhoneColors.HeroStart, PhoneColors.HeroEnd))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = PhoneColors.Gold, modifier = Modifier.size(30.dp))
            }

            Spacer(Modifier.height(18.dp))
            Text("家长验证", fontSize = 24.sp, fontWeight = FontWeight.Black, color = PhoneColors.Ink)
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (errorMsg.isNotEmpty()) errorMsg else "请输入 4 位家长管理密码",
                fontSize = 14.sp,
                fontWeight = if (errorMsg.isNotEmpty()) FontWeight.Bold else FontWeight.Medium,
                color = if (errorMsg.isNotEmpty()) PhoneColors.Coral else PhoneColors.InkSecondary,
            )

            Spacer(Modifier.height(26.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                for (i in 0 until 4) {
                    val filled = i < input.length
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    errorMsg.isNotEmpty() -> PhoneColors.Coral
                                    filled -> PhoneColors.HeroStart
                                    else -> Color(0xFFD9DDEA)
                                },
                            ),
                    )
                }
            }

            if (isDefaultPin) {
                Spacer(Modifier.height(18.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(PhoneColors.GoldSoft)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text("初始密码 1234 · 解锁后可在设置中修改", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PhoneColors.GoldDeep)
                }
            }
        }

        // 现代圆形 3×4 触感数字键盘
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("C", "0", "DEL"),
            )
            rows.forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    row.forEach { key ->
                        when (key) {
                            "C" -> {
                                Box(
                                    modifier = Modifier
                                        .size(74.dp)
                                        .clip(CircleShape)
                                        .clickable { input = ""; errorMsg = "" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("清空", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PhoneColors.InkSecondary)
                                }
                            }
                            "DEL" -> {
                                Box(
                                    modifier = Modifier
                                        .size(74.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            if (input.isNotEmpty()) input = input.dropLast(1)
                                            errorMsg = ""
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = "退格", tint = PhoneColors.Ink, modifier = Modifier.size(24.dp))
                                }
                            }
                            else -> {
                                Box(
                                    modifier = Modifier
                                        .size(74.dp)
                                        .shadow(2.dp, CircleShape, ambientColor = Color(0x14000000))
                                        .clip(CircleShape)
                                        .background(Color.White)
                                        .border(0.8.dp, PhoneColors.CardBorder, CircleShape)
                                        .clickable { pushDigit(key) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = key,
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PhoneColors.Ink,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
