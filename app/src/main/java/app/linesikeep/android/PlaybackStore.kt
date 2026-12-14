package app.linesikeep.android

import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.*
import okhttp3.Call
import java.io.Closeable
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** No named file ever contains journal media. The kernel frees the data after the last FD closes. */
internal class PlaybackFile(cache: File) : Closeable {
    private val descriptor: ParcelFileDescriptor
    val path: File
    val fileDescriptor get() = descriptor.fileDescriptor

    init {
        val temp = File.createTempFile("player-", ".tmp", cache)
        try {
            val fd = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_WRITE)
            if (!temp.delete()) {
                fd.close()
                throw IOException("Could not unlink the playback file")
            }
            descriptor = fd
            path = File("/proc/self/fd/${fd.fd}")
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    override fun close() = descriptor.close()
}

/** Called on the IO dispatcher. Cancellation interrupts both response headers and a blocked body read. */
internal suspend fun copyPlayback(call: Call, target: File) = suspendCancellableCoroutine<Unit> { continuation ->
    continuation.invokeOnCancellation { call.cancel() }
    try {
        call.execute().use { response ->
            if (!response.isSuccessful) throw ServerException(response.code)
            response.body.byteStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
        continuation.resume(Unit)
    } catch (e: Exception) {
        continuation.resumeWithException(e)
    }
}

/** Main-thread leases bridge activity recreation, without keeping any media in a persistent cache. */
internal class PlaybackStore(
    private val scope: CoroutineScope,
    private val cache: File,
    private val load: suspend (JournalPhoto, PlaybackFile?) -> Uri,
) {
    internal class Lease(val source: Deferred<Uri>, val release: (Boolean) -> Unit)

    private class Entry(val file: PlaybackFile?, val source: Deferred<Uri>) {
        var users = 0
        var expiry: Job? = null
        fun close() {
            expiry?.cancel()
            source.invokeOnCompletion { file?.close() }
            source.cancel()
        }
    }

    private val entries = mutableMapOf<JournalPhoto, Entry>()

    fun acquire(photo: JournalPhoto): Lease {
        val entry = entries.getOrPut(photo) {
            val file = PlaybackFile(cache)
            Entry(file, scope.async { load(photo, file) })
        }
        entry.expiry?.cancel()
        entry.users++
        return Lease(entry.source) { rotating ->
            if (entries[photo] === entry && --entry.users == 0) {
                if (rotating) {
                    entry.expiry = scope.launch {
                        delay(3000)
                        remove(photo, entry)
                    }
                } else remove(photo, entry)
            }
        }
    }

    private fun remove(photo: JournalPhoto, entry: Entry) {
        if (entries[photo] === entry) {
            entries.remove(photo)
            entry.close()
        }
    }

    fun clear() {
        entries.values.forEach { it.close() }
        entries.clear()
    }
}
