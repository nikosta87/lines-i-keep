package app.linesikeep.android

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

internal enum class JournalPalette(val key: String, val label: Int) {
    App("app", R.string.palette_app), InkBlue("original", R.string.palette_original), Wallpaper("wallpaper", R.string.palette_wallpaper);

    companion object {
        fun restore(stored: String?, legacyDynamic: Boolean, wallpaperAvailable: Boolean): JournalPalette {
            val selection = entries.firstOrNull { it.key == stored } ?: if (legacyDynamic) Wallpaper else App
            return if (selection == Wallpaper && !wallpaperAvailable) App else selection
        }
    }
}

internal data class JournalAccent(val fill: Color, val content: Color)
internal val LocalJournalAccent = staticCompositionLocalOf { JournalAccent(Color.Black, Color.White) }

// Keep the stored "original" choice across upgrades. Ink blue uses cool paper,
// saturated pen strokes and warm copper details on both surfaces.
internal fun inkBlueColors(night: Boolean): ColorScheme {
    fun tone(paper: Long, midnight: Long) = Color(if (night) midnight else paper)
    val base = if (night) appDarkColors else appLightColors
    val page = tone(0xFFF8FAFF, 0xFF101722)
    val ink = tone(0xFF172237, 0xFFE0E9FC)
    val pen = tone(0xFF254FA9, 0xFFAFC7FF)
    return base.copy(
        primary = pen, onPrimary = tone(0xFFFFFFFF, 0xFF082957),
        primaryContainer = tone(0xFFDCE7FF, 0xFF233F74), onPrimaryContainer = tone(0xFF123269, 0xFFDCE7FF),
        secondary = tone(0xFF395D72, 0xFFA5CDE3), onSecondary = tone(0xFFFFFFFF, 0xFF0D3346),
        secondaryContainer = tone(0xFFD4ECFA, 0xFF24495C), onSecondaryContainer = tone(0xFF12394E, 0xFFD4ECFA),
        tertiary = tone(0xFF87432C, 0xFFFFBA9F), onTertiary = tone(0xFFFFFFFF, 0xFF4F1C0C),
        tertiaryContainer = tone(0xFFFFDBCC, 0xFF6D321E), onTertiaryContainer = tone(0xFF592312, 0xFFFFDBCC),
        background = page, onBackground = ink, surface = page, onSurface = ink, surfaceTint = pen,
        surfaceVariant = tone(0xFFE0E6F3, 0xFF323D52), onSurfaceVariant = tone(0xFF414D64, 0xFFC7D1E6),
        surfaceContainerLowest = tone(0xFFFFFFFF, 0xFF0A111B), surfaceContainerLow = tone(0xFFF1F5FF, 0xFF172130),
        surfaceContainer = tone(0xFFEAF0FC, 0xFF1D2838), surfaceContainerHigh = tone(0xFFE4EBF9, 0xFF243043),
        surfaceContainerHighest = tone(0xFFDCE4F3, 0xFF2C394D),
        surfaceDim = tone(0xFFD3DDEC, 0xFF0F1622), surfaceBright = tone(0xFFFCFCFF, 0xFF354255),
        inverseSurface = tone(0xFF25334B, 0xFFE0E9FC), inverseOnSurface = tone(0xFFF3F6FF, 0xFF172237),
        inversePrimary = tone(0xFFAFC7FF, 0xFF254FA9),
        outline = tone(0xFF64718C, 0xFF93A3BD), outlineVariant = tone(0xFFBDC9DE, 0xFF42516B),
    )
}
