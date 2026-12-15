package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream

class ManagedBackupsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun cancelledUploadStopsBeforeWritingTheNextChunk() {
        val staged = folder.newFile().apply { writeBytes(ByteArray(130 * 1024)) }
        val sink = ByteArrayOutputStream()
        assertThrows(IllegalStateException::class.java) {
            staged.copyBackupTo(sink) { check(sink.size() == 0) }
        }
        assertEquals(64 * 1024, sink.size())
    }

    @Test fun readOnlyFolderStillAllowsBrowsingButCannotBecomeAPlanDestination() {
        val source = BackupTarget("target", "v1", "Shared", BackupProviders.nextcloud, url, "me", null,
            FolderAccess(false, false))
        assertTrue(BackupCapability.LIST in source.capabilities)
        assertTrue(BackupCapability.READ in source.capabilities)
        assertFalse(BackupCapability.DELETE in source.capabilities)
        assertThrows(IllegalArgumentException::class.java) { managedPlan(key, source, false, null, 0) }
    }

    private val url = "https://example.test/cloud/remote.php/dav/files/me/Diary/"
    private val account = JournivSelection("first", setOf("journal"), true)
    private val key = ArchiveKey(ByteArray(16), ByteArray(32))
    private fun target(owner: String? = null) =
        BackupTarget("chosen", "version", "Diary", BackupProviders.nextcloud, url, "me", owner)

    @Test fun allSupportedIntervalsRoundTripWithoutCopyingCredentialsIntoPlans() {
        assertEquals(7, JSONObject().intervalDays())
        for (days in listOf(0, 1, 7, 30)) {
            val plan = managedPlan(key, target(), false, account, days)
            val stored = JSONObject(plan.toString())
            assertEquals(days, stored.intervalDays())
            assertEquals(account, stored.sourceSelection(true))
            assertEquals("chosen", stored.getString("target"))
            assertArrayEquals(key.secret, stored.planKey().secret)
            for (field in listOf("password", "dav", "user", "tree", "url")) assertFalse(stored.has(field))
            assertFalse(stored.toString().contains("example.test"))
        }
        assertThrows(IllegalArgumentException::class.java) { managedPlan(key, target(), false, null, -1) }
        assertThrows(IllegalArgumentException::class.java) { JSONObject().put("days", 2).intervalDays() }
    }

    @Test fun migratedPrivateDestinationCannotBeReusedAcrossAccountsOrByDevicePlan() {
        val private = target(account.owner)
        assertFalse(private.accepts(null))
        assertTrue(private.accepts(account.owner))
        assertFalse(private.accepts("second"))
        assertThrows(IllegalArgumentException::class.java) { managedPlan(key, private, false, null, 0) }
        assertThrows(IllegalArgumentException::class.java) {
            managedPlan(key, private, false, account.copy(owner = "second"), 1)
        }
        assertThrows(IllegalArgumentException::class.java) { managedPlan(key, private, true, account, 7) }
        assertTrue(managedPlan(key, target(), true, null, 0).getBoolean("drafts"))
    }

    @Test fun changingTheEndpointOrLoginRequiresFreshCredentials() {
        val previous = BackupDav(url, "me", "old").settings()
        fun edit(folder: String, user: String, password: String = "") =
            TargetInput(BackupProviders.nextcloud, "Home", folder, user, password, "https://example.test/cloud").settings(previous)
        assertEquals("old", edit(url, "me").getString("password"))
        assertEquals("new", edit(url, "me", "new").getString("password"))
        assertEquals("old", previous.getString("password"))
        for (other in listOf(url + "different/", url.replace(".test", ".org"), url.replace("test/", "test:8443/"))) {
            assertThrows(IllegalArgumentException::class.java) { edit(other, "me") }
        }
        assertThrows(IllegalArgumentException::class.java) { edit(url, "another") }
        assertThrows(IllegalArgumentException::class.java) { edit("http://example.test", "me", "manual") }
        assertThrows(IllegalArgumentException::class.java) { edit("https://user:pw@example.test", "me", "manual") }
    }

    @Test fun explicitNewPasswordCannotGoToACustomFolderOnTheWrongInstallation() {
        for (different in listOf("https://other.example/cloud", "https://example.test:8443/cloud",
            "https://example.test/other", "https://example.test/cloudish")) {
            assertThrows(IllegalArgumentException::class.java) {
                TargetInput(BackupProviders.nextcloud, "Cloud", url, "me", "new", different).settings(null)
            }
        }
        assertTrue(nextcloudFolderMatches("https://example.test/cloud", url))
        assertTrue(nextcloudFolderMatches("https://example.test/cloud/", url + "My backups/"))
        assertFalse(nextcloudFolderMatches("https://example.test/cloud", url + "../escape"))
    }

    @Test fun registryKeepsStableUniqueIdsWithoutAssumingFutureProvidersCanWrite() {
        val all = BackupProviders.all
        assertEquals(all.size, all.map { it.id }.distinct().size)
        all.forEach { assertSame(it, BackupProviders.find(it.id)) }
        val readOnly = BackupProvider("read-only", 0, 0, BackupSetup.Folder, false,
            setOf(BackupCapability.READ, BackupCapability.LIST)) { _, _ -> error("Never opened") }
        val source = BackupTarget("target", "v1", "Archive", readOnly, "folder", "", null)
        assertThrows(IllegalArgumentException::class.java) { managedPlan(key, source, false, null, 0) }
    }
}
