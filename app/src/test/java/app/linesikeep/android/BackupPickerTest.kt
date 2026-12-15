package app.linesikeep.android

import org.junit.Assert.*
import org.junit.Test

class BackupPickerTest {
    private val selection = JournivSelection("first", setOf("journal"), false)
    private val request = BackupRequest.Archive(FileTask.Account, "test-password", false, selection)
    private fun pending() = PendingBackupRequest("current", 4, "first", request, 100L)

    @Test fun onlyTheReturningLauncherCanResumeTheOriginalChoicesOnce() {
        val saved = pending()
        assertNull(saved.consume("old", 4, "first", 80L))
        assertSame(request, saved.consume("current", 4, "first", 90L))
        assertNull(saved.consume("current", 4, "first", 95L))
        assertFalse(request.toString().contains(request.password))
    }

    @Test fun changingWorkspaceAccountOrExceedingTheDeadlineInvalidatesTheRequest() {
        for ((workspace, owner, now) in listOf(
            Triple(5, "first", 90L), Triple(4, "other", 90L), Triple(4, null, 90L), Triple(4, "first", 100L),
        )) {
            val saved = pending()
            assertNull(saved.consume("current", workspace, owner, now))
            assertNull(saved.consume("current", 4, "first", 90L))
        }
    }

    @Test fun downloadRejectsAReplacedOrDifferentDestination() {
        val item = BackupItem("id", "example.lik", 16L, 123L)
        val saved = BackupRequest.Download("folder", "initial", item)
        assertNull(saved.forTarget("folder", "edited"))
        assertNull(saved.forTarget("another", "initial"))
        assertSame(item, saved.forTarget("folder", "initial"))
    }
}
