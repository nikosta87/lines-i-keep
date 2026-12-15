package app.linesikeep.android

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

/** The latest attempt and the last usable copy are different facts. Never put credentials here. */
internal data class BackupStatus(
    val last: Long = 0, val failed: Boolean = false, val web: Boolean = false,
    val destination: String = "", val skipped: Int = 0, val linked: Int = 0, val unavailable: Boolean = false,
    val lastScope: BackupScope? = null, val reminder: BackupReminder? = null,
    // Bind controls to the history they displayed, even for two otherwise identical account copies.
    val reminderOwner: String? = null,
) {
    fun after(receipt: BackupReceipt?, now: Long) = when {
        receipt == null -> copy(failed = true, skipped = 0, linked = 0)
        receipt.complete -> BackupStatus(now, false, receipt.web, receipt.destination,
            lastScope = receipt.scope, reminder = reminder?.after(receipt.scope, now))
        else -> copy(failed = false, skipped = receipt.report!!.skipped, linked = receipt.report.linked)
    }

    fun json() = JSONObject().put("last", last).put("failed", failed).put("web", web)
        .put("destination", destination).put("skipped", skipped).put("linked", linked)
        .put("lastScope", lastScope?.json()).put("reminder", reminder?.json())

    companion object {
        fun read(data: JSONObject) = BackupStatus(data.optLong("last"), data.optBoolean("failed"),
            data.optBoolean("web", data.has("dav")), data.optString("destination"),
            data.optInt("skipped"), data.optInt("linked"),
            lastScope = if (data.has("lastScope")) BackupScope.read(data.getJSONObject("lastScope")) else null,
            reminder = if (data.has("reminder")) BackupReminder.read(data.getJSONObject("reminder")) else null)
    }
}

internal fun JSONObject.appliesTo(server: Boolean, owner: String?): Boolean =
    if (server) owner != null && owner.isNotBlank() && owner == textOrNull("owner")
    else !has("owner") && !has("journals")

internal fun JSONObject.sourceSelection(server: Boolean): JournivSelection? {
    require(appliesTo(server, textOrNull("owner")))
    if (!server) return null
    require(!getBoolean("drafts"))
    val ids = getJSONArray("journals")
    val journals = List(ids.length()) { ids.getString(it) }.toSet()
    require(journals.isNotEmpty() && journals.none(String::isBlank))
    return JournivSelection(getString("owner"), journals, getBoolean("media"))
}

internal data class BackupOverview(
    val device: BackupStatus, val account: BackupStatus?,
    val devicePlan: String?, val accountPlan: String?, val pausedPlan: String?, val pending: Boolean,
    val deviceUnavailable: Boolean, val accountUnavailable: Boolean,
)

// AtomicFile can log a failed rename without throwing. Reopen under the plan lock before
// dropping legacy credentials, releasing a grant or replacing a WorkManager job.
internal fun EncryptedFile.writeBackupSettings(settings: JSONObject) {
    write(settings)
    check(read()?.toString() == settings.toString())
}

internal object BackupPlan {
    private val changes = MutableStateFlow(0L)
    val revision: StateFlow<Long> = changes
    @Synchronized fun changed() { changes.value++ }
    private fun work(server: Boolean) = if (server) "weekly-journiv-backup" else "weekly-device-backup"
    private fun config(context: Context, server: Boolean) =
        EncryptedFile(File(context.filesDir, work(server)), "lines-i-keep-backup-plan")

    private fun history(context: Context, owner: String?): EncryptedFile {
        val id = owner?.let { UUID.nameUUIDFromBytes(it.encodeToByteArray()).toString() } ?: "device"
        return EncryptedFile(File(context.filesDir, "backup-history-$id"), "lines-i-keep-backup-history")
    }

    @Synchronized fun read(context: Context, server: Boolean = false) = config(context, server).read()

