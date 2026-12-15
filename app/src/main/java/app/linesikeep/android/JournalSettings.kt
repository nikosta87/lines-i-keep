package app.linesikeep.android

import android.Manifest
import android.app.KeyguardManager
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.appcompat.app.AppCompatDelegate
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.core.content.edit
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.Locale
import java.time.LocalTime

private fun Locale.displayNameInOwnLanguage() = getDisplayName(this).replaceFirstChar { it.titlecase(this) }

private enum class SettingsDialog { Addresses, Type, Theme, Language, SignOut, Security, Notifications }

@Composable
fun SettingsPage(model: JournalModel, insights: () -> Unit, login: () -> Unit) {
    val activity = LocalActivity.current as MainActivity
    val prefs = LocalReadingPrefs.current
    val store = activity.readingStore()
    val server = model.server
    val online = server != null && !model.snapshot.cached && !model.localAccessBlocked
    val syncIssue = model.loadFailure != null || model.failure?.operation == Operation.Load
    val usable = online && !model.busy
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    var profile by remember(server) { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(server, online, model.workspaceVersion) {
        if (online) try { profile = model.api("/users/me") as JSONObject }
        catch (e: CancellationException) { throw e } catch (_: Exception) { profile = null }
    }
    val account = profile?.textOrNull("name") ?: profile?.textOrNull("email") ?: tr(if (server == null) R.string.device_diary_title else R.string.text_journiv_server)
    var dialog by rememberSaveable { mutableStateOf<SettingsDialog?>(null) }
    val inputLocale = AppCompatDelegate.getApplicationLocales()[0]
    val languageSummary = inputLocale?.displayNameInOwnLanguage() ?: tr(R.string.system_language)
    val supported = remember { BuildConfig.SUPPORTED_LANGUAGE_TAGS.split(',') }
    val selectedLanguage = selectedLanguageTag(inputLocale, supported)
    val languages = listOf("" to tr(R.string.system_language)) + supported.map { tag ->
        tag to Locale.forLanguageTag(tag).displayNameInOwnLanguage()
    }
    val modes = listOf("system" to tr(R.string.theme_system), "light" to tr(R.string.theme_light), "dark" to tr(R.string.theme_dark))
    val sizes = listOf(16 to tr(R.string.type_compact), 19 to tr(R.string.type_standard), 24 to tr(R.string.type_large))
    val setLock = LocalSetJournalLock.current
    fun reminder(on: Boolean) {
        store.edit { putBoolean("reminder", on) }
        JournalReminder.schedule(activity)
    }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && JournalReminder.notificationsEnabled(activity)) reminder(true)
        else dialog = SettingsDialog.Notifications
    }
    fun enableReminder() {
        JournalReminder.ensureChannel(activity)
        if (JournalReminder.notificationsEnabled(activity)) reminder(true)
        else if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        else dialog = SettingsDialog.Notifications
    }
    val lifecycleState = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState().value
    val canNotify = remember(lifecycleState, prefs.reminder) { JournalReminder.notificationsEnabled(activity) }
    val time = LocalTime.of(prefs.reminderMinute / 60, prefs.reminderMinute % 60)
    fun timePicker() {
        TimePickerDialog(activity, { _, h, m ->
            store.edit { putInt("minute", h * 60 + m) }
            JournalReminder.schedule(activity)
        }, time.hour, time.minute, android.text.format.DateFormat.is24HourFormat(activity)).show()
    }
    fun openLibrary(section: LibrarySection? = null, accountTab: AccountTab = AccountTab.Profile) {
        model.clearFailure()
        model.overlay = Overlay.Library(section, accountTab = accountTab)
    }
    val pageScroll = rememberScrollState()
    OnTabReselected { pageScroll.animateScrollTo(0) }
    Page(scrollState = pageScroll) {
        Text(tr(R.string.text_settings), Modifier.padding(vertical = JournalLayout.RowGap).semantics { heading() },
            style = type.titleLarge)
        Surface(color = colors.primaryContainer, contentColor = colors.onPrimaryContainer, shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = CircleShape, color = colors.primary, contentColor = colors.onPrimary) {
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            when {
                                server == null -> Icon(painterResource(R.drawable.ic_lines), contentDescription = null, modifier = Modifier.size(28.dp))
                                profile != null -> Text(account.take(1).uppercase(appLocale()), style = type.titleLarge)
                                else -> Mark(Glyph.Book)
                            }
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(account, style = type.headlineSmall)
                        profile?.textOrNull("email")?.takeIf { it != account }?.let { Text(it, style = type.bodySmall) }
                        if (server != null) Text(model.activeServer ?: server, style = type.bodySmall)
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (server == null) {
                    Text(tr(R.string.device_diary_status), style = type.bodyMedium)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(when {
                            model.operation == Operation.Load -> R.string.settings_syncing
                            !online || syncIssue -> R.string.settings_sync_problem
                            else -> R.string.settings_synced
                        }), Modifier.weight(1f), style = type.labelLarge)
                        IconButton(model::refresh, enabled = !model.busy) { Mark(Glyph.Refresh, description = tr(R.string.text_refresh)) }
                    }
                    if (model.localAccessBlocked) LocalNetworkPanel(!model.busy, model::refresh)
                    if (model.addresses?.home != null) {
                        Text(tr(if (model.activeServer == server) R.string.wifi_using_external else R.string.wifi_using_internal),
                            style = type.labelLarge)
                    }
                    FlowRow {
                        TextButton({ model.clearFailure(); dialog = SettingsDialog.Addresses }, enabled = !model.busy) {
                            Text(tr(R.string.wifi_title))
                        }
                        TextButton({ openLibrary(LibrarySection.Account) }, enabled = usable) { Text(tr(R.string.text_profile)) }
                    }
                }
            }
        }
        SettingsGroup(tr(R.string.settings_writing)) {
            SettingsLink(Glyph.Edit, tr(R.string.settings_font),
                (if (prefs.serif) "Newsreader" else "Inter") + " · " + sizes.first { it.first == prefs.size }.second) { dialog = SettingsDialog.Type }
            SettingsLink(Glyph.Today, tr(R.string.text_appearance),
                listOfNotNull(modes.firstOrNull { it.first == prefs.appearance }?.second, tr(model.palette.label)).joinToString(" · ")) { dialog = SettingsDialog.Theme }
            SettingsLink(Glyph.Book, tr(R.string.language), languageSummary) {
                if (!activity.openSystemLanguageSettings()) dialog = SettingsDialog.Language
            }
            SettingsSwitch(Glyph.Spark, tr(R.string.settings_daily_prompt), prefs.showPrompt) { store.edit { putBoolean("prompt", it) } }
            SettingsSwitch(Glyph.Calendar, tr(R.string.reminder_title), prefs.reminder) { if (it) enableReminder() else reminder(false) }
            if (prefs.reminder) {
                SettingsLink(Glyph.Calendar, tr(R.string.reminder_time),
                    clockLabel(time, android.text.format.DateFormat.is24HourFormat(activity), appLocale())) { timePicker() }
                if (!canNotify) SettingsLink(Glyph.Settings, tr(R.string.reminder_blocked)) { dialog = SettingsDialog.Notifications }
            }
        }
        SettingsGroup(tr(R.string.settings_privacy)) {
            SettingsSwitch(Glyph.Lock, tr(R.string.lock_title), prefs.lock, tr(R.string.lock_summary)) {
                if (activity.getSystemService(KeyguardManager::class.java).isDeviceSecure) setLock(it)
                else dialog = SettingsDialog.Security
            }
        }
        SettingsGroup(tr(if (server == null) R.string.text_journal else R.string.settings_journal)) {
            SettingsLink(Glyph.Chart, tr(R.string.text_insights), enabled = !model.busy) { insights() }
            if (server == null) SettingsLink(Glyph.Delete, tr(R.string.trash_title), tr(R.string.trash_hint), !model.busy) {
                model.clearFailure()
                model.overlay = Overlay.Trash
            }
            if (server != null) {
                SettingsLink(Glyph.Journal, tr(R.string.text_library), enabled = usable) { openLibrary() }
                SettingsLink(Glyph.Photo, "Immich", tr(R.string.text_manage_connection_and_photo_imports), usable, model::openImmich)
                SettingsLink(Glyph.Lock, tr(R.string.text_sign_out), enabled = !model.busy) { dialog = SettingsDialog.SignOut }
            }
        }
        SettingsGroup(tr(R.string.backup_settings_group)) {
            SettingsLink(Glyph.Lock, tr(R.string.backup_title), tr(R.string.backup_settings_hint), !model.busy) {
                model.overlay = Overlay.Backups()
            }
        }
        if (server == null) SettingsGroup(tr(R.string.optional_sync)) {
            SettingsLink(Glyph.Refresh, tr(R.string.connect_to_journiv), tr(R.string.optional_sync_detail),
                enabled = !model.busy, click = login)
        } else SettingsGroup(tr(R.string.settings_data_transfer)) {
            SettingsLink(Glyph.Up, tr(R.string.local_copy_title), enabled = usable) { model.showDiaryTransfer() }
            SettingsLink(Glyph.Down, tr(R.string.text_import), enabled = usable) { openLibrary(LibrarySection.Account, AccountTab.Import) }
            SettingsLink(Glyph.Up, tr(R.string.text_export), enabled = usable) { openLibrary(LibrarySection.Account, AccountTab.Export) }
        }
        Spacer(Modifier.height(16.dp))
        AboutJournal()
    }
    if (server != null) model.diaryOffer?.let { offer ->
        val problem = model.failure?.takeIf { it.operation == Operation.Library }
        AlertDialog(
            onDismissRequest = model::deferDiaryTransfer,
            title = { Text(tr(R.string.local_copy_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tr(R.string.local_destination, offer.email, model.activeServer ?: server), style = type.titleSmall)
                    Text(tr(R.string.local_copy_summary, offer.entries, offer.files))
                    Text(tr(R.string.local_copy_detail), style = type.bodyMedium)
                    if (model.busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(tr(R.string.local_progress, offer.completed, offer.entries))
                    } else if (problem != null) {
                        Text(tr(R.string.local_progress, offer.completed, offer.entries))
                        Text(problem.message, color = colors.error)
                    } else if (offer.review != null) {
                        Text(tr(R.string.local_review, offer.reviewLabel), color = colors.error)
                    }
                }
            },
            confirmButton = {
                Button(onClick = model::confirmDiaryTransfer, enabled = usable) {
                    Text(tr(when {
                        offer.review != null -> R.string.local_retry
                        problem != null -> R.string.text_try_again
                        else -> R.string.local_copy
                    }))
                }
            },
            dismissButton = {
                TextButton(onClick = model::deferDiaryTransfer, enabled = !model.busy) { Text(tr(R.string.local_later)) }
            },
        )
    }
    if (dialog != null) {
        val close = { dialog = null }
        when (dialog) {
            SettingsDialog.Addresses -> model.addresses?.let { saved ->
                ServerAddressDialog(model, saved) { model.clearFailure(); close() }
            }
            SettingsDialog.Type, SettingsDialog.Theme, SettingsDialog.Language -> {
                val title = when (dialog) {
                    SettingsDialog.Type -> R.string.settings_font
                    SettingsDialog.Theme -> R.string.text_appearance
                    else -> R.string.language
                }
                AlertDialog(onDismissRequest = close, title = { Text(tr(title)) }, text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        when (dialog) {
                            SettingsDialog.Type -> {
                                listOf(true to "Newsreader", false to "Inter").forEach { (serif, name) ->
                                    SettingsOption(name, serif == prefs.serif) { store.edit { putBoolean("serif", serif) } }
                                }
                                HorizontalDivider()
                                sizes.forEach { (size, label) -> SettingsOption(label, size == prefs.size) { store.edit { putInt("size", size) } } }
                                Text(tr(R.string.type_sample), Modifier.padding(10.dp), style = type.journalProse)
                            }
                            SettingsDialog.Theme -> {
                                modes.forEach { (key, name) -> SettingsOption(name, key == prefs.appearance) { store.edit { putString("mode", key) } } }
                                HorizontalDivider()
                                Text(tr(R.string.palette_heading), Modifier.padding(top = 12.dp, bottom = 4.dp),
                                    style = MaterialTheme.typography.titleSmall)
                                JournalPalette.entries.filter { it != JournalPalette.Wallpaper || Build.VERSION.SDK_INT >= 31 }.forEach { palette ->
                                    SettingsOption(tr(palette.label), palette == model.palette) { model.selectPalette(palette) }
                                }
                            }
                            else -> languages.forEach { (tag, label) -> SettingsOption(label, selectedLanguage == tag) { close(); selectLanguage(tag) } }
                        }
                    }
                }, confirmButton = { TextButton(close) { Text(tr(R.string.settings_done)) } })
            }
            SettingsDialog.SignOut -> AlertDialog(onDismissRequest = close, title = { Text(tr(R.string.text_sign_out_of_the_server)) },
                text = { Text(tr(R.string.text_you_can_reconnect_to_your_journiv_instance_at)) },
                confirmButton = { Button({ model.disconnect { dialog = null } }, enabled = !model.busy) { Text(tr(R.string.text_sign_out)) } },
                dismissButton = { TextButton(close) { Text(tr(R.string.text_cancel)) } })
            SettingsDialog.Security, SettingsDialog.Notifications -> {
                val security = dialog == SettingsDialog.Security
                AlertDialog(onDismissRequest = close, title = { Text(tr(if (security) R.string.lock_setup else R.string.reminder_blocked)) },
                    text = { Text(tr(if (security) R.string.lock_setup_detail else R.string.reminder_permission)) }, confirmButton = {
                        TextButton({
                            close()
                            if (security) activity.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                            else activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
                        }) { Text(tr(R.string.settings_android)) }
                    }, dismissButton = { TextButton(close) { Text(tr(R.string.text_cancel)) } })
            }
            null -> Unit
        }
    }
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Spacer(Modifier.height(JournalLayout.SectionGap))
    Text(title, Modifier.padding(start = 4.dp, bottom = JournalLayout.RowGap).semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun SettingsLink(icon: Glyph, title: String, value: String? = null, enabled: Boolean = true, click: () -> Unit) {
    Surface(onClick = click, enabled = enabled, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Mark(icon, size = 20)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                value?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Mark(Glyph.Forward, size = 16)
        }
    }
}

@Composable
private fun SettingsOption(name: String, selected: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = click).heightIn(min = JournalLayout.MinTouch).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null); Text(name)
    }
}

@Composable
internal fun SettingsSwitch(
    icon: Glyph, title: String, checked: Boolean, hint: String? = null,
    enabled: Boolean = true, change: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change)
        .padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Mark(icon, size = 20)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked, null, enabled = enabled)
    }
}
