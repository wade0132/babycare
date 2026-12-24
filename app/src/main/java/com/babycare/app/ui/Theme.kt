package com.babycare.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.babycare.app.data.RecordType

object AppColors {
    val Background = Color(0xFFFFF9F5)
    val Card = Color(0xFFFFFFFF)
    val CardBorder = Color(0xFFF2E7E1)
    val Rose = Color(0xFFB04A6B)
    val RoseDark = Color(0xFF8E3A57)
    val RoseSoft = Color(0xFFF7E2E8)
    val RoseLight = Color(0xFFFCEFF2)
    val TextPrimary = Color(0xFF2F2724)
    val TextSecondary = Color(0xFF8C807A)
    val TextHint = Color(0xFFB7ABA5)

    val PeachBg = Color(0xFFFBEBD8)
    val PeachText = Color(0xFF7A4B25)
    val PeachAccent = Color(0xFFE39A55)

    val LavenderBg = Color(0xFFE9E2F7)
    val LavenderText = Color(0xFF53407E)
    val LavenderAccent = Color(0xFF8B78C4)

    val MintBg = Color(0xFFE0F0E6)
    val MintText = Color(0xFF2F6348)
    val MintAccent = Color(0xFF6FB58F)

    val BlueBg = Color(0xFFE1EEF9)
    val BlueText = Color(0xFF315B7A)
    val BlueAccent = Color(0xFF6FA8D6)

    val PinkBg = Color(0xFFF9E4E4)
    val PinkText = Color(0xFF7C4B4B)
    val PinkAccent = Color(0xFFD98C8C)

    val OliveBg = Color(0xFFEEF0DC)
    val OliveText = Color(0xFF5E6338)
    val OliveAccent = Color(0xFFA3AA6A)

    val BannerStart = Color(0xFFF9DFE6)
    val BannerEnd = Color(0xFFFDF0EA)
}

data class Tone(val bg: Color, val content: Color, val accent: Color)

fun toneFor(type: RecordType): Tone = when (type) {
    RecordType.BREAST, RecordType.BOTTLE_BREAST, RecordType.FORMULA ->
        Tone(AppColors.PeachBg, AppColors.PeachText, AppColors.PeachAccent)
    RecordType.SOLID ->
        Tone(AppColors.PeachBg, AppColors.PeachText, AppColors.PeachAccent)
    RecordType.SLEEP ->
        Tone(AppColors.LavenderBg, AppColors.LavenderText, AppColors.LavenderAccent)
    RecordType.DIAPER ->
        Tone(AppColors.MintBg, AppColors.MintText, AppColors.MintAccent)
    RecordType.BATH ->
        Tone(AppColors.BlueBg, AppColors.BlueText, AppColors.BlueAccent)
    RecordType.GROWTH ->
        Tone(AppColors.PinkBg, AppColors.PinkText, AppColors.PinkAccent)
    RecordType.NOTE ->
        Tone(AppColors.OliveBg, AppColors.OliveText, AppColors.OliveAccent)
}

private val LightColors = lightColorScheme(
    primary = AppColors.Rose,
    onPrimary = Color.White,
    primaryContainer = AppColors.RoseSoft,
    onPrimaryContainer = AppColors.RoseDark,
    secondary = AppColors.LavenderAccent,
    onSecondary = Color.White,
    secondaryContainer = AppColors.LavenderBg,
    onSecondaryContainer = AppColors.LavenderText,
    tertiary = AppColors.MintAccent,
    onTertiary = Color.White,
    background = AppColors.Background,
    onBackground = AppColors.TextPrimary,
    surface = AppColors.Card,
    onSurface = AppColors.TextPrimary,
    surfaceVariant = Color(0xFFF8F0EB),
    onSurfaceVariant = AppColors.TextSecondary,
    outline = AppColors.CardBorder,
    outlineVariant = AppColors.CardBorder,
    error = Color(0xFFBA1A1A)
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun BabyCareTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
