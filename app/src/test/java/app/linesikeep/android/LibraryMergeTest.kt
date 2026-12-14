package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LibraryMergeTest {
    private fun row(id: String, name: String, archived: Boolean = false) =
        JSONObject().put("id", id).put("name", name).apply { if (archived) put("archived_at", "2026-11-30") }

    @Test fun archivedSourceCanMergeIntoActivePersonOnly() {
        val source = row("source", "Alex B.", true)
        val active = row("keep", "Alex")
        assertEquals("/people/source/merge/keep", mergeLibraryPath(LibrarySection.People, source, active))
        assertFalse(canMergeLibraryRows(LibrarySection.People, source, source))
        assertFalse(canMergeLibraryRows(LibrarySection.People, active, source))
    }

    @Test fun tagMergePreservesDirectionAndRejectsNormalizedDuplicates() {
        val source = row("old", " Hiking ")
        assertEquals("/tags/old/merge/trips", mergeLibraryPath(LibrarySection.Tags, source, row("trips", "Trips")))
        assertFalse(canMergeLibraryRows(LibrarySection.Tags, source, row("another", "HIKING")))
    }

    @Test fun confirmedMergeIsReflectedEvenIfTheNextListRequestFails() {
        val source = row("source", "Alex B.")
        val oldTarget = row("target", "Alex")
        val target = row("target", "Alex").put("memory_count", 3)
        val original = listOf(source, oldTarget, row("other", "Mia"))
        for (section in listOf(LibrarySection.Tags, LibrarySection.People)) {
            val updated = confirmedMergeRows(original, section, source.recordId, target, false)
            assertEquals(listOf("target", "other"), updated.map { it.recordId })
            assertEquals(3, updated.first().getInt("memory_count"))
        }
        val archived = confirmedMergeRows(original, LibrarySection.People, source.recordId, target, true)
        assertTrue(archived.first().getBoolean("is_archived"))
        assertFalse(source.has("is_archived"))
    }
}
