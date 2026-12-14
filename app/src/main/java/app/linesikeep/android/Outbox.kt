package app.linesikeep.android

import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OutOfQuotaPolicy
import androidx.work.ListenableWorker.Result as WorkResult
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.EOFException
import java.io.IOException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class SendStatus(val label: Int) {
    Waiting(R.string.outbox_waiting), Conflict(R.string.outbox_conflict), Review(R.string.outbox_review)
}

internal val SendStatus?.deleteDraftMessage: Int
    get() = when (this) {
        SendStatus.Waiting -> R.string.outbox_delete_waiting
        SendStatus.Conflict -> R.string.outbox_delete_conflict
        SendStatus.Review -> R.string.outbox_delete_review
        null -> R.string.text_the_local_draft_will_be_permanently_deleted
    }

// OkHttp wraps a socket EOF in IOException. Certificate errors must remain visible
// even if a nested cause or a simultaneous loss of connectivity looks transient.
internal fun transientTransportFailure(error: Exception, offline: Boolean = false): Boolean {
    if (error !is IOException) return false
    val causes = generateSequence<Throwable>(error) { it.cause }.take(12).toList()
    if (causes.any { it is SSLPeerUnverifiedException || it is CertificateException ||
            it is ServerException || it is java.security.cert.CertPathValidatorException }) return false
    val interrupted = causes.any {
        it is UnknownHostException || it is SocketException || it is InterruptedIOException || it is EOFException
    }
    if (causes.any { it is SSLHandshakeException } && !interrupted) return false
    return interrupted || offline && error is SSLException
}

internal fun sendFailureStatus(
    error: Exception, importUnconfirmed: Boolean = false, offline: Boolean = false,
): SendStatus = when {
    importUnconfirmed -> SendStatus.Review
    error is ServerException -> when (error.status) {
        409 -> SendStatus.Conflict
        408, 429, 500, 502, 503, 504 -> SendStatus.Waiting
        else -> SendStatus.Review
    }
    transientTransportFailure(error, offline) -> SendStatus.Waiting
    else -> SendStatus.Review
}

internal data class SendUpdate(val owner: String, val id: String, val moment: Moment? = null)

internal object Outbox {
    val lock = Mutex()
    val updates = MutableSharedFlow<SendUpdate>()
    private var data: JournalData? = null
    @Synchronized fun repository(context: Context): JournalData =
        data ?: JournalData(context.applicationContext).also { data = it }

    suspend fun schedule(context: Context, owner: String, draft: String, ticket: String) {
        // Commit the Android job first. While we hold the lock it cannot read the shelf.
        // If the process dies before the shelf commit, its ticket simply won't match.
        val request = OneTimeWorkRequestBuilder<EntrySendWorker>()
            .setInputData(workDataOf("owner" to owner, "draft" to draft, "ticket" to ticket))
            .apply {
                // A network constraint lets JobScheduler wake a cold process when connectivity
                // returns. Do not require Android's internet validation on a private LAN.
                if (Build.VERSION.SDK_INT >= 28) {
                    val network = NetworkRequest.Builder()
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build()
                    setConstraints(Constraints.Builder().setRequiredNetworkRequest(network, NetworkType.CONNECTED).build())
                }
                if (Build.VERSION.SDK_INT >= 31) {
                    setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
            }
            .build()
        withContext(Dispatchers.IO) { WorkManager.getInstance(context)
            .enqueueUniqueWork("linesikeep-send-$ticket", androidx.work.ExistingWorkPolicy.KEEP, request).result.get() }
    }
}

class EntrySendWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.Main.immediate) {
        initWorkerResources(applicationContext)
        val owner = inputData.getString("owner") ?: return@withContext Result.failure()
        val id = inputData.getString("draft") ?: return@withContext Result.failure()
        val ticket = inputData.getString("ticket") ?: return@withContext Result.failure()
        val repo = Outbox.repository(applicationContext)
        deliverEntry(repo, owner, id, ticket)
    }
}

internal suspend fun deliverEntry(
    repo: JournalData, owner: String, id: String, ticket: String,
): WorkResult = withContext(Dispatchers.Main.immediate) {
    try {
        Outbox.lock.withLock {
            repo.restoreIdentity()
            repo.inCurrentAccount {
                if (repo.server == null || owner != repo.owner) return@inCurrentAccount WorkResult.success()
                val original = repo.savedDraft(id) ?: return@inCurrentAccount WorkResult.success()
                if (original.sendTicket != ticket || original.sendStatus != SendStatus.Waiting) return@inCurrentAccount WorkResult.success()
                val session = WritingSession(original)
                suspend fun pause(status: SendStatus, reason: String? = null): WorkResult {
                    repo.keepDraft(session.draft().copy(sendStatus = status, sendTicket = null, sendError = reason))
                    Outbox.updates.emit(SendUpdate(owner, id))
                    return WorkResult.success()
                }
                try {
                    if (original.importUnconfirmed) return@inCurrentAccount pause(SendStatus.Review)
                    val snapshot = repo.load()
                    if (snapshot.cached) return@inCurrentAccount WorkResult.retry()
                    val sender = EntrySubmission(repo, snapshot, true, { repo.keepDraft(it) },
                        { moment, changed -> repo.cacheConfirmedMoment(snapshot, moment, changed) },
                        repo::forgetPhoto, { _, _ -> })
                    val sent = sender.send(session, original.checkIn, original.serverDraftIntent)
                        ?: return@inCurrentAccount pause(SendStatus.Review)
                    repo.rememberDelivery(snapshot, sent.moment)
                    repo.discardDraft(id)
                    Outbox.updates.emit(SendUpdate(owner, id, sent.moment))
                    WorkResult.success()
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (e: Exception) {
                    val status = sendFailureStatus(e, session.importUnconfirmed, repo.wifi.defaultNetwork() == null)
                    if (status == SendStatus.Waiting) WorkResult.retry()
                    else pause(status, when (e) {
                        is ServerException -> e.diagnostic?.message() ?: when (e.status) {
                            401 -> tr(R.string.text_your_session_expired_sign_in_again_in_settings)
                            403 -> tr(R.string.text_your_account_does_not_have_permission_for_this)
                            404, 410 -> tr(R.string.text_this_moment_is_no_longer_available_on_the)
                            422 -> tr(R.string.text_the_server_rejected_the_input_check_your_details)
                            413 -> tr(R.string.text_the_file_exceeds_your_server_s_upload_limit)
                            415 -> tr(R.string.text_the_server_does_not_support_this_file_format)
                            else -> tr(R.string.text_the_server_returned_an_error, e.status)
                        }
                        is SSLException -> tr(R.string.text_could_not_verify_the_server_s_tls_certificate)
                        else -> null
                    })
                } finally {
                    session.undoFiles.close()
                    // Other drafts and other live editors retain their own references.
                    session.stagedFiles.forEach { repo.forgetPhoto(it) }
                }
            }
        }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) {
        // A temporarily locked keystore or unreadable shelf must leave the durable request intact.
        WorkResult.retry()
    }
}
