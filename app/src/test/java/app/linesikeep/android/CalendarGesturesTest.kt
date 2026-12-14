package app.linesikeep.android

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CalendarGesturesTest {
    @Test fun dayPagesRemainConsecutiveThroughLeapDaysAndNewYear() {
        assertEquals(0, firstCalendarDay.dayPage)
        for (day in listOf(firstCalendarDay, LocalDate.of(2028, 2, 28), LocalDate.of(2028, 2, 29),
            LocalDate.of(2026, 12, 31), lastCalendarDay.minusDays(1))) {
            assertEquals(day.plusDays(1), dateOnDayPage(day.dayPage + 1))
            assertEquals(day, dateOnDayPage(day.plusDays(1).dayPage - 1))
        }
    }

    @Test fun shortDragsAndVelocityInTheOppositeDirectionDoNotChangeMode() {
        assertFalse(commitCalendarPull(10f, 900f))
        assertFalse(commitCalendarPull(30f, -900f))
        assertFalse(commitCalendarPull(35f, 0f))
        assertTrue(commitCalendarPull(22f, 600f))
        assertTrue(commitCalendarPull(36f, 0f))
    }

    @Test fun monthFoldsBeforeListScrollAndReversingCancelsThePull() = runBlocking {
        var count = 0
        val pull = CalendarPull(false, Density(2f), true) { count++ }
        val drag = NestedScrollSource.UserInput
        assertEquals(Offset(0f, -84f), pull.onPreScroll(Offset(51f, -84f), drag))
        assertEquals(Offset(0f, 84f), pull.onPreScroll(Offset(0f, 100f), drag))
        pull.onPreFling(Velocity.Zero)
        assertEquals(0, count)
        pull.onPreScroll(Offset(0f, -84f), drag)
        assertEquals(Velocity(0f, -125f), pull.onPreFling(Velocity(700f, -125f)))
        assertEquals(1, count)
        assertEquals(0f, pull.offset, 0f)
    }

    @Test fun weekOnlyExpandsAfterListReachesTopOnDirectDownwardDrag() = runBlocking {
        var expanded = false
        val pull = CalendarPull(true, Density(1f), true) { expanded = true }
        val delta = Offset(0f, 60f)
        assertEquals(Offset.Zero, pull.onPreScroll(delta, NestedScrollSource.UserInput))
        assertEquals(Offset.Zero, pull.onPostScroll(delta, Offset.Zero, NestedScrollSource.UserInput))
        assertEquals(Offset.Zero, pull.onPostScroll(Offset.Zero, delta, NestedScrollSource.SideEffect))
        pull.onPreFling(Velocity(0f, 1200f))
        assertFalse(expanded)
        assertEquals(delta, pull.onPostScroll(Offset(0f, 13f), delta, NestedScrollSource.UserInput))
        pull.onPreFling(Velocity.Zero)
        assertTrue(expanded)
    }
}
