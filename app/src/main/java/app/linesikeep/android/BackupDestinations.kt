package app.linesikeep.android

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit

internal fun backupName(): String {
    val date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", java.util.Locale.ROOT))
    return "Lines-I-Keep-$date-${UUID.randomUUID().toString().take(8)}.lik"
}

internal const val ARCHIVE_MIME = "application/octet-stream"

/** No journal cookies, access tokens, custom trust roots or redirects are used with WebDAV. */
internal class BackupDav(
    val folder: String, val user: String, private val password: String, private val transport: OkHttpClient = client,
) {
    private val root = folder.toHttpUrl().also {
        require(it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null)
        require(user.isNotBlank() && ':' !in user && password.isNotEmpty())
    }

    internal fun request(name: String): Request.Builder {
        require(name.endsWith(".lik") && name.length in 5..200 && name.none { it in "/\\" || it.isISOControl() })
        return Request.Builder().url(root.newBuilder().addPathSegment(name).build())
            .header("Authorization", Credentials.basic(user, password, Charsets.UTF_8))
    }

    fun upload(name: String, file: File) {
        val request = request(name).header("If-None-Match", "*")
            .put(file.asRequestBody(ARCHIVE_MIME.toMediaType())).build()
        transport.newCall(request).execute().use { require(it.code in setOf(200, 201, 204)) }
    }

    suspend fun <T> download(name: String, read: suspend (InputStream) -> T): T {
        transport.newCall(request(name).get().build()).execute().use {
            require(it.code == 200)
            return read(it.body.byteStream())
        }
    }

    fun settings() = JSONObject().put("url", folder).put("user", user).put("password", password)

    companion object {
        internal val client by lazy {
            OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
                .retryOnConnectionFailure(false).callTimeout(8, TimeUnit.MINUTES).build()
        }
        fun from(settings: JSONObject) = BackupDav(settings.getString("url"), settings.getString("user"), settings.getString("password"))
    }
}

internal fun Context.writeDocument(uri: Uri, write: (java.io.OutputStream) -> Unit) {
    require(uri.scheme == "content")
    val output = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot open destination")
    output.use(write)
}

internal data class BackupReceipt(
    val name: String, val web: Boolean, val destination: String, val report: JournivReport?,
) {
    val complete get() = report == null || (report.skipped == 0 && report.linked == 0)
}

private fun Context.providerName(uri: Uri): String {
    val authority = uri.authority.orEmpty()
    val provider = packageManager.resolveContentProvider(authority, 0)
    return provider?.loadLabel(packageManager)?.toString() ?: authority
}

/** The source is frozen before opening the picker. Only a separate, explicit selection can read Journiv. */
internal suspend fun Context.copyBackup(
    repo: JournalData, key: ArchiveKey, drafts: Boolean, document: Uri? = null,
    tree: Uri? = null, dav: BackupDav? = null, selection: JournivSelection? = null,
    currentPlan: () -> Boolean = { true },
): BackupReceipt = withContext(Dispatchers.IO) {
    require(listOfNotNull(document, tree, dav).size == 1)
    require(!drafts || selection == null)
    val name = backupName()
    // Never hold the media lock while waiting for a network or document provider.
    PlaybackFile(cacheDir).use { staged ->
        val report = staged.path.outputStream().use { output ->
            if (selection == null) {
                repo.backup(key, drafts, output)
                null
            } else repo.backupJourniv(key, selection, output)
        }
        currentCoroutineContext().ensureActive()
        check(currentPlan())
        if (selection != null) repo.accountRead { check(serverMatches(repo, selection)) }
        if (dav != null) {
            dav.upload(name, staged.path)
            BackupReceipt(name, true, dav.folder.toHttpUrl().host, report)
        } else {
            val uri = document ?: run {
                val root = requireNotNull(tree)
                val parent = DocumentsContract.buildDocumentUriUsingTree(root, DocumentsContract.getTreeDocumentId(root))
                checkNotNull(DocumentsContract.createDocument(contentResolver, parent, ARCHIVE_MIME, name))
            }
            writeDocument(uri) { out -> staged.path.inputStream().use { it.copyTo(out) } }
            BackupReceipt(name, false, providerName(uri), report)
        }
    }
}

private fun serverMatches(repo: JournalData, selection: JournivSelection) =
    repo.server != null && repo.owner == selection.owner

internal class BackupInput(private val uri: Uri?, private val dav: BackupDav?, private val name: String) {
    suspend fun <T> read(context: Context, action: suspend (InputStream) -> T): T {
        if (dav != null) return dav.download(name, action)
        require(uri?.scheme == "content")
        return checkNotNull(context.contentResolver.openInputStream(requireNotNull(uri))).use { action(it) }
    }
}

/** Record manual copies independently of recurring jobs. Scheduling never changes the archive just written. */
internal suspend fun Context.saveBackup(
    repo: JournalData, password: String, drafts: Boolean, uri: Uri?, dav: BackupDav?,
    weekly: Boolean, selection: JournivSelection?,
): String {
    val tree = uri?.takeIf { weekly }
    val key = ArchiveKey.derive(password)
    try {
        val receipt = try {
            copyBackup(repo, key, drafts, document = uri?.takeUnless { weekly }, tree = tree, dav = dav, selection = selection)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            BackupPlan.recordManual(this, selection?.owner, null)
            throw e
        }
        val recorded = BackupPlan.recordManual(this, selection?.owner, receipt)
        if (!receipt.complete) return tr(R.string.backup_incomplete, receipt.report!!.skipped, receipt.report.linked)
        if (weekly) {
            try {
                if (tree != null) contentResolver.takePersistableUriPermission(tree, BackupPlan.GRANT)
                val plan = BackupPlan.create(key, drafts, tree, dav, selection).put("destination", receipt.destination)
                if (!BackupPlan.save(this, plan, selection != null)) return tr(R.string.backup_pending)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (tree != null) BackupPlan.releaseUnused(this, tree)
                return tr(R.string.backup_schedule_failed)
            }
        }
        if (!recorded) return tr(R.string.backup_history_failed)
        return if (dav != null || weekly) tr(R.string.backup_saved_named, receipt.name) else tr(R.string.backup_saved)
    } finally { key.secret.fill(0) }
}
