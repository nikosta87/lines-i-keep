package app.linesikeep.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.IOException
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PhotoUndoFilesTest {
    @get:Rule val folder = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    private val photo = PickedPhoto(UUID.randomUUID().toString(), "Garden.jpg", "image/jpeg")
    private val bytes = ByteArray(45_000) { (it % 251).toByte() }

    @Test fun undoUnlinksImmediatelyAndRedoRestoresTheWholeFile() {
        val file = folder.newFile(photo.id).apply { writeBytes(bytes) }
        PhotoUndoFiles().use { files ->
            files.remember(listOf(photo))
            repeat(2) {
                files.unlink(photo, file)
                assertFalse(file.exists())
                assertTrue(files.materialize(photo, file))
                assertArrayEquals(bytes, file.readBytes())
                files.releaseRestored(listOf(photo))
            }
            files.unlink(photo, file)
        }
        assertFalse(file.exists())
        PhotoUndoFiles().use { freshEditor ->
            assertThrows(IOException::class.java) { freshEditor.materialize(photo, file) }
        }
    }

    @Test fun undoCannotUnlinkAFileThatAnotherEditorStillUses() {
        val file = folder.newFile(photo.id).apply { writeBytes(bytes) }
        PhotoUndoFiles().use { first ->
            first.remember(listOf(photo))
            PhotoUndoFiles().use { second ->
                second.remember(listOf(photo))
                first.unlink(photo, file)
                assertArrayEquals(bytes, file.readBytes())
            }
            first.unlink(photo, file)
            assertFalse(file.exists())
        }
    }
}
