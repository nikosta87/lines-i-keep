package app.linesikeep.android

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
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

    private suspend fun offlineAccount(root: File, owner: String): JournalData {
        EncryptedFile(File(root, "server-session"), "journiv-server-session").write(
            JSONObject().put("server", "https://example.test").put("owner", owner).put("refresh", "token-$owner")
        )
        return JournalData(storage(root)).also { it.restoreIdentity() }
    }

    private suspend fun JournalData.confirmBackup(bytes: ByteArray): RestoreCount {
        val preview = previewBackup(bytes.inputStream(), password)
        return restoreBackup(bytes.inputStream(), password, preview)
    }

    @Test fun manualCopiesKeepHistorySeparateAcrossAccountsAndAfterPartialWrites() {
        val root = folder.newFolder()
        val device = BackupReceipt("local.lik", false, "local provider", null)
        val server = BackupReceipt("server.lik", true, "backup.example", JournivReport(3, 1, 0, 0))
        assertTrue(BackupPlan.recordManual(storage(root), null, device))
        assertTrue(BackupPlan.recordManual(storage(root), "alice", server))
        val before = BackupPlan.overview(storage(root), "alice")
        assertTrue(checkNotNull(before.account).last > 0)
        assertTrue(BackupPlan.recordManual(storage(root), "alice",
            server.copy(destination = "different.example", report = JournivReport(3, 0, 1, 0))))
        assertTrue(BackupPlan.recordManual(storage(root), "bob", null))
        assertEquals(before.account.copy(skipped = 1), BackupPlan.overview(storage(root), "alice").account)
        assertEquals(BackupStatus(failed = true), BackupPlan.overview(storage(root), "bob").account)
        val local = BackupPlan.overview(storage(root), null)
        assertNull(local.account)
        assertEquals(before.device, local.device)
        assertEquals("local provider", local.device.destination)
        assertTrue(root.listFiles().orEmpty().none { it.readText().contains("backup.example") })
    }

    @Test fun oneUnreadableScheduleDoesNotHideTheOtherOrInvalidateASavedFile() {
        val root = folder.newFolder()
        val plan = BackupPlan.create(ArchiveKey(randomBytes(16), randomBytes(32)), false,
            null, BackupDav("https://backup.example/files/", "fixture", "fixture"))
        val local = File(root, "weekly-device-backup")
        EncryptedFile(local, "lines-i-keep-backup-plan").write(plan)
        File(root, "weekly-journiv-backup").writeText("broken")
        val state = BackupPlan.overview(storage(root), "alice")
        assertTrue(state.accountUnavailable)
        assertFalse(state.deviceUnavailable)
        assertEquals(plan.getString("id"), state.devicePlan)
        local.writeText("broken")
        // A storage error after a successful transfer must not reach the worker retry handler.
        BackupPlan.record(storage(root), plan, true, BackupReceipt("saved.lik", true, "backup.example", null))
        assertTrue(BackupPlan.overview(storage(root), null).deviceUnavailable)
        assertTrue(BackupPlan.recordManual(storage(root), null, BackupReceipt("local.lik", false, "provider", null)))
        assertEquals("provider", BackupPlan.overview(storage(root), null).device.destination)
    }

    @Test fun signedInBackupAndRestoreOnlyTouchTheDeviceShelf() = runBlocking {
        val source = folder.newFolder()
        val device = JournalData(storage(source))
        val photo = File(File(source, "photos").apply { mkdirs() }, media.id)
        PrivateMedia.write(photo, "device photo".byteInputStream())
        device.keepDraft(draft.copy(picks = listOf(media)))
        device.keepDraft(draft.copy(draftId = "pending", body = "Unsent", sendStatus = SendStatus.Waiting, sendTicket = "send"))
        val key = ArchiveKey.derive(password)
        val output = ByteArrayOutputStream()
        for (owner in listOf("first", "second")) {
            val connected = offlineAccount(source, owner)
            connected.keepDraft(draft.copy(body = "Account $owner"))
            connected.keepDraft(draft.copy(draftId = "pending", sendStatus = SendStatus.Waiting, sendTicket = owner))
            output.reset()
            connected.backup(key, true, output)
            val archive = DiaryArchive.read(output.toByteArray().inputStream(), password, folder.newFolder())
            val saved = DraftShelf.decode(archive.getJSONObject("shelf"), null).saved.single()
            assertEquals(draft.body, saved.getString("body"))
            assertEquals(setOf(media.id), DiaryArchive.mediaIds(archive))
            assertFalse(archive.toString().contains("token-$owner"))
            assertEquals(owner, connected.owner)
            assertEquals(owner, connected.savedDraft("pending")?.sendTicket)
        }
        val bytes = output.toByteArray()
        val target = folder.newFolder()
        val previous = JournalData(storage(target))
        previous.keepDraft(draft.copy(draftId = "existing", body = "Keep"))
        val signedIn = offlineAccount(target, "third")
        signedIn.keepDraft(draft.copy(body = "Account only"))
        val preview = signedIn.previewBackup(bytes.inputStream(), password)
        assertEquals(RestoreCount(0, 1, 0), preview.count)
        assertEquals(1, preview.media)
        assertFalse(preview.fromServer)
        assertNull(previous.savedDraft(draft.draftId))
        assertEquals(preview.count, signedIn.restoreBackup(bytes.inputStream(), password, preview))
        assertEquals("third", signedIn.owner)
        assertEquals("Account only", signedIn.restoreDrafts { _, _, _ -> }.single().body)
        assertEquals(draft.body, previous.savedDraft(draft.draftId)?.body)
        signedIn.disconnect()
        assertEquals(setOf("Keep", draft.body), signedIn.restoreDrafts { _, _, _ -> }.map { it.body }.toSet())
        val repeat = signedIn.previewBackup(bytes.inputStream(), password)
        assertEquals(RestoreCount(0, 0, 1), repeat.count)
        assertEquals(repeat.count, signedIn.restoreBackup(bytes.inputStream(), password, repeat))
        assertFalse(target.list().orEmpty().any { it.startsWith("restore-") })
    }

    @Test fun previewRequiresAnAuthenticatedArchiveAndRejectsReplacementOrChangedConflicts() = runBlocking {
        val source = JournalData(storage(folder.newFolder()))
        val targetDir = folder.newFolder()
        val target = JournalData(storage(targetDir))
        val key = ArchiveKey.derive(password)
        suspend fun archive(row: EntryDraft): ByteArray {
            source.keepDraft(row)
            return ByteArrayOutputStream().also { source.backup(key, true, it) }.toByteArray()
        }
        val original = archive(draft)
        val replacement = archive(draft.copy(body = "Different"))
        assertTrue(runCatching { target.previewBackup(original.copyOf(original.lastIndex).inputStream(), password) }.isFailure)
        val preview = target.previewBackup(original.inputStream(), password)
        assertTrue(runCatching { target.restoreBackup(replacement.inputStream(), password, preview) }.isFailure)
        assertNull(target.savedDraft(draft.draftId))
        target.keepDraft(draft.copy(body = "Edited after preview"))
        assertTrue(runCatching { target.restoreBackup(original.inputStream(), password, preview) }.isFailure)
        assertEquals("Edited after preview", target.savedDraft(draft.draftId)?.body)
        assertFalse(targetDir.list().orEmpty().any { it.startsWith("restore-") })
    }

    @Test fun serverArchiveRestoresOfflineWithoutCreatingASessionOrAnOutbox() = runBlocking {
        val journal = JSONObject().put("id", "from-account").put("title", "Imported diary")
        val entry = JSONObject().put("id", "entry").put("journal_id", "from-account").put("content_plain_text", "Reopened")
        val photo = JSONObject().put("id", media.id).put("local", media.json()).put("original_filename", media.name)
        val row = JSONObject().put("id", "moment").put("logged_date_tz", date.toString()).put("entry", entry)
            .put("media", JSONArray().put(photo)).put("media_count", 1)
        val manifest = JSONObject().put("source", "journiv").put("include_media", true)
            .put("skipped_media", 1).put("linked_media", 2).put("journals", JSONArray().put(journal))
            .put("moments", JSONArray().put(row)).put("shelf", DraftShelf(emptyList(), null).json())
        val output = ByteArrayOutputStream()
        DiaryArchive.write(output, ArchiveKey.derive(password), manifest) { "saved media".byteInputStream() }
        val bytes = output.toByteArray()
        val root = folder.newFolder()
        val device = JournalData(storage(root))
        val preview = device.previewBackup(bytes.inputStream(), password)
        assertTrue(preview.fromServer)
        assertEquals(1, preview.journals)
        assertEquals(1, preview.skippedMedia)
        assertEquals(2, preview.linkedMedia)
        assertTrue(device.deviceDiary().moments.isEmpty())
        assertEquals(RestoreCount(1, 0, 0), device.restoreBackup(bytes.inputStream(), password, preview))
        val fresh = JournalData(storage(root))
        fresh.restoreIdentity()
        assertNull(fresh.server)
        assertTrue(fresh.restoreDrafts { _, _, _ -> }.isEmpty())
        val restored = fresh.deviceDiary().moments.single()
        assertEquals("Reopened", restored.body)
        assertEquals(date, restored.date)
        assertEquals(media, restored.photos.single().local)
        assertEquals("saved media", PrivateMedia.open(File(root, "photos/${media.id}")).use { it.readBytes().decodeToString() })
        assertEquals(RestoreCount(0, 0, 1), fresh.confirmBackup(bytes))
    }

    @Test fun writesFromAnOlderSnapshotPreserveRestoredEntriesAndTheirContext() = runBlocking {
        val root = folder.newFolder()
        val editor = JournalData(storage(root))
        val original = editor.save(editor.load(), null, date, "A", "Before", "personal", null, null, null, null)
        val before = editor.load()
        val journal = JSONObject().put("id", "imported").put("title", "Journeys")
        val entry = JSONObject().put("id", "entry-B").put("journal_id", "imported").put("content_plain_text", "After")
        val row = JSONObject().put("id", "B").put("logged_date_tz", date.toString()).put("entry", entry)
            .put("weather_summary", "Sunny").put("people", JSONArray().put(JSONObject().put("id", "p").put("name", "Dana")))
        val manifest = JSONObject().put("source", "journiv").put("include_media", false)
            .put("skipped_media", 0).put("linked_media", 0).put("journals", JSONArray().put(journal))
            .put("moments", JSONArray().put(row)).put("shelf", DraftShelf(emptyList(), null).json())
        val output = ByteArrayOutputStream()
        DiaryArchive.write(output, ArchiveKey.derive(password), manifest) { error("Unexpected attachment") }
        JournalData(storage(root)).confirmBackup(output.toByteArray())

        editor.setPinned(before, original, true)
        val pinned = editor.load()
        assertTrue(pinned.moments.single { it.id == original.id }.pinned)
        assertEquals("Sunny", pinned.moments.single { it.id == "B" }.weather)
        editor.save(before, original, date, "A", "Edited", "personal", null, null, null, null)
        editor.delete(before, original)
        val restored = editor.load().moments.single()
        assertEquals("B", restored.id)
        assertEquals("After", restored.body)
        editor.save(pinned, restored, date, "B", "Revised", "imported", null, null, null, null)
        val reopened = JournalData(storage(root)).load().moments.single()
        assertEquals("Revised", reopened.body)
        assertEquals("entry-B", reopened.entryId)
        assertEquals("Sunny", reopened.weather)
        assertEquals(mapOf("p" to "Dana"), reopened.people)
    }

    @Test fun mergeAcrossIsolatedStoresVerifiesMediaDraftsFormattingAndSurvivesReopening() = runBlocking {
        val from = folder.newFolder()
        val to = folder.newFolder()
        val source = JournalData(storage(from))
        val target = JournalData(storage(to))
        val journal = source.newJournal("Travel", "✈")
        // Finish cold-start cleanup before simulating a newly picked, still unreferenced photo.
        val initial = source.load()
        val photo = File(File(from, "photos").apply { mkdirs() }, media.id)
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("demo_coffee.jpg").use { it.readBytes() }
        photo.writeBytes(bytes)
        PrivateMedia.migrate(photo)
        assertFalse(photo.readBytes().contentEquals(bytes))
        assertNotNull(source.photoBitmap(null, null, media, 128))
        val rich = RichDocument(listOf(DeltaRun("Secret prose", """{"bold":true}""")))
        val original = source.save(initial, null, date, "Private title", rich.plain, journal.id, "good", null,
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
        assertEquals(RestoreCount(1, 1, 0), target.confirmBackup(encrypted))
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
        assertEquals(RestoreCount(0, 0, 2), fresh.confirmBackup(encrypted))
        out.reset()
        source.backup(key, false, out)
        val clean = JournalData(storage(folder.newFolder()))
        assertEquals(RestoreCount(1, 0, 0), clean.confirmBackup(out.toByteArray()))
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
            assertTrue(runCatching { target.previewBackup(bytes.inputStream(), pass) }.isFailure)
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
        val hash = data.inputStream().sha256()
        val preview = target.mergeArchive(JSONObject(local.toString()), DraftShelf(emptyList(), null),
            archive, staging, attachments, hash, null) { fail("Preview must not commit") }
        val failure = runCatching {
            target.mergeArchive(local, DraftShelf(emptyList(), null), archive, staging, attachments, hash, preview) {
                throw IOException("disk full")
            }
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
