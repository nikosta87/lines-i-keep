package app.linesikeep.android

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

private enum class FileTask { Save, Account, Restore, Export }

@Composable
internal fun BackupActions(model: JournalModel) {
    val context = LocalContext.current
    val owner = model.backupOwner
    val revision by BackupPlan.revision.collectAsState()
    var overview by remember(owner) { mutableStateOf<BackupOverview?>(null) }
    var unavailable by remember(owner) { mutableStateOf(false) }
    LaunchedEffect(revision, owner) {
        try {
            overview = withContext(Dispatchers.IO) { BackupPlan.overview(context, owner) }
            unavailable = false
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { unavailable = true }
    }
    var task by rememberSaveable(model.workspaceVersion, owner) { mutableStateOf<FileTask?>(null) }
    val online = !model.snapshot.cached && !model.localAccessBlocked && model.loadFailure == null
    SettingsGroup(tr(R.string.backup_title)) {
        SettingsLink(Glyph.Lock, tr(R.string.backup_create), tr(R.string.backup_intro), !model.busy) { task = FileTask.Save }
        overview?.let { BackupDetails(model, it.device, it.devicePlan, false) }
        if (owner != null) {
            SettingsLink(Glyph.Journal, tr(R.string.backup_account),
                tr(if (online) R.string.backup_journiv_scope else R.string.backup_need_connection),
                !model.busy && online) { task = FileTask.Account }
            overview?.let { state -> state.account?.let { BackupDetails(model, it, state.accountPlan, true) } }
        }
        overview?.pausedPlan?.let { StopSchedule(model, true, it, tr(R.string.backup_paused)) }
        if (overview?.pending == true) Text(tr(R.string.backup_pending), Modifier.padding(14.dp))
        if (overview?.deviceUnavailable == true || overview?.accountUnavailable == true) {
            Text(tr(R.string.backup_plan_unavailable), Modifier.padding(14.dp), color = MaterialTheme.colorScheme.error)
        }
        if (unavailable) Text(tr(R.string.backup_status_unavailable), Modifier.padding(14.dp), color = MaterialTheme.colorScheme.error)
        SettingsLink(Glyph.Down, tr(R.string.backup_restore), tr(R.string.backup_target), !model.busy) { task = FileTask.Restore }
        if (owner == null) {
            SettingsLink(Glyph.Up, tr(R.string.backup_export), enabled = !model.busy) { task = FileTask.Export }
        }
    }
    key(model.workspaceVersion, owner) {
        when (val current = task) {
            FileTask.Save, FileTask.Restore, FileTask.Account -> BackupDialog(model, current, overview) { task = null }
            FileTask.Export -> if (owner == null) CollectionDialog(model) { task = null }
            null -> Unit
        }
    }
}

@Composable
private fun BackupDetails(model: JournalModel, status: BackupStatus, planId: String?, server: Boolean) {
    if (status.last > 0L || status.failed || status.skipped > 0 || status.linked > 0) {
        Column(Modifier.padding(start = 50.dp, end = 14.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (status.last > 0L) {
                val last = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(status.last))
                val target = status.destination.ifBlank { if (status.web) "WebDAV" else tr(R.string.backup_files) }
                Text(tr(R.string.backup_last, last, target), style = MaterialTheme.typography.bodySmall)
                Text(tr(if (status.web) R.string.backup_dav_received else R.string.backup_provider_note),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (status.failed) Text(tr(if (server) R.string.backup_server_failed else R.string.backup_bad),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (status.skipped > 0 || status.linked > 0) Text(tr(R.string.backup_incomplete, status.skipped, status.linked),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
    if (status.unavailable) Text(tr(R.string.backup_status_unavailable), Modifier.padding(14.dp))
    if (planId != null) StopSchedule(model, server, planId, tr(if (server) R.string.backup_account_weekly else R.string.backup_device_weekly))
}

@Composable
private fun StopSchedule(model: JournalModel, server: Boolean, planId: String, detail: String) {
    var confirm by remember(planId) { mutableStateOf(false) }
    SettingsLink(Glyph.Lock, tr(R.string.backup_stop), detail, !model.busy) { confirm = true }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(tr(R.string.backup_stop)) },
        text = { Text(detail + "\n\n" + tr(R.string.backup_stop_info)) },
        confirmButton = {
            TextButton({
                confirm = false
                model.diaryFile { app, _ ->
                    BackupPlan.stop(app, server, planId)
                    tr(R.string.backup_stopped)
                }
            }, enabled = !model.busy) { Text(tr(R.string.backup_stop)) }
        },
        dismissButton = { TextButton({ confirm = false }) { Text(tr(R.string.text_cancel)) } },
    )
}

@Composable
private fun Option(label: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Checkbox(checked, onCheckedChange = null)
        Text(tr(label))
    }
}

@Composable
private fun Field(label: Int, text: String, secret: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(text, change, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(tr(label)) },
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
            autoCorrectEnabled = false))
}

@Composable
private fun BackupDialog(model: JournalModel, task: FileTask, overview: BackupOverview?, close: () -> Unit) {
    var web by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var credential by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var weekly by remember { mutableStateOf(false) }
    var drafts by remember { mutableStateOf(false) }
    var pickerFailed by remember { mutableStateOf(false) }
    var pickerExpired by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var access by remember { mutableStateOf(hasLocalNetworkAccess(context)) }
    val requestLan = rememberLauncherForActivityResult(RequestPermission()) { access = it }
    val restoring = task == FileTask.Restore
    val server = task == FileTask.Account
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var media by remember { mutableStateOf(true) }
    var preview by remember { mutableStateOf<RestorePreview?>(null) }
    var input by remember { mutableStateOf<BackupInput?>(null) }
    val weeklyAllowed = overview != null && if (server) {
        !overview.accountUnavailable && overview.pausedPlan == null
    } else !overview.deviceUnavailable
    val valid = !model.busy && password.isNotBlank() && (restoring || password.length >= 12 && password == repeat) &&
        (!server || (model.backupOwner != null && selected.isNotEmpty() && !model.snapshot.cached && !model.localAccessBlocked)) &&
        (!weekly || weeklyAllowed) &&
        (!web || folder.startsWith("https://") && user.isNotBlank() && credential.isNotEmpty() && (!restoring || name.endsWith(".lik")))
    fun run(uri: Uri?) {
        if (uri == null && !web) return
        // Sensitive fields are deliberately not saved across activity or process recreation.
        if (!valid) { pickerExpired = true; return }
        pickerExpired = false
        pickerFailed = false
        val dav = try {
            if (web) BackupDav(folder.trim(), user.trim(), credential) else null
        } catch (_: IllegalArgumentException) {
            pickerFailed = true
            return
        }
        val secret = password
        if (restoring) {
            val source = BackupInput(uri, dav, name.trim())
            model.inspectBackup(source, secret) {
                pickerFailed = it == null
                if (it != null) { input = source; preview = it }
            }
        } else {
            val selection = if (server) JournivSelection(checkNotNull(model.backupOwner), selected, media) else null
            val includeDrafts = !server && drafts
            val repeatWeekly = weekly
            model.diaryFile { app, repo ->
                app.saveBackup(repo, secret, includeDrafts, uri, dav, repeatWeekly, selection)
            }
            close()
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument(ARCHIVE_MIME)) { run(it) }
    val open = rememberLauncherForActivityResult(OpenDocument()) { run(it) }
    val directory = rememberLauncherForActivityResult(OpenDocumentTree()) { run(it) }
    val checked = preview
    if (checked != null) {
        AlertDialog(properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = close,
            title = { Text(tr(R.string.backup_preview)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr(if (checked.fromServer) R.string.backup_from_server else R.string.backup_from_device),
                        style = MaterialTheme.typography.titleMedium)
                    Text(tr(R.string.backup_preview_counts, checked.journals, checked.count.moments, checked.count.drafts,
                        checked.count.skipped, checked.media))
                    if (!checked.includeMedia) Text(tr(R.string.backup_text_only))
                    if (checked.skippedMedia > 0 || checked.linkedMedia > 0)
                        Text(tr(R.string.backup_omissions, checked.skippedMedia, checked.linkedMedia))
                    Text(tr(R.string.backup_merge))
                }
            },
            confirmButton = {
                Button(enabled = !model.busy, onClick = {
                    val source = checkNotNull(input)
                    val secret = password
                    model.diaryFile(restoring = true) { app, repo ->
                        val count = source.read(app) { repo.restoreBackup(it, secret, checked) }
                        tr(R.string.backup_done, count.moments, count.drafts, count.skipped)
                    }
                    close()
                }) { Text(tr(R.string.backup_restore_local)) }
            },
            dismissButton = { TextButton(close) { Text(tr(R.string.text_cancel)) } },
        )
        return
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = close,
        title = { Text(tr(when {
            restoring -> R.string.backup_restore
            server -> R.string.backup_account
            else -> R.string.backup_create
        })) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (server) {
                    Text(tr(R.string.backup_journiv_info))
                    model.snapshot.journals.forEach { journal ->
                        val id = journal.id
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(id in selected, role = Role.Checkbox, onValueChange = { on ->
                                selected = if (on) selected + id else selected - id
                            }), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(id in selected, null)
                            Spacer(Modifier.width(10.dp))
                            Text(journal.name)
                        }
                    }
                    if (model.snapshot.journals.isEmpty()) Text(tr(R.string.backup_no_journals))
                    Option(R.string.backup_media, media) { media = it }
                } else Text(tr(if (restoring) R.string.backup_target else R.string.backup_info))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!web, { web = false }, label = { Text(tr(R.string.backup_files)) })
                    FilterChip(web, { web = true }, label = { Text("WebDAV") })
                }
                if (web) {
                    Text(tr(R.string.backup_dav_note))
                    if (android.os.Build.VERSION.SDK_INT >= 37 && !access) {
                        TextButton({ requestLan.launch(android.Manifest.permission.ACCESS_LOCAL_NETWORK) }) {
                            Text(tr(R.string.backup_lan))
                        }
                    }
                    Field(R.string.backup_dav_url, folder) { folder = it }
                    Field(R.string.backup_dav_user, user) { user = it }
                    Field(R.string.backup_dav_password, credential, true) { credential = it }
                    if (restoring) Field(R.string.backup_filename, name) { name = it }
                } else Text(tr(R.string.backup_providers))
                Field(R.string.backup_pass, password, true) { password = it }
                if (!restoring) {
                    if (password.length < 12) Text(tr(R.string.backup_length), style = MaterialTheme.typography.bodySmall)
                    Field(R.string.backup_repeat, repeat, true) { repeat = it }
                    if (repeat.isNotEmpty() && password != repeat) Text(tr(R.string.backup_mismatch), color = MaterialTheme.colorScheme.error)
                    if (!server) Option(R.string.backup_drafts, drafts) { drafts = it }
                    if (weeklyAllowed) {
                        Option(if (server) R.string.backup_repeat_account else R.string.backup_weekly, weekly) { weekly = it }
                    } else if (server && overview?.pausedPlan != null) Text(tr(R.string.backup_paused))
                    if (weekly) Text(tr(R.string.backup_weekly_info))
                }
                if (pickerExpired) Text(tr(R.string.backup_picker_expired), color = MaterialTheme.colorScheme.error)
                if (pickerFailed) Text(tr(if (restoring) R.string.backup_restore_error else R.string.backup_error), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = {
                try {
                    when {
                        web -> run(null)
                        restoring -> open.launch(arrayOf("*/*"))
                        weekly -> directory.launch(null)
                        else -> save.launch(backupName())
                    }
                } catch (_: android.content.ActivityNotFoundException) { pickerFailed = true }
            }) { Text(tr(when {
                restoring && web -> R.string.backup_preview
                restoring -> R.string.backup_confirm
                web -> R.string.backup_dav_go
                weekly -> R.string.backup_choose_folder
                else -> R.string.backup_create
            })) }
        },
        dismissButton = { TextButton(close) { Text(tr(R.string.text_cancel)) } },
    )
}

