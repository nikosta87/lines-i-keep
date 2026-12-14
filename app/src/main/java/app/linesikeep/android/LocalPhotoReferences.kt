package app.linesikeep.android

import org.json.JSONArray
import org.json.JSONObject

/** All durable local media references, including drafts written before the multi-draft shelf. */
internal class LocalPhotoReferences {
    val ids = mutableSetOf<String>()

    fun collectShelf(row: JSONObject) {
        val shelf = DraftShelf.decode(row, null)
        shelf.saved.forEach { collectDraft(it) }
        shelf.recovery?.let { collectDraft(it) }
    }

    private fun collectEmbeds(delta: JSONObject) {
        val ops = delta.getJSONArray("ops")
        for (op in ops.objects()) {
            val embed = op.optJSONObject("insert") ?: continue
            val source = DeltaRun("", embed = embed.toString()).mediaSource() ?: continue
            ids.add(source.removePrefix(PENDING_FILE_PREFIX))
        }
    }

    private fun collectMedia(rows: JSONArray) {
        rows.objects().forEach { row ->
            if (!row.isNull("local")) ids.add(row.getJSONObject("local").getString("id"))
        }
    }

    fun collectMoment(row: JSONObject) {
        if (!row.isNull("media")) collectMedia(row.getJSONArray("media"))
        if (!row.isNull("entry")) {
            val entry = row.getJSONObject("entry")
            if (!entry.isNull("content_delta")) collectEmbeds(entry.getJSONObject("content_delta"))
        }
    }

    private fun collectDraft(row: JSONObject) {
        if (!row.isNull("picks")) row.getJSONArray("picks").objects().mapTo(ids) { it.getString("id") }
        if (!row.isNull("pending_post")) row.getJSONObject("pending_post").textOrNull("pick")?.let(ids::add)
        if (!row.isNull("removals")) collectMedia(row.getJSONArray("removals"))
        if (!row.isNull("savedMoment")) collectMoment(row.getJSONObject("savedMoment"))
        if (!row.isNull("delta")) collectEmbeds(row.getJSONObject("delta"))
    }
}
