package app.linesikeep.android

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker.Result
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class OutboxDeviceTest {
    @Test fun changingWifiRulesKeepsTheEncryptedAccountAndDraftShelf() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        appResources = context.resources
        val directory = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
        val storage = object : ContextWrapper(context) {
            override fun getFilesDir(): File = directory
        }
        try {
            FakeJournal().use { server ->
                val first = JournalData(storage)
                first.login(server.url, "user@example.test", "example", true)
                val entry = EntryDraft(LocalDate.parse("2026-12-07"), "Evening", "Local text",
                    "journal", null, null, sendStatus = SendStatus.Waiting, sendTicket = "wifi-test")
                first.keepDraft(entry)
                val dual = ServerAddresses("https://external.example.test", HomeWifi("Office", server.url))
                assertTrue(runCatching { first.changeAddresses(dual, false) }.exceptionOrNull() is IllegalArgumentException)
                assertEquals(server.url, first.server)
                first.changeAddresses(dual, true)
                val cold = JournalData(storage)
                cold.restoreIdentity()
                assertEquals(first.owner, cold.owner)
                assertEquals(dual, cold.addresses)
                assertEquals("wifi-test", cold.savedDraft(entry.draftId)?.sendTicket)
                assertEquals("Local text", cold.savedDraft(entry.draftId)?.body)
                assertEquals(0, server.writes.get())
                cold.changeAddresses(ServerAddresses(dual.external), false)
                val disabled = JournalData(storage)
                disabled.restoreIdentity()
                assertNull(disabled.addresses?.home)
                assertEquals(dual.external, disabled.server)
                assertEquals(first.owner, disabled.owner)
                disabled.disconnect()
                val loggedOut = JournalData(storage)
                loggedOut.restoreIdentity()
                assertNull(loggedOut.addresses)
            }
        } finally { directory.deleteRecursively() }
    }

    @Test fun queuedSaveSurvivesColdStartAndCannotReplayOrSendAnotherAccountsDraft() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        appResources = context.resources
        val directory = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
        val storage = object : ContextWrapper(context) {
            override fun getFilesDir(): File = directory
        }
        try {
            FakeJournal().use { server ->
                val first = JournalData(storage)
                first.login(server.url, "user@example.test", "example", true)
                val entry = EntryDraft(LocalDate.parse("2026-12-07"), "Evening", "Local text",
                    "journal", null, null, sendStatus = SendStatus.Waiting, sendTicket = "save-1",
                    loggedAt = "2026-12-06T15:15:00Z", loggedZone = "Asia/Tokyo")
                val privateDraft = entry.copy(draftId = "private", sendTicket = null, sendStatus = null)
                first.keepDraft(privateDraft)
                first.keepDraft(entry)
                val cold = JournalData(storage)
                val owner = first.owner
                suspend fun send(account: String = owner, ticket: String = "save-1") =
                    deliverEntry(cold, account, entry.draftId, ticket)
                assertEquals(Result.success(), send("other-account"))
                assertEquals(Result.success(), send(ticket = "old-ticket"))
                assertEquals(0, server.writes.get())
                server.unavailable = true
                assertEquals(Result.retry(), send())
                assertEquals(SendStatus.Waiting, cold.savedDraft(entry.draftId)?.sendStatus)
                server.unavailable = false
                assertEquals(Result.success(), send())
                assertNull(cold.savedDraft(entry.draftId))
                assertEquals(Result.success(), send())
                assertEquals(1, server.writes.get())
                assertEquals("Asia/Tokyo", server.lastCreate?.getString("logged_timezone"))
                assertEquals("2026-12-07", server.lastCreate?.getString("logged_date_tz"))
                assertEquals(entry.loggedAt, server.lastCreate?.getString("logged_at_utc"))
                assertEquals(privateDraft, cold.savedDraft(privateDraft.draftId))

                val saved = Moment("moment", entry.date, title = "Earlier", entryId = "entry",
                    journalId = "journal", revision = "old", draftStatusKnown = true)
                cold.keepDraft(entry.copy(savedMoment = saved, loggedAt = null))
                assertEquals(Result.success(), send())
                val conflict = cold.savedDraft(entry.draftId)!!
                assertEquals(SendStatus.Conflict, conflict.sendStatus)
                assertNull(conflict.sendTicket)
                assertEquals("Local text", conflict.body)
                assertEquals(Result.success(), send())
                assertEquals(1, server.writes.get())
            }
        } finally { directory.deleteRecursively() }
    }

    @Test fun dateOnlyEditSurvivesQueuedSaveAndReloadInRecordedZone() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        appResources = context.resources
        val directory = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
        val storage = object : ContextWrapper(context) {
            override fun getFilesDir(): File = directory
        }
        try {
            FakeJournal().use { server ->
                val row = JSONObject().put("id", "moment").put("logged_date_tz", "2026-06-22")
                    .put("logged_at_utc", "2026-06-23T06:45:12Z").put("logged_timezone", "America/Los_Angeles")
                    .put("entry", JSONObject().put("id", "entry").put("journal_id", "journal")
                        .put("title", "Travel").put("content_plain_text", "Evening").put("is_draft", false)
                        .put("updated_at", "revision").put("content_delta", RichDocument.plain("Evening").toDelta()))
                server.existingMoment = row
                val first = JournalData(storage)
                val snapshot = first.login(server.url, "user@example.test", "example", true)
                assertEquals("Europe/Berlin", snapshot.zoneId)
                val initial = first.details(snapshot.moments.single())
                val session = WritingSession(EntryDraft(initial.date, initial.title, initial.body,
                    initial.journalId, initial.moodId, null, rich = initial.rich, savedMoment = initial))
                val selected = LocalDate.parse("2026-12-01")
                session.moveToDay(initial.date, snapshot)
                assertFalse(session.changed)
                session.moveToDay(selected, snapshot)
                val draft = session.draft().copy(sendStatus = SendStatus.Waiting, sendTicket = "move")
                first.keepDraft(draft)

                val cold = JournalData(storage)
                server.unavailable = true
                assertEquals(Result.retry(), deliverEntry(cold, first.owner, draft.draftId, "move"))
                assertEquals(selected, cold.savedDraft(draft.draftId)?.date)
                server.unavailable = false
                assertEquals(Result.success(), deliverEntry(cold, first.owner, draft.draftId, "move"))
                val sent = checkNotNull(server.lastMomentUpdate)
                assertEquals("revision", sent.getJSONObject("entry_update").getString("expected_updated_at"))
                assertFalse(sent.getJSONObject("entry_update").has("content_delta"))
                val reopened = cold.details(cold.load().moments.single())
                assertEquals(selected, reopened.date)
                assertEquals("2026-12-02T07:45:12Z", reopened.time)
                assertEquals("America/Los_Angeles", reopened.zone)
                assertEquals(initial.rich, reopened.rich)
                assertNull(cold.savedDraft(draft.draftId))

                cold.keepDraft(draft.copy(sendTicket = "stale-date"))
                assertEquals(Result.success(), deliverEntry(cold, first.owner, draft.draftId, "stale-date"))
                assertEquals(SendStatus.Conflict, cold.savedDraft(draft.draftId)?.sendStatus)
                assertEquals(reopened, cold.details(cold.load().moments.single()))
            }
        } finally { directory.deleteRecursively() }
    }

    @Test fun wholeDiaryRequiresConfirmationAndSkipsCopiedEntriesAndPrivateDrafts() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        appResources = context.resources
        val directory = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
        val storage = object : ContextWrapper(context) {
            override fun getFilesDir(): File = directory
        }
        try {
            FakeJournal().use { server ->
                val repo = JournalData(storage)
                val journal = repo.newJournal("Journal", null)
                val draft = EntryDraft(LocalDate.parse("2026-03-19"), "Draft", "Hidden", journal.id, null, null)
                repo.keepDraft(draft)
                val rich = RichDocument.plain("Shared text")
                repo.save(repo.load(), null, draft.date, "Ready", rich.plain, journal.id, null, null,
                    rich, "2026-03-19T13:20:00Z", loggedZone = "Europe/Berlin")
                val email = "user@example.test"
                repo.login(server.url, email, "example", true)
                val transfer = DiaryTransfer(repo)
                val offer = checkNotNull(transfer.offer(email))
                assertEquals(1, offer.entries)
                assertEquals(0, server.writes.get())
                assertNull(repo.savedDraft(draft.draftId))
                assertTrue(runCatching { transfer.copy(offer.copy(owner = "other")) {} }.isFailure)
                assertEquals(0, server.writes.get())
                assertTrue(transfer.copy(offer) {})
                assertEquals("Ready", server.lastCreate!!.getJSONObject("entry").getString("title"))
                assertNull(transfer.offer(email))
                val cold = JournalData(storage)
                cold.restore()
                assertNull(DiaryTransfer(cold).offer(email))
                cold.disconnect()
                assertEquals("Ready", cold.load().moments.single().title)
                assertEquals("Hidden", cold.savedDraft(draft.draftId)?.body)
                cold.login(server.url, email, "example", true)
                assertNull(DiaryTransfer(cold).offer(email))
                assertEquals(1, server.writes.get())
            }
        } finally { directory.deleteRecursively() }
    }

    private class FakeJournal : Closeable {
        private val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${socket.localPort}"
        val writes = AtomicInteger()
        @Volatile var unavailable = false
        @Volatile var lastCreate: JSONObject? = null
        @Volatile var existingMoment: JSONObject? = null
        @Volatile var lastMomentUpdate: JSONObject? = null
        private val worker = thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: java.net.SocketException) { break }
                client.use {
                    val input = client.getInputStream().bufferedReader()
                    val (method, target) = input.readLine().split(" ")
                    var size = 0
                    while (true) {
                        val header = input.readLine().orEmpty()
                        if (header.isEmpty()) break
                        if (header.startsWith("Content-Length:", true)) size = header.substringAfter(':').trim().toInt()
                    }
                    val body = CharArray(size)
                    var offset = 0
                    while (offset < size) {
                        val read = input.read(body, offset, size - offset)
                        if (read < 0) break
                        offset += read
                    }
                    val path = target.substringBefore('?').removePrefix("/api/v1")
                    val (code, json) = when {
                        unavailable -> 503 to "{}"
                        path.startsWith("/auth/") -> 200 to """{"refresh_token":"token","access_token":"access","user":{"id":"test"}}"""
                        path == "/journals/" -> 200 to """[{"id":"journal","title":"Journal"}]"""
                        path == "/moods/" -> 200 to "[]"
                        path == "/moments" && method == "POST" -> {
                            writes.incrementAndGet()
                            val row = JSONObject(String(body)).also { lastCreate = it }.put("id", "moment")
                            row.getJSONObject("entry").put("id", "entry").put("updated_at", "new").put("is_draft", false)
                            200 to row.toString()
                        }
                        path == "/moments" -> 200 to JSONObject().put("items", JSONArray(listOfNotNull(existingMoment))).toString()
                        path == "/users/me/settings" -> 200 to """{"time_zone":"Europe/Berlin"}"""
                        path == "/moments/moment/media" -> 200 to "[]"
                        path == "/entries/entry" && method == "GET" && existingMoment != null ->
                            200 to existingMoment!!.getJSONObject("entry").toString()
                        path == "/moments/moment" && method == "PUT" && existingMoment != null -> {
                            val changes = JSONObject(String(body))
                            lastMomentUpdate = changes
                            val row = JSONObject(existingMoment.toString())
                            val revision = row.getJSONObject("entry").getString("updated_at")
                            if (changes.getJSONObject("entry_update").getString("expected_updated_at") != revision) {
                                409 to "{}"
                            } else {
                                for (field in listOf("logged_date_tz", "logged_at_utc", "logged_timezone")) {
                                    row.put(field, changes.getString(field))
                                }
                                row.getJSONObject("entry").put("updated_at", "new")
                                existingMoment = row
                                200 to row.toString()
                            }
                        }
                        path == "/entries/entry" && method == "PUT" -> 409 to "{}"
                        else -> 404 to "{}"
                    }
                    val bytes = json.toByteArray()
                    client.getOutputStream().apply {
                        write("HTTP/1.1 $code Response\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(bytes)
                    }
                }
            }
        }
        override fun close() { socket.close(); worker.join(2000) }
    }
}
