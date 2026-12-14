package app.linesikeep.android

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.work.*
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

    suspend fun download(name: String, read: suspend (InputStream) -> RestoreCount): RestoreCount {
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

internal suspend fun Context.copyBackup(
    repo: JournalData, key: ArchiveKey, drafts: Boolean, document: Uri? = null,
    tree: Uri? = null, dav: BackupDav? = null,
): String = withContext(Dispatchers.IO) {
    require(listOfNotNull(document, tree, dav).size == 1)
    val name = backupName()
    // Never hold the media lock while waiting for a network or document provider.
    PlaybackFile(cacheDir).use { staged ->
        staged.path.outputStream().use { repo.backup(key, drafts, it) }
        currentCoroutineContext().ensureActive()
        if (dav != null) {
            dav.upload(name, staged.path)
        } else {
            val uri = document ?: run {
                val root = requireNotNull(tree)
                val parent = DocumentsContract.buildDocumentUriUsingTree(root, DocumentsContract.getTreeDocumentId(root))
                checkNotNull(DocumentsContract.createDocument(contentResolver, parent, ARCHIVE_MIME, name))
            }
            writeDocument(uri) { out -> staged.path.inputStream().use { it.copyTo(out) } }
        }
    }
    name
}

internal data class BackupStatus(val last: Long, val failed: Boolean, val web: Boolean)

internal object BackupPlan {
    private val changes = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val revision: kotlinx.coroutines.flow.StateFlow<Long> = changes

    fun status(context: Context) = read(context)?.let {
        BackupStatus(it.getLong("last"), it.optBoolean("failed"), it.has("dav"))
    }

    private const val WORK = "weekly-device-backup"
    private fun config(context: Context) = EncryptedFile(File(context.filesDir, WORK), "lines-i-keep-backup-plan")

    @Synchronized fun read(context: Context) = config(context).read()

    @Synchronized fun save(context: Context, plan: JSONObject?) {
        val previous = read(context)
        val manager = WorkManager.getInstance(context)
        if (plan == null) {
            config(context).clear()
            manager.cancelUniqueWork(WORK)
        } else {
            config(context).write(plan)
            val constraints = Constraints.Builder().setRequiresBatteryNotLow(true)
                .setRequiredNetworkType(if (plan.has("dav")) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED).build()
            val request = PeriodicWorkRequestBuilder<DiaryBackupWorker>(7, TimeUnit.DAYS)
                .setInitialDelay(7, TimeUnit.DAYS).setConstraints(constraints)
                .setInputData(workDataOf("id" to plan.getString("id"))).build()
            manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request)
        }
        changes.value++
        previous?.textOrNull("tree")?.takeIf { it != plan?.textOrNull("tree") }?.let {
            try { context.contentResolver.releasePersistableUriPermission(it.toUri(), GRANT) }
            catch (_: SecurityException) { /* Already revoked. */ }
        }
    }

    const val GRANT = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    fun create(key: ArchiveKey, drafts: Boolean, tree: Uri?, dav: BackupDav?): JSONObject =
        JSONObject().put("id", UUID.randomUUID().toString()).put("drafts", drafts)
            .put("salt", java.util.Base64.getEncoder().encodeToString(key.salt))
            .put("secret", java.util.Base64.getEncoder().encodeToString(key.secret))
            .put("tree", tree?.toString()).put("dav", dav?.settings()).put("last", System.currentTimeMillis())

    @Synchronized fun record(context: Context, plan: JSONObject, success: Boolean) {
        if (read(context)?.getString("id") != plan.getString("id")) return
        if (success) plan.put("last", System.currentTimeMillis())
        config(context).write(plan.put("failed", !success))
        changes.value++
    }
}

class DiaryBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        initWorkerResources(context)
        val plan = BackupPlan.read(context) ?: return@withContext Result.success()
        if (inputData.getString("id") != plan.getString("id")) return@withContext Result.success()
        try {
            val repo = Outbox.repository(context)
            repo.restoreIdentity()
            if (repo.server != null) return@withContext Result.success()
            val key = ArchiveKey(java.util.Base64.getDecoder().decode(plan.getString("salt")),
                java.util.Base64.getDecoder().decode(plan.getString("secret")))
            context.copyBackup(repo, key, plan.getBoolean("drafts"),
                tree = plan.textOrNull("tree")?.let(Uri::parse), dav = plan.optJSONObject("dav")?.let(BackupDav::from))
            BackupPlan.record(context, plan, true)
            Result.success()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            BackupPlan.record(context, plan, false)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