    /** Preserve job IDs, keys, grants and timing while upgrading 2.1.2 and earlier test builds. */
    @Synchronized fun migrate(context: Context, server: Boolean): JSONObject? {
        val plan = read(context, server) ?: return null
        if (!plan.has("target")) {
            plan.sourceSelection(server)
            val target = BackupTargets.adopt(context, plan)
            if (!plan.has("web")) plan.put("web", plan.has("dav"))
            plan.put("target", target.id).put("days", 7)
            plan.remove("tree")
            plan.remove("dav")
            config(context, server).writeBackupSettings(plan)
            changed()
        }
        return plan
    }

    @Synchronized fun references(context: Context, id: String) =
        listOf(false, true).any { migrate(context, it)?.textOrNull("target") == id }

    @Synchronized fun dashboard(context: Context, owner: String?): BackupDashboard {
        val plans = listOf(false, true).map { server ->
            runCatching {
                val plan = migrate(context, server) ?: return@runCatching null
                if (!plan.appliesTo(server, owner)) return@runCatching null
                val days = plan.intervalDays()
                val next = if (days == 0) null else runCatching {
                    WorkManager.getInstance(context).getWorkInfosForUniqueWork(work(server)).get(3, TimeUnit.SECONDS)
                        .singleOrNull { !it.state.isFinished }?.nextScheduleTimeMillis
                        ?.takeIf { it > 0 && it < Long.MAX_VALUE }
                }.getOrNull()
                PlanSummary(plan.getString("id"), BackupTargets.forPlan(context, plan), plan.getBoolean("drafts"),
                    plan.sourceSelection(server), days, next)
            }
        }
        val state = overview(context, owner)
        return BackupDashboard(state.copy(
            deviceUnavailable = state.deviceUnavailable || plans[0].isFailure,
            accountUnavailable = state.accountUnavailable || plans[1].isFailure),
            BackupTargets.list(context, owner), plans[0].getOrNull(), plans[1].getOrNull())
    }

    private fun lastStatus(context: Context, owner: String?, plan: JSONObject?): BackupStatus {
        val fallback = plan?.takeIf { it.appliesTo(owner != null, owner) }?.let(BackupStatus::read) ?: BackupStatus()
        return try {
            val status = history(context, owner).read()?.let(BackupStatus::read) ?: return fallback
            val scopes = listOfNotNull(status.lastScope, status.reminder?.scope)
            require(scopes.all { it.journals.isEmpty() == (owner == null) })
            status.copy(reminderOwner = owner?.takeIf { scopes.isNotEmpty() })
        } catch (_: Exception) { fallback.copy(unavailable = true) }
    }

    /** The Entries screen needs neither plan credentials nor a WorkManager or destination lookup. */
    @Synchronized fun reminderStatus(context: Context, owner: String?): BackupStatus = lastStatus(context, owner, null)

    @Synchronized fun setReminder(context: Context, owner: String?, expected: BackupStatus, enabled: Boolean) {
        updateReminder(context, owner, expected) { it.withReminder(enabled, System.currentTimeMillis()) }
    }

    @Synchronized fun snoozeReminder(context: Context, owner: String?, expected: BackupStatus) {
        updateReminder(context, owner, expected) { it.snoozed(System.currentTimeMillis()) }
    }

    private fun updateReminder(
        context: Context, owner: String?, expected: BackupStatus, change: (BackupStatus) -> BackupStatus,
    ) {
        val current = reminderStatus(context, owner)
        check(!current.unavailable && current == expected)
        val updated = change(current)
        history(context, owner).write(updated.json())
        check(reminderStatus(context, owner) == updated)
        changed()
    }

    @Synchronized fun overview(context: Context, owner: String?): BackupOverview {
        // An unreadable plan must not prevent the user stopping the other one.
        fun inspect(server: Boolean) = runCatching {
            read(context, server)?.also { require(it.getString("id").isNotBlank()) }
        }
        val localPlan = inspect(false)
        val remotePlan = inspect(true)
        val device = localPlan.getOrNull()
        val server = remotePlan.getOrNull()
        val active = server?.appliesTo(true, owner) == true
        return BackupOverview(lastStatus(context, null, device), owner?.let { lastStatus(context, it, server) },
            device?.getString("id"), server?.takeIf { active }?.getString("id"),
            server?.takeUnless { active }?.getString("id"),
            device?.optBoolean("pending") == true || server?.optBoolean("pending") == true,
            localPlan.isFailure, remotePlan.isFailure)
    }

