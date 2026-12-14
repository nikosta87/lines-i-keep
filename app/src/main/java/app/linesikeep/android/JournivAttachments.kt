package app.linesikeep.android

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class LocalAttachments(val media: JSONArray, val delta: JSONObject?)

internal class JournivAttachments(
    private val include: Boolean,
    private val deviceId: (String, String) -> String,
) {
    private val seen = hashSetOf<String>()
    private var saved = 0
    private var skipped = 0
    private var linked = 0

    fun report(moments: Int) = JournivReport(moments, saved, skipped, linked)

    suspend fun convert(
        user: String, moment: String, expected: Int, rows: List<JSONObject>, entry: JSONObject,
        stage: suspend (JournivOriginal) -> Boolean,
    ): LocalAttachments {
        val media = JSONArray()
        val remapped = mutableMapOf<String, String?>()
        if (include) for (row in rows) {
            currentCoroutineContext().ensureActive()
            val id = row.checkedUuid("id")
            require(row.checkedUuid("moment_id") == moment && seen.add(id))
            val local = deviceId("media", id)
            val origin = row.optJSONObject("origin")
            val file = JournivOriginal.parse(row, user, id, local)
            val copied = when {
                // Both copies and links have an Immich origin. Only stored copies have a checksum.
                origin?.textOrNull("source") == "immich" && row.textOrNull("checksum").isNullOrBlank() -> {
                    linked++
                    false
                }
                file == null || !stage(file) -> {
                    skipped++
                    false
                }
                else -> {
                    saved++
                    media.put(JSONObject().put("id", local).put("local", file.photo.json())
                        .put("original_filename", file.photo.name))
                    true
                }
            }
            remapped[id] = local.takeIf { copied }
            origin?.textOrNull("external_id")?.let { remapped[it] = remapped[id] }
        }
        // A missing file may be absent from the metadata, the list, or both. Count it only once.
        val unknown = mutableSetOf<String>()
        val delta = entry.optJSONObject("content_delta")?.let { rich ->
            val ops = JSONArray()
            for (op in rich.getJSONArray("ops").objects()) {
                val embed = op.optJSONObject("insert")
                val kind = embed?.let { listOf("image", "video", "audio").firstOrNull(it::has) }
                if (kind == null) {
                    ops.put(op)
                } else if (include) {
                    val source = DeltaRun("", embed = embed.toString()).mediaSource().orEmpty()
                    val id = source.substringAfter("/media/").substringAfter("/proxy/").substringBefore('/')
                    if (id !in remapped) unknown.add(id)
                    remapped[id]?.let { local ->
                        ops.put(JSONObject().put("insert", JSONObject().put(kind, local))
                            .put("attributes", op.optJSONObject("attributes")))
                    }
                }
            }
            JSONObject().put("ops", ops)
        }
        if (include) skipped += maxOf(unknown.size, expected - rows.size)
        return LocalAttachments(media, delta)
    }
}

/** Only an original signed route returned by the selected account can supply file bytes. */
internal class JournivOriginal private constructor(
    val photo: PickedPhoto, val path: String, private val size: Long, private val checksum: String?,
) {
    companion object {
        private val mime = Regex("(image|video|audio)/[a-zA-Z0-9.+-]+")
        private val sha = Regex("[0-9a-f]{64}")
        private val query = Regex("exp=[0-9]+&sig=[0-9a-f]{64}")

        fun parse(row: JSONObject, user: String, id: String, local: String): JournivOriginal? {
            if (row.optString("upload_status") != "completed") return null
            val type = row.optString("mime_type").lowercase()
            val size = row.optLong("file_size")
            val checksum = row.textOrNull("checksum")?.lowercase()
            if (!mime.matches(type) || size !in 1..ATTACHMENT_LIMIT_BYTES || checksum != null && !sha.matches(checksum)) return null
            val path = row.textOrNull("signed_url") ?: return null
            val prefix = "/api/v1/media/$id/signed?uid=$user&"
            if (!path.startsWith(prefix) || !query.matches(path.removePrefix(prefix))) return null
            val name = row.textOrNull("original_filename")?.replace(Regex("[\\p{Cntrl}/\\\\]"), "_")?.trim()
                ?.takeIf(String::isNotEmpty) ?: "$id.${type.substringAfter('/')}"
            return JournivOriginal(PickedPhoto(local, name, type), path, size, checksum)
        }
    }

    /** Validate the original byte count and optional server SHA-256 while sealing the file. */
    internal fun verify(input: InputStream, write: (InputStream) -> Unit): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = object : FilterInputStream(DigestInputStream(input, digest)) {
            var count = 0L
            override fun read(): Int = super.read().also { if (it >= 0) count++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                super.read(b, off, len).also { if (it > 0) count += it }
        }
        write(bytes)
        return bytes.count == size && (checksum == null || digest.digest().joinToString("") { "%02x".format(it) } == checksum)
    }

    suspend fun download(transport: JournalTransport, host: String, staging: File): Boolean {
        val call = transport.journalCall(host + path, isJson = false)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            try {
                val saved = call.execute().use { response ->
                    if (response.code == 404 || response.code == 410) return@use false
                    if (response.code != 200) throw ServerException(response.code)
                    val body = response.body
                    val length = body.contentLength()
                    if (length >= 0 && length != size) return@use false
                    if (body.contentType()?.type != photo.mime.substringBefore('/')) return@use false
                    verify(body.byteStream()) { PrivateMedia.write(File(staging, photo.id), it) }
                }
                continuation.resume(saved)
            } catch (e: Exception) {
                continuation.resumeWithException(e)
            }
        }
    }
}
