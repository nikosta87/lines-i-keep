package app.linesikeep.android

import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MediaFormatsTest {
    @Test fun visualPickerFollowsServerCategoriesAndDefaultsToPhotosAndVideosOffline() {
        val both = MediaFormats(setOf("jpg"), setOf("mp4"), emptySet())
        assertEquals(PickVisualMedia.ImageAndVideo, visualMediaPickerType(both))
        assertEquals(PickVisualMedia.ImageAndVideo, visualMediaPickerType(null))
        assertEquals(PickVisualMedia.ImageOnly, visualMediaPickerType(both.copy(videos = emptySet())))
        assertEquals(PickVisualMedia.VideoOnly, visualMediaPickerType(both.copy(images = emptySet())))
        assertFalse(both.copy(images = emptySet(), videos = emptySet()).permitsVisualMedia)
    }

    @Test fun unknownSizeStreamsAcceptTheLimitAndRejectTheNextByte() {
        val sink = java.io.ByteArrayOutputStream()
        byteArrayOf(1, 2, 3).inputStream().copyLimitedTo(sink, 3L) { error("valid stream") }
        assertArrayEquals(byteArrayOf(1, 2, 3), sink.toByteArray())
        val error = assertThrows(IllegalArgumentException::class.java) {
            byteArrayOf(1, 2, 3, 4).inputStream().copyLimitedTo(sink, 3L) { "Too large" }
        }
        assertEquals("Too large", error.message)
    }

    @Test fun serverExtensionsAreCaseInsensitiveAndAnEmptyGroupDisablesIt() {
        val formats = MediaFormats.parse(JSONObject("""{"images":[".JPG","jpg"],"videos":[],"audio":[".m4a"]}"""))!!
        assertEquals(setOf("jpg"), formats.images)
        assertTrue(formats.permits("Summer.JPG"))
        assertTrue(formats.permits("journal.30.M4A"))
        assertFalse(formats.permits("journal.JPEG"))
        assertFalse(formats.permits("journal"))
        assertFalse(formats.permits("Summer.jpg.mp4"))
        assertNull(formats.pickerMime("audio.exe", "audio/mp4"))
        assertNull(MediaFormats.parse(JSONObject("""{"images":[".jpg"]}""")))
    }

    @Test fun longOrExtensionlessProviderNamesKeepTheActualUploadExtension() {
        val longName = uploadFilename("x".repeat(200) + ".JPG") { error("name has extension") }
        assertEquals(160, longName.length)
        assertTrue(longName.endsWith(".JPG"))
        assertEquals("camera.jpg", uploadFilename("camera") { "jpg" })
        assertEquals("image.exe", uploadFilename("image.exe") { error("should not replace explicit extension") })
    }

    @Test fun offlineSnapshotKeepsFormatsAndOlderSnapshotsRemainReadable() {
        val formats = MediaFormats(setOf("webp"), emptySet(), setOf("mp3"))
        val snapshot = Snapshot(emptyList(), emptyList(), emptyList(), Prompt("Test"), mediaFormats = formats)
        val cache = ReadCache.encode(snapshot, null)
        assertEquals(formats, ReadCache.decode(cache).mediaFormats)
        cache.remove("media_formats")
        assertNull(ReadCache.decode(cache).mediaFormats)
    }
}
