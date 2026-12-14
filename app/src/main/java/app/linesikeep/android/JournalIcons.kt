package app.linesikeep.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Journiv skips a null icon on update. An empty string explicitly removes the symbol. */
internal fun JSONObject.putJournalIconChange(original: String?, selected: String?) {
    if (original.orEmpty() != selected.orEmpty()) put("icon", selected.orEmpty())
}

private val journalHex = Regex("#[0-9a-fA-F]{6}")

@Composable
internal fun JournalIconMark(value: String?, color: String?, size: Int = 20) {
    val tint = remember(color) {
        color?.takeIf(journalHex::matches)?.let { Color((0xff000000L or it.drop(1).toLong(16)).toInt()) }
    } ?: MaterialTheme.colorScheme.primary
    val icon = JournalIcon.resolve(value)
    if (icon == null) {
        Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
            Spacer(Modifier.size((size / 2).dp).background(tint, CircleShape))
        }
    } else {
        Icon(painterResource(icon.drawable), null, Modifier.size(size.dp), tint)
    }
}

@Composable
internal fun JournalIconField(value: String?, color: String?, enabled: Boolean, choose: (String?) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val icon = JournalIcon.resolve(value)
    val current = when {
        icon != null -> tr(icon.label)
        value.isNullOrBlank() -> tr(R.string.journal_icon_none)
        else -> tr(R.string.journal_icon_current)
    }
    OutlinedButton(onClick = { open = true }, enabled = enabled) {
        JournalIconMark(value, color)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(tr(R.string.journal_icon_pick))
            Text(current, style = MaterialTheme.typography.labelSmall)
        }
    }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(tr(R.string.journal_icon_pick)) },
        text = {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(48.dp),
                modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp).selectableGroup(),
            ) {
                JournalIcon.byTheme.forEach { (theme, options) ->
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(tr(theme.title), Modifier.padding(vertical = 8.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleSmall)
                    }
                    items(options, key = { it.key }) { option ->
                        val label = tr(option.label)
                        val selected = option == icon
                        val shape = MaterialTheme.shapes.medium
                        Box(
                            Modifier.height(48.dp).clip(shape)
                                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                .selectable(selected, enabled = enabled, role = Role.RadioButton) {
                                    choose(option.key)
                                    open = false
                                }.semantics { contentDescription = label },
                            contentAlignment = Alignment.Center,
                        ) { JournalIconMark(option.key, color, size = 24) }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(tr(R.string.text_cancel)) } },
        confirmButton = {
            TextButton(onClick = { choose(null); open = false }, enabled = enabled) {
                Text(tr(R.string.journal_icon_none))
            }
        },
    )
}
