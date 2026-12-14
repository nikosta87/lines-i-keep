package app.linesikeep.android

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.UUID

internal data class JournivSelection(val owner: String, val journals: Set<String>, val media: Boolean)
internal data class JournivReport(val moments: Int, val attachments: Int, val skipped: Int, val linked: Int)
internal data class JournivContents(val manifest: JSONObject, val report: JournivReport)

/** Only the selected account's authenticated API is a source. The offline cache contains previews. */
internal suspend fun JournalData.backupJourniv(
    key: ArchiveKey, selection: JournivSelection, output: OutputStream,
): JournivReport = accountRead {
    val host = checkNotNull(server)
    val routes = addresses
    check(selection.owner == owner && selection.journals.isNotEmpty())
    val context = currentCoroutineContext()
    fun checkAccount() {
        context.ensureActive()
        check(addresses == routes && selection.owner == owner)
    }
    val staging = journivStaging(backupCache)
    try {
        val contents = JournivBackupReader(selection, { path ->
            checkAccount()
            checkNotNull(api(path))
        }) { original ->
            checkAccount()
            original.download(backupTransport, host, staging)
        }.read()
        checkAccount()
        DiaryArchive.write(output, key, contents.manifest) { id ->
            checkAccount()
            PrivateMedia.open(File(staging, id))
        }
        checkAccount()
        contents.report
    } finally { staging.deleteRecursively() }
}

// A restarted app can reclaim encrypted temporary files left by a killed worker.
// A second backup in this process must never clean another active staging directory.
private val inspectedCaches = mutableSetOf<File>()

@Synchronized private fun journivStaging(cache: File): File {
    val root = File(cache, "journiv-backups")
    if (inspectedCaches.add(root)) root.listFiles()?.forEach { it.deleteRecursively() }
    return File(root, UUID.randomUUID().toString()).apply { check(mkdirs()) }
}

internal fun JSONObject.checkedUuid(field: String): String =
    getString(field).also { require(UUID.fromString(it).toString() == it) }

/** The namespace prevents two accounts with matching server IDs from sharing restored records. */
internal class JournivBackupReader(
    selection: JournivSelection,
    private val fetch: suspend (String) -> Any,
    private val stage: suspend (JournivOriginal) -> Boolean,
) {
    private val source = selection.copy(journals = selection.journals.toSet())
    private val moments = JSONArray()
    private val seen = hashSetOf<String>()
    private val attachments = JournivAttachments(source.media, ::deviceId)
    private var bytes = 0L

    private fun deviceId(kind: String, id: String): String =
        UUID.nameUUIDFromBytes("journiv/${source.owner}/$kind/$id".encodeToByteArray()).toString()

    suspend fun read(): JournivContents {
        require(source.owner.isNotBlank() && source.journals.isNotEmpty())
        val user = (fetch("/users/me") as JSONObject).checkedUuid("id")
        val available = (fetch("/journals/") as JSONArray).objects().filter { it.textOrNull("id") in source.journals }
        require(available.size == source.journals.size && available.map { it.checkedUuid("id") }.toSet() == source.journals)
        val journals = JSONArray()
        for (row in available) {
            require(row.checkedUuid("user_id") == user && !row.getBoolean("is_archived"))
            val journal = row.toJournal()
            require(journal.name.isNotBlank())
            journals.put(JSONObject().put("id", deviceId("journal", journal.id)).put("title", journal.name)
                .put("icon", journal.icon).put("color", journal.color))
            val before = moments.length()
            readJournal(user, journal.id)
            val saved = moments.length() - before
            if (saved != row.getInt("entry_count")) verifyCount(user, journal.id, saved)
        }
        val report = attachments.report(moments.length())
        val manifest = JSONObject().put("source", "journiv").put("journals", journals).put("moments", moments)
            .put("shelf", DraftShelf(emptyList(), null).json()).put("include_media", source.media)
            .put("skipped_media", report.skipped).put("linked_media", report.linked)
        return JournivContents(manifest, report)
    }

    // Returning an entry to drafts can leave entry_count stale. Check both ends of the
    // saved-entry boundary independently, without ever asking for drafts.
    private suspend fun verifyCount(user: String, journal: String, saved: Int) {
        val path = "/entries/journal/$journal?limit=1&include_drafts=false&include_pinned=true&offset="
        check((fetch(path + saved) as JSONArray).length() == 0)
        if (saved == 0) return
        val last = (fetch(path + (saved - 1)) as JSONArray).objects().single()
        check(last.checkedUuid("user_id") == user && last.checkedUuid("journal_id") == journal)
        check(!last.getBoolean("is_draft") && last.checkedUuid("moment_id") in seen)
    }

    private suspend fun readJournal(user: String, journal: String) {
        val path = "/moments?limit=100&journal_id=$journal&include_empty=true&include_drafts=false"
        var cursor = ""
        do {
            currentCoroutineContext().ensureActive()
            val page = fetch(path + cursor) as JSONObject
            val rows = page.getJSONArray("items").objects()
            for (row in rows) {
                val id = row.checkedUuid("id")
                require(seen.add(id) && row.checkedUuid("user_id") == user)
                val value = deviceMoment(user, journal, id, row)
                // Bound the in-memory collection before the archive writer checks the full manifest.
                bytes += value.toString().encodeToByteArray().size
                require(bytes <= 16 * 1024 * 1024)
                moments.put(value)
            }
            require(page.isNull("next_cursor_id") == page.isNull("next_cursor_logged_at_utc"))
            cursor = page.momentCursor() ?: break
            require(rows.isNotEmpty() && page.checkedUuid("next_cursor_id") == rows.last().checkedUuid("id"))
        } while (true)
    }

    private suspend fun deviceMoment(user: String, journal: String, id: String, row: JSONObject): JSONObject {
        val preview = row.getJSONObject("entry")
        val entry = preview.checkedUuid("id")
        fun verify(value: JSONObject) {
            require(value.checkedUuid("journal_id") == journal && value.checkedUuid("moment_id") == id)
            require(value.checkedUuid("id") == entry && !value.getBoolean("is_draft"))
        }
        verify(preview)
        val detail = fetch("/entries/$entry") as JSONObject
        verify(detail)
        require(detail.checkedUuid("user_id") == user)
        val media = if (source.media) (fetch("/moments/$id/media") as JSONArray).objects() else emptyList()
        val local = attachments.convert(user, id, row.getInt("media_count"), media, detail, stage)
        // Allow only device fields. Do not transfer a server URL, published entry, credentials or job.
        val moment = row.toMoment()
        return JSONObject().put("id", deviceId("moment", id)).put("logged_date_tz", moment.date.toString())
            .put("logged_at_utc", moment.time).put("logged_timezone", moment.zone).put("is_pinned", moment.pinned)
            .put("note", moment.note).put("primary_mood_id", moment.moodId).putSearchSubjects(moment)
            .put("location_json", moment.placeJson?.let(::JSONObject)).put("weather_summary", moment.weather)
            .put("media", local.media).put("media_count", local.media.length())
            .put("entry", JSONObject().put("id", deviceId("entry", entry)).put("journal_id", deviceId("journal", journal))
                .put("title", detail.textOrNull("title").orEmpty()).put("content_delta", local.delta)
                .put("content_plain_text", detail.textOrNull("content_plain_text") ?: RichDocument.fromDelta(local.delta).plain))
    }
}
