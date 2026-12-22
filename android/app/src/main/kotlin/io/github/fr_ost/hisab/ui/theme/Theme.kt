package io.github.fr_ost.hisab.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.fr_ost.hisab.R

/**
 * Hisab's look, the same as the website's (src/app/globals.css): a white
 * canvas, near-neutral surfaces, ink for the main action, and colour only
 * for meaning (in, out, warning) and for the categories' own palette. The
 * dark theme keeps the same roles.
 */
@Immutable
class HisabColors(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val surfaceSubtle: Color,
    val surfaceMuted: Color,
    val surfaceSunken: Color,
    /** The main action's background, and what is written on it. */
    val ink: Color,
    val onInk: Color,
    val text: Color,
    /** Greys that stay readable (4.5:1) on every surface. */
    val textSecondary: Color,
    val textTertiary: Color,
    val textQuaternary: Color,
    val border: Color,
    val borderStrong: Color,
    val accent: Color,
    val accentText: Color,
    val accentSoft: Color,
    val positive: Color,
    val positiveText: Color,
    val positiveSoft: Color,
    val negative: Color,
    val negativeText: Color,
    val negativeSoft: Color,
    val warning: Color,
    val warningText: Color,
    val warningSoft: Color,
    val chartIncome: Color,
    val chartExpense: Color,
    val chartGrid: Color,
    val chartMuted: Color,
) {
    /** A category's or account's colour by the key saved with it. */
    fun palette(key: String?): Color {
        val base = PALETTE[key] ?: PALETTE.getValue("gray")
        return if (isDark) lerp(base, Color.White, 0.22f) else base
    }

    /** Money in is green; money out is plain ink. */
    fun signed(minor: Long): Color = if (minor > 0) positiveText else text

    /** A balance below zero is red. */
    fun balance(minor: Long): Color = if (minor < 0) negativeText else text
}

private val PALETTE: Map<String, Color> = linkedMapOf(
    "terracotta" to Color(0xFFD9644A),
    "orange" to Color(0xFFE8853A),
    "amber" to Color(0xFFD9A21B),
    "lime" to Color(0xFF7CA33A),
    "green" to Color(0xFF2E9E62),
    "teal" to Color(0xFF1C9A8E),
    "cyan" to Color(0xFF2892B6),
    "blue" to Color(0xFF3A7BD5),
    "indigo" to Color(0xFF5B5BD6),
    "violet" to Color(0xFF8155D0),
    "plum" to Color(0xFFB4509E),
    "rose" to Color(0xFFD6457A),
    "brown" to Color(0xFF9A7456),
    "slate" to Color(0xFF64748B),
    "gray" to Color(0xFF8B8D98),
)

/** The colours a person can choose for an account or category: the website's, in its order (PALETTE_KEYS in src/lib/domain.ts). */
val PALETTE_KEYS: List<String> = PALETTE.keys.toList()

/** The brand's emerald: the full stop in the logo. */
val Emerald = Color(0xFF2FBF71)

val LightColors = HisabColors(
    isDark = false,
    canvas = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFFAFAFB),
    surfaceMuted = Color(0xFFF4F4F6),
    surfaceSunken = Color(0xFFEFEFF2),
    ink = Color(0xFF0E0E12),
    onInk = Color(0xFFFFFFFF),
    text = Color(0xFF0E0E12),
    textSecondary = Color(0xFF4F4F5C),
    textTertiary = Color(0xFF6E6E7B),
    textQuaternary = Color(0xFFB3B3BD),
    border = Color(0xFFEBEBEF),
    borderStrong = Color(0xFFDCDCE2),
    accent = Color(0xFF3D63DD),
    accentText = Color(0xFF2F4FBF),
    accentSoft = Color(0xFFEEF2FE),
    positive = Color(0xFF16A05B),
    positiveText = Color(0xFF0F7A44),
    positiveSoft = Color(0xFFE8F6EE),
    negative = Color(0xFFE5484D),
    negativeText = Color(0xFFC62A2F),
    negativeSoft = Color(0xFFFDEEEE),
    warning = Color(0xFFE39B12),
    warningText = Color(0xFF9A6200),
    warningSoft = Color(0xFFFDF5E4),
    chartIncome = Color(0xFF2E9E62),
    chartExpense = Color(0xFF3A7BD5),
    chartGrid = Color(0xFFF0F0F3),
    chartMuted = Color(0xFFC9C9D1),
)

