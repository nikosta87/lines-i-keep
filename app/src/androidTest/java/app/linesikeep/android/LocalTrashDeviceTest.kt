package app.linesikeep.android

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.Base64
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LocalTrashDeviceTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext.also { appResources = it.resources }
    private val date = LocalDate.parse("2026-10-25")
    private val draft = EntryDraft(date, "", "Unfinished edit", "personal", "good", null)
    private val pixels = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
    )
    private fun photo() = PickedPhoto(UUID.randomUUID().toString(), "tiny.png", "image/png")
    private fun File.file(pick: PickedPhoto) = File(this, "photos/${pick.id}")
    private fun open(root: File) = JournalData(object : ContextWrapper(context) {
        override fun getFilesDir(): File = root
    })

    private suspend fun JournalData.entry(root: File, vararg photos: PickedPhoto): Moment {
        val initial = load()
        val rich = RichDocument(buildList {
            add(DeltaRun("Autumn light", """{"bold":true}"""))
            for (pick in photos) {
                root.file(pick).parentFile?.mkdirs()
                PrivateMedia.write(root.file(pick), pixels.inputStream())
                add(DeltaRun(EMBED_MARKER.toString(), embed = JSONObject().put("image", pick.id).toString()))
            }
        })
        return save(initial, null, date, "Window", rich.plain, "personal", "good", null, rich,
            "2026-10-25T01:15:00Z", loggedZone = "Europe/Berlin", devicePhotos = photos.map { JournalPhoto.local(it) })
    }

    @Test fun moveReopenAndUndoKeepThePinnedMomentAndItsInlinePhotoIntact() = runBlocking {
        val root = folder.newFolder()
        val device = open(root)
        val pick = photo()
        val entry = device.entry(root, pick)
        val pinned = device.setPinned(device.load(), entry, true)
        val item = device.moveToTrash(pinned)
        assertTrue(item.removedAt > 0)
        assertEquals(pinned, item.moment)
        val fresh = open(root)
        assertTrue(fresh.load().moments.isEmpty())
        assertEquals(listOf(item), fresh.trash())
        fresh.forgetPhoto(pick)
        assertArrayEquals(pixels, PrivateMedia.open(root.file(pick)).use { it.readBytes() })
        fresh.restoreTrash(item)
        val reopened = open(root)
        assertTrue(reopened.trash().isEmpty())
        val restored = reopened.load().moments.single()
        assertEquals(pinned, restored)
        assertEquals(pick.id, restored.rich?.runs?.last()?.mediaSource())
        assertEquals(pick, restored.photos.single().local)
        assertArrayEquals(pixels, PrivateMedia.open(root.file(pick)).use { it.readBytes() })
    }

    @Test fun olderBackupCannotRestoreTheTrashedMomentOrItsEditAndNewBackupsOmitBoth() = runBlocking {
        val root = folder.newFolder()
        val device = open(root)
        val original = device.entry(root, photo())
        device.keepDraft(draft.copy(savedMoment = original))
        val password = "Disposable archive"
        val key = ArchiveKey.derive(password)
        suspend fun archive() = ByteArrayOutputStream().also { device.backup(key, true, it) }.toByteArray()
        val older = archive()
        device.discardDraft(draft.draftId)
        val item = device.moveToTrash(original)
        repeat(2) {
            val fresh = open(root)
            val preview = fresh.previewBackup(older.inputStream(), password)
            assertEquals(RestoreCount(0, 0, 2), preview.count)
            assertEquals(preview.count, fresh.restoreBackup(older.inputStream(), password, preview))
            assertTrue(fresh.load().moments.isEmpty())
            assertNull(fresh.savedDraft(draft.draftId))
            assertEquals(listOf(item), fresh.trash())
        }
        val contents = DiaryArchive.read(archive().inputStream(), password, folder.newFolder())
        assertFalse(contents.has("trash"))
        assertEquals(0, contents.getJSONArray("moments").length())
        assertTrue(DiaryArchive.mediaIds(contents).isEmpty())
        assertTrue(DraftShelf.decode(contents.getJSONObject("shelf"), null).saved.isEmpty())
    }

    @Test fun staleMovesAndOldUndoOrPurgeRequestsCannotAffectANewerRevision() = runBlocking {
        val root = folder.newFolder()
        val device = open(root)
        val before = device.entry(root)
        val other = open(root)
        val newer = other.save(other.load(), before, date, "Revised", "Changed", "personal", null, null, null, null)
        assertTrue(runCatching { device.moveToTrash(before) }.exceptionOrNull() is IllegalStateException)
        assertEquals(newer, device.load().moments.single())
        val first = device.moveToTrash(newer)
        other.restoreTrash(first)
        val second = other.moveToTrash(newer)
        assertNotEquals(first.id, second.id)
        assertTrue(runCatching { device.restoreTrash(first) }.exceptionOrNull() is IllegalStateException)
        assertTrue(runCatching { device.purgeTrash(first) }.exceptionOrNull() is IllegalStateException)
        assertTrue(open(root).load().moments.isEmpty())
        assertEquals(listOf(second), open(root).trash())
    }

    @Test fun savedRecoveryAndVoiceEditsBlockTheMoveUntilResolved() = runBlocking {
        val root = folder.newFolder()
        val device = open(root)
        val original = device.entry(root)
        val edit = draft.copy(savedMoment = original)
        for (recovery in listOf(false, true)) {
            device.keepDraft(edit, recovery)
            assertTrue(runCatching { open(root).moveToTrash(original) }.exceptionOrNull() is TrashEditConflict)
            assertEquals(edit.body, device.restoreDrafts { _, _, _ -> }.single().body)
            device.discardDraft(edit.draftId)
        }
        val voice = device.beginVoice(edit, changed = false)
        try {
            assertTrue(runCatching { device.moveToTrash(original) }.exceptionOrNull() is TrashEditConflict)
        } finally {
            device.releaseVoice(voice, discard = true)
        }
        assertEquals(original, device.load().moments.single())
        val item = device.moveToTrash(original)
        assertTrue(runCatching { device.keepDraft(edit) }.exceptionOrNull() is TrashEditConflict)
        assertNull(device.savedDraft(edit.draftId))
        assertEquals(listOf(item), open(root).trash())
    }

    @Test fun purgeDropsOnlyThePhotoWithoutAnotherOwner() = runBlocking {
        val root = folder.newFolder()
        val device = open(root)
        val shared = photo()
        val exclusive = photo()
        val entry = device.entry(root, shared, exclusive)
        device.keepDraft(draft.copy(picks = listOf(shared)))
        val item = device.moveToTrash(entry)
        open(root).purgeTrash(item)
        val fresh = open(root)
        assertTrue(fresh.load().moments.isEmpty())
        assertTrue(fresh.trash().isEmpty())
        assertFalse(root.file(exclusive).exists())
        assertEquals(shared, fresh.savedDraft(draft.draftId)?.picks?.single())
        assertArrayEquals(pixels, PrivateMedia.open(root.file(shared)).use { it.readBytes() })
    }

    @Test fun anUnfinishedTransferBlocksTheMoveAndACompletedReceiptSurvivesRestore() = runBlocking {
        val root = folder.newFolder()
        val device = open(root)
        val entry = device.entry(root)
        EncryptedFile(File(root, "server-session"), "journiv-server-session").write(
            JSONObject().put("server", "https://example.test").put("owner", "test").put("refresh", "fixture")
        )
        val account = open(root).also { it.restoreIdentity() }
        account.storeTransfer(JSONObject().put(entry.id, JSONObject().put("draft", account.encodeDraft(draft))))
        assertTrue(runCatching { device.moveToTrash(entry) }.exceptionOrNull() is TrashTransferConflict)
        account.storeTransfer(JSONObject().put(entry.id, JSONObject().put("remote", "confirmed")))
        assertTrue(runCatching { account.moveToTrash(entry) }.exceptionOrNull() is IllegalStateException)
        val item = device.moveToTrash(entry)
        assertTrue(runCatching { account.trash() }.exceptionOrNull() is IllegalStateException)
        assertTrue(runCatching { account.restoreTrash(item) }.exceptionOrNull() is IllegalStateException)
        assertTrue(runCatching { account.purgeTrash(item) }.exceptionOrNull() is IllegalStateException)
        device.restoreTrash(item)
        assertEquals(entry, open(root).load().moments.single())
        assertEquals("confirmed", account.transferHistory().getJSONObject(entry.id).getString("remote"))
        assertNull(DiaryTransfer(account).offer("demo@example.test"))
    }
}
