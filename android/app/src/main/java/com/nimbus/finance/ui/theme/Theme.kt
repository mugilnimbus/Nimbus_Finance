package com.nimbus.finance.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.nimbus.finance.data.AppBaseTheme
import com.nimbus.finance.data.AppColorTheme

val ExpenseRed = Color(0xFFD94B4B)
val IncomeGreen = Color(0xFF14845A)

data class NimbusAccentPalette(
    val heroStart: Color,
    val heroMiddle: Color,
    val heroEnd: Color,
    val glow: Color,
    val heroContent: Color,
    val heroMuted: Color,
    val navigationGlass: Color,
    val navigationBorder: Color,
    val navigationIndicator: Color,
    val navigationUnselected: Color,
    val qrForeground: Color
)

fun themeAccentPalette(theme: AppColorTheme, dark: Boolean = false): NimbusAccentPalette = when (theme) {
    AppColorTheme.PURPLE -> NimbusAccentPalette(
        heroStart = Color(0xFF2E1065), heroMiddle = Color(0xFF5B21B6), heroEnd = Color(0xFF6D28D9),
        glow = Color(0xFF8B5CF6), heroContent = Color.White, heroMuted = Color(0xFFE3D8FF),
        navigationGlass = if (dark) Color(0xF224103D) else Color(0xF7F7F3FF),
        navigationBorder = Color(0x667C3AED), navigationIndicator = Color(0xFF6D28D9),
        navigationUnselected = if (dark) Color(0xFFC4B5FD) else Color(0xFF625A6D),
        qrForeground = Color(0xFF2E1065)
    )
    AppColorTheme.EMERALD -> NimbusAccentPalette(
        heroStart = Color(0xFF052E24), heroMiddle = Color(0xFF08613F), heroEnd = Color(0xFF0E7A4F),
        glow = Color(0xFF22C77A), heroContent = Color.White, heroMuted = Color(0xFFC9F5DF),
        navigationGlass = if (dark) Color(0xF2072F24) else Color(0xF7F2FBF6),
        navigationBorder = Color(0x6618A66A), navigationIndicator = Color(0xFF0E7A4F),
        navigationUnselected = if (dark) Color(0xFFADE8CA) else Color(0xFF4F6559),
        qrForeground = Color(0xFF063D2D)
    )
    AppColorTheme.OCEAN -> NimbusAccentPalette(
        heroStart = Color(0xFF001D36), heroMiddle = Color(0xFF004C78), heroEnd = Color(0xFF075E9E),
        glow = Color(0xFF2997FF), heroContent = Color.White, heroMuted = Color(0xFFD1E9FF),
        navigationGlass = if (dark) Color(0xF2052238) else Color(0xF7F2F8FF),
        navigationBorder = Color(0x660969DA), navigationIndicator = Color(0xFF075E9E),
        navigationUnselected = if (dark) Color(0xFFB7DAFF) else Color(0xFF526475),
        qrForeground = Color(0xFF002B4D)
    )
    AppColorTheme.SUNSET -> NimbusAccentPalette(
        heroStart = Color(0xFF421300), heroMiddle = Color(0xFF7C2D12), heroEnd = Color(0xFFA23A0B),
        glow = Color(0xFFF97316), heroContent = Color.White, heroMuted = Color(0xFFFFDCC7),
        navigationGlass = if (dark) Color(0xF235150B) else Color(0xF7FFF5EE),
        navigationBorder = Color(0x66EA580C), navigationIndicator = Color(0xFFA23A0B),
        navigationUnselected = if (dark) Color(0xFFFFC7A6) else Color(0xFF725C50),
        qrForeground = Color(0xFF542006)
    )
}

private val LocalNimbusAccentPalette = staticCompositionLocalOf { themeAccentPalette(AppColorTheme.PURPLE) }

object NimbusVisuals {
    val accents: NimbusAccentPalette
        @Composable @ReadOnlyComposable get() = LocalNimbusAccentPalette.current
}

private data class AccentMaterialTones(
    val lightPrimary: Color,
    val lightContainer: Color,
    val lightOnContainer: Color,
    val lightSecondary: Color,
    val darkPrimary: Color,
    val darkOnPrimary: Color,
    val darkContainer: Color,
    val darkOnContainer: Color,
    val darkSecondary: Color
)

