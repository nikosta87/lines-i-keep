package app.linesikeep.android

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class CalendarDatesTest {
    @Test fun monthStripHasASeparateYearBetweenDecemberAndJanuary() {
        val december = YearMonth.of(2026, 12)
        val index = december.stripIndex
        assertEquals(december, monthAtStripIndex(index))
        assertNull(monthAtStripIndex(index + 1))
        assertEquals(2027, (index + 1) / 13 + 1)
        assertEquals(december.plusMonths(1), monthAtStripIndex(index + 2))
        for (year in listOf(1, 2024, 2026, 9999)) for (month in 1..12) {
            val value = YearMonth.of(year, month)
            assertEquals(value, monthAtStripIndex(value.stripIndex))
        }
    }

    @Test fun monthChipsPreserveStandaloneSpellingPunctuationAndNumbers() {
        val months = (1..12).map { YearMonth.of(2026, it) }
        for (locale in listOf(Locale.ENGLISH, Locale.GERMAN, Locale.FRENCH, Locale.JAPANESE, Locale.forLanguageTag("ar"))) {
            val labels = months.map { monthAbbreviation(it, locale) }
            val format = DateTimeFormatter.ofPattern("LLL", locale)
            assertEquals(months.map { it.format(format) }, labels)
            assertEquals(12, labels.distinct().size)
        }
        assertEquals("Jan", monthAbbreviation(months.first(), Locale.ENGLISH))
        assertEquals("12月", monthAbbreviation(months.last(), Locale.JAPANESE))
    }

    @Test fun weekdayLabelsKeepTheFullLocalAbbreviationAcrossTheYearBoundary() {
        val monday = LocalDate.of(2026, 12, 28)
        val week = (0L..6L).map { monday.plusDays(it) }
        for (locale in listOf(Locale.ENGLISH, Locale.GERMAN, Locale.forLanguageTag("pt-BR"), Locale.JAPANESE)) {
            val labels = week.map { shortWeekday(it, locale) }
            val format = DateTimeFormatter.ofPattern("ccc", locale)
            assertEquals(week.map { it.format(format) }, labels)
            assertEquals(7, labels.distinct().size)
        }
        assertEquals("Mon", shortWeekday(monday, Locale.ENGLISH))
        assertEquals("月", shortWeekday(monday, Locale.JAPANESE))
    }

    @Test fun swipingAcrossFebruaryKeepsTheOriginalOrdinal() {
        for (year in 2026..2028) {
            val from = LocalDate.of(year, 1, 31)
            val index = calendarPage(from, 0, false)
            val february = dateOnCalendarPage(index + 1, 0, false, from, 31)
            assertEquals(YearMonth.of(year, 2).atEndOfMonth(), february)
            assertEquals(from.plusMonths(2), dateOnCalendarPage(index + 2, 0, false, february, 31))
            assertEquals(from.minusMonths(1), dateOnCalendarPage(index - 1, 0, false, from, 31))
        }
    }

    @Test fun decemberWeekContainsSelectableDatesFromJanuary() {
        val day = LocalDate.of(2026, 12, 31)
        val month = YearMonth.from(day)
        val week = calendarRows(month, 0, day).single()
        assertEquals(LocalDate.of(2026, 12, 28), week.first())
        assertEquals(LocalDate.of(2027, 1, 3), week.last())
        assertEquals(week, calendarRows(month, 0, null).last())
        assertEquals(week, calendarRows(month.plusMonths(1), 0, day.plusDays(1)).single())
    }

    @Test fun weeklyPagesFollowTheAccountWeekStartAndKeepTheSelectedWeekday() {
        for (first in 0..6) {
            val from = LocalDate.of(2026, 12, 28)
            for (day in 0L..6L) {
                val selected = from.plusDays(day)
                val page = calendarPage(selected, first, true)
                val dates = calendarRows(YearMonth.from(selected), first, selected).single().filterNotNull()
                assertTrue(dates.all { calendarPage(it, first, true) == page })
                for (delta in -1..1) {
                    assertEquals(selected.plusWeeks(delta.toLong()), dateOnCalendarPage(page + delta, first, true, selected, 1))
                }
            }
        }
    }

    @Test fun weekAndMonthPagesStayInTheSupportedYearRange() {
        for (start in 0..6) for (compact in listOf(false, true)) {
            for (edge in listOf(firstCalendarDay, lastCalendarDay)) {
                val rows = calendarRows(YearMonth.from(edge), start, edge.takeIf { compact })
                assertTrue(rows.flatten().filterNotNull().all { it.year in 1..9999 })
                val page = calendarPage(edge, start, compact)
                assertEquals(edge, dateOnCalendarPage(page, start, compact, edge, edge.dayOfMonth))
            }
        }
    }
}
