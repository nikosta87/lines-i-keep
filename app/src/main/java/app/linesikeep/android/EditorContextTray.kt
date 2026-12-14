package app.linesikeep.android

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun EditorContextTray(model: JournalModel, input: WritingSession, old: Moment?, enabled: Boolean, availableHeight: Dp, more: () -> Unit) {
    var storedSection by rememberSaveable { mutableStateOf<String?>(null) }
    val section = storedSection?.let(ContextKind::fromStored)
    val snapshot = model.snapshot
    val online = model.server != null && !snapshot.cached
    val baseline = input.committed ?: old
    val tags = remember(baseline, input.additions) {
        val changes = input.additions.filter { it.kind == ContextKind.TAGS }
        (baseline?.tagNames.orEmpty().filterNot { name -> changes.any { it.name == name && it.remove } } +
            changes.filterNot { it.remove }.map { it.name }).distinct()
    }
    val place = input.additions.lastOrNull { it.kind == ContextKind.PLACE }?.let { if (it.remove) "" else it.name } ?: baseline?.place.orEmpty()
    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().heightIn(max = minOf(availableHeight, 172.dp)).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            if (!writerJournalInBar()) WriterJournal(input, snapshot, enabled)
            EntryTimeButton(input, enabled, snapshot)
            if (online) FilterChip(section == ContextKind.PLACE, { storedSection = if (section == ContextKind.PLACE) null else ContextKind.PLACE },
                { Text(place.ifBlank { tr(R.string.text_place) }) }, enabled = enabled)
        }
        if (snapshot.moods.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            snapshot.moods.forEach { mood ->
                FilterChip(input.moodId == mood.id, { input.moodId = mood.id.takeUnless { it == input.moodId } },
                    { Text(mood.label) }, enabled = enabled, leadingIcon = { MoodMark(mood, size = 16) })
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (online) FilterChip(section == ContextKind.TAGS, { storedSection = if (section == ContextKind.TAGS) null else ContextKind.TAGS },
                { Text(tr(R.string.text_tags)) }, enabled = enabled, leadingIcon = { Mark(Glyph.Plus, size = 16) })
            tags.forEach { Text("#$it", style = MaterialTheme.typography.labelMedium) }
            TextButton(more, enabled = enabled) { Text(tr(R.string.editor_more_context)) }
        }
        if (online && section != null) key(section) { EditorContextPicker(input, model, section) }
    }
}


@Composable
internal fun writerJournalInBar() =
    LocalJournalLayout.current.width / androidx.compose.ui.platform.LocalDensity.current.fontScale >= 520.dp

@Composable
internal fun WriterJournal(input: WritingSession, snapshot: Snapshot, enabled: Boolean) {
    val current = snapshot.journals.find { it.id == input.journalId }
    val label = current?.label ?: tr(if (input.journalId == null) R.string.text_choose_journal else R.string.text_archived_journal)
    var choosing by remember { mutableStateOf(false) }
    val keyboardOpen = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val accessibility = androidx.compose.ui.platform.LocalContext.current.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
    var keepKeyboard by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(choosing && keepKeyboard) { choosing = false }
    Box {
        AssistChip(onClick = { keepKeyboard = keyboardOpen && accessibility?.isTouchExplorationEnabled != true; choosing = true }, enabled = enabled && snapshot.journals.isNotEmpty(),
            modifier = Modifier.widthIn(max = 158.dp).semantics { contentDescription = tr(R.string.writer_journal, label) },
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { Mark(Glyph.Down, size = 16) })
        DropdownMenu(choosing, onDismissRequest = { choosing = false },
            properties = androidx.compose.ui.window.PopupProperties(focusable = !keepKeyboard)) {
            snapshot.journals.forEach { journal ->
                DropdownMenuItem(text = { Text(journal.label) },
                    leadingIcon = { JournalIconMark(journal.icon, journal.color, size = 18) },
                    trailingIcon = { if (current == journal) Mark(Glyph.Check, description = tr(R.string.writer_journal, label)) },
                    onClick = {
                        if (enabled) input.journalId = journal.id
                        choosing = false
                    })
            }
        }
    }
}
