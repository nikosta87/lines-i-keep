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
import java.io.*
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipInputStream

@RunWith(AndroidJUnit4::class)
class BackupDeviceTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext.also { appResources = it.resources }
    private fun storage(root: File) = object : ContextWrapper(context) {
        override fun getFilesDir(): File = root
    }
    private val date = LocalDate.parse("2026-10-25")
    private val password = "Backup für Tests 🖋"
    private val media = PickedPhoto(UUID.randomUUID().toString(), "secret.jpg", "image/jpeg")
    private val draft = EntryDraft(date, "", "Private draft", "personal", "good", null)

    @Test fun mergeAcrossIsolatedStoresVerifiesMediaDraftsFormattingAndSurvivesReopening() = runBlocking {
        val from = folder.newFolder()
        val to = folder.newFolder()
        val source = JournalData(storage(from))
        val target = JournalData(storage(to))
        val journal = source.newJournal("Travel", "✈")
        val photo = File(File(from, "photos").apply { mkdirs() }, media.id)
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("demo_coffee.jpg").use { it.readBytes() }
        photo.writeBytes(bytes)
        PrivateMedia.migrate(photo)
        assertFalse(photo.readBytes().contentEquals(bytes))
        assertNotNull(source.photoBitmap(null, null, media, 128))
        val rich = RichDocument(listOf(DeltaRun("Secret prose", """{"bold":true}""")))
        val original = source.save(source.load(), null, date, "Private title", rich.plain, journal.id, "good", null,
            rich, "2026-10-25T01:15:00Z", loggedZone = "Europe/Berlin", devicePhotos = listOf(JournalPhoto.local(media)))
        source.keepDraft(draft.copy(picks = listOf(media)))
        val existing = target.save(target.load(), null, date, "", "Existing", "personal", null, null, null, null)
        val other = draft.copy(draftId = UUID.randomUUID().toString(), body = "Existing draft")
        target.keepDraft(other)
        val key = ArchiveKey.derive(password)
        val out = ByteArrayOutputStream()
        source.backup(key, true, out)
        val encrypted = out.toByteArray()
        assertFalse(encrypted.decodeToString().contains("Private"))
        assertEquals(RestoreCount(1, 1, 0), target.restoreBackup(encrypted.inputStream(), password))
        // Recreate before opening the draft shelf, as after process death at the commit point.
        val fresh = JournalData(storage(to))
        val snapshot = fresh.load()
        assertEquals(setOf(original.id, existing.id), snapshot.moments.map { it.id }.toSet())
        val saved = snapshot.moments.first { it.id == original.id }
        assertEquals(journal, snapshot.journals.first { it.id == saved.journalId })
        assertEquals(rich, saved.rich)
        assertEquals("Europe/Berlin", saved.zone)
        assertEquals(original.time, saved.time)
        assertEquals(media, saved.photos.single().local)
        assertEquals(setOf(draft.body, other.body), fresh.restoreDrafts { _, _, _ -> }.map { it.body }.toSet())
        val copy = File(to, "photos/${media.id}")
        assertFalse(photo.readBytes().contentEquals(copy.readBytes()))
        assertArrayEquals(bytes, PrivateMedia.open(copy).use { it.readBytes() })
        assertEquals(RestoreCount(0, 0, 2), fresh.restoreBackup(encrypted.inputStream(), password))
        out.reset()
        source.backup(key, false, out)
        val clean = JournalData(storage(folder.newFolder()))
        assertEquals(RestoreCount(1, 0, 0), clean.restoreBackup(out.toByteArray().inputStream(), password))
        assertTrue(clean.restoreDrafts { _, _, _ -> }.isEmpty())
        out.reset()
        source.exportDiary(ExportFilter(media = true), DiaryFormat.Collection, out)
        ZipInputStream(out.toByteArray().inputStream()).use {
            assertEquals("media/${media.id}.jpg", it.nextEntry.name)
            assertArrayEquals(bytes, it.readBytes())
        }
        out.reset()
        saved.copy(body = "A page of text\n".repeat(300)).exportSingle(DiaryFormat.Pdf, out)
        assertTrue(out.toByteArray().take(4).toByteArray().decodeToString() == "%PDF")
    }

    @Test fun passwordCorruptionAbortedInputAndFailedCommitLeaveExistingDataUntouched() = runBlocking {
        val source = JournalData(storage(folder.newFolder()))
        val root = folder.newFolder()
        val target = JournalData(storage(root))
        target.save(target.load(), null, date, "", "Keep", "personal", null, null, null, null)
        target.keepDraft(draft)
        source.keepDraft(draft.copy(body = "Different", draftId = UUID.randomUUID().toString()))
        val out = ByteArrayOutputStream()
        source.backup(ArchiveKey.derive(password), true, out)
        val data = out.toByteArray()
        val before = File(root, "device-diary").readBytes()
        suspend fun reject(bytes: ByteArray, pass: String = password) {
            assertTrue(runCatching { target.restoreBackup(bytes.inputStream(), pass) }.isFailure)
            assertArrayEquals(before, File(root, "device-diary").readBytes())
            assertEquals(draft.body, target.restoreDrafts { _, _, _ -> }.single().body)
            assertFalse(root.list().orEmpty().any { it.startsWith("restore-") })
        }
        reject(data, "Wrong password")
        reject(data.copyOf(data.size - 1))
        reject(data.clone().apply { this[lastIndex] = (last() + 1).toByte() })
        val staging = folder.newFolder()
        val attachments = folder.newFolder()
        val row = source.encodeDraft(draft.copy(picks = listOf(media)))
        val archive = DiaryArchive.read(data.inputStream(), password, staging).put("shelf", DraftShelf(listOf(row), null).json())
        PrivateMedia.write(File(staging, media.id), ByteArray(300000).inputStream())
        val local = EncryptedFile(File(root, "device-diary"), "journiv-device-diary").read()!!
        val failure = runCatching {
            target.mergeArchive(local, DraftShelf(emptyList(), null), archive, staging, attachments) { throw IOException("disk full") }
        }
        assertTrue(failure.exceptionOrNull() is IOException)
        assertTrue(attachments.list().orEmpty().isEmpty())
        assertArrayEquals(before, File(root, "device-diary").readBytes())
    }

    @Test fun segmentedMediaDetectsTamperingAndSubstitutionAndPlanDoesNotStorePlaintext() {
        val file = folder.newFile(media.id)
        val bytes = randomBytes(650000)
        PrivateMedia.write(file, bytes.inputStream())
        assertArrayEquals(bytes, PrivateMedia.open(file).use { it.readBytes() })
        val other = folder.newFile(UUID.randomUUID().toString()).apply { writeBytes(file.readBytes()) }
        assertTrue(runCatching { PrivateMedia.open(other).use { it.readBytes() } }.isFailure)
        val bad = file.readBytes().apply { this[lastIndex] = (last() + 1).toByte() }
        file.writeBytes(bad)
        assertTrue(runCatching { PrivateMedia.open(file).use { it.readBytes() } }.isFailure)
        val plan = BackupPlan.create(ArchiveKey(randomBytes(16), randomBytes(32)), true, null,
            BackupDav("https://backup.example/files", "tester", "fixture-password"))
        val config = folder.newFile()
        val storage = EncryptedFile(config, "lines-i-keep-backup-plan")
        storage.write(plan)
        assertFalse(config.readText().contains("fixture-password"))
        assertEquals(plan.toString(), storage.read().toString())
    }
}
