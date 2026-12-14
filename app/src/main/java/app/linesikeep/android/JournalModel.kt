package app.linesikeep.android

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.ui.text.TextRange
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDate
import javax.net.ssl.SSLException

enum class Operation { Load, Connect, Disconnect, Open, Save, Delete, Journal, Draft, Media, ExportPdf, Immich, Pin, Library, Location }
data class Failure(val operation: Operation, val message: String, val status: Int? = null, val localAccessBlocked: Boolean = false)

internal sealed interface MediaChoice {
    data class Device(val uri: Uri) : MediaChoice
    data class Immich(val asset: ImmichAsset) : MediaChoice
}

internal fun EntryDraft.ownsDraft(stored: EntryDraft?): Boolean = stored?.draftId == draftId

@OptIn(ExperimentalFoundationApi::class)
class WritingSession(val original: EntryDraft) {
    internal var formats = FormatUsage()
    var pendingPost by mutableStateOf(original.pendingPost)
    var serverDraftIntent by mutableStateOf(original.serverDraftIntent)
    var sendTicket = original.sendTicket
    var sendStatus = original.sendStatus
    var importUnconfirmed by mutableStateOf(original.importUnconfirmed)
    var confirmImportRetry by mutableStateOf(false)
    var confirmResend by mutableStateOf(false)
    private val base = original.rich ?: RichDocument.plain(original.body)
    val title = TextFieldState(original.title)
    var prompt by mutableStateOf(original.prompt)
        private set
    internal val undoFiles = PhotoUndoFiles().also { it.remember(original.picks) }
    internal var commitMediaEdit: ((EntryDraft, Boolean, () -> Unit) -> Unit)? = null
    private val history = EditorHistory(undoFiles)
    val body = TextFieldState(base.text)
    var date by mutableStateOf(original.date)
    var loggedAt by mutableStateOf(original.loggedAt)
    var journalId by mutableStateOf(original.journalId)
    var moodId by mutableStateOf(original.moodId)
    var additions by mutableStateOf(original.additions)
    // A pick may be absent from the draft while Redo still needs its private file.
    private val selectedFiles = original.picks.associateByTo(mutableMapOf(), PickedPhoto::id)
    val stagedFiles get() = selectedFiles.values.toList()
    var picks by mutableStateOf(original.picks)
    var immichAssets by mutableStateOf(original.immichAssets)
    var removals by mutableStateOf(original.removals)
    var committed by mutableStateOf(original.savedMoment)
    private var formatting = base
    private var formatRevision by mutableIntStateOf(0)
    private var typingStyle: DeltaRun? = null
    private var typingAt = -1

    private val visibleFormatting by androidx.compose.runtime.derivedStateOf {
        // Text edits are observed through TextFieldState. The revision covers toolbar-only changes.
        formatRevision
        formatting.reconcile(body.text.toString())
    }
    val document: RichDocument get() = visibleFormatting
    val changed: Boolean
        get() = prompt != original.prompt || additions != original.additions || loggedAt != original.loggedAt || title.text.toString() != original.title || document != base || journalId != original.journalId ||
            moodId != original.moodId || picks != original.picks || immichAssets != original.immichAssets || removals != original.removals

    val transform = InputTransformation {
        if (changes.changeCount > 0) {
            val nextText = asCharSequence()
            val previous = formatting.reconcile(originalText.toString())
            var next = previous
            val first = changes.getRange(0)
            val previousFrame = frame(previous, originalSelection)
            val singleInsert = changes.changeCount == 1 && changes.getOriginalRange(0).collapsed && first.length == 1
            val enter = singleInsert && nextText[first.min] == '\n'
            val groupTyping = singleInsert && !nextText[first.min].isWhitespace()
            history.record(previousFrame, selection.end.takeIf { groupTyping })
            for (index in (changes.changeCount - 1) downTo 0) {
                val before = changes.getOriginalRange(index)
                val after = changes.getRange(index)
                val activeStyle = typingStyle?.takeIf { typingAt == before.min && before.collapsed }
                val inserted = nextText.subSequence(after.min, after.max).toString()
                val insertionAttrs = if (before.collapsed && inserted.isNotEmpty()) {
                    (activeStyle ?: nearestStyle(next, before.min)).attrs ?: "{}"
                } else null
                next = next.replace(before.min, before.max, inserted, insertionAttrs)
                if (activeStyle != null) typingAt = after.max
                else typingStyle = null
            }
            if (enter) {
                val at = first.min
                val para = previous.selectedParagraphFormats(at, at).single()
                val atEnd = at == originalText.length || originalText[at] == '\n'
                val empty = atEnd && (at == 0 || originalText[at - 1] == '\n')
                if (empty && (para.attribute("list") != null || para.attribute("blockquote") != null)) {
                    replace(at, at + 1, "")
                    selection = TextRange(at)
                    next = previous.setParagraphStyle(at, at, "list", null)
                } else if (atEnd && para.attribute("header") != null) {
                    next = next.setParagraphStyle(at + 1, at + 1, "header", null)
                } else if (para.attribute("list") == "checked") {
                    next = next.setParagraphStyle(at + 1, at + 1, "list", "unchecked")
                }
            }
            val literalCaret = selection
            val shortcut = if (body.composition == null && !enter) applyWritingShortcut(next) else null
            if (shortcut != null) {
                formats.record(shortcut.tool)
                history.record(frame(next, literalCaret))
                next = shortcut.document
                typingStyle = shortcut.nextStyle
                typingAt = selection.min
            }
            formatting = next
            formatRevision++
        }
    }

    val canUndo get() = history.canUndo
    val canRedo get() = history.canRedo

    private fun frame(doc: RichDocument = document, selection: TextRange = body.selection) =
        EditorFrame(doc, selection, typingStyle, typingAt, prompt, removals, picks, immichAssets)

    private fun setBody(next: RichDocument, range: TextRange) {
        val content = next.text
        body.edit {
            if (asCharSequence().toString() != content) replace(0, length, content)
            selection = range
        }
        formatting = next
        typingStyle = null
        typingAt = -1
        formatRevision++
    }

    private fun restore(frame: EditorFrame?) {
        if (frame == null) return
        setBody(frame.document, frame.selection)
        typingStyle = frame.typingStyle
        typingAt = frame.typingAt
        prompt = frame.prompt
        removals = frame.removals
        picks = frame.picks
        immichAssets = frame.immichAssets
    }

    fun clearHistory() = history.clear()
    fun undo() = moveHistory(redo = false)
    fun redo() = moveHistory(redo = true)

    private fun moveHistory(redo: Boolean) {
        val target = history.target(redo) ?: return
        commitFrame(target) {
            restore(if (redo) history.redo(frame()) else history.undo(frame()))
        }
    }

    private fun commitFrame(target: EditorFrame, apply: () -> Unit) {
        val commit = commitMediaEdit
        if (commit == null || (target.picks == picks && target.immichAssets == immichAssets)) {
            apply()
            return
        }
        val recovery = draft().copy(body = target.document.plain, rich = target.document,
            picks = target.picks, immichAssets = target.immichAssets, removals = target.removals, prompt = target.prompt)
        val changed = recovery.copy(rich = null) != original.copy(rich = null) || target.document != base
        commit(recovery, changed, apply)
    }

    fun inline(key: String, value: Any? = true) {
        formats.record(FormatTool.fromStyle(key))
        val range = body.selection
        history.record(frame())
        val active = inlineSelected(key)
        val next = if (active == value) null else value
        if (!range.collapsed) {
            formatting = document.inline(range.min, range.max, key, next)
            formatRevision++
            return
        }
        val attrs = typingStyle?.takeIf { typingAt == range.min } ?: nearestStyle(document, range.min)
        typingStyle = attrs.withAttribute(key, next).let { if (it.attrs == null) it.copy(attrs = "{}") else it }
        typingAt = range.min
        formatRevision++
    }

    fun inlineSelected(key: String): Any? {
        formatRevision
        val current = document
        val range = body.selection
        if (!range.collapsed) return current.inlineValue(range.min, range.max, key)
        return (typingStyle?.takeIf { typingAt == range.min } ?: nearestStyle(current, range.min)).attribute(key)
    }

