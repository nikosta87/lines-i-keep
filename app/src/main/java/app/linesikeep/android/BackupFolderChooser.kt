package app.linesikeep.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Browsing never changes the editable target. Only an explicit selection updates the form. */
@Composable
internal fun BackupFolderChooser(
    input: TargetInput, previous: BackupTarget?, enabled: Boolean, choose: (FolderPath, String) -> Unit,
) {
    val provider = input.provider.directories ?: return
    val focus = LocalFocusManager.current
    var initial by remember { mutableStateOf<FolderPath?>(null) }
    var invalid by remember(input.folder) { mutableStateOf(false) }
    OutlinedButton(onClick = {
        focus.clearFocus()
        initial = runCatching { input.location(previous) }.getOrNull()
        invalid = initial == null
    }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Mark(Glyph.Folder, size = 18)
        Spacer(Modifier.width(8.dp))
        Text(tr(R.string.backup_choose_folder))
    }
    if (invalid) BackupWarning(R.string.dest_failed)
    val start = initial ?: return
    val context = LocalContext.current
    var path by remember { mutableStateOf(start) }
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember(path, attempt) { mutableStateOf<Result<List<String>>?>(null) }
    LaunchedEffect(path, attempt) {
        val requested = path
        result = try {
            Result.success(withContext(Dispatchers.IO) {
                BackupTargets.folders(context, previous, input, requested)
            })
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { Result.failure(e) }
    }
    val parent = path.parent()
    val names = result?.getOrNull()
    val failure = result?.exceptionOrNull()
    val label = path.segments.lastOrNull() ?: tr(if (input.provider.setup == BackupSetup.Nextcloud)
        R.string.folder_my_files else R.string.folder_start)
    Dialog(onDismissRequest = { initial = null }, properties = DialogProperties(
        usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn,
    )) {
        BackHandler(enabled = parent != null) { if (parent != null) path = parent }
        Surface(modifier = Modifier.padding(16.dp).widthIn(max = 540.dp).fillMaxWidth()
            .heightIn(max = 600.dp).fillMaxHeight(), shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (parent != null) IconButton(onClick = { path = parent }) {
                        Mark(Glyph.Back, description = tr(R.string.folder_up))
                    } else Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        Mark(Glyph.Folder, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(label, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { attempt++ }, enabled = result != null) {
                        Mark(Glyph.Refresh, description = tr(R.string.text_refresh))
                    }
                }
                key(path) {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        item {
                            val location = path.base.trimEnd('/') + "/" + path.segments.joinToString("/")
                            Text(location, Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            HorizontalDivider()
                        }
                        when {
                            failure != null -> item {
                                ErrorPanel(tr(if (failure is LocalNetworkPermissionRequired) R.string.local_network_reason
                                    else R.string.folder_load_error), tr(R.string.text_try_again), { attempt++ })
                            }
                            names == null -> item {
                                LinearProgressIndicator(Modifier.fillMaxWidth().semantics {
                                    contentDescription = tr(R.string.folder_loading)
                                })
                            }
                            names.isEmpty() -> item {
                                Text(tr(R.string.folder_empty), Modifier.padding(20.dp))
                            }
                            else -> items(names, key = { it }) { name ->
                                SettingsLink(Glyph.Folder, name) { path = path.child(name) }
                            }
                        }
                    }
                }
                HorizontalDivider()
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    TextButton(onClick = { initial = null }) { Text(tr(R.string.text_cancel)) }
                    Button(onClick = {
                        choose(path, provider.address(path))
                        initial = null
                    }, enabled = names != null) { Text(tr(R.string.folder_use)) }
                }
            }
        }
    }
}