@Composable
private fun CollectionDialog(model: JournalModel, close: () -> Unit) {
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var dates by remember { mutableStateOf<ClosedRange<LocalDate>?>(null) }
    var media by remember { mutableStateOf(false) }
    var csv by remember { mutableStateOf(false) }
    var journals by remember { mutableStateOf(false) }
    var period by remember { mutableStateOf(false) }
    val filter = ExportFilter(selected, dates, media && !csv)
    val size = model.snapshot.moments.count(filter::includes)
    val format = if (csv) DiaryFormat.Csv else DiaryFormat.Collection
    val save = rememberLauncherForActivityResult(CreateDocument(format.mime)) { uri ->
        if (uri != null) {
            model.diaryFile { app, repo ->
                PlaybackFile(app.cacheDir).use { temp ->
                    temp.path.outputStream().use { repo.exportDiary(filter, format, it) }
                    app.writeDocument(uri) { out -> temp.path.inputStream().use { it.copyTo(out) } }
                }
                tr(R.string.backup_exported)
            }
            close()
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text(tr(R.string.backup_export)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr(R.string.backup_export_warning))
            Box {
                OutlinedButton({ journals = true }) {
                    Text(if (selected.isEmpty()) tr(R.string.backup_all)
                        else model.snapshot.journals.filter { it.id in selected }.joinToString { it.name }, maxLines = 2)
                }
                DropdownMenu(journals, { journals = false }) {
                    DropdownMenuItem({ Text(tr(R.string.backup_all)) }, { selected = emptySet(); journals = false })
                    model.snapshot.journals.forEach { j ->
                        DropdownMenuItem(text = { Text(j.name) }, leadingIcon = { Checkbox(j.id in selected, null) },
                            onClick = { selected = if (j.id in selected) selected - j.id else selected + j.id })
                    }
                    DropdownMenuItem({ Text(tr(R.string.text_apply)) }, { journals = false })
                }
            }
            OutlinedButton({ period = true }) { Text(dates?.let { "${it.start} – ${it.endInclusive}" } ?: tr(R.string.search_choose_dates)) }
            FilterChip(!csv, { csv = false }, label = { Text(tr(R.string.backup_collection)) })
            FilterChip(csv, { csv = true }, label = { Text(tr(R.string.backup_csv)) })
            if (!csv) Option(R.string.backup_media, media) { media = it }
            Text(tr(R.string.backup_count, size))
        }
    }, confirmButton = {
        Button({ save.launch("Lines-I-Keep-${LocalDate.now()}.${format.suffix}") }, enabled = size > 0) { Text(tr(R.string.text_export)) }
    }, dismissButton = { TextButton(close) { Text(tr(R.string.text_cancel)) } })
    if (period) DateSearchDialog(dates, { period = false }) { dates = it; period = false }
}

@Composable
internal fun rememberEntryExport(moment: Moment, model: JournalModel): () -> Unit {
    var show by rememberSaveable { mutableStateOf(false) }
    if (show) AlertDialog(onDismissRequest = { show = false }, title = { Text(tr(R.string.backup_single)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(tr(R.string.backup_export_warning))
            Text(tr(R.string.backup_single_info), Modifier.padding(vertical = 12.dp))
            listOf(DiaryFormat.Pdf, DiaryFormat.Markdown, DiaryFormat.Text).forEach { format ->
                val save = rememberLauncherForActivityResult(CreateDocument(format.mime)) { uri ->
                    if (uri != null) {
                        model.diaryFile { app, _ ->
                            app.writeDocument(uri) { moment.exportSingle(format, it) }
                            tr(R.string.backup_exported)
                        }
                        show = false
                    }
                }
                TextButton({ save.launch("Lines-I-Keep-${moment.date}.${format.suffix}") }) {
                    Text(when (format) { DiaryFormat.Pdf -> "PDF"; DiaryFormat.Markdown -> "Markdown"; else -> tr(R.string.backup_text) })
                }
            }
        }
    }, confirmButton = { TextButton({ show = false }) { Text(tr(R.string.text_cancel)) } })
    return { show = true }
}
