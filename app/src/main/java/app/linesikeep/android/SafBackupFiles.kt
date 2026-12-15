package app.linesikeep.android

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import java.io.File
import java.io.IOException
import java.io.InputStream

private val encodedPathToken = Regex("%(?:2e|2f|5c|25)", RegexOption.IGNORE_CASE)

/** Keep the document ID opaque. Only DocumentsContract builds a URI from a provider's child ID. */
internal fun safeSafId(id: String): Boolean =
    id.isNotBlank() && "//" !in id && !encodedPathToken.containsMatchIn(id) &&
        id.none { it == '\\' || it.isISOControl() } &&
        id.split(':', '/').none { it == "." || it == ".." }

internal data class SafRecord(
    val uri: String, val name: String, val mime: String, val flags: Int,
    val size: Long?, val modified: Long?, val partial: Boolean,
) {
    fun supports(flag: Int) = flags and flag != 0

    fun backup(writable: Boolean): BackupItem? {
        if (mime.isBlank() || mime == Document.MIME_TYPE_DIR || partial ||
            supports(Document.FLAG_VIRTUAL_DOCUMENT) || !validBackupName(name)) return null
        return BackupItem(uri, name, size, modified, canDelete = writable && modified != null && supports(Document.FLAG_SUPPORTS_DELETE))
    }
}

/** Recheck both the selected ID and its version before opening or deleting. SAF has no conditional delete. */
internal fun List<BackupItem>.currentSafItem(selected: BackupItem, deleting: Boolean): BackupItem {
    val live = singleOrNull { it.id == selected.id } ?: throw IOException("Backup is no longer available")
    if (live.name != selected.name || live.size != selected.size || live.modified != selected.modified ||
        live.etag != selected.etag) throw IOException("Backup changed")
    if (deleting && (live.modified == null || !live.canDelete || !selected.canDelete)) throw IOException("Cannot delete backup")
    return live
}

/** A provider can rename a new document. Never open an old ID or an unrelated URI for writing. */
internal fun List<SafRecord>.createdBackup(uri: String, previous: Set<String>): BackupItem {
    if (uri in previous) throw IOException("Existing document")
    val row = singleOrNull { it.uri == uri } ?: throw IOException("New document outside folder")
    if (!row.supports(Document.FLAG_SUPPORTS_WRITE) || (row.size ?: 0L) > 0) throw IOException("Not an empty writable file")
    return row.backup(true) ?: throw IOException("Unexpected backup file")
}

internal class SafBackupFiles(context: Context, private val tree: Uri) : BackupStorage {
    private val resolver = context.contentResolver
    private val rootId: String
    private val root: Uri

    init {
        require(tree.scheme == "content" && !tree.authority.isNullOrBlank() && tree.query == null &&
            tree.fragment == null && DocumentsContract.isTreeUri(tree) && tree.pathSegments.size == 2)
        rootId = DocumentsContract.getTreeDocumentId(tree)
        require(safeSafId(rootId))
        root = DocumentsContract.buildDocumentUriUsingTree(tree, rootId)
    }

    private fun grant(write: Boolean) = resolver.persistedUriPermissions.firstOrNull {
        it.uri == tree && it.isReadPermission && (!write || it.isWritePermission)
    } ?: throw SecurityException("Backup folder access expired")

    internal fun folderName(): String = folder(false).name

    private fun folder(write: Boolean): SafRecord {
        grant(write)
        val folder = query(root).singleOrNull() ?: throw IOException("Backup folder unavailable")
        if (folder.uri != root.toString() || folder.mime != Document.MIME_TYPE_DIR ||
            write && !folder.supports(Document.FLAG_DIR_SUPPORTS_CREATE)) throw IOException("Invalid backup folder")
        return folder
    }

    override fun checkFolder(): FolderAccess {
        folder(true)
        return FolderAccess()
    }

    private fun children() = query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId))
        .filterNot { it.uri == root.toString() }

    override fun listFiles(): List<BackupItem> {
        val writable = grant(false).isWritePermission
        return children().mapNotNull { it.backup(writable) }
    }

    override fun upload(name: String, file: File, checkActive: () -> Unit): String {
        require(validBackupName(name))
        checkFolder()
        val previous = children().mapTo(hashSetOf()) { it.uri }
        checkActive()
        val created = DocumentsContract.createDocument(resolver, root, ARCHIVE_MIME, name)
            ?: throw IOException("Could not create backup")
        val item = children().createdBackup(created.toString(), previous)
        grant(true)
        checkActive()
        val output = resolver.openOutputStream(item.id.toUri(), "wt") ?: throw IOException("Cannot write backup")
        output.use { sink -> file.copyBackupTo(sink, checkActive) }
        return item.name
    }

    override suspend fun <T> read(item: BackupItem, action: suspend (InputStream) -> T): T {
        val current = listFiles().currentSafItem(item, deleting = false)
        val input = resolver.openInputStream(current.id.toUri()) ?: throw IOException("Cannot read backup")
        return input.use { action(it) }
    }

    override fun deleteFile(item: BackupItem) {
        val current = listFiles().currentSafItem(item, deleting = true)
        if (!DocumentsContract.deleteDocument(resolver, current.id.toUri())) throw IOException("Deletion failed")
    }

    private fun query(uri: Uri): List<SafRecord> {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        val cursor = resolver.query(uri, columns, null, null, null) ?: throw IOException("Backup provider unavailable")
        return cursor.use {
            val extras = it.extras
            if (extras.getBoolean(DocumentsContract.EXTRA_LOADING) || extras.getString(DocumentsContract.EXTRA_ERROR) != null)
                throw IOException("Incomplete folder listing")
            val idColumn = it.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
            val nameColumn = it.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = it.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
            val flagsColumn = it.getColumnIndexOrThrow(Document.COLUMN_FLAGS)
            val sizeColumn = it.getColumnIndex(Document.COLUMN_SIZE)
            val modifiedColumn = it.getColumnIndex(Document.COLUMN_LAST_MODIFIED)
            val rows = mutableListOf<SafRecord>()
            val seen = hashSetOf<String>()
            while (it.moveToNext()) {
                val id = it.getString(idColumn) ?: throw IOException("Missing document ID")
                if (!safeSafId(id)) continue
                if (!seen.add(id)) throw IOException("Ambiguous document ID")
                val flags = it.getInt(flagsColumn)
                rows += SafRecord(
                    DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(),
                    it.getString(nameColumn).orEmpty(), it.getString(mimeColumn).orEmpty(), flags,
                    it.optionalLong(sizeColumn)?.takeIf { size -> size >= 0 },
                    it.optionalLong(modifiedColumn)?.takeIf { time -> time > 0 },
                    Build.VERSION.SDK_INT >= 29 && flags and Document.FLAG_PARTIAL != 0,
                )
            }
            rows
        }
    }

    private fun Cursor.optionalLong(column: Int) = if (column < 0 || isNull(column)) null else getLong(column)
}

internal fun safFolderName(context: Context, tree: Uri): String = SafBackupFiles(context, tree).folderName()

/** The picker can return the same document without the tree prefix. */
internal fun BackupItem.isSafDocument(uri: Uri): Boolean {
    val source = id.toUri()
    if (source.scheme != "content" || uri.scheme != "content" || source.authority != uri.authority) return false
    return try { DocumentsContract.getDocumentId(source) == DocumentsContract.getDocumentId(uri) }
    catch (_: IllegalArgumentException) { false }
}
