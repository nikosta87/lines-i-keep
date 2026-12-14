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

private enum class FileTask { Save, Restore, Export }

@Composable
internal fun BackupActions(model: JournalModel) {
    val context = LocalContext.current
    var task by rememberSaveable { mutableStateOf<FileTask?>(null) }
    val revision by BackupPlan.revision.collectAsState()
    var plan by remember { mutableStateOf<BackupStatus?>(null) }
    LaunchedEffect(revision) {
        plan = withContext(Dispatchers.IO) { runCatching { BackupPlan.status(context) }.getOrNull() }
    }
    if (model.server == null) {
        SettingsGroup(tr(R.string.backup_title)) {
            SettingsLink(Glyph.Lock, tr(R.string.backup_create), tr(R.string.backup_intro), !model.busy) { task = FileTask.Save }
            SettingsLink(Glyph.Down, tr(R.string.backup_restore), enabled = !model.busy) { task = FileTask.Restore }
            SettingsLink(Glyph.Up, tr(R.string.backup_export), enabled = !model.busy) { task = FileTask.Export }
        }
        when (task) {
            FileTask.Save, FileTask.Restore -> BackupDialog(model, task == FileTask.Restore) { task = null }
            FileTask.Export -> CollectionDialog(model) { task = null }
            null -> Unit
        }
    }
    plan?.let { current ->
        val last = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(current.last))
        SettingsGroup(tr(R.string.backup_last, last)) {
            val status = when {
                current.failed -> tr(R.string.backup_bad)
                model.server != null -> tr(R.string.backup_paused)
                current.web -> "WebDAV"
                else -> tr(R.string.backup_files)
            }
            SettingsLink(Glyph.Lock, tr(R.string.backup_stop), status, !model.busy) {
                model.diaryFile { app, _ -> BackupPlan.save(app, null); tr(R.string.backup_stopped) }
            }
        }
    }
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
private fun BackupDialog(model: JournalModel, restoring: Boolean, close: () -> Unit) {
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
    val context = LocalContext.current
    var access by remember { mutableStateOf(hasLocalNetworkAccess(context)) }
    val requestLan = rememberLauncherForActivityResult(RequestPermission()) { access = it }
    val valid = password.isNotBlank() && (restoring || password.length >= 12 && password == repeat) &&
        (!web || folder.startsWith("https://") && user.isNotBlank() && credential.isNotEmpty() && (!restoring || name.endsWith(".lik")))
    fun run(uri: Uri?) {
        if (!valid || (!web && uri == null)) return
        model.diaryFile(restoring) { app, repo ->
            val dav = if (web) BackupDav(folder.trim(), user.trim(), credential) else null
            if (restoring) {
                val count = if (dav != null) dav.download(name.trim()) { repo.restoreBackup(it, password) }
                else {
                    require(uri?.scheme == "content")
                    checkNotNull(app.contentResolver.openInputStream(requireNotNull(uri))).use { repo.restoreBackup(it, password) }
                }
                tr(R.string.backup_done, count.moments, count.drafts, count.skipped)
            } else {
                val key = ArchiveKey.derive(password)
                val tree = uri?.takeIf { weekly }
                val path = app.copyBackup(repo, key, drafts, document = uri?.takeUnless { weekly }, tree = tree, dav = dav)
                if (weekly) {
                    if (tree != null) app.contentResolver.takePersistableUriPermission(tree, BackupPlan.GRANT)
                    BackupPlan.save(app, BackupPlan.create(key, drafts, tree, dav))
                }
                if (web || weekly) tr(R.string.backup_saved_named, path) else tr(R.string.backup_saved)
            }
        }
        close()
    }
    val save = rememberLauncherForActivityResult(CreateDocument(ARCHIVE_MIME)) { run(it) }
    val open = rememberLauncherForActivityResult(OpenDocument()) { run(it) }
    val directory = rememberLauncherForActivityResult(OpenDocumentTree()) { run(it) }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = close,
        title = { Text(tr(if (restoring) R.string.backup_restore else R.string.backup_create)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr(if (restoring) R.string.backup_merge else R.string.backup_info))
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
                    Option(R.string.backup_drafts, drafts) { drafts = it }
                    Option(R.string.backup_weekly, weekly) { weekly = it }
                    if (weekly) Text(tr(R.string.backup_weekly_info))
                }
                if (pickerFailed) Text(tr(R.string.backup_error), color = MaterialTheme.colorScheme.error)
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
                restoring && web -> R.string.backup_restore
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
