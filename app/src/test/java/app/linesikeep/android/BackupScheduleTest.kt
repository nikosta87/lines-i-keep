package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackupScheduleTest {
    @Test fun existingDeviceSchedulesStayLocalWithAnyLogin() {
        val old = JSONObject("""{"drafts":true,"id":"old","tree":"content://local"}""")
        assertNull(old.sourceSelection(false))
        assertTrue(old.appliesTo(false, "alice"))
        assertTrue(old.appliesTo(false, null))
        assertFalse(old.appliesTo(true, "alice"))
        assertThrows(IllegalArgumentException::class.java) { old.sourceSelection(true) }
    }

    @Test fun accountSelectionRequiresSeparateConsentAndTheRightAccount() {
        val choice = JournivSelection("alice", setOf("work", "travel"), true)
        val plan = BackupPlan.create(ArchiveKey(ByteArray(16), ByteArray(32)), false,
            null, BackupDav("https://example.org/backups/", "fixture", "fixture"), choice)
        val restored = JSONObject(plan.toString())
        assertEquals(choice, restored.sourceSelection(true))
        assertTrue(restored.appliesTo(true, "alice"))
        assertFalse(restored.appliesTo(true, null))
        assertFalse(restored.appliesTo(true, "bob"))
        assertFalse(restored.appliesTo(false, "alice"))
        assertThrows(IllegalArgumentException::class.java) { restored.sourceSelection(false) }
        restored.put("drafts", true)
        assertThrows(IllegalArgumentException::class.java) { restored.sourceSelection(true) }
        restored.put("drafts", false).put("journals", org.json.JSONArray())
        assertThrows(IllegalArgumentException::class.java) { restored.sourceSelection(true) }
    }

    @Test fun incompleteAndFailedRunsPreserveLastCompleteDestinationAndDate() {
        val file = BackupReceipt("diary.lik", false, "local", null)
        val ok = BackupStatus().after(file, 100)
        val incomplete = ok.after(BackupReceipt("partial.lik", true, "example.org", JournivReport(5, 1, 2, 1)), 200)
        assertEquals(100L, incomplete.last)
        assertEquals("local", incomplete.destination)
        assertFalse(incomplete.web)
        assertEquals(2, incomplete.skipped)
        assertEquals(1, incomplete.linked)
        assertEquals(incomplete, BackupStatus.read(JSONObject(incomplete.json().toString())))
        val failed = incomplete.after(null, 300)
        assertTrue(failed.failed)
        assertEquals(100L, failed.last)
        assertEquals("local", failed.destination)
        val complete = failed.after(BackupReceipt("full.lik", true, "example.org", JournivReport(4, 2, 0, 0)), 400)
        assertEquals(400L, complete.last)
        assertFalse(complete.failed)
        assertEquals(0, complete.skipped + complete.linked)
        assertTrue(complete.web)
    }
}