    /** Persist the intent before replacing a job. A stopped process can finish registration at startup. */
    @Synchronized fun save(context: Context, plan: JSONObject, server: Boolean): Boolean {
        val previous = read(context, server)
        val selected = plan.sourceSelection(server)
        plan.intervalDays()
        if (plan.has("target")) BackupTargets.forPlan(context, plan)
        if (server && previous != null) require(previous.appliesTo(true, selected?.owner))
        val file = config(context, server)
        file.writeBackupSettings(plan.put("pending", true).put("oldTree", previous?.textOrNull("tree")))
        try {
            register(context, server, plan)
        } catch (e: Exception) {
            if (previous == null) file.clear() else file.write(previous)
            throw e
        }
        return finishRegistration(context, server, plan)
    }

    private fun register(context: Context, server: Boolean, plan: JSONObject) {
        val days = plan.intervalDays()
        if (days == 0) {
            WorkManager.getInstance(context).cancelUniqueWork(work(server)).result.get()
            return
        }
        val network = server || if (plan.has("target")) BackupTargets.forPlan(context, plan).provider.network else plan.has("dav")
        val constraints = Constraints.Builder().setRequiresBatteryNotLow(true)
            .setRequiredNetworkType(if (network) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED).build()
        val request = PeriodicWorkRequestBuilder<DiaryBackupWorker>(days.toLong(), TimeUnit.DAYS)
            .setInitialDelay(days.toLong(), TimeUnit.DAYS).setConstraints(constraints)
            .setInputData(workDataOf("id" to plan.getString("id"), "server" to server)).build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(work(server), ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request).result.get()
    }

    private fun finishRegistration(context: Context, server: Boolean, plan: JSONObject): Boolean {
        // WorkManager has already accepted the job. Keep the pending flag on disk if storage fails.
        return try {
            plan.textOrNull("oldTree")?.let { releaseUnused(context, it.toUri()) }
            plan.remove("oldTree")
            plan.remove("pending")
            config(context, server).writeBackupSettings(plan)
            true
        } catch (_: Exception) { false }
        finally { changes.value++ }
    }

    @Synchronized fun resumeRegistration(context: Context, server: Boolean) {
        val plan = migrate(context, server) ?: return
        if (!plan.optBoolean("pending")) return
        plan.sourceSelection(server)
        register(context, server, plan)
        finishRegistration(context, server, plan)
    }

    @Synchronized fun stop(context: Context, server: Boolean, expected: String) {
        val plan = migrate(context, server) ?: return
        check(plan.getString("id") == expected)
        val owner = plan.textOrNull("owner")
        // A missing history file on an older install must never block disabling a job.
        try {
            val status = lastStatus(context, owner, plan)
            if (!status.unavailable) history(context, owner).write(status.json())
        } catch (_: Exception) { /* Stopping the schedule takes priority. */ }
        config(context, server).clear()
        check(read(context, server) == null)
        changes.value++
        try { WorkManager.getInstance(context).cancelUniqueWork(work(server)).result.get() }
        finally {
            plan.textOrNull("tree")?.let { releaseUnused(context, it.toUri()) }
            plan.textOrNull("oldTree")?.let { releaseUnused(context, it.toUri()) }
        }
    }

    const val GRANT = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    @Synchronized fun releaseUnused(context: Context, uri: Uri) {
        try {
            for (server in listOf(false, true)) {
                if (read(context, server)?.textOrNull("tree") == uri.toString()) return
            }
            if (BackupTargets.usesTree(context, uri)) return
            context.contentResolver.releasePersistableUriPermission(uri, GRANT)
        } catch (_: Exception) { /* Retain the grant if we cannot rule out another user of this folder. */ }
    }

