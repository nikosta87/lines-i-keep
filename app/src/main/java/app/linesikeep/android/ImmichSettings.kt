@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun ImmichSettings(model: JournalModel) {
    val status = model.immichStatus
    val busy = model.busy
    var url by rememberSaveable { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf("link_only") }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val error = model.failure?.takeIf { it.operation == Operation.Immich }
    Page(Modifier.imePadding()) {
        PageIntroduction(tr(R.string.text_choose_photos_from_your_immich_library_through_journiv))
        error?.let { ErrorPanel(it.message, tr(R.string.text_load_status), model::loadImmich, enabled = !busy) }
        when {
            status == null && error == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            status?.connected == true && !editing -> {
                Text(tr(R.string.text_connected), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                status.error?.let { message ->
                    ErrorPanel(immichDiagnostic(message)?.message() ?: tr(R.string.diagnostic_immich_status))
                }
                status.synced?.substringBefore('T')?.let { date ->
                    val label = runCatching { formatDate(java.time.LocalDate.parse(date), tr(R.string.text_mmmm_d_yyyy)) }.getOrDefault(date)
                    Text(tr(R.string.text_last_synced_on, label))
                }
                Spacer(Modifier.height(14.dp))
                Text(tr(R.string.text_import_mode), style = MaterialTheme.typography.titleMedium)
                ImportModes(status.mode, !busy, model::changeImmichMode)
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
                    Button(model::syncImmich, enabled = !busy) { Text(tr(R.string.text_sync)) }
                    OutlinedButton({
                        mode = status.mode
                        editing = true
                    }, enabled = !busy) { Text(tr(R.string.immich_edit_connection)) }
                    OutlinedButton({ confirm = true }, enabled = !busy) { Text(tr(R.string.text_disconnect)) }
                }
            }
            status != null -> {
                OutlinedTextField(url, { url = it; model.clearFailure() }, label = { Text(tr(R.string.text_immich_url_optional)) },
                    supportingText = { Text(tr(R.string.text_leave_blank_to_use_the_server_s_immich)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !busy)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(apiKey, { apiKey = it; model.clearFailure() }, label = { Text(tr(R.string.text_immich_api_key)) },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    modifier = Modifier.fillMaxWidth(), enabled = !busy)
                Spacer(Modifier.height(12.dp))
                Text(tr(R.string.text_import_mode), style = MaterialTheme.typography.titleMedium)
                ImportModes(mode, !busy) { mode = it }
                Spacer(Modifier.height(12.dp))
                Button({ model.connectImmich(url, apiKey, mode) {
                    apiKey = ""
                    editing = false
                } }, enabled = !busy && apiKey.isNotBlank()) {
                    Text(if (busy) tr(R.string.text_connecting) else tr(R.string.text_connect_immich))
                }
                if (editing) TextButton({
                    apiKey = ""
                    editing = false
                    model.clearFailure()
                }, enabled = !busy) { Text(tr(R.string.text_cancel)) }
            }
        }
    }
    LaunchedEffect(status?.connected) { if (status?.connected == true) apiKey = "" }
    if (confirm) AlertDialog(
        onDismissRequest = { if (!busy) confirm = false },
        title = { Text(tr(R.string.text_disconnect_immich)) },
        text = { Text(tr(R.string.text_linked_photos_require_an_active_immich_connection)) },
        confirmButton = { Button({ confirm = false; model.disconnectImmich() }, enabled = !busy) { Text(tr(R.string.text_disconnect)) } },
        dismissButton = { TextButton({ confirm = false }, enabled = !busy) { Text(tr(R.string.text_cancel)) } },
    )
}

@Composable
private fun ImportModes(mode: String, enabled: Boolean, choose: (String) -> Unit) {
    ChoicePair(tr(R.string.text_link_photos), tr(R.string.text_copy), mode == "copy",
        Modifier.fillMaxWidth(), enabled) { copy -> choose(if (copy) "copy" else "link_only") }
    Text(if (mode == "copy") tr(R.string.text_journiv_saves_a_copy_of_the_selected_photos)
        else tr(R.string.text_journiv_loads_linked_photos_from_immich_when_needed),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
