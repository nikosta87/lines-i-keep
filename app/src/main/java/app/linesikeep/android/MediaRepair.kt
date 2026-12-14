package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import java.net.URLEncoder
import java.time.LocalDate
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject

internal data class RepairMoment(val id: String, val date: LocalDate, val name: String, val time: LocalTime?) {
    companion object {
        fun from(row: JSONObject): RepairMoment? {
            val visual = row.optJSONArray("media")?.objects().orEmpty().any { it.optString("media_type") in setOf("image", "video") }
            if (!visual) return null
            val entry = row.optJSONObject("entry")
            val name = listOf(entry?.textOrNull("title"), row.textOrNull("note"), entry?.textOrNull("content_plain_text"))
                .firstOrNull { !it.isNullOrBlank() }.orEmpty().lineSequence().first().take(100)
            val time = runCatching { Instant.parse(row.getString("logged_at_utc"))
                .atZone(ZoneId.of(row.getString("logged_timezone"))).toLocalTime() }.getOrNull()
            return RepairMoment(row.recordId, LocalDate.parse(row.getString("logged_date_tz")), name, time)
        }
    }

    fun label(): String = listOfNotNull(name, date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(appLocale())),
        time?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(appLocale())))
        .filter(String::isNotBlank).joinToString(" · ")
}

internal sealed interface RepairOutcome {
    data class MomentProcessed(val count: Int?) : RepairOutcome
    data class Scheduled(val count: Int) : RepairOutcome
    data object NothingMissing : RepairOutcome
}

internal fun repairResponse(momentId: String?, json: JSONObject): RepairOutcome {
    if (momentId != null) {
        require(json.getString("moment_id") == momentId)
        // The current API has no structured processed_count; other message formats are still a confirmed response.
        val count = Regex("""Processed (\d+) media files""").matchEntire(json.optString("message"))?.groupValues?.get(1)?.toIntOrNull()
        return RepairOutcome.MomentProcessed(count)
    }
    val count = json.getInt("scheduled_count")
    return when {
        json.getString("status") == "completed" && count == 0 -> RepairOutcome.NothingMissing
        json.getString("status") == "accepted" && count > 0 -> RepairOutcome.Scheduled(count)
        else -> throw IllegalArgumentException("Unrecognized thumbnail repair status")
    }
}

internal sealed interface MediaRepairDialog {
    data object Options : MediaRepairDialog
    data object Pick : MediaRepairDialog
    data class Confirm(val moment: RepairMoment?) : MediaRepairDialog
    data class Finished(val outcome: RepairOutcome) : MediaRepairDialog
    data class Failed(val message: Int) : MediaRepairDialog
}

