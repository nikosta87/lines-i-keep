package app.linesikeep.android

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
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
    val folder: String, val user: String, private val password: String, internal val transport: OkHttpClient = client,
) {
    internal val root = folder.toHttpUrl().also {
        require(it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null)
        require(user.isNotBlank() && ':' !in user && password.isNotEmpty())
    }

    internal fun folderRequest(): Request.Builder = Request.Builder().url(root)
        .header("Authorization", Credentials.basic(user, password, Charsets.UTF_8))

    internal fun request(name: String): Request.Builder {
        require(validBackupName(name))
        return folderRequest().url(root.newBuilder().addPathSegment(name).build())
    }

    fun upload(name: String, file: File, checkActive: () -> Unit = {}) {
        val body = object : RequestBody() {
            override fun contentType() = ARCHIVE_MIME.toMediaType()
            override fun contentLength() = file.length()
            override fun isOneShot() = true
            override fun writeTo(sink: okio.BufferedSink) = file.copyBackupTo(sink.outputStream(), checkActive)
        }
        checkActive()
        val request = request(name).header("If-None-Match", "*").put(body).build()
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

/** Recheck work cancellation and ownership even if a provider paused during a blocking call. */
internal fun File.copyBackupTo(sink: java.io.OutputStream, checkActive: () -> Unit) {
    inputStream().use { source ->
        val bytes = ByteArray(64 * 1024)
        while (true) {
            val size = source.read(bytes)
            if (size == -1) return
            checkActive()
            sink.write(bytes, 0, size)
        }
    }
}

internal fun Context.writeDocument(uri: Uri, write: (java.io.OutputStream) -> Unit) {
    require(uri.scheme == "content")
    val output = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot open destination")
    output.use(write)
}

internal data class BackupReceipt(
    val name: String, val web: Boolean, val destination: String, val report: JournivReport?, val recorded: Boolean = true,
    val scope: BackupScope? = null,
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
    target: BackupTarget? = null, dav: BackupDav? = null, selection: JournivSelection? = null,
    currentPlan: () -> Boolean = { true },
): BackupReceipt = withContext(Dispatchers.IO) {
    require(listOfNotNull(document, target, dav).size == 1)
    require(!drafts || selection == null)
    val scope = BackupScope(drafts, selection?.journals?.toSet().orEmpty(), selection?.media ?: true)
    val name = backupName()
    // Never hold the media lock while waiting for a network or document provider.
    PlaybackFile(cacheDir).use { staged ->
        val report = staged.path.outputStream().use { output ->
            if (selection == null) {
                repo.backup(key, drafts, output)
                null
            } else repo.backupJourniv(key, selection, output)
        }
        val task = currentCoroutineContext()
        var revision = -1L
        fun checkActive() {
            task.ensureActive()
            if (selection != null) check(serverMatches(repo, selection))
            val current = BackupPlan.revision.value
            if (current != revision) {
                check(currentPlan())
                if (target != null) BackupTargets.checkRevision(this@copyBackup, target)
                revision = current
            }
        }
        checkActive()
        when {
            target != null -> {
                check(target.owner == null || target.owner == selection?.owner)
                check(BackupCapability.WRITE in target.capabilities)
                val storage = BackupTargets.storage(this@copyBackup, target)
                val filename = storage.upload(name, staged.path, ::checkActive)
                BackupReceipt(filename, target.provider.isDav, target.name, report)
            }
            dav != null -> {
                dav.upload(name, staged.path, ::checkActive)
                BackupReceipt(name, true, dav.root.host, report)
            }
            else -> {
                val uri = requireNotNull(document)
                writeDocument(uri) { out -> staged.path.copyBackupTo(out, ::checkActive) }
                BackupReceipt(name, false, providerName(uri), report)
            }
        }.copy(scope = scope)
    }
}

private fun serverMatches(repo: JournalData, selection: JournivSelection) =
    repo.server != null && repo.owner == selection.owner

internal class BackupInput(
    private val uri: Uri? = null, private val dav: BackupDav? = null, private val name: String = "",
    private val target: BackupTarget? = null, private val item: BackupItem? = null,
) {
    suspend fun <T> read(context: Context, action: suspend (InputStream) -> T): T {
        if (target != null) return BackupTargets.storage(context, target).read(requireNotNull(item), action)
        if (dav != null) return dav.download(name, action)
        require(uri?.scheme == "content")
        return checkNotNull(context.contentResolver.openInputStream(requireNotNull(uri))).use { action(it) }
    }
}

/** A one-off backup never changes a saved plan or stores its credentials. */
internal suspend fun Context.saveBackup(
    repo: JournalData, password: String, drafts: Boolean, uri: Uri?, dav: BackupDav?,
    selection: JournivSelection?, target: BackupTarget? = null,
): String {
    val key = ArchiveKey.derive(password)
    try {
        val receipt = manualReceipt(selection?.owner) {
            copyBackup(repo, key, drafts, document = uri, target = target, dav = dav, selection = selection)
        }
        return receipt.message(uri == null)
    } finally { key.secret.fill(0) }
}

internal suspend fun Context.manualReceipt(owner: String?, copy: suspend () -> BackupReceipt): BackupReceipt {
    val receipt = try { copy() }
    catch (e: CancellationException) { throw e }
    catch (e: Exception) {
        BackupPlan.recordManual(this, owner, null)
        throw e
    }
    return receipt.copy(recorded = BackupPlan.recordManual(this, owner, receipt))
}

internal fun BackupReceipt.message(named: Boolean = true): String = when {
    !complete -> tr(R.string.backup_incomplete, checkNotNull(report).skipped, report.linked)
    !recorded -> tr(R.string.backup_history_failed)
    named -> tr(R.string.backup_saved_named, name)
    else -> tr(R.string.backup_saved)
}
