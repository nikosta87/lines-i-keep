package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AccountInsightsTest {
    @Test fun timeSeriesRetainsTotalsAndEmptyDaysAcrossCalendarBoundaries() {
        val first = LocalDate.of(2024, 2, 1)
        val last = first.plusDays(29)
        val series = trendBuckets(mapOf(first to 3, first.plusDays(28) to 8, last.plusDays(1) to 99), first, last)
        assertEquals(first, series.first().first)
        assertEquals(last, series.last().last)
        assertEquals(11, series.sumOf { it.count })
        assertTrue(series.size <= 12)
        assertTrue(series.zipWithNext().all { (left, right) -> left.last.plusDays(1) == right.first })
        assertEquals(listOf(0,0,0), trendBuckets(emptyMap(), first, first.plusDays(2)).map { it.count })
    }

    @Test fun preferencePatchChangesOnlyEditedFieldsAndExplicitlyClearsTime() {
        val old = AccountPreferences.read(JSONObject("""{"theme":"dark","writing_goal_daily":500,"reminder_time":"08:45","push_notifications":true}"""))
        assertEquals(0, old.changes(old).length())
        val changed = old.copy(push = false, time = null).changes(old)
        assertEquals(2, changed.length())
        assertFalse(changed.getBoolean("push_notifications"))
        assertTrue(changed.has("reminder_time") && changed.isNull("reminder_time"))
        assertFalse(changed.has("theme"))
        assertFalse(changed.has("writing_goal_daily"))
        assertEquals(10000, old.copy(goal = "10000").changes(old).getInt("writing_goal_daily"))
        listOf("", "0", "10001", "3.5").forEach { value -> assertThrows(IllegalArgumentException::class.java) { old.copy(goal = value).changes(old) } }
    }
}
