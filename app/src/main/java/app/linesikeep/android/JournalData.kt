package app.linesikeep.android

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.security.DigestInputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import kotlinx.coroutines.ensureActive
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Mood(val id: String, val name: String, val face: Int, val colorValue: Long? = null)
data class Journal(val id: String, val name: String, val icon: String? = null, val color: String? = null)

internal fun JSONObject.toJournal(nameKey: String = "title"): Journal =
    Journal(getString("id"), getString(nameKey), textOrNull("icon")?.takeIf { it.isNotBlank() }, textOrNull("color"))
data class Prompt(val text: String, val id: String? = null, val personal: Boolean = false)
data class Moment(
    val id: String,
    val date: LocalDate,
    val title: String = "",
    val body: String = "",
    val moodId: String? = null,
    val journalId: String? = null,
    val entryId: String? = null,
    val time: String = "",
    val revision: String? = null,
    val rich: RichDocument? = null,
    val photos: List<JournalPhoto> = emptyList(),
    val mediaCount: Int = 0,
    val mediaError: Boolean = false,
    val pinned: Boolean = false,
    val note: String = "",
    val zone: String = "",
    val labels: List<String> = emptyList(),
    val place: String = "",
    val weather: String = "",
    val promptId: String? = null,
    val promptText: String? = null,
    val draftEntry: Boolean = false,
    val publicId: String? = null,
    val tagNames: List<String> = emptyList(),
    val draftStatusKnown: Boolean = true,
    val placeJson: String? = null,
    val people: Map<String, String> = emptyMap(),
    val activities: Map<String, String> = emptyMap(),
    val linkedMoodIds: Set<String> = emptySet(),
    val tags: Map<String, String> = emptyMap(),
    val goals: Map<String, String> = emptyMap(),
    val personalPrompt: Boolean = false,
)
data class Snapshot(val moments: List<Moment>, val moods: List<Mood>, val journals: List<Journal>, val prompt: Prompt, val cached: Boolean = false,
    val weekStart: Int = 0, val clock: String = "system", val zoneId: String = ZoneId.systemDefault().id,
    val plus: Boolean = false, val nextCursor: String? = null, val archivedSearchJournals: List<Journal> = emptyList(),
    val mediaFormats: MediaFormats? = null, val sentIds: Set<String> = emptySet(), val localAccessBlocked: Boolean = false)
internal object ContextKind {
    const val TAGS = "tags"
    const val PEOPLE = "people"
    const val ACTIVITIES = "activities"
    const val PLACE = "place"
    const val WEATHER = "weather"

    // Earlier releases stored display labels in drafts and saved picker state.
    fun fromStored(value: String): String = when (value) {
        "Tags" -> TAGS
        "Personen" -> PEOPLE
        "Aktivitäten" -> ACTIVITIES
        "Ort" -> PLACE
        "Wetter" -> WEATHER
        else -> value
    }
}

data class ContextChoice(
    val kind: String, val id: String, val name: String,
    val remove: Boolean = false, val data: String? = null,
) {
    fun json() = JSONObject().put("kind", kind).put("id", id).put("name", name)
        .put("remove", remove).put("data", data)

    companion object {
        fun fromJson(json: JSONObject) = ContextChoice(
            ContextKind.fromStored(json.getString("kind")), json.recordId, json.getString("name"),
            json.optBoolean("remove"), json.textOrNull("data"),
        )
    }
}

data class EntryDraft(
    val date: LocalDate,
    val title: String,
    val body: String,
    val journalId: String?,
    val moodId: String?,
    val prompt: Prompt?,
    val rich: RichDocument? = null,
    val picks: List<PickedPhoto> = emptyList(),
    val immichAssets: List<ImmichAsset> = emptyList(),
    val savedMoment: Moment? = null,
    val loggedAt: String? = null,
    val additions: List<ContextChoice> = emptyList(),
    val removals: List<JournalPhoto> = emptyList(),
    val draftId: String = java.util.UUID.randomUUID().toString(),
    val pendingPost: PendingPost? = null,
    val serverDraftIntent: Boolean = false,
    val checkIn: Boolean = false,
    val sendTicket: String? = null,
    val sendStatus: SendStatus? = null,
    val importUnconfirmed: Boolean = false,
    val sendError: String? = null,
    val loggedZone: String? = null,
)

internal class ServerException(val status: Int, val diagnostic: ConnectionDiagnostic? = null) :
    IOException(diagnostic?.message() ?: tr(R.string.text_server_status, status))

/** A missing resource already satisfies an explicit deletion. Other server errors must reach the UI. */
internal inline fun <T> ifServerResourcePresent(request: () -> T): T? = try {
    request()
} catch (error: ServerException) {
    if (error.status == 404 || error.status == 410) null else throw error
}


private const val DEMO_PHOTO_ID = "73f0f23c-c26c-4e8b-80fa-75632f184bd9"
// Preserve the original storage identifier of the device workspace.
private const val DEVICE_OWNER = "demo"
// All instances share the same files. Invalidate their draft reads on restore under photoStorageLock.
private var restoreRevision = 0L
private val activeRestores = mutableSetOf<File>()
// A second ViewModel can share the directory with a live editor in the same process.
private var checkedColdStartPhotos = false
private val readCacheLock = Any()

private val fallbackPrompt: Prompt get() = Prompt(tr(R.string.text_what_made_you_feel_good_today))
private val deviceMoods: List<Mood> get() = listOf(
    Mood("great", tr(R.string.text_very_good), 4), Mood("good", tr(R.string.text_good), 3), Mood("okay", tr(R.string.text_okay), 2),
    Mood("low", tr(R.string.text_low), 1), Mood("hard", tr(R.string.text_struggling), 0),
)
private val deviceJournals: List<Journal> get() = listOf(Journal("personal", tr(R.string.text_personal)), Journal("gratitude", tr(R.string.text_gratitude)))

class JournalData(context: Context) {
    internal val wifi = WifiRouting(context)
    private val localAccess = { hasLocalNetworkAccess(context) }
    private val transport = JournalTransport(localAccess, route = { wifi.target(it, account.addresses) })
    internal val backupTransport get() = transport
    private fun signInTransport(addresses: ServerAddresses) =
        JournalTransport(localAccess, route = { wifi.target(it, addresses) })
    private val diary = EncryptedFile(File(context.filesDir, "device-diary"), "journiv-device-diary")
    private val demoFile = AtomicFile(File(context.filesDir, "demo.json"))
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val vault = EncryptedFile(File(context.filesDir, "server-session"), "journiv-server-session")
    private val files = context.filesDir
    private val resolver = context.contentResolver
    private val cache = context.cacheDir
    internal val backupCache get() = cache
    private val photoFiles = PhotoFiles(File(files, "photos"), context.contentResolver)
    private fun draftFile(recovery: Boolean = false, owner: String = account.owner) = EncryptedFile(
        File(files, (if (recovery) "recovery-" else "draft-") + owner),
        "journiv-local-drafts",
    )
    private val accounts = AccountSessions()
    private val accountTransition = Mutex()
    private val operationAccount = ThreadLocal<AccountSession>()
    private val account: AccountSession get() = operationAccount.get() ?: accounts.current
    val server: String? get() = account.server
    internal val owner get() = account.owner
    internal val addresses get() = account.addresses

    internal var hiddenTimelineJournals: Set<String>
        get() = preferences.getStringSet("timeline.hidden.$owner", emptySet()).orEmpty().toSet()
        set(value) { preferences.edit { putStringSet("timeline.hidden.$owner", value.toSet()) } }

    internal fun formatUsage(): FormatUsage {
        val key = "editor.formats.$owner"
        return FormatUsage(preferences.getString(key, null).orEmpty()) { history ->
            preferences.edit { putString(key, history) }
        }
    }

    private suspend fun <T> sessionIO(session: AccountSession = account, action: suspend () -> T): T {
        val value = withContext(Dispatchers.IO + operationAccount.asContextElement(session)) {
            session.checkValid()
            try { action() } finally { session.checkValid() }
        }
        session.checkValid()
        return value
    }

    internal suspend fun <T> accountRead(action: suspend () -> T): T = sessionIO(action = action)

    private fun <T> withCurrentSession(action: () -> T): T = accounts.whileValid(account, action)

    internal var palette: JournalPalette
        get() = JournalPalette.restore(preferences.getString("colorPalette", null),
            preferences.getBoolean("dynamicColors", false), android.os.Build.VERSION.SDK_INT >= 31)
        set(value) { preferences.edit { putString("colorPalette", value.key) } }

    private fun Journal.localJson() = JSONObject().put("id", id).put("title", name).put("icon", icon)

    // Access only under photoStorageLock. Keep the old file until the encrypted copy is readable.
    private fun readDiary(): JSONObject {
        diary.read()?.let { return it }
        val legacy = try {
            JSONArray(demoFile.readFully().decodeToString())
        } catch (_: java.io.FileNotFoundException) {
            null
        }
        // Generated examples had no timestamp. Saving an edited example always supplied one.
        val entries = legacy?.objects().orEmpty().filterNot {
            it.optString("id") in setOf("demo-1", "demo-2", "demo-3") && it.optString("logged_at_utc").isBlank()
        }
        val value = JSONObject().put("moments", JSONArray(entries))
            .put("journals", JSONArray(deviceJournals.map { it.localJson() }))
        if (legacy != null) {
            diary.write(value)
            check(diary.read()?.toString() == value.toString())
            demoFile.delete()
        }
        return value
    }

