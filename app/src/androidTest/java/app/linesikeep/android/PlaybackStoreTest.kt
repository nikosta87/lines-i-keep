package app.linesikeep.android

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PlaybackStoreTest {
    @get:Rule val folder = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    @Test fun rotationReusesUnlinkedSeekableFileAndClosingDropsLastDescriptor() = runBlocking {
        var downloads = 0
        val bytes = ByteArray(10_124) { (it % 239).toByte() }
        val store = PlaybackStore(this, folder.root) { _, scratch ->
            downloads++
            val path = checkNotNull(scratch).path
            path.writeBytes(bytes)
            Uri.fromFile(path)
        }
        val clip = JournalPhoto("clip", "video.mp4", "ready", image = false)
        val old = store.acquire(clip)
        val path = File(checkNotNull(old.source.await().path))
        assertTrue(path.exists())
        assertArrayEquals(bytes, path.readBytes())
        assertTrue(folder.root.listFiles()!!.isEmpty())
        old.release(true)
        val next = store.acquire(clip)
        assertEquals(old.source.await(), next.source.await())
        assertEquals(1, downloads)
        next.release(false)
        assertFalse(path.exists())
    }
}
