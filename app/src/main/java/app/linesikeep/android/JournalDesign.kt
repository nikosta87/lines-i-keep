@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.linesikeep.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.Build

internal val appLightColors = lightColorScheme(
    primary = Color(0xFF325346), onPrimary = Color.White,
    primaryContainer = Color(0xFFCBEADC), onPrimaryContainer = Color(0xFF213F32),
    secondary = Color(0xFF80503C), onSecondary = Color.White,
    secondaryContainer = Color(0xFFF4E2D8), onSecondaryContainer = Color(0xFF563426),
    tertiary = Color(0xFF625C50), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEBE3D5), onTertiaryContainer = Color(0xFF473F34),
    background = Color(0xFFF9F9FB), onBackground = Color(0xFF1A1C1E),
    surface = Color(0xFFF9F9FB), onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFDFE5E0), onSurfaceVariant = Color(0xFF414844),
    surfaceTint = Color(0xFF446557), inversePrimary = Color(0xFFABCEBE),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF3F3F6),
    surfaceContainer = Color(0xFFEEEEF0), surfaceContainerHigh = Color(0xFFE8E8EA),
    surfaceContainerHighest = Color(0xFFE2E2E5), outline = Color(0xFF707773),
    outlineVariant = Color(0xFFC1C8C3),
)
internal val appDarkColors = darkColorScheme(
    primary = Color(0xFFABCEBE), onPrimary = Color(0xFF13382A),
    primaryContainer = Color(0xFF304D40), onPrimaryContainer = Color(0xFFCEEBDB),
    secondary = Color(0xFFE7BCA7), onSecondary = Color(0xFF482C20),
    secondaryContainer = Color(0xFF563C30), onSecondaryContainer = Color(0xFFF4DBCD),
    tertiary = Color(0xFFD2C6B0), onTertiary = Color(0xFF373126),
    tertiaryContainer = Color(0xFF4C4538), onTertiaryContainer = Color(0xFFEEE3CF),
    background = Color(0xFF141715), onBackground = Color(0xFFE4E6E2),
    surface = Color(0xFF141715), onSurface = Color(0xFFE4E6E2),
    surfaceVariant = Color(0xFF424944), onSurfaceVariant = Color(0xFFC1CBC3),
    surfaceTint = Color(0xFFABCEBE), inversePrimary = Color(0xFF325346),
    surfaceContainerLowest = Color(0xFF0F1210), surfaceContainerLow = Color(0xFF1B1F1C),
    surfaceContainer = Color(0xFF222623), surfaceContainerHigh = Color(0xFF2C312D),
    surfaceContainerHighest = Color(0xFF373C38), outline = Color(0xFF919B94),
    outlineVariant = Color(0xFF424944),
)

