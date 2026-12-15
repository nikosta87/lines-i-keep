@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package app.linesikeep.android

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.time.DayOfWeek
import java.time.format.TextStyle
import org.json.JSONObject

@Composable
internal fun LoginOptions(model: JournalModel, address: String?, allowHttp: Boolean, email: String, password: String, home: HomeWifi?) {
    var config by remember(address, allowHttp, home) { mutableStateOf<JSONObject?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val permitted = address != null && (!ServerAddresses(address, home).needsHttpConsent || allowHttp)
    if (permitted) {
        val url = checkNotNull(address)
        val checkOptions = { model.libraryAction { config = model.serverOptions(url, home) } }
        if (model.failure?.let { it.operation == Operation.Library && it.localAccessBlocked } == true) {
            LocalNetworkPanel(!model.busy, checkOptions)
        } else {
            TextButton(checkOptions, enabled = !model.busy) { Text(tr(R.string.text_check_sign_in_options)) }
            RequestStatus(model)
        }
        config?.let {
            if (it.optBoolean("oidc_enabled")) {
                Text(tr(R.string.sso_browser_session), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton({ context.startActivity(Intent(Intent.ACTION_VIEW, "$url/login".toUri())) }) {
                    Text(tr(R.string.text_sign_in_with_sso_in_your_browser))
                }
            }
            if (!it.optBoolean("disable_signup") && !it.optBoolean("oidc_only")) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(tr(R.string.text_name_for_new_account)) })
                TextButton({ model.register(url, email, name, password, allowHttp, home) }, enabled = !model.busy && name.isNotBlank() && email.isNotBlank() && password.length >= 8) { Text(tr(R.string.text_create_account)) }
            }
        }
    }
}

enum class AccountTab(val label: Int) {
    Profile(R.string.text_profile), Import(R.string.text_import), Export(R.string.text_export)
}

@Composable
fun AccountPage(model: JournalModel, initialTab: AccountTab) {
    var tab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    var name by rememberSaveable { mutableStateOf("") }
    var timezone by remember { mutableStateOf("") }
    var selectedZone by rememberSaveable { mutableStateOf<String?>(null) }
    var week by remember { mutableIntStateOf(0) }
    var clock by remember { mutableStateOf("system") }
    var oidc by remember { mutableStateOf(false) }
    var preferences by remember { mutableStateOf<AccountPreferences?>(null) }
    var profileReady by remember { mutableStateOf(false) }
    var changePassword by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    fun load() = model.libraryAction {
        if (tab == AccountTab.Profile) {
            val user = model.api("/users/me") as JSONObject
            name = user.textOrNull("name").orEmpty()
            oidc = user.optBoolean("is_oidc_user")
            val prefs = model.api("/users/me/settings") as JSONObject
            preferences = AccountPreferences.read(prefs)
            timezone = prefs.optString("time_zone", "UTC"); week = prefs.optInt("start_of_week_day"); clock = prefs.optString("time_format", "system")
            profileReady = true
        }
    }
    LaunchedEffect(tab) {
        message = ""
        changePassword = false
        if (tab == AccountTab.Profile) load()
    }
    Page {
        PrimaryScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 0.dp) {
            AccountTab.entries.forEach { destination ->
                Tab(selected = tab == destination, onClick = { tab = destination },
                    enabled = !model.busy, text = { Text(tr(destination.label)) })
            }
        }
        Spacer(Modifier.height(JournalLayout.RowGap))
        RequestStatus(model)
        if (message.isNotEmpty()) Text(message)
        if (tab == AccountTab.Profile) {
            OutlinedTextField(name, { name = it }, label = { Text(tr(R.string.text_display_name)) }, singleLine = true)
            TimeZoneField(selectedZone ?: timezone, profileReady && !model.busy) {
                selectedZone = it
                message = ""
            }
            Text(tr(R.string.text_start_of_the_week))
            FlowRow {
                DayOfWeek.values().forEach { day ->
                    val index = day.value - 1
                    FilterChip(week == index, { week = index }, {
                        Text(day.getDisplayName(TextStyle.SHORT_STANDALONE, appLocale()))
                    })
                }
            }
            FlowRow { listOf("system" to tr(R.string.text_system_time), "twelve_hour" to tr(R.string.text_12_hour), "twenty_four_hour" to tr(R.string.text_24_hour)).forEach { (value, text) ->
                FilterChip(clock == value, { clock = value }, { Text(text) })
            } }
            Button({ model.libraryAction {
                val changes = JSONObject().put("time_format", clock).put("start_of_week_day", week)
                selectedZone?.takeIf { it != timezone }?.let { changes.put("time_zone", it) }
                model.api("/users/me", "PUT", JSONObject().put("name", name.trim()))
                val updated = model.api("/users/me/settings", "PUT", changes) as JSONObject
                timezone = updated.textOrNull("time_zone") ?: selectedZone ?: timezone
                selectedZone = null
                model.reloadLibrarySnapshot()
                message = tr(R.string.text_profile_saved)
            } }, enabled = profileReady && name.isNotBlank() && !model.busy) { Text(tr(R.string.text_save_profile)) }
            if (profileReady && !oidc) {
                TextButton({ changePassword = !changePassword }, enabled = !model.busy) {
                    Text(tr(if (changePassword) R.string.text_cancel else R.string.text_change_password))
                }
                if (changePassword) {
                    var oldPassword by remember { mutableStateOf("") }
                    var newPassword by remember { mutableStateOf("") }
                    OutlinedTextField(oldPassword, { oldPassword = it }, singleLine = true,
                        label = { Text(tr(R.string.text_current_password)) }, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(newPassword, { newPassword = it }, singleLine = true,
                        label = { Text(tr(R.string.text_new_password)) }, visualTransformation = PasswordVisualTransformation())
                    OutlinedButton({ model.libraryAction {
                        model.api("/users/me", "PUT", JSONObject().put("current_password", oldPassword).put("new_password", newPassword))
                        changePassword = false
                        message = tr(R.string.text_password_changed)
                    } }, enabled = oldPassword.isNotEmpty() && newPassword.length >= 8 && !model.busy) { Text(tr(R.string.text_change_password)) }
                }
            }
            preferences?.let { original ->
                AccountPreferenceEditor(original, model) { edited ->
                    model.libraryAction {
                        val updated = model.api("/users/me/settings", "PUT", edited.changes(original)) as JSONObject
                        preferences = AccountPreferences.read(updated)
                        message = tr(R.string.ins_prefs_saved)
                    }
                }
            }
            TextButton({ remove = true }, enabled = profileReady && !model.busy) { Text(tr(R.string.text_delete_account)) }
        } else {
            key(tab, model.workspaceVersion) { TransferPanel(model, exporting = tab == AccountTab.Export) }
        }
    }
    if (remove) AlertDialog(onDismissRequest = { remove = false; typed = "" }, title = { Text(tr(R.string.text_permanently_delete_account)) },
        text = { Column { Text(tr(R.string.text_all_journal_data_in_this_account_will_be)); OutlinedTextField(typed, { typed = it }); RequestStatus(model) } },
        confirmButton = { TextButton({ model.deleteAccount() }, enabled = typed == "DELETE" && !model.busy) { Text(tr(R.string.text_permanently_delete_account_119)) } },
        dismissButton = { TextButton({ remove = false; typed = "" }) { Text(tr(R.string.text_cancel)) } })
}
