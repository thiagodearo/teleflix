package com.teleflix.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object TeleFlixColors {
    val Background = Color(0xFF0B0B0F)
    val Surface = Color(0xFF14141B)
    val SurfaceElevated = Color(0xFF1E1E28)
    val PrimaryRed = Color(0xFFE50914)
    val PrimaryRedDark = Color(0xFFB20710)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB3B3BD)
    val TextMuted = Color(0xFF7A7A86)
    val RatingGold = Color(0xFFF5C518)
    val Divider = Color(0xFF282834)
    val SuccessGreen = Color(0xFF2ECC71)
}

private val DarkPalette = darkColorScheme(
    primary = TeleFlixColors.PrimaryRed,
    onPrimary = Color.White,
    secondary = TeleFlixColors.SurfaceElevated,
    onSecondary = TeleFlixColors.TextPrimary,
    background = TeleFlixColors.Background,
    onBackground = TeleFlixColors.TextPrimary,
    surface = TeleFlixColors.Surface,
    onSurface = TeleFlixColors.TextPrimary,
    surfaceVariant = TeleFlixColors.SurfaceElevated,
    onSurfaceVariant = TeleFlixColors.TextSecondary,
    error = Color(0xFFFF5252),
)

private val TeleFlixTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 30.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.5).sp,
        color = TeleFlixColors.TextPrimary,
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        color = TeleFlixColors.TextPrimary,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = TeleFlixColors.TextPrimary,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        color = TeleFlixColors.TextSecondary,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = TeleFlixColors.TextSecondary,
    ),
)

@Composable
fun TeleFlixTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkPalette,
        typography = TeleFlixTypography,
        content = content,
    )
}