val DarkColors = HisabColors(
    isDark = true,
    canvas = Color(0xFF0C0C0F),
    surface = Color(0xFF141418),
    surfaceSubtle = Color(0xFF18181D),
    surfaceMuted = Color(0xFF212128),
    surfaceSunken = Color(0xFF2A2A32),
    ink = Color(0xFFF4F4F6),
    onInk = Color(0xFF0E0E12),
    text = Color(0xFFF4F4F6),
    textSecondary = Color(0xFFB9B9C4),
    textTertiary = Color(0xFF9494A1),
    textQuaternary = Color(0xFF5C5C68),
    border = Color(0xFF26262D),
    borderStrong = Color(0xFF36363F),
    accent = Color(0xFF7D98FF),
    accentText = Color(0xFFA3B8FF),
    accentSoft = Color(0xFF1C2442),
    positive = Color(0xFF34C77B),
    positiveText = Color(0xFF56D696),
    positiveSoft = Color(0xFF12291D),
    negative = Color(0xFFFF6B6F),
    negativeText = Color(0xFFFF8E91),
    negativeSoft = Color(0xFF331719),
    warning = Color(0xFFF0B13A),
    warningText = Color(0xFFF5C978),
    warningSoft = Color(0xFF2E2411),
    chartIncome = Color(0xFF3FBF7C),
    chartExpense = Color(0xFF6A9EEA),
    chartGrid = Color(0xFF212128),
    chartMuted = Color(0xFF4A4A55),
)

/** The website's typeface, its digits all of one width (tools/even-digits.py). Bengali text falls back to the phone's own. */
val Geist = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
    Font(R.font.geist_bold, FontWeight.Bold),
)

private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, spacing: TextUnit = (-0.01).em, tabular: Boolean = false) = TextStyle(
    fontFamily = Geist,
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = weight,
    letterSpacing = spacing,
    // Between words the digits have widths of their own.
    fontFeatureSettings = if (tabular) null else "pnum",
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    // Only a word too long for a line of its own is broken by it, and then where a person would: "Dutch-|Bangla", not "Dutch-Bangl|a".
    hyphens = Hyphens.Auto,
)

@Immutable
class HisabType {
    /** The one big number on a screen. */
    val hero = style(42, 48, FontWeight.SemiBold, (-0.035).em, tabular = true)
    val title = style(28, 34, FontWeight.SemiBold, (-0.025).em)
    val heading = style(20, 26, FontWeight.SemiBold, (-0.02).em)
    val figure = style(20, 26, FontWeight.SemiBold, (-0.02).em, tabular = true)
    val section = style(17, 24, FontWeight.SemiBold, (-0.015).em)
    val body = style(15, 22)
    val bodyStrong = style(15, 22, FontWeight.Medium)
    val amount = style(15, 22, FontWeight.Medium, tabular = true)
    val small = style(13, 19, spacing = 0.em)
    val smallStrong = style(13, 19, FontWeight.Medium, 0.em)
    val smallAmount = style(13, 19, FontWeight.Medium, 0.em, tabular = true)
    val label = style(13, 18, FontWeight.Medium, 0.em)
    val button = style(15, 20, FontWeight.Medium, (-0.005).em)
    val tab = style(11, 14, FontWeight.Medium, 0.em)
    val axis = style(11, 14, spacing = 0.em, tabular = true)
}

