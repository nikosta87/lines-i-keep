package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal data class TrashUndo(val item: TrashedMoment, val tab: Tab)

internal fun Moment.trashLabel(day: String, localTime: String?, fallback: String): String {
    if (title.isNotBlank()) return "$title · $day"
    val line = sequenceOf(body, note).flatMap { it.lineSequence() }
        .map { it.replace(EMBED_MARKER.toString(), "").trim() }
        .firstOrNull { it.isNotBlank() } ?: fallback
    val heading = if (line.codePointCount(0, line.length) <= 48) line
        else line.substring(0, line.offsetByCodePoints(0, 48)).trimEnd() + "…"
    return listOfNotNull(heading, day, localTime).joinToString(" · ")
}

@Composable
private fun Moment.trashLabel(model: JournalModel): String {
    val day = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(appLocale()))
    val summary = if (title.isBlank()) momentSummary(this, model.snapshot, showDate = false, model) else null
    return trashLabel(day, summary?.localTime, summary?.title.orEmpty())
}

@Composable
internal fun TrashConfirmation(
    model: JournalModel, moment: Moment, permanent: Boolean, close: () -> Unit, confirm: () -> Unit,
) {
    val dismiss = { if (!model.busy) { close(); model.clearFailure() } }
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(tr(if (permanent) R.string.trash_delete_title else R.string.trash_move_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                model.failure?.takeIf { it.operation == Operation.Delete }?.let { ErrorPanel(it.message) }
                Text(moment.trashLabel(model), style = MaterialTheme.typography.titleMedium)
                Text(tr(if (permanent) R.string.trash_delete_info else R.string.trash_move_info))
            }
        },
        confirmButton = {
            Button(confirm, enabled = !model.busy, colors = if (permanent) ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError,
            ) else ButtonDefaults.buttonColors()) {
                Text(tr(if (permanent) R.string.trash_delete else R.string.trash_move))
            }
        },
        dismissButton = { TextButton(dismiss, enabled = !model.busy) { Text(tr(R.string.text_cancel)) } },
    )
}

@Composable
internal fun TrashPage(model: JournalModel) {
    val revision by LocalTrashChanges.revision.collectAsState()
    var retry by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf<List<TrashedMoment>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(revision, retry) {
        failed = false
        try { entries = model.loadTrash() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { entries = null; failed = true }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(tr(R.string.trash_info), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        model.failure?.takeIf { it.operation == Operation.Delete }?.let { item { ErrorPanel(it.message) } }
        when {
            failed -> item { ErrorPanel(tr(R.string.trash_load_error), tr(R.string.text_try_again), { retry++ }) }
            entries == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            entries.isNullOrEmpty() -> item { Text(tr(R.string.trash_empty), style = MaterialTheme.typography.titleMedium) }
            else -> items(entries.orEmpty(), key = { it.id }) { item ->
                var deleting by remember { mutableStateOf(false) }
                val moment = item.moment
                val label = moment.trashLabel(model)
                val journal = model.snapshot.journals.find { it.id == moment.journalId }?.name
                TrashCard(label, journal, moment.photos.size, !model.busy,
                    restore = { model.restoreTrash(item) }, delete = { model.clearFailure(); deleting = true })
                if (deleting) TrashConfirmation(model, moment, permanent = true,
                    close = { deleting = false }, confirm = { model.purgeTrash(item) })
            }
        }
    }
}

@Composable
private fun TrashCard(
    label: String, journal: String?, count: Int, enabled: Boolean, restore: () -> Unit, delete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(journal, tr(R.string.trash_files, count)).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                val description = tr(R.string.trash_restore_label, label)
                FilledTonalButton(restore, Modifier.weight(1f, fill = false).semantics { contentDescription = description },
                    enabled = enabled) { Text(tr(R.string.text_restore)) }
                IconButton(delete, enabled = enabled) {
                    Mark(Glyph.Delete, description = tr(R.string.trash_delete_label, label))
                }
            }
        }
    }
}
