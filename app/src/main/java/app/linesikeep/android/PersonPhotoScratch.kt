package app.linesikeep.android

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException
import java.util.UUID

/** Private scratch data only. The companion lock stays open while a preview or upload uses its file. */
internal class PersonPhotoScratch {
    private val inspected = mutableSetOf<File>()
    private val photoName = Regex("""profile-[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.tmp""")

    @Synchronized
    fun cleanAbandoned(cache: File) {
        val dir = File(cache, "person-photos")
        if (!inspected.add(dir)) return
        dir.listFiles()?.filter { it.isFile && photoName.matches(it.name) }?.forEach { file ->
            val lease = File(dir, file.nameWithoutExtension + ".lock")
            try {
                RandomAccessFile(lease, "rw").use { guard ->
                    guard.channel.tryLock()?.use {
                        if (file.delete()) lease.delete()
                    }
                }
            } catch (_: OverlappingFileLockException) {
                // A second activity or test repo in this process still owns the file.
            } catch (_: IOException) {
                // Another process may have just removed the file, or storage is unavailable.
            }
        }
    }

    fun <T> withFile(cache: File, action: (File) -> T): T {
        cleanAbandoned(cache)
        val dir = File(cache, "person-photos")
        if (!dir.mkdirs() && !dir.isDirectory) throw IOException("Profile photo cache is unavailable")
        val base = "profile-${UUID.randomUUID()}"
        val file = File(dir, "$base.tmp")
        val lease = File(dir, "$base.lock")
        RandomAccessFile(lease, "rw").use { guard ->
            guard.channel.lock().use {
                try { return action(file) }
                finally {
                    file.delete()
                    lease.delete()
                }
            }
        }
    }
}

internal val personPhotoScratch = PersonPhotoScratch()
