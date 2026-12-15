package app.linesikeep.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipInputStream

class BackupTest {
    @Test fun archiveKeyRequiresTheFormatSizesAndKeepsKeyBytesOutOfDiagnostics() {
        val salt = randomBytes(16)
        val secret = randomBytes(32)
        val key = ArchiveKey(salt, secret)
        assertFalse(key.toString().contains(secret.contentToString()))
        assertThrows(IllegalArgumentException::class.java) { ArchiveKey(salt.copyOf(15), secret) }
        assertThrows(IllegalArgumentException::class.java) { ArchiveKey(salt, secret.copyOf(33)) }
    }

    @Test fun authenticatedManifestRequiresExactVersionNumbers() {
        val password = "only test data"
        val salt = ByteArray(16) { 7 }
        val key = ArchiveKey.derive(password, salt)
        salt.fill(0)
        assertArrayEquals(ByteArray(16) { 7 }, key.salt)
        val shelf = DraftShelf(emptyList(), null).json()
        val data = JSONObject().put("moments", JSONArray()).put("journals", JSONArray())
            .put("files", JSONArray()).put("shelf", shelf)
        fun encoded(version: Any): ByteArray {
            val out = ByteArrayOutputStream()
            val header = "LIK-backup-1\n".encodeToByteArray() + key.salt
            out.write(header)
            DataOutputStream(streamingCipher(key.secret).newEncryptingStream(out, header)).use {
                val bytes = data.put("version", version).toString().encodeToByteArray()
                it.writeInt(bytes.size)
                it.write(bytes)
                it.writeInt(0x4c494b31)
            }
            return out.toByteArray()
        }
        assertEquals(1, DiaryArchive.read(encoded(1).inputStream(), password, File(".")).get("version"))
        for (invalid in listOf("1", 1.5)) {
            val bytes = encoded(invalid)
            assertThrows(IllegalArgumentException::class.java) { DiaryArchive.read(bytes.inputStream(), password, File(".")) }
        }
        for (invalid in listOf("2", 2.5)) {
            shelf.put("draft_schema", invalid)
            assertThrows(IllegalArgumentException::class.java) { DiaryArchive.mediaIds(data) }
        }
    }

    @Test fun davRequiresHttpsAndUsesOneChildAndNonJournalCredentials() {
        val url = "https://backup.example/remote.php/dav/files/me/Diary/"
        val target = BackupDav(url, "me", "example")
        val request = target.request("Mon 1.lik").build()
        assertEquals(url + "Mon%201.lik", request.url.toString())
        assertTrue(request.header("Authorization")!!.startsWith("Basic "))
        for (invalid in listOf("http://backup.example", "https://user@backup.example", url + "?x", url + "#x")) {
            assertTrue(runCatching { BackupDav(invalid, "me", "example") }.isFailure)
        }
        for (path in listOf("../a.lik", "a.lik/b.lik", "other.txt", "a\\b.lik")) {
            assertTrue(runCatching { target.request(path) }.isFailure)
        }
    }

    @Test fun exportFiltersAreInclusiveAndEscapeMarkdownAndCsv() {
        val date = LocalDate.parse("2026-03-19")
        val journal = JSONObject().put("id", "travel").put("title", "Journeys")
        val rich = RichDocument(listOf(DeltaRun("Secret", """{"bold":true}""")))
        fun row(id: String, day: LocalDate, book: String) = JSONObject().put("id", id).put("logged_date_tz", day.toString())
            .put("primary_mood_id", "=formula").put("entry", JSONObject().put("id", id).put("journal_id", book)
                .put("title", "<title>").put("content_plain_text", "Secret").put("content_delta", rich.toDelta()))
        val rows = JSONArray().put(row("one", date, "travel")).put(row("two", date.plusDays(2), "travel"))
            .put(row("three", date, "other"))
        val diary = JSONObject().put("journals", JSONArray().put(journal)).put("moments", rows)
        val filter = ExportFilter(setOf("travel"), date..date)
        val out = ByteArrayOutputStream()
        exportCollection(diary, filter, DiaryFormat.Collection, out) { error("No files expected") }
        ZipInputStream(out.toByteArray().inputStream()).use { zip ->
            assertEquals("diary.json", zip.nextEntry.name)
            val json = JSONObject(zip.readBytes().decodeToString())
            assertEquals(1, json.getJSONArray("moments").length())
            assertEquals("2026-03-19-1.md", zip.nextEntry.name)
            val markdown = zip.readBytes().decodeToString()
            assertTrue(markdown.contains("**Secret**"))
            assertTrue(markdown.contains("&lt;title&gt;"))
            assertNull(zip.nextEntry)
        }
        out.reset()
        exportCollection(diary, filter, DiaryFormat.Csv, out) { error("No files expected") }
        assertTrue(out.toString("UTF-8").contains("'=formula"))
    }

    @Test fun rejectsUntrustedAttachmentPathsAndUnknownShelfSchemas() {
        val local = JSONObject().put("id", "../device-diary")
        val draft = JSONObject().put("picks", JSONArray().put(local))
        val data = JSONObject().put("moments", JSONArray()).put("shelf", DraftShelf(listOf(draft), null).json())
        assertTrue(runCatching { DiaryArchive.mediaIds(data) }.isFailure)
        data.put("shelf", JSONObject().put("draft_schema", 3))
        assertTrue(runCatching { DiaryArchive.mediaIds(data) }.isFailure)
    }

    @Test fun authenticatesEmptyAndMultiSegmentArchivesAndRejectsTruncation() {
        val password = "only test data"
        val key = ArchiveKey.derive(password)
        val data = JSONObject().put("moments", JSONArray()).put("journals", JSONArray())
            .put("shelf", DraftShelf(emptyList(), null).json()).put("test", "x".repeat(530000))
        fun create() = ByteArrayOutputStream().also { out -> DiaryArchive.write(out, key, data) { error("Unexpected") } }.toByteArray()
        val bytes = create()
        assertFalse(create().contentEquals(bytes))
        assertEquals(530000, DiaryArchive.read(bytes.inputStream(), password, File(".")).getString("test").length)
        assertTrue(runCatching { DiaryArchive.read(bytes.dropLast(10).toByteArray().inputStream(), password, File(".")) }.isFailure)
    }
}
