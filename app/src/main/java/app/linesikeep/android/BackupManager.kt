package app.linesikeep.android

import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

enum class BackupPage(val title: Int) {
    Home(R.string.backup_title), Add(R.string.dest_add), Edit(R.string.dest_edit),
    Device(R.string.plan_device), Account(R.string.plan_account), Files(R.string.archive_list),
}

internal fun JournalModel.backupPage(page: BackupPage, id: String? = null, revision: String? = null) {
    if (!busy) overlay = Overlay.Backups(page, id, revision, overlay as? Overlay.Backups)
}

@Composable
internal fun BackupManager(model: JournalModel, route: Overlay.Backups) {
    val context = LocalContext.current
    val owner = model.backupOwner
    val revision by BackupPlan.revision.collectAsState()
    var dashboard by remember(owner) { mutableStateOf<BackupDashboard?>(null) }
    var failed by remember(owner) { mutableStateOf(false) }
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        val secure = WindowManager.LayoutParams.FLAG_SECURE
        val alreadySecure = ((window?.attributes?.flags ?: 0) and secure) != 0
        if (!alreadySecure) window?.addFlags(secure)
        onDispose { if (!alreadySecure) window?.clearFlags(secure) }
    }
    LaunchedEffect(owner, revision) {
        try {
            dashboard = withContext(Dispatchers.IO) { BackupPlan.dashboard(context, owner) }
            failed = false
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { dashboard = null; failed = true }
    }
    val data = dashboard
    key(route) {
        if (failed) {
            Page {
                BackupWarning(R.string.backup_status_unavailable)
                OneTimeActions(model, emptyList())
            }
        } else if (data == null) {
            Page { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        } else when (route.page) {
            BackupPage.Home -> BackupHome(model, data)
            BackupPage.Add -> TargetEditor(model, null)
            BackupPage.Edit -> {
                val target = data.targets.find { it.id == route.id && it.revision == route.revision }
                if (target != null) TargetEditor(model, target)
                else Page { BackupWarning(R.string.dest_missing) }
            }
            BackupPage.Device, BackupPage.Account -> PlanEditor(model, data, route.page == BackupPage.Account)
            BackupPage.Files -> ExistingBackups(model, data.targets, route.id)
        }
    }
}

@Composable
internal fun BackupWarning(label: Int) {
    Text(tr(label), Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error)
}

@Composable
private fun BackupHome(model: JournalModel, data: BackupDashboard) {
    val status = data.status
    Page {
        SettingsGroup(tr(R.string.dest_title)) {
            if (data.targets.isEmpty()) Text(tr(R.string.dest_empty), Modifier.padding(16.dp))
            data.targets.forEach { target ->
                SettingsLink(Glyph.Settings, target.name, target.detail, !model.busy) {
                    model.backupPage(BackupPage.Edit, target.id, target.revision)
                }
            }
            SettingsLink(Glyph.Plus, tr(R.string.dest_add), enabled = !model.busy) { model.backupPage(BackupPage.Add) }
        }
        SettingsGroup(tr(R.string.plan_title)) {
            PlanRow(model, false, status.device, data.device, status.deviceUnavailable)
            if (status.pausedPlan != null) {
                Text(tr(R.string.plan_paused), Modifier.padding(16.dp))
                RemovePlan(model, true, status.pausedPlan)
                // Only the signed-in account's history is available while another plan is paused.
                status.account?.let { active ->
                    if (active.last > 0 || active.unavailable || active.failed || active.skipped > 0 || active.linked > 0) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(tr(R.string.plan_account), style = MaterialTheme.typography.titleSmall)
                            ProvideTextStyle(MaterialTheme.typography.bodySmall) { BackupHistory(active, server = true) }
                        }
                    }
                }
            } else if (status.account != null) {
                PlanRow(model, true, status.account, data.account, status.accountUnavailable)
            }
            if (status.pending) Text(tr(R.string.backup_pending), Modifier.padding(16.dp))
        }
        BackupReminderSettings(model, status)
        SettingsGroup(tr(R.string.archive_list)) {
            if (data.targets.any { BackupCapability.LIST in it.capabilities }) {
                SettingsLink(Glyph.Search, tr(R.string.archive_open), tr(R.string.archive_hint), !model.busy) {
                    model.backupPage(BackupPage.Files)
                }
            }
            var open by rememberSaveable { mutableStateOf(false) }
            SettingsLink(Glyph.Down, tr(R.string.archive_external), tr(R.string.archive_external_hint), !model.busy) { open = true }
            if (open) BackupDialog(model, FileTask.Restore) { open = false }
        }
        OneTimeActions(model, data.targets, external = false)
    }
}

internal fun JournalModel.accountBackupReady() =
    backupOwner != null && !snapshot.cached && !localAccessBlocked && loadFailure == null

