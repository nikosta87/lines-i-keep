package app.linesikeep.android

import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.FormatStyle
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalizedFormatsTest {
    @Test fun talkBackCountsUseTheWeekdayAndTheRightPlural() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (locale in listOf(Locale.US, Locale.GERMANY)) {
            val resources = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
                setLocale(locale)
            }).resources
            val german = locale == Locale.GERMANY
            val day = if (german) "Montag" else "Monday"
            val expected = if (german) listOf("0 Momente", "1 Moment", "2 Momente")
                else listOf("0 moments", "1 moment", "2 moments")
            expected.forEachIndexed { count, quantity ->
                assertEquals("$day, $quantity",
                    resources.getQuantityString(R.plurals.insights_weekday_moments, count, day, count))
            }
        }
    }

    @Test fun transferDatesKeepTheJournalZoneAndClockAcrossDaylightSaving() {
        val berlin = TransferTime(ZoneId.of("Europe/Berlin"), Locale.GERMANY, true)
        val losAngeles = TransferTime(ZoneId.of("America/Los_Angeles"), Locale.US, false)
        val before = "2026-03-29T00:30:00Z"
        val day = dayLabel(LocalDate.of(2026, 3, 29), FormatStyle.MEDIUM, Locale.GERMANY)
        assertEquals("$day · 01:30", berlin.format(before))
        assertEquals("$day · 03:30", berlin.format("2026-03-29T03:30:15.4321+02:00"))
        assertEquals("Mar 28, 2026 · 5:30 PM", losAngeles.format(before).replace('\u202f', ' ').replace('\u00a0', ' '))
        assertEquals(berlin.format(before), berlin.format("2026-03-29 00:30:00"))
        assertEquals("unknown", berlin.format("unknown"))
    }

    @Test fun calendarOrderAndClockChangeWithoutRestartingTheProcess() {
        val day = LocalDate.parse("2026-03-04")
        val month = YearMonth.from(day)
        val english = monthYearLabel(month, Locale.US)
        assertTrue(english, english.startsWith("March") && english.endsWith("2026"))
        val japanese = monthYearLabel(month, Locale.JAPAN)
        assertTrue(japanese, japanese.indexOf("2026") in 0 until japanese.indexOf("3月"))
        assertEquals(english, monthYearLabel(month, Locale.US))
        val us = monthDayLabel(day, false, Locale.US)
        val uk = monthDayLabel(day, false, Locale.UK)
        assertTrue(us, us.indexOf("Mar") in 0 until us.indexOf("4"))
        assertTrue(uk, uk.indexOf("4") in 0 until uk.indexOf("Mar"))
        val weekday = monthDayLabel(day, true, Locale.GERMAN)
        assertTrue(weekday, weekday.contains("Mittwoch") && weekday.contains("März"))
        assertEquals("20:15", clockLabel(LocalTime.of(20, 15), true, Locale.US))
        assertTrue("8:15" in reminderLabel("20:15:00", false, Locale.US))
    }
}
