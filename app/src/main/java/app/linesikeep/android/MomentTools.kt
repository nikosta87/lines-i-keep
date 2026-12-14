@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package app.linesikeep.android

import android.Manifest
import android.annotation.SuppressLint
import android.app.TimePickerDialog
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resume

private fun WritingSession.editorTimestamp(prefs: Snapshot): ZonedDateTime {
    val zone = momentZone(committed?.zone, original.loggedZone ?: prefs.zoneId)
    val existing = runCatching { Instant.parse(loggedAt ?: committed?.time) }.getOrNull()
    return existing?.atZone(zone) ?: Instant.parse(postTime(date, null, zone.id)).atZone(zone)
}

internal fun WritingSession.moveToDay(day: LocalDate, prefs: Snapshot) {
    if (day == date) return
    val moved = momentOnDay(day, editorTimestamp(prefs))
    date = moved.toLocalDate()
    loggedAt = moved.toInstant().toString()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntryBar(
    date: LocalDate, back: () -> Unit, dateEnabled: Boolean, changeDate: () -> Unit,
    status: String? = null, showWeekday: Boolean = false, success: Boolean = false, alert: Boolean = false,
    actions: @Composable RowScope.() -> Unit,
) {
    val fullDate = formatDate(date, tr(R.string.text_eeee_mmmm_d_yyyy))
    val layout = entryBarLayout()
    val largeText = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.4f
    var quiet by remember(status, success) { mutableStateOf(false) }
    LaunchedEffect(status, success) {
        if (success) {
            kotlinx.coroutines.delay(3500)
            quiet = true
        }
    }
    val label = if (showWeekday && layout == EntryBarLayout.Full) fullDate else date.format(DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
        .withLocale(appLocale()))
    TopAppBar(
        navigationIcon = { IconButton(back) { Mark(Glyph.Back, description = tr(R.string.text_back)) } },
        title = {
            Column(Modifier.heightIn(min = JournalLayout.MinTouch)
                .clickable(enabled = dateEnabled, role = Role.Button, onClick = changeDate)
                .semantics {
                    heading()
                    contentDescription = if (dateEnabled) tr(R.string.editor_change_date, fullDate) else fullDate
                    if (status != null) stateDescription = status
                }, verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (layout != EntryBarLayout.Icons) Mark(Glyph.Calendar, size = 18, color = MaterialTheme.colorScheme.primary)
                    Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
                androidx.compose.animation.AnimatedVisibility(status != null && !quiet) {
                    Text(status.orEmpty(), style = MaterialTheme.typography.labelSmall,
                        color = if (alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        actions = actions,
        expandedHeight = if (largeText && !showWeekday) 94.dp else JournalLayout.BarHeight,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntryDatePicker(input: WritingSession, prefs: Snapshot, onDismiss: () -> Unit) {
    val date = input.date
    val zone = momentZone(input.committed?.zone, input.original.loggedZone ?: prefs.zoneId)
    val today = LocalDate.now(zone)
    val state = rememberDatePickerState(
        initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = minOf(DatePickerDefaults.YearRange.first, date.year)..maxOf(DatePickerDefaults.YearRange.last, date.year),
    )
    fun choose(day: LocalDate) {
        input.moveToDay(day, prefs)
        onDismiss()
    }
    DatePickerDialog(onDismissRequest = onDismiss, confirmButton = {
        TextButton({
            state.selectedDateMillis?.let { choose(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
        }, enabled = state.selectedDateMillis != null) { Text(tr(R.string.text_apply)) }
    }, dismissButton = { TextButton(onDismiss) { Text(tr(R.string.text_cancel)) } }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            DatePicker(state, title = {
                FlowRow(Modifier.padding(start = 16.dp, top = 4.dp)) {
                    TextButton({ choose(today) }) { Text(tr(R.string.text_today)) }
                    TextButton({ choose(today.minusDays(1)) }) { Text(tr(R.string.editor_yesterday)) }
                }
            })
        }
    }
}

@Composable
internal fun EntryTimeButton(input: WritingSession, enabled: Boolean, prefs: Snapshot) {
    val context = LocalContext.current
    val time = input.editorTimestamp(prefs)
    val use24 = prefs.clock == "twenty_four_hour" || (prefs.clock == "system" && android.text.format.DateFormat.is24HourFormat(context))
    val label = time.format(DateTimeFormatter.ofPattern(if (use24) "HH:mm" else "h:mm a", appLocale()))
    TextButton({ TimePickerDialog(context, { _, h, m ->
        if (time.hour != h || time.minute != m) {
            val changed = ZonedDateTime.ofLocal(input.date.atTime(h, m), time.zone, time.offset)
            input.date = changed.toLocalDate()
            input.loggedAt = changed.toInstant().toString()
        }
    }, time.hour, time.minute, use24).show() }, enabled = enabled, modifier = Modifier.semantics {
        contentDescription = tr(R.string.editor_change_time, label)
    }) { Text(label) }
}

@SuppressLint("MissingPermission")
private suspend fun devicePlace(context: Context, preferGps: Boolean = false): JSONObject {
    require(context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) { tr(R.string.text_location_permission_required) }
    val manager = context.getSystemService(LocationManager::class.java)
    val providers = if (preferGps) listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        else listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
    val provider = providers.firstOrNull {
        manager.isProviderEnabled(it) && (it != LocationManager.GPS_PROVIDER ||
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
    } ?: throw IllegalArgumentException(tr(R.string.text_no_location_provider_is_active_search_for_a))
    val location = withTimeoutOrNull(18000) {
        suspendCancellableCoroutine<Location> { continuation ->
            val listener = object : LocationListener {
                override fun onLocationChanged(fix: Location) { if (continuation.isActive) continuation.resume(fix) }
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = Unit
                @Deprecated("Legacy location callback")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            }
            manager.requestSingleUpdate(provider, listener, android.os.Looper.getMainLooper())
            continuation.invokeOnCancellation { manager.removeUpdates(listener) }
        }
    } ?: throw IllegalArgumentException(tr(R.string.text_no_location_received_search_for_a_place_or))
    return JSONObject().put("latitude", location.latitude).put("longitude", location.longitude).put("name", tr(R.string.text_device_location))
}

@Composable
fun MomentContextPage(model: JournalModel, moment: Moment) {
    val base = "/moments/${moment.id}"
    var current by remember { mutableStateOf<JSONObject?>(null) }
    var storedKind by rememberSaveable { mutableStateOf(ContextKind.TAGS) }
    val kind = ContextKind.fromStored(storedKind)
    var query by rememberSaveable { mutableStateOf("") }
    var choices by remember { mutableStateOf(emptyList<JSONObject>()) }
    var searched by remember { mutableStateOf(false) }
    var latitude by rememberSaveable { mutableStateOf("") }
    var longitude by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    suspend fun refresh(contextChanged: Boolean = true) {
        val updated = model.api(base) as JSONObject
        current = updated
        model.updateContext(updated.toMoment(), contextChanged)
    }
    suspend fun savePlace(place: JSONObject) {
        model.api(base, "PUT", JSONObject().put("latitude", place.getDouble("latitude")).put("longitude", place.getDouble("longitude"))
            .put("location_json", place).put("weather_summary", JSONObject.NULL).put("weather_json", JSONObject.NULL))
        refresh()
    }
    fun gps() = model.libraryAction { savePlace(devicePlace(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it[Manifest.permission.ACCESS_COARSE_LOCATION] == true) gps()
    }
    fun search() = model.libraryAction {
        val q = Uri.encode(query.trim())
        choices = when (kind) {
            ContextKind.TAGS -> model.api("/tags/?limit=100&search=$q").rows()
            ContextKind.PEOPLE -> model.api("/people/?limit=100&q=$q").rows()
            ContextKind.ACTIVITIES -> model.activityMatches(query, model.api("/activities?limit=100&search=$q").rows())
            else -> model.api("/location/search", "POST", JSONObject().put("query", query.trim())).rows("results")
        }
        searched = true
    }
    fun assign(item: JSONObject, remove: Boolean) = model.libraryAction {
        val latest = model.api(base) as JSONObject
        val id = item.recordId
        when (kind) {
            ContextKind.TAGS -> if (remove) model.api("$base/tags/$id", "DELETE") else model.api("$base/tags", "POST", JSONArray().put(item.getString("name")))
            ContextKind.PEOPLE -> if (remove) model.api("$base/people/$id", "DELETE") else {
                val ids = latest.getJSONArray("people").objects().map { it.recordId }
                model.api("$base/people", "PUT", JSONObject().put("person_ids", JSONArray((ids + id).distinct())))
            }
            ContextKind.ACTIVITIES -> {
                val pairs = latest.getJSONArray("mood_activity").objects().mapNotNull { pair ->
                    val mood = pair.optJSONObject("mood")?.recordId
                    val activity = pair.optJSONObject("activity")?.recordId?.takeUnless { remove && it == id }
                    JSONObject().put("mood_id", mood).put("activity_id", activity).takeIf { it.length() > 0 }
                }.toMutableList()
                if (!remove && pairs.none { it.optString("activity_id") == id }) pairs += JSONObject().put("activity_id", id)
                model.api(base, "PUT", JSONObject().put("mood_activity", JSONArray(pairs)))
            }
        }
        refresh()
    }
    LaunchedEffect(moment.id) { model.libraryAction { refresh(contextChanged = false) } }
    Page {
        RequestStatus(model)
        FlowRow { listOf(ContextKind.TAGS, ContextKind.PEOPLE, ContextKind.ACTIVITIES, ContextKind.PLACE).forEach {
            FilterChip(kind == it, { storedKind = it; query = ""; choices = emptyList(); searched = false }, { Text(contextKindLabel(it)) }, enabled = !model.busy)
        } }
        val selected = when (kind) {
            ContextKind.TAGS -> current?.optJSONArray("tags")?.objects().orEmpty()
            ContextKind.PEOPLE -> current?.optJSONArray("people")?.objects().orEmpty()
            ContextKind.ACTIVITIES -> current?.optJSONArray("mood_activity")?.objects().orEmpty().mapNotNull { it.optJSONObject("activity") }.distinctBy { it.recordId }
            else -> emptyList()
        }
        FlowRow { selected.forEach { item -> InputChip(true, { assign(item, true) }, { Text(contextLabel(kind, item.getString("name")) + " ×") }, enabled = !model.busy) } }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text(if (kind == ContextKind.PLACE) tr(R.string.text_search_for_a_place) else tr(R.string.text_search_821, contextKindLabel(kind))) }, singleLine = true)
        FlowRow {
            Button({ search() }, enabled = !model.busy && (kind != ContextKind.PLACE || query.isNotBlank())) { Text(tr(R.string.text_search)) }
            if (kind == ContextKind.PEOPLE) TextButton({
                model.libraryAction { choices = model.api("$base/people/suggestions/immich", "POST").rows("people"); searched = true }
            }, enabled = !model.busy) { Text(tr(R.string.text_immich_suggestions)) }
        }
        if (choices.isEmpty() && searched) Text(tr(R.string.text_no_results))
        choices.forEach { item ->
            TextButton({ if (kind == ContextKind.PLACE) model.libraryAction { savePlace(item) } else assign(item, false) },
                enabled = !model.busy && selected.none { it.recordId == item.optString("id") }) { Text(contextLabel(kind, item.getString("name"))) }
        }
        if (kind == ContextKind.PLACE) {
            val place = current?.optJSONObject("location_json")
            place?.textOrNull("name")?.let { Text(it, style = MaterialTheme.typography.titleLarge) }
            current?.textOrNull("weather_summary")?.let { Text(it) }
            OutlinedTextField(latitude, { latitude = it }, label = { Text(tr(R.string.text_latitude)) }, singleLine = true)
            OutlinedTextField(longitude, { longitude = it }, label = { Text(tr(R.string.text_longitude)) }, singleLine = true)
            val lat = latitude.replace(',', '.').toDoubleOrNull()
            val lon = longitude.replace(',', '.').toDoubleOrNull()
            FlowRow {
                TextButton({ model.libraryAction { savePlace(JSONObject().put("latitude", lat).put("longitude", lon).put("name", query.ifBlank { "$lat, $lon" })) } },
                    enabled = !model.busy && lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) { Text(tr(R.string.text_save_place)) }
                TextButton({ permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }, enabled = !model.busy) { Text(tr(R.string.text_device_location)) }
                if (current?.isNull("latitude") == false) TextButton({ model.libraryAction {
                    val m = checkNotNull(current)
                    val result = model.api("/weather/fetch", "POST", JSONObject().put("latitude", m.getDouble("latitude"))
                        .put("longitude", m.getDouble("longitude")).put("entry_datetime_utc", m.getString("logged_at_utc"))
                        .put("entry_timezone", m.textOrNull("logged_timezone"))) as JSONObject
                    val weather = result.optJSONObject("weather") ?: throw IllegalArgumentException(tr(R.string.text_weather_service_unavailable_on_this_server))
                    model.api(base, "PUT", JSONObject().put("weather_json", weather).put("weather_summary", "${weather.getString("condition")} · ${weather.getDouble("temp_c")} °C"))
                    refresh()
                } }, enabled = !model.busy) { Text(tr(R.string.text_get_weather)) }
            }
        }
        OutlinedButton({ model.libraryAction { model.readRemote(moment.id) } }, enabled = !model.busy) { Text(tr(R.string.text_view_updated_moment)) }
    }
}

@Composable
fun EditorContextPicker(input: WritingSession, model: JournalModel, fixedKind: String? = null, includePlace: Boolean = true) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    if (fixedKind == null) TextButton({ expanded = !expanded }, enabled = !model.busy) {
        Text(tr(R.string.metadata_heading))
        Mark(if (expanded) Glyph.Up else Glyph.Down, size = 18)
    }
    if (!expanded && fixedKind == null) return

    val online = model.server != null && !model.snapshot.cached
    val momentId = input.committed?.id?.takeIf { online }
    var current by remember(momentId) { mutableStateOf<JSONObject?>(null) }
    var loadFailed by remember(momentId) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(input.committed, retry) {
        if (momentId != null) {
            loadFailed = false
            try { current = model.api("/moments/$momentId") as JSONObject }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { loadFailed = true }
        }
    }
    if (loadFailed) ErrorPanel(tr(R.string.metadata_load_error), tr(R.string.text_try_again), { retry++ })
    if (momentId != null && current == null) {
        if (!loadFailed) LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }

    var selectedKind by rememberSaveable { mutableStateOf(ContextKind.TAGS) }
    val kind = fixedKind ?: ContextKind.fromStored(selectedKind)
    RequestStatus(model)
    if (fixedKind == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(ContextKind.TAGS, ContextKind.PEOPLE, ContextKind.ACTIVITIES, ContextKind.PLACE, ContextKind.WEATHER).filter { includePlace || it != ContextKind.PLACE }.forEach {
            FilterChip(kind == it, { selectedKind = it }, { Text(contextKindLabel(it)) }, enabled = !model.busy)
        }
    }
    when (kind) {
        ContextKind.PLACE -> EditorPlace(input, model, current ?: input.committed?.placeJson?.let { JSONObject().put("location_json", JSONObject(it)) })
        ContextKind.WEATHER -> EditorWeather(input, model, current)
        else -> key(kind) { EditorRelations(input, model, current, kind) }
    }
}

private fun WritingSession.stageSingle(value: ContextChoice) {
    additions = additions.filterNot { it.kind == value.kind } + value
}

@Composable
private fun EditorRelations(input: WritingSession, model: JournalModel, current: JSONObject?, kind: String) {
    val baseline = when (kind) {
        ContextKind.TAGS -> current?.optJSONArray("tags")?.objects().orEmpty()
        ContextKind.PEOPLE -> current?.optJSONArray("people")?.objects().orEmpty()
        else -> current?.optJSONArray("mood_activity")?.objects().orEmpty().mapNotNull { it.optJSONObject("activity") }
    }.distinctBy { it.recordId }.map { ContextChoice(kind, it.recordId, it.getString("name")) }
    val changes = input.additions.filter { it.kind == kind }
    val selected = baseline.filterNot { was -> changes.any { it.remove && it.id == was.id } } + changes.filterNot { it.remove }
    var term by rememberSaveable { mutableStateOf("") }
    var choices by remember { mutableStateOf(emptyList<JSONObject>()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var suggest by rememberSaveable { mutableStateOf(false) }
    val id = input.committed?.id
    val pendingAssets = input.immichAssets.map { it.id }
    val canSuggest = kind == ContextKind.PEOPLE && (id != null || pendingAssets.isNotEmpty())
    LaunchedEffect(kind, term, suggest, retry, id, pendingAssets) {
        failed = false
        loading = true
        choices = emptyList()
        try {
            if (suggest && canSuggest) {
                val saved = if (id == null) emptyList() else
                    model.api("/moments/$id/people/suggestions/immich", "POST").rows("people")
                val pending = pendingAssets.chunked(50).flatMap { batch ->
                    val matches = model.api("/integrations/immich/assets/faces:batch", "POST",
                        JSONObject().put("asset_ids", JSONArray(batch))) as JSONObject
                    val rows = matches.getJSONObject("results")
                    batch.flatMap { asset -> rows.optJSONArray(asset)?.objects().orEmpty() }
                        .filter { it.optBoolean("suggested") }.mapNotNull { it.optJSONObject("person") }
                }
                choices = (saved + pending).distinctBy { it.recordId }
            } else {
                if (term.isNotEmpty()) kotlinx.coroutines.delay(250)
                val q = Uri.encode(term.trim())
                val path = when (kind) {
                    ContextKind.TAGS -> "/tags/?limit=30&search=$q"
                    ContextKind.PEOPLE -> "/people/?limit=30&q=$q"
                    else -> "/activities?limit=30&search=$q"
                }
                val rows = model.api(path).rows().filter { it.isNull("archived_at") }
                choices = if (kind == ContextKind.ACTIVITIES) model.activityMatches(term, rows) else rows
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    fun toggle(choice: ContextChoice, selectedNow: Boolean) {
        val original = baseline.any { it.id == choice.id }
        val rest = input.additions.filterNot { it.kind == kind && it.id == choice.id }
        input.additions = if (original == selectedNow) rest else rest + choice.copy(remove = !selectedNow)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        selected.distinctBy { it.id }.forEach { item ->
            InputChip(true, { toggle(item, false) }, { Text(contextLabel(kind, item.name)) }, enabled = !model.busy,
                trailingIcon = { Mark(Glyph.Close, description = tr(R.string.text_remove), size = 16) })
        }
    }
    OutlinedTextField(term, { term = it; suggest = false }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(tr(R.string.text_search_821, contextKindLabel(kind))) })
    if (canSuggest) FilterChip(suggest, { suggest = !suggest }, {
        Text(tr(R.string.text_immich_suggestions))
    }, enabled = !model.busy)
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (failed) ErrorPanel(tr(R.string.metadata_load_error), tr(R.string.text_try_again), { retry++ })
    val available = choices.filterNot { row -> selected.any { it.id == row.recordId || (kind == ContextKind.TAGS && it.name.equals(row.getString("name"), true)) } }
    if (!loading && !failed && available.isEmpty() && (suggest || term.isNotBlank())) Text(tr(R.string.text_no_results))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        available.forEach { row ->
            AssistChip({ toggle(ContextChoice(kind, row.recordId, row.getString("name")), true) },
                { Text(contextLabel(kind, row.getString("name"))) }, enabled = !model.busy)
        }
    }
    if (kind == ContextKind.TAGS && term.isNotBlank() && !model.busy) {
        val names = term.split(',').map(String::trim).filter(String::isNotEmpty)
            .distinctBy { it.lowercase() }.filterNot { name -> selected.any { name.equals(it.name, true) } }
        if (names.isNotEmpty()) TextButton({
            names.forEach { name ->
                val existing = (baseline + choices.map { ContextChoice(kind, it.recordId, it.getString("name")) })
                    .firstOrNull { it.name.equals(name, true) }
                toggle(existing ?: ContextChoice(kind, "name:" + name.lowercase(), name), true)
            }
            term = ""
        }) { Text(tr(R.string.metadata_add_tags, names.joinToString(", "))) }
    }
}

private fun effectivePlace(input: WritingSession, current: JSONObject?): JSONObject? {
    input.additions.lastOrNull { it.kind == ContextKind.PLACE }?.let { change ->
        return if (change.remove) null else change.data?.let(::JSONObject)
    }
    val place = current?.optJSONObject("location_json")?.let { JSONObject(it.toString()) } ?: JSONObject()
    if (current != null && !current.isNull("latitude") && !current.isNull("longitude"))
        place.put("latitude", current.getDouble("latitude")).put("longitude", current.getDouble("longitude"))
    return place.takeIf { it.length() > 0 }
}

private fun stagePlace(input: WritingSession, place: JSONObject?) {
    input.stageSingle(ContextChoice(ContextKind.PLACE, "location", place?.optString("name").orEmpty(),
        remove = place == null, data = place?.toString()))
}

internal fun JournalModel.stageDevicePlace(context: Context, input: WritingSession, selected: () -> Unit) = locationAction {
    val online = server != null && !snapshot.cached
    val fix = devicePlace(context, preferGps = !online)
    val resolved = if (!online) fix else try {
        api("/location/reverse", "POST", fix) as JSONObject
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
      catch (_: Exception) { fix }
    stagePlace(input, resolved)
    selected()
    if (online) stageFetchedWeather(input, this, resolved)
}

@Composable
private fun EditorPlace(input: WritingSession, model: JournalModel, current: JSONObject?) {
    val online = model.server != null && !model.snapshot.cached
    val place = effectivePlace(input, current)
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var choices by remember { mutableStateOf(emptyList<JSONObject>()) }
    var searched by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    var coordinates by rememberSaveable { mutableStateOf(false) }
    var lat by rememberSaveable { mutableStateOf("") }
    var lon by rememberSaveable { mutableStateOf("") }
    fun select(value: JSONObject) {
        stagePlace(input, value)
        choices = emptyList(); query = ""; searched = false; coordinates = false
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        denied = grants[Manifest.permission.ACCESS_COARSE_LOCATION] != true && grants[Manifest.permission.ACCESS_FINE_LOCATION] != true
        if (!denied) model.stageDevicePlace(context, input) {
            choices = emptyList(); query = ""; searched = false; coordinates = false
        }
    }
    place?.let {
        Text(it.textOrNull("name") ?: "${it.optString("latitude")}, ${it.optString("longitude")}", style = MaterialTheme.typography.titleMedium)
        TextButton({ stagePlace(input, null) }, enabled = !model.busy) { Text(tr(R.string.metadata_remove_place)) }
    }
    OutlinedTextField(query, { query = it; choices = emptyList(); searched = false }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(tr(R.string.text_search_for_a_place)) }, enabled = !model.busy)
    FlowRow {
        if (online) TextButton({ model.libraryAction {
            choices = model.api("/location/search", "POST", JSONObject().put("query", query.trim())).rows("results")
            searched = true
        } }, enabled = query.isNotBlank() && query.trim().length <= 200 && !model.busy) { Text(tr(R.string.text_search)) }
        TextButton({ permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) },
            enabled = !model.busy) { Text(tr(R.string.text_device_location)) }
        TextButton({ coordinates = !coordinates }) { Text(tr(R.string.metadata_coordinates)) }
    }
    if (model.operation == Operation.Location) LinearProgressIndicator(Modifier.fillMaxWidth())
    model.failure?.takeIf { it.operation == Operation.Location }?.let { ErrorPanel(it.message) }
    if (denied) Text(tr(R.string.text_location_permission_required))
    if (searched && choices.isEmpty()) Text(tr(R.string.text_no_results))
    choices.forEach { item -> TextButton({ select(item) }, enabled = !model.busy) { Text(item.getString("name")) } }
    if (coordinates) {
        OutlinedTextField(lat, { lat = it }, label = { Text(tr(R.string.text_latitude)) }, singleLine = true)
        OutlinedTextField(lon, { lon = it }, label = { Text(tr(R.string.text_longitude)) }, singleLine = true)
        val latitude = lat.replace(',', '.').toDoubleOrNull()
        val longitude = lon.replace(',', '.').toDoubleOrNull()
        TextButton({
            select(JSONObject().put("latitude", latitude).put("longitude", longitude)
                .put("name", query.trim().ifBlank { "$lat, $lon" }))
        }, enabled = !model.busy && latitude != null && latitude in -90.0..90.0 &&
            longitude != null && longitude in -180.0..180.0) { Text(tr(R.string.text_save_place)) }
    }
}

private suspend fun stageFetchedWeather(input: WritingSession, model: JournalModel, place: JSONObject) {
    val time = input.editorTimestamp(model.snapshot)
    val result = model.api("/weather/fetch", "POST", JSONObject().put("latitude", place.getDouble("latitude"))
        .put("longitude", place.getDouble("longitude")).put("entry_datetime_utc", time.toInstant().toString())
        .put("entry_timezone", time.zone.id)) as JSONObject
    val weather = result.optJSONObject("weather") ?: throw IllegalArgumentException(tr(R.string.text_weather_service_unavailable_on_this_server))
    val summary = "${weather.getString("condition")} · ${weather.getDouble("temp_c")} °C"
    input.stageSingle(ContextChoice(ContextKind.WEATHER, "weather", summary, data = weather.toString()))
}

@Composable
private fun EditorWeather(input: WritingSession, model: JournalModel, current: JSONObject?) {
    val place = effectivePlace(input, current)
    val change = input.additions.lastOrNull { it.kind == ContextKind.WEATHER }
    val summary = if (change == null) current?.textOrNull("weather_summary") else change.name.takeUnless { change.remove }
    var manual by rememberSaveable { mutableStateOf("") }
    if (!summary.isNullOrEmpty()) {
        Text(summary, style = MaterialTheme.typography.titleMedium)
        TextButton({ input.stageSingle(ContextChoice(ContextKind.WEATHER, "weather", "", remove = true)) }, enabled = !model.busy) {
            Text(tr(R.string.metadata_remove_weather))
        }
    }
    if (place != null && !place.isNull("latitude") && !place.isNull("longitude"))
        TextButton({ model.libraryAction { stageFetchedWeather(input, model, place) } }, enabled = !model.busy) { Text(tr(R.string.text_get_weather)) }
    else Text(tr(R.string.metadata_weather_requires_place), style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(manual, { manual = it }, Modifier.fillMaxWidth(), label = { Text(tr(R.string.metadata_weather_manual)) }, singleLine = true)
    TextButton({
        input.stageSingle(ContextChoice(ContextKind.WEATHER, "weather", manual.trim()))
        manual = ""
    }, enabled = manual.isNotBlank() && !model.busy) { Text(tr(R.string.text_apply)) }
}

private fun contextKindLabel(kind: String): String = when (kind) {
    ContextKind.TAGS -> tr(R.string.text_tags)
    ContextKind.PEOPLE -> tr(R.string.text_people)
    ContextKind.ACTIVITIES -> tr(R.string.text_activities)
    ContextKind.PLACE -> tr(R.string.text_place)
    ContextKind.WEATHER -> tr(R.string.metadata_weather)
    else -> kind
}
