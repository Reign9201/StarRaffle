package com.starraffle.tv.ui

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.starraffle.shared.model.PrizeItem
import com.starraffle.shared.model.PrizeTier
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 高性能 12 格星空游乐园大转盘：
 * - 奖品扇区、渐变化底、徽章、Emoji 图标、智能双行文字与金属铆钉全部预渲染到一张离屏 Bitmap；
 * - 旋转期间仅通过 GPU `graphicsLayer { rotationZ = ... }` 旋转纹理，主界面零重组、低端电视也可稳跑 60fps。
 */
@Composable
fun RaffleWheelCanvas(
    prizes: List<PrizeItem>,
    rotationProvider: () -> Float,
    bulbPhaseProvider: () -> Int,
    winSliceIndex: Int,
    winFlashOn: Boolean,
    pointerBounceProvider: () -> Float,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val canvasPx = with(density) { minOf(maxWidth, maxHeight).toPx().roundToInt().coerceIn(256, 1280) }
        val discBitmap = remember(prizes, canvasPx) {
            renderWheelDiscBitmap(prizes = prizes, sizePx = canvasPx).asImageBitmap()
        }

        // 1. 静态外框 + 24 颗跑马灯（仅 bulbPhase 变化时轻绘，旋转期间不每帧重绘）
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val outerR = size.minDimension * 0.48f
            val rimW = outerR * 0.072f
            val wheelR = outerR - rimW

            // 柔和外发光
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x36FFC845), Color(0x12FF5C77), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = outerR * 1.14f,
                ),
                radius = outerR * 1.14f,
                center = Offset(cx, cy),
            )

            // 外圈暖金灯框
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFFFE484), Color(0xFFE59B1B), Color(0xFFFFD45E)),
                    start = Offset(cx - outerR, cy - outerR),
                    end = Offset(cx + outerR, cy + outerR),
                ),
                radius = outerR,
                center = Offset(cx, cy),
            )

            // 深紫内槽边
            drawCircle(
                color = Color(0xFF2A184A),
                radius = wheelR + rimW * 0.18f,
                center = Offset(cx, cy),
            )

            val bulbCount = 24
            val bulbOrbit = outerR - rimW * 0.48f
            val phase = bulbPhaseProvider()
            for (i in 0 until bulbCount) {
                val rad = (i * 2.0 * PI / bulbCount).toFloat()
                val bx = cx + cos(rad) * bulbOrbit
                val by = cy + sin(rad) * bulbOrbit
                val lit = if (winSliceIndex >= 0) winFlashOn else ((i + phase) % 2 == 0)
                if (lit) {
                    drawCircle(
                        color = Color(0x66FFE680),
                        radius = rimW * 0.44f,
                        center = Offset(bx, by),
                    )
                }
                drawCircle(
                    color = if (lit) Color(0xFFFFFDF0) else Color(0xFFA96B0E),
                    radius = if (lit) rimW * 0.27f else rimW * 0.21f,
                    center = Offset(bx, by),
                )
            }
        }

        // 2. 预渲染的转盘圆盘：纯 GPU 硬件旋转，零 CPU Emoji 光栅化开销
        Image(
            bitmap = discBitmap,
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = rotationProvider()
                },
        )

        // 2.5 立体玻璃高光与顶部舞台聚光灯（增强盘面材质层次感，静态极低开销）
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val wheelR = size.minDimension * 0.48f * (1f - 0.072f)
            // 左上到右下的柔和镜面光泽
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0x28FFFFFF), Color.Transparent, Color(0x240A0620)),
                    start = Offset(cx - wheelR, cy - wheelR),
                    end = Offset(cx + wheelR, cy + wheelR),
                ),
                radius = wheelR,
                center = Offset(cx, cy),
            )
            // 内槽精致金属高光细环
            drawCircle(
                color = Color(0x55FFF5D6),
                radius = wheelR,
                center = Offset(cx, cy),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }

        // 3. 停稳后中奖扇区高光闪烁层（仅停稳 0.5 秒期间绘制）
        if (winSliceIndex >= 0 && winFlashOn) {
            val count = prizes.size.coerceAtLeast(1)
            val sweep = 360f / count
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationZ = rotationProvider() },
            ) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val wheelR = size.minDimension * 0.48f * (1f - 0.072f)
                val startAngle = -90f - sweep / 2f + winSliceIndex * sweep
                drawArc(
                    color = Color(0x78FFFFFF),
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = true,
                    topLeft = Offset(cx - wheelR, cy - wheelR),
                    size = Size(wheelR * 2f, wheelR * 2f),
                )
            }
        }

        // 4. 顶部立体弹性指针（GPU 硬件旋转）
        Canvas(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-14).dp)
                .size(34.dp, 42.dp)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 0.24f)
                    rotationZ = -pointerBounceProvider()
                },
        ) {
            val w = size.width
            val h = size.height
            val path = Path().apply {
                moveTo(w / 2f, h * 0.94f)
                lineTo(w * 0.16f, h * 0.38f)
                cubicTo(w * 0.10f, h * 0.14f, w * 0.30f, h * 0.06f, w / 2f, h * 0.06f)
                cubicTo(w * 0.70f, h * 0.06f, w * 0.90f, h * 0.14f, w * 0.84f, h * 0.38f)
                close()
            }
            drawPath(
                path = path,
                brush = Brush.verticalGradient(listOf(Color(0xFFFF839B), Color(0xFFFF4769), Color(0xFFC91E43))),
            )
            drawPath(
                path = path,
                color = Color(0xFFFFF5D4),
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
            )
            drawCircle(
                color = Color(0xFFFFD65A),
                radius = w * 0.13f,
                center = Offset(w / 2f, h * 0.30f),
            )
        }
    }
}

