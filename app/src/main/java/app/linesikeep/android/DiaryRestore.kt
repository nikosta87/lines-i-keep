package app.linesikeep.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** An archive contains only device data. A restore must never enqueue work or connect an account. */
internal fun JournalData.privateDraft(row: JSONObject): JSONObject {
    val draft = decodeDraft(row)
    require(draft.sendTicket == null && draft.sendStatus == null && draft.pendingPost == null)
    require(!draft.serverDraftIntent && !draft.importUnconfirmed && draft.immichAssets.isEmpty())
    require(draft.draftId.isNotBlank())
    return encodeDraft(draft.copy(sendError = null))
}

internal fun JournalData.archiveShelf(shelf: DraftShelf): JSONObject {
    val rows = shelf.saved.map(::privateDraft).toMutableList()
    shelf.recovery?.let { row ->
        val latest = privateDraft(row)
        val same = rows.find { it.getString("draft_id") == latest.getString("draft_id") }
        if (same != null) {
            if (same.toString() == latest.toString()) return@let
            // Preserve a previously saved version and an unsaved edit without replacing either.
            val id = UUID.nameUUIDFromBytes(("recovered:" + latest.toString()).encodeToByteArray())
            latest.put("draft_id", id.toString())
        }
        rows.add(0, latest)
    }
    return DraftShelf(rows, null).json()
}

private fun List<JSONObject>.uniqueIds(key: String) = map { it.getString(key) }.toSet().also { ids ->
    require(ids.size == size && ids.none(String::isBlank))
}

internal const val RESTORED_SHELF = "restored_shelf"

internal fun JournalData.mergeArchive(
    value: JSONObject, shelf: DraftShelf, archive: JSONObject, staging: File, directory: File,
    commit: (JSONObject) -> Unit,
): RestoreCount {
    val journals = value.getJSONArray("journals")
    val journalIds = journals.objects().uniqueIds("id")
    val incoming = archive.getJSONArray("journals").objects()
    val incomingIds = incoming.uniqueIds("id")
    incoming.forEach { row ->
        val journal = row.toJournal()
        require(journal.name.isNotBlank())
        if (journal.id !in journalIds) journals.put(row)
    }
    val moments = value.getJSONArray("moments")
    val existing = moments.objects().uniqueIds("id")
    val rows = archive.getJSONArray("moments").objects()
    rows.uniqueIds("id")
    val additions = rows.filter { row ->
        val moment = row.toMoment()
        require(moment.journalId == null || moment.journalId in incomingIds)
        require(moment.photos.all { it.local?.id == it.id })
        moment.id !in existing
    }
    val drafts = DraftShelf.decode(archive.getJSONObject("shelf"), null)
    require(drafts.recovery == null)
    val existingDrafts = (shelf.saved + listOfNotNull(shelf.recovery)).map { decodeDraft(it).draftId }.toSet()
    val cleaned = drafts.saved.map(::privateDraft)
    cleaned.uniqueIds("draft_id")
    val extra = cleaned.filter { it.getString("draft_id") !in existingDrafts }
    val result = RestoreCount(additions.size, extra.size, rows.size + cleaned.size - additions.size - extra.size)
    if (additions.isEmpty() && extra.isEmpty() && incomingIds.all(journalIds::contains)) return result

    val needed = LocalPhotoReferences()
    additions.forEach { needed.collectMoment(it); moments.put(it) }
    if (extra.isNotEmpty()) {
        needed.collectShelf(DraftShelf(extra, null).json())
        value.put(RESTORED_SHELF, DraftShelf(shelf.saved + extra, shelf.recovery).json())
    }
    val installed = mutableListOf<File>()
    try {
        directory.mkdirs()
        for (id in needed.ids) {
            require(UUID.fromString(id).toString() == id)
            val staged = File(staging, id)
            val target = File(directory, id)
            if (target.exists()) {
                require(PrivateMedia.open(staged).sha256().contentEquals(PrivateMedia.open(target).sha256()))
            } else {
                if (!staged.renameTo(target)) throw IOException("Cannot install attachment")
                installed.add(target)
            }
        }
        // Single commit point. If interrupted afterwards, the shelf is replayed on next open.
        commit(value)
    } catch (error: Exception) {
        installed.forEach { it.delete() }
        throw error
    }
    return result
}