private val weights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
internal val journalSerif = FontFamily(weights.flatMap { weight ->
    val settings = FontVariation.Settings(FontVariation.weight(weight.weight))
    listOf(
        Font(R.font.newsreader, weight, variationSettings = settings),
        Font(R.font.newsreader_italic, weight, FontStyle.Italic, variationSettings = settings),
    )
})
private val interfaceSans = FontFamily(weights.map { weight ->
    Font(R.font.inter, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
})

internal val Typography.journalProse: androidx.compose.ui.text.TextStyle
    @Composable get() {
        val prefs = LocalReadingPrefs.current
        return bodyLarge.copy(fontFamily = if (prefs.serif) journalSerif else interfaceSans,
            fontSize = prefs.size.sp, lineHeight = (prefs.size + 9).sp, letterSpacing = 0.sp)
    }

private val defaults = Typography()
private val journalType = Typography(
    displayLarge = defaults.displayLarge.copy(fontFamily = journalSerif, fontSize = 54.sp, lineHeight = 57.sp, letterSpacing = (-1.3).sp),
    displayMedium = defaults.displayMedium.copy(fontFamily = journalSerif, fontSize = 40.sp, lineHeight = 45.sp, letterSpacing = (-0.7).sp),
    displaySmall = defaults.displaySmall.copy(fontFamily = journalSerif),
    headlineLarge = defaults.headlineLarge.copy(fontFamily = journalSerif),
    headlineMedium = defaults.headlineMedium.copy(fontFamily = journalSerif),
    headlineSmall = defaults.headlineSmall.copy(fontFamily = journalSerif),
    titleLarge = defaults.titleLarge.copy(fontFamily = interfaceSans, fontWeight = FontWeight.SemiBold),
    titleMedium = defaults.titleMedium.copy(fontFamily = interfaceSans, fontWeight = FontWeight.SemiBold),
    titleSmall = defaults.titleSmall.copy(fontFamily = interfaceSans),
    bodyLarge = defaults.bodyLarge.copy(fontFamily = interfaceSans),
    bodyMedium = defaults.bodyMedium.copy(fontFamily = interfaceSans),
    bodySmall = defaults.bodySmall.copy(fontFamily = interfaceSans),
    labelLarge = defaults.labelLarge.copy(fontFamily = interfaceSans),
    labelMedium = defaults.labelMedium.copy(fontFamily = interfaceSans, fontWeight = FontWeight.SemiBold),
    labelSmall = defaults.labelSmall.copy(fontFamily = interfaceSans),
)

@Composable
internal fun LinesIKeepTheme(palette: JournalPalette, content: @Composable () -> Unit) {
    val prefs = rememberReadingPrefs()
    val night = prefs.appearance.useDarkAppearance(isSystemInDarkTheme())
    val context = LocalContext.current
    val colors = when {
        palette == JournalPalette.InkBlue -> remember(night) { inkBlueColors(night) }
        palette == JournalPalette.Wallpaper && Build.VERSION.SDK_INT >= 31 && night -> dynamicDarkColorScheme(context)
        palette == JournalPalette.Wallpaper && Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        night -> appDarkColors
        else -> appLightColors
    }
    val accent = JournalAccent(colors.primary, colors.onPrimary)
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        typography = journalType,
        shapes = Shapes(extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(32.dp)),
        content = { androidx.compose.runtime.CompositionLocalProvider(LocalReadingPrefs provides prefs, LocalJournalAccent provides accent, content = content) },
    )
}

enum class Glyph { Book, Folder, Today, Journal, Calendar, Chart, Settings, Plus, Arrow, Back, Search, Filters, Info, Close, Refresh, Repair, Lock, Edit, Write, Delete, Spark, Check, Forward, Down, Up, Eye, EyeOff, Photo, Pin, More }