/** 离屏一次性绘制完整转盘圆盘（仅在奖品变更或尺寸初始化时执行一次） */
private fun renderWheelDiscBitmap(prizes: List<PrizeItem>, sizePx: Int): Bitmap {
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val cx = sizePx / 2f
    val cy = sizePx / 2f
    val outerR = sizePx * 0.48f
    val rimW = outerR * 0.072f
    val wheelR = outerR - rimW

    val count = prizes.size.coerceAtLeast(1)
    val sweep = 360f / count
    val arcRect = RectF(cx - wheelR, cy - wheelR, cx + wheelR, cy + wheelR)

    val slicePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color(0xCCFFFFFF).toArgb()
        strokeWidth = sizePx * 0.0045f
    }
    val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    prizes.forEachIndexed { i, prize ->
        val startAngle = -90f - sweep / 2f + i * sweep
        val colors = when (prize.tier) {
            PrizeTier.SUPER -> intArrayOf(Color(0xFFFFF5C2).toArgb(), Color(0xFFFF6B4A).toArgb(), Color(0xFFD61F45).toArgb())
            PrizeTier.JACKPOT -> intArrayOf(Color(0xFFFFF6C4).toArgb(), Color(0xFFFFC533).toArgb(), Color(0xFFF27420).toArgb())
            PrizeTier.BIG -> intArrayOf(Color(0xFFFFE4B8).toArgb(), Color(0xFFFF9B42).toArgb(), Color(0xFFFF5C77).toArgb())
            else -> {
                val base = TvPalette.SliceColors[i % TvPalette.SliceColors.size]
                intArrayOf(base.copy(alpha = 0.88f).toArgb(), base.toArgb())
            }
        }
        slicePaint.shader = RadialGradient(cx, cy, wheelR, colors, null, Shader.TileMode.CLAMP)
        canvas.drawArc(arcRect, startAngle, sweep, true, slicePaint)

        val divRad = Math.toRadians(startAngle.toDouble())
        canvas.drawLine(
            cx,
            cy,
            cx + (cos(divRad) * wheelR).toFloat(),
            cy + (sin(divRad) * wheelR).toFloat(),
            linePaint,
        )
    }

    prizes.forEachIndexed { i, prize ->
        val midDeg = i * sweep
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(midDeg)

        val isRare = prize.tier.isRare
        if (isRare) {
            val badgeW = wheelR * 0.23f
            val badgeH = wheelR * 0.082f
            val topY = -wheelR + wheelR * 0.048f
            val rect = RectF(-badgeW / 2f, topY, badgeW / 2f, topY + badgeH)
            badgeBgPaint.color = when (prize.tier) {
                PrizeTier.SUPER -> Color(0xFFFFD65A).toArgb()
                PrizeTier.JACKPOT -> Color(0xFFB81D38).toArgb()
                else -> Color(0xFF7C1D6F).toArgb()
            }
            canvas.drawRoundRect(rect, badgeH / 2f, badgeH / 2f, badgeBgPaint)

            badgeTextPaint.color = if (prize.tier == PrizeTier.SUPER) {
                Color(0xFF4A1000).toArgb()
            } else {
                Color(0xFFFFF9DC).toArgb()
            }
            badgeTextPaint.textSize = wheelR * 0.050f
            val badgeLabel = when (prize.tier) {
                PrizeTier.SUPER -> "👑超奖"
                PrizeTier.JACKPOT -> "★特奖"
                else -> "★大奖"
            }
            canvas.drawText(badgeLabel, 0f, topY + badgeH * 0.72f, badgeTextPaint)
        }

        iconPaint.textSize = wheelR * (if (count <= 10) 0.165f else 0.140f)
        val iconY = -wheelR + wheelR * (if (isRare) 0.305f else 0.255f)
        canvas.drawText(prize.icon, 0f, iconY, iconPaint)

        val lines = splitWheelLabel(prize.shortName)
        labelPaint.textSize = wheelR * (if (lines.size > 1) 0.072f else 0.082f)
        labelPaint.color = if (prize.tier == PrizeTier.SUPER) {
            Color(0xFFFFFDF5).toArgb()
        } else {
            Color(0xFF1E1438).toArgb()
        }
        val baseTextY = -wheelR + wheelR * (if (isRare) 0.445f else 0.415f)
        val lineStep = labelPaint.textSize * 1.18f
        lines.forEachIndexed { lineIdx, lineText ->
            canvas.drawText(lineText, 0f, baseTextY + lineIdx * lineStep, labelPaint)
        }

        canvas.restore()
    }

    // 边缘金属铆钉拨片
    val pegOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color(0xFFC97F10).toArgb() }
    val pegInner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color(0xFFFFF7DB).toArgb() }
    val pegOrbit = wheelR - sizePx * 0.008f
    val pegR = sizePx * 0.011f
    for (i in 0 until count) {
        val pegRad = Math.toRadians((-90f - sweep / 2f + i * sweep).toDouble())
        val px = cx + (cos(pegRad) * pegOrbit).toFloat()
        val py = cy + (sin(pegRad) * pegOrbit).toFloat()
        canvas.drawCircle(px, py, pegR, pegOuter)
        canvas.drawCircle(px, py, pegR * 0.66f, pegInner)
    }

    return bmp
}

/**
 * 12 格转盘扇区文字智能拆行：
 * - 金额类（如 `0.5元`、`10元`）或 3 字以内保持单行；
 * - 中文+数字+单位（如 `电视10分`、`游戏30分`）在数字前断行 → `电视` / `10分`，避免拆断数字；
 * - 其余 4 字及以上对半拆行（如 `1包` / `零食`、`贴纸` / `文具`、`再来` / `一次`）。
 */
private fun splitWheelLabel(raw: String): List<String> {
    val clean = raw.replace(" ", "")
    if (clean.length <= 3 || clean.endsWith("元")) return listOf(clean)
    val digitStart = clean.indexOfFirst { it.isDigit() }
    if (digitStart in 2 until clean.length) {
        return listOf(clean.substring(0, digitStart), clean.substring(digitStart))
    }
    val mid = (clean.length + 1) / 2
    return listOf(clean.substring(0, mid), clean.substring(mid))
}