@Composable
internal fun MediaRepair(model: JournalModel, library: MediaLibraryState, journalId: String?, refresh: () -> Unit) {
    val step = library.repair ?: return
    fun close() { if (!model.busy) library.repair = null }
    when (step) {
        MediaRepairDialog.Options -> AlertDialog(onDismissRequest = ::close, title = { Text(tr(R.string.media_repair_title)) },
            text = { Column {
                TextButton({ library.repair = MediaRepairDialog.Pick }) { Text(tr(R.string.media_repair_pick)) }
                TextButton({ library.repair = MediaRepairDialog.Confirm(null) }) { Text(tr(R.string.media_repair_immich)) }
            } }, confirmButton = { TextButton(::close) { Text(tr(R.string.text_close)) } })
        MediaRepairDialog.Pick -> RepairMomentPicker(model, journalId, { library.repair = MediaRepairDialog.Confirm(it) }, ::close)
        is MediaRepairDialog.Confirm -> {
            val moment = step.moment
            AlertDialog(onDismissRequest = ::close,
                title = { Text(tr(if (moment == null) R.string.media_repair_immich else R.string.media_repair_moment)) },
                text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    moment?.let { Text(it.label(), style = MaterialTheme.typography.titleMedium) }
                    Text(tr(if (moment == null) R.string.media_repair_immich_scope else R.string.media_repair_moment_scope))
                    if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                } },
                confirmButton = { Button({ model.libraryAction {
                    val path = if (moment == null) "/media/immich/repair-thumbnails" else "/media/process/moment/${moment.id}"
                    library.repair = try {
                        MediaRepairDialog.Finished(repairResponse(moment?.id, model.api(path, "POST") as JSONObject))
                    } catch (e: CancellationException) { throw e }
                    catch (e: ServerException) {
                        val message = when {
                            e.status == 400 && moment == null -> R.string.media_repair_connect_immich
                            e.status == 401 -> R.string.text_your_session_expired_sign_in_again_in_settings
                            e.status == 403 -> R.string.text_your_account_does_not_have_permission_for_this
                            e.status == 404 && moment != null -> R.string.media_repair_missing_moment
                            e.status in setOf(404, 405) -> R.string.media_repair_unavailable
                            else -> R.string.media_repair_unknown
                        }
                        MediaRepairDialog.Failed(message)
                    } catch (_: Exception) { MediaRepairDialog.Failed(R.string.media_repair_unknown) }
                } }, enabled = !model.busy && !model.snapshot.cached) { Text(tr(R.string.media_repair_start)) } },
                dismissButton = { TextButton(::close, enabled = !model.busy) { Text(tr(R.string.text_cancel)) } })
        }
        is MediaRepairDialog.Finished, is MediaRepairDialog.Failed -> {
            val result = (step as? MediaRepairDialog.Finished)?.outcome
            val message = when (result) {
                is RepairOutcome.Scheduled -> pluralStringResource(R.plurals.media_repair_scheduled, result.count, result.count)
                is RepairOutcome.MomentProcessed -> result.count?.let { pluralStringResource(R.plurals.media_repair_generated, it, it) }
                    ?: tr(R.string.media_repair_processed)
                RepairOutcome.NothingMissing -> tr(R.string.media_repair_none)
                null -> tr((step as MediaRepairDialog.Failed).message)
            }
            AlertDialog(onDismissRequest = ::close, title = { Text(tr(R.string.media_repair_title)) },
                text = { Text(message) },
                confirmButton = { TextButton({ close(); refresh() }, enabled = !model.snapshot.cached) { Text(tr(R.string.text_refresh)) } },
                dismissButton = { TextButton(::close) { Text(tr(R.string.text_close)) } })
        }
    }
}

@Composable
private fun RepairMomentPicker(model: JournalModel, journalId: String?, select: (RepairMoment) -> Unit, close: () -> Unit) {
    var term by rememberSaveable { mutableStateOf("") }
    val query = term.trim()
    var moments by remember(query, journalId) { mutableStateOf(emptyList<RepairMoment>()) }
    var cursor by remember(query, journalId) { mutableStateOf<String?>(null) }
    var request by remember(query, journalId) { mutableIntStateOf(0) }
    var loading by remember(query, journalId) { mutableStateOf(true) }
    var failed by remember(query, journalId) { mutableStateOf(false) }
    LaunchedEffect(query, journalId, request) {
        loading = true
        failed = false
        try {
            if (query.isNotBlank() && cursor == null) delay(250)
            val path = EntryQuery(text = query, journal = journalId).url(cursor)
            val result = model.api(path) as JSONObject
            moments = (moments + result.rows().mapNotNull(RepairMoment::from)).distinctBy(RepairMoment::id)
            cursor = result.momentCursor()?.takeUnless { it == cursor }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    AlertDialog(onDismissRequest = close, title = { Text(tr(R.string.media_repair_pick)) },
        text = { Column {
            OutlinedTextField(term, { term = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(tr(R.string.text_search_entries)) })
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                items(moments, key = RepairMoment::id) { moment ->
                    TextButton({ select(moment) }, Modifier.fillMaxWidth()) { Text(moment.label()) }
                }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else if (failed) item { ErrorPanel(tr(R.string.media_repair_pick_error), tr(R.string.text_try_again), { request++ }) }
                else if (cursor != null) item { TextButton({ request++ }) { Text(tr(R.string.text_load_more)) } }
                else if (moments.isEmpty()) item { Text(tr(R.string.media_repair_pick_empty)) }
            }
        } }, confirmButton = { TextButton(close) { Text(tr(R.string.text_cancel)) } })
}
