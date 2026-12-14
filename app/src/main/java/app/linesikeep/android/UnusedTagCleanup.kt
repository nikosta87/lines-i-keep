package app.linesikeep.android

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import java.io.IOException
import org.json.JSONObject

@Composable
internal fun UnusedTagCleanup(model: JournalModel, refresh: suspend () -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    var deleted by rememberSaveable { mutableStateOf<Int?>(null) }

    TextButton(onClick = { confirming = true }, enabled = !model.busy) {
        Text(tr(R.string.tag_cleanup_title))
    }
    deleted?.let { count ->
        val message = if (count == 0) tr(R.string.tag_cleanup_empty)
            else pluralStringResource(R.plurals.tag_cleanup_result, count, count)
        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
    }
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(tr(R.string.tag_cleanup_title)) },
        text = { Text(tr(R.string.tag_cleanup_scope)) },
        dismissButton = { TextButton({ confirming = false }) { Text(tr(R.string.text_cancel)) } },
        confirmButton = {
            TextButton(onClick = {
                confirming = false
                deleted = null
                model.libraryAction {
                    val response = try {
                        model.api("/tags/unused", "DELETE") as JSONObject
                    } catch (e: ServerException) {
                        if (e.status == 404 || e.status == 405) throw IllegalArgumentException(tr(R.string.tag_cleanup_unavailable))
                        throw e
                    } catch (e: IOException) {
                        throw IllegalArgumentException(tr(R.string.tag_cleanup_unconfirmed), e)
                    }
                    deleted = response.getInt("deleted")
                    refresh()
                }
            }, enabled = !model.busy) { Text(tr(R.string.text_delete), color = MaterialTheme.colorScheme.error) }
        },
    )
}