    private fun nearestStyle(source: RichDocument, cursor: Int): DeltaRun {
        val left = if (cursor > 0) source.slice(cursor - 1, cursor).firstOrNull() else null
        val run = if (left == null || left.text == "\n") source.slice(cursor, cursor + 1).firstOrNull() else left
        return run?.takeIf { it.embed == null } ?: DeltaRun("")
    }

    private fun updateParagraph(range: TextRange = body.selection, edit: (RichDocument, Int, Int) -> RichDocument) {
        val current = document
        val next = edit(current, range.min, range.max)
        if (next != current) {
            history.record(frame())
            formatting = next
            formatRevision++
        }
    }

    fun block(key: String, value: Any) {
        formats.record(FormatTool.fromStyle(key, value))
        updateParagraph { doc, start, end -> doc.block(start, end, key, value) }
    }

    fun normalParagraph() {
        formats.record(FormatTool.Paragraph)
        updateParagraph { doc, start, end -> doc.setParagraphStyle(start, end, "header", null) }
    }

    val listIndent: Int get() {
        val at = body.selection.min
        return (document.selectedParagraphFormats(at, at).first().attribute("indent") as? Number)?.toInt() ?: 0
    }

    fun indent(delta: Int) = updateParagraph { doc, start, end -> doc.indent(start, end, delta) }

    fun toggleChecklist() = updateParagraph { doc, start, end ->
        val formats = doc.selectedParagraphFormats(start, end)
        val value = if (formats.all { it.attribute("list") == "checked" }) "unchecked"
            else if (formats.all { it.attribute("list") in listOf("checked", "unchecked") }) "checked" else "unchecked"
        doc.setParagraphStyle(start, end, "list", value)
    }

    fun toggleChecklistItem(offset: Int) = updateParagraph(TextRange(offset)) { doc, start, end ->
        when (doc.selectedParagraphFormats(start, end).singleOrNull()?.attribute("list")) {
            "checked" -> doc.setParagraphStyle(start, end, "list", "unchecked")
            "unchecked" -> doc.setParagraphStyle(start, end, "list", "checked")
            else -> doc
        }
    }

    private fun linkSelection(): TextRange {
        val range = body.selection
        if (!range.collapsed) return range
        val existing = document.linkAt(range.min) ?: return range
        return TextRange(existing.first, existing.last + 1)
    }

    fun linkAddress(): String? {
        val range = linkSelection()
        return document.inlineValue(range.min, range.max, "link") as? String
    }

    fun link(address: String, label: String) {
        val url = if (address.isBlank()) null else webLink(address) ?: return
        val range = linkSelection()
        if (range.collapsed && (url == null || label.isBlank())) return
        formats.record(FormatTool.Link)
        history.record(frame())
        val end = if (range.collapsed) range.min + label.length else range.max
        val content = if (range.collapsed) document.replace(range.min, range.min, label) else document
        val linked = content.inline(range.min, end, "link", url)
        setBody(linked, TextRange(end))
        typingStyle = nearestStyle(linked, end).withAttribute("link", null)
        typingAt = end
    }

    fun seedPromptHeading(selected: Prompt) {
        val text = selected.text.trim()
        if (text.isEmpty()) return
        val current = document
        history.record(frame())
        prompt = selected
        val heading = listOf(DeltaRun(text), DeltaRun("\n", """{"header":3}"""))
        setBody(current.copy(runs = heading + current.runs), TextRange(text.length + 1))
    }

    fun stagePhotos(photos: List<PickedPhoto>) {
        if (photos.isEmpty()) return
        val embeds = photos.filterNot { it.mime.startsWith("audio/") }.map { it.mime.substringBefore('/') to pendingPick(it) }
        applyMediaFrame(mediaFrame(photos, emptyList(), embeds))
    }

    fun stageImmich(assets: List<ImmichAsset>) {
        if (assets.isEmpty()) return
        applyMediaFrame(mediaFrame(emptyList(), assets, assets.map { it.mediaKind to pendingImmich(it) }))
    }

    internal fun selectionFrame(choices: List<MediaChoice>, copies: Map<Uri, PickedPhoto>): EditorFrame {
        val assets = choices.filterIsInstance<MediaChoice.Immich>().map { it.asset }
        val inserts = choices.map { choice ->
            when (choice) {
                is MediaChoice.Device -> copies.getValue(choice.uri).let { it.mime.substringBefore('/') to pendingPick(it) }
                is MediaChoice.Immich -> choice.asset.let { it.mediaKind to pendingImmich(it) }
            }
        }
        val photos = choices.filterIsInstance<MediaChoice.Device>().map { copies.getValue(it.uri) }
        return mediaFrame(photos, assets, inserts)
    }

    private fun mediaFrame(photos: List<PickedPhoto>, assets: List<ImmichAsset>, embeds: List<Pair<String, String>>): EditorFrame {
        val before = frame()
        val withFiles = before.copy(picks = picks + photos, immichAssets = immichAssets + assets)
        if (original.checkIn || embeds.isEmpty()) return withFiles
        var doc = before.document
        var cursor = before.selection.max
        for ((kind, source) in embeds) {
            val inserted = doc.insertEmbed(cursor, kind, source)
            doc = inserted.first
            cursor = inserted.second
        }
        return withFiles.copy(document = doc, selection = TextRange(cursor), typingStyle = null, typingAt = -1)
    }

    internal fun applyMediaFrame(target: EditorFrame) {
        history.record(frame())
        val added = target.picks.drop(picks.size)
        undoFiles.remember(added)
        added.forEach { selectedFiles[it.id] = it }
        restore(target)
    }

    fun insertMedia(kind: String, source: String) {
        history.record(frame())
        insertMediaAtCaret(kind, source)
    }

    private fun insertMediaAtCaret(kind: String, source: String) {
        val (next, caret) = document.insertEmbed(body.selection.max, kind, source)
        setBody(next, TextRange(caret))
    }

    /** A completed upload is irreversible: undo must never resurrect an obsolete local reference. */
    fun resolveMedia(from: String, to: String) {
        history.clear()
        restore(replacedMediaFrame(from, to))
    }

    fun unpickPhoto(photo: PickedPhoto) {
        // The server may already have this upload. Reconcile its receipt before editing it.
        if (pendingPost?.pickId == photo.id || picks.none { it.id == photo.id }) return
        removeQueued(replacedMediaFrame(pendingPick(photo), null).copy(picks = picks.filterNot { it.id == photo.id }))
    }

    fun unpickImmich(asset: ImmichAsset) {
        if (immichAssets.none { it.id == asset.id }) return
        removeQueued(replacedMediaFrame(pendingImmich(asset), null).copy(immichAssets = immichAssets.filterNot { it.id == asset.id }))
    }

    private fun removeQueued(target: EditorFrame) = commitFrame(target) {
        history.record(frame())
        restore(target)
    }

    private fun replacedMediaFrame(from: String, to: String?): EditorFrame {
        val doc = document
        val removed = mutableListOf<Int>()
        var offset = 0
        val runs = doc.runs.mapNotNull { run ->
            val position = offset
            offset += run.text.length
            if (run.mediaSource() != from) run else if (to == null) {
                removed += position
                null
            } else run.withMediaSource(to)
        }
        if (runs == doc.runs) return frame()
        fun adjust(index: Int) = index - removed.count { it < index }
        val range = body.selection
        return frame(doc.copy(runs = runs), TextRange(adjust(range.start), adjust(range.end))).copy(typingAt = -1, typingStyle = null)
    }

    fun removeAttachment(photo: JournalPhoto) {
        history.record(frame())
        val doc = document
        var offset = 0
        val offsets = doc.runs.mapNotNull { run ->
            val start = offset
            offset += run.text.length
            start.takeIf { run.mediaSource()?.let(photo::matchesEmbed) == true }
        }
        if (offsets.isNotEmpty()) {
            body.edit { offsets.asReversed().forEach { replace(it, it + 1, "") } }
            formatting = offsets.asReversed().fold(doc) { current, at -> current.replace(at, at + 1, "") }
            formatRevision++
        }
        removals = (removals + photo).distinctBy(JournalPhoto::id)
    }

