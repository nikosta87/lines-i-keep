package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class BackupReminderTest {
    private val day = TimeUnit.DAYS.toMillis(1)
    private val start = 1_700_000_000_000L
    private val due = start + 14 * day
    private val required = BackupScope(false, setOf("work", "travel"), true)
    private val file = BackupReceipt("file.lik", true, "provider", JournivReport(4, 2, 0, 0), scope = required)
    private val first = BackupStatus().after(file, start)
    private val enabled = first.withReminder(true, start)

    @Test fun legacyPlansAndOrdinarySuccessfulCopiesNeverEnableRemindersImplicitly() {
        val legacy = BackupStatus.read(JSONObject().put("last", start).put("drafts", true))
        assertNull(legacy.lastScope)
        assertFalse(legacy.reminderDue(due))
        assertThrows(IllegalStateException::class.java) { legacy.withReminder(true, due) }
        assertFalse(first.reminderDue(due))
        assertFalse(enabled.withReminder(false, due).reminderDue(due))
        assertFalse(enabled.copy(last = due + 1).reminderDue(due))
        assertThrows(IllegalStateException::class.java) { first.withReminder(true, start - 1) }
    }

    @Test fun exactlyFourteenDaysAndSevenDaySnoozeSurviveReopening() {
        assertFalse(enabled.reminderDue(due - 1))
        assertTrue(enabled.reminderDue(due))
        val snoozed = enabled.snoozed(due)
        val reopened = BackupStatus.read(JSONObject(snoozed.json().toString()))
        assertEquals(snoozed, reopened)
        assertFalse(reopened.reminderDue(due + 7 * day - 1))
        assertTrue(reopened.reminderDue(due + 7 * day))
        assertThrows(IllegalStateException::class.java) { reopened.snoozed(due + day) }
        val broader = required.copy(journals = required.journals + "other")
        val refreshed = reopened.after(file.copy(scope = broader), due + 1)
        assertEquals(BackupReminder(required, due + 1), refreshed.reminder)
        assertFalse(refreshed.reminderDue(due + 7 * day))
    }

    @Test fun narrowerCopiesAdvanceOnlyGeneralHistoryAndErrorsRemainVisible() {
        for (smaller in listOf(required.copy(media = false), required.copy(journals = setOf("travel")))) {
            val result = enabled.after(file.copy(scope = smaller), due)
            assertEquals(due, result.last)
            assertEquals(smaller, result.lastScope)
            assertEquals(enabled.reminder, result.reminder)
            assertTrue(result.reminderDue(due))
        }
        val skipped = file.copy(report = JournivReport(3, 0, 1, 0))
        val linked = file.copy(report = JournivReport(3, 0, 0, 1))
        for (attempt in listOf(null, skipped, linked)) {
            val result = enabled.after(attempt, due)
            assertEquals(start, result.last)
            assertEquals(required, result.lastScope)
            assertEquals(enabled.reminder, result.reminder)
            assertFalse(result.reminderDue(due))
        }
        assertFalse(enabled.copy(unavailable = true).reminderDue(due))
    }

    @Test fun deviceDraftsAndAccountSelectionsAreDifferentScopes() {
        val device = BackupScope(false, emptySet(), true)
        val drafts = device.copy(drafts = true)
        assertTrue(drafts.covers(device))
        assertFalse(device.covers(drafts))
        assertFalse(required.covers(device))
        assertFalse(device.covers(required))
        assertThrows(IllegalArgumentException::class.java) { required.copy(drafts = true) }
        assertThrows(IllegalArgumentException::class.java) { required.copy(journals = setOf("")) }
    }
}
