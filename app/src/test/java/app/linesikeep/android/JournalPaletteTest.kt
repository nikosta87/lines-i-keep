package app.linesikeep.android

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalPaletteTest {
    @Test fun explicitAppearanceOverridesDeviceForContentAndSystemBars() {
        assertTrue("dark".useDarkAppearance(systemDark = false))
        assertEquals(false, "light".useDarkAppearance(systemDark = true))
        assertTrue("system".useDarkAppearance(systemDark = true))
        assertEquals(false, "system".useDarkAppearance(systemDark = false))
    }

    @Test fun existingSelectionsSurviveUpgradeAndApiFallback() {
        assertEquals(JournalPalette.App, JournalPalette.restore(null, false, true))
        assertEquals(JournalPalette.Wallpaper, JournalPalette.restore(null, true, true))
        assertEquals(JournalPalette.InkBlue, JournalPalette.restore("original", true, false))
        assertEquals(JournalPalette.App, JournalPalette.restore("app", true, true))
        assertEquals(JournalPalette.App, JournalPalette.restore("wallpaper", false, false))
    }

    @Test fun inkBlueUsesDistinctPaperAndLegibleInk() {
        assertEquals(Color(0xFF254FA9), inkBlueColors(false).primary)
        assertEquals(Color(0xFFAFC7FF), inkBlueColors(true).primary)
        for (night in listOf(false, true)) {
            val scheme = inkBlueColors(night)
            for ((foreground, background) in listOf(
                scheme.primary to scheme.surface, scheme.onSurfaceVariant to scheme.surfaceVariant,
                scheme.onPrimary to scheme.primary, scheme.onError to scheme.error, scheme.onSurface to scheme.surfaceContainerLow,
            )) {
                val a = foreground.luminance()
                val b = background.luminance()
                assertTrue("Insufficient contrast: $foreground on $background", (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f) >= 4.5f)
            }
        }
    }
}
