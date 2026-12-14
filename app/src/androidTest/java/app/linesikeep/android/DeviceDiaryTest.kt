package app.linesikeep.android

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DeviceDiaryTest {
    private fun isolated(block: suspend (ContextWrapper, File) -> Unit) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        appResources = context.resources
        val directory = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
        val storage = object : ContextWrapper(context) {
            override fun getFilesDir(): File = directory
        }
        try { block(storage, directory) } finally { directory.deleteRecursively() }
    }

    @Test fun encryptedDiaryRejectsTamperedDataAndUsesFreshNonces() = isolated { storage, directory ->
        val repo = JournalData(storage)
        val snapshot = repo.load()
        val entry = repo.save(snapshot, null, LocalDate.parse("2026-03-19"), "Marker title", "Marker text",
            snapshot.journals.first().id, "good", null, RichDocument.plain("Marker text"),
            "2026-03-19T13:20:00Z", loggedZone = "Europe/Berlin")
        val file = File(directory, "device-diary")
        val first = JSONObject(file.readText())
        repo.setPinned(repo.load(), entry, true)
        val original = file.readText()
        val encrypted = JSONObject(original)
        assertFalse(original.contains("Marker"))
        assertNotEquals(first.getString("iv"), encrypted.getString("iv"))
        val data = encrypted.getString("data")
        val changed = (if (data.startsWith("A")) "B" else "A") + data.drop(1)
        file.writeText(encrypted.put("data", changed).toString())
        val failure = runCatching { JournalData(storage).load() }.exceptionOrNull()
        assertTrue(failure is java.security.GeneralSecurityException)
        file.writeText(original)
        assertEquals("Marker text", JournalData(storage).load().moments.single().body)
    }

    @Test fun emptyDiaryReopensWithJournalFormattingPinAndProtectedPhoto() = isolated { storage, directory ->
        val repo = JournalData(storage)
        assertTrue(repo.load().moments.isEmpty())
        val journal = repo.newJournal("Travel", "🌿")
        val initial = repo.load()
        assertTrue(journal in initial.journals)
        val rich = RichDocument(listOf(DeltaRun("Secret prose", """{"bold":true}""")))
        val written = repo.save(initial, null, LocalDate.parse("2026-03-19"), "Private title", rich.plain,
            journal.id, "good", null, rich, "2026-03-19T13:20:00Z", loggedZone = "Europe/Berlin")
        val photo = PickedPhoto(UUID.randomUUID().toString(), "Trip.jpg", "image/jpeg")
        val file = File(File(directory, "photos").apply { mkdirs() }, photo.id)
        InstrumentationRegistry.getInstrumentation().context.assets.open("demo_coffee.jpg").use { file.writeBytes(it.readBytes()) }
        repo.attachPhoto(initial, written, photo)
        val withPhoto = repo.load()
        repo.setPinned(withPhoto, withPhoto.moments.single(), true)
        val cold = JournalData(storage)
        cold.forgetPhoto(photo)
        assertTrue(file.exists())
        val saved = cold.load()
        val entry = cold.details(saved.moments.single())
        assertEquals(journal, saved.journals.single { it.id == entry.journalId })
        assertEquals(rich, entry.rich)
        assertEquals(photo, entry.photos.single().local)
        assertTrue(entry.pinned)
        assertFalse(File(directory, "device-diary").readText().contains("Private title"))
        cold.delete(saved, entry)
        assertTrue(cold.load().moments.isEmpty())
        assertFalse(file.exists())
    }

    @Test fun aLocalSaveCommitsBothInlinePhotosAndTheTextTogether() = isolated { storage, directory ->
        val repo = JournalData(storage)
        val snapshot = repo.load()
        val picks = List(2) { PickedPhoto(UUID.randomUUID().toString(), "Photo$it.jpg", "image/jpeg") }
        val photos = File(directory, "photos").apply { mkdirs() }
        picks.forEach { photo ->
            InstrumentationRegistry.getInstrumentation().context.assets.open("demo_coffee.jpg").use { File(photos, photo.id).writeBytes(it.readBytes()) }
        }
        val document = RichDocument(listOf(DeltaRun("Two photos")) + picks.map { photo ->
            DeltaRun(EMBED_MARKER.toString(), embed = JSONObject().put("image", pendingPick(photo)).toString())
        })
        val session = WritingSession(EntryDraft(LocalDate.parse("2026-03-19"), "Album", document.plain,
            "personal", "good", null, rich = document, picks = picks))
        var changes = 0
        try {
            val result = EntrySubmission(repo, snapshot, false, { fail("Unexpected partial draft") },
                { _, _ -> changes++ }, { fail("Photo must be retained") }, { _, _ -> }).send(session, false, false)
            assertNotNull(result)
        } finally { session.undoFiles.close() }
        assertEquals(1, changes)
        val opened = JournalData(storage).load().moments.single()
        assertEquals("Album", opened.title)
        assertEquals(picks, opened.photos.map { it.local })
        assertEquals(picks.map { it.id }, opened.rich!!.runs.mapNotNull { it.mediaSource() })
    }

    @Test fun upgradeExcludesExamplesAndKeepsEditedExamplesAndUserEntries() = isolated { storage, directory ->
        fun row(id: String, time: String) = JSONObject().put("id", id).put("logged_date_tz", "2026-03-20")
            .put("logged_at_utc", time).put("note", "Private local note")
        val legacy = File(directory, "demo.json")
        legacy.writeText(JSONArray().put(row("demo-1", "")).put(row("demo-2", "2026-03-20T08:30:00Z"))
            .put(row("written", "")).toString())
        repeat(2) {
            assertEquals(listOf("demo-2", "written"), JournalData(storage).load().moments.map { it.id })
        }
        assertFalse(legacy.exists())
        assertFalse(File(directory, "device-diary").readText().contains("Private local note"))
    }

    @Test fun corruptLegacyDataIsNeverReplacedWithAnEmptyDiary() = isolated { storage, directory ->
        val legacy = File(directory, "demo.json").apply { writeText("[broken") }
        assertTrue(runCatching { JournalData(storage).load() }.isFailure)
        assertEquals("[broken", legacy.readText())
        assertFalse(File(directory, "device-diary").exists())
    }
}
