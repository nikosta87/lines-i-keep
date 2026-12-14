package app.linesikeep.android

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun MonitorWifiRoute(model: JournalModel) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (model.addresses == null || lifecycle != Lifecycle.State.RESUMED ||
        model.busy || model.overlay != null || model.recordingVoice) return
    LaunchedEffect(model.addresses, model.deliveryRefresh) {
        model.wifi.changes().collectLatest {
            delay(300)
            model.checkNetwork()
        }
    }
}

internal class ServerForm(original: ServerAddresses?) {
    var external by mutableStateOf(original?.external.orEmpty())
    var automatic by mutableStateOf(original?.home != null)
    var internal by mutableStateOf(original?.home?.internal.orEmpty())
    var name by mutableStateOf(original?.home?.ssid.orEmpty())
    var confirmed by mutableStateOf(original?.needsHttpConsent == true)

    private fun normalized(raw: String) = normalizedServerAddress(raw)?.takeIf { normalizedServerAddress(it) == it }
    val base get() = normalized(external)
    val local get() = normalized(internal)
    val needsConsent get() = (if (automatic) local else base)?.startsWith("http://") == true
    val addresses: ServerAddresses? get() {
        val url = base ?: return null
        if (!automatic) return ServerAddresses(url)
        val lan = local ?: return null
        if (!url.startsWith("https://") || lan == url || !validSsid(name)) return null
        return ServerAddresses(url, HomeWifi(name, lan))
    }

    fun toggle(enabled: Boolean) {
        if (enabled && base?.startsWith("http://") == true) {
            internal = external
            external = ""
        }
        if (!enabled && external.isBlank()) external = internal
        automatic = enabled
        confirmed = false
    }

    companion object {
        val saver = listSaver<ServerForm, Any>(
            save = { listOf(it.external, it.automatic, it.internal, it.name, it.confirmed) },
            restore = { values ->
                ServerForm(null).apply {
                    external = values[0] as String
                    automatic = values[1] as Boolean
                    internal = values[2] as String
                    name = values[3] as String
                    confirmed = values[4] as Boolean
                }
            },
        )
    }
}

