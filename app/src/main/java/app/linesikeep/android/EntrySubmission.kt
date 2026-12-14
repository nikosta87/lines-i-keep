package app.linesikeep.android

internal data class SubmissionResult(val moment: Moment, val serverDraft: Boolean, val reachedGoals: List<String>)

/** One submission path for the editor and the durable sender, including POST reconciliation. */
internal class EntrySubmission(
    private val repo: JournalData,
    private val snapshot: Snapshot,
    var checkpoint: Boolean,
    private val store: suspend (EntryDraft) -> Unit,
    private val onMoment: suspend (Moment, Boolean) -> Unit,
    private val forgetUnusedPhoto: suspend (PickedPhoto) -> Unit,
    private val observeImport: (Moment, String) -> Unit,
) {
    private suspend fun updateMoment(moment: Moment, contextChanged: Boolean = false) = onMoment(moment, contextChanged)

    private suspend fun createDraftEntry(
        session: WritingSession, entry: EntryDraft, overwriteConflict: Boolean,
        checkpoint: suspend (Moment) -> Unit,
    ): Moment {
        val previous = session.committed
        // A timed-out draft POST may already have linked an entry to this moment.
        val current = previous?.let {
            (repo.api("/moments/${it.id}") as org.json.JSONObject).toMoment().copy(photos = it.photos)
        }
        if (current?.entryId != null) {
            val saved = repo.details(current)
            val rich = session.document.forSubmission(saved.photos)
            val matches = saved.draftEntry && saved.journalId == entry.journalId &&
                saved.title == entry.title.trim() && saved.rich == rich
            if (!matches && !overwriteConflict) throw ServerException(409)
            return repo.save(snapshot, saved, entry.date, entry.title.trim(), rich.plain,
                entry.journalId, entry.moodId, entry.prompt?.id, rich, entry.loggedAt, asDraft = true, loggedZone = entry.loggedZone)
        }
        // Apply check-in metadata through the normal save path before linking the draft.
        val moment = repo.save(snapshot, current, entry.date, "", current?.note.orEmpty(),
            null, entry.moodId, entry.prompt?.id, null, entry.loggedAt, loggedZone = entry.loggedZone)
        session.committed = moment
        val rich = session.document.forSubmission(moment.photos)
        session.pendingPost = PendingPost(entry.date, moment.time,
            postFingerprint(entry.journalId, entry.title.trim(), null, null, "", rich), emptySet(),
            serverDraft = true, draftEntryPost = true)
        checkpoint(moment)
        val body = org.json.JSONObject().put("journal_id", entry.journalId).put("title", entry.title.trim())
            .put("content_delta", rich.toDelta()).put("moment_id", moment.id)
        val result = repo.api("/entries/draft", "POST", body) as org.json.JSONObject
        return moment.copy(entryId = result.recordId, title = entry.title.trim(), body = rich.plain,
            rich = rich, journalId = entry.journalId, revision = result.textOrNull("updated_at"), draftEntry = true)
    }

    // Persist the complete device entry in one atomic write, including all resolved inline media.
    private suspend fun saveDevice(session: WritingSession, checkIn: Boolean): SubmissionResult {
        val entry = session.draft(rich = !checkIn)
        val prior = session.committed
        val removed = entry.removals.map { it.id }.toSet()
        val photos = (entry.picks.map(JournalPhoto::local) + prior?.photos.orEmpty())
            .filterNot { it.id in removed }.distinctBy { it.id }
        val ids = entry.picks.associate { pendingPick(it) to it.id }
        val rich = entry.rich?.let { doc ->
            doc.copy(runs = doc.runs.map { run ->
                run.mediaSource()?.let(ids::get)?.let(run::withMediaSource) ?: run
            })
        }
        val moment = repo.save(snapshot, prior, entry.date, entry.title.trim(),
            if (checkIn) entry.body.trim() else entry.body, entry.journalId.takeUnless { checkIn },
            entry.moodId, null, rich, entry.loggedAt, loggedZone = entry.loggedZone,
            placeChange = entry.additions.lastOrNull { it.kind == ContextKind.PLACE }, devicePhotos = photos)
        session.committed = moment
        updateMoment(moment)
        entry.removals.mapNotNull { it.local }.forEach { forgetUnusedPhoto(it) }
        return SubmissionResult(moment, false, emptyList())
    }

    suspend fun send(
        session: WritingSession, checkIn: Boolean, asServerDraft: Boolean,
        overwriteConflict: Boolean = false, confirmedResend: PendingPost? = null,
    ): SubmissionResult? {
        if (repo.server == null) return saveDevice(session, checkIn)
        val sendAsDraft = session.serverDraftIntent || session.pendingPost?.serverDraft == true || asServerDraft
        session.serverDraftIntent = sendAsDraft
        var entry = session.draft(rich = !checkIn)
        suspend fun updateDraft(saved: Moment?) {
            store(session.draft().copy(savedMoment = saved))
            checkpoint = true
        }
        suspend fun acceptUpload(item: PickedPhoto, attachment: JournalPhoto, base: Moment): Moment {
            val saved = mergePhotos(base, listOf(attachment))
            session.committed = saved
            session.resolveMedia(pendingPick(item), attachment.id)
            session.picks = session.picks.filterNot { it.id == item.id }
            session.pendingPost = null
            updateMoment(saved)
            if (checkpoint) updateDraft(saved)
            forgetUnusedPhoto(item)
            return saved
        }
        // Reconcile before any mutation, including unrelated changes in the resumed document.
        val pending = session.pendingPost
        if (pending != null) {
            val base = session.committed
            val reconciled = if (pending.draftEntryPost) {
                val remote = (repo.api("/moments/${checkNotNull(base).id}") as org.json.JSONObject).toMoment()
                if (remote.entryId == null) false else {
                    val found = repo.details(remote)
                    val fingerprint = postFingerprint(found.journalId, found.title, null, null, "", found.rich)
                    if (!found.draftEntry || fingerprint != pending.fingerprint && !overwriteConflict) throw ServerException(409)
                    session.committed = found
                    session.pendingPost = null
                    updateDraft(found)
                    true
                }
            } else if (pending.pickId == null) {
                val candidates = repo.momentsAt(pending.date, pending.time)
                    .filterNot { it.id in pending.previousIds }.map { repo.details(it) }
                val match = pending.newMatches(candidates, Moment::id) {
                    postFingerprint(it.journalId, it.title, it.moodId, it.promptId, it.note, it.rich, pending.matchQuickPlace, it.placeJson)
                }.singleOrNull()
                if (match != null) {
                    session.committed = match
                    session.pendingPost = null
                    updateDraft(match)
                }
                match != null
            } else {
                val pick = session.picks.find { it.id == pending.pickId }
                val matches = repo.uploadedMatches(checkNotNull(base).id, pending)
                val match = matches.singleOrNull()
                if (match != null && pick != null) acceptUpload(pick, match, base)
                match != null && pick != null
            }
            if (!reconciled) {
                if (confirmedResend != pending) {
                    session.confirmResend = true
                    return null
                }
                session.pendingPost = null
                updateDraft(session.committed)
            }
            entry = session.draft(rich = !checkIn)
        }
        snapshot.mediaFormats?.let { formats ->
            session.picks.firstOrNull { !formats.permits(it.name) }?.let {
                throw IllegalArgumentException(tr(R.string.media_format_rejected, it.name))
            }
        }
        val prior = session.committed
        val placeChange = session.additions.lastOrNull { checkIn && it.kind == ContextKind.PLACE }
        if (prior == null) {
            val time = postTime(entry.date, entry.loggedAt, entry.loggedZone ?: snapshot.zoneId)
            val journal = entry.journalId.takeUnless { checkIn || sendAsDraft }
            val text = if (checkIn) entry.body.trim() else ""
            val fingerprint = postFingerprint(journal, if (journal == null) "" else entry.title.trim(),
                entry.moodId, entry.prompt?.id, text, if (journal == null) null else entry.rich?.forSubmission(emptyList()),
                matchQuickPlace = checkIn, placeJson = placeChange?.takeUnless { it.remove }?.data)
            val known = repo.momentsAt(entry.date, time).mapTo(mutableSetOf(), Moment::id)
            session.pendingPost = PendingPost(entry.date, time, fingerprint, known, serverDraft = sendAsDraft, matchQuickPlace = checkIn)
            updateDraft(null)
            entry = entry.copy(loggedAt = time)
        }
        suspend fun acceptedMoment(saved: Moment) {
            session.pendingPost = null
            updateDraft(saved)
        }
        if (prior?.entryId != null && prior.revision == null && !overwriteConflict)
            throw ServerException(409)
        var moment = if (sendAsDraft && prior?.entryId == null) createDraftEntry(session, entry, overwriteConflict, ::updateDraft)
        else repo.save(snapshot, prior, session.date, entry.title.trim(),
            if (checkIn) entry.body.trim() else entry.body,
            entry.journalId.takeUnless { checkIn }, entry.moodId, entry.prompt?.id,
            entry.rich?.forSubmission(prior?.photos.orEmpty()), entry.loggedAt, sendAsDraft, overwriteConflict, placeChange, loggedZone = entry.loggedZone)
        if (placeChange != null) session.additions = session.additions.filterNot { it.kind == ContextKind.PLACE }
        session.committed = moment
        if (session.pendingPost != null) acceptedMoment(moment)
        session.clearHistory()
        val filterContextChanged = prior != null && (prior.moodId != moment.moodId || prior.date != moment.date ||
            prior.time != moment.time || prior.journalId != moment.journalId || prior.draftEntry != moment.draftEntry)
        updateMoment(moment, contextChanged = filterContextChanged)
        if (session.picks.isNotEmpty() || session.immichAssets.isNotEmpty() || session.additions.isNotEmpty() || session.removals.isNotEmpty()) updateDraft(moment)
        val goalsBeforeContext = moment.goals
        while (session.additions.isNotEmpty()) {
            moment = repo.addContext(moment, session.additions.first())
            session.committed = moment
            session.additions = session.additions.drop(1)
            updateMoment(moment, contextChanged = true)
            if (checkpoint) updateDraft(moment)
        }
        val reachedGoals = newlyCompletedGoals(goalsBeforeContext, moment.goals)
        while (session.picks.isNotEmpty()) {
            val photo = session.picks.first()
            session.pendingPost = repo.uploadAttempt(moment, photo, sendAsDraft)
            updateDraft(moment)
            val attachment = repo.attachPhoto(snapshot, moment, photo)
            moment = acceptUpload(photo, attachment, moment)
        }
        while (session.immichAssets.isNotEmpty()) {
            // Journiv accepts up to 100 asset IDs per import job.
            val batch = session.immichAssets.take(100)
            // The import API does not provide an idempotency key. A lost acknowledgement needs review.
            session.importUnconfirmed = true
            updateDraft(moment)
            val import = repo.importImmich(moment, batch)
            session.importUnconfirmed = false
            moment = mergePhotos(moment, import.media)
            session.committed = moment
            val unresolved = batch.filter { asset ->
                val placeholder = pendingImmich(asset)
                if (session.document.runs.none { it.mediaSource() == placeholder }) return@filter false
                val photo = moment.photos.firstOrNull { it.immichId == asset.id } ?: return@filter true
                session.resolveMedia(placeholder, photo.id)
                false
            }
            session.immichAssets = unresolved + session.immichAssets.drop(batch.size)
            session.importUnconfirmed = unresolved.isNotEmpty()
            updateMoment(moment)
            if (checkpoint) updateDraft(moment)
            observeImport(moment, import.job)
            require(unresolved.isEmpty()) { tr(R.string.text_immich_could_not_import_all_photos) }
        }
        while (session.removals.isNotEmpty()) {
            val photo = session.removals.first()
            repo.removePhoto(snapshot, moment, photo)
            moment = moment.copy(photos = moment.photos.filterNot { it.id == photo.id }, mediaCount = (moment.mediaCount - moment.photos.count { it.id == photo.id }).coerceAtLeast(0))
            session.committed = moment
            session.removals = session.removals.drop(1)
            updateMoment(moment)
            if (checkpoint) updateDraft(moment)
        }
        if (!checkIn) {
            val resolved = session.document.forSubmission(moment.photos)
            if (moment.rich != resolved) {
                moment = repo.save(snapshot, moment, session.date, entry.title.trim(), resolved.plain,
                    entry.journalId, entry.moodId, entry.prompt?.id, resolved, null, sendAsDraft, overwriteConflict && prior?.revision == moment.revision)
                session.committed = moment
                updateMoment(moment)
                if (checkpoint) updateDraft(moment)
            }
        }
        return SubmissionResult(moment, sendAsDraft, reachedGoals)
    }

    private fun mergePhotos(moment: Moment, photos: List<JournalPhoto>): Moment {
        val merged = (photos + moment.photos).distinctBy(JournalPhoto::id)
        return moment.copy(photos = merged, mediaCount = maxOf(merged.size, moment.mediaCount))
    }

}
