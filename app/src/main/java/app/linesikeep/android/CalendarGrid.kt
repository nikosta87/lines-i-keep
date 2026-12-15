package app.linesikeep.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.FormatStyle
import java.time.format.TextStyle

internal data class CalendarMarkers(
    val counts: Map<LocalDate, Int>,
    val moods: Map<LocalDate, List<Mood?>>,
    val colorsEnabled: Boolean,
)

/** Use one width for the whole week. TalkBack always gets the full weekday, even in narrow columns. */
@Composable
internal fun WeekdayRow(
    week: List<LocalDate>, modifier: Modifier = Modifier, gap: Dp = 0.dp,
    item: @Composable RowScope.(date: LocalDate, label: String, fullName: String) -> Unit,
) {
    val locale = appLocale()
    val style = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val labels = remember(week, locale) { week.map { shortWeekday(it, locale) } }
    val widest = remember(labels, style, measurer) { labels.maxOf { measurer.measure(it, style).size.width } }
    val spacing = with(LocalDensity.current) { gap.roundToPx() }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val narrow = widest * week.size + spacing * (week.size - 1) > constraints.maxWidth
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            week.forEachIndexed { index, date ->
                val weekday = date.dayOfWeek
                val label = if (narrow) weekday.getDisplayName(TextStyle.NARROW_STANDALONE, locale) else labels[index]
                item(date, label, weekday.getDisplayName(TextStyle.FULL_STANDALONE, locale))
            }
        }
    }
}

@Composable
internal fun CalendarGrid(
    selected: LocalDate, today: LocalDate, weekStart: Int, preferredDay: Int, markers: CalendarMarkers,
    compact: Boolean, select: (LocalDate) -> Unit, chooseMonth: (YearMonth) -> Unit, short: Boolean,
    split: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val current = calendarPage(selected, weekStart, compact)
    val last = calendarPage(lastCalendarDay, weekStart, compact)
    val currentSelection by rememberUpdatedState(selected)
    val preferred by rememberUpdatedState(preferredDay)
    val onSelect by rememberUpdatedState(select)
    val onMonth by rememberUpdatedState(chooseMonth)
    val first = selected.startOfJournalWeek(weekStart)
    val week = remember(first) { List(7) { first.plusDays(it.toLong()) } }
    val scale = LocalDensity.current.fontScale
    val gutter = if (split) 0.dp else ((LocalJournalLayout.current.width - JournalLayout.MinTouch * 7) / 2).coerceIn(0.dp, 10.dp)
    WeekdayRow(week, Modifier.padding(horizontal = gutter, vertical = if (short) 6.dp else 10.dp)) { _, label, fullName ->
        Text(label, Modifier.weight(1f).clearAndSetSemantics { contentDescription = fullName },
            textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant)
    }
    // A chip, Today or a restored day owns the initial page. Only a completed swipe changes the date.
    key(compact, weekStart, current) {
        val pager = remember { PagerState(currentPage = current) { last + 1 } }
        LaunchedEffect(pager) {
            val page = snapshotFlow { pager.settledPage }.first { it != current }
            val date = dateOnCalendarPage(page, weekStart, compact, currentSelection, preferred)
            if (compact) onSelect(date) else onMonth(YearMonth.from(date))
        }
        val reveal = remember { BringIntoViewRequester() }
        LaunchedEffect(selected, split, scale) {
            // Let the constrained, scrollable grid measure before revealing a newly selected row.
            withFrameNanos { }
            reveal.bringIntoView()
        }
        HorizontalPager(pager, Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) { page ->
            val day = dateOnCalendarPage(page, weekStart, compact, selected, preferredDay)
            val month = YearMonth.from(day)
            val rows = remember(month, weekStart, compact, page) {
                calendarRows(month, weekStart, day.takeIf { compact })
            }
            val height = when {
                compact -> 59.dp
                rows.size == 6 -> if (short) JournalLayout.MinTouch else 53.dp
                short -> 52.dp
                else -> 59.dp
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = gutter).selectableGroup()) {
                rows.forEach { dates ->
                    Row(Modifier.fillMaxWidth()) {
                        dates.forEach { date ->
                            if (date == null) Spacer(Modifier.weight(1f))
                            else CalendarCell(date, day == date, today == date, !compact && date.monthValue != month.monthValue,
                                markers, Modifier.weight(1f).heightIn(min = height)
                                    .then(if (page == current && date == selected) Modifier.bringIntoViewRequester(reveal) else Modifier),
                                scale, select)
                        }
                    }
                }
            }
        }
    }
    if (!compact) {
        Spacer(Modifier.height(if (short) 1.dp else 6.dp))
        CalendarMonthStrip(selected, chooseMonth)
    }
}

@Composable
private fun CalendarCell(
    date: LocalDate, active: Boolean, today: Boolean, adjacent: Boolean, markers: CalendarMarkers,
    modifier: Modifier, scale: Float, select: (LocalDate) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val count = markers.counts[date] ?: 0
    val moods = markers.moods[date].orEmpty().takeIf { markers.colorsEnabled && count > 0 }.orEmpty()
    val ink = when {
        active -> colors.onPrimary
        today -> colors.primary
        adjacent -> lerp(colors.onSurfaceVariant, colors.surface, .22f)
        else -> colors.onSurface
    }
    val fullDate = dayLabel(date, FormatStyle.FULL, appLocale())
    val day = if (today) tr(R.string.calendar_today, fullDate) else fullDate
    val details = listOf(day, pluralStringResource(R.plurals.calendar_month_moments, count, count)) +
        moods.mapNotNull { it?.label }.distinct()
    val small = scale > 1.4f && LocalJournalLayout.current.width < 450.dp
    Box(modifier.selectable(active, role = Role.RadioButton) { select(date) }
        .semantics { contentDescription = details.joinToString(", ") }, contentAlignment = Alignment.Center) {
        Surface(modifier = Modifier.padding(horizontal = 1.dp).width(46.dp).heightIn(min = 46.dp),
            color = if (active) colors.primary else Color.Transparent, contentColor = ink,
            shape = if (active && !today) MaterialTheme.shapes.medium else CircleShape,
            border = if (today) BorderStroke(1.5.dp, if (active) colors.onPrimary else colors.primary) else null) {
            Column(Modifier.padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Spacer(Modifier.height(6.dp))
                Text(displayNumber(date.dayOfMonth, appLocale()), Modifier.clearAndSetSemantics {}, maxLines = 1,
                    style = if (active || today) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                    fontSize = if (small) 14.sp else 18.sp, lineHeight = if (small) 17.sp else 23.sp)
                Row(Modifier.height(7.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    repeat(count.coerceIn(0, 3)) { i ->
                        val mood = moods.getOrNull(i)
                        val dot = if (active || mood == null) ink else mood.calendarColor()
                        Box(Modifier.size(5.dp).background(dot, CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
internal fun Mood.calendarColor(): Color {
    val colors = MaterialTheme.colorScheme
    return colorValue?.let { Color(0xFF000000L or (it and 0xFFFFFFL)) } ?: when (face) {
        0 -> colors.error
        1 -> colors.secondary
        2 -> colors.outline
        3 -> colors.primary
        else -> colors.tertiary
    }
}