    /** Legacy encoding retained for compatibility checks against 2.1.2. */
    fun create(key: ArchiveKey, drafts: Boolean, tree: Uri?, dav: BackupDav?, selection: JournivSelection? = null): JSONObject {
        require((tree == null) != (dav == null))
        val plan = JSONObject().put("id", UUID.randomUUID().toString()).put("drafts", drafts)
            .put("salt", Base64.getEncoder().encodeToString(key.salt))
            .put("secret", Base64.getEncoder().encodeToString(key.secret))
            .put("tree", tree?.toString()).put("dav", dav?.settings()).put("last", System.currentTimeMillis())
        if (selection != null) {
            plan.put("owner", selection.owner).put("journals", JSONArray(selection.journals.toList())).put("media", selection.media)
            plan.sourceSelection(true)
        }
        return plan
    }

    @Synchronized fun changeInterval(context: Context, plan: PlanSummary, days: Int): Boolean {
        val server = plan.selection != null
        val current = checkNotNull(read(context, server))
        check(current.getString("id") == plan.id)
        return save(context, current.put("id", UUID.randomUUID().toString()).put("days", days), server)
    }

    @Synchronized fun install(context: Context, expected: String?, target: BackupTarget, plan: JSONObject): Boolean {
        val server = plan.has("owner")
        check(read(context, server)?.getString("id") == expected)
        check(BackupTargets.forPlan(context, plan).revision == target.revision)
        return save(context, plan, server)
    }

    private fun recordHistory(
        context: Context, owner: String?, plan: JSONObject?, receipt: BackupReceipt?,
    ): BackupStatus {
        val prior = lastStatus(context, owner, plan)
        check(!prior.unavailable)
        receipt?.scope?.let { require(it.journals.isEmpty() == (owner == null)) }
        val status = prior.after(receipt, System.currentTimeMillis())
        history(context, owner).write(status.json())
        return status
    }

    @Synchronized fun recordManual(context: Context, owner: String?, receipt: BackupReceipt?): Boolean {
        return try {
            val plan = try { read(context, owner != null) } catch (_: Exception) { null }
            recordHistory(context, owner, plan, receipt)
            true
        } catch (_: Exception) { false }
        finally { changes.value++ }
    }

    @Synchronized fun record(
        context: Context, plan: JSONObject, success: Boolean, receipt: BackupReceipt? = null,
    ) {
        try {
            val owner = plan.textOrNull("owner")
            val current = read(context, owner != null)
            if (current == null) {
                // A user may stop a plan just after a completed transfer. Do not recreate the plan.
                if (receipt != null && (success || !receipt.complete)) recordHistory(context, owner, null, receipt)
                return
            }
            if (current.getString("id") != plan.getString("id") || !current.appliesTo(owner != null, owner)) return
            val completed = if (success) receipt ?: BackupReceipt("", current.has("dav"), "", null)
                else receipt?.takeUnless { it.complete }
            val status = recordHistory(context, owner, current, completed)
            // Retain the legacy status fields for older installations and recovery without history.
            if (success) current.put("last", status.last).put("destination", status.destination).put("web", status.web)
            config(context, owner != null).write(current.put("failed", !success))
        } catch (_: Exception) {
            // Status is best effort. A transfer that already succeeded must never be resubmitted for this.
        } finally { changes.value++ }
    }
}

class DiaryBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        initWorkerResources(context)
        val server = inputData.getBoolean("server", false)
        val plan = try { BackupPlan.migrate(context, server) } catch (_: Exception) {
            return@withContext if (runAttemptCount < 3) Result.retry() else Result.failure()
        } ?: return@withContext Result.success()
        val id = plan.textOrNull("id") ?: return@withContext Result.failure()
        if (inputData.getString("id") != id) return@withContext Result.success()
        val receipt = try {
            val repo = Outbox.repository(context)
            if (server) repo.restoreIdentity()
            if (!plan.appliesTo(server, repo.owner.takeIf { repo.server != null })) return@withContext Result.success()
            if (plan.intervalDays() == 0) return@withContext Result.success()
            context.copyPlan(repo, plan, server, BackupTargets.forPlan(context, plan))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            BackupPlan.record(context, plan, false)
            return@withContext if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
        BackupPlan.record(context, plan, receipt.complete, receipt)
        Result.success()
    }
}