@Composable
internal fun ServerFields(form: ServerForm, model: JournalModel, existing: ServerAddresses? = null) {
    val enabled = !model.busy
    val externalError = when {
        form.external.isNotEmpty() && form.base == null -> R.string.text_enter_a_valid_server_address
        form.automatic && form.base?.startsWith("http://") == true -> R.string.wifi_https
        else -> null
    }
    if (existing == null || form.automatic) {
        OutlinedTextField(
            form.external, { form.external = it; form.confirmed = false; model.clearFailure() },
            Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
            label = { Text(tr(if (form.automatic) R.string.wifi_external else R.string.text_server_address)) },
            placeholder = { Text("https://journal.example.com") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            supportingText = { Text(tr(externalError ?: if (form.automatic) R.string.wifi_elsewhere else R.string.text_https_is_the_default_for_local_wi_fi)) },
            isError = externalError != null,
        )
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = JournalLayout.MinTouch).toggleable(
            form.automatic, enabled, Role.Switch,
        ) {
            form.toggle(it)
            if (!it && existing != null) form.external = existing.external
            model.clearFailure()
        },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(tr(R.string.wifi_automatic), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Switch(form.automatic, onCheckedChange = null, enabled = enabled)
    }
    if (!form.automatic) {
        if (existing != null) Text(tr(R.string.wifi_single, existing.external), style = MaterialTheme.typography.bodyMedium)
        return
    }
    val localError = when {
        form.internal.isNotEmpty() && form.local == null -> R.string.text_enter_a_valid_server_address
        form.local != null && form.base == form.local -> R.string.wifi_same
        else -> null
    }
    OutlinedTextField(
        form.internal, { form.internal = it; form.confirmed = false; model.clearFailure() },
        Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(tr(R.string.wifi_internal)) }, placeholder = { Text("http://192.168.1.20:8000") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        supportingText = { Text(tr(localError ?: R.string.wifi_same_server)) }, isError = localError != null,
    )
    WifiChoice(model.wifi, form.name, enabled) {
        form.name = it
        form.confirmed = false
        model.clearFailure()
    }
}

@Composable
private fun WifiChoice(wifi: WifiRouting, name: String, enabled: Boolean, choose: (String) -> Unit) {
    val activity = checkNotNull(LocalActivity.current)
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var blocked by rememberSaveable { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        blocked = !wifi.permitted() && !activity.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
        revision++
    }
    var current by remember { mutableStateOf<String?>(null) }
    val allowed = remember(state, revision) { wifi.permitted() }
    var location by remember { mutableStateOf(wifi.locationEnabled()) }
    LaunchedEffect(state, allowed) {
        if (state == Lifecycle.State.RESUMED) {
            wifi.changes().collectLatest {
                location = wifi.locationEnabled()
                current = wifi.current()?.ssid
            }
        }
    }
    val invalid = name.isNotEmpty() && !validSsid(name)
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainerHigh, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr(R.string.wifi_network), style = MaterialTheme.typography.titleSmall)
            when {
                !allowed -> {
                    Text(tr(R.string.wifi_permission), style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = enabled, onClick = {
                        if (blocked) activity.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${activity.packageName}".toUri())
                        ) else request.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                    }) { Text(tr(if (blocked) R.string.local_network_settings else R.string.wifi_choose)) }
                }
                !location -> {
                    Text(tr(R.string.wifi_location_required), style = MaterialTheme.typography.bodySmall)
                    TextButton({ activity.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }, enabled = enabled) {
                        Text(tr(R.string.wifi_location_settings))
                    }
                }
                else -> {
                    val connected = current
                    if (connected != null) {
                        FilterChip(
                            selected = connected == name, enabled = enabled,
                            onClick = { if (connected != name) choose(connected) },
                            label = { Text(tr(R.string.wifi_current, connected)) },
                        )
                    }
                    Box {
                        var choices by remember(connected) { mutableStateOf<List<String>?>(null) }
                        TextButton({
                            val others = wifi.availableNames().filterNot { it == connected }
                            if (others.isEmpty()) activity.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                            else choices = others
                        }, enabled = enabled) {
                            Text(tr(R.string.wifi_other))
                        }
                        DropdownMenu(expanded = choices != null, onDismissRequest = { choices = null }) {
                            choices.orEmpty().forEach { network ->
                                DropdownMenuItem(text = { Text(network) }, onClick = {
                                    choose(network)
                                    choices = null
                                })
                            }
                            DropdownMenuItem(text = { Text(tr(R.string.wifi_system)) }, onClick = {
                                choices = null
                                activity.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                            })
                        }
                    }
                }
            }
            OutlinedTextField(name, choose, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
                label = { Text(tr(R.string.wifi_ssid)) }, isError = invalid,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
            Text(tr(when {
                invalid -> R.string.wifi_invalid
                name.isEmpty() -> R.string.wifi_select_hint
                allowed && location && current == name -> R.string.wifi_using_internal
                else -> R.string.wifi_using_external
            }), style = MaterialTheme.typography.bodySmall, color = if (invalid) colors.error else colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun HttpConsent(form: ServerForm, model: JournalModel) {
    if (!form.needsConsent) return
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = JournalLayout.MinTouch).toggleable(form.confirmed, enabled = !model.busy,
                role = Role.Checkbox, onValueChange = { form.confirmed = it; model.clearFailure() }).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(form.confirmed, onCheckedChange = null, enabled = !model.busy)
                Spacer(Modifier.width(12.dp))
                Text(tr(R.string.text_allow_http_on_the_local_network), style = MaterialTheme.typography.titleSmall)
            }
            Text(tr(R.string.text_your_password_and_journal_entries_will_be_sent),
                Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun ServerAddressDialog(model: JournalModel, existing: ServerAddresses, close: () -> Unit) {
    val form = rememberSaveable(saver = ServerForm.saver) { ServerForm(existing) }
    val next = form.addresses
    Dialog(onDismissRequest = { if (!model.busy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().widthIn(max = 600.dp).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr(R.string.wifi_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(close, enabled = !model.busy) { Text(tr(R.string.text_cancel)) }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ServerFields(form, model, existing)
                    if (form.automatic) HttpConsent(form, model)
                    model.failure?.takeIf { it.operation == Operation.Connect }?.let { ErrorPanel(it.message) }
                }
                Button(
                    onClick = { if (next != null) model.saveAddresses(next, form.confirmed, close) },
                    enabled = !model.busy && next != null && next != existing && (!form.needsConsent || form.confirmed),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).heightIn(min = JournalLayout.MinTouch),
                ) { Text(tr(R.string.text_save)) }
            }
        }
    }
}
