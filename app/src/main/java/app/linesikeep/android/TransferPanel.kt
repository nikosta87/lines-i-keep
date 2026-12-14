package app.linesikeep.android

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.TemporalQueries
import java.util.Locale

internal fun exportRequest(all: Boolean, ids: List<String>, media: Boolean): JSONObject {
    require(all || ids.isNotEmpty())
    return JSONObject().put("export_type", if (all) "full" else "journal").put("include_media", media)
        .apply { if (!all) put("journal_ids", JSONArray(ids.distinct())) }
}

internal class TransferTime(private val zone: ZoneId, locale: Locale, use24Hour: Boolean) {
    private val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    private val time = DateTimeFormatter.ofPattern(if (use24Hour) "HH:mm" else "h:mm a", locale)

    fun format(value: String): String = try {
        val parsed = DateTimeFormatter.ISO_DATE_TIME.parse(value.replace(' ', 'T'))
        val instant = LocalDateTime.from(parsed).toInstant(parsed.query(TemporalQueries.offset()) ?: ZoneOffset.UTC)
        val local = instant.atZone(zone)
        "${date.format(local)} · ${time.format(local)}"
    } catch (_: DateTimeException) {
        value
    }
}

private val JSONObject.activeJob get() = optString("status") in setOf("pending", "running")
private val JSONObject.finishedJob get() = optString("status") in setOf("completed", "partial", "failed", "cancelled")

private fun transferCursor(response: JSONObject): String? {
    val date = response.textOrNull("next_cursor_created_at") ?: return null
    val id = response.textOrNull("next_cursor_id") ?: return null
    fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    return "&cursor_created_at=${enc(date)}&cursor_id=${enc(id)}"
}

