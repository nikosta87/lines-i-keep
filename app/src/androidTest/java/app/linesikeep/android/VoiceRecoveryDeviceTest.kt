package app.linesikeep.android

import android.content.ContextWrapper
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class VoiceRecoveryDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val folder = TemporaryFolder(context.cacheDir)

    @Test fun activeRecordingsStayPrivateAndInterruptedRecordingsBecomeOneSeekableDraftAttachment() = verifyRecovery(false)

    @Test fun encryptedCheckpointsSurviveAnInterruptedRecording() = verifyRecovery(true)

    private fun verifyRecovery(checkpoints: Boolean) = runBlocking {
        val testContext = object : ContextWrapper(context) {
            override fun getFilesDir(): File = folder.root
        }
        val repo = JournalData(testContext)
        val draft = EntryDraft(LocalDate.of(2026, 11, 30), "Original title", "Original body", "journal", null, null)
        val ticket = repo.beginVoice(draft, changed = false)
        // 44.1 kHz AAC-LC, mono, silent access unit with a seven-byte ADTS header.
        val frame = byteArrayOf(0xff.toByte(), 0xf1.toByte(), 0x50, 0x40, 0x01, 0xdf.toByte(), 0xfc.toByte(),
            0x01, 0x40, 0x22, 0x80.toByte(), 0xa3.toByte(), 0x4e, 0xe0.toByte())
        if (checkpoints) {
            VoiceCheckpoint(ticket, context.cacheDir).use { recorder ->
                val descriptor = android.os.ParcelFileDescriptor.dup(recorder.descriptor)
                android.os.ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { out ->
                    repeat(8) { out.write(frame) }
                    out.write(frame, 0, 5)
                }
            }
            assertFalse(ticket.audio.exists())
            val chunk = ticket.frames.listFiles()!!.single()
            assertFalse(chunk.readBytes().take(frame.size).toByteArray().contentEquals(frame))
        } else ticket.audio.outputStream().use { out ->
            repeat(8) { out.write(frame) }
            out.write(frame, 0, 5)
        }
        val secondRepo = JournalData(testContext)
        assertTrue(secondRepo.restoreDrafts { _, _, _ -> }.isEmpty())
        repo.releaseVoice(ticket, discard = false) // The next process has no active recorder.
        val restored = secondRepo.restoreDrafts { recovered, empty, failed ->
            assertEquals(1, recovered)
            assertEquals(0, empty)
            assertEquals(0, failed)
        }.single()
        assertEquals(draft.draftId, restored.draftId)
        assertEquals(draft.body, restored.body)
        val attachment = restored.picks.single()
        assertEquals("audio/mp4", attachment.mime)
        val stored = File(folder.root, "photos/${attachment.id}")
        assertTrue(stored.inputStream().use { it.bufferedReader().readLine() } == "LIK-media-1")
        PrivateMedia.readFile(stored, testContext.cacheDir) { audio ->
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(audio.path)
            val track = extractor.getTrackFormat(0)
            assertEquals(MediaFormat.MIMETYPE_AUDIO_AAC, track.getString(MediaFormat.KEY_MIME))
            assertEquals(44100, track.getInteger(MediaFormat.KEY_SAMPLE_RATE))
            extractor.selectTrack(0)
            var count = 0
            while (extractor.sampleTrackIndex != -1) { count++; extractor.advance() }
            assertEquals(8, count)
        } finally { extractor.release() }
        }
        assertFalse(ticket.audio.exists())
        assertFalse(ticket.frames.exists())
        assertFalse(ticket.metadata.exists())
        assertEquals(attachment, secondRepo.restoreDrafts { recovered, _, _ -> assertEquals(0, recovered) }.single().picks.single())
    }
}
