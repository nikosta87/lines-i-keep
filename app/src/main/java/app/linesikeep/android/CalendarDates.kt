package app.linesikeep.android

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal val firstCalendarDay: LocalDate = LocalDate.of(1, 1, 1)
internal val lastCalendarDay: LocalDate = LocalDate.of(9999, 12, 31)

internal val LocalDate.dayPage: Int get() = ChronoUnit.DAYS.between(firstCalendarDay, this).toInt()
internal fun dateOnDayPage(page: Int): LocalDate = firstCalendarDay.plusDays(page.toLong())

internal fun LocalDate.startOfJournalWeek(weekStart: Int): LocalDate =
    minusDays(Math.floorMod(dayOfWeek.value - 1 - weekStart, 7).toLong())

internal fun calendarRows(month: YearMonth, weekStart: Int, weekOf: LocalDate?): List<List<LocalDate?>> {
    val first = (weekOf ?: month.atDay(1)).startOfJournalWeek(weekStart)
    val rows = if (weekOf != null) 1 else ChronoUnit.WEEKS.between(first, month.atEndOfMonth()).toInt() + 1
    return List(rows) { row ->
        List(7) { col ->
            first.plusDays(row * 7L + col).takeIf { it in firstCalendarDay..lastCalendarDay }
        }
    }
}

internal fun YearMonth.atPreferredDay(day: Int): LocalDate = atDay(day.coerceAtMost(lengthOfMonth()))

internal fun calendarPage(date: LocalDate, weekStart: Int, compact: Boolean): Int =
    if (compact) ChronoUnit.WEEKS.between(firstCalendarDay.startOfJournalWeek(weekStart), date).toInt()
    else (date.year - 1) * 12 + date.monthValue - 1

internal fun dateOnCalendarPage(page: Int, weekStart: Int, compact: Boolean, selected: LocalDate, preferredDay: Int): LocalDate {
    if (!compact) return YearMonth.of(page / 12 + 1, page % 12 + 1).atPreferredDay(preferredDay)
    val distance = page - calendarPage(selected, weekStart, true)
    return selected.plusWeeks(distance.toLong()).coerceIn(firstCalendarDay, lastCalendarDay)
}

// Each year starts with one separator and twelve month choices.
internal val YearMonth.stripIndex: Int get() = (year - 1) * 13 + monthValue

internal fun monthAtStripIndex(index: Int): YearMonth? =
    if (index % 13 == 0) null else YearMonth.of(index / 13 + 1, index % 13)

internal fun monthAbbreviation(month: YearMonth, locale: Locale): String {
    val short = month.format(DateTimeFormatter.ofPattern("LLL", locale)).filter(Char::isLetter)
    return (if (short.length >= 3) short else month.format(DateTimeFormatter.ofPattern("LLLL", locale)))
        .take(3).replaceFirstChar { it.titlecase(locale) }
}
