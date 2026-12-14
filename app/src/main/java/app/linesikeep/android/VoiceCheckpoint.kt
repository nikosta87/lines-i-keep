package app.linesikeep.android

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal val VoiceTicket.frames get() = File(directory, "$id.frames")

/** The recorder needs a seekable descriptor. Only completed, encrypted checkpoints have filenames. */
internal class VoiceCheckpoint(private val ticket: VoiceTicket, cache: File) : Closeable {
    private val scratch = PlaybackFile(cache)
    val descriptor get() = scratch.fileDescriptor
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private var offset = 0L
    private var index = 0
    private var closed = false

    fun start() {
        executor.scheduleWithFixedDelay({
            try { save() } catch (_: Exception) { /* Retry the same bytes on the next tick. */ }
        }, 500, 1000, TimeUnit.MILLISECONDS)
    }

    @Synchronized private fun save() {
        if (closed) return
        RandomAccessFile(scratch.path, "r").use { input ->
            input.seek(offset)
            while (input.length() > offset) {
                val bytes = ByteArray(minOf(input.length() - offset, 128 * 1024L).toInt())
                input.readFully(bytes)
                ticket.frames.mkdirs()
                PrivateMedia.write(File(ticket.frames, "${ticket.id}-$index"), bytes.inputStream())
                offset += bytes.size
                index++
            }
        }
    }

    @Synchronized override fun close() {
        if (closed) return
        executor.shutdown()
        try { save() } finally { closed = true; scratch.close() }
    }
}

internal fun VoiceTicket.recover(cache: File, target: File): Boolean = PlaybackFile(cache).use { raw ->
    if (frames.isDirectory) {
        val chunks = checkNotNull(frames.listFiles()).filter { it.name.startsWith("$id-") }
        raw.path.outputStream().use { output ->
            repeat(chunks.size) { i ->
                PrivateMedia.open(File(frames, "$id-$i")).use { it.copyTo(output) }
            }
        }
    }
    PlaybackFile(cache).use { muxed ->
        if (!recoverM4a(if (frames.isDirectory) raw.path else audio, muxed.path)) return false
        muxed.path.inputStream().use { PrivateMedia.write(target, it) }
    }
    true
}
