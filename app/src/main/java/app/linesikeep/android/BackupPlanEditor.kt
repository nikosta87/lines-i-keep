package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal fun intervalText(days: Int) = tr(when (days) {
    0 -> R.string.plan_manual
    1 -> R.string.plan_daily
    7 -> R.string.plan_weekly
    30 -> R.string.plan_30
    else -> error("Unsupported backup interval")
})

@Composable
internal fun PlanEditor(model: JournalModel, data: BackupDashboard, server: Boolean) {
    val plan = if (server) data.account else data.device
    val owner = if (server) model.backupOwner ?: return else null
    if (server && data.status.pausedPlan != null) {
        Page { BackupWarning(R.string.plan_paused) }
        return
    }
    val targets = data.targets.filter { it.accepts(owner) && BackupCapability.WRITE in it.capabilities }
    if (targets.isEmpty()) {
        Page {
            Text(tr(R.string.dest_empty))
            Button(onClick = { model.backupPage(BackupPage.Add) }) { Text(tr(R.string.dest_add)) }
        }
        return
    }
    var id by remember(plan?.id) { mutableStateOf(plan?.target?.id ?: targets.singleOrNull()?.id) }
    val target = targets.firstOrNull { it.id == id }
    val journals = model.snapshot.journals
    val ids = journals.map { it.id }.toSet()
    val missing = plan?.selection?.journals.orEmpty() - ids
    var selected by remember(plan?.id) { mutableStateOf(plan?.selection?.journals.orEmpty()) }
    var media by remember(plan?.id) { mutableStateOf(plan?.selection?.media ?: true) }
    var drafts by remember(plan?.id) { mutableStateOf(plan?.drafts ?: false) }
    var days by remember(plan?.id) { mutableIntStateOf(plan?.days ?: 0) }
    var replace by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val newKey = plan == null || replace
    val valid = !model.busy && target != null &&
        (!newKey || password.isNotBlank() && password.length >= 12 && password == repeat) &&
        (!server || model.accountBackupReady() && selected.any { it in ids })
    Page(Modifier.imePadding()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr(R.string.dest_one), style = MaterialTheme.typography.titleMedium)
            TargetChoice(targets, target) { id = it.id }
            Text(tr(R.string.plan_scope), style = MaterialTheme.typography.titleMedium)
            if (server) {
                Text(tr(R.string.backup_journiv_info))
                if (!model.accountBackupReady()) BackupWarning(R.string.backup_need_connection)
                if (missing.isNotEmpty()) BackupWarning(R.string.plan_scope_changed)
                if (journals.isEmpty()) Text(tr(R.string.backup_no_journals))
                journals.forEach { journal ->
                    val checked = journal.id in selected
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(checked, role = Role.Checkbox, onValueChange = { on ->
                            selected = if (on) selected + journal.id else selected - journal.id
                        }), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, null)
                        Spacer(Modifier.width(10.dp))
                        Text(journal.name)
                    }
                }
                BackupOption(R.string.backup_media, media) { media = it }
            } else {
                Text(tr(R.string.plan_device_hint))
                BackupOption(R.string.backup_drafts, drafts) { drafts = it }
            }
            Text(tr(R.string.plan_interval), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                backupIntervals.forEach { interval ->
                    FilterChip(days == interval, { days = interval }, label = { Text(intervalText(interval)) })
                }
            }
            if (days > 0) Text(tr(R.string.plan_timing), style = MaterialTheme.typography.bodySmall)
            Text(tr(R.string.backup_pass), style = MaterialTheme.typography.titleMedium)
            Text(tr(R.string.plan_keep))
            if (plan != null) BackupOption(R.string.plan_change_key, replace) {
                replace = it
                password = ""
                repeat = ""
            }
            if (newKey) {
                if (plan != null) Text(tr(R.string.plan_old_key))
                BackupField(R.string.backup_pass, password, true) { password = it }
                if (password.length < 12) Text(tr(R.string.backup_length), style = MaterialTheme.typography.bodySmall)
                BackupField(R.string.backup_repeat, repeat, true) { repeat = it }
                if (repeat.isNotEmpty() && password != repeat) BackupWarning(R.string.backup_mismatch)
            }
            Button(onClick = {
                val selection = owner?.let { JournivSelection(it, selected.intersect(ids), media) }
                val secret = password.takeIf { newKey }
                val includeDrafts = !server && drafts
                val interval = days
                model.diaryFile { app, repo ->
                    app.startPlan(repo, plan, checkNotNull(target), secret, includeDrafts, selection, interval)
                }
                model.overlay = Overlay.Backups()
            }, enabled = valid, modifier = Modifier.fillMaxWidth()) { Text(tr(R.string.plan_start)) }
            if (plan != null) {
                if (plan.days > 0) OutlinedButton(onClick = {
                    model.diaryFile { app, _ ->
                        tr(if (BackupPlan.changeInterval(app, plan, 0)) R.string.plan_manual_done else R.string.backup_pending)
                    }
                    model.overlay = Overlay.Backups()
                }, enabled = !model.busy) { Text(tr(R.string.plan_pause)) }
                RemovePlan(model, server, plan.id)
            }
        }
    }
}

@Composable
internal fun RemovePlan(model: JournalModel, server: Boolean, id: String) {
    var confirm by remember(id) { mutableStateOf(false) }
    TextButton(onClick = { confirm = true }, enabled = !model.busy) {
        Text(tr(R.string.plan_remove), color = MaterialTheme.colorScheme.error)
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(tr(R.string.plan_remove)) },
        text = { Text(tr(R.string.plan_remove_hint)) },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                model.diaryFile { app, _ ->
                    BackupPlan.stop(app, server, id)
                    tr(R.string.plan_removed)
                }
                model.overlay = Overlay.Backups()
            }, enabled = !model.busy) { Text(tr(R.string.plan_remove)) }
        },
        dismissButton = { TextButton({ confirm = false }) { Text(tr(R.string.text_cancel)) } },
    )
}
