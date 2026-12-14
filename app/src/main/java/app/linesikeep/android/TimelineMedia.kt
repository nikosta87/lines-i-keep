package app.linesikeep.android

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

@Composable
internal fun TimelineMedia(moment: Moment, model: JournalModel, enabled: Boolean) {
    var selected by rememberSaveable(moment.id) { mutableStateOf<String?>(null) }
    var chooseAudio by rememberSaveable(moment.id) { mutableStateOf(false) }
    val videos = moment.photos.filter { it.mediaKind == "video" }
    val audio = moment.photos.filter { it.mediaKind == "audio" }
    val playableVideos = videos.filter { !model.snapshot.cached || it.local != null }
    val playableAudio = audio.filter { !model.snapshot.cached || it.local != null }
    if (videos.isNotEmpty()) {
        AssistChip(onClick = { selected = playableVideos.first().id }, enabled = enabled && playableVideos.isNotEmpty(),
            label = { Text(pluralStringResource(R.plurals.timeline_videos, videos.size, videos.size)) },
            leadingIcon = { ToolIcon(R.drawable.ic_media_play) })
    }
    if (audio.isNotEmpty()) {
        AssistChip(onClick = { if (playableAudio.size == 1) selected = playableAudio.first().id else chooseAudio = true }, enabled = enabled && playableAudio.isNotEmpty(),
            label = { Text(pluralStringResource(R.plurals.timeline_audio, audio.size, audio.size)) },
            leadingIcon = { ToolIcon(R.drawable.ic_search_mic) })
    }
    if (chooseAudio) {
        Dialog({ chooseAudio = false }) {
            Surface(shape = MaterialTheme.shapes.large) {
                LazyColumn(contentPadding = PaddingValues(12.dp)) {
                    items(playableAudio.size) { index ->
                        val file = playableAudio[index]
                        TextButton({ chooseAudio = false; selected = file.id }) {
                            Text(tr(R.string.timeline_track, index + 1, file.name))
                        }
                    }
                }
            }
        }
    }
    moment.photos.firstOrNull { it.id == selected }?.let {
        PhotoViewer(it, moment.photos, model) { selected = null }
    }
}
