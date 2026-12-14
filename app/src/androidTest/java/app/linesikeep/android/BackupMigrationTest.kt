package app.linesikeep.android

import android.content.ContextWrapper
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class BackupMigrationTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun reopen() = object : ContextWrapper(context) {
        override fun getFilesDir(): File = folder.root
    }
    private fun config(account: Boolean = false) = EncryptedFile(File(folder.root,
        if (account) "weekly-journiv-backup" else "weekly-device-backup"), "lines-i-keep-backup-plan")
    private val key = ArchiveKey(randomBytes(16), randomBytes(32))
    private val dav = BackupDav("https://cloud.example/nextcloud/remote.php/dav/files/name/diary/", "name", "test-credential")
    private val selection = JournivSelection("first", setOf("private"), false)

    @Test fun interruptedMigrationKeepsTheOriginalScheduleAndReusesTheEncryptedRecord() {
        val old = BackupPlan.create(key, true, null, dav).put("last", 42L)
        config().write(old)
        val adopted = BackupTargets.adopt(reopen(), old)
        val plan = checkNotNull(BackupPlan.migrate(reopen(), false))
        assertEquals(old.getString("id"), plan.getString("id"))
        assertEquals(adopted.id, plan.getString("target"))
        assertFalse(plan.has("dav"))
        assertTrue(BackupStatus.read(plan).web)
        assertTrue(plan.getBoolean("drafts"))
        assertArrayEquals(key.secret, plan.planKey().secret)
        assertEquals(7, plan.intervalDays())
        assertEquals(42L, plan.getLong("last"))
        assertEquals(plan.toString(), BackupPlan.migrate(reopen(), false).toString())
        assertFalse(File(folder.root, "backup-destinations").readText().contains("test-credential"))
        val target = BackupTargets.list(reopen(), null).single()
        assertSame(BackupProviders.nextcloud, target.provider)
        assertThrows(IllegalStateException::class.java) { BackupTargets.remove(reopen(), target) }
        config().clear()
        assertEquals(target.id, BackupTargets.list(reopen(), null).single().id)
        BackupTargets.remove(reopen(), target)
        assertTrue(BackupTargets.list(reopen(), null).isEmpty())
    }

    @Test fun matchingPlansShareOneDestinationButDifferentCredentialsStaySeparate() {
        config().write(BackupPlan.create(key, false, null, dav))
        val local = checkNotNull(BackupPlan.migrate(reopen(), false))
        config(true).write(BackupPlan.create(key, false, null, dav, selection))
        val shared = checkNotNull(BackupPlan.migrate(reopen(), true))
        assertEquals(local.getString("target"), shared.getString("target"))
        assertEquals(selection, shared.sourceSelection(true))
        val other = BackupDav(dav.folder, dav.user, "different")
        config(true).write(BackupPlan.create(key, false, null, other, selection))
        val account = checkNotNull(BackupPlan.migrate(reopen(), true))
        assertNotEquals(local.getString("target"), account.getString("target"))
        assertEquals(2, BackupTargets.list(reopen(), "first").size)
        assertEquals(1, BackupTargets.list(reopen(), "other").size)
        assertEquals(1, BackupTargets.list(reopen(), null).size)
    }

    @Test fun deletingAnUnusedTargetKeepsAnyOtherPlanAdoptedDuringTheReferenceCheck() {
        val unused = BackupTargets.adopt(reopen(), BackupPlan.create(key, false, null, dav))
        val other = BackupDav(dav.folder, dav.user, "other")
        config(true).write(BackupPlan.create(key, false, null, other, selection))
        BackupTargets.remove(reopen(), unused)
        val remaining = BackupTargets.list(reopen(), "first").single()
        assertEquals(remaining.id, checkNotNull(config(true).read()).getString("target"))
        assertNotEquals(unused.id, remaining.id)
    }

    @Test fun folderAndDamagedCatalogNeverDiscardExistingGrantsOrSchedule() {
        val uri = "content://example.test/tree/local".toUri()
        val previous = BackupPlan.create(key, false, uri, null)
        config().write(previous)
        val file = File(folder.root, "backup-destinations")
        file.writeText("interrupted")
        assertTrue(runCatching { BackupPlan.migrate(reopen(), false) }.isFailure)
        assertEquals(previous.toString(), config().read().toString())
        assertTrue(file.delete())
        val migrated = checkNotNull(BackupPlan.migrate(reopen(), false))
        assertFalse(migrated.has("tree"))
        assertTrue(BackupTargets.usesTree(reopen(), uri))
        assertEquals(uri.toString(), BackupTargets.forPlan(reopen(), migrated).folder)
    }
}