    fun draft(rich: Boolean = !original.checkIn): EntryDraft {
        val doc = document
        return original.copy(sendTicket = sendTicket, sendStatus = sendStatus, importUnconfirmed = importUnconfirmed, pendingPost = pendingPost, serverDraftIntent = serverDraftIntent, prompt = prompt, additions = additions, date = date, loggedAt = loggedAt, title = title.text.toString(), body = doc.plain, rich = doc.takeIf { rich },
            journalId = journalId, moodId = moodId, picks = picks, immichAssets = immichAssets, savedMoment = committed, removals = removals)
    }
}

// Defer only unsent, local changes. Keep the durable record and its photos until Undo expires.
internal sealed interface DeferredRemoval {
    data class Draft(val value: EntryDraft) : DeferredRemoval
    data class Demo(val value: Moment) : DeferredRemoval
}

internal fun EntryDraft.canDeferRemoval() =
    sendStatus == null && sendTicket == null && pendingPost == null && !importUnconfirmed

class JournalModel(application: Application) : AndroidViewModel(application) {
    private val setup = application.readingStore()
    internal var choosingDiary by mutableStateOf(!setup.getBoolean("diaryChosen", false))
        private set

    internal fun finishDiaryChoice() {
        if (!choosingDiary) return
        setup.edit { putBoolean("diaryChosen", true) }
        choosingDiary = false
    }

    private val repo = Outbox.repository(application)
    private val diaryTransfer = DiaryTransfer(repo)
    internal var diaryOffer by mutableStateOf<DiaryOffer?>(null)
        private set
    var immichStatus by mutableStateOf<ImmichStatus?>(null)
        private set
    var immichAssets by mutableStateOf<List<ImmichAsset>>(emptyList())
        private set
    var immichMore by mutableStateOf(false)
        private set
    private var immichPage = 0

    var readParent: Overlay.Library? = null
        private set
    private var writingParent: Overlay.Library? = null
    var overlay by mutableStateOf<Overlay?>(null)
    var tab by mutableStateOf(Tab.Journal)
        private set
    var snapshot by mutableStateOf(Snapshot(emptyList(), emptyList(), emptyList(), Prompt(tr(R.string.text_what_made_you_feel_good_today))))
        private set
    internal var addresses by mutableStateOf<ServerAddresses?>(null)
        private set
    val server get() = addresses?.external
    internal val wifi get() = repo.wifi
    internal var activeServer by mutableStateOf<String?>(null)
        private set

    private var lastNetwork: android.net.Network? = null
    internal var deliveryRefresh by mutableStateOf(false)
        private set

    private fun updateConnection() {
        lastNetwork = wifi.defaultNetwork()
        addresses = repo.addresses
        activeServer = addresses?.let { it.active(if (it.home == null) null else wifi.current()?.ssid) }
    }

    internal fun checkNetwork() {
        val saved = addresses ?: return
        if (busy || recordingVoice || overlay != null) return
        val current = wifi.defaultNetwork()
        val next = saved.active(if (saved.home == null) null else wifi.current()?.ssid)
        val reconnected = current != null && current != lastNetwork
        lastNetwork = current
        if (next != activeServer || deliveryRefresh ||
            reconnected && (snapshot.cached || loadFailure != null || drafts.any { it.sendStatus == SendStatus.Waiting })) {
            activeServer = next
            refresh()
        }
    }

    internal fun saveAddresses(next: ServerAddresses, allowHttp: Boolean, done: () -> Unit) = perform(Operation.Load) {
        try {
            repo.changeAddresses(next, allowHttp)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failure = Failure(Operation.Connect, tr(R.string.wifi_save_error))
            return@perform
        }
        updateConnection()
        done()
        reload()
    }
    internal var palette by mutableStateOf(repo.palette)
        private set
    internal var timelineJournals by mutableStateOf(TimelineJournals())
        private set
    var drafts by mutableStateOf(emptyList<EntryDraft>())
        private set
    private var currentEditor by mutableStateOf<WritingSession?>(null)
    var editor: WritingSession?
        get() = currentEditor
        private set(value) {
            if (value == null) LocalTrashChanges.endEdit(this)
            currentEditor = value
        }
    var operation by mutableStateOf<Operation?>(null)
        private set
    private var voice by mutableStateOf<VoiceRecording?>(null)
    val recordingVoice: Boolean get() = voice != null
    private var voiceGeneration = 0

    private var voiceFinishing by mutableStateOf(false)
    val busy get() = operation != null || voiceFinishing
    var failure by mutableStateOf<Failure?>(null)
        private set
    var localAccessBlocked by mutableStateOf(false)
        private set
    var loadFailure by mutableStateOf<String?>(null)
        private set
    var dataReady by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var workspaceVersion by mutableIntStateOf(0)
        private set

    private var snapshotLocale = appLocale()
    private var offlineMembershipJob: kotlinx.coroutines.Job? = null

    private fun refreshOfflineMemberships(force: Boolean = false) {
        offlineMembershipJob?.cancel()
        if (repo.server == null || snapshot.cached || snapshot.moments.isEmpty()) return
        offlineMembershipJob = viewModelScope.launch {
            try {
                repo.refreshOfflineMemberships(force)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("LinesIKeep", "Offline search index unavailable (${failure.javaClass.simpleName})")
            }
        }
    }

    private var seenTrashRevision = LocalTrashChanges.revision.value

    init {
        viewModelScope.launch {
            LocalTrashChanges.revision.drop(1).collect { version ->
                // A second window can move the moment open in this reader.
                androidx.compose.runtime.snapshotFlow { busy }.first { !it }
                if (!dataReady || server != null) {
                    seenTrashRevision = version
                    return@collect
                }
                val workspace = workspaceVersion
                val before = snapshot
                val active = try { repo.deviceDiary() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { return@collect }
                seenTrashRevision = version
                if (workspace != workspaceVersion || server != null || snapshot !== before) return@collect
                snapshot = active
                val open = overlay as? Overlay.Read
                if (open != null && active.moments.none { it.id == open.moment.id }) overlay = null
            }
        }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            for (serverPlan in listOf(false, true)) {
                try { BackupPlan.resumeRegistration(getApplication(), serverPlan) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Settings reports unfinished registration. */ }
            }
        }
        viewModelScope.launch {
            Outbox.updates.collect { event ->
                if (repo.owner == event.owner && repo.server != null) {
                    val draft = try { repo.savedDraft(event.id) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        announce(tr(R.string.text_could_not_open_the_saved_draft))
                        return@collect
                    }
                    if (repo.owner != event.owner) return@collect
                    drafts = drafts.filterNot { it.draftId == event.id }
                    if (draft != null) rememberDraft(draft)
                    else if (event.moment != null) {
                        val moment = event.moment
                        snapshot = snapshot.copy(moments = listOf(moment) + snapshot.moments.filterNot { it.id == moment.id },
                            sentIds = snapshot.sentIds + moment.id)
                        if (snapshot.cached || loadFailure != null) deliveryRefresh = true
                        announce(tr(R.string.editor_synced))
                    }
                }
            }
        }
        refresh()
    }

    fun updateLanguage() {
        val locale = appLocale()
        if (locale != snapshotLocale) {
            snapshotLocale = locale
            if (dataReady && !busy) refresh()
        }
    }

    internal fun selectTimelineJournal(id: String?) {
        timelineJournals = timelineJournals.copy(selected = id?.takeUnless { it in timelineJournals.hidden })
    }

    internal fun hideFromTimeline(ids: Set<String>) {
        repo.hiddenTimelineJournals = ids
        timelineJournals = timelineJournals.withHidden(ids)
    }

    private fun restoreTimelineJournals() {
        val selected = timelineJournals.selected?.takeIf { id -> snapshot.journals.any { it.id == id } }
        timelineJournals = TimelineJournals(selected).withHidden(repo.hiddenTimelineJournals)
    }

    fun navigate(destination: Tab) { tab = destination }

    internal fun selectPalette(value: JournalPalette) {
        repo.palette = value
        palette = value
    }

    internal fun connect(address: String, email: String, password: String, allowHttp: Boolean, home: HomeWifi?) = perform(Operation.Connect) {
        snapshot = repo.login(address, email, password, allowHttp, home)
        openAccount(email)
        announce(tr(R.string.text_connected_to_journiv))
    }

    internal fun showDiaryTransfer() = perform(Operation.Library) {
        diaryOffer = diaryTransfer.offer("")
        if (diaryOffer == null) announce(tr(R.string.local_nothing_pending))
    }

