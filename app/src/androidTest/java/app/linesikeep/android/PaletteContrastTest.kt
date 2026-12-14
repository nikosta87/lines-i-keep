package app.linesikeep.android

import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.luminance
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteContrastTest {
    @Test fun primaryActionsTextAndIndicatorsMeetContrastOnThisDevice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val schemes = mutableListOf(appLightColors, appDarkColors, inkBlueColors(false), inkBlueColors(true))
        if (Build.VERSION.SDK_INT >= 31) {
            schemes += dynamicLightColorScheme(context)
            schemes += dynamicDarkColorScheme(context)
        }
        for (colors in schemes) {
            for ((ink, background) in listOf(
                colors.onSurface to colors.surface, colors.primary to colors.surfaceContainerLow,
                colors.onSurfaceVariant to colors.surfaceContainer, colors.onSurfaceVariant to colors.surfaceContainerLow,
                colors.onPrimary to colors.primary, colors.onPrimaryContainer to colors.primaryContainer,
                colors.onSecondaryContainer to colors.secondaryContainer, colors.onTertiaryContainer to colors.tertiaryContainer,
                colors.onErrorContainer to colors.errorContainer
            )) {
                val a = ink.luminance()
                val b = background.luminance()
                val ratio = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
                assertTrue("Contrast $ratio for $ink on $background", ratio >= 4.5f)
            }
        }
    }
}
