package app.linesikeep.android

import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import java.io.*
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

internal fun randomBytes(size: Int) = ByteArray(size).also { SecureRandom().nextBytes(it) }

internal fun streamingCipher(key: ByteArray): StreamingAead =
    AesGcmHkdfStreaming(key, "HmacSha256", 32, 256 * 1024, 0)

/** Each attachment has a fresh streaming key wrapped by the device Keystore and bound to its UUID. */
internal object PrivateMedia {
    private val format = "LIK-media-1\n".encodeToByteArray()
    private const val KEY_ALIAS = "lines-i-keep-media-v1"

    private fun header(input: DataInputStream): Boolean {
        input.mark(format.size)
        val match = format.all { input.read() == it.toInt() }
        if (!match) input.reset()
        return match
    }

    fun open(file: File): InputStream {
        val input = DataInputStream(file.inputStream().buffered())
        try {
            require(header(input)) { "Invalid encrypted media header" }
            val aad = format + file.name.encodeToByteArray()
            val wrapper = Cipher.getInstance("AES/GCM/NoPadding")
            wrapper.init(Cipher.DECRYPT_MODE, storageKey(KEY_ALIAS), GCMParameterSpec(128, ByteArray(12).also(input::readFully)))
            wrapper.updateAAD(aad)
            val key = wrapper.doFinal(ByteArray(48).also(input::readFully))
            return streamingCipher(key).newDecryptingStream(input, aad)
        } catch (error: Throwable) {
            input.close()
            throw error
        }
    }

    fun write(file: File, source: InputStream, limit: Long = ATTACHMENT_LIMIT_BYTES) {
        val key = randomBytes(32)
        val aad = format + file.name.encodeToByteArray()
        val wrapper = Cipher.getInstance("AES/GCM/NoPadding")
        wrapper.init(Cipher.ENCRYPT_MODE, storageKey(KEY_ALIAS))
        wrapper.updateAAD(aad)
        val wrapped = wrapper.doFinal(key)
        check(wrapper.iv.size == 12 && wrapped.size == 48)
        val temp = File.createTempFile("sealing-", ".part", file.parentFile)
        try {
            temp.outputStream().use { out ->
                out.write(format)
                out.write(wrapper.iv)
                out.write(wrapped)
                val first = source.read()
                require(first >= 0) { tr(R.string.media_file_empty) }
                val sink = object : FilterOutputStream(out) {
                    override fun write(bytes: ByteArray, off: Int, len: Int) = out.write(bytes, off, len)
                    override fun close() = flush()
                }
                streamingCipher(key).newEncryptingStream(sink, aad).use { encrypted ->
                    encrypted.write(first)
                    source.copyLimitedTo(encrypted, limit - 1) { tr(R.string.media_attachment_too_large, ATTACHMENT_LIMIT_MIB) }
                }
                out.fd.sync()
            }
            if (!temp.renameTo(file)) throw IOException("Cannot commit encrypted attachment")
        } finally { temp.delete() }
    }

    fun migrate(file: File) {
        DataInputStream(file.inputStream().buffered()).use { input ->
            if (!header(input)) write(file, input, Long.MAX_VALUE)
        }
    }

    inline fun <T> readFile(file: File, cache: File, action: (File) -> T): T =
        PlaybackFile(cache).use { temp ->
            open(file).use { source -> temp.path.outputStream().use { source.copyTo(it) } }
            action(temp.path)
        }
}
