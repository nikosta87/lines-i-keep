package app.linesikeep.android

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.net.URLEncoder
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

internal data class LibraryMediaItem(val photo: JournalPhoto, val momentId: String, val date: LocalDate) {
    companion object {
        fun parse(row: JSONObject): LibraryMediaItem {
            val kind = row.getString("media_type").lowercase()
            val photo = JournalPhoto(id = row.recordId, name = row.textOrNull("alt_text").orEmpty(),
                status = row.getString("upload_status"), thumbnail = row.textOrNull("signed_thumbnail_url"),
                original = row.textOrNull("signed_url"), image = kind == "image", mediaKind = kind)
            return LibraryMediaItem(photo, row.getString("moment_id"), LocalDate.parse(row.getString("logged_date_tz")))
        }
    }
}

internal fun mediaMonths(items: List<LibraryMediaItem>): Map<YearMonth, List<LibraryMediaItem>> =
    items.groupBy { YearMonth.from(it.date) }.toSortedMap(reverseOrder())

internal fun mediaLibraryPath(journalId: String?, cursor: String?) = buildString {
    append("/media?limit=60")
    if (journalId != null) append("&journal_id=").append(URLEncoder.encode(journalId, Charsets.UTF_8.name()))
    if (cursor != null) append(cursor)
}

internal data class LibraryMediaPage(val items: List<LibraryMediaItem> = emptyList(), val next: String? = null,
                                     private val visited: Set<String> = emptySet()) {
    fun withResponse(response: JSONObject, cursor: String?): LibraryMediaPage {
        val rows = response.getJSONArray("items").objects()
        val batch = rows.map(LibraryMediaItem::parse)
        val seen = if (cursor == null) emptySet() else visited + cursor
        val joined = if (cursor == null) batch else items + batch
        val id = response.textOrNull("next_cursor_id")
        val last = rows.lastOrNull()
        // Some Journiv versions return the local calendar day at midnight in the cursor.
        // The sort key is the owning moment's actual UTC instant and the media ID.
        val next = if (id != null && last != null && last.recordId == id && !last.isNull("logged_at_utc")) {
            val utc = URLEncoder.encode(last.getString("logged_at_utc"), Charsets.UTF_8.name())
            "&cursor_logged_at_utc=$utc&cursor_id=${URLEncoder.encode(id, Charsets.UTF_8.name())}"
        } else response.momentCursor()
        return LibraryMediaPage(joined.distinctBy { it.photo.id }, next?.takeUnless { it in seen }, seen)
    }
}

internal class MediaLibraryScope(val journalId: String?) {
    var page by mutableStateOf<LibraryMediaPage?>(null)
        private set
    val items get() = page?.items.orEmpty()
    val next get() = page?.next
    val loaded get() = page != null
    var scrollIndex = 0
    var scrollOffset = 0
    // Keep at most one renewal per item during browsing. A manual refresh clears failures.
    val renewedThumbnails = mutableMapOf<String, String?>()

    fun accept(response: JSONObject, cursor: String?) {
        val result = (page ?: LibraryMediaPage()).withResponse(response, cursor)
        if (cursor == null) renewedThumbnails.clear()
        page = result
    }
}

internal class MediaLibraryState {
    var scope by mutableStateOf(MediaLibraryScope(null))
    var journals by mutableStateOf<List<Journal>?>(null)
    var repair by mutableStateOf<MediaRepairDialog?>(null)
}

