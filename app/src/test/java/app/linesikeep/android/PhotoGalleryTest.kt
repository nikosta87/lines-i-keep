package app.linesikeep.android

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoGalleryTest {
    private val videoId = "22fab0bf-a4ae-41ef-9b9d-9eabe0198369"
    private val host = "https://journal.example"

    @Test fun interleavedVideosAndPhotosKeepOrderWhileAudioHasItsOwnPlayer() {
        val image = JournalPhoto("first", "image", "ready")
        val video = JournalPhoto(videoId, "clip", "ready", image = false)
        val audio = video.copy(id = "audio", mediaKind = "audio")
        assertEquals(listOf(image, video), galleryItems(video, listOf(image, audio, video, image)))
        assertEquals(listOf(image, video), galleryItems(video, listOf(image)))
    }

    @Test fun storedVideosRequestFreshSignaturesOnConfiguredServer() {
        val video = JournalPhoto(videoId, "clip", "ready", original = "/api/v1/media/$videoId/signed?sig=expired", image = false)
        val result = resolvePlaybackAddress(video, host) { id ->
            assertEquals(videoId, id)
            "https://internal.example/api/v1/media/$id/signed?sig=renewed"
        }
        assertEquals("$host/api/v1/media/$videoId/signed?sig=renewed", result)
    }

    @Test fun pendingImmichVideosUseOnlySignedProxyAndNeverSignExternalIdsAsJournivMedia() {
        val path = "/api/v1/integrations/immich/proxy/$videoId/original?uid=owner&sig=temp"
        val photo = JournalPhoto(videoId, "clip", "ready", original = path, immichId = videoId, image = false)
        fun source(p: JournalPhoto) = resolvePlaybackAddress(p, host) { error("external asset signed as Journiv media") }
        assertEquals(host + path, source(photo))
        assertEquals(null, source(photo.copy(original = null)))
        assertEquals(null, source(photo.copy(original = "https://other.example/movie.mp4")))
    }

    @Test fun fittedPanoramaOnlyPansHorizontallyWhenZoomed() {
        val fit = 1080f / 4000
        assertEquals(0f, galleryPanLimit(1080, 4000, fit, 1f), 0.001f)
        assertEquals(540f, galleryPanLimit(1080, 4000, fit, 2f), 0.001f)
        assertEquals(0f, galleryPanLimit(1800, 1000, fit, 4f), 0.001f)
    }

    @Test fun rotatedPortraitStaysCenteredOnItsShortAxis() {
        val fit = 1080f / 4000
        assertEquals(0f, galleryPanLimit(1800, 2000, fit, 2f), 0.001f)
        assertEquals(1620f, galleryPanLimit(1080, 4000, fit, 4f), 0.001f)
    }
}
