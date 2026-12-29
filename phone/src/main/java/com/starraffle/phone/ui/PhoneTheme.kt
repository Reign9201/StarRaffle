package com.starraffle.phone.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 现代轻盈家庭风格配色（暖云白底 + 纯白细边卡片 + 星空深靛英雄卡 + 珊瑚红与暖阳金点缀）
 */
object PhoneColors {
    val Bg = Color(0xFFF6F7FB)
    val Card = Color(0xFFFFFFFF)
    val CardBorder = Color(0xFFECEEF6)
    val FieldBg = Color(0xFFF2F4FA)

    val Ink = Color(0xFF171A2F)
    val InkSecondary = Color(0xFF666B85)
    val InkFaint = Color(0xFF9EA3BC)

    val HeroStart = Color(0xFF1B1D48)
    val HeroMid = Color(0xFF2B2466)
    val HeroEnd = Color(0xFF3E287A)

    val Coral = Color(0xFFFF4D6D)
    val CoralSoft = Color(0xFFFFEDF1)
    val Gold = Color(0xFFFFB830)
    val GoldDeep = Color(0xFFD98400)
    val GoldSoft = Color(0xFFFFF6DE)
    val Indigo = Color(0xFF3B358C)
    val IndigoSoft = Color(0xFFEEEFFF)

    val Mint = Color(0xFF12B886)
    val MintSoft = Color(0xFFE6FAF3)
    val Divider = Color(0xFFF0F2F8)
}

private val ModernLightColors = lightColorScheme(
    primary = PhoneColors.Coral,
    onPrimary = Color.White,
    secondary = PhoneColors.Indigo,
    onSecondary = Color.White,
    tertiary = PhoneColors.Gold,
    background = PhoneColors.Bg,
    onBackground = PhoneColors.Ink,
    surface = PhoneColors.Card,
    onSurface = PhoneColors.Ink,
    surfaceVariant = PhoneColors.FieldBg,
    onSurfaceVariant = PhoneColors.InkSecondary,
)

@Composable
fun PhoneTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ModernLightColors, content = content)
}
