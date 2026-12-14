package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class JournalIconsTest {
    @Test fun changingAndClearingUseServerKeysWhileUnchangedOpaqueIconsArePreserved() {
        fun mutation(original: String?, selected: String?) =
            JSONObject().apply { putJournalIconChange(original, selected) }

        assertEquals("star", mutation(null, "star").getString("icon"))
        assertEquals("coffee", mutation("star", "coffee").getString("icon"))
        assertEquals("", mutation("coffee", null).getString("icon"))
        assertFalse(mutation("library_books", "library_books").has("icon"))
        assertFalse(mutation("", null).has("icon"))
        assertEquals(JournalIcon.Star, JournalIcon.resolve("star"))
        assertNull(JournalIcon.resolve("library_books"))
        assertEquals(42, JournalIcon.entries.map { it.key }.distinct().size)
        assertEquals(IconTheme.entries.toSet(), JournalIcon.byTheme.keys)
        assertEquals(JournalIcon.entries, JournalIcon.byTheme.values.flatten())
    }

    @Test fun offlineCacheRetainsIconsAndColorsAndReadsOlderRows() {
        val server = JSONObject("""{"id":"a","title":"A","icon":"book-open","color":"#f97316"}""")
        val journal = server.toJournal()
        assertEquals(Journal("a", "A", "book-open", "#f97316"), journal)
        val snapshot = Snapshot(emptyList(), emptyList(), listOf(journal), Prompt(""))
        val cache = ReadCache.encode(snapshot, null)
        assertEquals(journal, ReadCache.decode(cache).journals.single())
        val row = cache.getJSONArray("journals").getJSONObject(0)
        row.remove("icon")
        row.remove("color")
        assertEquals(Journal("a", "A"), ReadCache.decode(cache).journals.single())
        assertNull(server.put("icon", "").toJournal().icon)
    }
}
