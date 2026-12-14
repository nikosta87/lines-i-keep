package app.linesikeep.android

import android.content.Context
import androidx.core.net.toUri
import org.json.JSONObject
import java.io.File
import java.io.InputStream

/** Opaque item IDs belong to one destination revision. Folder listings never decrypt the files. */
internal data class BackupItem(
    val id: String, val name: String, val size: Long?, val modified: Long?,
    val etag: String? = null, val canDelete: Boolean = false,
)

internal enum class BackupCapability { LIST, WRITE, READ, DELETE, CHECK }

/** Only explicit provider restrictions narrow the actions offered on a destination. */
internal data class FolderAccess(val canCreate: Boolean = true, val canDelete: Boolean = true)

/** Methods run on IO. Providers must create new files and constrain reads and removals to this folder. */
internal interface BackupStorage {
    fun checkFolder(): FolderAccess
    fun listFiles(): List<BackupItem>
    fun upload(name: String, file: File, checkActive: () -> Unit = {}): String
    suspend fun <T> read(item: BackupItem, action: suspend (InputStream) -> T): T
    fun deleteFile(item: BackupItem)
}

internal enum class BackupSetup { Folder, WebDav, Nextcloud }

internal class BackupProvider(
    val id: String, val label: Int, val hint: Int, val setup: BackupSetup, val network: Boolean,
    val capabilities: Set<BackupCapability>,
    val directories: BackupDirectories? = null,
    val open: (Context, JSONObject) -> BackupStorage,
) {
    val isDav get() = setup == BackupSetup.WebDav || setup == BackupSetup.Nextcloud
}

/** Stable provider IDs live in the encrypted catalog. Plans only reference destination IDs. */
internal object BackupProviders {
    private val standard = BackupCapability.entries.toSet()
    val folder = BackupProvider("folder", R.string.dest_folder, R.string.dest_folder_info, BackupSetup.Folder,
        false, standard) { context, data -> SafBackupFiles(context, data.getString("tree").toUri()) }
    private fun dav(id: String, label: Int, hint: Int, setup: BackupSetup) =
        BackupProvider(id, label, hint, setup, true, standard, DavDirectories(setup == BackupSetup.Nextcloud)) {
            _, data -> DavStorage(BackupDav.from(data))
        }
    val webDav = dav("webdav", R.string.dest_dav, R.string.dest_dav_info, BackupSetup.WebDav)
    val nextcloud = dav("nextcloud", R.string.dest_nextcloud, R.string.dest_nc_info, BackupSetup.Nextcloud)
    val all = listOf(nextcloud, folder, webDav)
    fun find(id: String) = all.single { it.id == id }
}

private class DavStorage(private val dav: BackupDav) : BackupStorage {
    override fun checkFolder() = dav.checkFolder()
    override fun listFiles() = dav.listFiles()
    override fun upload(name: String, file: File, checkActive: () -> Unit): String {
        dav.upload(name, file, checkActive)
        return name
    }
    override suspend fun <T> read(item: BackupItem, action: suspend (InputStream) -> T): T {
        require(item.id == item.name)
        return dav.download(item.name, action)
    }
    override fun deleteFile(item: BackupItem) = dav.deleteFile(item)
}
