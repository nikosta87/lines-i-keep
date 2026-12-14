package app.linesikeep.android

import java.io.File
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PersonPhotoScratchTest {
    @Test fun startupCleansAbandonedCopiesAndPreservesLiveOrUnrelatedFiles() {
        val cache = Files.createTempDirectory("person-photo-cache").toFile()
        try {
            val current = PersonPhotoScratch()
            current.withFile(cache) { active ->
                active.writeText("working")
                val dir = active.parentFile!!
                val abandoned = File(dir, "profile-${UUID.randomUUID()}.tmp").apply { writeText("abandoned") }
                val unrelated = File(dir, "person-generated.tmp").apply { writeText("keep") }
                val outside = File(cache, abandoned.name).apply { writeText("keep") }
                val restarted = PersonPhotoScratch()
                restarted.cleanAbandoned(cache)
                assertFalse(abandoned.exists())
                assertEquals("working", active.readText())
                assertTrue(unrelated.isFile)
                assertTrue(outside.isFile)
                val late = File(dir, "profile-${UUID.randomUUID()}.tmp").apply { writeText("late") }
                restarted.cleanAbandoned(cache)
                assertTrue(late.isFile)
            }
            assertFalse(File(cache, "person-photos").listFiles().orEmpty().any { it.extension == "lock" })
        } finally { cache.deleteRecursively() }
    }

    @Test fun failedWorkAlsoRemovesItsCopyAndLock() {
        val cache = Files.createTempDirectory("failed-person-photo").toFile()
        try {
            val error = runCatching { PersonPhotoScratch().withFile(cache) { it.writeText("private"); error("stop") } }
            assertTrue(error.isFailure)
            assertTrue(File(cache, "person-photos").listFiles().orEmpty().isEmpty())
        } finally { cache.deleteRecursively() }
    }
}
