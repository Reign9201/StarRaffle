package com.starraffle.tv.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit

/**
 * 星空游乐园深暖舞台色板（固定 960×540dp 画布使用）：
 * 晚上客厅看电视护眼不刺眼，同时突出糖果色转盘和暖阳金焦点。
 */
object TvPalette {
    val SkyTop = Color(0xFF14193B)
    val SkyMid = Color(0xFF1E1B4B)
    val SkyBottom = Color(0xFF2C1A4D)
    val Panel = Color(0xD2181B3E)
    val PanelSolid = Color(0xFF191D43)
    val PanelSoft = Color(0x16FFFFFF)
    val Border = Color(0x24FFFFFF)

    val Text = Color(0xFFFFF8EB)
    val Muted = Color(0xFFB7B5D4)
    val Faint = Color(0xFF7C7BA3)

    val Gold = Color(0xFFFFC845)
    val GoldOn = Color(0xFF2C1800)
    val GoldGlow = Color(0x4DFFC845)

    val Coral = Color(0xFFFF5C77)
    val CoralDeep = Color(0xFFD8264C)
    val Mint = Color(0xFF34D399)
    val MintText = Color(0xFF7BF1C2)
    val Sky = Color(0xFF38BDF8)

    val SliceColors = listOf(
        Color(0xFFFF4769),
        Color(0xFF38BDF8),
        Color(0xFF34D399),
        Color(0xFFFFB830),
        Color(0xFFA78BFA),
        Color(0xFFFF6B8B),
        Color(0xFFFFB830),
        Color(0xFF60A5FA),
        Color(0xFF2DD4BF),
        Color(0xFFFB923C),
        Color(0xFFF472B6),
        Color(0xFFFACC15),
    )
}

fun tvText(
    size: TextUnit,
    color: Color = TvPalette.Text,
    weight: FontWeight = FontWeight.Bold,
    align: TextAlign = TextAlign.Start,
): TextStyle = TextStyle(
    fontSize = size,
    color = color,
    fontWeight = weight,
    textAlign = align,
    fontFeatureSettings = "tnum",
)