private val LocalHisabColors = staticCompositionLocalOf { LightColors }
private val HISAB_TYPE = HisabType()

/** Everything a screen needs to look like Hisab: `Hisab.colors.text`, `Hisab.type.body`, `Hisab.card`. */
object Hisab {
    val colors: HisabColors
        @Composable @ReadOnlyComposable get() = LocalHisabColors.current
    val type: HisabType get() = HISAB_TYPE

    val card = RoundedCornerShape(18.dp)
    val control = RoundedCornerShape(12.dp)
    val small = RoundedCornerShape(9.dp)
    val sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
}

/** How the person wants Hisab to look: as the phone does, or always light or dark. */
enum class ThemeChoice { SYSTEM, LIGHT, DARK }

@Composable
@ReadOnlyComposable
fun isDark(choice: ThemeChoice): Boolean = when (choice) {
    ThemeChoice.SYSTEM -> isSystemInDarkTheme()
    ThemeChoice.LIGHT -> false
    ThemeChoice.DARK -> true
}

@Composable
fun HisabTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (dark) DarkColors else LightColors
    // Material's own components (date picker, switches, menus) take the same colours.
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.ink,
        onPrimary = c.onInk,
        primaryContainer = c.surfaceMuted,
        onPrimaryContainer = c.text,
        secondary = c.accent,
        onSecondary = if (dark) c.onInk else Color.White,
        secondaryContainer = c.accentSoft,
        onSecondaryContainer = c.accentText,
        tertiary = c.accent,
        onTertiary = if (dark) c.onInk else Color.White,
        tertiaryContainer = c.accentSoft,
        onTertiaryContainer = c.accentText,
        background = c.canvas,
        onBackground = c.text,
        surface = c.surface,
        onSurface = c.text,
        surfaceVariant = c.surfaceMuted,
        onSurfaceVariant = c.textSecondary,
        // Raised surfaces keep their colour. (Transparent is black to Material, which sets an alpha of its own.)
        surfaceTint = c.surface,
        surfaceBright = c.surface,
        surfaceDim = c.surfaceSunken,
        surfaceContainerLowest = c.surface,
        surfaceContainerLow = c.surface,
        surfaceContainer = c.surface,
        surfaceContainerHigh = c.surface,
        surfaceContainerHighest = c.surfaceMuted,
        inverseSurface = if (dark) Color(0xFFEDEDF0) else Color(0xFF1B1B21),
        inverseOnSurface = if (dark) Color(0xFF0E0E12) else Color(0xFFF7F7F9),
        inversePrimary = if (dark) Color(0xFF2F4FBF) else Color(0xFFA3B8FF),
        outline = c.borderStrong,
        outlineVariant = c.border,
        error = c.negativeText,
        onError = if (dark) c.onInk else Color.White,
        errorContainer = c.negativeSoft,
        onErrorContainer = c.negativeText,
    )
    val t = HISAB_TYPE
    CompositionLocalProvider(LocalHisabColors provides c) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = Shapes(
                extraSmall = RoundedCornerShape(8.dp),
                small = RoundedCornerShape(10.dp),
                medium = RoundedCornerShape(14.dp),
                large = RoundedCornerShape(18.dp),
                extraLarge = RoundedCornerShape(24.dp),
            ),
            typography = Typography(
                displayLarge = t.hero, displayMedium = t.hero, displaySmall = t.hero.copy(fontSize = 34.sp, lineHeight = 40.sp),
                headlineLarge = t.title, headlineMedium = t.title.copy(fontSize = 26.sp, lineHeight = 32.sp), headlineSmall = t.heading,
                titleLarge = t.heading, titleMedium = t.section, titleSmall = t.bodyStrong,
                bodyLarge = t.body, bodyMedium = t.body.copy(fontSize = 14.sp, lineHeight = 20.sp), bodySmall = t.small,
                labelLarge = t.button, labelMedium = t.label, labelSmall = t.tab,
            ),
            content = content,
        )
    }
}
