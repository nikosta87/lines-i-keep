package app.linesikeep.android

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

class LocalTrashTest {
    @Test fun anEditInAnotherWindowBlocksTheMoveEvenBeforeRecoveryWasSaved() {
        val window = Any()
        val version = LocalTrashChanges.revision.value
        assertTrue(LocalTrashChanges.beginEdit(window, "open", version))
        try {
            assertThrows(TrashEditConflict::class.java) {
                LocalTrashChanges.commitMove("open") { fail("Unexpected write") }
            }
        } finally { LocalTrashChanges.endEdit(window) }
        LocalTrashChanges.commitMove("open") {
            assertFalse(LocalTrashChanges.beginEdit(window, "open", version))
        }
        assertFalse(LocalTrashChanges.beginEdit(window, "open", version - 1))
    }

    private fun row(id: String) = JSONObject().put("id", id).put("logged_date_tz", "2026-10-25")
        .put("logged_at_utc", "2026-10-25T01:15:00Z").put("logged_timezone", "Europe/Berlin")
        .put("primary_mood_id", "good").put("is_pinned", true)

    private fun diary(vararg rows: JSONObject) =
        JSONObject().put("moments", JSONArray(rows.toList())).put("journals", JSONArray())

    @Test fun untitledTrashLabelsIdentifyWritingAndCheckInsOnTheSameDay() {
        val entry = row("one").toMoment().copy(entryId = "one", body = "\n $EMBED_MARKER \n  By the lake \nSecond line")
        val day = "Oct 25, 2026"
        assertEquals("By the lake · $day · 2:15 AM", entry.trashLabel(day, "2:15 AM", "Untitled"))
        val other = entry.copy(id = "two", entryId = "two", body = "At home")
        assertNotEquals(entry.trashLabel(day, "2:15 AM", "Untitled"), other.trashLabel(day, "2:15 AM", "Untitled"))
        val checkIn = row("three").toMoment().copy(note = "  First snow\nLater")
        assertEquals("First snow · $day · 14:30", checkIn.trashLabel(day, "14:30", "Good"))
        assertEquals("Good · $day", checkIn.copy(note = "").trashLabel(day, null, "Good"))
        assertEquals("Window · $day", entry.copy(title = "Window").trashLabel(day, "14:30", "Untitled"))
    }

    @Test fun longTrashPreviewsKeepWholeUnicodeCharactersAndTheTime() {
        val start = "A".repeat(47) + "🌿"
        val entry = row("one").toMoment().copy(body = start + " and more")
        assertEquals("$start… · 25.10.2026 · 14:30", entry.trashLabel("25.10.2026", "14:30", "Gut"))
    }

    @Test fun anOlderCheckInRetainsUnknownFieldsAndItsOriginalTimeAcrossReopen() {
        val original = row("check-in").put("other", JSONObject().put("values", JSONArray().put("🌿")))
        val diary = diary(original)
        assertTrue(diary.listTrash().isEmpty())
        val moved = diary.moveToTrash(original.toMoment())
        assertNull(moved.moment.entryId)
        assertEquals(moved.id, UUID.fromString(moved.id).toString())
        assertTrue(diary.getJSONArray("moments").objects().isEmpty())
        val reopened = JSONObject(diary.toString())
        assertEquals(setOf("check-in"), reopened.trashMomentIds())
        reopened.takeFromTrash(reopened.listTrash().single(), restore = true)
        val restored = reopened.getJSONArray("moments").getJSONObject(0)
        assertEquals(original.toMoment(), restored.toMoment())
        assertEquals("🌿", restored.getJSONObject("other").getJSONArray("values").getString(0))
        assertFalse(restored.has("entry"))
        assertTrue(reopened.listTrash().isEmpty())
    }

    @Test fun staleEditsDuplicateIdsAndOverlappingCollectionsCannotReplaceTheOriginal() {
        val row = row("one").put("note", "Revised")
        val current = row.toMoment()
        val duplicate = diary(row, JSONObject(row.toString()))
        assertThrows(IllegalStateException::class.java) { duplicate.moveToTrash(current) }
        assertEquals(2, duplicate.getJSONArray("moments").length())
        val diary = diary(row)
        assertThrows(IllegalStateException::class.java) { diary.moveToTrash(current.copy(note = "Old")) }
        val moved = diary.moveToTrash(current)
        diary.getJSONArray("moments").put(JSONObject(row.toString()))
        assertThrows(IllegalStateException::class.java) { diary.takeFromTrash(moved, restore = true) }
        assertThrows(IllegalStateException::class.java) { diary.takeFromTrash(moved, restore = false) }
        assertEquals(listOf(moved), diary.listTrash())
    }

    @Test fun undoAndPurgeApplyToOneRemovalOnly() {
        val first = row("first").toMoment()
        val second = row("second").toMoment()
        val diary = diary(row(first.id), row(second.id))
        val original = diary.moveToTrash(first)
        diary.takeFromTrash(original, restore = true)
        val other = diary.moveToTrash(second)
        val latest = diary.moveToTrash(first)
        assertNotEquals(original.id, latest.id)
        assertEquals(listOf(latest, other), diary.listTrash())
        for (request in listOf(original, latest.copy(moment = second))) {
            assertThrows(IllegalStateException::class.java) { diary.takeFromTrash(request, restore = true) }
            assertThrows(IllegalStateException::class.java) { diary.takeFromTrash(request, restore = false) }
        }
        diary.takeFromTrash(latest, restore = false)
        assertTrue(diary.getJSONArray("moments").objects().isEmpty())
        assertEquals(listOf(other), diary.listTrash())
        assertThrows(IllegalStateException::class.java) { diary.takeFromTrash(latest, restore = true) }
    }

    @Test fun unreadableTrashCannotBeTreatedAsAnEmptyMediaReferenceList() {
        for (invalid in listOf(JSONObject.NULL, JSONObject(), JSONArray().put(JSONObject()))) {
            val diary = diary().put("trash", invalid)
            assertThrows(JSONException::class.java) { diary.trashedMoments() }
        }
    }

    @Test fun readableExportsOnlySeeActiveRows() {
        val hidden = row("hidden").put("note", "Removed prose").put("primary_mood_id", "removed-mood")
        val diary = diary(hidden, row("visible").put("note", "Live prose"))
        diary.moveToTrash(hidden.toMoment())
        val output = ByteArrayOutputStream()
        exportCollection(diary, ExportFilter(media = true), DiaryFormat.Collection, output) { error("No files expected") }
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            assertEquals("diary.json", zip.nextEntry.name)
            val json = JSONObject(zip.readBytes().decodeToString())
            assertFalse(json.has("trash"))
            assertEquals("visible", json.getJSONArray("moments").objects().single().getString("id"))
            assertNotNull(zip.nextEntry)
            assertTrue(zip.readBytes().decodeToString().contains("Live prose"))
            assertNull(zip.nextEntry)
        }
        output.reset()
        exportCollection(diary, ExportFilter(), DiaryFormat.Csv, output) { error("No files expected") }
        assertFalse(output.toString("UTF-8").contains("removed-mood"))
    }
}
