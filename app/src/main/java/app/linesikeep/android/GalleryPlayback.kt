package app.linesikeep.android

import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitCancellation
import java.util.UUID

internal fun galleryItems(selected: JournalPhoto, media: List<JournalPhoto>): List<JournalPhoto> =
    (media + selected).filter { it.mediaKind != "audio" && (it.image || it.mediaKind == "video" || it.id == selected.id) }
        .distinctBy { it.id }

/** Stored media get a fresh account-authorized URL. Unsaved Immich assets only have their signed proxy URL. */
internal fun resolvePlaybackAddress(photo: JournalPhoto, host: String, sign: (String) -> String): String? {
    val stored = photo.id != photo.immichId && runCatching { UUID.fromString(photo.id).toString() == photo.id.lowercase() }.getOrDefault(false)
    val raw = if (stored) sign(photo.id) else photo.original ?: return null
    return signedPhotoAddress(host, raw)
}

private fun playbackTime(millis: Int): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

@Composable
internal fun MediaPlayerView(photo: JournalPhoto, model: JournalModel, modifier: Modifier, active: Boolean = true) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var position by rememberSaveable(photo.id) { mutableIntStateOf(0) }
    var play by rememberSaveable(photo.id) { mutableStateOf(true) }
    var player by remember(photo.id) { mutableStateOf<VideoView?>(null) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!foreground) player?.let {
                if (it.currentPosition > 0) position = it.currentPosition
                it.pause()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    if (!active) return
    val activity = LocalActivity.current
    var retry by remember(photo) { mutableIntStateOf(0) }
    key(photo, model.server, retry) {
        var source by remember { mutableStateOf<Uri?>(null) }
        var error by remember { mutableStateOf(false) }
        var prepared by remember { mutableStateOf(false) }
        var duration by remember { mutableIntStateOf(0) }
        var aspect by remember { mutableFloatStateOf(16f / 9f) }
        var seeking by remember { mutableStateOf<Float?>(null) }
        LaunchedEffect(Unit) {
            try {
                val lease = model.playback.acquire(photo)
                try {
                    source = lease.source.await()
                    awaitCancellation()
                } finally {
                    lease.release(activity?.isChangingConfigurations == true)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
        }
        if (foreground) {
            LaunchedEffect(prepared, play) {
                while (prepared && play) {
                    player?.let { position = it.currentPosition.coerceAtLeast(0) }
                    delay(500)
                }
            }
            Column(modifier.background(Color.Black), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    if (error) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (photo.id == photo.immichId) {
                                Text(tr(R.string.gallery_immich_preview_unavailable), Modifier.padding(12.dp), color = Color.White)
                            } else {
                                Text(tr(R.string.text_could_not_play_media), color = Color.White)
                                FilledTonalButton({ retry++ }) { Text(tr(R.string.text_try_again)) }
                            }
                        }
                    } else {
                        source?.let { uri ->
                            AndroidView(
                                modifier = Modifier.aspectRatio(aspect),
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        player = this
                                        setOnPreparedListener { media ->
                                            if (player !== this) return@setOnPreparedListener
                                            prepared = true
                                            duration = media.duration.coerceAtLeast(0)
                                            if (media.videoWidth > 0 && media.videoHeight > 0) aspect = media.videoWidth.toFloat() / media.videoHeight
                                            if (position > 0) seekTo(position)
                                            if (play && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
                                        }
                                        setOnCompletionListener {
                                            play = false
                                            position = 0
                                            seekTo(0)
                                        }
                                        setOnErrorListener { _, _, _ -> error = true; true }
                                        setVideoURI(uri)
                                    }
                                },
                                onReset = null,
                                onRelease = { view ->
                                    if (prepared && view.currentPosition > 0) position = view.currentPosition
                                    view.setOnPreparedListener(null)
                                    view.setOnCompletionListener(null)
                                    view.setOnErrorListener(null)
                                    view.stopPlayback()
                                    prepared = false
                                    if (player === view) player = null
                                },
                            )
                        }
                        if (!prepared) CircularProgressIndicator(color = Color.White)
                    }
                }
                if (prepared && !error) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton({
                            play = !play
                            if (play) player?.start() else player?.pause()
                        }) { Text(tr(if (play) R.string.gallery_pause else R.string.gallery_play)) }
                        Spacer(Modifier.width(10.dp))
                        val label = tr(R.string.gallery_seek)
                        Slider(
                            value = seeking ?: position.toFloat().coerceIn(0f, duration.toFloat()),
                            onValueChange = { seeking = it },
                            modifier = Modifier.weight(1f).semantics { contentDescription = label },
                            enabled = duration > 0,
                            valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                            onValueChangeFinished = {
                                seeking?.toInt()?.let { position = it; player?.seekTo(it) }
                                seeking = null
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(playbackTime(seeking?.toInt() ?: position) + " / " + playbackTime(duration),
                            style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                }
            }
        }
    }
}
