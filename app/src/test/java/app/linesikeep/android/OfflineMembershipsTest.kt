package app.linesikeep.android

import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OfflineMembershipsTest {
    private val target = Moment("local", LocalDate.of(2026, 11, 30), time = "2026-11-30T12:00:00Z",
        people = mapOf("active" to "Maya"), goals = mapOf("normal" to "Morning"))
    private fun page(id: String) = JSONObject().put("items", JSONArray().put(JSONObject().put("id", id)))

    @Test fun resolvesImportedAndArchivedMembershipsWithinTheCachedSlice() = runBlocking {
        val calls = mutableListOf<String>()
        val index = OfflineMemberships.refresh(listOf(target), null, false) { path ->
            calls += path
            when {
                path.startsWith("/goals?") -> JSONArray().put(JSONObject().put("id", "imported").put("title", "Training"))
                path.startsWith("/people/") -> JSONArray()
                    .put(JSONObject().put("id", "active").put("name", "Maya"))
                    .put(JSONObject().put("id", "archived").put("name", "Noah").put("archived_at", "2024-01-01"))
                "goal_id=imported" in path -> page("local")
                    .put("next_cursor_logged_at_utc", "2026-11-30T10:00:00Z").put("next_cursor_id", "older")
                "person_ids=archived" in path -> page("local")
                else -> error(path)
            }
        }
        val restored = OfflineMemberships.restore(target, index)
        assertEquals(mapOf("active" to "Maya", "archived" to "Noah"), restored.people)
        assertEquals(mapOf("normal" to "Morning", "imported" to "Training"), restored.goals)
        assertEquals(4, calls.size)
        assertTrue(calls.filter { it.startsWith("/moments?") }.all { "start_date=2026-11-30&end_date=2026-11-30" in it })
        assertNull(OfflineMemberships.refresh(listOf(target), index, false) { error("Unnecessary request") })
        assertEquals(target.copy(id = "unrelated"), OfflineMemberships.restore(target.copy(id = "unrelated"), index))
    }

    @Test fun readsLaterCursorPagesAndKeepsUpdatedMomentContent() = runBlocking {
        val index = OfflineMemberships.refresh(listOf(target), null, false) { path ->
            when {
                path.startsWith("/goals?") -> JSONArray().put(JSONObject().put("id", "g").put("title", "Goal"))
                path.startsWith("/people/") -> JSONArray()
                "cursor_id=" in path -> page("local")
                else -> page("outside").put("next_cursor_logged_at_utc", target.time).put("next_cursor_id", "outside")
            }
        }
        val updated = target.copy(body = "new content", goals = mapOf("g" to "Updated name"))
        assertEquals(updated, OfflineMemberships.restore(updated, index))
        assertEquals(target, OfflineMemberships.restore(target, null))
    }

    @Test fun cachedArchivedJournalIsSearchOnlyAndOnlyFetchedWhenNeeded() = runBlocking {
        val moment = target.copy(journalId = "archived", entryId = "entry")
        val calls = mutableListOf<String>()
        val get: suspend (String) -> Any? = { path ->
            calls += path
            if (path.startsWith("/journals/")) JSONArray()
                .put(JSONObject().put("id", "archived").put("title", "Trips"))
                .put(JSONObject().put("id", "unused").put("title", "Other")) else JSONArray()
        }
        val active = Journal("active", "Today")
        val data = ReadCache.encode(Snapshot(listOf(moment), emptyList(), listOf(active), Prompt("Write")), null)
        val index = OfflineMemberships.refresh(listOf(moment), null, false, setOf(active.id), get)
        val restored = ReadCache.decode(data.put(OfflineMemberships.indexKey, index))
        assertEquals(listOf(active), restored.journals)
        assertEquals(listOf(Journal("archived", "Trips")), restored.archivedSearchJournals)
        calls.clear()
        OfflineMemberships.refresh(listOf(moment), index, true, setOf(active.id), get)
        OfflineMemberships.refresh(listOf(moment), null, true, setOf("archived"), get)
        assertFalse(calls.any { it.startsWith("/journals/") })
    }

    @Test fun contextMutationRetiresPendingGenerationAndDiscardsOnlyEditedMemberships() {
        val other = target.copy(id = "other")
        val data = ReadCache.encode(Snapshot(listOf(target, other), emptyList(), emptyList(), Prompt("Write")), null)
        val generation = data.getString(OfflineMemberships.generationKey)
        fun extra() = JSONObject().put("people", JSONObject().put("archived", "Noah"))
        val index = JSONObject().put("rows", JSONObject().put(target.id, extra()).put(other.id, extra()))
            .put("coverage", JSONArray(listOf(target.id, other.id)))
        data.put(OfflineMemberships.indexKey, index)
        ReadCache.upsert(data, target.copy(body = "Read detail"))
        assertEquals(generation, data.getString(OfflineMemberships.generationKey))
        assertTrue("archived" in OfflineMemberships.restore(target, index).people)
        ReadCache.upsert(data, target.copy(people = emptyMap()), contextChanged = true)
        assertNotEquals(generation, data.getString(OfflineMemberships.generationKey))
        assertEquals(listOf(other.id), index.getJSONArray("coverage").let { (0 until it.length()).map(it::getString) })
        assertFalse("archived" in OfflineMemberships.restore(target, index).people)
        assertTrue("archived" in OfflineMemberships.restore(other, index).people)
    }
}
