package app.linesikeep.android

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.roundToInt
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

// Only visible thumbnails belong to the current workspace. Avoid keeping an activity or a second bitmap cache.
internal class GallerySource(val thumbnail: Bitmap, var rect: Rect = Rect.Zero)
internal val LocalGallerySources = staticCompositionLocalOf { mutableMapOf<String, GallerySource>() }

internal fun Modifier.gallerySource(id: String?, bitmap: Bitmap): Modifier = if (id == null) this else composed {
    val sources = LocalGallerySources.current
    val source = remember(bitmap) { GallerySource(bitmap) }
    DisposableEffect(id, source, sources) {
        sources[id] = source
        onDispose { if (sources[id] === source) sources.remove(id) }
    }
    onGloballyPositioned { source.rect = it.boundsInWindow() }
}

@Composable
private fun TransitionImage(source: GallerySource, viewport: Rect, fraction: Float) {
    val image = source.thumbnail
    val size = androidx.compose.ui.geometry.Size(image.width.toFloat(), image.height.toFloat())
    val scale = minOf(viewport.width / size.width, viewport.height / size.height)
    val fit = Rect(viewport.center - Offset(size.width, size.height) * (scale / 2), size * scale)
    val frame = lerp(source.rect, fit, fraction)
    with(LocalDensity.current) {
        Image(image.asImageBitmap(), null, Modifier
            .offset { IntOffset(frame.left.roundToInt(), frame.top.roundToInt()) }
            .requiredSize(frame.width.toDp(), frame.height.toDp())
            .alpha(((1f - fraction) * 5).coerceIn(0f, 1f)),
            contentScale = ContentScale.Crop)
    }
}

@Composable
internal fun PhotoViewer(
    selected: JournalPhoto, media: List<JournalPhoto>, model: JournalModel,
    openMoment: ((JournalPhoto) -> Unit)? = null, close: () -> Unit,
) {
    if (selected.mediaKind == "audio") {
        AlertDialog(onDismissRequest = close, title = { Text(selected.name) },
            text = { MediaPlayerView(selected, model, Modifier.fillMaxWidth().height(192.dp)) },
            dismissButton = { if (openMoment != null) TextButton({ openMoment(selected) }) { Text(tr(R.string.text_open_moment)) } },
            confirmButton = { TextButton(close) { Text(tr(R.string.text_close)) } })
        return
    }
    val photos = remember(media, selected) { galleryItems(selected, media) }
    val sources = LocalGallerySources.current
    var closing by remember(selected.id) { mutableStateOf(false) }
    val dismiss = { closing = true }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val pager = rememberPagerState(initialPage = photos.indexOfFirst { it.id == selected.id }) { photos.size }
        val scope = rememberCoroutineScope()
        val page = pager.currentPage.coerceIn(photos.indices)
        val current = photos[page]
        val source = sources[current.id]?.takeUnless { it.rect.isEmpty }
        val progress = remember { Animatable(0f) }
        var viewport by remember { mutableStateOf(Rect.Zero) }
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window) {
            window?.setDimAmount(0f)
            window?.setWindowAnimations(0)
        }
        LaunchedEffect(closing) {
            if (closing) {
                progress.animateTo(0f, tween(200))
                close()
            } else progress.animateTo(1f, tween(270))
        }
        val fraction = progress.value
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = fraction))) {
            Column(Modifier.fillMaxSize().alpha(if (source == null) fraction else ((fraction - .8f) * 5).coerceIn(0f, 1f))
                .windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(dismiss) { Mark(Glyph.Close, description = tr(R.string.text_close), color = Color.White) }
                    Text(current.name, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium)
                }
                if (openMoment != null) OutlinedButton(
                    { openMoment(current) }, Modifier.align(Alignment.CenterHorizontally),
                ) { Text(tr(R.string.text_open_moment), color = Color.White) }
                HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f).onGloballyPositioned { viewport = it.boundsInWindow() }, key = { photos[it].id }) { index ->
                    val photo = photos[index]
                    if (photo.mediaKind == "video") {
                        MediaPlayerView(photo, model, Modifier.fillMaxSize(), active = index == pager.settledPage)
                    } else GalleryImage(photo, model, active = index == page)
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically) {
                    if (page > 0) IconButton({ scope.launch { pager.animateScrollToPage(page - 1) } }) {
                        Mark(Glyph.Forward, modifier = Modifier.rotate(180f), description = tr(R.string.gallery_previous), color = Color.White)
                    } else Spacer(Modifier.size(48.dp))
                    Text(tr(R.string.gallery_position, page + 1, photos.size),
                        Modifier.padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        color = Color.White, style = MaterialTheme.typography.labelLarge)
                    if (page < photos.lastIndex) IconButton({ scope.launch { pager.animateScrollToPage(page + 1) } }) {
                        Mark(Glyph.Forward, description = tr(R.string.gallery_next), color = Color.White)
                    } else Spacer(Modifier.size(48.dp))
                }
            }
            if (source != null && !viewport.isEmpty && fraction < 1f) TransitionImage(source, viewport, fraction)
        }
    }
}

