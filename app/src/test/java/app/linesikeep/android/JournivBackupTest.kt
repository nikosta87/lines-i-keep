package app.linesikeep.android

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID

class JournivBackupTest {
    private fun uuid() = UUID.randomUUID().toString()
    private val user = uuid()
    private val journal = uuid()
    private val account = JournivSelection("one", setOf(journal), true)
    private val first = uuid()
    private val second = uuid()
    private val entries = mapOf(first to uuid(), second to uuid())
    private val photo = uuid()
    private val signed = "/api/v1/media/$photo/signed?uid=$user&exp=1770000000&sig=" + "a".repeat(64)
    private val original = "attachment".encodeToByteArray()
    private val digest = original.inputStream().sha256().joinToString("") { "%02x".format(it) }
    private val requests = mutableListOf<String>()

    private fun file() = JSONObject().put("id", photo).put("moment_id", first)
        .put("mime_type", "image/png").put("file_size", original.size).put("checksum", digest)
        .put("upload_status", "completed").put("original_filename", "photo.png").put("signed_url", signed)

    private fun entry(id: String) = JSONObject().put("id", entries.getValue(id)).put("user_id", user)
        .put("journal_id", journal).put("moment_id", id).put("is_draft", false)
        .put("title", "Leap day").put("content_plain_text", "Complete text").put("is_published", true)

    private fun page(id: String) = JSONObject().put("items", JSONArray().put(
        JSONObject().put("id", id).put("user_id", user).put("logged_date_tz", "2024-02-29")
            .put("logged_at_utc", "2024-02-28T23:15:00Z").put("logged_timezone", "Europe/Berlin")
            .put("media_count", if (id == first) 1 else 0)
            .put("entry", entry(id).put("content_plain_text", "Preview"))
    ))

    private fun fixture(path: String): Any {
        requests.add(path)
        val query = "/moments?limit=100&journal_id=$journal&include_empty=true&include_drafts=false"
        return when (path) {
            "/users/me" -> JSONObject().put("id", user).put("email", "private@example.test")
            "/journals/" -> JSONArray().put(JSONObject().put("id", uuid()).put("title", "Excluded"))
                .put(JSONObject().put("id", journal).put("title", "Selected").put("is_archived", false)
                    .put("user_id", user).put("entry_count", 2))
            query -> page(first).put("next_cursor_id", first).put("next_cursor_logged_at_utc", "2024-02-28T23:15:00Z")
            "$query&cursor_logged_at_utc=2024-02-28T23%3A15%3A00Z&cursor_id=$first" -> page(second)
            "/entries/${entries[first]}" -> entry(first).put("content_delta", JSONObject().put("ops", JSONArray()
                .put(JSONObject().put("insert", "Complete text").put("attributes", JSONObject().put("bold", true)))
                .put(JSONObject().put("insert", JSONObject().put("image", JSONObject().put("url", signed))))))
            "/entries/${entries[second]}" -> entry(second)
            "/moments/$first/media" -> JSONArray().put(file())
            "/moments/$second/media" -> JSONArray()
            else -> error("Unexpected API call")
        }
    }

    private suspend fun read(
        selection: JournivSelection = account, fetch: suspend (String) -> Any = { fixture(it) },
        stage: suspend (JournivOriginal) -> Boolean = { true },
    ) = JournivBackupReader(selection, fetch, stage).read()

    @Test fun followsBothCursorsPreservesFullEntryAndRewritesSignedReferences() = runBlocking {
        val result = read { source ->
            assertEquals(signed, source.path)
            source.verify(original.inputStream()) { it.readBytes() }
        }
        assertEquals(JournivReport(2, 1, 0, 0), result.report)
        val manifest = result.manifest
        assertEquals("Selected", manifest.getJSONArray("journals").objects().single().getString("title"))
        val local = manifest.getJSONArray("moments").getJSONObject(0).toMoment()
        assertEquals("Complete text", local.body)
        assertEquals("2024-02-29", local.date.toString())
        assertEquals("Europe/Berlin", local.zone)
        val runs = checkNotNull(local.rich).runs
        assertEquals(true, runs.first().attribute("bold"))
        val localId = local.photos.single().local!!.id
        assertEquals(setOf(localId), DiaryArchive.mediaIds(manifest))
        assertEquals(localId, runs.last().mediaSource())
        assertNotEquals(photo, localId)
        for (excluded in listOf("private@example.test", "Excluded", "sig=", "is_published", journal, first, photo)) {
            assertFalse(manifest.toString().contains(excluded))
        }
        fun ids(data: JournivContents) = data.manifest.getJSONArray("moments").objects().map { it.getString("id") }
        assertEquals(ids(result), ids(read()))
        assertNotEquals(ids(result), ids(read(account.copy(owner = "two"))))
    }