    internal suspend fun exportDiary(filter: ExportFilter, format: DiaryFormat, output: java.io.OutputStream) = sessionIO {
        synchronized(photoStorageLock) {
            check(server == null)
            exportCollection(readDiary(), filter, format, output) { PrivateMedia.open(File(File(files, "photos"), it)) }
        }
    }

    internal suspend fun backup(key: ArchiveKey, drafts: Boolean, output: java.io.OutputStream) = withContext(Dispatchers.IO) {
        synchronized(photoStorageLock) {
            val saved = if (drafts) loadShelf(DEVICE_OWNER) else null
            val value = readDiary()
            val shelf = saved?.let { archiveShelf(it, value.trashMomentIds()) } ?: DraftShelf(emptyList(), null).json()
            val payload = JSONObject().put("journals", value.getJSONArray("journals"))
                .put("moments", value.getJSONArray("moments")).put("shelf", shelf)
            DiaryArchive.write(output, key, payload) { PrivateMedia.open(File(File(files, "photos"), it)) }
        }
    }

    internal suspend fun previewBackup(input: java.io.InputStream, password: String): RestorePreview =
        readBackup(input, password, null)

    internal suspend fun restoreBackup(input: java.io.InputStream, password: String, preview: RestorePreview): RestoreCount =
        readBackup(input, password, preview).count