    internal fun deferDiaryTransfer() {
        if (busy) return
        diaryOffer = null
        clearFailure()
    }

    internal fun confirmDiaryTransfer() = perform(Operation.Library) {
        val offer = diaryOffer ?: return@perform
        if (!diaryTransfer.copy(offer) { diaryOffer = it }) return@perform
        diaryOffer = null
        reload()
        announce(tr(R.string.local_copied, offer.entries))
    }

    fun disconnect(onDone: () -> Unit) = perform(Operation.Disconnect) {
        leaveAccount(onDone)
    }

    fun deleteAccount() = perform(Operation.Library) {
        repo.api("/users/me", "DELETE")
        repo.discardAllDrafts()
        leaveAccount { overlay = null }
    }

    private suspend fun leaveAccount(onDone: () -> Unit) {
        offlineMembershipJob?.cancel()
        playback.clear()
        repo.disconnect()
        diaryOffer = null
        deliveryRefresh = false
        timelineJournals = TimelineJournals(hidden = repo.hiddenTimelineJournals)
        resetImmich()
        updateConnection()
        snapshot = Snapshot(emptyList(), emptyList(), emptyList(), snapshot.prompt)
        drafts = emptyList()
        dataReady = false
        thumbnailCache.evictAll()
        mediaLibrary = MediaLibraryState()
        workspaceVersion++
        snapshot = repo.load()
        dataReady = true
        localAccessBlocked = false
        loadFailure = null
        readDraft()
        onDone()
        announce(tr(R.string.text_signed_out_of_the_server))
    }

    fun refresh() = perform(Operation.Load) { reload() }

    private suspend fun reload() {
        deliveryRefresh = false
        var accessRestored = false
        try {
            val wasOffline = snapshot.cached
            val trashVersion = LocalTrashChanges.revision.value
            snapshot = if (server == null && !dataReady) repo.restore() ?: repo.load() else repo.load()
            if (repo.server == null) seenTrashRevision = trashVersion
            refreshOfflineMemberships(force = dataReady)
            accessRestored = !snapshot.cached && (localAccessBlocked || wasOffline || !dataReady || drafts.any { it.sendStatus == SendStatus.Waiting })
            dataReady = true
            localAccessBlocked = snapshot.localAccessBlocked
            loadFailure = if (snapshot.cached) tr(R.string.text_offline_copy_of_up_to_100_recent_moments) else null
        } finally {
            updateConnection()
            restoreTimelineJournals()
            readDraft(retryWaiting = accessRestored)
            // A restored workspace takes precedence if Android stopped us during setup.
            if (server != null || snapshot.moments.isNotEmpty() || drafts.isNotEmpty()) finishDiaryChoice()
        }
    }

    fun read(moment: Moment) = perform(Operation.Open) {
        if (server == null && moment !in snapshot.moments) return@perform
        if (overlay !is Overlay.Read) readParent = overlay as? Overlay.Library
        val detailed = if (snapshot.cached) moment else repo.details(moment).also { updateMoment(it) }
        overlay = Overlay.Read(detailed)
    }

    private val recoveryLock = kotlinx.coroutines.sync.Mutex()

    fun flushEditorRecovery() {
        val session = editor ?: return
        if (overlay !is Overlay.Write || busy) return
        // The screen may leave composition before its typing debounce completes.
        viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            try {
                recoverText(session)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { announce(tr(R.string.editor_recovery_failed)) }
        }
    }

    suspend fun recoverText(session: WritingSession): Boolean {
        recoveryLock.lock()
        try {
            if (session === editor && !busy) {
                // Take the snapshot after acquiring the lock, including when an earlier write is finishing.
                if (session.changed) repo.keepDraft(session.draft(), recovery = true) else repo.discardDraft(session.original.draftId, recoveryOnly = true)
                return true
            }
            return false
        } finally { recoveryLock.unlock() }
    }

    private suspend fun clearRecovery(draftId: String) {
        recoveryLock.lock()
        try { repo.discardDraft(draftId, recoveryOnly = true) } finally { recoveryLock.unlock() }
    }

