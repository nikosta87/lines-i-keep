package app.linesikeep.android

import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.WeakHashMap

internal val photoStorageLock = Any()

/** An unlinked file is readable for Redo until this editor or the Android process closes it. */
internal class PhotoUndoFiles : Closeable {
    private val descriptors = mutableMapOf<String, FileInputStream>()

    fun remember(picks: List<PickedPhoto>) {
        synchronized(owners) { owners.getOrPut(this) { mutableSetOf() }.addAll(picks.map { it.id }) }
    }

    /** Caller holds photoStorageLock and has checked every persistent source. */
    fun unlink(pick: PickedPhoto, file: File) {
        if (!file.isFile || isHeldElsewhere(pick.id, this)) return
        val input = FileInputStream(file)
        if (!file.delete()) {
            input.close()
            return
        }
        synchronized(descriptors) { descriptors.put(pick.id, input)?.close() }
    }

    /** Place bytes back before persisting a draft that refers to them. */
    fun materialize(pick: PickedPhoto, file: File): Boolean {
        if (file.isFile) return false
        synchronized(descriptors) {
            val input = descriptors[pick.id] ?: throw IOException("Missing staged attachment")
            try {
                FileOutputStream(file).use { output ->
                    input.channel.position(0)
                    input.copyTo(output)
                    output.fd.sync()
                }
            } catch (e: Exception) {
                file.delete()
                throw e
            }
        }
        return true
    }

    fun releaseRestored(picks: List<PickedPhoto>) {
        synchronized(descriptors) { picks.forEach { descriptors.remove(it.id)?.close() } }
    }

    fun releaseExpired(historyIds: () -> Set<String>) {
        synchronized(descriptors) {
            if (descriptors.isEmpty()) return
            val retained = historyIds()
            descriptors.keys.filterNot(retained::contains).forEach { descriptors.remove(it)?.close() }
        }
    }

    override fun close() {
        synchronized(owners) { owners.remove(this) }
        synchronized(descriptors) {
            descriptors.values.forEach { it.close() }
            descriptors.clear()
        }
    }

    companion object {
        private val owners = WeakHashMap<PhotoUndoFiles, MutableSet<String>>()
        fun isHeldElsewhere(id: String, except: PhotoUndoFiles? = null): Boolean =
            synchronized(owners) { owners.any { (owner, ids) -> owner !== except && id in ids } }
    }
}
