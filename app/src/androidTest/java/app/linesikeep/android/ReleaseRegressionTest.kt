package app.linesikeep.android

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class ReleaseRegressionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun everyBundledLicenseCanBeReadOffline() {
        val assets = context.assets
        val files = assets.list("licenses").orEmpty().toSet()
        assertEquals("GPL-3.0", licenseDocuments.keys.first())
        assertTrue("Apache-2.0.txt" in files)
        assertTrue(assets.open("licenses/NOTICE.txt").bufferedReader().use { "GPL-3.0-only" in it.readText() })
        assertEquals(licenseDocuments.keys.map { "$it.txt" }.toSet(), files)
        files.forEach { name ->
            val text = assets.open("licenses/$name").bufferedReader().use { it.readText() }
            assertTrue(name, text.isNotBlank())
        }
        JournalIcon.entries.forEach { assertTrue(it.key, context.getDrawable(it.drawable) != null) }
    }

    @Test fun debugInstallCannotReplaceTheJournal() {
        assertEquals("app.linesikeep.android.debug", context.packageName)
        assertEquals("Lines I Keep Debug", context.getString(R.string.app_name))
        val provider = context.packageManager.resolveContentProvider("${context.packageName}.capture", 0)
        assertEquals(context.packageName, provider?.packageName)
    }

    @Test fun launcherAndDeviceDiaryHaveAnIndependentIdentity() {
        val icon = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        if (Build.VERSION.SDK_INT >= 33) checkNotNull(icon.monochrome)
        assertEquals("${context.packageName}.action.NEW_ENTRY", ACTION_NEW_ENTRY)
        for (locale in listOf(Locale.ENGLISH, Locale.GERMAN)) {
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            val local = context.createConfigurationContext(config)
            assertEquals("Lines I Keep Debug", local.getString(R.string.app_name))
            for (id in listOf(R.string.local_empty, R.string.opening_diary, R.string.device_diary_status, R.string.about_project_license,
                R.string.palette_original, R.string.reminder_permission, R.string.editor_remove_inline_detail)) {
                assertTrue(local.getString(id), !local.getString(id).contains("Journiv", ignoreCase = true))
            }
            assertTrue(local.getString(R.string.connect_to_journiv).contains("Journiv"))
            assertTrue(local.getString(R.string.about_browser_missing).contains("nikosta87/lines-i-keep/issues"))
        }
    }

    @Test fun quantitiesUseTheRelevantCountInBothLanguages() {
        for (locale in listOf(Locale.ENGLISH, Locale.GERMAN)) {
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            val resources = context.createConfigurationContext(config).resources
            val german = locale == Locale.GERMAN
            for (count in listOf(0, 1, 2)) {
                val single = count == 1
                val day = if (german) (if (single) "Tag" else "Tage") else (if (single) "day" else "days")
                val streak = if (german) "Aktuelle Serie: $count $day" else "Current streak: $count $day"
                for (id in listOf(R.plurals.text_day_streak_longest_streak, R.plurals.ins_mood_streak)) {
                    assertEquals(streak, resources.getQuantityString(id, count, count, 7).substringBefore(" ·"))
                }
                assertEquals(streak, resources.getQuantityString(R.plurals.m8_summary, count, 9, 8, count)
                    .substringAfterLast(" · "))
                val answered = when {
                    german -> if (single) "Einmal beantwortet" else "$count-mal beantwortet"
                    else -> if (single) "Answered once" else "Answered $count times"
                }
                assertEquals(answered, resources.getQuantityString(R.plurals.m8_answer_count, count, count))
                val uses = if (german) (if (single) "Verwendung" else "Verwendungen") else (if (single) "use" else "uses")
                assertEquals("$count $uses", resources.getQuantityString(R.plurals.ins_peak, count, "May", count)
                    .substringAfter(" · "))
                val items = if (german) (if (single) "Element" else "Elementen") else (if (single) "item" else "items")
                val progress = if (german) "0 von $count $items verarbeitet" else "0 of $count $items processed"
                assertEquals(progress, resources.getQuantityString(R.plurals.transfer_progress, count, 0, count))
            }
        }
    }

    @Test fun androidEightDecoderAppliesExifBeforeDisplayingThePhoto() {
        val file = File.createTempFile("orientation", ".jpg", context.cacheDir)
        try {
            val source = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
            source.eraseColor(Color.RED)
            file.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            source.recycle()
            val metadata = ExifInterface(file.path)
            metadata.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            metadata.saveAttributes()
            val rotated = checkNotNull(decodeLegacyJournalImage(file, 64))
            assertEquals(32, rotated.width)
            assertEquals(64, rotated.height)
            rotated.recycle()
        } finally {
            file.delete()
        }
    }
}
