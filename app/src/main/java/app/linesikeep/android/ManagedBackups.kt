package app.linesikeep.android

import android.content.Context
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.UUID

/** Scheduling is optional. A manual plan keeps the same target, scope and protected encryption key. */
internal data class PlanSummary(
    val id: String, val target: BackupTarget, val drafts: Boolean, val selection: JournivSelection?,
    val days: Int, val next: Long?,
)

internal class BackupDashboard(
    val status: BackupOverview, val targets: List<BackupTarget>, val device: PlanSummary?, val account: PlanSummary?,
)

internal val backupIntervals = listOf(0, 1, 7, 30)
internal fun JSONObject.intervalDays(): Int =
    (if (has("days")) getInt("days") else 7).also { require(it in backupIntervals) }

internal fun JSONObject.planKey() = ArchiveKey(Base64.getDecoder().decode(getString("salt")),
    Base64.getDecoder().decode(getString("secret")))

internal fun managedPlan(
    key: ArchiveKey, target: BackupTarget, drafts: Boolean, selection: JournivSelection?, days: Int,
): JSONObject {
    require(target.accepts(selection?.owner) && (!drafts || selection == null))
    require(days in backupIntervals && BackupCapability.WRITE in target.capabilities)
    val result = JSONObject().put("id", UUID.randomUUID().toString()).put("target", target.id)
        .put("days", days).put("drafts", drafts)
        .put("salt", Base64.getEncoder().encodeToString(key.salt))
        .put("secret", Base64.getEncoder().encodeToString(key.secret))
    if (selection != null) {
        result.put("owner", selection.owner).put("journals", JSONArray(selection.journals.toList())).put("media", selection.media)
    }
    result.sourceSelection(selection != null)
    return result
}

internal suspend fun Context.copyPlan(
    repo: JournalData, plan: JSONObject, server: Boolean, target: BackupTarget,
): BackupReceipt {
    val key = plan.planKey()
    return try {
        copyBackup(repo, key, plan.getBoolean("drafts"), target = target, selection = plan.sourceSelection(server)) {
            BackupPlan.read(this, server)?.getString("id") == plan.getString("id")
        }
    } finally { key.secret.fill(0) }
}

internal suspend fun Context.runPlan(repo: JournalData, expected: PlanSummary): String {
    val server = expected.selection != null
    val plan = checkNotNull(BackupPlan.read(this, server))
    check(plan.getString("id") == expected.id && plan.appliesTo(server, repo.owner))
    val source = plan.sourceSelection(server)
    check(source == expected.selection && plan.getBoolean("drafts") == expected.drafts)
    return manualReceipt(source?.owner) {
        copyPlan(repo, plan, server, expected.target)
    }.message()
}

/** Reusing the existing derived key never requires the password to be recovered or shown. */
internal suspend fun Context.startPlan(
    repo: JournalData, previous: PlanSummary?, target: BackupTarget, password: String?,
    drafts: Boolean, selection: JournivSelection?, days: Int,
): String {
    val server = selection != null
    fun stillCurrent() = BackupPlan.read(this, server)?.getString("id") == previous?.id
    check(stillCurrent())
    if (selection != null) check(repo.server != null && repo.owner == selection.owner)
    val key = if (password == null) {
        val old = checkNotNull(BackupPlan.read(this, server))
        require(old.getString("id") == previous?.id && old.appliesTo(server, selection?.owner))
        old.planKey()
    } else {
        require(password.isNotBlank() && password.length >= 12)
        ArchiveKey.derive(password)
    }
    try {
        val plan = managedPlan(key, target, drafts, selection, days)
        val receipt = manualReceipt(selection?.owner) {
            copyBackup(repo, key, drafts, target = target, selection = selection, currentPlan = ::stillCurrent)
        }
        if (!receipt.complete) return receipt.message()
        plan.put("last", System.currentTimeMillis()).put("web", receipt.web).put("destination", receipt.destination)
        try {
            if (!BackupPlan.install(this, previous?.id, target, plan)) return tr(R.string.backup_pending)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { return tr(R.string.plan_save_failed) }
        return receipt.message()
    } finally { key.secret.fill(0) }
}
