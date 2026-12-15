package app.linesikeep.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

// A data class would print the derived key in its generated toString().
internal class ArchiveKey(val salt: ByteArray, val secret: ByteArray) {
    init {
        require(salt.size == 16 && secret.size == 32)
    }

    companion object {
        fun derive(password: String, salt: ByteArray = randomBytes(16)): ArchiveKey {
            require(password.isNotBlank() && salt.size == 16)
            val chars = password.toCharArray()
            val spec = try { PBEKeySpec(chars, salt, 600_000, 256) } finally { chars.fill('\u0000') }
            return try {
                ArchiveKey(spec.salt, SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded)
            } finally { spec.clearPassword() }
        }
    }
}

internal data class RestoreCount(val moments: Int, val drafts: Int, val skipped: Int)

/** The visible prefix only identifies the format and KDF salt. Everything else is authenticated. */
internal object DiaryArchive {
    private val format = "LIK-backup-1\n".encodeToByteArray()
    private const val MAX_MANIFEST = 16 * 1024 * 1024
    private const val CHUNK = 64 * 1024

    fun write(output: OutputStream, key: ArchiveKey, contents: JSONObject, open: (String) -> InputStream) {
        val ids = mediaIds(contents)
        val manifest = contents.put("version", 1).put("created", Instant.now().toString())
            .put("files", JSONArray(ids.toList())).toString().encodeToByteArray()
        require(manifest.size in 1..MAX_MANIFEST)
        val header = format + key.salt
        output.write(header)
        DataOutputStream(streamingCipher(key.secret).newEncryptingStream(output, header)).use { data ->
            data.writeInt(manifest.size)
            data.write(manifest)
            val buffer = ByteArray(CHUNK)
            for (id in ids) {
                val hash = MessageDigest.getInstance("SHA-256")
                var total = 0L
                open(id).use { input ->
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(count > 0 && total <= ATTACHMENT_LIMIT_BYTES)
                        data.writeInt(count)
                        data.write(buffer, 0, count)
                        hash.update(buffer, 0, count)
                    }
                }
                check(total > 0)
                data.writeInt(0)
                data.write(hash.digest())
            }
            data.writeInt(0x4c494b31)
        }
    }

    /** Stage each attachment with a new device key. The caller commits only after authenticated EOF. */
    fun read(source: InputStream, password: String, staging: File): JSONObject {
        val input = DataInputStream(source)
        require(ByteArray(format.size).also(input::readFully).contentEquals(format))
        val key = ArchiveKey.derive(password, ByteArray(16).also(input::readFully))
        DataInputStream(streamingCipher(key.secret).newDecryptingStream(input, format + key.salt)).use { data ->
            val length = data.readInt()
            require(length in 1..MAX_MANIFEST)
            val manifest = JSONObject(ByteArray(length).also(data::readFully).decodeToString(throwOnInvalidSequence = true))
            // Android's getInt also accepts numeric strings and truncates fractional values.
            require(manifest.get("version") == 1)
            manifest.getJSONArray("journals")
            val ids = mediaIds(manifest)
            val list = manifest.getJSONArray("files")
            require(list.length() == ids.size)
            val ordered = List(list.length()) { index ->
                val id = list.get(index)
                require(id is String)
                id
            }
            require(ordered.toSet() == ids)
            for (id in ordered) {
                val chunks = ChunkInput(data)
                PrivateMedia.write(File(staging, id), chunks)
                require(chunks.done && MessageDigest.isEqual(chunks.hash.digest(), ByteArray(32).also(data::readFully)))
            }
            require(data.readInt() == 0x4c494b31 && data.read() == -1)
            return manifest
        }
    }

    private class ChunkInput(val input: DataInputStream) : InputStream() {
        val hash: MessageDigest = MessageDigest.getInstance("SHA-256")
        private var remaining = 0
        var done = false
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and 255
        }
        override fun read(bytes: ByteArray, offset: Int, len: Int): Int {
            if (done) return -1
            if (remaining == 0) {
                remaining = input.readInt()
                require(remaining in 0..CHUNK)
                if (remaining == 0) { done = true; return -1 }
            }
            val count = minOf(len, remaining)
            input.readFully(bytes, offset, count)
            hash.update(bytes, offset, count)
            remaining -= count
            return count
        }
    }

    fun mediaIds(contents: JSONObject): Set<String> {
        val refs = LocalPhotoReferences()
        contents.getJSONArray("moments").objects().forEach(refs::collectMoment)
        val shelf = contents.getJSONObject("shelf")
        if (shelf.has("draft_schema")) require(shelf.get("draft_schema") == 2)
        refs.collectShelf(shelf)
        require(refs.ids.size <= 100_000)
        refs.ids.forEach { require(UUID.fromString(it).toString() == it) }
        return refs.ids
    }
}

internal fun InputStream.sha256(): ByteArray = use { input ->
    val hash = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val size = input.read(buffer)
        if (size == -1) break
        hash.update(buffer, 0, size)
    }
    hash.digest()
}
