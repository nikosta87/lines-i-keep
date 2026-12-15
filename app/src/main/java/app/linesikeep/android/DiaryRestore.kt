package app.linesikeep.android

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

internal fun JSONObject.isPrivateDeviceDraft() =
    isNull("send_ticket") && isNull("send_status") && isNull("pending_post") &&
        !optBoolean("server_draft_intent") && !optBoolean("import_unconfirmed") &&
        (isNull("immich") || getJSONArray("immich").length() == 0)

internal fun JSONObject.editsTrashedMoment(trashIds: Set<String>): Boolean =
    !isNull("savedMoment") && getJSONObject("savedMoment").getString("id") in trashIds

private fun JournalData.privateDraft(row: JSONObject): JSONObject {
    val draft = decodeDraft(row)
    require(draft.draftId.isNotBlank())
    return encodeDraft(draft.copy(sendError = null))
}

internal fun JournalData.archiveShelf(shelf: DraftShelf, trashIds: Set<String>): JSONObject {
    fun include(row: JSONObject) = row.isPrivateDeviceDraft() && !row.editsTrashedMoment(trashIds)
    val rows = shelf.saved.filter(::include).map(::privateDraft).toMutableList()
    shelf.recovery?.takeIf(::include)?.let { row ->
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

internal class RestorePreview(
    val count: RestoreCount, val journals: Int, archive: JSONObject, private val fingerprint: ByteArray,
) {
    // Older LIK-backup-1 files have no source field and only contain device data.
    val fromServer = when (archive.optString("source")) {
        "", "device" -> false
        "journiv" -> true
        else -> throw IllegalArgumentException("Unknown backup source")
    }
    val media = archive.getJSONArray("files").length()
    val skippedMedia = if (fromServer) archive.getInt("skipped_media") else 0
    val linkedMedia = if (fromServer) archive.getInt("linked_media") else 0
    val includeMedia = !fromServer || archive.getBoolean("include_media")

    init {
        require(skippedMedia >= 0 && linkedMedia >= 0)
        require(includeMedia || media == 0)
    }

    fun matches(other: RestorePreview): Boolean = MessageDigest.isEqual(fingerprint, other.fingerprint)
}

internal fun JournalData.mergeArchive(
    value: JSONObject, shelf: DraftShelf, archive: JSONObject, staging: File, directory: File,
    archiveHash: ByteArray, confirmed: RestorePreview?,
    commit: (JSONObject) -> Unit,
): RestorePreview {
    // Include each conflict decision. A changed set of duplicates can leave the same totals.
    val fingerprint = MessageDigest.getInstance("SHA-256").apply { update(archiveHash) }
    fun addRecord(fresh: Boolean): Boolean {
        fingerprint.update(if (fresh) 1.toByte() else 0.toByte())
        return fresh
    }
    val journals = value.getJSONArray("journals")
    val journalIds = journals.objects().uniqueIds("id")
    val incoming = archive.getJSONArray("journals").objects()
    val incomingIds = incoming.uniqueIds("id")
    incoming.forEach { row ->
        val journal = row.toJournal()
        require(journal.name.isNotBlank())
        if (addRecord(journal.id !in journalIds)) journals.put(row)
    }
    val moments = value.getJSONArray("moments")
    // Only the explicit Restore action in Trash may bring a removed moment back.
    val trashIds = value.trashMomentIds()
    val existing = moments.objects().uniqueIds("id") + trashIds
    val rows = archive.getJSONArray("moments").objects()
    rows.uniqueIds("id")
    val additions = rows.filter { row ->
        val moment = row.toMoment()
        require(moment.journalId == null || moment.journalId in incomingIds)
        require(moment.photos.all { it.local?.id == it.id })
        addRecord(moment.id !in existing)
    }
    val drafts = DraftShelf.decode(archive.getJSONObject("shelf"), null)
    // Pending sends are skipped on backup and rejected outright on import.
    require(drafts.recovery == null && drafts.saved.all { it.isPrivateDeviceDraft() })
    val existingDrafts = (shelf.saved + listOfNotNull(shelf.recovery)).map { decodeDraft(it).draftId }.toSet()
    val cleaned = drafts.saved.map(::privateDraft)
    cleaned.uniqueIds("draft_id")
    val extra = cleaned.filter {
        addRecord(it.getString("draft_id") !in existingDrafts && !it.editsTrashedMoment(trashIds))
    }
    val result = RestoreCount(additions.size, extra.size, rows.size + cleaned.size - additions.size - extra.size)
    val preview = RestorePreview(result, journals.length() - journalIds.size, archive, fingerprint.digest())
    require(!preview.fromServer || drafts.saved.isEmpty())
    if (confirmed != null) require(confirmed.matches(preview))
    if (additions.isEmpty() && extra.isEmpty() && preview.journals == 0) return preview

    val needed = LocalPhotoReferences()
    additions.forEach { needed.collectMoment(it); moments.put(it) }
    if (extra.isNotEmpty()) {
        needed.collectShelf(DraftShelf(extra, null).json())
        value.put(RESTORED_SHELF, DraftShelf(shelf.saved + extra, shelf.recovery).json())
    }
    val files = needed.ids.mapNotNull { id ->
        require(UUID.fromString(id).toString() == id)
        val staged = File(staging, id)
        require(staged.isFile)
        val target = File(directory, id)
        if (target.exists()) {
            require(PrivateMedia.open(staged).sha256().contentEquals(PrivateMedia.open(target).sha256()))
            null
        } else staged to target
    }
    if (confirmed == null) return preview
    val installed = mutableListOf<File>()
    try {
        directory.mkdirs()
        for ((staged, target) in files) {
            if (!staged.renameTo(target)) throw IOException("Cannot install attachment")
            installed.add(target)
        }
        // Single commit point. If interrupted afterwards, the shelf is replayed on next open.
        commit(value)
    } catch (error: Exception) {
        installed.forEach { it.delete() }
        throw error
    }
    return preview
}
