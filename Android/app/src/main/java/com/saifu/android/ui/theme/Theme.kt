package com.saifu.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.saifu.domain.model.ThemeMode

@Immutable
data class SaifuSemanticColors(
    val expense: Color,
    val income: Color,
    val transfer: Color,
    val warning: Color,
    val cardContainer: Color,
    val cardBorder: Color,
    val subtleText: Color,
    val heroContainer: Color,
    val heroOnContainer: Color,
    val heroSubtle: Color
)

private val LightSemanticColors = SaifuSemanticColors(
    expense = Color(0xFFC83E37),
    income = Color(0xFF1F7A5C),
    transfer = Color(0xFF3B669E),
    warning = Color(0xFFB4690E),
    cardContainer = Color(0xFFFFFFFF),
    cardBorder = Color(0xFFE5E9F0),
    subtleText = Color(0xFF647082),
    heroContainer = Color(0xFF1D3557),
    heroOnContainer = Color(0xFFF8FAFC),
    heroSubtle = Color(0xFFB8C7DC)
)

private val DarkSemanticColors = SaifuSemanticColors(
    expense = Color(0xFFF2746B),
    income = Color(0xFF4CD0A0),
    transfer = Color(0xFF73A2E0),
    warning = Color(0xFFE5A93C),
    cardContainer = Color(0xFF151B23),
    cardBorder = Color(0xFF232C38),
    subtleText = Color(0xFF8B98A9),
    heroContainer = Color(0xFF16243A),
    heroOnContainer = Color(0xFFF1F5F9),
    heroSubtle = Color(0xFF9EB3CF)
)

val LocalSaifuColors = staticCompositionLocalOf { LightSemanticColors }

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF1D3557),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE1E9F4),
    onPrimaryContainer = Color(0xFF10223B),
    secondary = Color(0xFF45556C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFECEFF4),
    onSecondaryContainer = Color(0xFF182230),
    tertiary = Color(0xFF1F7A5C),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF7F8FA),
    onBackground = Color(0xFF121822),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF121822),
    surfaceVariant = Color(0xFFEDF0F5),
    onSurfaceVariant = Color(0xFF4F5D70),
    outline = Color(0xFFD0D7E2),
    outlineVariant = Color(0xFFE5E9F0),
    error = Color(0xFFC83E37),
    onError = Color(0xFFFFFFFF)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF7AA2F7),
    onPrimary = Color(0xFF0C192C),
    primaryContainer = Color(0xFF1E3252),
    onPrimaryContainer = Color(0xFFDCE7FF),
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF1E2631),
    onSecondaryContainer = Color(0xFFE2E8F0),
    tertiary = Color(0xFF4CD0A0),
    onTertiary = Color(0xFF082A1E),
    background = Color(0xFF0D1117),
    onBackground = Color(0xFFEDF2F7),
    surface = Color(0xFF151B23),
    onSurface = Color(0xFFEDF2F7),
    surfaceVariant = Color(0xFF1F2733),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
    outlineVariant = Color(0xFF232C38),
    error = Color(0xFFF2746B),
    onError = Color(0xFF450A0A)
)

private val SaifuTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 32.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.6).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp,
        fontFeatureSettings = "tnum"
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun SaifuTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = if (isDark) DarkColorScheme else LightColorScheme
    val semanticColors = if (isDark) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalSaifuColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SaifuTypography,
            content = content
        )
    }
}

fun parseHexColor(hex: String, fallback: Color = Color(0xFF0F766E)): Color {
    return try {
        val clean = hex.trim().removePrefix("#")
        val value = when (clean.length) {
            6 -> ("FF$clean").toLong(16)
            8 -> clean.toLong(16)
            else -> return fallback
        }
        Color(value)
    } catch (_: Exception) {
        fallback
    }
}
