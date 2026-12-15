package app.linesikeep.android

import android.content.Context
import android.net.Uri
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Instant
import java.time.ZoneId

@Composable
internal fun BackupBrowser(model: JournalModel, target: BackupTarget, onInspect: (BackupItem, Boolean) -> Unit) {
    key(model.workspaceVersion, model.backupOwner, target.id, target.revision) {
        BackupFiles(model, target, onInspect)
    }
}

@Composable
private fun BackupFiles(model: JournalModel, target: BackupTarget, onInspect: (BackupItem, Boolean) -> Unit) {
    val context = LocalContext.current
    val owner = model.backupOwner
    var files by remember { mutableStateOf<List<BackupItem>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var removal by remember { mutableStateOf<BackupItem?>(null) }
    val download = rememberBackupPicker(model)
    var pickerError by remember { mutableStateOf<String?>(null) }
    val loading = files == null && loadError == null
    val enabled = !model.busy && !loading && !download.waiting
    fun reload() {
        files = null
        loadError = null
        pickerError = null
    }

    // Wait for a pending deletion to finish, including when returning after a configuration change.
    LaunchedEffect(loading, model.busy) {
        if (!loading || model.busy) return@LaunchedEffect
        try {
            files = model.accountRead {
                check(target.accepts(owner) && BackupCapability.LIST in target.capabilities)
                BackupTargets.storage(context, target).listFiles()
                    .sortedWith(compareByDescending<BackupItem> { it.modified }.thenBy { it.name })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = tr(when {
                e is LocalNetworkPermissionRequired -> R.string.local_network_reason
                target.provider.network -> R.string.backup_browser_network_error
                else -> R.string.backup_browser_folder_error
            })
        }
    }

    // Never persist provider IDs or filenames in activity state. An orphaned result cannot start a copy.
    val picker = rememberLauncherForActivityResult(CreateDocument(ARCHIVE_MIME)) { uri ->
        val item = (download.consume() as? BackupRequest.Download)?.forTarget(target.id, target.revision)
        if (uri != null) {
            if (item == null) {
                pickerError = tr(R.string.backup_browser_expired)
            } else if (item.isSafDocument(uri)) {
                pickerError = tr(R.string.backup_browser_same_file)
            } else {
                model.manageBackup(owner, R.string.backup_saved, R.string.backup_browser_copy_error) { app ->
                    app.copyEncryptedFile(target, item, uri)
                }
            }
        }
    }

    val matching = remember(files, query) {
        val term = query.trim()
        if (term.isEmpty()) files.orEmpty() else files.orEmpty().filter { it.name.contains(term, ignoreCase = true) }
    }
    val time = remember(context) { TransferTime(ZoneId.systemDefault(), appLocale(), DateFormat.is24HourFormat(context)) }
    val layout = LocalJournalLayout.current
    Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = JournalLayout.ReadingWidth).fillMaxSize(),
            contentPadding = layout.pagePadding(), verticalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr(R.string.backup_browser_files), Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium)
                    ActionHint(tr(R.string.text_refresh)) {
                        IconButton(onClick = ::reload, enabled = enabled) {
                            Mark(Glyph.Refresh, description = tr(R.string.text_refresh))
                        }
                    }
                }
            }
            loadError?.let { message ->
                item { ErrorPanel(message, tr(R.string.text_try_again), ::reload, enabled) }
            }
            if (loading) item {
                val label = tr(R.string.backup_browser_loading)
                LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = label })
            }
            if (files?.isEmpty() == true) item { Text(tr(R.string.backup_browser_empty)) }
            if (!files.isNullOrEmpty()) {
                item {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(tr(R.string.backup_browser_filter)) },
                        leadingIcon = { Mark(Glyph.Search) },
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                                Mark(Glyph.Close, description = tr(R.string.text_clear_search))
                            }
                        })
                }
                if (matching.isEmpty()) item { Text(tr(R.string.backup_browser_no_match)) }
                items(matching, key = { it.id }) { item ->
                    BackupFileRow(item, time, target.capabilities, enabled, onInspect, onDelete = { removal = item }) {
                        pickerError = null
                        val request = BackupRequest.Download(target.id, target.revision, item)
                        if (!download.launch(request) { picker.launch(item.name) }) {
                            pickerError = tr(R.string.backup_browser_picker_error)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    pickerError?.let { message ->
        AlertDialog(onDismissRequest = { pickerError = null },
            title = { Text(tr(R.string.backup_browser_download)) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { pickerError = null }) { Text(tr(R.string.text_close)) } })
    }

    removal?.let { item ->
        AlertDialog(onDismissRequest = { removal = null },
            title = { Text(tr(R.string.backup_browser_delete_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BackupFileDetails(item, time)
                    Text(tr(R.string.backup_browser_delete_warning, target.name))
                }
            },
            dismissButton = { TextButton(onClick = { removal = null }) { Text(tr(R.string.text_cancel)) } },
            confirmButton = {
                TextButton(enabled = enabled, onClick = {
                    removal = null
                    reload()
                    model.manageBackup(owner, R.string.backup_browser_deleted, R.string.backup_browser_delete_error) { app ->
                        check(BackupCapability.DELETE in target.capabilities && item.canDelete)
                        BackupTargets.storage(app, target).deleteFile(item)
                    }
                }) { Text(tr(R.string.text_delete), color = MaterialTheme.colorScheme.error) }
            })
    }
}

@Composable
private fun BackupFileDetails(item: BackupItem, time: TransferTime) {
    val date = item.modified?.let { time.format(Instant.ofEpochMilli(it).toString()) } ?: tr(R.string.backup_browser_no_date)
    val context = LocalContext.current
    val size = item.size?.let { Formatter.formatShortFileSize(context, it) } ?: tr(R.string.backup_browser_no_size)
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(item.name, style = MaterialTheme.typography.titleSmall)
        Text("$date · $size", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BackupFileRow(
    item: BackupItem, time: TransferTime, capabilities: Set<BackupCapability>, enabled: Boolean,
    onInspect: (BackupItem, Boolean) -> Unit, onDelete: () -> Unit, onDownload: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val readable = BackupCapability.READ in capabilities
    val deletable = BackupCapability.DELETE in capabilities && item.canDelete
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).padding(vertical = JournalLayout.RowGap)) { BackupFileDetails(item, time) }
        if (readable || deletable) Box {
            IconButton(onClick = { expanded = true }, enabled = enabled) {
                Mark(Glyph.More, description = tr(R.string.library_actions_named, item.name))
            }
            DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
                if (readable) {
                    DropdownMenuItem(text = { Text(tr(R.string.backup_browser_verify)) }, onClick = {
                        expanded = false
                        onInspect(item, false)
                    })
                    DropdownMenuItem(text = { Text(tr(R.string.backup_restore)) }, onClick = {
                        expanded = false
                        onInspect(item, true)
                    })
                    DropdownMenuItem(text = { Text(tr(R.string.backup_browser_download)) }, onClick = {
                        expanded = false
                        onDownload()
                    })
                }
                if (deletable) DropdownMenuItem(
                    text = { Text(tr(R.string.text_delete), color = MaterialTheme.colorScheme.error) },
                    onClick = {
                        expanded = false
                        onDelete()
                    })
            }
        }
    }
}

private fun JournalModel.manageBackup(owner: String?, success: Int, failure: Int, action: suspend (Context) -> Unit) {
    diaryFile { app, repo ->
        try {
            repo.accountRead {
                check(owner == (if (repo.server == null) null else repo.owner))
                action(app)
            }
            tr(success)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            tr(failure)
        }
    }
}

/** Stage the original ciphertext before opening the destination. Never decrypt or repackage it. */
private suspend fun Context.copyEncryptedFile(target: BackupTarget, item: BackupItem, uri: Uri) {
    check(BackupCapability.READ in target.capabilities && uri.scheme == "content")
    PlaybackFile(cacheDir).use { staged ->
        val size = BackupTargets.storage(this, target).read(item) { source ->
            staged.path.outputStream().use { source.copyTo(it) }
        }
        check(size > 0 && (item.size == null || item.size == size))
        currentCoroutineContext().ensureActive()
        writeDocument(uri) { sink -> staged.path.inputStream().use { check(it.copyTo(sink) == size) } }
    }
}
