package app.linesikeep.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

internal enum class TimelineView(val key: String, val label: Int) {
    Compact("compact", R.string.type_compact),
    Large("large", R.string.type_large),
    TextOnly("text", R.string.timeline_text_only);

    companion object {
        fun fromPreference(value: String?) = entries.firstOrNull { it.key == value } ?: Compact
    }
}

@Composable
internal fun TimelineViewMenu() {
    val current = LocalReadingPrefs.current.timelineView
    val store = LocalContext.current.readingStore()
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton({ expanded = true }, Modifier.semantics { stateDescription = tr(current.label) },
            contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(tr(R.string.timeline_view))
            Mark(Glyph.Down, size = 16)
        }
        DropdownMenu(expanded, { expanded = false }) {
            TimelineView.entries.forEach { option ->
                DropdownMenuItem(text = { Text(tr(option.label)) }, onClick = {
                    expanded = false
                    store.edit { putString("timeline_view", option.key) }
                }, modifier = Modifier.semantics { selected = current == option }, trailingIcon = {
                    if (current == option) Mark(Glyph.Check, size = 18)
                })
            }
        }
    }
}

internal val Moment.attachmentCount: Int get() = maxOf(mediaCount, photos.size)

@Composable
internal fun AttachmentCount(moment: Moment) {
    val count = moment.attachmentCount
    if (count > 0) Text(pluralStringResource(R.plurals.timeline_attachments, count, count),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun TimelineThumbnails(moment: Moment, model: JournalModel) {
    val photos = moment.photos.filter { it.image }
    if (photos.isEmpty()) {
        if (moment.mediaCount > moment.photos.size) Box(Modifier.padding(start = 16.dp, bottom = 8.dp)) {
            AttachmentCount(moment)
        }
        return
    }
    val previews = photos.take(4)
    val more = photos.size - previews.size
    Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).widthIn(max = 304.dp).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        previews.forEachIndexed { index, photo ->
            key(photo.id) {
                Box(Modifier.weight(1f).aspectRatio(1f).clip(MaterialTheme.shapes.small)) {
                    PhotoImage(model, photo.thumbnail, photo.original, photo.local, photo.name, Modifier.fillMaxSize(),
                        status = photo.status, mediaId = photo.id, allowOriginal = photo.thumbnail == null)
                    if (more > 0 && index == previews.lastIndex) {
                        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .62f)), contentAlignment = Alignment.Center) {
                            Text("+$more", style = MaterialTheme.typography.labelLarge, color = Color.White)
                        }
                    }
                }
            }
        }
        // Keep a single thumbnail the same size as one in a full row.
        repeat(4 - previews.size) { Spacer(Modifier.weight(1f)) }
    }
}
