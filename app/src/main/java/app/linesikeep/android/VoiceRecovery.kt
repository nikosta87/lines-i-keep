package app.linesikeep.android

import android.media.MediaRecorder
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaCodec
import java.nio.ByteBuffer
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/** ADTS carries its length in each AAC frame. A killed recorder may leave a partial final frame. */
internal fun readCompleteAac(input: InputStream, accept: (ByteArray, Int, Int) -> Unit): Long {
    val source = BufferedInputStream(input)
    val frame = ByteArray(8192)
    var count = 0L
    fun fill(start: Int, end: Int): Boolean {
        var offset = start
        while (offset < end) {
            val read = source.read(frame, offset, end - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }
    while (fill(0, 7)) {
        fun byte(i: Int) = frame[i].toInt() and 255
        if (byte(0) != 255 || byte(1) and 0xf6 != 0xf0 || (byte(2) shr 2 and 15) > 12) break
        val length = ((byte(3) and 3) shl 11) or (byte(4) shl 3) or (byte(5) shr 5)
        val header = if (byte(1) and 1 == 1) 7 else 9
        if (length <= header || !fill(7, length)) break
        accept(frame, header, length)
        count += length
    }
    return count
}

/** Wrap the intact AAC access units in M4A, the container accepted by the Journiv upload validator. */
internal fun recoverM4a(source: File, target: File): Boolean {
    if (!source.isFile) return false
    var muxer: MediaMuxer? = null
    var track = -1
    var rate = 0
    var sample = 0L
    try {
        source.inputStream().use { input ->
            readCompleteAac(input) { frame, header, end ->
                if (muxer == null) {
                    val config = frame[2].toInt() and 255
                    val profile = (config shr 6) + 1
                    val index = config shr 2 and 15
                    val channels = ((config and 1) shl 2) or (frame[3].toInt() ushr 6 and 3)
                    rate = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)[index]
                    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels)
                    format.setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf(
                        ((profile shl 3) or (index shr 1)).toByte(), ((index shl 7) or (channels shl 3)).toByte(),
                    )))
                    muxer = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    track = muxer.addTrack(format)
                    muxer.start()
                }
                val info = MediaCodec.BufferInfo().apply {
                    set(header, end - header, sample * 1_000_000L / rate, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                }
                muxer.writeSampleData(track, ByteBuffer.wrap(frame), info)
                sample += 1024L * ((frame[6].toInt() and 3) + 1)
            }
        }
        muxer?.stop()
        return sample > 0
    } finally { muxer?.release() }
}

internal class VoiceTicket(val directory: File, val id: String) {
    val audio = File(directory, "$id.aac")
    val metadata = File(directory, "$id.json")
    val picked get() = PickedPhoto(id, "Lines-I-Keep-${id.take(8)}.m4a", "audio/mp4")

    companion object {
        // App activities share one process. A refresh or second activity cannot rescue an active recorder.
        val active = mutableSetOf<File>() // guarded by JournalData.photoStorageLock
        fun pending(directory: File): List<VoiceTicket> = stored(directory).filter { it.metadata !in active }

        // Active tickets also contain edit snapshots and must participate in deletion checks.
        fun stored(directory: File): List<VoiceTicket> {
            if (!directory.exists()) return emptyList()
            val names = directory.list() ?: throw IOException("Cannot inspect voice storage")
            return names.mapNotNull { name ->
                val base = name.removeSuffix(".bak").removeSuffix(".new")
                if (!base.endsWith(".json")) return@mapNotNull null
                val id = base.removeSuffix(".json")
                id.takeIf { runCatching { UUID.fromString(it).toString() == it }.getOrDefault(false) }
            }.distinct().map { VoiceTicket(directory, it) }
        }
    }
}

internal class VoiceRecording(val ticket: VoiceTicket, val session: WritingSession, val recorder: MediaRecorder, private val checkpoint: VoiceCheckpoint) {
    fun stop() {
        // AAC frames already on disk can be recovered when the platform rejects stop().
        try { recorder.stop() } catch (_: RuntimeException) {} finally { try { recorder.release() } finally { checkpoint.close() } }
    }
}