@Composable
internal fun TransferPanel(model: JournalModel, exporting: Boolean) {
    val locale = appLocale()
    val snapshot = model.snapshot
    val use24Hour = snapshot.clock == "twenty_four_hour" ||
        (snapshot.clock == "system" && android.text.format.DateFormat.is24HourFormat(LocalContext.current))
    val zone = momentZone(null, snapshot.zoneId)
    val time = remember(locale, zone, use24Hour) { TransferTime(zone, locale, use24Hour) }
    val base = if (exporting) "/export/" else "/import/"
    var items by remember { mutableStateOf(emptyList<JSONObject>()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var append by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var targetId by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("journiv") }
    var archive by remember { mutableStateOf<Uri?>(null) }
    var notice by remember { mutableStateOf("") }
    var action by remember { mutableStateOf<JSONObject?>(null) }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    fun reload() { append = false; generation++ }
    val ready = !model.busy && !model.snapshot.cached
    LaunchedEffect(generation) {
        loading = true
        failed = false
        try {
            val suffix = if (append) cursor.orEmpty() else ""
            val response = model.api(base + "?limit=50&format=page" + suffix)
            val page = response.rows()
            items = if (append) (items + page).distinctBy { it.recordId } else page
            cursor = if (response is JSONObject) transferCursor(response)
                else if (page.size == 50) "&offset=${items.size}" else null
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    LaunchedEffect(items, ready, loading, failed) {
        if (ready && !loading && !failed && items.any { it.activeJob }) {
            delay(4000)
            try {
                val updates = items.filter { it.activeJob }.associate { it.recordId to model.api(base + it.recordId) as JSONObject }
                items = items.map { updates[it.recordId] ?: it }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
        }
    }
    val destination = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) model.libraryAction { model.downloadExport(targetId, uri); notice = tr(R.string.text_export_saved) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { archive = it }
    if (exporting) ExportOptions(model, ready) { request ->
        model.libraryAction { model.api(base, "POST", request); reload() }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("journiv", "dayone", "daylio").forEach { FilterChip(source == it, { source = it }, { Text(it) }, enabled = ready) }
        }
        Button({ picker.launch(arrayOf("*/*")) }, enabled = ready) { Text(tr(R.string.text_select_file_to_import)) }
    }
    if (notice.isNotEmpty()) Text(notice)
    TextButton(::reload, enabled = !loading && ready) { Text(tr(R.string.text_refresh_jobs)) }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (failed) ErrorPanel(tr(R.string.transfer_load_failed), tr(R.string.text_try_again), ::reload)
    items.forEach { job ->
        job.textOrNull("created_at")?.let { Text(time.format(it), style = MaterialTheme.typography.titleMedium) }
        val progress = job.optInt("progress").coerceIn(0, 100)
        Text(jobStatus(job) + " · $progress %", style = MaterialTheme.typography.bodyMedium)
        if (job.activeJob) {
            LinearProgressIndicator(progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().padding(top = JournalLayout.RowGap))
        }
        Row {
            TextButton({ model.libraryAction { detail = model.api(base + job.recordId) as JSONObject } }, enabled = ready) { Text(tr(R.string.transfer_report)) }
            if (job.activeJob || job.finishedJob) TextButton({ action = job }, enabled = ready) {
                Text(tr(if (job.activeJob) R.string.text_cancel_job else R.string.transfer_delete))
            }
        }
        if (exporting && job.optString("status") == "completed") TextButton({
            targetId = job.recordId
            destination.launch("Lines-I-Keep-${job.recordId.take(8)}.zip")
        }, enabled = ready) { Text(tr(R.string.text_save_archive)) }
        HorizontalDivider()
    }
    if (cursor != null) TextButton({ append = true; generation++ }, enabled = ready && !loading) { Text(tr(R.string.text_older_jobs)) }
    detail?.let { TransferReport(it, time) { detail = null } }
    action?.let { job ->
        val cancel = job.activeJob
        AlertDialog(onDismissRequest = { action = null },
            title = { Text(tr(if (cancel) R.string.text_cancel_job_109 else R.string.transfer_delete)) },
            text = { Text(if (cancel) jobStatus(job) else tr(if (exporting) R.string.transfer_delete_export else R.string.transfer_delete_import)) },
            confirmButton = { TextButton({ action = null; model.libraryAction {
                if (cancel) model.api(base + job.recordId + "/cancel", "POST")
                else ifServerResourcePresent { model.api(base + job.recordId, "DELETE") }
                reload()
            } }, enabled = ready) { Text(tr(if (cancel) R.string.text_cancel_job else R.string.transfer_delete)) } },
            dismissButton = { TextButton({ action = null }) { Text(tr(R.string.text_back)) } })
    }
    archive?.let { uri -> AlertDialog(onDismissRequest = { archive = null }, title = { Text(tr(R.string.text_import_data)) },
        text = { Text(tr(R.string.text_the_selected_file_will_be_imported_into_this, source)) },
        confirmButton = { Button({ archive = null; model.libraryAction { model.importArchive(uri, source); reload() } }, enabled = ready) { Text(tr(R.string.text_start_import)) } },
        dismissButton = { TextButton({ archive = null }) { Text(tr(R.string.text_cancel)) } }) }
}

@Composable
private fun ExportOptions(model: JournalModel, ready: Boolean, create: (JSONObject) -> Unit) {
    var all by rememberSaveable { mutableStateOf(true) }
    var media by rememberSaveable { mutableStateOf(true) }
    var ids by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var journals by remember { mutableStateOf(model.snapshot.journals) }
    LaunchedEffect(Unit) {
        try {
            journals = model.api("/journals/?include_archived=true").rows().map { it.toJournal() }
            ids = ids.filter { id -> journals.any { it.id == id } }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Current timeline journals remain selectable. */ }
    }
    Column {
        FilterChip(all, { all = true }, { Text(tr(R.string.home_all_journals)) }, enabled = ready)
        FilterChip(!all, { all = false }, { Text(tr(R.string.transfer_choose)) }, enabled = ready)
        if (!all) Text(tr(R.string.transfer_scope_notice), style = MaterialTheme.typography.bodySmall)
        if (!all) journals.forEach { journal -> FilterChip(journal.id in ids, {
            ids = if (journal.id in ids) ids - journal.id else ids + journal.id
        }, { Text(journal.name) }, enabled = ready) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(media, { media = it }, enabled = ready)
            Text(tr(R.string.transfer_media))
        }
        Button({ create(exportRequest(all, ids, media)) }, enabled = ready && (all || ids.isNotEmpty())) { Text(tr(R.string.transfer_start)) }
    }
}

private fun jobStatus(job: JSONObject) = when (val state = job.optString("status")) {
    "pending" -> tr(R.string.transfer_pending)
    "running" -> tr(R.string.transfer_running)
    "completed" -> tr(R.string.transfer_completed)
    "cancelled" -> tr(R.string.transfer_cancelled)
    "partial" -> tr(R.string.transfer_partial)
    "failed" -> tr(R.string.transfer_failed)
    else -> state
}

@Composable
private fun TransferReport(job: JSONObject, time: TransferTime, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(tr(R.string.transfer_report)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(jobStatus(job), style = MaterialTheme.typography.titleMedium)
            job.textOrNull("created_at")?.let { Text(tr(R.string.job_started, time.format(it))) }
            job.textOrNull("completed_at")?.let { Text(tr(R.string.job_finished, time.format(it))) }
            val total = job.optInt("total_items")
            Text(pluralStringResource(R.plurals.transfer_progress, total, job.optInt("processed_items"), total))
            if (job.has("include_media")) Text(tr(if (job.optBoolean("include_media")) R.string.transfer_with_media else R.string.transfer_without_media))
            job.textOrNull("export_type")?.let { Text(tr(if (it == "full") R.string.home_all_journals else R.string.transfer_choose)) }
            job.textOrNull("source_type")?.let { Text(it) }
            val stats = job.optJSONObject("result_data")
            if (!job.isNull("file_size") && stats?.has("file_size") != true) Text(statLabel("file_size") + " · " + job.optLong("file_size"))
            stats?.keys()?.asSequence()?.sorted()?.forEach { key ->
                val value = stats.opt(key)
                if (value is Number) Text(statLabel(key) + " · " + value)
                if (value is JSONObject) value.keys().asSequence().sorted().forEach { field ->
                    (value.opt(field) as? Number)?.let { Text(statLabel(field) + " · " + it) }
                }
            }
            listOf("warnings" to R.string.transfer_warnings, "errors" to R.string.transfer_errors).forEach { (key, label) ->
                job.optJSONArray(key)?.takeIf { it.length() > 0 }?.let { messages ->
                    Text(tr(label), style = MaterialTheme.typography.titleSmall)
                    for (i in 0 until messages.length()) Text(messages.getString(i))
                }
            }
        } }, confirmButton = { TextButton(close) { Text(tr(R.string.text_close)) } })
}

private fun statLabel(key: String) = when (key) {
    "journal_count", "journals_created" -> tr(R.string.stat_journal_count)
    "entry_count", "entries_created" -> tr(R.string.stat_entry_count)
    "moment_count", "moments_created" -> tr(R.string.stat_moment_count)
    "media_count", "media_files_imported" -> tr(R.string.stat_media_count)
    "missing_media_count" -> tr(R.string.stat_missing_media_count)
    "people_count", "people_created" -> tr(R.string.stat_people_count)
    "person_group_count", "person_groups_created" -> tr(R.string.stat_person_group_count)
    "mood_count", "moods_created" -> tr(R.string.stat_mood_count)
    "mood_group_count", "mood_groups_created" -> tr(R.string.stat_mood_group_count)
    "activity_count", "activities_created" -> tr(R.string.stat_activity_count)
    "activity_group_count", "activity_groups_created" -> tr(R.string.stat_activity_group_count)
    "goal_count", "goals_created" -> tr(R.string.stat_goal_count)
    "goal_category_count", "goal_categories_created" -> tr(R.string.stat_goal_category_count)
    "goal_log_count", "goal_logs_created" -> tr(R.string.stat_goal_log_count)
    "tag_count", "tags_created" -> tr(R.string.stat_tag_count)
    "entries_skipped" -> tr(R.string.stat_entries_skipped)
    "media_files_skipped" -> tr(R.string.stat_media_files_skipped)
    "file_size" -> tr(R.string.stat_file_size)
    else -> key.replace('_', ' ').replaceFirstChar { it.uppercase() }
}