    fun closeEditor(screen: Overlay.Write) {
        clearFailure()
        val active = editor
        val target = active?.committed ?: screen.moment
        active?.undoFiles?.close()
        editor = null
        overlay = target?.let { Overlay.Read(it) } ?: writingParent
        if (active != null) viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            clearRecovery(active.original.draftId)
            active.stagedFiles.forEach { forgetUnusedPhoto(it) }
        }
    }

    fun canOpenEditor(moment: Moment): Boolean = !snapshot.cached || moment.entryId == null || moment.rich != null ||
        drafts.any { it.savedMoment?.id == moment.id && !it.checkIn }

    fun start(screen: Overlay.Write) {
        if (!busy) openEditor(screen)
    }

    private fun openEditor(screen: Overlay.Write) {
        clearFailure()
        val existing = screen.moment?.let { moment -> drafts.firstOrNull { it.savedMoment?.id == moment.id && it.checkIn == screen.checkIn } }
        if (screen.draft == null && existing != null) {
            resumeDraft(existing, screen.chooseDate)
            announce(tr(R.string.editor_existing_draft_resumed))
            return
        }
        if (snapshot.cached && screen.draft == null && screen.moment?.entryId != null && screen.moment.rich == null && !screen.checkIn) {
            announce(tr(R.string.outbox_incomplete_entry))
            return
        }
        writingParent = overlay as? Overlay.Library
        if (overlay !is Overlay.Read) readParent = writingParent
        val old = screen.moment
        val saved = screen.draft
        val journalId = when {
            screen.checkIn -> null
            saved != null -> saved.journalId?.takeUnless { id -> dataReady && snapshot.journals.none { it.id == id } }
            old?.journalId != null -> old.journalId
            tab == Tab.Journal && (overlay == null || overlay is Overlay.Read && readParent == null && old == null) ->
                timelineJournals.selected
                ?: snapshot.journals.firstOrNull { it.id !in timelineJournals.hidden }?.id
            else -> snapshot.journals.firstOrNull()?.id
        }
        val original = EntryDraft(screen.date, saved?.title ?: old?.title.orEmpty(), saved?.body ?: old?.body.orEmpty(),
            journalId, if (saved != null) saved.moodId else old?.moodId ?: screen.mood?.id, saved?.prompt ?: screen.prompt ?: old?.promptText?.let { Prompt(it, old.promptId, old.personalPrompt) },
            saved?.rich ?: old?.rich, saved?.picks.orEmpty(), saved?.immichAssets.orEmpty(), saved?.savedMoment ?: old, saved?.loggedAt, saved?.additions.orEmpty(),
            saved?.removals.orEmpty(), draftId = saved?.draftId ?: java.util.UUID.randomUUID().toString(), pendingPost = saved?.pendingPost, importUnconfirmed = saved?.importUnconfirmed == true, serverDraftIntent = saved?.serverDraftIntent == true, checkIn = screen.checkIn,
            loggedZone = saved?.loggedZone ?: momentZone(old?.zone, snapshot.zoneId).id)
        val source = original.savedMoment
        if (server == null && source != null &&
            ((saved == null && snapshot.moments.none { it.id == source.id }) ||
                !LocalTrashChanges.beginEdit(this, source.id, seenTrashRevision))) {
            announce(tr(R.string.trash_changed))
            return
        }
        editor = if (screen.prompt != null && saved == null && old == null && !screen.checkIn) {
            WritingSession(original.copy(prompt = null)).also { it.seedPromptHeading(screen.prompt) }
        } else WritingSession(original)
        val session = checkNotNull(editor)
        session.formats = repo.formatUsage()
        session.commitMediaEdit = { recovery, changed, apply ->
            perform(Operation.Media) {
                recoveryLock.lock()
                try {
                    repo.commitMediaEdit(session.undoFiles, session.picks, recovery, changed)
                    apply()
                } finally { recoveryLock.unlock() }
            }
        }
        overlay = screen
    }

    fun resumeDraft(saved: EntryDraft, chooseDate: Boolean = false) {
        if (saved.sendStatus != null) {
            perform(Operation.Draft) {
                val fresh = Outbox.lock.withLock {
                    val stored = repo.savedDraft(saved.draftId) ?: return@withLock null
                    if (stored.sendStatus != SendStatus.Waiting) stored
                    else stored.copy(sendTicket = null, sendStatus = null, sendError = null)
                        .also { repo.keepDraft(it); rememberDraft(it) }
                }
                if (fresh == null) {
                    drafts = drafts.filterNot { it.draftId == saved.draftId }
                    announce(tr(R.string.editor_synced))
                } else {
                    openStoredDraft(fresh, chooseDate)
                    if (fresh.sendStatus == SendStatus.Conflict)
                        failure = Failure(Operation.Save, tr(R.string.text_the_entry_changed_on_the_server_copy_your), 409)
                    else if (fresh.sendStatus == SendStatus.Review) failure = Failure(Operation.Save, fresh.sendError ?: tr(R.string.outbox_review))
                }
            }
        } else openStoredDraft(saved, chooseDate)
    }

    private fun openStoredDraft(saved: EntryDraft, chooseDate: Boolean) {
        val base = saved.savedMoment
        val current = snapshot.moments.find { it.id == base?.id }
        val restored = if (base != null && current != null && current.photos.isNotEmpty()) {
            saved.copy(savedMoment = base.copy(photos = (current.photos + base.photos).distinctBy(JournalPhoto::id), mediaCount = current.mediaCount))
        } else saved
        openEditor(Overlay.Write(restored.date, checkIn = restored.checkIn, moment = restored.savedMoment, prompt = restored.prompt, draft = restored, chooseDate = chooseDate))
    }

    fun keepDraft(screen: Overlay.Write) = perform(Operation.Draft) {
        val entry = checkNotNull(editor).draft().copy(sendStatus = null, sendTicket = null)
        val previous = drafts.find { it.draftId == entry.draftId }
        repo.keepDraft(entry)
        rememberDraft(entry)
        previous?.picks?.filter { it !in entry.picks }?.forEach { forgetUnusedPhoto(it) }
        closeEditor(screen)
        announce(tr(R.string.text_draft_saved_on_this_device))
    }

    internal var deferredRemoval by mutableStateOf<DeferredRemoval?>(null)
        private set

    internal fun requestDraftRemoval(draft: EntryDraft) {
        if (draft.canDeferRemoval()) deferredRemoval = DeferredRemoval.Draft(draft)
        else deleteDraft(draft)
    }

    internal fun requestRemoval(moment: Moment) {
        if (server == null && tab == Tab.Journal && readParent == null) {
            deferredRemoval = DeferredRemoval.Demo(moment)
            overlay = null
        } else delete(moment)
    }

    internal fun finishRemoval(expected: DeferredRemoval, undo: Boolean) {
        if (deferredRemoval !== expected) return
        deferredRemoval = null
        if (undo || busy || overlay != null || tab != Tab.Journal) return
        when (expected) {
            is DeferredRemoval.Draft -> if (expected.value in drafts) deleteDraft(expected.value)
            is DeferredRemoval.Demo -> if (server == null && expected.value in snapshot.moments) delete(expected.value)
        }
    }

    fun deleteDraft(expected: EntryDraft) = perform(Operation.Draft) {
        if (expected !in drafts) return@perform
        val photos = (expected.picks + editor?.stagedFiles.orEmpty()).distinctBy { it.id }
        recoveryLock.lock()
        try {
            // A pending recovery write must finish before both local copies are removed.
            val removed = Outbox.lock.withLock {
                val stored = repo.savedDraft(expected.draftId)
                if (stored != null) repo.discardDraft(expected.draftId)
                stored != null
            }
            if (!removed && expected.sendTicket != null) {
                drafts = drafts.filterNot { it.draftId == expected.draftId }
                announce(tr(R.string.outbox_synced))
                return@perform
            }
            drafts = drafts.filterNot { it.draftId == expected.draftId }
            editor?.undoFiles?.close()
            editor = null
            if (overlay is Overlay.Write) overlay = writingParent
        } finally {
            recoveryLock.unlock()
        }
        photos.forEach { forgetUnusedPhoto(it) }
        announce(tr(R.string.text_draft_deleted))
    }

    fun keepConflictCopy() = perform(Operation.Draft) {
        val session = checkNotNull(editor)
        val saved = session.draft()
        val text = session.document.copy(runs = session.document.runs.filter { it.embed == null })
        val copy = saved.copy(
            title = saved.title + tr(R.string.text_copy_573),
            body = text.plain,
            rich = text,
            savedMoment = null,
            pendingPost = null,
            serverDraftIntent = false, sendTicket = null, sendStatus = null, importUnconfirmed = false,
            checkIn = false,
            picks = emptyList(),
            immichAssets = emptyList(),
            removals = emptyList(),
            draftId = java.util.UUID.randomUUID().toString(),
        )
        repo.keepDraft(saved)
        rememberDraft(saved)
        repo.keepDraft(copy)
        rememberDraft(copy)
        session.undoFiles.close()
        session.stagedFiles.filterNot { it in saved.picks }.forEach { forgetUnusedPhoto(it) }
        editor = null; overlay = null
        announce(tr(R.string.text_text_saved_as_a_local_draft_copy))
    }

    fun save(screen: Overlay.Write, asServerDraft: Boolean = false, overwriteConflict: Boolean = false,
             confirmedResend: PendingPost? = null, confirmedImport: Boolean = false) = perform(Operation.Save) {
        val session = checkNotNull(editor)
        if (session.importUnconfirmed && session.immichAssets.isNotEmpty() && !confirmedImport) {
            session.confirmImportRetry = true
            return@perform
        }
        session.importUnconfirmed = false
        val sender = EntrySubmission(repo, snapshot, ownsCheckpoint(session), { draft ->
            recoveryLock.withLock { repo.keepDraft(draft); rememberDraft(draft) }
        }, ::updateMoment, ::forgetUnusedPhoto, { moment, job -> observeImport(moment, job) })
        val result = Outbox.lock.withLock {
            if (server != null) {
                val draft = session.draft()
                session.loggedAt = draft.loggedAt ?: if (session.committed == null) postTime(draft.date, null, draft.loggedZone ?: snapshot.zoneId) else null
                session.serverDraftIntent = asServerDraft || session.serverDraftIntent
                session.sendTicket = java.util.UUID.randomUUID().toString()
                session.sendStatus = SendStatus.Waiting
                Outbox.schedule(getApplication(), repo.owner, session.original.draftId, checkNotNull(session.sendTicket))
                recoveryLock.withLock { repo.keepDraft(session.draft()); rememberDraft(session.draft()) }
                sender.checkpoint = true
            }
            try {
                if (server != null && (snapshot.cached || repo.wifi.defaultNetwork() == null)) {
                    finishQueued(screen, session)
                    return@perform
                }
                val sent = sender.send(session, screen.checkIn, asServerDraft, overwriteConflict, confirmedResend)
                if (sent == null) {
                    if (server != null) {
                        pauseSend(session, SendStatus.Review)
                    }
                    return@perform
                }
                if (sender.checkpoint) {
                    repo.discardDraft(session.original.draftId)
                    drafts = drafts.filterNot { it.draftId == session.original.draftId }
                }
                sent
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) {
                if (server != null) {
                    val status = sendFailureStatus(e, session.importUnconfirmed, wifi.defaultNetwork() == null)
                    if (status == SendStatus.Waiting) {
                        finishQueued(screen, session)
                        return@perform
                    }
                    pauseSend(session, status)
                }
                throw e
            }
        }
        clearRecovery(session.original.draftId)
        session.undoFiles.close()
        session.stagedFiles.forEach { forgetUnusedPhoto(it) }
        val (moment, sendAsDraft, reachedGoals) = result
        editor = null
        overlay = if (sendAsDraft) Overlay.Library(LibrarySection.Drafts, parent = Overlay.Library())
            else if (screen.moment != null || moment.photos.isNotEmpty()) Overlay.Read(moment) else null
        val confirmation = tr(when {
            sendAsDraft -> R.string.text_draft_saved_on_the_server
            server != null -> R.string.save_confirmed_on_server
            else -> R.string.save_confirmed_on_device
        })
        announce(if (reachedGoals.isEmpty()) confirmation else "$confirmation " + tr(R.string.m8_goal_reached, reachedGoals.joinToString { LibrarySection.Goals.labelFor(it) }))
    }


    private suspend fun pauseSend(session: WritingSession, status: SendStatus) {
        session.sendStatus = status
        session.sendTicket = null
        val draft = session.draft()
        repo.keepDraft(draft)
        rememberDraft(draft)
    }

    private suspend fun finishQueued(screen: Overlay.Write, session: WritingSession) {
        val draft = session.draft()
        repo.keepDraft(draft)
        rememberDraft(draft)
        closeEditor(screen)
        announce(tr(R.string.outbox_waiting))
    }

    private suspend fun updateMoment(moment: Moment, contextChanged: Boolean = false) {
        snapshot = snapshot.copy(moments = listOf(moment) + snapshot.moments.filterNot { it.id == moment.id })
        if (!repo.cacheConfirmedMoment(snapshot, moment, contextChanged)) loadFailure = tr(R.string.offline_cache_write_failed)
        if (contextChanged) refreshOfflineMemberships(force = true)
    }

    fun startVoice(session: WritingSession) = perform(Operation.Media) {
        if (editor !== session || recordingVoice || session.picks.size >= 10 ||
            snapshot.mediaFormats?.permits("capture.m4a") == false) {
            return@perform
        }
        val generation = ++voiceGeneration
        val ticket = repo.beginVoice(session.draft(), session.changed)
        var checkpoint: VoiceCheckpoint? = null
        var started = false
        try {
            if (generation != voiceGeneration || editor !== session) return@perform
            @Suppress("DEPRECATION") val recorder = android.media.MediaRecorder()
            try {
                recorder.setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
                recorder.setOutputFormat(android.media.MediaRecorder.OutputFormat.AAC_ADTS)
                recorder.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioChannels(1)
                recorder.setAudioSamplingRate(44100)
                recorder.setAudioEncodingBitRate(96000)
                recorder.setMaxFileSize(49L * 1024 * 1024)
                checkpoint = VoiceCheckpoint(ticket, getApplication<Application>().cacheDir)
                recorder.setOutputFile(checkpoint.descriptor)
                recorder.setOnInfoListener { current, what, _ ->
                    if (voice?.recorder === current && what == android.media.MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) finishVoice()
                }
                recorder.setOnErrorListener { current, _, _ -> if (voice?.recorder === current) finishVoice() }
                recorder.prepare()
                recorder.start()
                checkpoint.start()
                voice = VoiceRecording(ticket, session, recorder, checkpoint)
                started = true
            } finally { if (!started) recorder.release() }
        } finally {
            if (!started) try { checkpoint?.close() } finally { repo.releaseVoice(ticket, discard = true) }
        }
    }

    fun finishVoice(keep: Boolean = true) {
        voiceGeneration++
        val current = voice ?: return
        voice = null
        voiceFinishing = true
        // ON_STOP or a recorder callback can arrive while a different operation is completing.
        viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            try {
                current.stop()
                if (keep) {
                    androidx.compose.runtime.snapshotFlow { operation == null }.first { it }
                    recoveryLock.withLock {
                        val pick = repo.finishVoice(current.ticket, current.session.draft())
                        if (pick == null) announce(tr(R.string.text_the_recording_was_too_short))
                        else if (editor === current.session) current.session.stagePhotos(listOf(pick))
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { announce(tr(R.string.voice_recovery_retry)) }
            finally {
                try { repo.releaseVoice(current.ticket, discard = !keep) }
                finally { voiceFinishing = false }
            }
        }
    }

    fun pickCapture(uri: Uri, file: java.io.File) = perform(Operation.Media) {
        try {
            val session = checkNotNull(editor)
            require(session.picks.size < 10) { tr(R.string.text_select_up_to_ten_files_at_a_time) }
            val pick = repo.pickPhoto(uri, snapshot.mediaFormats)
            session.stagePhotos(listOf(pick))
        } finally { file.delete() }
    }

    internal fun insertMediaChoices(session: WritingSession, choices: List<MediaChoice>, onInserted: () -> Unit) {
        if (editor !== session || choices.isEmpty()) return
        perform(Operation.Media) {
            val attached = (session.immichAssets.map { it.id } + session.committed?.photos.orEmpty().mapNotNull { it.immichId }).toMutableSet()
            val device = mutableSetOf<Uri>()
            val selection = choices.filter { choice ->
                when (choice) {
                    is MediaChoice.Device -> device.add(choice.uri)
                    is MediaChoice.Immich -> attached.add(choice.asset.id)
                }
            }
            val remaining = (10 - session.picks.size).coerceAtLeast(0)
            require(device.size <= remaining) { tr(R.string.editor_remaining_files, remaining) }
            val cloudSlots = (100 - session.immichAssets.size).coerceAtLeast(0)
            require(selection.size - device.size <= cloudSlots) { tr(R.string.editor_remaining_files, cloudSlots) }
            if (selection.isEmpty()) return@perform
            repo.withPickedMedia(device, snapshot.mediaFormats) { copies ->
                recoveryLock.withLock {
                    if (editor !== session) throw CancellationException("The writing session changed")
                    val target = session.selectionFrame(selection, copies)
                    val recovery = session.draft().copy(body = target.document.plain,
                        rich = target.document.takeUnless { session.original.checkIn }, picks = target.picks, immichAssets = target.immichAssets)
                    repo.keepDraft(recovery, recovery = true)
                    session.applyMediaFrame(target)
                }
            }
            onInserted()
        }
    }

    fun pickPhotos(uris: List<Uri>) = pickPhotos(uris) {}

    fun pickPhotos(uris: List<Uri>, onFinished: () -> Unit) {
        if (uris.isEmpty() || busy) {
            onFinished()
            return
        }
        perform(Operation.Media) {
            try {
                val session = checkNotNull(editor)
                require(uris.size <= 10 - session.picks.size) { tr(R.string.editor_remaining_files, (10 - session.picks.size).coerceAtLeast(0)) }
                val copies = mutableListOf<PickedPhoto>()
                try {
                    for (uri in uris) copies += repo.pickPhoto(uri, snapshot.mediaFormats)
                } finally {
                    session.stagePhotos(copies)
                }
            } finally {
                onFinished()
            }
        }
    }

    private suspend fun forgetUnusedPhoto(photo: PickedPhoto) {
        if (drafts.any { draft -> draft.picks.any { it.id == photo.id } }) return
        if (server == null && snapshot.moments.any { moment -> moment.photos.any { it.local?.id == photo.id } }) return
        repo.forgetPhoto(photo)
    }

    internal val playback = PlaybackStore(viewModelScope, getApplication<Application>().cacheDir, repo::preparePlayback)

    internal var mediaLibrary by mutableStateOf(MediaLibraryState())
        private set

    private val thumbnailCache = object : android.util.LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    suspend fun image(url: String?, local: PickedPhoto?, maxSide: Int): Bitmap? {
        if (maxSide > 512) return repo.photoBitmap(server, url, local, maxSide)
        val source = local?.id ?: url ?: return null
        return cachedThumbnail("$maxSide/$source") { repo.photoBitmap(server, url, local, maxSide) }
    }

    internal suspend fun personPhoto(id: String, url: String, revision: String?): Bitmap? =
        cachedThumbnail("person/$id/$revision/$url") { repo.personPhoto(id, url) }

    internal suspend fun updatePersonPhoto(id: String, uri: Uri?) = repo.updatePersonPhoto(id, uri)

    private suspend fun cachedThumbnail(source: String, load: suspend () -> Bitmap?): Bitmap? {
        val workspace = workspaceVersion
        val key = "$workspace/$source"
        thumbnailCache.get(key)?.let { return it }
        val bitmap = load()
        if (workspace != workspaceVersion) return null
        if (bitmap != null) thumbnailCache.put(key, bitmap)
        return bitmap
    }

    var pinFeedback by mutableIntStateOf(0)
        private set

    fun setPinned(moment: Moment) = perform(Operation.Pin) {
        require(!snapshot.cached) { tr(R.string.text_connect_to_the_server_to_pin_moments) }
        val updated = repo.setPinned(snapshot, moment, !moment.pinned)
        pinFeedback++
        updateMoment(updated)
        if ((overlay as? Overlay.Read)?.moment?.id == moment.id) overlay = Overlay.Read(updated)
    }

    fun reloadPhotos(moment: Moment) = perform(Operation.Media) {
        val updated = repo.refreshPhotos(moment)
        updateMoment(updated)
        if ((overlay as? Overlay.Read)?.moment?.id == updated.id) overlay = Overlay.Read(updated)
    }

    internal fun ownsCheckpoint(session: WritingSession): Boolean =
        drafts.any(session.original::ownsDraft)

    private fun observeImport(moment: Moment, id: String, remaining: Int = 12) {
        if (remaining == 0) return
        val initialWorkspace = workspaceVersion
        viewModelScope.launch {
            delay(3_000)
            if (workspaceVersion != initialWorkspace) return@launch
            if (busy) {
                observeImport(moment, id, remaining - 1)
            } else {
                perform(Operation.Media) {
                    val job = repo.immichJob(id)
                    val current = snapshot.moments.find { it.id == moment.id } ?: return@perform
                    val updated = repo.refreshPhotos(current)
                    updateMoment(updated)
                    if ((overlay as? Overlay.Read)?.moment?.id == moment.id) overlay = Overlay.Read(updated)
                    if (job.status in listOf("pending", "queued", "processing", "running", "accepted")) {
                        observeImport(moment, id, remaining - 1)
                    } else if (job.failed > 0 || job.status == "failed") {
                        announce(tr(R.string.text_immich_could_not_import_all_photos))
                    }
                }
            }
        }
    }

    fun openImmich() {
        if (busy || server == null) return
        overlay = Overlay.Immich
        loadImmich()
    }

    fun loadImmich() = perform(Operation.Immich) { immichStatus = repo.immichStatus() }

    fun connectImmich(url: String, key: String, mode: String, onConnected: () -> Unit) = perform(Operation.Immich) {
        immichStatus = repo.connectImmich(url, key, mode)
        onConnected()
        announce(tr(R.string.text_connected_to_immich))
    }

    fun changeImmichMode(mode: String) = perform(Operation.Immich) { immichStatus = repo.immichMode(mode) }

    fun syncImmich() = perform(Operation.Immich) {
        repo.syncImmich()
        immichStatus = repo.immichStatus()
        announce(tr(R.string.text_immich_sync_started))
    }

    fun disconnectImmich() = perform(Operation.Immich) {
        resetImmich()
        immichStatus = repo.disconnectImmich()
        announce(tr(R.string.text_disconnected_from_immich))
    }

    fun browseImmich(restart: Boolean = true) = perform(Operation.Immich) {
        if (restart) {
            immichPage = 0
            immichAssets = emptyList()
            immichMore = false
            immichStatus = repo.immichStatus()
        }
        if (immichStatus?.connected != true) return@perform
        val next = immichPage + 1
        val page = repo.immichPhotos(next, restart)
        immichPage = next
        immichAssets = (immichAssets + page.assets).distinctBy(ImmichAsset::id)
        immichMore = page.more
    }

    private fun resetImmich() {
        immichStatus = null
        immichAssets = emptyList()
        immichPage = 0
        immichMore = false
    }

    internal var undoTrash by mutableStateOf<TrashUndo?>(null)
        private set

    internal suspend fun loadTrash() = repo.trash()

    internal fun moveToTrash(moment: Moment) = perform(Operation.Delete) {
        if (server != null || (overlay as? Overlay.Read)?.moment != moment || deferredRemoval != null) return@perform
        val moved = repo.moveToTrash(moment)
        snapshot = snapshot.copy(moments = snapshot.moments.filterNot { it.id == moment.id })
        overlay = null
        undoTrash = TrashUndo(moved, tab)
    }

    internal fun finishTrashUndo(expected: TrashUndo, undo: Boolean) {
        if (undoTrash !== expected) return
        undoTrash = null
        if (!undo || server != null || overlay != null || tab != expected.tab) return
        viewModelScope.launch {
            val workspace = workspaceVersion
            androidx.compose.runtime.snapshotFlow { busy }.first { !it }
            if (workspace == workspaceVersion && server == null) restoreTrash(expected.item)
        }
    }

    internal fun restoreTrash(item: TrashedMoment) = perform(Operation.Delete) {
        check(server == null)
        repo.restoreTrash(item)
        snapshot = snapshot.copy(moments = listOf(item.moment) + snapshot.moments.filterNot { it.id == item.moment.id })
        announce(tr(R.string.trash_restored))
    }

    internal fun purgeTrash(item: TrashedMoment) = perform(Operation.Delete) {
        if (server != null || overlay != Overlay.Trash) return@perform
        repo.purgeTrash(item)
        thumbnailCache.evictAll()
        announce(tr(R.string.trash_deleted))
    }

    fun delete(moment: Moment) = perform(Operation.Delete) {
        repo.delete(snapshot, moment)
        snapshot = snapshot.copy(moments = snapshot.moments.filterNot { it.id == moment.id })
        refreshOfflineMemberships(force = true)
        overlay = readParent
        announce(tr(R.string.text_moment_deleted))
    }

    fun createJournal(title: String, icon: String?, onDone: () -> Unit) = perform(Operation.Journal) {
        snapshot = snapshot.copy(journals = snapshot.journals + repo.newJournal(title, icon))
        onDone()
        announce(tr(R.string.text_journal_created))
    }

    fun removeWriting(moment: Moment) = perform(Operation.Delete) {
        val remaining = repo.removeWriting(snapshot, moment)
        if (remaining == null) snapshot = snapshot.copy(moments = snapshot.moments.filterNot { it.id == moment.id })
        else updateMoment(remaining)
        refreshOfflineMemberships(force = true)
        overlay = remaining?.let(Overlay::Read) ?: readParent
        announce(tr(R.string.text_text_deleted))
    }

    internal val backupOwner: String? get() = if (server == null) null else repo.owner

    internal fun reminderAction(expected: BackupStatus, action: ReminderAction) = perform(Operation.ExportPdf) {
        val workspace = workspaceVersion
        val account = backupOwner
        val owner = expected.reminderOwner
        val app = getApplication<Application>()
        try {
            repo.accountRead {
                check(account == repo.owner.takeIf { repo.server != null })
                check(owner == null || owner == account)
                when (action) {
                    ReminderAction.Enable, ReminderAction.Disable ->
                        BackupPlan.setReminder(app, owner, expected, action == ReminderAction.Enable)
                    ReminderAction.Snooze -> {
                        check(owner == account)
                        BackupPlan.snoozeReminder(app, owner, expected)
                    }
                    ReminderAction.Open -> {
                        check(owner == account && BackupPlan.reminderStatus(app, owner) == expected)
                        check(expected.reminderDue(System.currentTimeMillis()))
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            if (workspace == workspaceVersion) announce(tr(R.string.backup_reminder_changed))
            return@perform
        }
        if (workspace != workspaceVersion || account != backupOwner) return@perform
        if (action == ReminderAction.Open && overlay == null && tab == Tab.Journal) overlay = Overlay.Backups()
        if (action == ReminderAction.Snooze) announce(tr(R.string.backup_reminder_snoozed))
    }

    internal fun inspectBackup(
        source: BackupInput, password: String, ready: (RestorePreview?) -> Unit,
    ) = perform(Operation.ExportPdf) {
        val preview = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                source.read(getApplication()) { repo.previewBackup(it, password) }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        ready(preview)
    }

    internal fun diaryFile(
        restoring: Boolean = false, action: suspend (Application, JournalData) -> String,
    ) = perform(Operation.ExportPdf) {
        val message = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                action(getApplication(), repo)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            announce(tr(if (restoring) R.string.backup_restore_error else R.string.backup_error))
            return@perform
        }
        // A connected workspace must not refresh the server or retry its outbox on a local restore.
        if (restoring && server == null) {
            snapshot = repo.load()
            readDraft(retryWaiting = false)
        }
        announce(message)
    }

    fun exportPdf(moment: Moment, uri: Uri) = perform(Operation.ExportPdf) {
        repo.savePdf(checkNotNull(moment.entryId), uri)
        announce(tr(R.string.text_pdf_saved))
    }

    internal suspend fun <T> accountRead(action: suspend () -> T): T = repo.accountRead(action)

    suspend fun api(path: String, method: String = "GET", body: Any? = null) = repo.api(path, method, body)

    internal suspend fun serverOptions(address: String, home: HomeWifi?) = repo.publicConfig(address, home)
    internal fun register(address: String, email: String, name: String, password: String, allowHttp: Boolean, home: HomeWifi?) = perform(Operation.Connect) {
        require(!ServerAddresses(address, home).needsHttpConsent || allowHttp) { tr(R.string.text_confirm_that_you_want_to_use_http_on) }
        repo.register(address, email, name, password, home)
        snapshot = repo.login(address, email, password, allowHttp, home)
        openAccount(email)
        announce(tr(R.string.text_account_created))
    }
    suspend fun downloadExport(id: String, uri: Uri) = repo.download("/export/$id/download", uri, "zip")
    suspend fun importArchive(uri: Uri, source: String) = repo.uploadArchive(uri, source)

    fun loadOlder() = perform(Operation.Load) {
        val cursor = snapshot.nextCursor ?: return@perform
        val page = repo.api("/moments?include_media=thumbnails&limit=100$cursor") as org.json.JSONObject
        snapshot = snapshot.copy(moments = (snapshot.moments + page.rows().map { it.toMoment() }).distinctBy(Moment::id),
            nextCursor = page.momentCursor()?.takeUnless { it == cursor })
        localAccessBlocked = false
        loadFailure = null
    }

    fun locationAction(block: suspend () -> Unit) = perform(Operation.Location, block)

    fun libraryAction(block: suspend () -> Unit) = perform(Operation.Library, block)
    suspend fun reloadLibrarySnapshot() {
        snapshot = repo.load()
        restoreTimelineJournals()
        refreshOfflineMemberships(force = true)
    }

    suspend fun updateContext(moment: Moment, contextChanged: Boolean) {
        val viewing = overlay as? Overlay.Context ?: return
        val previous = viewing.moment
        val sameText = moment.entryId != null && moment.entryId == previous.entryId &&
            moment.revision != null && moment.revision == previous.revision
        val updated = if (sameText && previous.rich != null) {
            moment.copy(rich = previous.rich, body = previous.body, photos = previous.photos)
        } else moment.copy(photos = previous.photos)
        updateMoment(updated, contextChanged)
        overlay = Overlay.Context(updated)
        val reached = newlyCompletedGoals(previous.goals, updated.goals)
        if (contextChanged && reached.isNotEmpty()) announce(tr(R.string.m8_goal_reached, reached.joinToString { LibrarySection.Goals.labelFor(it) }))
    }

    suspend fun readRemote(id: String) {
        (overlay as? Overlay.Library)?.let { readParent = it }
        val moment = (repo.api("/moments/$id") as org.json.JSONObject).toMoment()
        val detailed = repo.details(moment)
        updateMoment(detailed)
        overlay = Overlay.Read(detailed)
    }

    fun clearFailure() { failure = null }

    fun clearNotice(expected: String) {
        if (notice == expected) notice = null
    }

    private fun announce(message: String) { notice = message }

    private suspend fun openAccount(email: String) {
        val firstSignIn = choosingDiary
        switchWorkspace()
        finishDiaryChoice()
        overlay = null
        tab = if (firstSignIn) Tab.Journal else Tab.Settings
        readDraft()
        diaryOffer = diaryTransfer.offer(email.trim())
        if (diaryOffer != null) tab = Tab.Settings
    }

    private fun switchWorkspace() {
        diaryOffer = null
        deliveryRefresh = false
        deferredRemoval = null
        timelineJournals = TimelineJournals(hidden = repo.hiddenTimelineJournals)
        undoTrash = null
        drafts = emptyList()
        updateConnection()
        resetImmich()
        readParent = null
        writingParent = null
        thumbnailCache.evictAll()
        mediaLibrary = MediaLibraryState()
        workspaceVersion++
        dataReady = true
        localAccessBlocked = false
        loadFailure = null
        refreshOfflineMemberships()
    }

    override fun onCleared() {
        LocalTrashChanges.endEdit(this)
        voiceGeneration++
        voice?.let { try { it.stop() } catch (_: Exception) { /* Retry completed checkpoints on launch. */ }
            finally { repo.releaseVoice(it.ticket, discard = false) } }
        voice = null
        playback.clear()
        editor?.undoFiles?.close()
    }

    private fun rememberDraft(value: EntryDraft) {
        drafts = listOf(value) + drafts.filterNot { it.draftId == value.draftId }
    }

    private suspend fun readDraft(retryWaiting: Boolean = false) {
        val owner = repo.owner
        val queued = try {
            Outbox.lock.withLock {
                var message: String? = null
                val result = repo.restoreDrafts { recovered, empty, failed ->
                    message = when {
                        failed > 0 -> tr(R.string.voice_recovery_retry)
                        recovered > 0 -> tr(R.string.voice_recovery_done)
                        empty > 0 -> tr(R.string.text_the_recording_was_too_short)
                        else -> null
                    }
                }
                message?.let(::announce)
                drafts = result
                result.filter { it.sendStatus == SendStatus.Waiting }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            announce(tr(R.string.text_could_not_open_the_saved_draft))
            return
        }
        // A delivery can complete while WorkManager is acknowledging another request.
        // Publish the shelf above and never replace subsequent worker updates with that older list.
        for (draft in queued) {
            val ticket = draft.sendTicket ?: continue
            try { Outbox.schedule(getApplication(), owner, draft.draftId, ticket) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { announce(tr(R.string.outbox_schedule_failed)) }
            // WorkManager may be backing off after a denial. Share its lock and recheck
            // the owner and ticket before sending, leaving the durable job in place.
            if (retryWaiting) viewModelScope.launch { deliverEntry(repo, owner, draft.draftId, ticket) }
        }
    }

    private fun perform(task: Operation, action: suspend () -> Unit) {
        if (busy || recordingVoice) return
        if (snapshot.cached && task in setOf(Operation.Library, Operation.Delete, Operation.Journal, Operation.Immich)) {
            failure = Failure(task, tr(R.string.text_connect_to_the_server_and_refresh_your_journal))
            return
        }
        operation = task
        failure = null
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = when (e) {
                    is TrashEditConflict -> tr(R.string.trash_edit_conflict)
                    is TrashTransferConflict -> tr(R.string.trash_transfer_conflict)
                    is IllegalArgumentException -> e.message ?: tr(R.string.text_check_your_input)
                    is LocalNetworkPermissionRequired -> tr(R.string.local_network_reason)
                    is UnknownHostException -> tr(R.string.text_server_not_found_check_the_address)
                    is SocketTimeoutException, is ConnectException -> tr(R.string.text_the_server_is_not_responding_check_your_connection)
                    is SSLException -> tr(R.string.text_could_not_verify_the_server_s_tls_certificate)
                    is ServerException -> e.diagnostic?.message() ?: when (e.status) {
                        401 -> if (task == Operation.Connect) tr(R.string.text_the_email_address_or_password_was_rejected)
                            else tr(R.string.text_your_session_expired_sign_in_again_in_settings)
                        403 -> tr(R.string.text_your_account_does_not_have_permission_for_this)
                        404 -> if (task == Operation.Open || task == Operation.Delete) tr(R.string.text_this_moment_is_no_longer_available_on_the)
                            else tr(R.string.text_journiv_api_not_found_check_the_address_and)
                        409 -> tr(R.string.text_the_entry_changed_on_the_server_copy_your)
                        413 -> tr(R.string.text_the_file_exceeds_your_server_s_upload_limit)
                        415 -> tr(R.string.text_the_server_does_not_support_this_file_format)
                        422 -> tr(R.string.text_the_server_rejected_the_input_check_your_details)
                        429 -> tr(R.string.text_too_many_requests_wait_a_moment_and_try)
                        else -> tr(R.string.text_the_server_returned_an_error, e.status)
                    }
                    else -> if (task == Operation.Draft) tr(R.string.text_could_not_update_the_draft_your_text_is)
                        else tr(R.string.text_could_not_complete_the_action_try_again)
                }
                val blocked = e is LocalNetworkPermissionRequired
                if (task == Operation.Load) {
                    localAccessBlocked = blocked
                    loadFailure = message
                } else failure = Failure(task, message, (e as? ServerException)?.status, blocked)
            } finally {
                operation = null
            }
        }
    }
}

val Snapshot.timeline: List<Moment>
    get() = moments.sortedWith(compareByDescending<Moment> { it.date }.thenByDescending { it.time })