// The grid starts with a status slot. Later months have an inline divider.
// Keep the previous title until the divider itself has scrolled out of view.
internal fun mediaMonthAt(groups: Map<YearMonth, List<LibraryMediaItem>>, firstVisible: Int): YearMonth? {
    var index = 0
    var visible: YearMonth? = null
    for ((month, items) in groups) {
        if (visible != null && firstVisible <= index) break
        visible = month
        index += 1 + items.size
    }
    return visible
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaBar(
    month: YearMonth?, journals: List<Journal>, selected: String?, cached: Boolean,
    refreshing: Boolean, busy: Boolean, back: () -> Unit, select: (String?) -> Unit,
    refresh: () -> Unit, repair: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val all = tr(R.string.home_all_journals)
    val journalName = if (selected == null) all
        else journals.firstOrNull { it.id == selected }?.name ?: tr(R.string.media_grid_missing_journal)
    val title = month?.format(DateTimeFormatter.ofPattern("LLLL yyyy", appLocale())) ?: tr(R.string.text_media)
    TopAppBar(
        navigationIcon = { IconButton(back) { Mark(Glyph.Back, description = tr(R.string.text_back)) } },
        title = {
            Box {
                Column(Modifier.heightIn(min = JournalLayout.MinTouch)
                    .clickable(enabled = !cached, role = Role.Button) { menu = true },
                    verticalArrangement = Arrangement.Center) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(journalName, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Mark(Glyph.Down, size = 16, color = MaterialTheme.colorScheme.primary)
                    }
                }
                DropdownMenu(menu, { menu = false }, Modifier.heightIn(max = 360.dp)) {
                    fun choose(id: String?) {
                        menu = false
                        if (id != selected) select(id)
                    }
                    DropdownMenuItem(text = { Text(all) }, onClick = { choose(null) },
                        trailingIcon = { if (selected == null) Mark(Glyph.Check, size = 16) })
                    journals.forEach { journal ->
                        DropdownMenuItem(text = { Text(journal.name) }, onClick = { choose(journal.id) },
                            trailingIcon = { if (selected == journal.id) Mark(Glyph.Check, size = 16) })
                    }
                }
            }
        },
        actions = {
            IconButton(refresh, enabled = !refreshing && !cached) {
                Mark(Glyph.Refresh, description = tr(R.string.text_refresh))
            }
            val label = tr(R.string.media_repair_title)
            ActionHint(label) {
                IconButton(repair, enabled = !cached && !busy) { Mark(Glyph.Repair, description = label) }
            }
        },
        expandedHeight = JournalLayout.BarHeight,
    )
}

