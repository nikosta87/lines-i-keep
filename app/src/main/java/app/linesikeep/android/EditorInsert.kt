@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private const val PENDING_PREFIX = "journiv-pending:"
internal const val PENDING_FILE_PREFIX = PENDING_PREFIX + "file/"
internal fun pendingPick(photo: PickedPhoto) = PENDING_FILE_PREFIX + photo.id
internal fun pendingImmich(asset: ImmichAsset) = PENDING_PREFIX + "immich/" + asset.id

// Only resolved media IDs go to the server. The encrypted local draft keeps unfinished inserts.
internal fun RichDocument.forSubmission(photos: List<JournalPhoto>): RichDocument {
    val resolved = runs.mapNotNull { run ->
        val source = run.mediaSource() ?: return@mapNotNull run
        if (source.startsWith(PENDING_PREFIX)) return@mapNotNull null
        if (photos.none { it.matchesEmbed(source) && it.id != source }) return@mapNotNull run
        RichDocument(listOf(run)).durable(photos)?.runs?.singleOrNull() ?: run
    }
    return if (resolved == runs) this else copy(runs = resolved)
}

// Journiv prunes a stored attachment when its last inline reference is removed on save.
internal fun WritingSession.implicitMediaRemovals(): List<String> {
    val prior = committed ?: return emptyList()
    val before = prior.rich?.runs?.mapNotNull(DeltaRun::mediaSource).orEmpty()
    if (before.isEmpty()) return emptyList()
    val after = document.runs.mapNotNull(DeltaRun::mediaSource).toSet()
    return before.distinct().mapNotNull { source ->
        val photo = prior.photos.firstOrNull { it.matchesEmbed(source) }
        if (source in after || photo != null && (removals.any { it.id == photo.id } || after.any(photo::matchesEmbed))) null
        else photo?.name ?: tr(R.string.text_attachment)
    }
}

@Composable
internal fun EditorInsertSheet(model: JournalModel, input: WritingSession, old: Moment?, recording: Boolean,
                              close: () -> Unit, details: () -> Unit, openMediaPicker: () -> Unit) {
    var prompts by rememberSaveable { mutableStateOf(false) }
    val dismiss = { if (!recording && !model.busy) close() }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = { it != SheetValue.Hidden || (!recording && !model.busy) })) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (prompts) IconButton({ prompts = false }) { Mark(Glyph.Back, description = tr(R.string.text_back)) }
                Text(tr(if (prompts) R.string.text_writing_prompts else R.string.editor_insert_title),
                    style = MaterialTheme.typography.headlineSmall)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (prompts) {
                    PromptBrowser(model) { prompt -> input.seedPromptHeading(prompt); close() }
                } else {
                    val canPickPrompt = input.prompt == null && old?.promptId == null && input.body.text.isBlank()
                        && input.picks.isEmpty() && input.immichAssets.isEmpty() && old?.photos.isNullOrEmpty()
                    if (canPickPrompt) {
                        TextButton({ prompts = true }, enabled = !recording && !model.busy) { Text(tr(R.string.text_writing_prompts)) }
                    }
                    EditorAttachments(input, old, model, openMediaPicker)
                    HorizontalDivider()
                    TextButton(details, enabled = !recording && !model.busy) { Text(tr(R.string.text_moment_details)) }
                    model.failure?.takeIf { it.operation == Operation.Media }?.let { ErrorPanel(it.message) }
                }
            }
            Button(dismiss, Modifier.fillMaxWidth().padding(vertical = 8.dp),
                enabled = !model.busy && !recording) { Text(tr(R.string.editor_continue_writing)) }
        }
    }
}
