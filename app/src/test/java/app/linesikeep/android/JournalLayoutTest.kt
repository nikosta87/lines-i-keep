package app.linesikeep.android

import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

class JournalLayoutTest {
    @Test fun editorKeepsDateAndActionsWithinReachWhenTextGrows() {
        assertEquals(EntryBarLayout.Full, EntryBarLayout.forWindow(412.dp, 1f))
        assertEquals(EntryBarLayout.SaveLabel, EntryBarLayout.forWindow(360.dp, 1f))
        assertEquals(EntryBarLayout.Icons, EntryBarLayout.forWindow(320.dp, 1f))
        assertEquals(EntryBarLayout.Icons, EntryBarLayout.forWindow(412.dp, 1.6f))
        assertEquals(EntryBarLayout.Full, EntryBarLayout.forWindow(840.dp, 2f))
    }

    @Test fun smallWindowsKeepRoomForTheLastActionAndForReading() {
        val narrow = JournalLayout(320.dp, 640.dp)
        assertEquals(12.dp, narrow.margin)
        assertFalse(narrow.mediumAction)
        assertEquals(88.dp, narrow.actionClearance)
        val phone = JournalLayout(412.dp, 780.dp)
        assertFalse(phone.rail)
        assertTrue(phone.mediumAction)
        assertEquals(112.dp, phone.actionClearance)
        assertFalse(JournalLayout(900.dp, 400.dp).rail)
    }

    @Test fun railReservesTheActionSlotOnlyWhenTheresEnoughHeight() {
        val short = JournalLayout(620.dp, 500.dp)
        assertTrue(short.rail)
        assertFalse(short.railAction)
        assertEquals(88.dp, short.actionClearance)
        val tablet = JournalLayout(840.dp, 600.dp)
        assertTrue(tablet.railAction)
        assertTrue(tablet.largeAction)
        assertEquals(JournalLayout.PageEnd, tablet.actionClearance)
    }
}
