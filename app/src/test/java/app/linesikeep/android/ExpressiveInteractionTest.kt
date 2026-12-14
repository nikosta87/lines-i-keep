package app.linesikeep.android

import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class ExpressiveInteractionTest {
    @Test fun toolbarPreservesFavoritesAndOffersEveryToolExactlyOnce() {
        for (first in FormatTool.entries) {
            val order = FormatUsage("${first.name},Quote").order
            for (context in ToolContext.entries) {
                val keys = contextualFormats(order, context)
                assertEquals(order.take(2), keys.take(2))
                assertEquals(order.size, keys.size)
                assertEquals(order.toSet(), keys.toSet())
                if (context == ToolContext.Plain) assertEquals(order, keys)
            }
        }
        val order = FormatTool.entries
        val selection = contextualFormats(order, ToolContext.Selection)
        assertEquals(listOf(FormatTool.Bold, FormatTool.Italic, FormatTool.Link, FormatTool.Strike), selection.take(4))
        val heading = contextualFormats(order, ToolContext.Heading)
        assertEquals(listOf(FormatTool.Heading1, FormatTool.Heading2, FormatTool.Heading3, FormatTool.Paragraph), heading.drop(2).take(4))
    }

    @Test fun linkAndSelectionTakePrecedenceOverTheirContainingBlock() {
        assertEquals(ToolContext.Link, toolContext(true, true, true, true, false))
        assertEquals(ToolContext.Selection, toolContext(false, true, true, true, false))
        assertEquals(ToolContext.Checklist, toolContext(false, false, true, true, false))
        assertEquals(ToolContext.List, toolContext(false, false, false, true, false))
        assertEquals(ToolContext.Heading, toolContext(false, false, false, false, true))
        assertEquals(ToolContext.Plain, toolContext(false, false, false, false, false))
    }

    @Test fun compactCalendarMatchesFullGridAcrossYearAndLeapBoundaries() {
        for (start in 0..6) for (offset in 0L..48L) {
            val month = YearMonth.of(2023, 12).plusMonths(offset)
            val rows = calendarRows(month, start, null)
            assertTrue(rows.all { it.size == 7 })
            assertEquals((1..month.lengthOfMonth()).map(month::atDay), rows.flatten().filterNotNull().filter { YearMonth.from(it) == month })
            for (date in rows.flatten().filterNotNull()) {
                val week = calendarRows(month, start, date).single()
                assertEquals(rows.single { date in it }, week)
                assertEquals(date.dayOfWeek.value - 1, (week.indexOf(date) + start) % 7)
            }
        }
    }

    @Test fun panelsNeedEnoughWidthHeightAndTextSpace() {
        assertTrue(JournalLayout(840.dp, 600.dp).supportsPanes(1f))
        assertFalse(JournalLayout(840.dp, 600.dp).supportsPanes(1.6f))
        assertFalse(JournalLayout(900.dp, 420.dp).supportsPanes(1f))
        assertFalse(JournalLayout(599.dp, 780.dp).supportsPanes(1f))
        assertTrue(JournalLayout(1440.dp, 810.dp).supportsPanes(2f))
    }

    @Test fun neverDelayCancellationOfBackgroundDelivery() {
        val local = EntryDraft(LocalDate.of(2026, 12, 12), "Title", "Text", "journal", null, null)
        assertTrue(local.canDeferRemoval())
        assertFalse(local.copy(importUnconfirmed = true).canDeferRemoval())
        assertFalse(local.copy(sendTicket = "scheduled").canDeferRemoval())
        SendStatus.entries.forEach { assertFalse(local.copy(sendStatus = it).canDeferRemoval()) }
    }
}
