package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class JournalChangesTest {
    @Test fun changingOnlyTheIconPreservesConcurrentEditsToOtherFields() {
        val row = JSONObject().put("id", "j").put("title", "Hikes").put("description", "Winter")
            .put("color", "#224466").put("icon", "old-client-key")
        val change = journalChanges(row, "Hikes", "Winter", "#224466", "mountain")
        assertEquals(setOf("icon"), change.keys().asSequence().toSet())
        assertEquals("mountain", change.getString("icon"))
        val renamed = journalChanges(row, "Trips", "Winter", "#224466", "old-client-key")
        assertEquals(setOf("title"), renamed.keys().asSequence().toSet())
        val newJournal = journalChanges(JSONObject(), "Trips", "", null, "star")
        assertEquals("Trips", newJournal.getString("title"))
        assertEquals("star", newJournal.getString("icon"))
    }
}
