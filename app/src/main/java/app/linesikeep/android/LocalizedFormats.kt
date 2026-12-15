package app.linesikeep.android

import android.icu.text.DateFormat
import android.icu.util.GregorianCalendar
import android.icu.util.TimeZone
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.DecimalStyle
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

internal fun displayNumber(value: Int, locale: Locale): String = String.format(locale, "%d", value)

internal fun dayLabel(date: LocalDate, style: FormatStyle, locale: Locale): String =
    date.format(DateTimeFormatter.ofLocalizedDate(style).withLocale(locale).withDecimalStyle(DecimalStyle.of(locale)))

// Android supplies the field order, spacing and punctuation for partial dates and both clock modes.
// The caller has already chosen the journal day or wall time. Use UTC for formatting so that the
// phone's time zone cannot shift the date, including during a daylight-saving transition.
private object DisplayFormats {
    private var current: Locale? = null
    private val bySkeleton = mutableMapOf<String, DateFormat>()

    @Synchronized fun format(skeleton: String, locale: Locale, millis: Long): String {
        if (locale != current) {
            bySkeleton.clear()
            current = locale
        }
        // ICU formatters are mutable. Keep just the fixed set for the active locale.
        val formatter = bySkeleton.getOrPut(skeleton) {
            val calendar = GregorianCalendar(TimeZone.getTimeZone("UTC"), locale).apply {
                gregorianChange = Date(Long.MIN_VALUE)
            }
            DateFormat.getInstanceForSkeleton(calendar, skeleton, locale).apply { this.calendar = calendar }
        }
        return formatter.format(Date(millis))
    }
}

internal fun monthYearLabel(month: YearMonth, locale: Locale): String =
    DisplayFormats.format("yMMMM", locale, TimeUnit.DAYS.toMillis(month.atDay(1).toEpochDay()))

internal fun monthDayLabel(date: LocalDate, weekday: Boolean, locale: Locale): String =
    DisplayFormats.format(if (weekday) "MMMMEEEEd" else "MMMd", locale, TimeUnit.DAYS.toMillis(date.toEpochDay()))

internal fun clockLabel(time: LocalTime, use24Hour: Boolean, locale: Locale): String =
    DisplayFormats.format(if (use24Hour) "Hm" else "hm", locale, TimeUnit.SECONDS.toMillis(time.toSecondOfDay().toLong()))

internal fun reminderLabel(value: String, use24Hour: Boolean, locale: Locale): String = try {
    clockLabel(LocalTime.parse(value), use24Hour, locale)
} catch (_: DateTimeParseException) {
    value
}

internal fun serverDayLabel(value: String, style: FormatStyle, locale: Locale): String = try {
    dayLabel(LocalDate.parse(value), style, locale)
} catch (_: DateTimeParseException) {
    value
}

internal fun timestampLabel(local: ZonedDateTime, use24Hour: Boolean, locale: Locale): String {
    val day = dayLabel(local.toLocalDate(), FormatStyle.MEDIUM, locale)
    return "$day · ${clockLabel(local.toLocalTime(), use24Hour, locale)}"
}
