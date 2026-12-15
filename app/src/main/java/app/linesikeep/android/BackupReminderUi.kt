package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.CancellationException

internal enum class ReminderAction { Enable, Disable, Snooze, Open }

// Compose may skip a transient paused state while frames are suspended in the background.
@Composable
internal fun rememberBackupResume(): Int {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return resumed
}

private fun BackupScope.description(model: JournalModel): String {
    if (journals.isEmpty()) return tr(if (drafts) R.string.backup_reminder_private else R.string.backup_reminder_saved)
    val names = model.snapshot.journals.filter { it.id in journals }.map { it.name }
    val selection = if (names.size == journals.size) names.joinToString(", ")
        else trQuantity(R.plurals.backup_reminder_count, journals.size, journals.size)
    return tr(if (media) R.string.backup_reminder_media else R.string.backup_reminder_text, selection)
}

@Composable
internal fun BackupReminderSettings(model: JournalModel, overview: BackupOverview) {
    val resume = rememberBackupResume()
    SettingsGroup(tr(R.string.backup_reminder_title)) {
        Text(tr(R.string.backup_reminder_info), Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium)
        key(resume) {
            ReminderSwitch(model, overview.device, account = false)
            overview.account?.let { ReminderSwitch(model, it, account = true) }
        }
    }
}

@Composable
private fun ReminderSwitch(model: JournalModel, status: BackupStatus, account: Boolean) {
    val now = System.currentTimeMillis()
    val rule = status.reminder
    val scope = rule?.scope ?: status.lastScope
    val future = status.last > now || (rule?.lastMatching ?: 0) > now
    val hint = when {
        status.unavailable -> tr(R.string.backup_status_unavailable)
        future -> tr(R.string.backup_reminder_clock)
        scope == null || status.last <= 0 -> tr(R.string.backup_reminder_start)
        else -> listOfNotNull(
            scope.description(model),
            tr(R.string.backup_reminder_last, dateText(rule?.lastMatching ?: status.last)),
            rule?.snoozeUntil?.takeIf { it > now }?.let { tr(R.string.backup_reminder_until, dateText(it)) },
            if (status.failed || status.skipped > 0 || status.linked > 0) tr(R.string.backup_reminder_problem) else null,
        ).joinToString("\n")
    }
    SettingsSwitch(if (account) Glyph.Journal else Glyph.Book,
        tr(if (account) R.string.plan_account else R.string.plan_device), rule != null, hint,
        enabled = !model.busy && !status.unavailable && (!account || model.backupOwner == status.reminderOwner) &&
            (rule != null || (scope != null && !future && status.last > 0))) {
        model.reminderAction(status, if (it) ReminderAction.Enable else ReminderAction.Disable)
    }
}

@Composable
internal fun BackupReminderRow(model: JournalModel) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resume = rememberBackupResume()
    if (lifecycle != Lifecycle.State.RESUMED || !model.dataReady || model.overlay != null) return
    val owner = model.backupOwner
    if (model.server != null && owner == null) return
    val context = LocalContext.current.applicationContext
    val revision by BackupPlan.revision.collectAsState()
    // Drop both the prompt and its dialog on lock, workspace change or a new worker result.
    key(model.workspaceVersion, owner, revision, resume) {
        var due by remember { mutableStateOf<BackupStatus?>(null) }
        LaunchedEffect(Unit) {
            val current = try { model.accountRead { BackupPlan.reminderStatus(context, owner) } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { return@LaunchedEffect }
            if (current.reminderDue(System.currentTimeMillis())) due = current
        }
        due?.let { ReminderPrompt(model, it) }
    }
}

@Composable
private fun ReminderPrompt(model: JournalModel, status: BackupStatus) {
    val rule = status.reminder ?: return
    val owner = status.reminderOwner
    var opened by remember { mutableStateOf(false) }
    val title = tr(if (owner == null) R.string.backup_reminder_device else R.string.backup_reminder_account)
    val last = tr(R.string.backup_reminder_last, dateText(rule.lastMatching))
    Surface(shape = MaterialTheme.shapes.large, modifier = Modifier.padding(vertical = 4.dp)) {
        SettingsLink(Glyph.Calendar, title, last, !model.busy) { opened = true }
    }
    if (opened) AlertDialog(
        onDismissRequest = { opened = false },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(last)
                Text(rule.scope.description(model))
                Text(tr(R.string.backup_reminder_prompt))
            }
        },
        confirmButton = {
            Button({ opened = false; model.reminderAction(status, ReminderAction.Open) }, enabled = !model.busy) {
                Text(tr(R.string.backup_reminder_open))
            }
        },
        dismissButton = {
            TextButton({ opened = false; model.reminderAction(status, ReminderAction.Snooze) }, enabled = !model.busy) {
                Text(tr(R.string.backup_reminder_later))
            }
        },
    )
}
