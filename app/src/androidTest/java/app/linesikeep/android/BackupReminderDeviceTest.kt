package app.linesikeep.android

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class BackupReminderDeviceTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun reopen() = object : ContextWrapper(context) {
        override fun getFilesDir(): File = folder.root
    }
    private val device = BackupReceipt("local.lik", false, "local", null,
        scope = BackupScope(true, emptySet(), true))
    private val account = BackupReceipt("cloud.lik", true, "provider", JournivReport(2, 1, 0, 0),
        scope = BackupScope(false, setOf("private-journal"), true))

    private fun accountPlan(media: Boolean): JSONObject {
        val target = BackupTarget("target", "revision", "provider", BackupProviders.webDav,
            "https://backup.example/files/", "fixture", "alice")
        val selection = JournivSelection("alice", checkNotNull(account.scope).journals, media)
        return managedPlan(ArchiveKey(randomBytes(16), randomBytes(32)), target, false, selection, 7)
    }

    private fun dueAccount(): BackupStatus {
        val id = UUID.nameUUIDFromBytes("alice".encodeToByteArray())
        val history = EncryptedFile(File(folder.root, "backup-history-$id"), "lines-i-keep-backup-history")
        val past = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(15)
        history.write(BackupStatus().after(account, past).withReminder(true, past).json())
        return BackupPlan.reminderStatus(reopen(), "alice").also {
            assertTrue(it.reminderDue(System.currentTimeMillis()))
        }
    }

    @Test fun accountWorkerKeepsTheOriginalScopeAcrossNarrowerAndIncompleteCopies() {
        val plans = EncryptedFile(File(folder.root, "weekly-journiv-backup"), "lines-i-keep-backup-plan")
        val due = dueAccount()
        BackupPlan.snoozeReminder(reopen(), "alice", due)
        val snoozed = BackupPlan.reminderStatus(reopen(), "alice")
        val textPlan = accountPlan(media = false)
        plans.write(textPlan)
        val text = account.copy(report = JournivReport(2, 0, 0, 0), scope = checkNotNull(account.scope).copy(media = false))
        BackupPlan.record(reopen(), textPlan, true, text)
        val narrower = BackupPlan.reminderStatus(reopen(), "alice")
        assertTrue(narrower.last > due.last)
        assertEquals(text.scope, narrower.lastScope)
        assertEquals(snoozed.reminder, narrower.reminder)

        val fullPlan = accountPlan(media = true)
        plans.write(fullPlan)
        val staleOwner = JSONObject(fullPlan.toString()).put("owner", "bob")
        BackupPlan.record(reopen(), staleOwner, true, account)
        assertEquals(BackupStatus(), BackupPlan.reminderStatus(reopen(), "bob"))
        assertEquals(narrower, BackupPlan.reminderStatus(reopen(), "alice"))
        BackupPlan.record(reopen(), fullPlan, false)
        assertEquals(narrower.copy(failed = true), BackupPlan.reminderStatus(reopen(), "alice"))
        BackupPlan.record(reopen(), fullPlan, false, account.copy(report = JournivReport(2, 0, 1, 1)))
        assertEquals(narrower.copy(skipped = 1, linked = 1), BackupPlan.reminderStatus(reopen(), "alice"))

        BackupPlan.record(reopen(), fullPlan, true, account)
        val completed = BackupPlan.reminderStatus(reopen(), "alice")
        assertEquals(account.scope, completed.lastScope)
        assertEquals(BackupReminder(checkNotNull(account.scope), completed.last), completed.reminder)
        assertEquals("alice", completed.reminderOwner)
        assertFalse(completed.failed)
        assertEquals(0, completed.skipped + completed.linked)
        assertEquals(BackupStatus(), BackupPlan.reminderStatus(reopen(), null))
    }

    @Test fun latePartialAccountCopySuppressesTheReminderWithoutRecreatingTheStoppedPlan() {
        val due = dueAccount()
        val stopped = accountPlan(media = true)
        BackupPlan.record(reopen(), stopped, false, account.copy(report = JournivReport(2, 0, 1, 0)))
        val partial = BackupPlan.reminderStatus(reopen(), "alice")
        assertEquals(due.copy(skipped = 1), partial)
        assertFalse(partial.reminderDue(System.currentTimeMillis()))
        assertNull(BackupPlan.read(reopen(), true))
    }

    @Test fun encryptedAccountChoicesRejectStaleControlsAndNeverTouchTheDevice() {
        for (owner in listOf("alice", "bob")) assertTrue(BackupPlan.recordManual(reopen(), owner, account))
        val before = BackupPlan.reminderStatus(reopen(), "alice")
        assertThrows(IllegalStateException::class.java) { BackupPlan.setReminder(reopen(), "bob", before, true) }
        BackupPlan.setReminder(reopen(), "alice", before, true)
        val active = BackupPlan.reminderStatus(reopen(), "alice")
        assertNotNull(active.reminder)
        assertThrows(IllegalStateException::class.java) { BackupPlan.setReminder(reopen(), "alice", before, true) }
        assertNull(BackupPlan.reminderStatus(reopen(), "bob").reminder)
        assertNull(BackupPlan.reminderStatus(reopen(), null).reminder)
        assertFalse(BackupPlan.recordManual(reopen(), null, account))
        assertTrue(folder.root.listFiles().orEmpty().none { it.readText().contains("private-journal") })
        BackupPlan.setReminder(reopen(), "alice", active, false)
        assertNull(BackupPlan.reminderStatus(reopen(), "alice").reminder)
    }

    @Test fun snoozeSurvivesReopeningAndCompletedWorkCannotRecreateAStoppedPlan() {
        val history = EncryptedFile(File(folder.root, "backup-history-device"), "lines-i-keep-backup-history")
        val past = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(15)
        history.write(BackupStatus().after(device, past).json())
        BackupPlan.setReminder(reopen(), null, BackupPlan.reminderStatus(reopen(), null), true)
        val active = BackupPlan.reminderStatus(reopen(), null)
        BackupPlan.snoozeReminder(reopen(), null, active)
        val snoozed = checkNotNull(BackupPlan.reminderStatus(reopen(), null).reminder)
        assertTrue(snoozed.snoozeUntil > System.currentTimeMillis())
        assertThrows(IllegalStateException::class.java) { BackupPlan.snoozeReminder(reopen(), null, active) }
        val stopped = JSONObject().put("id", "stopped")
        BackupPlan.record(reopen(), stopped, true, device)
        val refreshed = checkNotNull(BackupPlan.reminderStatus(reopen(), null).reminder)
        assertTrue(refreshed.lastMatching > past)
        assertEquals(0L, refreshed.snoozeUntil)
        assertNull(BackupPlan.read(reopen()))
    }

    @Test fun unreadableHistoryIsNeverReplacedWithFallbackState() {
        val history = File(folder.root, "backup-history-device")
        history.writeText("interrupted")
        val status = BackupPlan.reminderStatus(reopen(), null)
        assertTrue(status.unavailable)
        assertFalse(BackupPlan.recordManual(reopen(), null, device))
        assertThrows(IllegalStateException::class.java) { BackupPlan.setReminder(reopen(), null, status, true) }
        assertEquals("interrupted", history.readText())
    }

    @Test fun workerHonorsTheOriginalPlanAndOnlyMatchingCopiesClearASnooze() {
        val past = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(15)
        val history = EncryptedFile(File(folder.root, "backup-history-device"), "lines-i-keep-backup-history")
        val status = BackupStatus().after(device, past).withReminder(true, past).snoozed(System.currentTimeMillis())
        history.write(status.json())
        val plan = JSONObject().put("id", "active")
        EncryptedFile(File(folder.root, "weekly-device-backup"), "lines-i-keep-backup-plan").write(plan)
        BackupPlan.record(reopen(), JSONObject().put("id", "old"), true, device)
        assertEquals(status, BackupPlan.reminderStatus(reopen(), null))
        val smaller = device.copy(scope = checkNotNull(device.scope).copy(drafts = false))
        BackupPlan.record(reopen(), plan, true, smaller)
        assertEquals(status.reminder, BackupPlan.reminderStatus(reopen(), null).reminder)
        BackupPlan.record(reopen(), plan, true, device)
        val updated = checkNotNull(BackupPlan.reminderStatus(reopen(), null).reminder)
        assertEquals(0L, updated.snoozeUntil)
        assertTrue(updated.lastMatching > past)
    }
}
