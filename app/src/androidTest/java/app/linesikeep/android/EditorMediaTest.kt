package app.linesikeep.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorMediaTest {
    private val photo = PickedPhoto("photo-1", "Garden.jpg", "image/jpeg")
    private val asset = ImmichAsset("asset-1", "Park.jpg", null, true)
    private val blank = EntryDraft(LocalDate.of(2026, 11, 30), "", "", "journal", null, null)

    @Test fun formattingOrderChangesBetweenSessionsAndKeepsEntryTextOutOfPreferences() {
        var stored = ""
        val session = WritingSession(blank)
        session.formats = FormatUsage { stored = it }
        session.inline("underline")
        session.block("list", "ordered")
        session.block("list", "ordered")
        session.link("invalid", "private title")
        assertEquals("Numbers,Numbers,Underline", stored)
        session.link("https://example.org/private", "private title")
        session.undo()
        session.redo()
        assertEquals("Link,Numbers,Numbers,Underline", stored)
        assertEquals(FormatTool.Bold, session.formats.order.first())
        assertEquals(listOf(FormatTool.Numbers, FormatTool.Link, FormatTool.Underline), FormatUsage(stored).order.take(3))
    }

    @Test fun audioPickerRetainsAudioOnlyContainersWithoutListingVideos() {
        val formats = MediaFormats(emptySet(), setOf("mp4", "webm", "mkv"), setOf("m4a", "ogg"))
        val audio = formats.audioMimeTypes().toSet()
        assertTrue(audio.containsAll(setOf("audio/webm", "audio/mp4", "audio/x-m4a", "application/ogg")))
        assertFalse(audio.any { it.startsWith("video/") })
        assertTrue(formats.copy(audio = emptySet(), videos = setOf("mkv")).audioMimeTypes().isEmpty())
    }

    @Test fun oversizedSelectionCreatesNoPrivateAttachment() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        appResources = context.resources
        val capture = java.io.File(context.cacheDir, "capture").apply { mkdirs() }
        val selection = java.io.File.createTempFile("size-test-", ".mp4", capture)
        val copies = java.io.File(context.cacheDir, "pick-test-" + java.util.UUID.randomUUID())
        try {
            java.io.RandomAccessFile(selection, "rw").use { it.setLength(ATTACHMENT_LIMIT_MIB * 1024L * 1024L + 1) }
            val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".capture", selection)
            val failure = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                PhotoFiles(copies, context.contentResolver).pick(uri)
            }
            assertEquals(tr(R.string.media_attachment_too_large, ATTACHMENT_LIMIT_MIB), failure.message)
            assertFalse(copies.exists())
        } finally {
            selection.delete()
            copies.deleteRecursively()
        }
    }

    @Test fun mixedImmichSelectionPreservesVideoEmbedsOnUndoRedoAndServerResolution() {
        val video = ImmichAsset("movie-1", "Ride.mp4", null, false)
        val session = WritingSession(blank)
        session.stageImmich(listOf(asset, video))
        fun kindOf(source: String) = org.json.JSONObject(session.document.runs.single { it.mediaSource() == source }.embed!!).keys().next()
        assertEquals("image", kindOf(pendingImmich(asset)))
        assertEquals("video", kindOf(pendingImmich(video)))
        session.undo()
        assertTrue(session.immichAssets.isEmpty())
        session.redo()
        assertEquals("video", kindOf(pendingImmich(video)))
        session.resolveMedia(pendingImmich(video), "server-video-id")
        assertEquals("video", kindOf("server-video-id"))
    }

    @Test fun failedSecondDevicePickLeavesNoPartialBatchAndKeepsAnotherDraftsFile() = kotlinx.coroutines.runBlocking {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        appResources = context.resources
        val storage = java.io.File(context.cacheDir, java.util.UUID.randomUUID().toString()).apply { mkdirs() }
        val capture = java.io.File(context.cacheDir, "capture").apply { mkdirs() }
        val source = java.io.File.createTempFile("selection-", ".jpg", capture)
        val missing = java.io.File(capture, "${source.nameWithoutExtension}-missing.jpg")
        fun uri(file: java.io.File) = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".capture", file)
        try {
            source.writeBytes(byteArrayOf(1, 2, 3))
            val repo = JournalData(object : android.content.ContextWrapper(context) {
                override fun getFilesDir(): java.io.File = storage
            })
            val retained = repo.pickPhoto(uri(source))
            repo.keepDraft(blank.copy(picks = listOf(retained)))
            val failure = runCatching {
                repo.withPickedMedia(linkedSetOf(uri(source), uri(missing)), null) {
                    org.junit.Assert.fail("Partial media batch reached the editor")
                }
            }.exceptionOrNull()
            assertTrue(failure is java.io.IOException || failure is IllegalArgumentException)
            assertEquals(listOf(retained.id), java.io.File(storage, "photos").list().orEmpty().toList())
        } finally {
            source.delete()
            storage.deleteRecursively()
        }
    }

    @Test fun mixedPickerBatchUsesSelectionOrderAndOneUndoAtTheCaret() {
        val session = WritingSession(blank.copy(body = "BeforeAfter"))
        session.body.edit { selection = androidx.compose.ui.text.TextRange(6) }
        val uri = android.net.Uri.parse("content://test/garden")
        val video = asset.copy(id = "movie-2", title = "Ride.mp4", photo = false)
        val choices = listOf(MediaChoice.Immich(video), MediaChoice.Device(uri), MediaChoice.Immich(asset))
        val frame = session.selectionFrame(choices, mapOf(uri to photo))
        assertTrue(session.picks.isEmpty())
        assertFalse(session.canUndo)
        session.applyMediaFrame(frame)
        val inserted = session.draft()
        assertEquals(listOf(pendingImmich(video), pendingPick(photo), pendingImmich(asset)),
            session.document.runs.mapNotNull { it.mediaSource() })
        assertTrue(session.body.text.startsWith("Before"))
        assertTrue(session.body.text.endsWith("After"))
        assertEquals(session.body.text.length - "After".length, session.body.selection.end)
        assertEquals(listOf(video, asset), inserted.immichAssets)
        assertEquals(listOf(photo), inserted.picks)
        session.undo()
        assertEquals("BeforeAfter", session.body.text.toString())
        assertEquals(6, session.body.selection.end)
        assertTrue(session.picks.isEmpty() && session.immichAssets.isEmpty())
        assertFalse(session.canUndo)
        session.redo()
        assertEquals(inserted, session.draft())
    }

    @Test fun quickLogMixedSelectionQueuesAttachmentsWithoutChangingTheNote() {
        val session = WritingSession(blank.copy(checkIn = true, body = "At the lake"))
        val uri = android.net.Uri.parse("content://test/garden")
        session.applyMediaFrame(session.selectionFrame(listOf(MediaChoice.Immich(asset), MediaChoice.Device(uri)), mapOf(uri to photo)))
        assertEquals("At the lake", session.draft().body)
        assertEquals(listOf(photo), session.picks)
        assertEquals(listOf(asset), session.immichAssets)
        assertTrue(session.document.runs.none { it.mediaSource() != null })
    }

    @Test fun undoRedoRestoresPlaceholdersAndBothUploadQueues() {
        val session = WritingSession(blank)
        session.stagePhotos(listOf(photo))
        session.stageImmich(listOf(asset))
        val selected = session.draft()
        session.undo()
        session.undo()
        assertTrue(session.draft().picks.isEmpty())
        assertTrue(session.draft().immichAssets.isEmpty())
        assertEquals(blank.body, session.document.plain)
        session.redo()
        session.redo()
        assertEquals(selected, session.draft())

        session.unpickPhoto(photo)
        session.unpickImmich(asset)
        assertFalse(session.document.runs.any { it.mediaSource() != null })
        assertEquals(listOf(photo), session.stagedFiles)
        session.undo()
        session.undo()
        assertEquals(selected, session.draft())
        session.redo()
        session.redo()
        assertTrue(session.draft().picks.isEmpty())
        assertTrue(session.draft().immichAssets.isEmpty())
    }

    @Test fun undoPlacementRetainsAnIndependentAttachmentAcrossDraftRecovery() {
        val session = WritingSession(blank.copy(picks = listOf(photo)))
        session.insertMedia("image", pendingPick(photo))
        session.undo()
        val restored = WritingSession(session.draft())
        assertEquals(listOf(photo), restored.picks)
        assertFalse(restored.document.runs.any { it.mediaSource() != null })
        assertFalse(restored.canRedo)
    }

    @Test fun pendingUploadCannotLoseItsFileBeforeReconciliation() {
        val pending = PendingPost(blank.date, "2026-11-30T12:00:00Z", "digest", emptySet(), photo.id)
        val session = WritingSession(blank.copy(picks = listOf(photo), pendingPost = pending))
        session.unpickPhoto(photo)
        assertEquals(listOf(photo), session.draft().picks)
        assertEquals(pending, session.draft().pendingPost)
        assertFalse(session.canUndo)
    }
}
