package app.linesikeep.android

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import org.json.JSONObject

@Composable
internal fun ReaderActions(moment: Moment, model: JournalModel) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var trash by remember(moment.id) { mutableStateOf(false) }
    var deleteTextOnly by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var publishing by remember { mutableStateOf<JSONObject?>(null) }
    val online = model.server != null && !model.snapshot.cached
    val canChange = !model.snapshot.cached
    val export = rememberEntryExport(moment, model)
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) model.exportPdf(moment, uri)
    }
    fun choose(action: () -> Unit) {
        menu = false
        model.clearFailure()
        action()
    }
    Box {
        IconButton({ menu = true }, enabled = !model.busy) { Mark(Glyph.More, description = tr(R.string.reader_actions)) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (moment.entryId == null) DropdownMenuItem(text = { Text(tr(R.string.text_write_an_entry)) },
                onClick = { choose { model.start(Overlay.Write(moment.date, moment = moment)) } })
            if (model.server != null) DropdownMenuItem(text = { Text(tr(R.string.text_moment_details)) }, enabled = online,
                onClick = { choose { model.overlay = Overlay.Context(moment) } })
            if (online && moment.photos.isNotEmpty()) DropdownMenuItem(text = { Text(tr(R.string.text_refresh_photos)) },
                onClick = { choose { model.reloadPhotos(moment) } })
            DropdownMenuItem(text = { Text(tr(R.string.backup_single)) }, onClick = { choose(export) })
            if (model.server != null && moment.entryId != null) {
                DropdownMenuItem(text = { Text(tr(R.string.text_save_pdf)) }, enabled = online,
                    onClick = { choose { pdf.launch(moment.title.ifBlank { tr(R.string.text_entry) }.replace('/', '-') + ".pdf") } })
                moment.publicId?.let { publicId ->
                    DropdownMenuItem(text = { Text(tr(R.string.text_share_public_pdf_link)) }, onClick = { choose {
                        val share = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, "${model.server}/pub/${Uri.encode(publicId)}/pdf")
                        context.startActivity(Intent.createChooser(share, null))
                    } })
                }
                if (model.snapshot.plus) DropdownMenuItem(text = { Text(tr(R.string.publish_settings)) },
                    enabled = online && !moment.draftEntry,
                    onClick = { choose { model.libraryAction { publishing = model.api("/entries/${moment.entryId}") as JSONObject } } })
            }
            HorizontalDivider()
            if (model.server == null) DropdownMenuItem(text = { Text(tr(R.string.trash_move)) },
                enabled = canChange && model.deferredRemoval == null, onClick = { choose { trash = true } })
            if (moment.entryId != null) DropdownMenuItem(text = { Text(tr(R.string.text_delete_text_only)) }, enabled = canChange,
                onClick = { choose { deleteTextOnly = true } })
            DropdownMenuItem(text = { Text(tr(if (model.server == null) R.string.trash_delete else R.string.reader_delete_moment)) }, enabled = canChange,
                onClick = { choose { deleteTextOnly = false } })
        }
    }
    publishing?.let { EntryPublishing(model, moment, it) { publishing = null } }
    if (trash && model.server == null) TrashConfirmation(model, moment, permanent = false,
        close = { trash = false }, confirm = { model.moveToTrash(moment) })
    deleteTextOnly?.let { onlyText ->
        val close = { if (!model.busy) { deleteTextOnly = null; model.clearFailure() } }
        AlertDialog(onDismissRequest = close,
            title = { Text(tr(if (onlyText) R.string.text_delete_just_the_entry_text else R.string.text_delete_moment)) },
            text = { Column {
                model.failure?.takeIf { it.operation == Operation.Delete }?.let { ErrorPanel(it.message) }
                Text(tr(if (onlyText) R.string.text_the_mood_note_and_attachments_will_be_kept else R.string.text_this_moment_and_its_contents_will_be_permanently))
            } },
            confirmButton = { Button({ if (onlyText) model.removeWriting(moment) else model.requestRemoval(moment) }, enabled = !model.busy,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) {
                Text(tr(if (onlyText) R.string.text_delete_text else R.string.text_delete))
            } },
            dismissButton = { TextButton(close, enabled = !model.busy) { Text(tr(R.string.text_cancel)) } })
    }
}
