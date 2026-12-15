package app.linesikeep.android

import android.provider.DocumentsContract.Document
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class SafBackupFilesTest {
    private val row = SafRecord(
        "content://example/tree/root/document/one", "Andere Sicherung.lik", ARCHIVE_MIME,
        Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_WRITE, 512L, 12345L, false,
    )

    @Test fun listAcceptsOtherDevicesAndMissingMetadataAndRespectsCapabilities() {
        val unknown = row.copy(size = null, modified = null, flags = 0)
        val item = checkNotNull(unknown.backup(writable = true))
        assertEquals("Andere Sicherung.lik", item.name)
        assertNull(item.size)
        assertNull(item.modified)
        assertFalse(item.canDelete)
        assertFalse(checkNotNull(row.copy(modified = null).backup(true)).canDelete)
        assertFalse(checkNotNull(row.backup(false)).canDelete)
        assertTrue(checkNotNull(row.backup(true)).canDelete)
        assertNull(row.copy(mime = Document.MIME_TYPE_DIR).backup(true))
        assertNull(row.copy(partial = true).backup(true))
        assertNull(row.copy(flags = Document.FLAG_VIRTUAL_DOCUMENT).backup(true))
        for (invalid in listOf("notes.txt", "../export.lik", "a\\b.lik", "a%2fb.lik", "a\u202eb.lik")) {
            assertNull(row.copy(name = invalid).backup(true))
        }
    }

    @Test fun documentIdsAreOpaqueAndCannotRedirectOutsideTheTree() {
        assertTrue(safeSafId("primary:Documents/Diaries/A copy.lik"))
        assertTrue(safeSafId("drive:opaque:7"))
        for (id in listOf("", "primary:../outside", "root/./bad", "one/../two", "file:///private", "content://other/id",
            "//remote/share", "root\\bad", "folder\u0000child", "root/%2e%2E/file", "..%2fother", "..%255Cother")) {
            assertFalse(id, safeSafId(id))
        }
    }

    @Test fun creationUsesTheNewIdentityAndTheActualNameAssignedByTheProvider() {
        val created = row.copy(size = 0L, name = "Copy (1).lik")
        val old = setOf("content://example/tree/root/document/older")
        assertEquals(created.name, listOf(created).createdBackup(created.uri, old).name)
        fun reject(uri: String, records: List<SafRecord>) {
            assertThrows(IOException::class.java) { records.createdBackup(uri, old) }
        }
        reject(old.single(), listOf(created.copy(uri = old.single())))
        reject("content://different/document/one", listOf(created))
        reject(created.uri, listOf(created, created))
        reject(created.uri, listOf(row))
        reject(created.uri, listOf(created.copy(flags = 0)))
        reject(created.uri, listOf(created.copy(name = "unrelated.txt")))
    }

    @Test fun replacedMovedOrRenamedFilesAreNeverOpenedOrDeleted() {
        val approved = checkNotNull(row.backup(true))
        val current = listOf(approved)
        assertEquals(approved, current.currentSafItem(approved, deleting = true))
        for (changed in listOf(approved.copy(id = "another"), approved.copy(name = "renamed.lik"),
            approved.copy(size = null), approved.copy(modified = 42L))) {
            for (deleting in listOf(true, false)) {
                assertThrows(IOException::class.java) { listOf(changed).currentSafItem(approved, deleting) }
            }
        }
        val readOnly = approved.copy(canDelete = false)
        assertEquals(readOnly, listOf(readOnly).currentSafItem(approved, deleting = false))
        assertThrows(IOException::class.java) { listOf(readOnly).currentSafItem(approved, deleting = true) }
        assertThrows(IOException::class.java) { current.currentSafItem(readOnly, deleting = true) }
        assertThrows(IOException::class.java) { (current + current).currentSafItem(approved, deleting = true) }
    }
}
