package app.linesikeep.android

import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** A confirmation applies only to the displayed destination and the saved device entries. */
internal data class DiaryOffer(
    val owner: String,
    val email: String,
    private val sourceIds: List<String>,
    val files: Int,
    val completed: Int = 0,
    val review: PendingPost? = null,
    val reviewLabel: String = "",
) {
    val entries get() = sourceIds.size

    // Moving one row to Trash and restoring another can leave the displayed count unchanged.
    fun matches(remaining: List<Moment>) =
        remaining.isNotEmpty() && sourceIds.drop(completed) == remaining.map { it.id }
}

// The live diary decides eligibility. Receipts and unfinished checkpoints never supply source rows.
internal fun Snapshot.pendingTransfer(history: JSONObject) =
    moments.filterNot { history.optJSONObject(it.id)?.has("remote") == true }

internal class DiaryTransfer(private val repo: JournalData) {
    suspend fun offer(email: String): DiaryOffer? = repo.inCurrentAccount {
        val remaining = repo.deviceDiary().pendingTransfer(repo.transferHistory())
        if (remaining.isEmpty()) return@inCurrentAccount null
        val destination = email.ifBlank { (repo.api("/users/me") as JSONObject).getString("email") }
        DiaryOffer(repo.owner, destination, remaining.map { it.id }, remaining.sumOf { it.photos.size })
    }

    suspend fun copy(offer: DiaryOffer, progress: (DiaryOffer) -> Unit): Boolean = repo.inCurrentAccount {
        check(repo.server != null && repo.owner == offer.owner)
        Outbox.lock.withLock {
            val history = repo.transferHistory()
            val local = repo.deviceDiary()
            val remaining = local.pendingTransfer(history)
            check(offer.matches(remaining))
            val remote = repo.load()
            require(!remote.cached) { tr(R.string.text_connect_to_the_server_and_refresh_your_journal) }
            val journals = remote.journals.toMutableList()
            var status = offer.copy(review = null, reviewLabel = "")
            progress(status)
            for (source in remaining) {
                val checkpoint = history.optJSONObject(source.id)?.optJSONObject("draft")
                val draft = if (checkpoint != null) repo.decodeDraft(checkpoint)
                    else draftFor(source, local, remote, journals)
                val session = WritingSession(draft)
                val sender = EntrySubmission(repo, remote, true, { updated ->
                    history.put(source.id, JSONObject().put("draft", repo.encodeDraft(updated)))
                    repo.storeTransfer(history)
                }, { _, _ -> }, {}, { _, _ -> })
                try {
                    // Reuse the same lost-response checks as the editor, without consuming local files.
                    if (checkpoint == null) draft.picks.forEach { session.resolveMedia(it.id, pendingPick(it)) }
                    val result = sender.send(session, draft.checkIn, false, confirmedResend = offer.review)
                    if (result == null) {
                        progress(status.copy(review = checkNotNull(session.pendingPost),
                            reviewLabel = source.date.toString() + " " + source.title))
                        return@withLock false
                    }
                    val saved = result.moment
                    if (source.entryId != null && source.note.isNotBlank() && saved.note != source.note) {
                        repo.api("/moments/${saved.id}", "PUT", JSONObject().put("note", source.note))
                    }
                    if (source.pinned && !saved.pinned) repo.setPinned(remote, saved, true)
                    history.put(source.id, JSONObject().put("remote", saved.id))
                    repo.storeTransfer(history)
                    status = status.copy(completed = status.completed + 1)
                    progress(status)
                } finally {
                    session.undoFiles.close()
                }
            }
            true
        }
    }

    private suspend fun draftFor(
        source: Moment, local: Snapshot, remote: Snapshot, journals: MutableList<Journal>,
    ): EntryDraft {
        val target = source.journalId?.let { id ->
            val journal = local.journals.first { it.id == id }
            journals.firstOrNull { it.name.equals(journal.name, true) }
                ?: repo.newJournal(journal.name, journal.icon).also(journals::add)
        }
        check(source.entryId == null || target != null)
        val mood = local.moods.find { it.id == source.moodId }?.let { value ->
            remote.moods.firstOrNull { it.name.equals(value.name, true) }
                ?: remote.moods.firstOrNull { it.face == value.face }
                ?: throw IllegalArgumentException(tr(R.string.local_missing_mood))
        }
        val context = source.tagNames.map { ContextChoice(ContextKind.TAGS, it, it) } +
            listOfNotNull(source.placeJson?.let { ContextChoice(ContextKind.PLACE, "local", source.place, data = it) })
        return EntryDraft(source.date, source.title, source.body, target?.id, mood?.id, null,
            rich = source.rich, picks = source.photos.map { checkNotNull(it.local) },
            loggedAt = source.time.takeIf(String::isNotBlank), loggedZone = source.zone.takeIf(String::isNotBlank),
            checkIn = source.entryId == null, additions = context)
    }
}