    // Reopen and authenticate on confirmation. No password, diary or temporary media lives in the preview.
    private suspend fun readBackup(
        input: java.io.InputStream, password: String, confirmed: RestorePreview?,
    ): RestorePreview = withContext(Dispatchers.IO) {
        val staging = File(files, "restore-" + UUID.randomUUID())
        synchronized(photoStorageLock) {
            check(staging.mkdir())
            activeRestores.add(staging)
        }
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            val archive = DiaryArchive.read(DigestInputStream(input, hash), password, staging)
            val context = kotlinx.coroutines.currentCoroutineContext()
            context.ensureActive()
            synchronized(photoStorageLock) {
                val shelf = loadShelf(DEVICE_OWNER)
                mergeArchive(readDiary(), shelf, archive, staging, File(files, "photos"), hash.digest(), confirmed) { data ->
                    context.ensureActive()
                    diary.write(data)
                    restoreRevision++
                }
            }
        } finally {
            synchronized(photoStorageLock) { activeRestores.remove(staging) }
            staging.deleteRecursively()
        }
    }

    internal suspend fun deviceDiary(): Snapshot = sessionIO {
        synchronized(photoStorageLock) {
            val value = readDiary()
            Snapshot(value.getJSONArray("moments").objects().map { it.toMoment() }, deviceMoods,
                value.getJSONArray("journals").objects().map { it.toJournal() }, fallbackPrompt)
        }
    }

    private fun transferFile(): EncryptedFile {
        check(server != null)
        return EncryptedFile(File(files, "transfer-$owner"), "journiv-diary-transfers")
    }

    internal suspend fun transferHistory(): JSONObject = sessionIO {
        synchronized(photoStorageLock) { transferFile().read() ?: JSONObject() }
    }

    internal suspend fun storeTransfer(history: JSONObject) = sessionIO {
        synchronized(photoStorageLock) { transferFile().write(history) }
    }

    internal suspend fun trash(): List<TrashedMoment> = sessionIO {
        check(server == null && owner == DEVICE_OWNER)
        synchronized(photoStorageLock) { readDiary().listTrash() }
    }

    internal suspend fun moveToTrash(moment: Moment): TrashedMoment = sessionIO {
        // A copy in another window must finish or checkpoint before we decide if this row can move.
        Outbox.lock.withLock {
            synchronized(photoStorageLock) {
                check(server == null && owner == DEVICE_OWNER)
                // Replay a pending restore before reading the diary it may rewrite.
                val shelf = loadShelf()
                val ids = setOf(moment.id)
                if (shelf.saved.any { it.editsTrashedMoment(ids) } || shelf.recovery?.editsTrashedMoment(ids) == true ||
                    voiceDrafts(voiceDirectory()).any { it.editsTrashedMoment(ids) }
                ) throw TrashEditConflict()
                if (transferHistories(storageNames()).any { it.has(moment.id) && it.getJSONObject(moment.id).has("draft") })
                    throw TrashTransferConflict()
                val value = readDiary()
                val moved = value.moveToTrash(moment)
                LocalTrashChanges.commitMove(moment.id) { commitTrash(value) }
                moved
            }
        }
    }

    internal suspend fun restoreTrash(item: TrashedMoment) = takeFromTrash(item, restore = true)

    internal suspend fun purgeTrash(item: TrashedMoment) = takeFromTrash(item, restore = false)

    private suspend fun takeFromTrash(item: TrashedMoment, restore: Boolean) = sessionIO {
        synchronized(photoStorageLock) {
            check(server == null && owner == DEVICE_OWNER)
            val value = readDiary()
            val row = value.takeFromTrash(item, restore)
            val removed = LocalPhotoReferences()
            if (!restore) removed.collectMoment(row)
            commitTrash(value)
            if (removed.ids.isNotEmpty()) {
                // If any owner is unreadable, cold-start cleanup can try again later.
                val retained = try { durablePhotoIds() } catch (_: Exception) { return@synchronized }
                for (id in removed.ids) {
                    if (id in retained || PhotoUndoFiles.isHeldElsewhere(id)) continue
                    if (runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false))
                        File(File(files, "photos"), id).delete()
                }
            }
        }
    }

    private fun commitTrash(value: JSONObject) {
        withCurrentSession { diary.write(value) }
        // AtomicFile can report a failed rename only through the value visible on reopening.
        check(diary.read()?.toString() == value.toString())
        LocalTrashChanges.revision.value++
    }

    // An editor can predate a restore in another window. Patch only its row in the latest diary.
    private fun updateLocal(id: String?, change: (JSONObject) -> JSONObject?): Moment? = synchronized(photoStorageLock) {
        val value = readDiary()
        val rows = value.getJSONArray("moments").objects().toMutableList()
        val index = if (id == null) -1 else rows.indexOfFirst { it.getString("id") == id }
        val row = if (id == null) JSONObject().put("id", UUID.randomUUID().toString())
            else rows.getOrNull(index) ?: throw IOException("Device moment no longer exists")
        val changed = change(row)
        when {
            id == null -> rows.add(0, checkNotNull(changed))
            changed == null -> rows.removeAt(index)
            else -> rows[index] = changed
        }
        val result = changed?.toMoment()
        diary.write(value.put("moments", JSONArray(rows)))
        result
    }

    private fun JSONObject.putLocalPhotos(photos: List<JournalPhoto>): JSONObject {
        val existing = optJSONArray("media")?.objects().orEmpty().associateBy { it.getString("id") }
        val media = photos.map { photo ->
            existing[photo.id] ?: requireNotNull(photo.local).let {
                JSONObject().put("id", it.id).put("original_filename", it.name).put("local", it.json())
            }
        }
        return put("media", JSONArray(media)).put("media_count", media.size)
    }

    // AtomicFile reads use the base path even when only its backup exists.
    private fun storageNames(): List<String> {
        val names = files.list() ?: throw IOException("Cannot inspect local draft storage")
        return names.map { it.removeSuffix(".bak").removeSuffix(".new") }.distinct()
    }

    private fun transferHistories(names: List<String>) = names.asSequence().filter { it.startsWith("transfer-") }.map {
        EncryptedFile(File(files, it), "journiv-diary-transfers").read()
            ?: throw IOException("Incomplete transfer history")
    }

    private fun voiceDrafts(directory: File) = VoiceTicket.stored(directory).asSequence().map {
        voiceMetadata(it).read() ?: throw IOException("Incomplete voice metadata")
    }

    // Inspect every owner, including legacy recovery files, before touching the shared photo directory.
    private fun durablePhotoIds(): Set<String> {
        val bases = storageNames()
        val references = LocalPhotoReferences()
        if ("device-diary" in bases) {
            val data = checkNotNull(diary.read())
            data.getJSONArray("moments").objects().forEach { references.collectMoment(it) }
            data.trashedMoments().forEach(references::collectMoment)
            data.optJSONObject(RESTORED_SHELF)?.let(references::collectShelf)
        }
        if ("demo.json" in bases) {
            JSONArray(demoFile.readFully().decodeToString()).objects().forEach { references.collectMoment(it) }
        }
        for (name in bases) {
            if (!name.startsWith("draft-") && !name.startsWith("recovery-")) continue
            val row = EncryptedFile(File(files, name), "journiv-local-drafts").read()
                ?: throw IOException("Incomplete local draft storage")
            references.collectShelf(row)
        }
        for (history in transferHistories(bases)) {
            for (id in history.keys()) {
                val receipt = history.getJSONObject(id)
                if (receipt.has("draft")) references.collectShelf(receipt.getJSONObject("draft"))
            }
        }
        if ("voice" in bases) {
            val owners = File(files, "voice").listFiles() ?: throw IOException("Cannot inspect voice storage")
            for (directory in owners) voiceDrafts(directory).forEach(references::collectShelf)
        }
        return references.ids + DEMO_PHOTO_ID
    }

    private fun cleanColdStartPhotos() = synchronized(photoStorageLock) {
        if (checkedColdStartPhotos) return@synchronized
        // At first open only. A capture handed to an external camera may still be active.
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        File(cache, "capture").listFiles().orEmpty().filter {
            it.isFile && it.name.startsWith("Lines-I-Keep-") && it.lastModified() < cutoff
        }.forEach { it.delete() }
        // A killed process cannot finish its finally block. Leave any new, concurrent restore alone.
        files.listFiles().orEmpty().filter {
            it.isDirectory && it.name.matches(Regex("restore-[a-f0-9-]{36}")) && it !in activeRestores
        }.forEach { it.deleteRecursively() }
        cache.listFiles().orEmpty().filter {
            it.isFile && it.name.startsWith("journal-photo-") && it.name.endsWith(".tmp")
        }.forEach { it.delete() }
        val directory = File(files, "photos")
        val migrated = File(files, "media-v1-ready")
        val all = if (directory.exists()) directory.listFiles() ?: return@synchronized else emptyArray()
        all.filter { it.name.startsWith("sealing-") && it.name.endsWith(".part") && it.lastModified() < cutoff }
            .forEach { it.delete() }
        val photos = all.filter {
            it.isFile && runCatching { UUID.fromString(it.name).toString() == it.name }.getOrDefault(false)
        }
        if (photos.isEmpty()) {
            checkedColdStartPhotos = true
            runCatching { migrated.createNewFile() }
            return@synchronized
        }
        // Unknown schemas, incomplete writes or an unavailable Keystore must preserve all photos.
        val retained = try { durablePhotoIds() } catch (_: Exception) { return@synchronized }
        photos.filterNot { it.name in retained }.forEach { it.delete() }
        checkedColdStartPhotos = true
        if (migrated.exists()) return@synchronized
        photos.filter { it.name in retained }.forEach {
            try { PrivateMedia.migrate(it) } catch (_: Exception) {
                // Storage or Keystore may be unavailable. Never discard the original.
                checkedColdStartPhotos = false
            }
        }
        if (checkedColdStartPhotos) runCatching { migrated.createNewFile() }
    }

    private var checkedRestoreRevision = -1L

    private fun finishRestore(owner: String) {
        if (owner != DEVICE_OWNER || checkedRestoreRevision == restoreRevision) return
        val data = readDiary()
        data.optJSONObject(RESTORED_SHELF)?.let { pending ->
            draftFile(owner = DEVICE_OWNER).write(pending)
            draftFile(true, DEVICE_OWNER).clear()
            data.remove(RESTORED_SHELF)
            diary.write(data)
        }
        checkedRestoreRevision = restoreRevision
    }

    private fun loadShelf(owner: String = account.owner): DraftShelf {
        finishRestore(owner)
        val stored = draftFile(owner = owner).read()
        return DraftShelf.decode(stored, if (stored?.optInt("draft_schema") == 2) null else draftFile(true, owner).read())
    }

    private fun writeShelf(shelf: DraftShelf) {
        finishRestore(account.owner)
        // Once the new envelope exists a legacy recovery file can never supersede it.
        draftFile().write(shelf.json())
        draftFile(true).clear()
        if (shelf.saved.isEmpty() && shelf.recovery == null) draftFile().clear()
    }

    private fun voiceDirectory() = File(File(files, "voice"), account.owner)
    private fun voiceMetadata(ticket: VoiceTicket) = EncryptedFile(ticket.metadata, "journiv-local-drafts")

    // Keep an older orphaned edit recoverable while excluding every row still in Trash.
    private fun checkEditSource(draft: EntryDraft) {
        val source = draft.savedMoment ?: return
        if (owner == DEVICE_OWNER && source.id in readDiary().trashMomentIds())
            throw TrashEditConflict()
    }

    internal suspend fun beginVoice(draft: EntryDraft, changed: Boolean): VoiceTicket {
        var reserved: VoiceTicket? = null
        try {
            return sessionIO {
                synchronized(photoStorageLock) {
                    checkEditSource(draft)
                    val dir = voiceDirectory()
                    if (!dir.mkdirs() && !dir.isDirectory) throw IOException("Voice storage unavailable")
                    val ticket = VoiceTicket(dir, UUID.randomUUID().toString())
                    val row = encodeDraft(draft)
                    if (changed) writeShelf(loadShelf().store(row, autosave = true))
                    voiceMetadata(ticket).write(row)
                    VoiceTicket.active.add(ticket.metadata)
                    reserved = ticket
                    ticket
                }
            }
        } catch (e: Exception) {
            // Cancellation can arrive after the IO commit, before the recorder receives its ticket.
            reserved?.let { releaseVoice(it, discard = true) }
            throw e
        }
    }

    private fun clearVoice(ticket: VoiceTicket) {
        if (ticket.audio.exists() && !ticket.audio.delete()) throw IOException("Could not release voice recording")
        if (ticket.frames.exists() && !ticket.frames.deleteRecursively()) throw IOException("Could not release voice checkpoints")
        voiceMetadata(ticket).clear()
    }

    internal fun releaseVoice(ticket: VoiceTicket, discard: Boolean) = synchronized(photoStorageLock) {
        try { if (discard) clearVoice(ticket) }
        finally { VoiceTicket.active.remove(ticket.metadata) }
        Unit
    }

    // The recording stays in its account directory until the attachment and the draft are durable.
    private fun attachVoice(ticket: VoiceTicket, draft: EntryDraft, live: Boolean): PickedPhoto? {
        check(ticket.directory == voiceDirectory())
        checkEditSource(draft)
        val pick = ticket.picked
        val shelf = loadShelf()
        if ((shelf.saved + listOfNotNull(shelf.recovery)).any { row ->
            row.optJSONArray("picks")?.objects()?.any { it.optString("id") == pick.id } == true
        }) {
            clearVoice(ticket)
            return pick
        }
        val target = photoFiles.file(pick)
        target.parentFile?.mkdirs()
        if (!ticket.recover(cache, target)) {
            target.delete()
            clearVoice(ticket)
            return null
        }
        val attached = draft.copy(picks = draft.picks + pick)
        writeShelf(shelf.store(encodeDraft(attached), autosave = live))
        clearVoice(ticket)
        return pick
    }

    internal suspend fun finishVoice(ticket: VoiceTicket, draft: EntryDraft): PickedPhoto? = sessionIO {
        synchronized(photoStorageLock) { attachVoice(ticket, draft, live = true) }
    }

    internal suspend fun restoreDrafts(report: (Int, Int, Int) -> Unit): List<EntryDraft> = sessionIO {
        synchronized(photoStorageLock) {
            var recovered = 0
            var empty = 0
            var failed = 0
            for (ticket in VoiceTicket.pending(voiceDirectory())) {
                try {
                    val initial = voiceMetadata(ticket).read() ?: continue
                    val current = loadShelf()
                    val row = (listOfNotNull(current.recovery) + current.saved).firstOrNull {
                        it.textOrNull("draft_id") == initial.textOrNull("draft_id")
                    } ?: initial
                    if (attachVoice(ticket, decodeDraft(row), live = false) == null) empty++ else recovered++
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { failed++ } // A locked shelf or a full disk can be retried after restart.
            }
            report(recovered, empty, failed)
            val shelf = loadShelf()
            val restored = shelf.recovery?.let { shelf.store(it, autosave = false) } ?: shelf
            val entries = restored.saved.map(::decodeDraft)
            if (restored !== shelf) writeShelf(restored)
            entries
        }
    }

    internal fun decodeDraft(json: JSONObject): EntryDraft =
        EntryDraft(
            LocalDate.parse(json.getString("date")), json.getString("title"), json.getString("body"),
            json.textOrNull("journalId"), json.textOrNull("moodId"),
            json.textOrNull("prompt")?.let { Prompt(it, json.textOrNull("promptId"), json.optBoolean("personalPrompt")) },
            json.optJSONObject("delta")?.let { RichDocument.fromDelta(it) },
            json.optJSONArray("picks")?.objects()?.map(PickedPhoto::from).orEmpty(),
            json.optJSONArray("immich")?.objects()?.map {
                ImmichAsset(it.getString("id"), it.optString("title"), null, it.optBoolean("photo", true))
            }.orEmpty(),
            json.optJSONObject("savedMoment")?.let { row ->
                row.toMoment().copy(draftStatusKnown = row.optBoolean("draft_status_known", false))
            }, json.textOrNull("loggedAt"),
            json.optJSONArray("additions")?.objects().orEmpty().map(ContextChoice::fromJson),
            json.optJSONArray("removals")?.objects().orEmpty().map(JournalPhoto::parse),
            // Earlier versions had one encrypted draft slot per account.
            draftId = json.textOrNull("draft_id") ?: "legacy-slot",
            sendTicket = json.textOrNull("send_ticket"),
            sendStatus = SendStatus.entries.find { it.name == json.textOrNull("send_status") },
            sendError = json.textOrNull("send_error"), loggedZone = json.textOrNull("logged_timezone"),
            importUnconfirmed = json.optBoolean("import_unconfirmed"),
            pendingPost = json.optJSONObject("pending_post")?.let(PendingPost::parse), serverDraftIntent = json.optBoolean("server_draft_intent"), checkIn = json.optBoolean("check_in"),
        )

    internal fun encodeDraft(draft: EntryDraft): JSONObject =
        JSONObject().put("send_error", draft.sendError).put("send_ticket", draft.sendTicket).put("send_status", draft.sendStatus?.name)
            .put("import_unconfirmed", draft.importUnconfirmed).put("pending_post", draft.pendingPost?.json()).put("server_draft_intent", draft.serverDraftIntent).put("check_in", draft.checkIn).put("draft_id", draft.draftId).put("date", draft.date.toString())
            .put("title", draft.title).put("body", draft.body).put("journalId", draft.journalId)
            .put("moodId", draft.moodId).put("prompt", draft.prompt?.text).put("promptId", draft.prompt?.id)
            .put("personalPrompt", draft.prompt?.personal)
            .put("delta", draft.rich?.toDelta()).put("loggedAt", draft.loggedAt).put("logged_timezone", draft.loggedZone)
            .put("additions", JSONArray(draft.additions.map(ContextChoice::json)))
            .put("picks", JSONArray(draft.picks.map(PickedPhoto::json)))
            .put("removals", JSONArray(draft.removals.map { photo ->
                JSONObject().put("id", photo.id).put("original_filename", photo.name).put("media_type", photo.mediaKind).put("local", photo.local?.json())
            }))
            .put("immich", JSONArray(draft.immichAssets.map { JSONObject().put("id", it.id).put("title", it.title).put("photo", it.photo) }))
            .put("savedMoment", draft.savedMoment?.let { moment ->
                JSONObject().put("id", moment.id).put("logged_date_tz", moment.date.toString())
                    .put("logged_at_utc", moment.time).put("logged_timezone", moment.zone).put("note", moment.note)
                    .put("primary_mood_id", moment.moodId).put("is_pinned", moment.pinned).put("prompt_id", moment.promptId)
                    .put("draft_status_known", moment.draftStatusKnown).putSearchSubjects(moment)
                    .put("location_json", moment.placeJson?.let(::JSONObject) ?: JSONObject().put("name", moment.place))
                    .put("media_count", moment.mediaCount).put("media", JSONArray(moment.photos.map { photo ->
                        JSONObject().put("id", photo.id).put("original_filename", photo.name).put("media_type", photo.mediaKind)
                            .put("upload_status", photo.status).put("local", photo.local?.json())
                            .put("origin", photo.immichId?.let { JSONObject().put("external_id", it) })
                    }))
                    .put("entry", JSONObject().put("id", moment.entryId).put("title", moment.title)
                        .put("content_plain_text", moment.body).put("content_delta", moment.rich?.toDelta())
                        .put("journal_id", moment.journalId).put("is_draft", moment.draftEntry).put("updated_at", moment.revision))
            })


    internal suspend fun savedDraft(id: String): EntryDraft? = sessionIO {
        synchronized(photoStorageLock) { loadShelf().saved.firstOrNull { (it.textOrNull("draft_id") ?: "legacy-slot") == id }?.let(::decodeDraft) }
    }

    suspend fun keepDraft(draft: EntryDraft, recovery: Boolean = false) = sessionIO {
        synchronized(photoStorageLock) {
            checkEditSource(draft)
            writeShelf(loadShelf().store(encodeDraft(draft), recovery))
        }
    }

    /** The UI acknowledges the history step after the new upload queue and file links are durable. */
    internal suspend fun commitMediaEdit(
        files: PhotoUndoFiles, before: List<PickedPhoto>, target: EntryDraft, changed: Boolean,
    ) = sessionIO {
        synchronized(photoStorageLock) {
            checkEditSource(target)
            val added = target.picks - before.toSet()
            val removed = before - target.picks.toSet()
            val recreated = mutableListOf<File>()
            try {
                for (pick in added) {
                    val file = photoFiles.file(pick)
                    if (files.materialize(pick, file)) recreated += file
                }
                val shelf = loadShelf()
                val next = if (changed) shelf.store(encodeDraft(target), autosave = true)
                    else shelf.discard(target.draftId, recoveryOnly = true)
                if (shelf != next) writeShelf(next)
            } catch (e: Exception) {
                // AtomicFile may have committed even when a subsequent cleanup failed.
                val referenced = try { durablePhotoIds() } catch (_: Exception) { null }
                if (referenced != null) recreated.filterNot { it.name in referenced }.forEach { it.delete() }
                throw e
            }
            files.releaseRestored(added)
            if (removed.isNotEmpty()) {
                // A damaged or locked shelf must never trigger deletion of another draft's bytes.
                val referenced = try { durablePhotoIds() } catch (_: Exception) { return@synchronized }
                for (pick in removed) {
                    if (pick.id !in referenced) {
                        try { files.unlink(pick, photoFiles.file(pick)) } catch (_: IOException) {
                            // Redo can still use the intact named file; cold-start cleanup can retry.
                        }
                    }
                }
            }
        }
    }

    suspend fun discardDraft(id: String, recoveryOnly: Boolean = false) = sessionIO {
        synchronized(photoStorageLock) {
            val shelf = loadShelf()
            val next = shelf.discard(id, recoveryOnly)
            if (next != shelf) writeShelf(next)
        }
    }

    suspend fun discardAllDrafts() = sessionIO {
        synchronized(photoStorageLock) { writeShelf(DraftShelf(emptyList(), null)) }
    }

    internal suspend fun restoreIdentity() = accountTransition.withLock {
        withContext(Dispatchers.IO) {
            if (accounts.current.server == null) {
                val data = vault.read() ?: return@withContext
                val saved = ServerAddresses.read(data)
                val url = saved.external
                val token = data.getString("refresh")
                val restored = AccountSession(url, data.textOrNull("owner") ?: accountKey(url, token), AccountTokens(token, null), saved.home)
                accounts.activate(restored) {}
            }
        }
    }

    suspend fun restore(): Snapshot? {
        restoreIdentity()
        withContext(Dispatchers.IO) { personPhotoScratch.cleanAbandoned(cache); cleanColdStartPhotos() }
        return if (server == null) null else load()
    }

    internal suspend fun <T> inCurrentAccount(block: suspend () -> T): T {
        val session = account
        return withContext(operationAccount.asContextElement(session)) { session.checkValid(); block() }
    }

    internal suspend fun login(address: String, email: String, password: String, allowHttp: Boolean, home: HomeWifi? = null): Snapshot = accountTransition.withLock {
        withContext(Dispatchers.IO) {
            val url = normalizedServerAddress(address)
                ?: throw IllegalArgumentException(tr(R.string.text_enter_the_address_of_your_journiv_instance))
            val addresses = ServerAddresses(url, home)
            require(!addresses.needsHttpConsent || allowHttp) { tr(R.string.text_confirm_that_you_want_to_use_http_on) }
            val result = signInTransport(addresses).request(url, "/auth/login", "POST", JSONObject().put("email", email.trim()).put("password", password)) as JSONObject
            val token = result.getString("refresh_token")
            val candidate = AccountSession(url, accountKey(url, token, result.optJSONObject("user")?.textOrNull("id")),
                AccountTokens(token, result.getString("access_token")), home)
            val snapshot = sessionIO(candidate) { loadServer() }
            accounts.activate(candidate) { persistSession(candidate, checkNotNull(candidate.tokens)) }
            snapshot
        }
    }

    private fun persistSession(session: AccountSession, tokens: AccountTokens, addresses: ServerAddresses = checkNotNull(session.addresses)) {
        vault.write(addresses.writeTo(JSONObject().put("refresh", tokens.refresh).put("owner", session.owner)))
    }

    internal suspend fun changeAddresses(next: ServerAddresses, allowHttp: Boolean) = accountTransition.withLock {
        val session = account
        require(!next.needsHttpConsent || allowHttp) { tr(R.string.text_confirm_that_you_want_to_use_http_on) }
        withContext(Dispatchers.IO) {
            // Use the same lock order as token rotation. Neither update can overwrite the other.
            session.changeAddresses(next) { tokens ->
                accounts.whileValid(session) { persistSession(session, tokens, next) }
            }
        }
    }

    suspend fun disconnect() = accountTransition.withLock {
        withContext(Dispatchers.IO) {
            accounts.activate(AccountSession(null, DEVICE_OWNER)) {
                if (server != null) synchronized(readCacheLock) { cacheFile().clear() }
                vault.clear()
            }
        }
    }

    suspend fun load(): Snapshot = sessionIO {
        cleanColdStartPhotos()
        if (server == null) deviceDiary() else loadWithCache()
    }

    private fun cacheFile() = EncryptedFile(File(files, "reads-" + account.owner), "journiv-local-reads")

    internal suspend fun refreshOfflineMemberships(force: Boolean) = sessionIO {
        if (server == null) return@sessionIO
        val saved = withCurrentSession { synchronized(readCacheLock) { cacheFile().read() } } ?: return@sessionIO
        val generation = saved.textOrNull(OfflineMemberships.generationKey) ?: return@sessionIO
        val moments = saved.getJSONArray("moments").objects().map { it.toMoment() }
        val journalIds = saved.getJSONArray("journals").objects().mapTo(mutableSetOf()) { it.recordId }
        val index = OfflineMemberships.refresh(moments, saved.optJSONObject(OfflineMemberships.indexKey), force, journalIds) { path ->
            api(path)
        } ?: return@sessionIO
        writeReadCache { current ->
            // Re-read the latest document under the account lock. Reader/editor writes
            // during the scan may have changed full text or evicted an old moment.
            current?.takeIf { it.textOrNull(OfflineMemberships.generationKey) == generation }
                ?.put(OfflineMemberships.indexKey, index)
        }
        Unit
    }

    private fun loadWithCache(): Snapshot = try {
        loadServer()
    } catch (e: IOException) {
        if (e is ServerException || e is javax.net.ssl.SSLException &&
            !transientTransportFailure(e, wifi.defaultNetwork() == null)) throw e
        withCurrentSession { synchronized(readCacheLock) { cacheFile().read() } }?.let(ReadCache::decode)
            ?.copy(localAccessBlocked = e is LocalNetworkPermissionRequired) ?: throw e
    }

    private fun loadServer(): Snapshot {
        val journals = (authorized("/journals/") as JSONArray).objects().map {
            it.toJournal()
        }
        val moods = (authorized("/moods/") as JSONArray).objects()
            .filter { it.optBoolean("is_active", true) }
            .map { Mood(it.getString("id"), it.getString("name"), (it.optInt("score", 3) - 1).coerceIn(0, 4),
                (it.opt("color_value") as? Number)?.toLong()) }
        val firstPage = authorized("/moments?include_media=thumbnails&limit=100") as JSONObject
        val moments = firstPage.rows().map { it.toMoment() }
        val data = try {
            authorized("/prompts/daily") as? JSONObject
        } catch (e: ServerException) {
            if (e.status !in setOf(403, 404)) throw e
            null
        }
        val prompt = data?.takeUnless { it.isNull("text") }?.toPrompt() ?: fallbackPrompt
        fun optional(path: String): JSONObject? = try { authorized(path) as? JSONObject }
            catch (e: ServerException) { if (e.status in listOf(403,404)) null else throw e }
        val preferences = optional("/users/me/settings")
        val mediaFormats = try {
            optional("/media/formats")?.let(MediaFormats::parse)
        } catch (_: IOException) {
            // Keep the last known upload policy when only this optional endpoint is unavailable.
            withCurrentSession { synchronized(readCacheLock) { cacheFile().read() } }
                ?.optJSONObject("media_formats")?.let(MediaFormats::parse)
        }
        val capability = optional("/instance/config")?.optJSONObject("plus")
        val snapshot = Snapshot(moments.distinctBy(Moment::id), moods, journals, prompt,
            weekStart = preferences?.optInt("start_of_week_day", 0)?.coerceIn(0,6) ?: 0,
            clock = preferences?.optString("time_format", "system") ?: "system",
            zoneId = preferences?.textOrNull("time_zone") ?: ZoneId.systemDefault().id,
            mediaFormats = mediaFormats, nextCursor = firstPage.momentCursor(),
            plus = capability?.optBoolean("available") == true && capability.optString("tier") in listOf("supporter", "believer"))
        var sentIds = emptySet<String>()
        writeReadCache { previous -> ReadCache.encode(snapshot, previous).also { sentIds = ReadCache.sentIds(it) } }
        return snapshot.copy(sentIds = sentIds)
    }

    suspend fun details(moment: Moment): Moment = sessionIO {
        if (server == null) return@sessionIO moment
        var updated = moment.entryId?.let {
            val entry = authorized("/entries/$it") as JSONObject
            val body = entry.textOrNull("content_plain_text") ?: moment.body
            moment.copy(
                title = entry.textOrNull("title").orEmpty(), body = body,
                revision = entry.textOrNull("updated_at"), draftEntry = entry.getBoolean("is_draft"), draftStatusKnown = true,
                publicId = entry.textOrNull("public_id")?.takeIf { entry.optBoolean("is_published") },
                rich = RichDocument.fromDelta(entry.optJSONObject("content_delta"), body),
            )
        } ?: moment
        moment.promptId?.let { id ->
            try {
                val question = authorized("/prompts/$id") as JSONObject
                updated = updated.copy(promptText = question.textOrNull("text"), personalPrompt = !question.isNull("user_id"))
            }
            catch (_: IOException) { /* Prompt context is optional. */ }
        }
        val detailed = try {
            val photos = getPhotos(moment.id)
            updated.copy(photos = photos, mediaCount = photos.size, mediaError = false, rich = updated.rich?.forSubmission(photos))
        } catch (_: IOException) {
            updated.copy(mediaError = true)
        }
        detailed
    }

    suspend fun save(
        snapshot: Snapshot, existing: Moment?, date: LocalDate, title: String, body: String,
        journalId: String?, moodId: String?, promptId: String?, rich: RichDocument?, loggedAtOverride: String?, asDraft: Boolean = false, overwriteConflict: Boolean = false,
        placeChange: ContextChoice? = null, loggedZone: String? = null, devicePhotos: List<JournalPhoto>? = null,
    ): Moment = sessionIO {
        val zone = momentZone(existing?.zone, loggedZone ?: snapshot.zoneId)
        val hasEntry = journalId != null
        val place = placeChange?.takeUnless { it.remove }?.data?.let(::JSONObject)
        if (server == null) {
            return@sessionIO checkNotNull(updateLocal(existing?.id) { row ->
                val time = loggedAtOverride ?: row.optString("logged_at_utc").takeIf(String::isNotBlank) ?: postTime(date, null, zone.id)
                row.put("logged_date_tz", date.toString()).put("logged_at_utc", time)
                    .put("logged_timezone", zone.id).put("primary_mood_id", moodId)
                if (placeChange != null) row.put("location_json", place)
                if (devicePhotos != null) row.putLocalPhotos(devicePhotos)
                if (hasEntry) {
                    val entry = row.optJSONObject("entry") ?: JSONObject().put("id", row.getString("id"))
                    row.put("entry", entry.put("title", title).put("content_plain_text", body)
                        .put("content_delta", rich?.toDelta()).put("journal_id", journalId))
                } else {
                    row.remove("entry")
                    row.put("note", body)
                }
            })
        }
        val momentChanges = JSONObject()
        if (placeChange != null) {
            momentChanges.put("location_json", place ?: JSONObject.NULL)
                .put("latitude", place?.getDouble("latitude") ?: JSONObject.NULL)
                .put("longitude", place?.getDouble("longitude") ?: JSONObject.NULL)
        }
        if (promptId != null && existing != null && promptId != existing.promptId) momentChanges.put("prompt_id", promptId)
        if (loggedAtOverride != null) {
            momentChanges.put("logged_at_utc", loggedAtOverride).put("logged_date_tz", date.toString())
                .put("logged_timezone", zone.id)
        }
        if (existing != null && moodId != existing.moodId) {
            val latest = authorized("/moments/${existing.id}") as JSONObject
            val pairs = latest.getJSONArray("mood_activity").objects().mapNotNull { item ->
                val previousMood = item.optJSONObject("mood")?.recordId
                val nextMood = if (previousMood != null && previousMood == existing.moodId) moodId else previousMood
                JSONObject().put("mood_id", nextMood).put("activity_id", item.optJSONObject("activity")?.recordId)
                    .takeIf { it.length() != 0 }
            }.toMutableList()
            if (moodId != null && pairs.none { it.optString("mood_id") == moodId }) pairs += JSONObject().put("mood_id", moodId)
            momentChanges.put("primary_mood_id", moodId ?: JSONObject.NULL)
                .put("mood_activity", JSONArray(pairs.distinctBy { it.optString("mood_id") to it.optString("activity_id") }))
        }
        if (existing != null && existing.entryId == null) {
            if (hasEntry) momentChanges.put("entry_create", JSONObject().put("journal_id", journalId).put("title", title)
                .put("content_delta", (rich ?: RichDocument.plain(body)).toDelta()))
            else if (body != existing.body) momentChanges.put("note", body)
            if (momentChanges.length() == 0) return@sessionIO existing
            val changed = (authorized("/moments/${existing.id}", "PUT", momentChanges) as JSONObject).toMoment()
            return@sessionIO changed.copy(rich = rich, body = body, photos = existing.photos)
        }
        if (existing?.entryId != null) {
            // Legacy caches omitted is_draft. Resolve the real status before publishing or skipping a save.
            val currentDraft = if (existing.draftStatusKnown) existing.draftEntry else {
                val entry = authorized("/entries/${existing.entryId}") as JSONObject
                if (!overwriteConflict && (existing.revision == null || existing.revision != entry.textOrNull("updated_at"))) throw ServerException(409)
                entry.getBoolean("is_draft")
            }
            if (currentDraft == asDraft && momentChanges.length() == 0 && existing.title == title && existing.journalId == journalId && existing.rich == rich)
                return@sessionIO existing.copy(draftEntry = currentDraft, draftStatusKnown = true)
            val update = JSONObject().put("title", title).put("is_draft", asDraft)
            if (!overwriteConflict) existing.revision?.let { update.put("expected_updated_at", it) }
            if (existing.rich != rich) update.put("content_delta", (rich ?: RichDocument.plain(body)).toDelta())
            if (existing.journalId != journalId) update.put("journal_id", journalId)
            val saved = if (momentChanges.length() > 0) {
                momentChanges.put("entry_update", update)
                val changed = (authorized("/moments/${existing.id}", "PUT", momentChanges) as JSONObject).toMoment()
                changed.copy(rich = rich, body = body, photos = existing.photos)
            } else {
                val entry = authorized("/entries/${existing.entryId}", "PUT", update) as JSONObject
                existing.copy(title = title, body = body, journalId = journalId,
                    revision = entry.textOrNull("updated_at"), rich = rich, draftEntry = entry.getBoolean("is_draft"), draftStatusKnown = true)
            }
            val removed = existing.rich?.runs.orEmpty().mapNotNull(DeltaRun::mediaSource).toSet() -
                rich?.runs.orEmpty().mapNotNull(DeltaRun::mediaSource).toSet()
            if (removed.isEmpty()) return@sessionIO saved
            // Journiv removes orphaned moment media during the entry update.
            return@sessionIO try {
                val photos = getPhotos(existing.id)
                saved.copy(photos = photos, mediaCount = photos.size, mediaError = false)
            } catch (_: IOException) {
                val kept = existing.photos.filterNot { photo -> removed.any(photo::matchesEmbed) }
                saved.copy(photos = kept, mediaCount = (existing.mediaCount - existing.photos.size + kept.size).coerceAtLeast(0),
                    mediaError = true)
            }
        }
        val loggedAt = postTime(date, loggedAtOverride, zone.id)
        val payload = momentChanges.put("logged_at_utc", loggedAt)
            .put("logged_date_tz", date.toString()).put("logged_timezone", zone.id)
        if (moodId != null) {
            payload.put("primary_mood_id", moodId)
            payload.put("mood_activity", JSONArray().put(JSONObject().put("mood_id", moodId)))
        }
        promptId?.let { payload.put("prompt_id", it) }
        if (hasEntry) {
            payload.put("entry", JSONObject().put("journal_id", journalId).put("title", title)
                .put("content_delta", (rich ?: RichDocument.plain(body)).toDelta()))
        } else if (body.isNotBlank()) {
            payload.put("note", body)
        }
        (authorized("/moments", "POST", payload) as JSONObject).toMoment().copy(rich = rich, body = body)
    }

    suspend fun setPinned(snapshot: Snapshot, moment: Moment, pinned: Boolean): Moment = sessionIO {
        if (server == null) {
            checkNotNull(updateLocal(moment.id) { it.put("is_pinned", pinned) })
        } else {
            val result = authorized("/moments/${moment.id}", "PUT", JSONObject().put("is_pinned", pinned)) as JSONObject
            require(result.getString("id") == moment.id && result.getBoolean("is_pinned") == pinned) {
                tr(R.string.text_the_server_did_not_confirm_the_change_refresh)
            }
            moment.copy(pinned = pinned)
        }
    }

    suspend fun momentsAt(date: LocalDate, time: String): List<Moment> = sessionIO {
        val matches = mutableListOf<Moment>()
        val seen = mutableSetOf<String>()
        var cursor: String? = null
        val instant = Instant.parse(time)
        do {
            val page = authorized("/moments?start_date=$date&end_date=$date&include_empty=true&include_drafts=true&limit=200${cursor.orEmpty()}") as JSONObject
            matches += page.rows().map { it.toMoment() }.filter {
                runCatching { Instant.parse(it.time) }.getOrNull() == instant
            }
            cursor = page.momentCursor()
            check(cursor == null || seen.add(cursor)) { tr(R.string.post_retry_lookup_failed) }
        } while (cursor != null)
        matches.distinctBy(Moment::id)
    }

    suspend fun uploadAttempt(moment: Moment, pick: PickedPhoto, asDraft: Boolean): PendingPost = sessionIO {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        PrivateMedia.open(photoFiles.file(pick)).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        val ids = getPhotos(moment.id).mapTo(mutableSetOf(), JournalPhoto::id)
        PendingPost(moment.date, moment.time, digest.digest().hexDigest(), ids, pick.id, asDraft)
    }

    suspend fun uploadedMatches(momentId: String, attempt: PendingPost): List<JournalPhoto> = sessionIO {
        val rows = (authorized("/moments/$momentId/media") as JSONArray).objects()
        attempt.newMatches(rows, { it.recordId }, { it.textOrNull("checksum")?.lowercase() }).map(JournalPhoto::parse)
    }

    private fun getPhotos(momentId: String) =
        (authorized("/moments/$momentId/media") as JSONArray).objects().map(JournalPhoto::parse)

    suspend fun pickPhoto(uri: Uri, formats: MediaFormats? = null) = sessionIO {
        cleanColdStartPhotos()
        photoFiles.pick(uri, formats)
    }

    /** Copy the complete batch before the editor commits its recovery snapshot. */
    internal suspend fun withPickedMedia(uris: Set<Uri>, formats: MediaFormats?, commit: suspend (Map<Uri, PickedPhoto>) -> Unit) {
        val copies = linkedMapOf<Uri, PickedPhoto>()
        try {
            for (uri in uris) copies[uri] = pickPhoto(uri, formats)
            commit(copies)
        } catch (failure: Exception) {
            // A cancelled or failed shelf write can have committed. Keep any referenced files.
            withContext(kotlinx.coroutines.NonCancellable) {
                copies.values.forEach { forgetPhoto(it) }
            }
            throw failure
        }
    }

    suspend fun forgetPhoto(photo: PickedPhoto) = sessionIO {
        synchronized(photoStorageLock) {
            if (PhotoUndoFiles.isHeldElsewhere(photo.id)) return@synchronized
            val referenced = try { durablePhotoIds() } catch (_: Exception) { return@synchronized }
            if (photo.id !in referenced) photoFiles.remove(photo)
        }
    }

    suspend fun photoBitmap(serverUrl: String?, signed: String?, local: PickedPhoto?, maxSide: Int): Bitmap? =
        sessionIO {
            if (local != null) return@sessionIO PrivateMedia.readFile(photoFiles.file(local), cache) { decodeJournalImage(it, maxSide) }
            val address = if (serverUrl != null && signed != null) signedPhotoAddress(serverUrl, signed) else null
            if (address == null) return@sessionIO null
            PlaybackFile(cache).use { scratch ->
                val temporary = scratch.path
                transport.journalRequest(address, isJson = false).use { response ->
                    val body = response.body
                    if (!response.isSuccessful || body.contentType()?.type != "image") return@sessionIO null
                    body.byteStream().use { source -> temporary.outputStream().use { source.copyLimitedTo(it) } }
                }
                decodeJournalImage(temporary, maxSide)
            }
        }

    internal suspend fun preparePlayback(photo: JournalPhoto, scratch: PlaybackFile?): Uri = sessionIO {
        photo.local?.let {
            val path = checkNotNull(scratch).path
            PrivateMedia.open(photoFiles.file(it)).use { source -> path.outputStream().use { out -> source.copyTo(out) } }
            return@sessionIO Uri.fromFile(path)
        }
        val host = checkNotNull(server)
        val address = resolvePlaybackAddress(photo, host) { id ->
            (authorized("/media/$id/sign") as JSONObject).getString("signed_url")
        } ?: throw IOException(tr(R.string.text_no_media_url))
        val file = checkNotNull(scratch)
        val call = transport.journalCall(address, isJson = false)
        copyPlayback(call, file.path)
        Uri.fromFile(file.path)
    }

    suspend fun attachPhoto(snapshot: Snapshot, moment: Moment, photo: PickedPhoto): JournalPhoto = sessionIO {
        val url = server
        if (url == null) {
            val local = JournalPhoto.local(photo)
            updateLocal(moment.id) { row ->
                row.putLocalPhotos((row.toMoment().photos + local).distinctBy(JournalPhoto::id))
            }
            return@sessionIO local
        }
        val file = photoFiles.file(photo)
        if (!file.isFile) throw IllegalArgumentException(tr(R.string.text_the_selected_photo_is_no_longer_available_on))
        val response = PrivateMedia.readFile(file, cache) { plain ->
            withAuthorization { token ->
                val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("moment_id", moment.id)
                    .addFormDataPart("file", photo.name, plain.asRequestBody(photo.mime.toMediaType()))
                    .build()
                transport.journalRequest("$url/api/v1/media/upload", "POST", body, token).use { it.readJson() } as JSONObject
            }
        }
        JournalPhoto.parse(response)
    }

    suspend fun removePhoto(snapshot: Snapshot, moment: Moment, photo: JournalPhoto) = sessionIO {
        if (server == null) {
            updateLocal(moment.id) { row -> row.putLocalPhotos(row.toMoment().photos.filterNot { it.id == photo.id }) }
            photo.local?.let { forgetPhoto(it) }
        } else {
            try {
                authorized("/media/${photo.id}", "DELETE")
            } catch (error: ServerException) {
                if (error.status != 404) throw error
            }
        }
    }

    suspend fun immichStatus(): ImmichStatus = sessionIO { immichState() }

    private fun immichState(): ImmichStatus {
        val json = authorized("/integrations/immich/status") as JSONObject
        return ImmichStatus(json.optString("status") == "connected" && json.optBoolean("is_active", true),
            json.optString("import_mode", "link_only"), json.textOrNull("last_error") ?: json.textOrNull("album_error"),
            json.textOrNull("last_synced_at"))
    }

    suspend fun connectImmich(url: String, key: String, mode: String): ImmichStatus = sessionIO {
        authorized("/integrations/connect", "POST", JSONObject().put("provider", "immich")
            .put("base_url", url.trim().ifEmpty { null }).put("credentials", JSONObject().put("api_key", key.trim()))
            .put("import_mode", mode))
        immichState()
    }

    suspend fun immichMode(mode: String): ImmichStatus = sessionIO {
        authorized("/integrations/immich/settings", "PUT", JSONObject().put("import_mode", mode))
        immichState()
    }

    suspend fun disconnectImmich(): ImmichStatus = sessionIO {
        authorized("/integrations/immich/disconnect", "DELETE")
        ImmichStatus(false)
    }

    suspend fun syncImmich() = sessionIO { authorized("/integrations/immich/sync", "POST") }

    suspend fun immichPhotos(page: Int, fresh: Boolean): ImmichPage = sessionIO {
        val json = authorized("/integrations/immich/assets?page=$page&limit=36&force_refresh=$fresh") as JSONObject
        val assets = json.getJSONArray("assets").objects().mapNotNull(ImmichAsset::fromServer)
        ImmichPage(assets, json.optBoolean("has_more"))
    }

    suspend fun importImmich(moment: Moment, assets: List<ImmichAsset>): ImmichImport = sessionIO {
        val json = authorized("/media/import-from-immich-async", "POST", JSONObject()
            .put("moment_id", moment.id).put("asset_ids", JSONArray(assets.map(ImmichAsset::id)))
            .put("assets", JSONArray(assets.map(ImmichAsset::importMetadata)))) as JSONObject
        ImmichImport(json.getString("job_id"), json.optJSONArray("media")?.objects()?.map(JournalPhoto::parse).orEmpty())
    }

    suspend fun immichJob(job: String): ImmichJob = sessionIO {
        val json = authorized("/media/import-jobs/$job") as JSONObject
        ImmichJob(json.optString("status").lowercase(), json.optInt("failed_items"))
    }

    suspend fun refreshPhotos(moment: Moment): Moment = sessionIO {
        if (server == null) return@sessionIO moment
        val photos = getPhotos(moment.id)
        moment.copy(photos = photos, mediaCount = photos.size, mediaError = false)
    }

    suspend fun delete(snapshot: Snapshot, moment: Moment) = sessionIO {
        if (server == null) {
            var photos = emptyList<JournalPhoto>()
            updateLocal(moment.id) { row ->
                photos = row.toMoment().photos
                null
            }
            photos.mapNotNull { it.local }.forEach { forgetPhoto(it) }
        } else {
            ifServerResourcePresent { authorized("/moments/${moment.id}", "DELETE") }
            removeCachedMoment(moment.id)
        }
        Unit
    }

    suspend fun newJournal(title: String, icon: String?): Journal = sessionIO {
        if (server == null) return@sessionIO synchronized(photoStorageLock) {
            val value = readDiary()
            val journals = value.getJSONArray("journals")
            require(journals.objects().none { it.getString("title").equals(title.trim(), true) }) {
                tr(R.string.local_journal_exists)
            }
            val journal = Journal(UUID.randomUUID().toString(), title.trim(), icon)
            journals.put(journal.localJson())
            diary.write(value)
            journal
        }
        val body = JSONObject().put("title", title).apply { putJournalIconChange(null, icon) }
        (authorized("/journals/", "POST", body) as JSONObject).toJournal()
    }

    suspend fun api(path: String, method: String = "GET", body: Any? = null): Any? = sessionIO {
        authorized(path, method, body)
    }

    internal suspend fun updatePersonPhoto(id: String, uri: Uri?): JSONObject = sessionIO {
        val path = "/people/${Uri.encode(id)}/profile-image"
        if (uri == null) authorized(path, "DELETE") as JSONObject else {
            uploadPersonPhotoFile(resolver, cache, uri) { form ->
                withAuthorization { token ->
                    transport.journalRequest("${checkNotNull(server)}/api/v1$path", "POST", form, token).use { it.readJson() as JSONObject }
                }
            }
        }
    }

    internal suspend fun personPhoto(id: String, url: String): Bitmap? = sessionIO {
        transport.loadPersonPhotoFile(cache, checkNotNull(server), id, url)
    }

    suspend fun savePdf(id: String, uri: Uri) = download("/entries/$id/pdf", uri, "pdf")

    suspend fun uploadArchive(uri: Uri, source: String) = sessionIO {
        val name = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "import.zip"
        val content = object : okhttp3.RequestBody() {
            override fun contentType() = (resolver.getType(uri) ?: "application/octet-stream").toMediaType()
            override fun writeTo(sink: okio.BufferedSink) {
                checkNotNull(resolver.openInputStream(uri)).use { it.copyTo(sink.outputStream()) }
            }
        }
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("source_type", source)
            .addFormDataPart("file", name, content).build()
        withAuthorization { token -> transport.journalRequest("${checkNotNull(server)}/api/v1/import/upload", "POST", form, token).use { it.readJson() } }
    }

    internal suspend fun publicConfig(address: String, home: HomeWifi? = null) = sessionIO {
        signInTransport(ServerAddresses(address, home)).request(address, "/instance/config", "GET", null) as JSONObject
    }

    internal suspend fun register(address: String, email: String, name: String, password: String, home: HomeWifi?) = sessionIO {
        signInTransport(ServerAddresses(address, home)).request(address, "/auth/register", "POST", JSONObject().put("email", email.trim()).put("name", name.trim()).put("password", password))
    }

    suspend fun download(path: String, uri: Uri, subtype: String) = sessionIO {
        withAuthorization { token ->
            transport.journalRequest("${checkNotNull(server)}/api/v1$path", token = token, isJson = false).use { response ->
                if (!response.isSuccessful) throw ServerException(response.code)
                require(response.body.contentType()?.subtype == subtype) { tr(R.string.text_the_server_returned_an_unexpected_file_format) }
                checkNotNull(resolver.openOutputStream(uri, "wt")).use { output -> response.body.byteStream().copyTo(output) }
            }
        }
    }

    suspend fun addContext(moment: Moment, choice: ContextChoice): Moment = sessionIO {
        val base = "/moments/${moment.id}"
        val latest = authorized(base) as JSONObject
        when (choice.kind) {
            ContextKind.TAGS -> {
                val matching = latest.getJSONArray("tags").objects().firstOrNull {
                    it.recordId == choice.id || (!choice.remove && it.getString("name").equals(choice.name, true))
                }
                if (choice.remove && matching != null) authorized("$base/tags/${matching.recordId}", "DELETE")
                if (!choice.remove && matching == null) authorized("$base/tags", "POST", JSONArray().put(choice.name))
            }
            ContextKind.PEOPLE -> {
                val ids = latest.getJSONArray("people").objects().map { it.recordId }
                val selected = if (choice.remove) ids - choice.id else (ids + choice.id).distinct()
                if (ids != selected) authorized("$base/people", "PUT", JSONObject().put("person_ids", JSONArray(selected)))
            }
            ContextKind.ACTIVITIES -> {
                val existing = latest.getJSONArray("mood_activity").objects()
                val present = existing.any { it.optJSONObject("activity")?.recordId == choice.id }
                if (present == choice.remove) {
                    val pairs = existing.mapNotNull { pair ->
                        val mood = pair.optJSONObject("mood")?.recordId
                        val activity = pair.optJSONObject("activity")?.recordId?.takeUnless { choice.remove && it == choice.id }
                        (mood to activity).takeIf { mood != null || activity != null }
                    }.distinct().map { (mood, activity) -> JSONObject().put("mood_id", mood).put("activity_id", activity) }
                    val updated = JSONArray(pairs)
                    if (!choice.remove) updated.put(JSONObject().put("activity_id", choice.id))
                    authorized(base, "PUT", JSONObject().put("mood_activity", updated))
                }
            }
            ContextKind.PLACE -> {
                val place = if (choice.remove) null else JSONObject(requireNotNull(choice.data))
                authorized(base, "PUT", JSONObject().put("location_json", place ?: JSONObject.NULL)
                    .put("latitude", place?.getDouble("latitude") ?: JSONObject.NULL)
                    .put("longitude", place?.getDouble("longitude") ?: JSONObject.NULL))
            }
            ContextKind.WEATHER -> authorized(base, "PUT", JSONObject()
                .put("weather_summary", if (choice.remove) JSONObject.NULL else choice.name)
                .put("weather_json", choice.data?.let(::JSONObject) ?: JSONObject.NULL))
            else -> error("Unknown context kind: ${choice.kind}")
        }
        val result = (authorized(base) as JSONObject).toMoment()
        // Context writes do not commit local prose. Keep the revision paired with that prose.
        result.copy(entryId = moment.entryId, title = moment.title, journalId = moment.journalId,
            draftEntry = moment.draftEntry, revision = moment.revision, body = moment.body,
            rich = moment.rich, photos = moment.photos)
    }

    private fun writeReadCache(update: (JSONObject?) -> JSONObject?): Boolean = withCurrentSession {
        try {
            synchronized(readCacheLock) {
                val file = cacheFile()
                update(file.read())?.let(file::write)
            }
            true
        } catch (failure: Exception) {
            if (failure is java.util.concurrent.CancellationException) throw failure
            // A failed local cache write must never repeat a confirmed server mutation.
            android.util.Log.w("LinesIKeep", "Offline cache unavailable (${failure.javaClass.simpleName})")
            false
        }
    }

    suspend fun cacheConfirmedMoment(snapshot: Snapshot, moment: Moment, contextChanged: Boolean = false): Boolean = sessionIO {
        server == null || writeReadCache { old ->
            ReadCache.upsert(old ?: ReadCache.encode(snapshot, null), moment, contextChanged)
        }
    }

    internal suspend fun rememberDelivery(snapshot: Snapshot, moment: Moment) = sessionIO {
        writeReadCache { old ->
            val cached = ReadCache.upsert(old ?: ReadCache.encode(snapshot, null), moment)
            ReadCache.recordDelivery(cached, moment.id)
        }
    }

    private fun removeCachedMoment(id: String) {
        writeReadCache { saved ->
            saved?.also { OfflineMemberships.invalidate(it, id) }
                ?.put("moments", JSONArray(saved.getJSONArray("moments").objects().filterNot { it.recordId == id }))
        }
    }

    suspend fun removeWriting(snapshot: Snapshot, moment: Moment): Moment? = sessionIO {
        if (server == null) {
            return@sessionIO updateLocal(moment.id) { row ->
                row.remove("entry")
                val current = row.toMoment()
                row.takeIf { current.pinned || current.photos.isNotEmpty() || current.moodId != null || current.note.isNotBlank() }
            }
        }
        ifServerResourcePresent { authorized("/entries/${checkNotNull(moment.entryId)}", "DELETE") }
        removeCachedMoment(moment.id)
        ifServerResourcePresent { (authorized("/moments/${moment.id}") as JSONObject).toMoment().copy(photos = moment.photos) }
    }

    private fun authorized(path: String, method: String = "GET", body: Any? = null): Any? =
        withAuthorization { token -> transport.request(checkNotNull(server), path, method, body, token) }

    private fun <T> withAuthorization(call: (String) -> T): T {
        val session = account
        val url = session.server ?: throw ServerException(401)
        fun access(rejected: String? = null): String = accounts.access(session, rejected, { previous ->
            val result = transport.request(url, "/auth/refresh", "POST", JSONObject().put("refresh_token", previous)) as JSONObject
            AccountTokens(result.textOrNull("refresh_token") ?: previous, result.getString("access_token"))
        }, { tokens -> persistSession(session, tokens) })
        val token = access()
        return try { call(token) } catch (error: ServerException) {
            if (error.status != 401 || error.diagnostic != null) throw error
            call(access(token))
        }
    }

}

