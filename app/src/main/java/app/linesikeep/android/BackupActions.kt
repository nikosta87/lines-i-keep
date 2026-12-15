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
import java.time.format.FormatStyle

internal enum class FileTask { Save, Account, Restore, Verify, Export }

@Composable
internal fun BackupOption(label: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Checkbox(checked, onCheckedChange = null)
        Text(tr(label))
    }
}

@Composable
internal fun BackupField(label: Int, text: String, secret: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(text, change, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(tr(label)) },
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
            autoCorrectEnabled = false))
}

@Composable
internal fun BackupDialog(
    model: JournalModel, task: FileTask, targets: List<BackupTarget> = emptyList(),
    existing: BackupInput? = null, filename: String? = null, close: () -> Unit,
) {
    var web by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var pickedFolder by remember { mutableStateOf<FolderPath?>(null) }
    var user by remember { mutableStateOf("") }
    var credential by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<BackupTarget?>(null) }
    var drafts by remember { mutableStateOf(false) }
    var pickerFailed by remember { mutableStateOf(false) }
    var pickerExpired by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var access by remember { mutableStateOf(hasLocalNetworkAccess(context)) }
    val requestLan = rememberLauncherForActivityResult(RequestPermission()) { access = it }
    val restoring = task == FileTask.Restore || task == FileTask.Verify
    val server = task == FileTask.Account
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var media by remember { mutableStateOf(true) }
    var preview by remember { mutableStateOf<RestorePreview?>(null) }
    var input by remember { mutableStateOf<BackupInput?>(null) }
    val picker = rememberBackupPicker(model)
    val valid = !model.busy && !picker.waiting && password.isNotBlank() && (restoring || password.length >= 12 && password == repeat) &&
        (!server || (model.accountBackupReady() && selected.isNotEmpty())) &&
        (!web || folder.startsWith("https://") && user.isNotBlank() && credential.isNotEmpty() && (!restoring || name.endsWith(".lik")))
    fun run(request: BackupRequest.Archive, uri: Uri?) {
        pickerExpired = false
        pickerFailed = false
        val dav = try {
            if (uri == null && web) BackupDav(folder.trim(), user.trim(), credential) else null
        } catch (_: IllegalArgumentException) {
            pickerFailed = true
            return
        }
        val secret = request.password
        if (restoring) {
            val source = if (uri != null) BackupInput(uri) else existing ?: BackupInput(dav = dav, name = name.trim())
            model.inspectBackup(source, secret) {
                pickerFailed = it == null
                if (it != null) { input = source; preview = it }
            }
        } else {
            val chosen = target.takeIf { uri == null }
            model.diaryFile { app, repo ->
                app.saveBackup(repo, secret, request.drafts, uri, dav, request.selection, chosen)
            }
            close()
        }
    }
    fun picked(uri: Uri?) {
        val request = picker.consume() as? BackupRequest.Archive
        if (request == null || request.task != task || existing != null ||
            (server && (!model.accountBackupReady() || request.selection?.owner != model.backupOwner))) {
            pickerExpired = true
            return
        }
        // A cancelled picker returns to the same choices even after unlocking the diary.
        password = request.password
        if (!restoring) repeat = request.password
        drafts = request.drafts
        request.selection?.let { selected = it.journals; media = it.media }
        if (uri != null) run(request, uri)
    }
    val save = rememberLauncherForActivityResult(CreateDocument(ARCHIVE_MIME), ::picked)
    val open = rememberLauncherForActivityResult(OpenDocument(), ::picked)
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
                    Text(tr(if (task == FileTask.Verify) R.string.archive_valid else R.string.backup_merge))
                }
            },
            confirmButton = {
                if (task == FileTask.Verify) {
                    Button(onClick = close) { Text(tr(R.string.backup_close)) }
                } else Button(enabled = !model.busy, onClick = {
                    val source = checkNotNull(input)
                    val secret = password
                    model.diaryFile(restoring = true) { app, repo ->
                        val count = source.read(app) { repo.restoreBackup(it, secret, checked) }
                        tr(R.string.backup_done, count.moments, count.drafts, count.skipped)
                    }
                    close()
                }) { Text(tr(R.string.backup_restore_local)) }
            },
            dismissButton = { if (task != FileTask.Verify) TextButton(close) { Text(tr(R.string.text_cancel)) } },
        )
        return
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = close,
        title = { Text(tr(when {
            task == FileTask.Verify -> R.string.archive_check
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
                    BackupOption(R.string.backup_media, media) { media = it }
                } else Text(tr(if (restoring) R.string.backup_target else R.string.backup_info))
                if (existing != null) {
                    Text(filename.orEmpty(), style = MaterialTheme.typography.titleSmall)
                } else {
                    val available = targets.filter {
                        BackupCapability.WRITE in it.capabilities && it.accepts(if (server) model.backupOwner else null)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!web && target == null, { web = false; target = null }, label = { Text(tr(R.string.backup_files)) })
                        FilterChip(web, { web = true; target = null }, label = { Text(tr(R.string.dest_dav)) })
                        if (!restoring && available.isNotEmpty()) {
                            FilterChip(target != null, { web = false; target = available.first() },
                                label = { Text(tr(R.string.dest_saved)) })
                        }
                    }
                    if (web) {
                        Text(tr(R.string.backup_dav_note))
                        if (android.os.Build.VERSION.SDK_INT >= 37 && !access) {
                            TextButton({ requestLan.launch(android.Manifest.permission.ACCESS_LOCAL_NETWORK) }) {
                                Text(tr(R.string.backup_lan))
                            }
                        }
                        BackupField(R.string.backup_dav_url, folder) { folder = it; credential = ""; pickedFolder = null }
                        BackupField(R.string.backup_dav_user, user) { user = it; credential = ""; pickedFolder = null }
                        BackupField(R.string.backup_dav_password, credential, true) { credential = it }
                        val address = folder.trim()
                        val input = TargetInput(BackupProviders.webDav, "", address, user.trim(), credential, picked = pickedFolder)
                        BackupFolderChooser(input, null, !model.busy && address.startsWith("https://") &&
                            user.isNotBlank() && credential.isNotEmpty()) { path, url ->
                            pickedFolder = path
                            folder = url
                        }
                        if (restoring) BackupField(R.string.backup_filename, name) { name = it }
                    } else if (target != null) {
                        TargetChoice(available, target) { target = it }
                    } else Text(tr(R.string.backup_providers))
                }
                BackupField(R.string.backup_pass, password, true) { password = it }
                if (!restoring) {
                    if (password.length < 12) Text(tr(R.string.backup_length), style = MaterialTheme.typography.bodySmall)
                    BackupField(R.string.backup_repeat, repeat, true) { repeat = it }
                    if (repeat.isNotEmpty() && password != repeat) Text(tr(R.string.backup_mismatch), color = MaterialTheme.colorScheme.error)
                    if (!server) BackupOption(R.string.backup_drafts, drafts) { drafts = it }
                }
                if (pickerExpired) Text(tr(R.string.backup_picker_expired), color = MaterialTheme.colorScheme.error)
                if (pickerFailed) Text(tr(if (restoring) R.string.backup_restore_error else R.string.backup_error), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = {
                val selection = if (server) JournivSelection(checkNotNull(model.backupOwner), selected, media) else null
                val request = BackupRequest.Archive(task, password, !server && drafts, selection)
                if (web || existing != null || target != null) run(request, null)
                else pickerFailed = !picker.launch(request) {
                    if (restoring) open.launch(arrayOf("*/*")) else save.launch(backupName())
                }
            }) { Text(tr(when {
                restoring && (web || existing != null) -> R.string.backup_preview
                restoring -> R.string.backup_confirm
                web -> R.string.backup_dav_go
                else -> R.string.backup_create
            })) }
        },
        dismissButton = { TextButton(close) { Text(tr(R.string.text_cancel)) } },
    )
}

