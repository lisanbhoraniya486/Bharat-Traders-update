package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.model.AppLanguage

@Immutable
data class BrandPalette(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val ink: Color,
    val muted: Color,
    val subtle: Color,
    val forestHero: Color,
    val forestPrimary: Color,
    val forestSoft: Color,
    val gold: Color,
    val goldText: Color,
    val goldSoft: Color,
    val credit: Color,
    val creditBg: Color,
    val debit: Color,
    val debitBg: Color,
    val payment: Color,
    val paymentBg: Color,
    val danger: Color,
    val dangerBg: Color,
    val reversed: Color,
    val lang: AppLanguage
)

val LightBrandPalette = BrandPalette(
    isDark = false,
    canvas = LightCanvas,
    surface = LightSurface,
    surfaceElevated = Forest50,
    border = LightBorder,
    ink = LightInk,
    muted = LightMuted,
    subtle = LightSubtle,
    forestHero = Forest900,
    forestPrimary = Forest800,
    forestSoft = Forest100,
    gold = Gold400,
    goldText = Gold600,
    goldSoft = Gold100,
    credit = CreditEmerald,
    creditBg = CreditEmeraldBgLight,
    debit = DebitAmber,
    debitBg = DebitAmberBgLight,
    payment = PaymentTeal,
    paymentBg = PaymentTealBgLight,
    danger = DangerRed,
    dangerBg = DangerRedBgLight,
    reversed = ReversedSlate,
    lang = AppLanguage.EN
)

val DarkBrandPalette = BrandPalette(
    isDark = true,
    canvas = DarkCanvas,
    surface = DarkCard,
    surfaceElevated = DarkCardElevated,
    border = DarkBorder,
    ink = DarkInk,
    muted = DarkMuted,
    subtle = DarkSubtle,
    forestHero = Forest950,
    forestPrimary = Forest700,
    forestSoft = DarkCardElevated,
    gold = Gold400,
    goldText = Gold300,
    goldSoft = Color(0xFF2B2412),
    credit = CreditEmeraldDark,
    creditBg = CreditEmeraldBgDark,
    debit = DebitAmberDark,
    debitBg = DebitAmberBgDark,
    payment = PaymentTealDark,
    paymentBg = PaymentTealBgDark,
    danger = DangerRedDark,
    dangerBg = DangerRedBgDark,
    reversed = DarkSubtle,
    lang = AppLanguage.EN
)

val LocalBrandPalette = staticCompositionLocalOf { LightBrandPalette }

private val LightColorScheme = lightColorScheme(
    primary = Forest800,
    onPrimary = LightCanvas,
    primaryContainer = Forest100,
    onPrimaryContainer = Forest900,
    secondary = Gold500,
    onSecondary = Forest950,
    secondaryContainer = Gold100,
    onSecondaryContainer = Forest950,
    tertiary = Forest600,
    background = LightCanvas,
    onBackground = LightInk,
    surface = LightSurface,
    onSurface = LightInk,
    surfaceVariant = Forest50,
    onSurfaceVariant = LightMuted,
    outline = LightBorder,
    error = DangerRed,
    onError = Color.White,
    errorContainer = DangerRedBgLight,
    onErrorContainer = DangerRed
)

private val DarkColorScheme = darkColorScheme(
    primary = Gold300,
    onPrimary = Forest950,
    primaryContainer = Forest800,
    onPrimaryContainer = LightCanvas,
    secondary = Gold400,
    onSecondary = Forest950,
    secondaryContainer = Color(0xFF2B2412),
    onSecondaryContainer = Gold300,
    tertiary = CreditEmeraldDark,
    background = DarkCanvas,
    onBackground = DarkInk,
    surface = DarkCard,
    onSurface = DarkInk,
    surfaceVariant = DarkCardElevated,
    onSurfaceVariant = DarkMuted,
    outline = DarkBorderStrong,
    error = DangerRedDark,
    onError = Forest950,
    errorContainer = DangerRedBgDark,
    onErrorContainer = DangerRedDark
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun BharatTradersTheme(
    darkTheme: Boolean,
    lang: AppLanguage = AppLanguage.EN,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val palette = (if (darkTheme) DarkBrandPalette else LightBrandPalette).copy(lang = lang)
    val typography = buildAppTypography(lang)

    CompositionLocalProvider(LocalBrandPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = AppShapes,
            content = content
        )
    }
}