@Composable
fun Mark(icon: Glyph, modifier: Modifier = Modifier, description: String? = null, size: Int = 24,
         color: Color = LocalContentColor.current, filled: Boolean = false) {
    Canvas(modifier.size(size.dp).then(
        if (description == null) Modifier else Modifier.semantics { contentDescription = description },
    )) {
        scale(this.size.width / 24f, this.size.height / 24f, Offset.Zero) {
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
                drawLine(color, Offset(x1, y1), Offset(x2, y2), 1.75f, StrokeCap.Round)
            }
            fun path(block: Path.() -> Unit) = drawPath(Path().apply(block), color, style = Stroke(1.75f, cap = StrokeCap.Round))
            fun circle(x: Float, y: Float, r: Float, fill: Boolean = false) {
                if (fill) drawCircle(color, r, Offset(x, y))
                else drawCircle(color, r, Offset(x, y), style = Stroke(1.7f))
            }
            fun rect(x: Float, y: Float, w: Float, h: Float) = drawRoundRect(
                color, Offset(x, y), Size(w, h), androidx.compose.ui.geometry.CornerRadius(2.5f), style = Stroke(1.7f),
            )
            fun filledRect(x: Float, y: Float, w: Float, h: Float) = drawRoundRect(
                color, Offset(x, y), Size(w, h), androidx.compose.ui.geometry.CornerRadius(2f))
            when (icon) {
                Glyph.Filters -> {
                    line(3f, 6f, 12f, 6f); circle(14.5f, 6f, 2.5f); line(17f, 6f, 21f, 6f)
                    line(3f, 17f, 7f, 17f); circle(9.5f, 17f, 2.5f); line(12f, 17f, 21f, 17f)
                }
                Glyph.Info -> {
                    circle(12f, 12f, 9f); circle(12f, 8f, 1.15f, true); line(12f, 11.5f, 12f, 16f)
                }
                Glyph.Repair -> path {
                    moveTo(17f, 3f)
                    cubicTo(12f, 1.6f, 8.5f, 6f, 10.4f, 10.6f)
                    lineTo(3.4f, 17.6f)
                    cubicTo(1.4f, 19.6f, 4.4f, 22.6f, 6.4f, 20.6f)
                    lineTo(13.4f, 13.6f)
                    cubicTo(18f, 15.5f, 22.4f, 12f, 21f, 7f)
                    lineTo(17.5f, 10.5f); lineTo(13.5f, 6.5f); close()
                }
                Glyph.More -> {
                    for (y in listOf(5f, 12f, 19f)) circle(12f, y, 1.65f, true)
                }
                Glyph.Pin -> {
                    path {
                        moveTo(8f, 3f); lineTo(16f, 3f); lineTo(15f, 5f); lineTo(15f, 10f)
                        lineTo(18f, 14f); lineTo(6f, 14f); lineTo(9f, 10f); lineTo(9f, 5f); close()
                    }
                    line(12f, 14f, 12f, 21f)
                }
                Glyph.Folder -> path {
                    moveTo(4f, 4f); lineTo(9f, 4f); lineTo(11.5f, 7f); lineTo(20f, 7f)
                    quadraticTo(22f, 7f, 22f, 9f); lineTo(22f, 18f); quadraticTo(22f, 20f, 20f, 20f)
                    lineTo(4f, 20f); quadraticTo(2f, 20f, 2f, 18f); lineTo(2f, 6f); quadraticTo(2f, 4f, 4f, 4f)
                    close()
                }
                Glyph.Book -> path {
                    moveTo(12f, 6f); cubicTo(9f, 3f, 5f, 3f, 3f, 4f); lineTo(3f, 18f)
                    cubicTo(6f, 17f, 9f, 17f, 12f, 20f); cubicTo(15f, 17f, 18f, 17f, 21f, 18f)
                    lineTo(21f, 4f); cubicTo(18f, 3f, 15f, 3f, 12f, 6f); lineTo(12f, 19f)
                }
                Glyph.Today -> {
                    circle(12f, 12f, 4.2f)
                    for (i in 0 until 8) {
                        val angle = i * Math.PI / 4
                        val x = kotlin.math.cos(angle).toFloat()
                        val y = kotlin.math.sin(angle).toFloat()
                        line(12 + 7 * x, 12 + 7 * y, 12 + 9 * x, 12 + 9 * y)
                    }
                }
                Glyph.Journal -> if (filled) {
                    filledRect(3.5f, 2.5f, 4f, 19f)
                    drawPath(Path().apply {
                        fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                        addRoundRect(androidx.compose.ui.geometry.RoundRect(9f, 2.5f, 20.5f, 21.5f, 2f, 2f))
                        addRect(androidx.compose.ui.geometry.Rect(11f, 8f, 18f, 9.8f))
                        addRect(androidx.compose.ui.geometry.Rect(11f, 12f, 16f, 13.8f))
                    }, color)
                } else {
                    rect(5f, 3.5f, 14f, 17f); line(9f, 4f, 9f, 20f); line(12f, 9f, 16f, 9f)
                    line(12f, 12.5f, 15f, 12.5f)
                }
                Glyph.Calendar -> if (filled) {
                    filledRect(3f, 5f, 18f, 4f)
                    line(8f, 3f, 8f, 6f); line(16f, 3f, 16f, 6f)
                    drawPath(Path().apply {
                        fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                        addRoundRect(androidx.compose.ui.geometry.RoundRect(3f, 10.5f, 21f, 21f, 2f, 2f))
                        addOval(androidx.compose.ui.geometry.Rect(10f, 13.5f, 14f, 17.5f))
                    }, color)
                } else {
                    rect(3.5f, 5.5f, 17f, 15f); line(4f, 10f, 20f, 10f)
                    line(8f, 3.5f, 8f, 7.5f); line(16f, 3.5f, 16f, 7.5f); circle(12f, 15f, 1.3f, true)
                }
                Glyph.Chart -> {
                    line(4f, 19.5f, 21f, 19.5f); line(7f, 15.5f, 7f, 10f)
                    line(12f, 15.5f, 12f, 5.5f); line(17f, 15.5f, 17f, 8.5f)
                }
                Glyph.Settings -> {
                    if (!filled) circle(12f, 12f, 3.1f)
                    val gear = Path().apply {
                        for (i in 0 until 24) {
                            val a = i * Math.PI / 12
                            val r = if (i % 4 == 0 || i % 4 == 3) 7.1 else 8.8
                            val x = 12f + (kotlin.math.cos(a) * r).toFloat()
                            val y = 12f + (kotlin.math.sin(a) * r).toFloat()
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                        close()
                        if (filled) {
                            fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                            addOval(androidx.compose.ui.geometry.Rect(8.7f, 8.7f, 15.3f, 15.3f))
                        }
                    }
                    drawPath(gear, color, style = if (filled) androidx.compose.ui.graphics.drawscope.Fill else Stroke(1.75f))
                }
                Glyph.Plus -> { line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f) }
                Glyph.Arrow -> { line(4.5f, 12f, 19.5f, 12f); line(13.5f, 6f, 19.5f, 12f); line(13.5f, 18f, 19.5f, 12f) }
                Glyph.Back -> { line(4.5f, 12f, 19.5f, 12f); line(4.5f, 12f, 10.5f, 6f); line(4.5f, 12f, 10.5f, 18f) }
                Glyph.Forward -> { line(9f, 6f, 15f, 12f); line(15f, 12f, 9f, 18f) }
                Glyph.Down -> { line(6f, 9f, 12f, 15f); line(12f, 15f, 18f, 9f) }
                Glyph.Up -> { line(6f, 15f, 12f, 9f); line(12f, 9f, 18f, 15f) }
                Glyph.Photo -> {
                    rect(3f, 4f, 18f, 16f)
                    circle(8f, 9f, 1.5f)
                    path { moveTo(4f, 18f); lineTo(10f, 13f); lineTo(13f, 16f); lineTo(17f, 12f); lineTo(21f, 16f) }
                }
                Glyph.Eye, Glyph.EyeOff -> {
                    path {
                        moveTo(2.5f, 12f)
                        cubicTo(7f, 4f, 17f, 4f, 21.5f, 12f)
                        cubicTo(17f, 20f, 7f, 20f, 2.5f, 12f)
                        close()
                    }
                    circle(12f, 12f, 2.7f)
                    if (icon == Glyph.EyeOff) line(3.5f, 3.5f, 20.5f, 20.5f)
                }
                Glyph.Search -> {
                    drawCircle(color, 6.5f, Offset(10.5f, 10.5f), style = Stroke(if (filled) 3.2f else 1.75f))
                    drawLine(color, Offset(15f, 15f), Offset(20.5f, 20.5f), if (filled) 3.2f else 1.75f, StrokeCap.Round)
                }
                Glyph.Close -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
                Glyph.Refresh -> {
                    drawArc(color, 25f, 290f, false, Offset(4f, 4f), Size(16f, 16f), style = Stroke(1.75f, cap = StrokeCap.Round))
                    line(20f, 4f, 20f, 9f); line(20f, 9f, 15f, 9f)
                }
                Glyph.Lock -> {
                    rect(5f, 10f, 14f, 10f); circle(12f, 15f, 1f, true)
                    path { moveTo(8f, 10f); lineTo(8f, 7f); cubicTo(8f, 2f, 16f, 2f, 16f, 7f); lineTo(16f, 10f) }
                }
                Glyph.Write -> drawPath(Path().apply {
                    moveTo(3f, 21f); lineTo(3.9f, 16.3f); lineTo(14.8f, 5.4f)
                    lineTo(18.6f, 9.2f); lineTo(7.7f, 20.1f); close()
                    moveTo(16f, 4.2f); lineTo(17.2f, 3f)
                    quadraticTo(18f, 2.2f, 18.8f, 3f); lineTo(21f, 5.2f)
                    quadraticTo(21.8f, 6f, 21f, 6.8f); lineTo(19.8f, 8f); close()
                }, color)
                Glyph.Edit -> path {
                    moveTo(4f, 20f); lineTo(5f, 15f); lineTo(16f, 4f); lineTo(20f, 8f)
                    lineTo(9f, 19f); close(); moveTo(14f, 6f); lineTo(18f, 10f)
                }
                Glyph.Delete -> {
                    line(4f, 6f, 20f, 6f)
                    path { moveTo(7f, 6f); lineTo(8f, 20f); lineTo(16f, 20f); lineTo(17f, 6f); moveTo(9f, 6f); lineTo(9f, 3f); lineTo(15f, 3f); lineTo(15f, 6f) }
                }
                Glyph.Spark -> path {
                    moveTo(12f, 2.5f); quadraticTo(13.5f, 10.5f, 21.5f, 12f)
                    quadraticTo(13.5f, 13.5f, 12f, 21.5f); quadraticTo(10.5f, 13.5f, 2.5f, 12f)
                    quadraticTo(10.5f, 10.5f, 12f, 2.5f); close()
                }
                Glyph.Check -> { line(5f, 12f, 10f, 17f); line(10f, 17f, 19f, 7f) }
            }
        }
    }
}