@Composable
internal fun CollectionDialog(model: JournalModel, close: () -> Unit) {
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var dates by remember { mutableStateOf<ClosedRange<LocalDate>?>(null) }
    var media by remember { mutableStateOf(false) }
    var csv by remember { mutableStateOf(false) }
    var journals by remember { mutableStateOf(false) }
    var period by remember { mutableStateOf(false) }
    val filter = ExportFilter(selected, dates, media && !csv)
    val size = model.snapshot.moments.count(filter::includes)
    val format = if (csv) DiaryFormat.Csv else DiaryFormat.Collection
    val picker = rememberBackupPicker(model)
    var pickerFailed by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(CreateDocument(format.mime)) { uri ->
        val request = picker.consume() as? BackupRequest.Export
        if (request == null || model.backupOwner != null) {
            pickerFailed = true
        } else if (uri == null) {
            selected = request.filter.journals
            dates = request.filter.dates
            media = request.filter.media
            csv = request.format == DiaryFormat.Csv
        } else {
            model.diaryFile { app, repo ->
                PlaybackFile(app.cacheDir).use { temp ->
                    temp.path.outputStream().use { repo.exportDiary(request.filter, request.format, it) }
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
                        else model.snapshot.journals.filter { it.id in selected }.joinToString { it.label }, maxLines = 2)
                }
                DropdownMenu(journals, { journals = false }) {
                    DropdownMenuItem({ Text(tr(R.string.backup_all)) }, { selected = emptySet(); journals = false })
                    model.snapshot.journals.forEach { j ->
                        DropdownMenuItem(text = { Text(j.label) }, leadingIcon = { Checkbox(j.id in selected, null) },
                            onClick = { selected = if (j.id in selected) selected - j.id else selected + j.id })
                    }
                    DropdownMenuItem({ Text(tr(R.string.text_apply)) }, { journals = false })
                }
            }
            OutlinedButton({ period = true }) {
                Text(dates?.let {
                    val locale = appLocale()
                    tr(R.string.backup_date_range, dayLabel(it.start, FormatStyle.MEDIUM, locale),
                        dayLabel(it.endInclusive, FormatStyle.MEDIUM, locale))
                } ?: tr(R.string.search_choose_dates))
            }
            FilterChip(!csv, { csv = false }, label = { Text(tr(R.string.backup_collection)) })
            FilterChip(csv, { csv = true }, label = { Text(tr(R.string.backup_csv)) })
            if (!csv) BackupOption(R.string.backup_media, media) { media = it }
            Text(trQuantity(R.plurals.backup_count, size, size))
            if (pickerFailed) BackupWarning(R.string.backup_picker_expired)
        }
    }, confirmButton = {
        Button({
            pickerFailed = !picker.launch(BackupRequest.Export(filter, format)) {
                save.launch("Lines-I-Keep-${LocalDate.now()}.${format.suffix}")
            }
        }, enabled = size > 0 && !model.busy && !picker.waiting) { Text(tr(R.string.text_export)) }
    }, dismissButton = { TextButton(close) { Text(tr(R.string.text_cancel)) } })
    if (period) DateSearchDialog(dates, { period = false }) { dates = it; period = false }
}

