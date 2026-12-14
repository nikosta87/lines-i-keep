package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

internal fun canMergeLibraryRows(section: LibrarySection, source: JSONObject, target: JSONObject): Boolean {
    if (source.recordId == target.recordId) return false
    return when (section) {
        LibrarySection.People -> target.textOrNull("archived_at") == null
        LibrarySection.Tags -> !source.getString("name").trim().equals(target.getString("name").trim(), ignoreCase = true)
        else -> false
    }
}

internal fun mergeLibraryPath(section: LibrarySection, source: JSONObject, target: JSONObject): String {
    require(canMergeLibraryRows(section, source, target))
    return "${section.path.trimEnd('/')}/${source.recordId}/merge/${target.recordId}"
}

internal fun confirmedMergeRows(rows: List<JSONObject>, section: LibrarySection, sourceId: String,
                                target: JSONObject, includeArchivedPeople: Boolean): List<JSONObject> = rows.mapNotNull { row ->
    when (row.recordId) {
        target.recordId -> target
        sourceId -> if (section == LibrarySection.People && includeArchivedPeople) {
            JSONObject(row.toString()).put("is_archived", true).put("memory_count", 0).put("groups", JSONArray())
                .put("last_seen_at_utc", JSONObject.NULL)
        } else null
        else -> row
    }
}

@Composable
internal fun LibraryMergeDialog(model: JournalModel, section: LibrarySection, source: JSONObject,
                               close: () -> Unit, merge: (JSONObject) -> Unit) {
    var target by remember(source.recordId) { mutableStateOf<JSONObject?>(null) }
    val chosen = target
    val sourceName = source.getString("name")
    if (chosen != null) {
        AlertDialog(onDismissRequest = { if (!model.busy) close() },
            title = { Text(tr(R.string.library_merge_confirm_title)) },
            text = { Column {
                Text(tr(if (section == LibrarySection.People) R.string.library_merge_person_confirm else R.string.library_merge_tag_confirm,
                    sourceName, chosen.getString("name")))
                RequestStatus(model)
            } },
            confirmButton = { Button({ merge(chosen) }, enabled = !model.busy) { Text(tr(R.string.library_merge)) } },
            dismissButton = { TextButton({ target = null; model.clearFailure() }, enabled = !model.busy) { Text(tr(R.string.text_back)) } })
        return
    }

    var term by rememberSaveable(source.recordId) { mutableStateOf("") }
    val query = term.trim()
    var options by remember(query) { mutableStateOf(emptyList<JSONObject>()) }
    var offset by remember(query) { mutableIntStateOf(0) }
    var more by remember(query) { mutableStateOf(false) }
    var failed by remember(query) { mutableStateOf(false) }
    var loading by remember(query) { mutableStateOf(true) }
    var request by remember(query) { mutableIntStateOf(0) }
    LaunchedEffect(query, request) {
        loading = true
        failed = false
        try {
            if (query.isNotEmpty() && offset == 0) delay(250)
            val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
            val batch = model.api("${section.path}?limit=50&offset=$offset&search=$encoded").rows()
            offset += batch.size
            options = (options + batch.filter { canMergeLibraryRows(section, source, it) }).distinctBy { it.recordId }
            more = batch.size == 50
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally { loading = false }
    }
    AlertDialog(onDismissRequest = close, title = { Text(tr(R.string.library_merge_choose, sourceName)) },
        text = { Column {
            OutlinedTextField(term, { term = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(tr(R.string.text_search_by_name)) })
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                items(options, key = { it.recordId }) { option ->
                    TextButton({ target = option }, Modifier.fillMaxWidth()) { Text(option.getString("name")) }
                }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else if (failed) item { ErrorPanel(tr(R.string.library_merge_load_error), tr(R.string.text_try_again), { request++ }) }
                else if (more) item { TextButton({ request++ }) { Text(tr(R.string.text_load_more)) } }
                else if (options.isEmpty()) item { Text(tr(R.string.library_merge_no_target), Modifier.padding(vertical = 12.dp)) }
            }
        } },
        confirmButton = { TextButton(close) { Text(tr(R.string.text_cancel)) } })
}
