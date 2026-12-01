package dev.kalle.leaf

import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/*
 * Leaf's look comes from the launcher icon: a row of book spines in mustard, sage, mint,
 * teal, terracotta, cream and brick on a dark tea-brown ground. Day mode softens those into
 * pastels on oat paper; night mode keeps the icon's own colours on the brown.
 */

internal val NightScheme = darkColorScheme(
    primary = Color(0xFFA9D8CC), onPrimary = Color(0xFF10291F),
    primaryContainer = Color(0xFF2A3D37), onPrimaryContainer = Color(0xFFCDEDE5),
    secondary = Color(0xFFEBB48C), onSecondary = Color(0xFF3A2216),
    secondaryContainer = Color(0xFF4A3022), onSecondaryContainer = Color(0xFFF8DDC9),
    tertiary = Color(0xFFEBCB7E), onTertiary = Color(0xFF3A2D0C),
    tertiaryContainer = Color(0xFF4A3D1C), onTertiaryContainer = Color(0xFFF7E6BC),
    background = Color(0xFF15100D), onBackground = Color(0xFFF1E7DA),
    surface = Color(0xFF1D1714), onSurface = Color(0xFFF1E7DA),
    surfaceVariant = Color(0xFF2C231E), onSurfaceVariant = Color(0xFFB9AB9B),
    surfaceContainerLowest = Color(0xFF110D0A), surfaceContainerLow = Color(0xFF1A1411),
    surfaceContainer = Color(0xFF221B17), surfaceContainerHigh = Color(0xFF2A221D),
    surfaceContainerHighest = Color(0xFF332A24),
    outline = Color(0xFF4F4238), outlineVariant = Color(0xFF3A2F28),
    error = Color(0xFFE8968C), onError = Color(0xFF3B0E09),
    inverseSurface = Color(0xFFF1E7DA), inverseOnSurface = Color(0xFF2B2420))

internal val DayScheme = lightColorScheme(
    primary = Color(0xFF4E6E4A), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE8D6), onPrimaryContainer = Color(0xFF1E2B1C),
    secondary = Color(0xFFB0623B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFF6E1D2), onSecondaryContainer = Color(0xFF3A2216),
    tertiary = Color(0xFF3E7F89), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD4ECEE), onTertiaryContainer = Color(0xFF0E2E33),
    background = Color(0xFFF6F0E6), onBackground = Color(0xFF2B2420),
    surface = Color(0xFFFCF8F2), onSurface = Color(0xFF2B2420),
    surfaceVariant = Color(0xFFEEE5D7), onSurfaceVariant = Color(0xFF75685C),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAF4EB),
    surfaceContainer = Color(0xFFF3ECE1), surfaceContainerHigh = Color(0xFFEEE6D9),
    surfaceContainerHighest = Color(0xFFE8DECF),
    outline = Color(0xFFD3C6B4), outlineVariant = Color(0xFFE4DACA),
    error = Color(0xFFB3473D), onError = Color.White,
    inverseSurface = Color(0xFF2B2420), inverseOnSurface = Color(0xFFF6F0E6))

/** Serious serif titles, friendly sans body. */
internal val LeafType = Typography().let { base ->
    val serif = FontFamily.Serif
    base.copy(
        displaySmall = TextStyle(fontFamily = serif, fontWeight = FontWeight.Medium, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-.3).sp),
        headlineMedium = TextStyle(fontFamily = serif, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 34.sp),
        headlineSmall = TextStyle(fontFamily = serif, fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 30.sp),
        titleLarge = TextStyle(fontFamily = serif, fontWeight = FontWeight.Medium, fontSize = 21.sp, lineHeight = 27.sp),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Medium),
        labelLarge = base.labelLarge.copy(letterSpacing = .2.sp))
}

/** The seven spine colours of the icon: index → (night, day pastel). */
private val SpineNight = listOf(0xFFE9C46A, 0xFF4E6E4A, 0xFF9ED2C6, 0xFF3E8A95, 0xFFD9824B, 0xFFF2D7A6, 0xFFC0544A)
private val SpineDay = listOf(0xFFEDD08B, 0xFFA3BC99, 0xFFAFDBCF, 0xFF86B8BF, 0xFFEBAA85, 0xFFF3DFB8, 0xFFE0A49D)

/** A book's deterministic look: colour, spine width/height and mark, from its id. */
internal data class SpineLook(val color: Color, val shade: Color, val mark: Color, val ink: Color,
    val widthFactor: Float, val heightFactor: Float, val motif: Int)

internal fun spineLook(id: String, dark: Boolean): SpineLook {
    var hash = 1125899906842597L
    id.forEach { hash = 31 * hash + it.code }
    fun bits(shift: Int, mod: Int) = (((hash ushr shift) and 0x7fffffff) % mod).toInt()
    val index = bits(3, 7)
    val color = Color((if (dark) SpineNight else SpineDay)[index])
    val shade = lerp(color, Color.Black, if (dark) .2f else .1f)
    val mark = lerp(color, if (color.luminance() > .45f) Color(0xFF3B2B20) else Color.White, if (dark) .42f else .38f)
    val ink = if (color.luminance() > .42f) Color(0xFF2E241D) else Color(0xFFFBF3E6)
    return SpineLook(color, shade, mark, ink, .78f + bits(11, 40) / 100f, .80f + bits(19, 20) / 100f, bits(27, 6))
}

/** Reading page paper and ink, shared by EPUB CSS, PDF colour mapping and page-turn paper. */
internal data class PagePalette(val paper: Int, val text: Int, val back: Int) {
    val css: String get() = "rgb(${android.graphics.Color.red(paper)}, ${android.graphics.Color.green(paper)}, ${android.graphics.Color.blue(paper)})"
    val textCss: String get() = "rgb(${android.graphics.Color.red(text)}, ${android.graphics.Color.green(text)}, ${android.graphics.Color.blue(text)})"
    companion object {
        private val DayPaper = Color.White; private val DayInk = Color(0xFF2A221C)
        private val NightPaper = Color.Black; private val NightInk = Color(0xFFF2E9DC)
        fun of(style: ReadingStyle): PagePalette {
            val paper = if (style.dark) NightPaper else DayPaper
            val ink = if (style.dark) NightInk else DayInk
            val text = lerp(paper, ink, style.ink.coerceIn(0f, 1f))
            return PagePalette(paper.toArgb(), text.toArgb(), paper.toArgb())
        }
    }
}