private fun JournalTransport.request(server: String, path: String, method: String, body: Any?, token: String? = null): Any? {
    val json = when {
        body != null -> body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        method == "POST" || method == "PUT" || method == "PATCH" -> ByteArray(0).toRequestBody()
        else -> null
    }
    return journalRequest("$server/api/v1$path", method, json, token).use { it.readJson() }
}

private fun Response.readJson(): Any? {
    val diagnostic = connectionDiagnostic()
    if (!isSuccessful || diagnostic != null) throw ServerException(code, diagnostic)
    if (code == 204) return null
    val text = body.string()
    return if (text.isBlank()) null else JSONTokener(text).nextValue()
}

internal fun JSONObject.momentCursor(): String? {
    val date = textOrNull("next_cursor_logged_at_utc") ?: return null
    val id = textOrNull("next_cursor_id") ?: return null
    return "&cursor_logged_at_utc=${encode(date)}&cursor_id=${encode(id)}"
}

private fun JSONArray?.names() = this?.objects().orEmpty().mapNotNull { it.textOrNull("name") }
// Use the server response shape for saved drafts, device moments and the offline cache.
internal fun JSONObject.putSearchSubjects(moment: Moment): JSONObject =
    put("tags", JSONArray().apply {
        moment.tags.forEach { (id, name) -> put(JSONObject().put("id", id).put("name", name)) }
        moment.tagNames.filterNot { it in moment.tags.values }.forEach { put(JSONObject().put("name", it)) }
    }).put("completed_goals", JSONArray(moment.goals.map { (id, title) -> JSONObject().put("goal_id", id).put("title", title) }))
        .put("people", JSONArray(moment.people.map { (id, name) -> JSONObject().put("id", id).put("name", name) }))
        .put("mood_activity", JSONArray().apply {
            moment.activities.forEach { (id, name) -> put(JSONObject().put("activity", JSONObject().put("id", id).put("name", name))) }
            moment.linkedMoodIds.forEach { id -> put(JSONObject().put("mood", JSONObject().put("id", id))) }
        })