@Composable
internal fun MediaLibraryGrid(model: JournalModel, back: () -> Unit) {
    val library = model.mediaLibrary
    val current = library.scope
    var catalogAttempt by remember { mutableIntStateOf(0) }
    var catalogFailed by remember { mutableStateOf(false) }
    LaunchedEffect(library, catalogAttempt, model.snapshot.cached) {
        if (model.snapshot.cached || catalogAttempt == 0 && library.journals != null) return@LaunchedEffect
        catalogFailed = false
        try {
            library.journals = model.api("/journals/?include_archived=true").rows()
                .map { Journal(it.recordId, it.getString("title")) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { catalogFailed = true }
    }
    key(current) {
        val grid = rememberLazyGridState(current.scrollIndex, current.scrollOffset)
        DisposableEffect(grid) {
            onDispose {
                current.scrollIndex = grid.firstVisibleItemIndex
                current.scrollOffset = grid.firstVisibleItemScrollOffset
            }
        }
        var attempt by remember { mutableIntStateOf(0) }
        var cursor by remember { mutableStateOf<String?>(null) }
        var loading by remember { mutableStateOf(!current.loaded) }
        var failed by remember { mutableStateOf(false) }
        var viewGeneration by remember { mutableIntStateOf(0) }
        var viewing by rememberSaveable { mutableStateOf<String?>(null) }
        val cached = model.snapshot.cached
        LaunchedEffect(current, attempt, cached) {
            if (cached) { loading = false; return@LaunchedEffect }
            if (attempt == 0 && current.loaded) return@LaunchedEffect
            failed = false
            loading = true
            try {
                val result = model.api(mediaLibraryPath(current.journalId, cursor)) as JSONObject
                current.accept(result, cursor)
                if (cursor == null) viewGeneration++
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { loading = false }
        }
        val groups = remember(current.items) { mediaMonths(current.items) }
        val displayItems = remember(groups) { groups.values.flatten() }
        val journals = library.journals ?: model.snapshot.journals
        val visibleMonth by remember(groups, grid) {
            derivedStateOf { mediaMonthAt(groups, grid.firstVisibleItemIndex) }
        }
        Column(Modifier.fillMaxSize().semantics { paneTitle = tr(R.string.text_media) }) {
            MediaBar(visibleMonth, journals, current.journalId, cached, loading, model.busy, back,
                select = { library.scope = MediaLibraryScope(it) },
                refresh = { cursor = null; attempt++; catalogAttempt++ },
                repair = { library.repair = MediaRepairDialog.Options })
            LazyVerticalGrid(GridCells.Adaptive(104.dp), state = grid, modifier = Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                contentPadding = LocalJournalLayout.current.pagePadding(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        if (catalogFailed) ErrorPanel(tr(R.string.media_grid_catalog_error), tr(R.string.text_try_again), { catalogAttempt++ })
                        RequestStatus(model)
                        if (cached) Text(tr(R.string.media_grid_offline))
                    }
                }
                groups.forEach { (month, media) ->
                    if (month != groups.keys.first()) item(key = "month-$month", span = { GridItemSpan(maxLineSpan) }) {
                        Text(month.format(DateTimeFormatter.ofPattern("LLLL yyyy", appLocale())), Modifier.padding(top = 12.dp)
                            .semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    }
                    items(media, key = { it.photo.id }) { item ->
                        MediaGridTile(model, current, item, viewGeneration, !cached) {
                            if (item.photo.mediaKind in setOf("image", "video", "audio")) viewing = item.photo.id
                            else model.libraryAction { model.readRemote(item.momentId) }
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    when {
                        cached -> Unit
                        loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        failed -> ErrorPanel(tr(R.string.media_grid_error), tr(R.string.text_try_again), { attempt++ })
                        current.next != null -> OutlinedButton({ cursor = current.next; attempt++ }, Modifier.fillMaxWidth()) { Text(tr(R.string.text_load_more)) }
                        current.items.isEmpty() -> EmptyCard(tr(if (current.journalId == null) R.string.media_grid_empty else R.string.media_grid_empty_journal))
                    }
                }
            }
        }
        val media = remember(displayItems, appLocale()) { displayItems.map { it.photo.copy(name = mediaLabel(it)) } }
        MediaRepair(model, library, current.journalId) { cursor = null; attempt++ }
        media.firstOrNull { it.id == viewing }?.let { selected ->
            PhotoViewer(selected, media, model, openMoment = { photo ->
                viewing = null
                displayItems.firstOrNull { it.photo.id == photo.id }?.let { record -> model.libraryAction { model.readRemote(record.momentId) } }
            }) { viewing = null }
        }
    }
}

private fun mediaTypeLabel(photo: JournalPhoto): String = tr(when (photo.mediaKind) {
    "video" -> R.string.media_grid_video
    "audio" -> R.string.media_grid_audio
    "image" -> R.string.text_photo
    else -> R.string.text_media_attachment
})

private fun mediaLabel(item: LibraryMediaItem): String = item.photo.name.ifBlank {
    tr(R.string.media_grid_date_label, mediaTypeLabel(item.photo),
        item.date.format(DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(appLocale())))
}

private suspend fun gridThumbnail(model: JournalModel, scope: MediaLibraryScope, photo: JournalPhoto): Bitmap? {
    suspend fun download(url: String?): Bitmap? = try { url?.let { model.image(it, null, 340) } }
        catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    val original = photo.thumbnail ?: return null
    if (scope.renewedThumbnails.containsKey(photo.id)) return download(scope.renewedThumbnails[photo.id])
    download(original)?.let { return it }
    val refreshed = try {
        val item = JSONObject().put("id", photo.id).put("variant", "thumbnail")
        model.api("/media/batch-sign", "POST", JSONObject().put("items", JSONArray().put(item))).rows("results")
            .firstOrNull { it.recordId == photo.id && it.optString("variant") == "thumbnail" }?.textOrNull("signed_url")
    } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    val bitmap = download(refreshed)
    scope.renewedThumbnails[photo.id] = refreshed.takeIf { bitmap != null }
    return bitmap
}

@Composable
private fun MediaGridTile(model: JournalModel, scope: MediaLibraryScope, item: LibraryMediaItem, generation: Int,
                          online: Boolean, open: () -> Unit) {
    val photo = item.photo
    val label = mediaLabel(item)
    val loadable = online && photo.mediaKind != "audio" && photo.thumbnail != null
    var finished by remember(photo, generation, online) { mutableStateOf(!loadable) }
    val bitmap by produceState<Bitmap?>(null, photo, generation, online) {
        value = null
        if (loadable) value = gridThumbnail(model, scope, photo)
        finished = true
    }
    val image = bitmap
    Surface(onClick = open, enabled = online && !model.busy, shape = MaterialTheme.shapes.medium,
        modifier = Modifier.aspectRatio(1f).semantics { contentDescription = label },
        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Box(contentAlignment = Alignment.Center) {
            when {
                image != null -> Image(image.asImageBitmap(), null, Modifier.fillMaxSize().gallerySource(photo.id, image), contentScale = ContentScale.Crop)
                !finished -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                photo.mediaKind == "audio" -> Icon(painterResource(R.drawable.ic_journal_music), null, Modifier.size(32.dp))
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Mark(Glyph.Photo)
                    Text(tr(R.string.media_grid_no_preview), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (photo.mediaKind == "video" || photo.mediaKind == "audio") {
                Text(mediaTypeLabel(photo), Modifier.align(Alignment.BottomStart).padding(5.dp)
                    .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small).padding(horizontal = 5.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