@Composable
internal fun MoodMark(mood: Mood, size: Int = 26, color: Color = LocalContentColor.current) {
    val fill = mood.colorValue?.let { Color(0xFF000000L or (it and 0xFFFFFFL)) }
    val ink = when {
        fill == null -> color
        fill.luminance() > 0.179f -> Color.Black
        else -> Color.White
    }
    MoodMark(mood.face, size = size, color = ink, fill = fill)
}

@Composable
fun MoodMark(face: Int, modifier: Modifier = Modifier, size: Int = 26, color: Color = LocalContentColor.current, fill: Color? = null) {
    Canvas(modifier.size(size.dp)) {
        scale(this.size.width / 24f, this.size.height / 24f, Offset.Zero) {
            if (fill != null) drawCircle(fill, 9.4f, Offset(12f, 12f))
            drawCircle(color, 9.4f, Offset(12f, 12f), style = Stroke(1.4f))
            if (face == 4) {
                drawPath(Path().apply {
                    moveTo(7.5f, 10f); quadraticTo(9f, 7.6f, 10.5f, 10f)
                    moveTo(13.5f, 10f); quadraticTo(15f, 7.6f, 16.5f, 10f)
                }, color, style = Stroke(1.3f, cap = StrokeCap.Round))
            } else {
                drawCircle(color, 0.95f, Offset(8.9f, 9.6f))
                drawCircle(color, 0.95f, Offset(15.1f, 9.6f))
            }
            drawPath(Path().apply {
                moveTo(8.1f, if (face >= 3) 13.2f else 15f)
                quadraticTo(12f, when (face) { 4 -> 20f; 3 -> 17.8f; 2 -> 15f; 1 -> 11.6f; else -> 9.4f },
                    15.9f, if (face >= 3) 13.2f else 15f)
            }, color, style = Stroke(1.35f, cap = StrokeCap.Round))
        }
    }
}
