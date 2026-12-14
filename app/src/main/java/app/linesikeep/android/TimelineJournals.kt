package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal data class TimelineJournals(val selected: String? = null, val hidden: Set<String> = emptySet()) {
    fun includes(id: String?) = id !in hidden && (selected == null || selected == id)

    fun includesDraft(draft: EntryDraft): Boolean {
        val originalId = draft.savedMoment?.journalId
        return originalId !in hidden && includes(draft.journalId ?: originalId)
    }

    fun withHidden(ids: Set<String>) = copy(selected = selected?.takeUnless { it in ids }, hidden = ids)
}

@Composable
internal fun JournalSwitcher(journals: List<Journal>, selection: TimelineJournals, select: (String?) -> Unit) {
    val visible = remember(journals, selection.hidden) { journals.filterNot { it.id in selection.hidden } }
    val scroll = rememberLazyListState()
    LaunchedEffect(selection.selected, visible) {
        val index = visible.indexOfFirst { it.id == selection.selected } + 1
        val layout = scroll.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null || item.offset < 0 || item.offset + item.size > layout.viewportEndOffset) {
            scroll.scrollToItem(index)
        }
    }
    val surface = MaterialTheme.colorScheme.surface
    LazyRow(state = scroll, horizontalArrangement = Arrangement.spacedBy(JournalLayout.RowGap),
        modifier = Modifier.drawWithContent {
            drawContent()
            val edge = JournalLayout.CardPadding.toPx()
            if (scroll.canScrollBackward) drawRect(Brush.horizontalGradient(listOf(surface, Color.Transparent), endX = edge))
            if (scroll.canScrollForward) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, surface), startX = size.width - edge))
        }) {
        item {
            FilterChip(selected = selection.selected == null, onClick = { select(null) },
                label = { Text(tr(R.string.timeline_all)) })
        }
        items(visible, key = { it.id }) { journal ->
            val selected = journal.id == selection.selected
            FilterChip(selected, onClick = { select(if (selected) null else journal.id) },
                label = { Text(journal.label, Modifier.widthIn(max = 160.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { JournalIconMark(journal.icon, journal.color, size = 17) })
        }
    }
}

@Composable
internal fun TimelineVisibilityDialog(model: JournalModel, close: () -> Unit, create: () -> Unit) {
    val journals = model.snapshot.journals
    val hidden = model.timelineJournals.hidden
    AlertDialog(onDismissRequest = close, title = { Text(tr(R.string.timeline_visibility)) },
        text = {
            LazyColumn {
                item {
                    Text(tr(R.string.timeline_visibility_hint), style = MaterialTheme.typography.bodyMedium)
                    if (model.server != null) TextButton({ close(); model.refresh() }, enabled = !model.busy) {
                        Mark(Glyph.Refresh, size = 18)
                        Spacer(Modifier.width(6.dp))
                        Text(tr(R.string.text_refresh))
                    }
                    TextButton({ model.hideFromTimeline(emptySet()) }, enabled = hidden.isNotEmpty()) {
                        Text(tr(R.string.timeline_show_all))
                    }
                }
                items(journals, key = { it.id }) { journal ->
                    val shown = journal.id !in hidden
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .toggleable(shown, role = Role.Switch) { show ->
                            if (!show && (model.overlay as? Overlay.Read)?.moment?.journalId == journal.id) model.overlay = null
                            model.hideFromTimeline(if (show) hidden - journal.id else hidden + journal.id)
                        }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        JournalIconMark(journal.icon, journal.color, size = 20)
                        Text(journal.label, Modifier.weight(1f))
                        Switch(shown, onCheckedChange = null)
                    }
                }
                if (!model.snapshot.cached) item {
                    TextButton(onClick = create, enabled = !model.busy) {
                        Mark(Glyph.Plus, size = 18)
                        Spacer(Modifier.width(6.dp))
                        Text(tr(R.string.text_new_journal))
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(tr(R.string.settings_done)) } })
}