private fun List<JSONObject>.namedSubjects(idKey: String = "id", nameKey: String = "name"): Map<String, String> = buildMap {
    for (row in this@namedSubjects) {
        val id = row.textOrNull(idKey) ?: continue
        val name = row.textOrNull(nameKey) ?: continue
        put(id, name)
    }
}

// Journiv can return a place name and a separate coordinate pair. The device diary
// stores both in location_json. Work on a copy so the API response stays intact.
internal fun JSONObject.momentLocation(): JSONObject? {
    val place = optJSONObject("location_json")?.let { JSONObject(it.toString()) } ?: JSONObject()
    if (!isNull("latitude") && !isNull("longitude"))
        place.put("latitude", getDouble("latitude")).put("longitude", getDouble("longitude"))
    return place.takeIf { it.length() > 0 }
}

internal fun JSONObject.toMoment(): Moment {
    val entry = optJSONObject("entry")
    val people = optJSONArray("people")?.objects().orEmpty()
    val links = optJSONArray("mood_activity")?.objects().orEmpty()
    val activities = links.mapNotNull { it.optJSONObject("activity") }
    return Moment(
        id = getString("id"),
        date = LocalDate.parse(getString("logged_date_tz")),
        title = entry?.textOrNull("title").orEmpty(),
        body = entry?.textOrNull("content_plain_text") ?: textOrNull("note").orEmpty(),
        moodId = textOrNull("primary_mood_id"),
        journalId = entry?.textOrNull("journal_id"),
        entryId = entry?.textOrNull("id"),
        time = optString("logged_at_utc"),
        revision = entry?.textOrNull("updated_at"),
        rich = entry?.optJSONObject("content_delta")?.let { RichDocument.fromDelta(it) },
        photos = optJSONArray("media")?.objects()?.map(JournalPhoto::parse).orEmpty(),
        mediaCount = optInt("media_count"),
        pinned = optBoolean("is_pinned", false),
        note = textOrNull("note").orEmpty(), zone = optString("logged_timezone"),
        tagNames = optJSONArray("tags").names(),
        tags = optJSONArray("tags")?.objects().orEmpty().namedSubjects(),
        goals = optJSONArray("completed_goals")?.objects().orEmpty().namedSubjects("goal_id", "title"),
        labels = (optJSONArray("tags").names() + people.mapNotNull { it.textOrNull("name") } +
            activities.mapNotNull { it.textOrNull("name") }).distinct(),
        people = people.namedSubjects(), activities = activities.namedSubjects(),
        linkedMoodIds = links.mapNotNull { it.optJSONObject("mood")?.textOrNull("id") }.toSet(),
        place = optJSONObject("location_json")?.textOrNull("name").orEmpty(),
        placeJson = optJSONObject("location_json")?.takeIf { it.has("latitude") && it.has("longitude") }?.toString(),
        weather = textOrNull("weather_summary").orEmpty(), promptId = textOrNull("prompt_id"),
        draftEntry = entry?.optBoolean("is_draft") == true,
        publicId = entry?.textOrNull("public_id")?.takeIf { entry.optBoolean("is_published") },
    )
}