@Composable
private fun OneTimeActions(model: JournalModel, targets: List<BackupTarget>, external: Boolean = true) {
    var task by rememberSaveable { mutableStateOf<FileTask?>(null) }
    SettingsGroup(tr(R.string.plan_options)) {
        SettingsLink(Glyph.Lock, tr(R.string.plan_once), tr(R.string.plan_once_detail), !model.busy) { task = FileTask.Save }
        if (model.backupOwner != null) SettingsLink(Glyph.Journal, tr(R.string.plan_once_account),
            tr(if (model.accountBackupReady()) R.string.backup_journiv_scope else R.string.backup_need_connection),
            !model.busy && model.accountBackupReady()) { task = FileTask.Account }
        if (external) SettingsLink(Glyph.Down, tr(R.string.backup_restore), enabled = !model.busy) { task = FileTask.Restore }
        if (model.backupOwner == null) SettingsLink(Glyph.Up, tr(R.string.backup_export), enabled = !model.busy) { task = FileTask.Export }
    }
    task?.let {
        if (it == FileTask.Export) CollectionDialog(model) { task = null }
        else BackupDialog(model, it, targets) { task = null }
    }
}

/** File timestamps, schedules and reminders are device times, independent of the selected journal. */
internal fun backupTimestamp(time: Long, zone: ZoneId, use24Hour: Boolean, locale: Locale): String =
    timestampLabel(Instant.ofEpochMilli(time).atZone(zone), use24Hour, locale)

@Composable
internal fun dateText(time: Long): String {
    val zone = ZoneId.systemDefault()
    val use24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val locale = appLocale()
    return remember(time, zone, use24Hour, locale) { backupTimestamp(time, zone, use24Hour, locale) }
}

@Composable
private fun BackupHistory(status: BackupStatus, server: Boolean) {
    if (status.unavailable) BackupWarning(R.string.backup_status_unavailable)
    if (status.last > 0) {
        val target = status.destination.ifBlank { tr(if (status.web) R.string.dest_dav else R.string.backup_files) }
        Text(tr(R.string.backup_last, dateText(status.last), target))
        Text(tr(if (status.web) R.string.backup_dav_received else R.string.backup_provider_note))
    }
    if (status.failed) BackupWarning(if (server) R.string.backup_server_failed else R.string.backup_bad)
    if (status.skipped > 0 || status.linked > 0) Text(tr(R.string.backup_incomplete, status.skipped, status.linked),
        color = MaterialTheme.colorScheme.error)
}

@Composable
private fun PlanRow(model: JournalModel, server: Boolean, status: BackupStatus, plan: PlanSummary?, unavailable: Boolean) {
    val available = !server || model.accountBackupReady()
    val label = if (server) R.string.plan_account else R.string.plan_device
    val summary = plan?.let { it.target.name + " · " + intervalText(it.days) } ?: tr(R.string.plan_new)
    SettingsLink(if (server) Glyph.Journal else Glyph.Book, tr(label), summary, !model.busy && !unavailable) {
        model.backupPage(if (server) BackupPage.Account else BackupPage.Device)
    }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ProvideTextStyle(MaterialTheme.typography.bodySmall) {
            if (unavailable) BackupWarning(R.string.backup_plan_unavailable)
            BackupHistory(status, server)
            plan?.next?.let { Text(tr(R.string.plan_next, dateText(it))) }
            if (!available) Text(tr(R.string.backup_need_connection))
        }
        if (plan != null) {
            FilledTonalButton(onClick = { model.diaryFile { app, repo -> app.runPlan(repo, plan) } },
                enabled = !model.busy && available) { Text(tr(R.string.plan_run)) }
        }
    }
}

@Composable
internal fun TargetChoice(targets: List<BackupTarget>, current: BackupTarget?, select: (BackupTarget) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(current?.name ?: tr(R.string.dest_choose), Modifier.weight(1f))
            Mark(Glyph.Down, size = 18, description = tr(R.string.dest_choose))
        }
        DropdownMenu(expanded, { expanded = false }) {
            targets.forEach { target ->
                DropdownMenuItem(text = {
                    Column {
                        Text(target.name)
                        Text(target.detail, style = MaterialTheme.typography.bodySmall)
                    }
                }, onClick = { expanded = false; select(target) })
            }
        }
    }
    if (current != null) Text(current.detail, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ExistingBackups(model: JournalModel, targets: List<BackupTarget>, initial: String?) {
    val choices = targets.filter { BackupCapability.LIST in it.capabilities }
    var chosen by rememberSaveable { mutableStateOf(initial ?: choices.firstOrNull()?.id) }
    val target = choices.find { it.id == chosen }
    Column(Modifier.fillMaxSize().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = JournalLayout.ReadingWidth).fillMaxWidth()
            .padding(horizontal = LocalJournalLayout.current.margin, vertical = 6.dp)) {
            TargetChoice(choices, target) { if (!model.busy) chosen = it.id }
        }
        if (target == null) BackupWarning(R.string.dest_missing)
        else key(target.id, target.revision) {
            var inspect by remember { mutableStateOf<Pair<BackupItem, Boolean>?>(null) }
            BackupBrowser(model, target) { item, restore -> inspect = item to restore }
            inspect?.let { (item, restore) ->
                BackupDialog(model, if (restore) FileTask.Restore else FileTask.Verify,
                    existing = BackupInput(target = target, item = item), filename = item.name) { inspect = null }
            }
        }
    }
}