private fun materialTones(theme: AppColorTheme): AccentMaterialTones = when (theme) {
    AppColorTheme.PURPLE -> AccentMaterialTones(
        Color(0xFF7C3AED), Color(0xFFEDE9FE), Color(0xFF2E1065), Color(0xFF5B21B6),
        Color(0xFFC4B5FD), Color(0xFF32116B), Color(0xFF4C1D95), Color(0xFFEDE9FE), Color(0xFFDDD6FE)
    )
    AppColorTheme.EMERALD -> AccentMaterialTones(
        Color(0xFF087A4F), Color(0xFFDDF5E9), Color(0xFF123B2C), Color(0xFF075E42),
        Color(0xFF6CDAA1), Color(0xFF003923), Color(0xFF0E5638), Color(0xFFDDF5E9), Color(0xFF9BD7B8)
    )
    AppColorTheme.OCEAN -> AccentMaterialTones(
        Color(0xFF0969DA), Color(0xFFDDEBFF), Color(0xFF001D36), Color(0xFF075985),
        Color(0xFFA8C7FA), Color(0xFF003258), Color(0xFF064A85), Color(0xFFD7E9FF), Color(0xFFBAE6FD)
    )
    AppColorTheme.SUNSET -> AccentMaterialTones(
        Color(0xFFC2410C), Color(0xFFFFE5D0), Color(0xFF421300), Color(0xFF9A3412),
        Color(0xFFFFB68B), Color(0xFF5B1A00), Color(0xFF7E2904), Color(0xFFFFDBC7), Color(0xFFFED7AA)
    )
}

fun themeColorScheme(theme: AppColorTheme, dark: Boolean) = materialTones(theme).let { tone ->
    if (dark) darkColorScheme(
        primary = tone.darkPrimary,
        onPrimary = tone.darkOnPrimary,
        primaryContainer = tone.darkContainer,
        onPrimaryContainer = tone.darkOnContainer,
        secondary = tone.darkSecondary,
        onSecondary = tone.darkOnPrimary,
        secondaryContainer = tone.darkContainer,
        onSecondaryContainer = tone.darkOnContainer,
        tertiary = tone.darkPrimary,
        onTertiary = tone.darkOnPrimary,
        tertiaryContainer = tone.darkContainer,
        onTertiaryContainer = tone.darkOnContainer,
        background = Color(0xFF0D0D12),
        onBackground = Color(0xFFE8E8EF),
        surface = Color(0xFF17171F),
        onSurface = Color(0xFFE8E8EF),
        surfaceVariant = Color(0xFF292730),
        onSurfaceVariant = Color(0xFFCAC4D0),
        outline = Color(0xFF938F99),
        outlineVariant = Color(0xFF49454F),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005)
    ) else lightColorScheme(
        primary = tone.lightPrimary,
        onPrimary = Color.White,
        primaryContainer = tone.lightContainer,
        onPrimaryContainer = tone.lightOnContainer,
        secondary = tone.lightSecondary,
        onSecondary = Color.White,
        secondaryContainer = tone.lightContainer,
        onSecondaryContainer = tone.lightOnContainer,
        tertiary = tone.lightPrimary,
        onTertiary = Color.White,
        tertiaryContainer = tone.lightContainer,
        onTertiaryContainer = tone.lightOnContainer,
        background = Color(0xFFF8F8FC),
        onBackground = Color(0xFF1B1B1F),
        surface = Color.White,
        onSurface = Color(0xFF1B1B1F),
        surfaceVariant = Color(0xFFF0EFF5),
        onSurfaceVariant = Color(0xFF49454F),
        outline = Color(0xFF79747E),
        outlineVariant = Color(0xFFCAC4D0),
        error = ExpenseRed,
        onError = Color.White
    )
}

fun resolveDarkTheme(baseTheme: AppBaseTheme, systemDark: Boolean): Boolean = when (baseTheme) {
    AppBaseTheme.SYSTEM -> systemDark
    AppBaseTheme.LIGHT -> false
    AppBaseTheme.DARK -> true
}

@Composable
fun NimbusTheme(baseTheme: AppBaseTheme, colorTheme: AppColorTheme, content: @Composable () -> Unit) {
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
    CompositionLocalProvider(LocalNimbusAccentPalette provides themeAccentPalette(colorTheme, dark)) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}