@Composable
internal fun rememberEntryExport(moment: Moment, model: JournalModel): () -> Unit {
    val workspace = model.workspaceVersion
    val owner = model.backupOwner
    var show by rememberSaveable { mutableStateOf(false) }
    if (show) AlertDialog(onDismissRequest = { show = false }, title = { Text(tr(R.string.backup_single)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(tr(R.string.backup_export_warning))
            Text(tr(R.string.backup_single_info), Modifier.padding(vertical = 12.dp))
            listOf(DiaryFormat.Pdf, DiaryFormat.Markdown, DiaryFormat.Text).forEach { format ->
                val save = rememberLauncherForActivityResult(CreateDocument(format.mime)) { uri ->
                    if (uri != null) {
                        model.diaryFile { app, repo ->
                            check(model.workspaceVersion == workspace && owner == model.backupOwner)
                            if (owner == null) check(repo.server == null && moment in repo.deviceDiary().moments)
                            app.writeDocument(uri) { moment.exportSingle(format, it) }
                            tr(R.string.backup_exported)
                        }
                        show = false
                    }
                }
                TextButton({ save.launch("Lines-I-Keep-${moment.date}.${format.suffix}") }) {
                    Text(tr(when (format) {
                        DiaryFormat.Pdf -> R.string.backup_pdf
                        DiaryFormat.Markdown -> R.string.backup_markdown
                        else -> R.string.backup_text
                    }))
                }
            }
        }
    }, confirmButton = { TextButton({ show = false }) { Text(tr(R.string.text_cancel)) } })
    return { show = true }
}