fun JSONObject.textOrNull(key: String): String? = if (isNull(key)) null else optString(key)
fun JSONArray.objects(): List<JSONObject> = List(length(), ::getJSONObject)
private fun encode(text: String): String = URLEncoder.encode(text, Charsets.UTF_8.name())
fun normalizedServerAddress(address: String): String? {
    val input = address.trim().trimEnd('/')
    if (input.isEmpty()) return null
    val uri = runCatching { URI(if ("://" in input) input else "https://$input") }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase()
    if (scheme !in listOf("http", "https") || uri.host == null ||
        uri.userInfo != null || uri.query != null || uri.fragment != null ||
        uri.port !in -1..65535 || uri.port == 0
    ) return null
    val path = uri.rawPath.removeSuffix("/api/v1")
    val defaultPort = if (scheme == "https") 443 else 80
    val authority = uri.host.lowercase() + if (uri.port == -1 || uri.port == defaultPort) "" else ":${uri.port}"
    return "$scheme://$authority$path"
}

private fun accountKey(url: String, token: String, user: String? = null): String {
    // This value only partitions local drafts. Authentication stays with the server.
    val subject = user ?: runCatching {
        val part = token.split('.')[1]
        JSONObject(Base64.decode(part, Base64.URL_SAFE).decodeToString()).textOrNull("sub")
    }.getOrNull() ?: token
    return MessageDigest.getInstance("SHA-256").digest("$url\n$subject".encodeToByteArray())
        .joinToString("") { "%02x".format(it) }
}

internal class EncryptedFile(file: File, private val alias: String) {
    private val storage = AtomicFile(file)

    fun read(): JSONObject? {
        val stored = try {
            JSONObject(storage.readFully().decodeToString())
        } catch (_: java.io.FileNotFoundException) {
            return null
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, decode(stored.getString("iv"))))
        return JSONObject(cipher.doFinal(decode(stored.getString("data"))).decodeToString())
    }

    fun write(payload: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        storage.writeBytes(JSONObject()
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(cipher.doFinal(payload.toString().encodeToByteArray()), Base64.NO_WRAP))
            .toString().encodeToByteArray())
    }

    fun clear() = storage.delete()

    private fun key() = storageKey(alias)

    private fun decode(value: String) = Base64.decode(value, Base64.NO_WRAP)
}

@Synchronized
internal fun storageKey(alias: String): SecretKey {
    val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    return (keyStore.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(
        KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
    ).apply {
        init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
    }.generateKey()
}

private fun AtomicFile.writeBytes(bytes: ByteArray) {
    val stream = startWrite()
    try {
        stream.write(bytes)
        stream.fd.sync()
        finishWrite(stream)
    } catch (error: IOException) {
        failWrite(stream)
        throw error
    }
}
