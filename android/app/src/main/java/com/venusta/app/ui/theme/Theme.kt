package com.venusta.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.venusta.app.data.AppBaseTheme
import com.venusta.app.data.AppColorTheme

/** Money that leaves you. Soft rose, so it reads as "out" without shouting. */
val ExpenseRed: Color
    @Composable @ReadOnlyComposable get() = LocalVenustaAccentPalette.current.expense

/** Money that comes in. */
val IncomeGreen: Color
    @Composable @ReadOnlyComposable get() = LocalVenustaAccentPalette.current.income

/**
 * The Aurora look: soft coloured glows behind frosted glass.
 * Each colour choice in Settings changes the glows and the accent; surfaces stay neutral.
 */
data class VenustaAccentPalette(
    val dark: Boolean,
    val background: Color,
    val glowA: Color,
    val glowB: Color,
    val glowC: Color,
    val glowAlpha: Float,
    val glass: Color,
    val glassStrong: Color,
    val glassEdge: Color,
    val gradientStart: Color,
    val gradientEnd: Color,
    val onGradient: Color,
    val muted: Color,
    val expense: Color,
    val income: Color,
    val qrForeground: Color
) {
    // Older names, kept so every screen reads from one palette.
    val heroStart get() = gradientStart
    val heroMiddle get() = lerp(gradientStart, gradientEnd, .5f)
    val heroEnd get() = gradientEnd
    val glow get() = glowA
    val heroContent get() = onGradient
    val heroMuted get() = onGradient.copy(alpha = .78f)
    val navigationGlass get() = glassStrong
    val navigationBorder get() = glassEdge
    val navigationIndicator get() = gradientStart
    val navigationUnselected get() = muted
}

/** The three glow colours and the accent tones for one colour choice. */
private data class AuroraAccent(
    val glowA: Color, val glowB: Color, val glowC: Color,
    val lightPrimary: Color, val lightContainer: Color, val lightOnContainer: Color, val lightSecondary: Color,
    val darkPrimary: Color, val darkOnPrimary: Color, val darkContainer: Color, val darkOnContainer: Color, val darkSecondary: Color
)

private fun accent(theme: AppColorTheme): AuroraAccent = when (theme) {
    // Venus: the gold of the planet, with a rose glow for depth.
    AppColorTheme.VENUS -> AuroraAccent(
        Color(0xFFF5A524), Color(0xFFFF7A45), Color(0xFFE0457B),
        Color(0xFFB45309), Color(0xFFFFEBC7), Color(0xFF3D2300), Color(0xFF9A3412),
        Color(0xFFFFC877), Color(0xFF3D2300), Color(0xFF5A3A08), Color(0xFFFFE3B5), Color(0xFFFFB088)
    )
    AppColorTheme.AURORA -> AuroraAccent(
        Color(0xFF6D5BFF), Color(0xFF16C7E8), Color(0xFFFF8A65),
        Color(0xFF5B4BE8), Color(0xFFE7E3FF), Color(0xFF1D1270), Color(0xFF0A7690),
        Color(0xFFB7ADFF), Color(0xFF1D1466), Color(0xFF2B2470), Color(0xFFE4DFFF), Color(0xFF7DDCF0)
    )
    AppColorTheme.PURPLE -> AuroraAccent(
        Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF6366F1),
        Color(0xFF7C3AED), Color(0xFFEDE5FF), Color(0xFF2E1065), Color(0xFFBE185D),
        Color(0xFFD0B8FF), Color(0xFF3A0F7A), Color(0xFF4A2390), Color(0xFFF0E6FF), Color(0xFFF9A8D4)
    )
    AppColorTheme.EMERALD -> AuroraAccent(
        Color(0xFF10B981), Color(0xFF06B6D4), Color(0xFFA3E635),
        Color(0xFF047857), Color(0xFFD1FAE5), Color(0xFF022C22), Color(0xFF0E7490),
        Color(0xFF6EE7B7), Color(0xFF003826), Color(0xFF0D4F3A), Color(0xFFC9F7E4), Color(0xFF67E8F9)
    )
    AppColorTheme.OCEAN -> AuroraAccent(
        Color(0xFF2563EB), Color(0xFF06B6D4), Color(0xFF8B5CF6),
        Color(0xFF1D4ED8), Color(0xFFDBEAFE), Color(0xFF0B2A6B), Color(0xFF0E7490),
        Color(0xFFA9C7FF), Color(0xFF00285E), Color(0xFF123E86), Color(0xFFDBE7FF), Color(0xFF67E8F9)
    )
    AppColorTheme.SUNSET -> AuroraAccent(
        Color(0xFFF97316), Color(0xFFEC4899), Color(0xFFFACC15),
        Color(0xFFC2410C), Color(0xFFFFE4D4), Color(0xFF431400), Color(0xFFBE185D),
        Color(0xFFFFB68F), Color(0xFF4E1A00), Color(0xFF6E2A08), Color(0xFFFFE2D2), Color(0xFFF9A8D4)
    )
}

private val NightBackground = Color(0xFF080A13)
private val PearlBackground = Color(0xFFF3F2F8)