@Composable
private fun GalleryImage(photo: JournalPhoto, model: JournalModel, active: Boolean) {
    var retry by remember(photo) { mutableIntStateOf(0) }
    var finished by remember(photo, retry, model.server, model.snapshot.cached) { mutableStateOf(false) }
    val bitmap by produceState<Bitmap?>(null, photo, retry, model.server, model.snapshot.cached) {
        value = null
        value = model.loadPhoto(listOfNotNull(photo.original, photo.thumbnail), photo.local, photo.id.takeUnless { it == photo.immichId }, photo.status, 2048)
        finished = true
    }
    Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        val image = bitmap
        when {
            image != null -> ZoomPhoto(image, photo.name, active)
            !finished -> CircularProgressIndicator(color = Color.White)
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr(if (photo.pending) R.string.text_processing_178 else R.string.gallery_unavailable), color = Color.White)
                FilledTonalButton({ retry++ }) { Text(tr(R.string.text_try_again)) }
            }
        }
    }
}

// Limit panning to the displayed image bounds, including the letterboxing from ContentScale.Fit.
internal fun galleryPanLimit(view: Int, pixels: Int, fit: Float, zoom: Float): Float =
    ((pixels * fit * zoom - view) / 2f).coerceAtLeast(0f)

@Composable
private fun ZoomPhoto(bitmap: Bitmap, name: String, active: Boolean) {
    var zoom by remember(bitmap) { mutableFloatStateOf(1f) }
    var pan by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun transform(newZoom: Float, newPan: Offset) {
        zoom = newZoom.coerceIn(1f, 4f)
        val fit = minOf(size.width.toFloat() / bitmap.width, size.height.toFloat() / bitmap.height)
        val x = galleryPanLimit(size.width, bitmap.width, fit, zoom)
        val y = galleryPanLimit(size.height, bitmap.height, fit, zoom)
        pan = Offset(newPan.x.coerceIn(-x, x), newPan.y.coerceIn(-y, y))
    }
    fun toggle(at: Offset = Offset(size.width / 2f, size.height / 2f)) {
        if (zoom > 1f) transform(1f, Offset.Zero)
        else transform(2f, Offset(size.width / 2f, size.height / 2f) - at)
    }
    LaunchedEffect(active) { if (!active) transform(1f, Offset.Zero) }
    val gesture = rememberTransformableState { centroid, factor, delta, _ ->
        val next = (zoom * factor).coerceIn(1f, 4f)
        val ratio = next / zoom
        val focus = centroid - Offset(size.width / 2f, size.height / 2f)
        transform(next, pan * ratio + focus * (1f - ratio) + delta)
    }
    Box(Modifier.fillMaxSize().onSizeChanged { size = it; transform(zoom, pan) }) {
        Box(Modifier.fillMaxSize().clipToBounds().transformable(state = gesture, canPan = { zoom > 1f })
            .pointerInput(bitmap, size) { detectTapGestures(onDoubleTap = { toggle(it) }) }) {
            Image(bitmap.asImageBitmap(), name, Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                translationX = pan.x
                translationY = pan.y
            }, contentScale = ContentScale.Fit)
        }
        FilledTonalButton({ toggle() }, Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
            Text(tr(if (zoom > 1f) R.string.gallery_fit else R.string.gallery_zoom))
        }
    }
}