    @Test fun restoredPlacesKeepNamesAndSeparateCoordinatesWithoutChangingServerRows() = runBlocking {
        val name = JSONObject().put("name", "Berlin")
        val result = read(account.copy(media = false), fetch = { path ->
            fixture(path).also { response ->
                if (path.startsWith("/moments?")) {
                    val row = (response as JSONObject).getJSONArray("items").getJSONObject(0)
                    if (row.getString("id") == first) {
                        row.put("location_json", name).put("latitude", 52.52).put("longitude", 13.405)
                    } else row.put("location_json", JSONObject().put("name", "Home"))
                }
            }
        })
        val (city, home) = result.manifest.getJSONArray("moments").objects().map { it.toMoment() }
        assertEquals("Berlin", city.place)
        val coordinates = JSONObject(checkNotNull(city.placeJson))
        assertEquals(52.52, coordinates.getDouble("latitude"), 0.0)
        assertEquals(13.405, coordinates.getDouble("longitude"), 0.0)
        assertEquals(1, name.length())
        assertEquals("Home", home.place)
        assertNull(home.placeJson)
    }

    @Test fun textOnlySkipsMediaReadsAndProducesRestorableEncryptedArchive() = runBlocking {
        val result = read(account.copy(media = false)) { error("Unexpected attachment request") }
        assertTrue(requests.none { it.endsWith("/media") })
        assertEquals(JournivReport(2, 0, 0, 0), result.report)
        val bytes = ByteArrayOutputStream()
        val password = "synthetic password"
        DiaryArchive.write(bytes, ArchiveKey.derive(password), result.manifest) { error("Unexpected file") }
        val manifest = DiaryArchive.read(bytes.toByteArray().inputStream(), password, File("."))
        assertTrue(DiaryArchive.mediaIds(manifest).isEmpty())
        assertFalse(manifest.getBoolean("include_media"))
        assertEquals("journiv", manifest.getString("source"))
        assertFalse(manifest.toString().contains("sig="))
        assertTrue(DraftShelf.decode(manifest.getJSONObject("shelf"), null).saved.isEmpty())
    }

    @Test fun missingLinkedAndRejectedMediaArePartialAndCannotLeaveDanglingEmbeds() = runBlocking {
        val link = file().put("id", uuid()).put("origin", JSONObject().put("source", "immich")).put("checksum", JSONObject.NULL)
        val result = read(fetch = { path ->
            if (path == "/moments/$first/media") JSONArray().put(file()).put(link) else fixture(path)
        }) { false }
        assertEquals(JournivReport(2, 0, 1, 1), result.report)
        assertTrue(DiaryArchive.mediaIds(result.manifest).isEmpty())
        assertEquals(1, result.manifest.getInt("linked_media"))
        val missing = read(fetch = { path -> if (path.endsWith("/media")) JSONArray() else fixture(path) })
        assertEquals(1, missing.report.skipped)
    }

    @Test fun neverDownloadsForeignUnsignedThumbnailOrWrongOwnerPaths() {
        for (path in listOf("https://elsewhere.test$signed", signed.substringBefore('?'), signed.replace(user, uuid()),
            signed.replace(photo, uuid()), signed.replace("/signed", "/thumbnail/signed"), "$signed&extra=1")) {
            assertNull(JournivOriginal.parse(file().put("signed_url", path), user, photo, uuid()))
        }
        assertNull(JournivOriginal.parse(file().put("file_size", ATTACHMENT_LIMIT_BYTES + 1), user, photo, uuid()))
        val source = checkNotNull(JournivOriginal.parse(file(), user, photo, uuid()))
        assertFalse(source.verify(original.copyOf(2).inputStream()) { it.readBytes() })
        assertFalse(source.verify(ByteArray(original.size).inputStream()) { it.readBytes() })
    }

    @Test fun outdatedJournalCountsAreCheckedWithoutReadingDraftsOrSilentlyLosingEntries() = runBlocking {
        val path = "/entries/journal/$journal?limit=1&include_drafts=false&include_pinned=true&offset="
        suspend fun mismatch(extra: Boolean, last: JSONObject) = read(fetch = { route ->
            when (route) {
                "/journals/" -> (fixture(route) as JSONArray).apply { getJSONObject(1).put("entry_count", 3) }
                path + "2" -> if (extra) JSONArray().put(entry(first)) else JSONArray()
                path + "1" -> JSONArray().put(last)
                else -> fixture(route)
            }
        })
        assertEquals(2, mismatch(false, entry(second)).report.moments)
        assertTrue(runCatching { mismatch(true, entry(second)) }.isFailure)
        assertTrue(runCatching { mismatch(false, entry(first).put("is_draft", true)) }.isFailure)
    }

    @Test fun refusesChangedOwnershipDraftsMissingPagesAndCancelledReads() = runBlocking {
        assertTrue(runCatching { read(account.copy(journals = emptySet())) }.isFailure)
        assertTrue(requests.isEmpty())
        for ((key, value) in listOf("user_id" to uuid(), "journal_id" to uuid(), "moment_id" to uuid(), "is_draft" to true)) {
            val result = runCatching { read(fetch = { path ->
                if (path.startsWith("/entries/")) entry(first).put(key, value) else fixture(path)
            }) }
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        }
        for (badPage in listOf(page(first), page(first).put("next_cursor_id", first),
            page(first).put("next_cursor_id", first).put("next_cursor_logged_at_utc", "2024-02-28T23:15:00Z"))) {
            assertTrue(runCatching { read(fetch = { path ->
                if (path.startsWith("/moments?")) badPage else fixture(path)
            }) }.isFailure)
        }
        assertTrue(runCatching { read { throw IOException() } }.exceptionOrNull() is IOException)
        assertTrue(runCatching { read { throw CancellationException() } }.exceptionOrNull() is CancellationException)
    }
}