fun themeAccentPalette(theme: AppColorTheme, dark: Boolean = false): VenustaAccentPalette {
    val tone = accent(theme)
    return if (dark) VenustaAccentPalette(
        dark = true,
        background = NightBackground,
        glowA = tone.glowA, glowB = tone.glowB, glowC = tone.glowC, glowAlpha = .40f,
        glass = Color.White.copy(alpha = .07f),
        glassStrong = Color(0xFF161828).copy(alpha = .62f),
        glassEdge = Color.White.copy(alpha = .13f),
        // White text on the gradient needs deep ends; these keep 4.5:1 or better.
        gradientStart = tone.lightPrimary, gradientEnd = tone.lightSecondary, onGradient = Color.White,
        muted = Color(0xFFA0A5C0),
        expense = Color(0xFFFF94A8), income = Color(0xFF5EEAB4),
        qrForeground = Color(0xFF15172A)
    ) else VenustaAccentPalette(
        dark = false,
        background = PearlBackground,
        glowA = lerp(tone.glowA, Color.White, .45f), glowB = lerp(tone.glowB, Color.White, .45f), glowC = lerp(tone.glowC, Color.White, .45f),
        glowAlpha = .70f,
        glass = Color.White.copy(alpha = .58f),
        glassStrong = Color.White.copy(alpha = .70f),
        glassEdge = Color.White.copy(alpha = .92f),
        gradientStart = tone.lightPrimary, gradientEnd = tone.lightSecondary, onGradient = Color.White,
        muted = Color(0xFF5A5E7D),
        expense = Color(0xFFC42B52), income = Color(0xFF0B8A60),
        qrForeground = Color(0xFF15172A)
    )
}

internal val LocalVenustaAccentPalette = staticCompositionLocalOf { themeAccentPalette(AppColorTheme.VENUS, dark = true) }

object VenustaVisuals {
    val accents: VenustaAccentPalette
        @Composable @ReadOnlyComposable get() = LocalVenustaAccentPalette.current
}

fun themeColorScheme(theme: AppColorTheme, dark: Boolean) = accent(theme).let { tone ->
    if (dark) darkColorScheme(
        primary = tone.darkPrimary,
        onPrimary = tone.darkOnPrimary,
        primaryContainer = tone.darkContainer,
        onPrimaryContainer = tone.darkOnContainer,
        secondary = tone.darkSecondary,
        onSecondary = Color(0xFF00313C),
        secondaryContainer = Color(0xFF1E2236),
        onSecondaryContainer = Color(0xFFE3E5F5),
        tertiary = tone.darkSecondary,
        onTertiary = Color(0xFF00313C),
        tertiaryContainer = Color(0xFF1E2236),
        onTertiaryContainer = Color(0xFFE3E5F5),
        background = NightBackground,
        onBackground = Color(0xFFF3F4FA),
        surface = Color(0xFF0E1020),
        onSurface = Color(0xFFF3F4FA),
        surfaceVariant = Color(0xFF1E2134),
        onSurfaceVariant = Color(0xFFA0A5C0),
        surfaceContainerLowest = Color(0xFF0A0C18),
        surfaceContainerLow = Color(0xFF121526),
        surfaceContainer = Color(0xFF161A2C),
        surfaceContainerHigh = Color(0xFF1B1F33),
        surfaceContainerHighest = Color(0xFF212539),
        surfaceBright = Color(0xFF272B40),
        surfaceDim = Color(0xFF0A0C18),
        inverseSurface = Color(0xFFE6E7F2),
        inverseOnSurface = Color(0xFF15172A),
        outline = Color(0xFF6B7090),
        outlineVariant = Color(0xFF2A2E44),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005)
    ) else lightColorScheme(
        primary = tone.lightPrimary,
        onPrimary = Color.White,
        primaryContainer = tone.lightContainer,
        onPrimaryContainer = tone.lightOnContainer,
        secondary = tone.lightSecondary,
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE9E8F3),
        onSecondaryContainer = Color(0xFF15172A),
        tertiary = tone.lightSecondary,
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE9E8F3),
        onTertiaryContainer = Color(0xFF15172A),
        background = PearlBackground,
        onBackground = Color(0xFF15172A),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF15172A),
        surfaceVariant = Color(0xFFECEBF5),
        onSurfaceVariant = Color(0xFF5A5E7D),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFBFAFE),
        surfaceContainer = Color(0xFFF6F5FB),
        surfaceContainerHigh = Color(0xFFF1F0F8),
        surfaceContainerHighest = Color(0xFFECEBF5),
        surfaceBright = Color(0xFFFFFFFF),
        surfaceDim = Color(0xFFE3E2EC),
        inverseSurface = Color(0xFF2A2C40),
        inverseOnSurface = Color(0xFFF3F4FA),
        outline = Color(0xFF8A8EA8),
        outlineVariant = Color(0xFFDCDBE8),
        error = Color(0xFFBA1A1A),
        onError = Color.White
    )
}

private val AuroraShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

fun resolveDarkTheme(baseTheme: AppBaseTheme, systemDark: Boolean): Boolean = when (baseTheme) {
    AppBaseTheme.SYSTEM -> systemDark
    AppBaseTheme.LIGHT -> false
    AppBaseTheme.DARK -> true
}

@Composable
fun VenustaTheme(baseTheme: AppBaseTheme, colorTheme: AppColorTheme, content: @Composable () -> Unit) {
    val dark = resolveDarkTheme(baseTheme, isSystemInDarkTheme())
    val view = LocalView.current
    if (!view.isInEditMode) {
        val window = (view.context as Activity).window
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    val colors = themeColorScheme(colorTheme, dark)
    CompositionLocalProvider(LocalVenustaAccentPalette provides themeAccentPalette(colorTheme, dark)) {
        MaterialTheme(colorScheme = colors, shapes = AuroraShapes, content = content)
    }
}
