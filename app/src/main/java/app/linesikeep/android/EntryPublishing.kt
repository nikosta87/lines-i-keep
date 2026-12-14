package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal fun publishingChanges(previous: JSONObject, slug: String, indexed: Boolean): JSONObject =
    JSONObject().apply {
        if (previous.optBoolean("is_indexed") != indexed) put("is_indexed", indexed)
        if (previous.textOrNull("slug").orEmpty() != slug.trim()) {
            require(slug.trim().matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*"))) { tr(R.string.publish_slug_invalid) }
            put("slug", slug.trim())
        }
    }

@Composable
internal fun EntryPublishing(model: JournalModel, moment: Moment, before: JSONObject, close: () -> Unit) {
    val id = moment.entryId ?: return
    var confirm by remember(id) { mutableStateOf<Boolean?>(null) }
    val published = before.optBoolean("is_published")
    var slug by remember(before) { mutableStateOf(before.textOrNull("slug").orEmpty()) }
    var indexed by remember(before) { mutableStateOf(before.optBoolean("is_indexed")) }
    val dirty = slug.trim() != before.textOrNull("slug").orEmpty() || indexed != before.optBoolean("is_indexed")
    fun update(path: String, body: JSONObject) {
        model.libraryAction {
            model.api("/plus/entries/$id/$path", "PATCH", body)
            close()
            confirm = null
            model.readRemote(moment.id)
        }
    }
    val change = confirm
    if (change != null) {
        AlertDialog(onDismissRequest = { if (!model.busy) confirm = null },
            title = { Text(tr(if (change) R.string.publish_start else R.string.publish_stop)) },
            text = { Column { Text(tr(if (change) R.string.publish_start_notice else R.string.publish_stop_notice)); RequestStatus(model) } },
            confirmButton = { Button({ update("publish", JSONObject().put("publish", change)) }, enabled = !model.busy) {
                Text(tr(if (change) R.string.publish_start else R.string.publish_stop))
            } }, dismissButton = { TextButton({ confirm = null }, enabled = !model.busy) { Text(tr(R.string.text_cancel)) } })
        return
    }
    AlertDialog(onDismissRequest = { if (!model.busy) close() }, title = { Text(tr(R.string.publish_settings)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr(if (published) R.string.publish_public else R.string.publish_private))
            if (published) {
                OutlinedTextField(slug, { slug = it }, singleLine = true, label = { Text(tr(R.string.publish_slug)) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(indexed, { indexed = it }, enabled = !model.busy)
                    Text(tr(R.string.publish_index))
                }
                Button({ update("publishing-config", publishingChanges(before, slug, indexed)) },
                    enabled = !model.busy && dirty && (slug == before.textOrNull("slug").orEmpty() ||
                        slug.trim().matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*")))) { Text(tr(R.string.text_save)) }
            }
            TextButton({ confirm = !published }, enabled = !model.busy) { Text(tr(if (published) R.string.publish_stop else R.string.publish_start)) }
            RequestStatus(model)
        } }, confirmButton = { TextButton({ close() }, enabled = !model.busy) { Text(tr(R.string.text_close)) } })
}
