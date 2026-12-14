package app.linesikeep.android

import android.icu.text.TimeZoneNames
import android.icu.util.TimeZone
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

internal fun String.zoneSearchKey(): String =
    Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .filterNot { it.category == CharCategory.NON_SPACING_MARK }
        .replace('_', ' ').replace('/', ' ').replace('−', '-').trim()

private data class ZoneOption(val id: String, val location: String, val offset: String) {
    val searchKey = "$location $id $offset".zoneSearchKey()
}

private fun zoneOptions(locale: Locale, current: String, device: String): List<ZoneOption> {
    val names = TimeZoneNames.getInstance(locale)
    val instant = Instant.now()
    val collator = Collator.getInstance(locale)
    return ZoneId.getAvailableZoneIds().map { id ->
        val region = runCatching { TimeZone.getRegion(id) }.getOrNull()
        val country = region?.takeIf { it.length == 2 }?.let { Locale.Builder().setRegion(it).build().getDisplayCountry(locale) }
        val city = names.getExemplarLocationName(id) ?: id.substringAfterLast('/').replace('_', ' ')
        val offset = ZoneId.of(id).rules.getOffset(instant).id
        ZoneOption(id, listOfNotNull(city, country).joinToString(", "), if (offset == "Z") "UTC" else "UTC$offset")
    }.sortedWith(compareByDescending<ZoneOption> { it.id == current }
        .thenByDescending { it.id == device }
        .thenBy(collator) { it.location })
}

@Composable
internal fun TimeZoneField(current: String, enabled: Boolean, select: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    SettingsLink(Glyph.Search, tr(R.string.text_time_zone), current.replace('_', ' '), enabled) { open = true }
    if (open && enabled) TimeZonePicker(current, close = { open = false }) {
        select(it)
        open = false
    }
}

@Composable
private fun TimeZonePicker(current: String, close: () -> Unit, select: (String) -> Unit) {
    val locale = appLocale()
    val device = ZoneId.systemDefault().id
    val options by produceState<List<ZoneOption>?>(null, locale, current, device) {
        value = withContext(Dispatchers.Default) { zoneOptions(locale, current, device) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val results = remember(options, query) {
        val term = query.zoneSearchKey()
        options?.filter { term in it.searchKey }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().imePadding().navigationBarsPadding().displayCutoutPadding(),
                horizontalAlignment = Alignment.CenterHorizontally) {
                UtilityBar(tr(R.string.text_time_zone), close)
                val focus = LocalFocusManager.current
                OutlinedTextField(query, { query = it }, Modifier.widthIn(max = JournalLayout.ReadingWidth).fillMaxWidth().padding(horizontal = 16.dp),
                    singleLine = true, label = { Text(tr(R.string.zone_search)) }, leadingIcon = { Mark(Glyph.Search) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton({ query = "" }) {
                            Mark(Glyph.Close, description = tr(R.string.text_clear_search))
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
                when {
                    results == null -> LinearProgressIndicator(Modifier.padding(16.dp))
                    results.isEmpty() -> Text(tr(R.string.text_no_results), Modifier.padding(24.dp))
                    else -> key(query) {
                        LazyColumn(Modifier.widthIn(max = JournalLayout.ReadingWidth).fillMaxWidth().weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                            items(results, key = { it.id }) { zone ->
                                val selected = zone.id == current
                                Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { select(zone.id) }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    RadioButton(selected, onClick = null)
                                    Column(Modifier.weight(1f)) {
                                        Text(zone.location, style = MaterialTheme.typography.titleMedium)
                                        val summary = listOfNotNull(zone.offset, zone.id,
                                            tr(R.string.zone_device).takeIf { zone.id == device })
                                        Text(summary.joinToString(" · "), style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
