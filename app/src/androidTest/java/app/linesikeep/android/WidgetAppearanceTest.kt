package app.linesikeep.android

import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class WidgetAppearanceTest {
    @Test fun widgetAndTalkBackUseTheAppLanguageEvenWhenTheLauncherUsesAnother() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val base = instrumentation.targetContext
        fun localized(locale: Locale) = base.createConfigurationContext(Configuration(base.resources.configuration).apply {
            setLocale(locale)
        })
        instrumentation.runOnMainSync {
            val launcher = localized(Locale.ENGLISH)
            val app = localized(Locale.GERMAN)
            val english = launcher.getString(R.string.text_new_entry)
            val german = app.getString(R.string.text_new_entry)
            assertNotEquals(english, german)
            for (wide in listOf(false, true)) {
                val view = widgetButton(app, wide).apply(launcher, FrameLayout(launcher))
                fun checkLabels(expected: String) {
                    assertEquals(expected, view.contentDescription.toString())
                    if (wide) {
                        val label = checkNotNull(view.findViewById<TextView>(R.id.widget_write_label))
                        assertEquals(expected, label.text.toString())
                    }
                }
                checkLabels(german)
                widgetButton(launcher, wide).reapply(launcher, view)
                checkLabels(english)
            }
        }
    }

    @Test fun widgetTracksSystemColorsAndBothLayoutsInflateInLightAndDark() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val base = instrumentation.targetContext
        instrumentation.runOnMainSync {
            for (dark in listOf(false, true)) {
                val config = Configuration(base.resources.configuration)
                val mode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
                val context = base.createConfigurationContext(config)
                val ink = context.getColor(R.color.widget_ink)
                val surface = context.getColor(R.color.widget_surface_color)
                if (Build.VERSION.SDK_INT >= 31) {
                    val systemSurface = if (dark) android.R.color.system_accent1_800 else android.R.color.system_accent1_100
                    assertEquals(context.getColor(systemSurface), surface)
                }
                val light = maxOf(Color.luminance(ink), Color.luminance(surface))
                val dim = minOf(Color.luminance(ink), Color.luminance(surface))
                assertTrue((light + .05f) / (dim + .05f) >= 4.5f)
                for (layout in listOf(R.layout.widget_new_entry, R.layout.widget_new_entry_wide)) {
                    val view = RemoteViews(context.packageName, layout).apply(context, FrameLayout(context))
                    assertEquals(context.getString(R.string.text_new_entry), view.contentDescription.toString())
                    if (layout == R.layout.widget_new_entry_wide) {
                        val label = checkNotNull(view.findViewById<TextView>(R.id.widget_write_label))
                        assertEquals(context.getString(R.string.text_new_entry), label.text.toString())
                    }
                }
            }
        }
    }
}
