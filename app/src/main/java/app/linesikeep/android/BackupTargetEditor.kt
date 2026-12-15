package app.linesikeep.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun TargetEditor(model: JournalModel, previous: BackupTarget?) {
    var providerId by rememberSaveable { mutableStateOf(previous?.provider?.id) }
    val provider = BackupProviders.all.find { it.id == providerId }
    Page(Modifier.imePadding()) {
        if (provider == null) {
            SettingsGroup(tr(R.string.dest_choose)) {
                for (choice in BackupProviders.all) {
                    SettingsLink(Glyph.Plus, tr(choice.label), tr(choice.hint)) { providerId = choice.id }
                }
            }
        } else TargetForm(model, previous, provider)
    }
}

private enum class TargetConfirmation { Update, Remove }

@Composable
private fun TargetForm(model: JournalModel, previous: BackupTarget?, provider: BackupProvider) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val nextcloud = provider.setup == BackupSetup.Nextcloud
    var name by remember { mutableStateOf(previous?.name.orEmpty()) }
    var folder by remember { mutableStateOf(previous?.folder.orEmpty()) }
    var manualAddress by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<FolderPath?>(null) }
    var server by remember { mutableStateOf(if (nextcloud) folder.substringBefore("/remote.php/") else "") }
    var user by remember { mutableStateOf(previous?.user.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<NextcloudLogin?>(null) }
    var scanned by remember { mutableStateOf<NextcloudLogin?>(null) }
    var confirmation by remember { mutableStateOf<TargetConfirmation?>(null) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableIntStateOf(0) }
    var lan by remember { mutableStateOf(hasLocalNetworkAccess(context)) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { result ->
        if (result != null) {
            folder = result.toString()
            feedback = 0
        }
    }
    val suggestion = if (nextcloud) nextcloudDavUrl(server, user.trim()) else null
    val candidate = folder.trim().ifEmpty { suggestion.orEmpty() }
    val matching = (!nextcloud || nextcloudFolderMatches(server, candidate)) &&
        scanned?.permits(candidate, user.trim()) != false
    val input = TargetInput(provider, name, candidate, user.trim(), password, server, picked)
    val reuse = input.canReuse(previous)
    val valid = !busy && !model.busy && candidate.isNotBlank() && (!provider.isDav ||
        (matching && candidate.startsWith("https://") && user.isNotBlank() && (reuse || password.isNotEmpty())))
    val route = model.overlay as? Overlay.Backups
    fun finish() {
        if (model.overlay == route) model.overlay = route?.parent ?: Overlay.Backups()
    }
    fun submit(save: Boolean) {
        if (!valid) return
        busy = true
        feedback = 0
        scope.launch {
            try {
                withContext(Dispatchers.IO) { BackupTargets.submit(context, previous, input, save) }
                if (save) finish() else feedback = R.string.dest_ok
            } catch (e: CancellationException) { throw e }
            catch (_: ReadOnlyDestination) { feedback = R.string.dest_read_only }
            catch (_: Exception) { feedback = R.string.dest_failed }
            finally { busy = false }
        }
    }
    fun remove(target: BackupTarget) {
        busy = true
        scope.launch {
            try {
                val used = withContext(Dispatchers.IO) {
                    BackupPlan.references(context, target.id).also { inUse ->
                        if (!inUse) BackupTargets.remove(context, target)
                    }
                }
                if (used) feedback = R.string.dest_in_use else finish()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { feedback = R.string.dest_failed }
            finally { busy = false }
        }
    }
    if (busy) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    fun resetLogin() {
        picked = null
        password = ""
        scanned = null
        feedback = 0
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr(provider.label), style = MaterialTheme.typography.titleLarge)
        if (previous != null && BackupCapability.WRITE !in previous.capabilities) Text(tr(R.string.dest_read_only))
        if (previous != null && BackupCapability.LIST in previous.capabilities) {
            OutlinedButton(onClick = { model.backupPage(BackupPage.Files, previous.id) }) {
                Text(tr(R.string.archive_open))
            }
        }
        BackupField(R.string.dest_name, name) { name = it }
        if (provider.setup == BackupSetup.Folder) {
            if (folder.isNotEmpty()) Text(folder.toUri().lastPathSegment.orEmpty())
            OutlinedButton(onClick = {
                try { picker.launch(folder.takeIf(String::isNotBlank)?.toUri()) }
                catch (_: android.content.ActivityNotFoundException) { feedback = R.string.dest_failed }
            }, modifier = Modifier.fillMaxWidth()) {
                Mark(Glyph.Folder, size = 18)
                Spacer(Modifier.width(8.dp))
                Text(tr(R.string.backup_choose_folder))
            }
        } else {
            if (nextcloud) {
                FilledTonalButton(onClick = { scanning = true }) { Text(tr(R.string.nextcloud_scanner_title)) }
                BackupField(R.string.dest_server, server) { server = it; resetLogin() }
            }
            BackupField(R.string.backup_dav_user, user) { user = it; resetLogin() }
            if (!nextcloud) {
                Text(tr(R.string.backup_dav_note))
                BackupField(R.string.backup_dav_url, folder) {
                    folder = it
                    resetLogin()
                }
            }
            if (previous != null) Text(tr(R.string.dest_credential_same), style = MaterialTheme.typography.bodySmall)
            BackupField(R.string.backup_dav_password, password, true) {
                if (scanned != null && it != password) {
                    // A change cannot convert a scanned secret into a reusable credential for another host.
                    password = ""
                    scanned = null
                } else password = it
                feedback = 0
            }
            if (candidate.isNotBlank() && !matching) {
                BackupWarning(if (scanned == null) R.string.dest_origin_mismatch else R.string.dest_qr_mismatch)
            }
            if (!lan) LocalNetworkPanel(!model.busy) { lan = true }
            BackupFolderChooser(input, previous, valid) { path, address ->
                picked = path
                folder = address
                manualAddress = false
                feedback = 0
            }
            if (nextcloud) {
                if (manualAddress || candidate.isNotBlank() && !matching) {
                    Text(tr(R.string.dest_folder_help), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(folder, {
                        picked = null
                        folder = it
                        feedback = 0
                    }, Modifier.fillMaxWidth(), label = { Text(tr(R.string.backup_dav_url)) },
                        placeholder = { if (suggestion != null) Text(suggestion) }, maxLines = 5)
                    if (suggestion != null && suggestion != folder.trim()) {
                        Text(tr(R.string.dest_suggest), style = MaterialTheme.typography.labelLarge)
                        Text(suggestion, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { folder = suggestion; picked = null; feedback = 0 }) {
                            Text(tr(R.string.dest_use))
                        }
                    }
                } else {
                    if (candidate.isNotBlank()) {
                        Text(tr(if (folder.isBlank()) R.string.dest_suggest else R.string.backup_dav_url),
                            style = MaterialTheme.typography.labelLarge)
                        Text(candidate, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { manualAddress = true }) { Text(tr(R.string.dest_edit_url)) }
                }
            }
        }
        Text(tr(if (previous?.owner == null) R.string.dest_storage else R.string.dest_private),
            style = MaterialTheme.typography.bodySmall)
        if (feedback != 0) Text(tr(feedback), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = if (feedback == R.string.dest_ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        if (BackupCapability.CHECK in provider.capabilities) {
            OutlinedButton({ submit(false) }, Modifier.fillMaxWidth(), enabled = valid) { Text(tr(R.string.dest_test)) }
        }
        Button({
            if (previous != null) confirmation = TargetConfirmation.Update else submit(true)
        }, Modifier.fillMaxWidth(), enabled = valid) { Text(tr(R.string.dest_save)) }
        if (previous != null) TextButton({ confirmation = TargetConfirmation.Remove }, enabled = !model.busy) {
            Text(tr(R.string.dest_remove), color = MaterialTheme.colorScheme.error)
        }
    }
    if (scanning) NextcloudScanner({ login ->
        scanning = false
        pending = login
    }, { scanning = false })
    pending?.let { login ->
        TargetPrompt(R.string.dest_confirm_qr,
            tr(R.string.dest_scan_hint) + "\n\n" + login.server + "\n" + login.user + "\n••••••••",
            R.string.text_apply, { pending = null }) {
            server = login.server
            user = login.user
            picked = null
            if (folder.isBlank()) folder = nextcloudDavUrl(server, user).orEmpty()
            scanned = login
            password = login.password
            pending = null
            feedback = 0
        }
    }
    confirmation?.let { action ->
        val deleting = action == TargetConfirmation.Remove
        val title = if (deleting) R.string.dest_remove else R.string.dest_change
        val info = if (deleting) R.string.dest_remove_hint else R.string.dest_change_hint
        val destination = if (deleting) previous?.detail.orEmpty() else candidate
        TargetPrompt(title, tr(info) + "\n\n" + destination, if (deleting) title else R.string.dest_save,
            { confirmation = null }) {
            confirmation = null
            if (deleting) remove(checkNotNull(previous)) else submit(true)
        }
    }
}

@Composable
private fun TargetPrompt(title: Int, info: String, action: Int, cancel: () -> Unit, confirm: () -> Unit) {
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = cancel, title = { Text(tr(title)) },
        text = { Text(info, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(confirm) { Text(tr(action)) } },
        dismissButton = { TextButton(cancel) { Text(tr(R.string.text_cancel)) } },
    )
}
