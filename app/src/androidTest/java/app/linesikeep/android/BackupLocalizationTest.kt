package app.linesikeep.android

import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.FormatStyle
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class BackupLocalizationTest {
    @Test fun exportAndReminderSelectionsUseTheirOwnQuantityInEachLanguage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (locale in listOf(Locale.US, Locale.GERMANY)) {
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            val resources = context.createConfigurationContext(config).resources
            for (count in 0..2) {
                val single = count == 1
                val entries = if (locale == Locale.US) {
                    if (single) "1 entry selected" else "$count entries selected"
                } else if (single) "1 Eintrag ausgewählt" else "$count Einträge ausgewählt"
                val journals = if (locale == Locale.US) {
                    if (single) "1 journal selected" else "$count journals selected"
                } else if (single) "1 Journal ausgewählt" else "$count Journale ausgewählt"
                assertEquals(entries, resources.getQuantityString(R.plurals.backup_count, count, count))
                assertEquals(journals, resources.getQuantityString(R.plurals.backup_reminder_count, count, count))
            }
        }
    }

    @Test fun backupTimesRespectTheDeviceZoneAndClockIndependentlyOfLanguage() {
        val time = Instant.parse("2026-07-04T22:30:00Z").toEpochMilli()
        val berlin = ZoneId.of("Europe/Berlin")
        for (locale in listOf(Locale.US, Locale.GERMANY)) {
            val evening = backupTimestamp(time, ZoneOffset.UTC, true, locale)
            val nextDay = backupTimestamp(time, berlin, true, locale)
            assertEquals(dayLabel(LocalDate.of(2026, 7, 4), FormatStyle.MEDIUM, locale), evening.substringBefore(" · "))
            assertEquals(dayLabel(LocalDate.of(2026, 7, 5), FormatStyle.MEDIUM, locale), nextDay.substringBefore(" · "))
            assertTrue(evening, evening.endsWith("22:30"))
            val twelveHour = backupTimestamp(time, ZoneOffset.UTC, false, locale)
            assertTrue(twelveHour, "10:30" in twelveHour)
        }
    }
}
