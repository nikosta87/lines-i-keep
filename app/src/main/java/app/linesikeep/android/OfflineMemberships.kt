package app.linesikeep.android

import java.net.URLEncoder
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

/**
 * The moment list omits archived people and reports only successful goal logs.
 * The filtered timeline is authoritative for both kinds of membership.
 */
internal object OfflineMemberships {
    const val indexKey = "offline_filter_memberships"
    const val generationKey = "filter_cache_generation"
    private const val freshnessMillis = 15 * 60_000L

    private fun JSONObject.members(row: String, kind: String): Map<String, String> {
        val fields = optJSONObject(row)?.optJSONObject(kind) ?: return emptyMap()
        return fields.keys().asSequence().associateWith(fields::getString)
    }

    fun restore(moment: Moment, index: JSONObject?): Moment {
        val rows = index?.optJSONObject("rows") ?: return moment
        return moment.copy(people = rows.members(moment.id, "people") + moment.people,
            goals = rows.members(moment.id, "goals") + moment.goals)
    }

    fun invalidate(cache: JSONObject, momentId: String) {
        cache.put(generationKey, java.util.UUID.randomUUID().toString())
        val index = cache.optJSONObject(indexKey) ?: return
        index.optJSONObject("rows")?.remove(momentId)
        val covered = index.optJSONArray("coverage") ?: return
        index.put("coverage", JSONArray((0 until covered.length()).map(covered::getString).filterNot { it == momentId }))
    }

    suspend fun refresh(moments: List<Moment>, old: JSONObject?, force: Boolean, activeJournalIds: Set<String> = emptySet(),
                        get: suspend (String) -> Any?): JSONObject? {
        val targets = moments.associateBy { it.id }
        if (targets.isEmpty()) return null
        val now = System.currentTimeMillis()
        val previousCoverage = old?.optJSONArray("coverage")
        val missingJournals = moments.mapNotNull(Moment::journalId).toSet() - activeJournalIds
        val oldJournals = old?.optJSONObject("journals")
        if (!force && old != null && previousCoverage != null && previousCoverage.length() == targets.size &&
            (0 until previousCoverage.length()).all { previousCoverage.getString(it) in targets } &&
            missingJournals.all { oldJournals?.has(it) == true } &&
            now - old.optLong("checked_at") in 0 until freshnessMillis) return null

        val firstDate = moments.minOf { it.date }
        val lastDate = moments.maxOf { it.date }
        val oldest = moments.map { runCatching { Instant.parse(it.time) }.getOrNull() }
            .takeIf { dates -> dates.none { it == null } }?.filterNotNull()?.minOrNull()
        val rows = JSONObject()
        suspend fun collect(id: String, title: String, parameter: String, field: String) {
            var cursor: String? = null
            val visited = mutableSetOf<String>()
            do {
                val path = "/moments?limit=100&start_date=$firstDate&end_date=$lastDate&" +
                    "$parameter=${URLEncoder.encode(id, Charsets.UTF_8.name())}${cursor.orEmpty()}"
                val page = get(path) as JSONObject
                val items = page.getJSONArray("items").objects()
                for (item in items) {
                    val moment = targets[item.recordId] ?: continue
                    // Store only links absent from the ordinary response. A later successful
                    // goal link can then disappear normally when its period is recalculated.
                    if (id in (if (field == "goals") moment.goals else moment.people)) continue
                    val entry = rows.optJSONObject(moment.id) ?: JSONObject().also { rows.put(moment.id, it) }
                    val links = entry.optJSONObject(field) ?: JSONObject().also { entry.put(field, it) }
                    links.put(id, title)
                }
                val lastTime = page.textOrNull("next_cursor_logged_at_utc")?.let { runCatching { Instant.parse(it) }.getOrNull() }
                cursor = page.momentCursor()
                if (oldest != null && lastTime != null && lastTime < oldest) break
                check(cursor == null || visited.add(cursor)) { "Repeated membership cursor" }
            } while (cursor != null)
        }

        for (goal in (get("/goals?include_archived=true") as JSONArray).objects()) {
            collect(goal.recordId, goal.getString("title"), "goal_id", "goals")
        }
        var offset = 0
        val seen = mutableSetOf<String>()
        do {
            val people = (get("/people/?include_archived=true&limit=500&offset=$offset") as JSONArray).objects()
            val fresh = people.filter { seen.add(it.recordId) }
            for (person in fresh) {
                if (person.textOrNull("archived_at") == null || person.optInt("memory_count", 1) == 0) continue
                val lastSeen = person.textOrNull("last_seen_at_utc")?.let { runCatching { Instant.parse(it) }.getOrNull() }
                if (oldest != null && lastSeen != null && lastSeen < oldest) continue
                collect(person.recordId, person.getString("name"), "person_ids", "people")
            }
            offset += people.size
        } while (people.size == 500 && fresh.isNotEmpty())
        val journals = JSONObject()
        missingJournals.forEach { id -> oldJournals?.textOrNull(id)?.let { journals.put(id, it) } }
        if (journals.length() < missingJournals.size) {
            for (journal in (get("/journals/?include_archived=true") as JSONArray).objects()) {
                if (journal.recordId in missingJournals) journals.put(journal.recordId, journal.getString("title"))
            }
        }
        return JSONObject().put("rows", rows).put("coverage", JSONArray(targets.keys.toList()))
            .put("journals", journals).put("checked_at", now)
    }
}
