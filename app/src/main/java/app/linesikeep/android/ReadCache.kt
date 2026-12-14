package app.linesikeep.android

import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId

/** Account-specific offline data. Signed media URLs stay in memory; cached embeds use durable IDs. */
internal object ReadCache {
    private const val limit = 100

    fun sentIds(data: JSONObject): Set<String> = data.optJSONArray("delivered_ids")?.let { ids ->
        (0 until ids.length()).mapTo(linkedSetOf(), ids::getString)
    }.orEmpty()

    fun recordDelivery(data: JSONObject, id: String): JSONObject = data.put(
        "delivered_ids", JSONArray((listOf(id) + sentIds(data)).distinct().take(limit)),
    )

    fun encode(snapshot: Snapshot, previous: JSONObject?): JSONObject {
        val oldRows = previous?.optJSONArray("moments")?.objects().orEmpty().associateBy { it.recordId }
        return JSONObject()
            .put("delivered_ids", previous?.optJSONArray("delivered_ids"))
            .put(OfflineMemberships.generationKey, java.util.UUID.randomUUID().toString())
            .put(OfflineMemberships.indexKey, previous?.optJSONObject(OfflineMemberships.indexKey))
            .put("moments", JSONArray(snapshot.timeline.take(limit).map { moment -> row(moment, oldRows[moment.id]) }))
            .put("journals", JSONArray(snapshot.journals.map { JSONObject().put("id", it.id).put("name", it.name)
                .put("icon", it.icon).put("color", it.color) }))
            .put("moods", JSONArray(snapshot.moods.map { JSONObject().put("id", it.id).put("name", it.name).put("face", it.face).put("color_value", it.colorValue) }))
            .put("prompt", snapshot.prompt.text).put("prompt_id", snapshot.prompt.id).put("prompt_personal", snapshot.prompt.personal)
            .put("week_start", snapshot.weekStart).put("clock", snapshot.clock)
            .put("media_formats", snapshot.mediaFormats?.json())
            .put("zone", snapshot.zoneId).put("plus", snapshot.plus)
    }

    fun decode(data: JSONObject): Snapshot = Snapshot(
        data.getJSONArray("moments").objects().map { source ->
            val moment = OfflineMemberships.restore(source.toMoment(), data.optJSONObject(OfflineMemberships.indexKey))
            moment.copy(
                labels = source.optJSONArray("cached_labels")?.let { list -> List(list.length(), list::getString) } ?: moment.labels,
                promptText = source.textOrNull("prompt_text"), personalPrompt = source.optBoolean("prompt_personal"),
                mediaError = source.optBoolean("media_error"),
                draftStatusKnown = source.optJSONObject("entry")?.has("is_draft") != false,
            )
        },
        data.getJSONArray("moods").objects().map { Mood(it.recordId, it.getString("name"), it.getInt("face"), (it.opt("color_value") as? Number)?.toLong()) },
        data.getJSONArray("journals").objects().map { it.toJournal("name") },
        Prompt(data.getString("prompt"), data.textOrNull("prompt_id"), data.optBoolean("prompt_personal")), cached = true,
        sentIds = sentIds(data),
        weekStart = data.optInt("week_start", 0).coerceIn(0, 6),
        clock = data.optString("clock", "system"),
        zoneId = data.textOrNull("zone") ?: ZoneId.systemDefault().id,
        plus = data.optBoolean("plus"),
        mediaFormats = data.optJSONObject("media_formats")?.let(MediaFormats::parse),
        archivedSearchJournals = data.optJSONObject(OfflineMemberships.indexKey)?.optJSONObject("journals")?.let { names ->
            data.getJSONArray("moments").objects().mapNotNull { it.optJSONObject("entry")?.textOrNull("journal_id") }
                .distinct().mapNotNull { id -> names.textOrNull(id)?.let { Journal(id, it) } }
        }.orEmpty(),
    )

    fun upsert(data: JSONObject, moment: Moment, contextChanged: Boolean = false): JSONObject {
        if (contextChanged) OfflineMemberships.invalidate(data, moment.id)
        val rows = data.getJSONArray("moments").objects()
        val updated = row(moment, rows.firstOrNull { it.recordId == moment.id })
        // A backdated entry that was just saved must also be available on the next offline launch.
        val retained = rows.filterNot { it.recordId == moment.id }.sortedWith(
            compareByDescending<JSONObject> { it.optString("logged_date_tz") }.thenByDescending { it.optString("logged_at_utc") }
        ).take(limit - 1)
        return data.put("moments", JSONArray(listOf(updated) + retained))
    }

    private fun row(moment: Moment, previous: JSONObject?): JSONObject {
        val entry = moment.entryId?.let { id ->
            val old = previous?.optJSONObject("entry")?.takeIf {
                moment.revision != null && it.textOrNull("id") == id && it.textOrNull("updated_at") == moment.revision
            }
            val delta = if (moment.rich != null) moment.rich.durable(moment.photos)?.toDelta() else old?.optJSONObject("content_delta")
            val text = if (moment.rich == null && delta != null) old?.textOrNull("content_plain_text") ?: moment.body else moment.body
            JSONObject().put("id", id).put("title", moment.title).put("journal_id", moment.journalId)
                .put("updated_at", moment.revision).put("is_draft", moment.draftEntry.takeIf { moment.draftStatusKnown })
                .put("public_id", moment.publicId).put("is_published", moment.publicId != null)
                .put("content_plain_text", text).put("content_delta", delta)
        }
        return JSONObject().put("id", moment.id).put("logged_date_tz", moment.date.toString())
            .put("logged_at_utc", moment.time).put("logged_timezone", moment.zone)
            .put("primary_mood_id", moment.moodId).put("note", moment.note).put("is_pinned", moment.pinned)
            .put("prompt_id", moment.promptId).put("prompt_text", moment.promptText).put("prompt_personal", moment.personalPrompt)
            .put("cached_labels", JSONArray(moment.labels)).putSearchSubjects(moment)
            .put("location_json", moment.placeJson?.let(::JSONObject) ?: JSONObject().put("name", moment.place)).put("weather_summary", moment.weather)
            .put("media_count", moment.mediaCount).put("media_error", moment.mediaError)
            .put("media", JSONArray(moment.photos.map { photo ->
                JSONObject().put("id", photo.id).put("original_filename", photo.name).put("media_type", photo.mediaKind)
                    .put("upload_status", photo.status).put("origin", photo.immichId?.let { JSONObject().put("external_id", it) })
            })).put("entry", entry)
    }
}
