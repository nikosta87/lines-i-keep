@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.linesikeep.android

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException

private data class RichLine(val runs: List<DeltaRun>, val block: DeltaRun)

private fun RichDocument.lines(): List<RichLine> {
    val result = mutableListOf<RichLine>()
    val line = mutableListOf<DeltaRun>()
    (runs + DeltaRun("\n", ending)).flatMap(::splitLines).forEach { run ->
        if (run.text == "\n" && run.embed == null) {
            result += RichLine(line.toList(), run)
            line.clear()
        } else line += run
    }
    return result
}

private val RichLine.indent: Int
    get() = ((block.attribute("indent") as? Number)?.toInt() ?: 0).coerceIn(0, 5)

private fun List<RichLine>.prefixes(): List<String> {
    val counters = IntArray(6)
    return map { line ->
        val level = line.indent
        counters.fill(0, level + 1)
        when (line.block.attribute("list")) {
            "ordered" -> {
                val number = ++counters[level]
                val label = when (level % 3) {
                    1 -> buildString {
                        var n = number
                        while (n > 0) { n--; append('a' + n % 26); n /= 26 }
                    }.reversed()
                    2 -> romanListNumber(number)
                    else -> number.toString()
                }
                "$label. "
            }
            "bullet" -> { counters[level] = 0; "• " }
            "checked" -> { counters[level] = 0; "☑ " }
            "unchecked" -> { counters[level] = 0; "☐ " }
            else -> {
                counters.fill(0)
                if (line.block.attribute("blockquote") == true) "│ " else ""
            }
        }
    }
}

private fun romanListNumber(number: Int): String {
    if (number > 3999) return number.toString()
    var remaining = number
    return buildString {
        for ((value, symbol) in romanDigits) {
            while (remaining >= value) { append(symbol); remaining -= value }
        }
    }
}

private val romanDigits = listOf(1000 to "m", 900 to "cm", 500 to "d", 400 to "cd", 100 to "c",
    90 to "xc", 50 to "l", 40 to "xl", 10 to "x", 9 to "ix", 5 to "v", 4 to "iv", 1 to "i")

// These layout-only lines reserve space for the image without changing the stored embed or its cursor offsets.
private const val IMAGE_SPACE = "\uFFFC\n\u200B\n\u200B\n\u200B\n\u200B"
internal val inlineImageStyle = SpanStyle(color = androidx.compose.ui.graphics.Color.Transparent)

internal fun WritingSession.imagePhoto(run: DeltaRun): JournalPhoto? {
    val embed = run.embed ?: return null
    if (!org.json.JSONObject(embed).has("image")) return null
    val source = run.mediaSource() ?: return null
    picks.firstOrNull { pendingPick(it) == source }?.let { return JournalPhoto.local(it) }
    immichAssets.firstOrNull { pendingImmich(it) == source }?.let {
        return it.asAttachment()
    }
    return committed?.photos?.firstOrNull { it.matchesEmbed(source) }
        ?: JournalPhoto(source, tr(R.string.text_image_in_entry), "ready", thumbnail = source)
}

internal data class EditorTask(val offset: Int, val checked: Boolean, val text: String)

internal fun RichDocument.editorTasks(): List<EditorTask> = buildList {
    var offset = 0
    for (line in lines()) {
        val kind = line.block.attribute("list")
        if (kind == "checked" || kind == "unchecked") {
            add(EditorTask(offset, kind == "checked", line.runs.joinToString("") { it.text }.take(80)))
        }
        offset += line.runs.sumOf { it.text.length } + 1
    }
}

// Mark only generated checkbox glyphs so a literal checkbox typed into an ordinary paragraph stays editable.
internal val checklistMarkerStyle = SpanStyle(fontFeatureSettings = "tnum")

private data class DisplayEdit(val start: Int, val end: Int, val label: String)
private data class LineInset(val start: Int, val end: Int, val level: Int)

private fun inlineMediaLabel(run: DeltaRun, session: WritingSession): String {
    val media = org.json.JSONObject(checkNotNull(run.embed))
    val kind = when {
        media.has("image") -> tr(R.string.text_photo)
        media.has("audio") -> tr(R.string.text_audio)
        media.has("video") -> tr(R.string.text_video)
        else -> return "[${embedLabel(run).take(60)}]"
    }
    val source = run.mediaSource()
    val name = source?.let {
        session.picks.firstOrNull { pendingPick(it) == source }?.name
            ?: session.immichAssets.firstOrNull { pendingImmich(it) == source }?.title
            ?: session.committed?.photos?.firstOrNull { it.matchesEmbed(source) }?.name
    }?.replace('\n', ' ')?.replace('\r', ' ')?.trim().orEmpty()
    val brief = if (name.length > 40) name.take(37).trimEnd() + "…" else name
    return if (brief.isEmpty() || brief.equals(kind, ignoreCase = true)) "[$kind]" else "[$kind · $brief]"
}


fun editorFormatting(session: WritingSession, accent: androidx.compose.ui.graphics.Color) = OutputTransformation {
    val document = session.document
    val text = document.text
    if (text != asCharSequence().toString()) return@OutputTransformation
    val lines = document.lines()
    val labels = lines.prefixes()
    val edits = mutableListOf<DisplayEdit>()
    val insets = mutableListOf<LineInset>()
    val mediaRanges = mutableListOf<IntRange>()
    val imageCharacters = mutableListOf<Int>()
    val taskMarkers = mutableListOf<Int>()
    var offset = 0
    var displayed = 0
    lines.forEachIndexed { index, line ->
        val start = offset
        val displayStart = displayed
        val prefix = labels[index]
        if (prefix.isNotEmpty()) {
            if (line.block.attribute("list") in setOf("checked", "unchecked")) taskMarkers += displayed
            edits += DisplayEdit(start, start, prefix)
            displayed += prefix.length
        }
        for (run in line.runs) {
            val end = offset + run.text.length
            if (run.embed == null) {
                if (run.attrs != null) addStyle(run.span(accent), offset, end)
                displayed += run.text.length
            } else if (org.json.JSONObject(run.embed).has("image") && run.mediaSource() != null) {
                val before = if (displayed > displayStart) "\n" else ""
                val after = if (end < text.length && text[end] != '\n') "\n" else ""
                imageCharacters += displayed + before.length
                val placeholder = before + IMAGE_SPACE + after
                edits += DisplayEdit(offset, end, placeholder)
                displayed += placeholder.length
            } else {
                val label = inlineMediaLabel(run, session)
                edits += DisplayEdit(offset, end, label)
                mediaRanges += displayed until displayed + label.length
                displayed += label.length
            }
            offset = end
        }
        if (offset > start) {
            if (line.block.attribute("list") == "checked") {
                addStyle(SpanStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough), start, offset)
            }
            val header = (line.block.attribute("header") as? Number)?.toInt()
            if (header != null) {
                addStyle(SpanStyle(fontSize = when (header) { 1 -> 28.sp; 2 -> 24.sp; else -> 20.sp },
                    fontWeight = FontWeight.SemiBold), start, offset)
            } else if (line.block.attribute("blockquote") == true) {
                addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, offset)
            }
        }
        if (line.indent > 0 && displayStart < displayed) insets += LineInset(displayStart, displayed, line.indent)
        offset++
        displayed++
    }
    // Applying from the end keeps source offsets valid, including embeds at the start of a list item.
    for (edit in edits.asReversed()) replace(edit.start, edit.end, edit.label)
    for ((start, end, level) in insets) {
        val inset = (level * 14).sp
        addStyle(ParagraphStyle(textIndent = TextIndent(firstLine = inset, restLine = inset)), start, end)
    }
    val mediaStyle = SpanStyle(color = accent, background = accent.copy(alpha = .10f), fontWeight = FontWeight.Medium)
    for (at in taskMarkers) addStyle(checklistMarkerStyle, at, at + 1)
    for (at in imageCharacters) {
        addStyle(inlineImageStyle, at, at + IMAGE_SPACE.length)
    }
    for (range in mediaRanges) addStyle(mediaStyle, range.first, range.last + 1)
}

@Composable
fun RichEntry(moment: Moment, model: JournalModel, showPhoto: (JournalPhoto) -> Unit) {
    val rich = moment.rich
    val colors = MaterialTheme.colorScheme
    val linkColor = LocalJournalAccent.current.fill
    val type = MaterialTheme.typography
    if (rich == null) {
        if (moment.body.isNotBlank()) SelectionContainer { Text(moment.body, style = type.journalProse) }
        return
    }
    if (rich.runs.isEmpty()) return
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val lines = remember(rich) { rich.lines() }
            val labels = remember(lines) { lines.prefixes() }
            lines.forEachIndexed { index, line ->
                val header = (line.block.attribute("header") as? Number)?.toInt()
                val textStyle = when (header) { 1 -> type.headlineMedium; 2 -> type.headlineSmall; 3 -> type.titleLarge.copy(fontFamily = journalSerif); else -> type.journalProse }
                val quote = line.block.attribute("blockquote") == true
                val alignment = when (line.block.attribute("align")) {
                    "center" -> TextAlign.Center
                    "right" -> TextAlign.End
                    "justify" -> TextAlign.Justify
                    else -> TextAlign.Start
                }
                val prefix = labels[index]
                val indent = line.indent
                var hasPrefix = false
                val parts = mutableListOf<List<DeltaRun>>()
                val textRuns = mutableListOf<DeltaRun>()
                line.runs.forEach { run ->
                    if (run.embed == null) {
                        textRuns += run
                    } else {
                        if (textRuns.isNotEmpty()) {
                            parts += textRuns.toList()
                            textRuns.clear()
                        }
                        parts += listOf(run)
                    }
                }
                if (textRuns.isNotEmpty()) parts += textRuns.toList()
                if (parts.isEmpty() && prefix.isNotEmpty()) parts.add(emptyList())
                parts.forEach { part ->
                    val embed = part.singleOrNull()?.takeIf { it.embed != null }
                    if (embed == null) {
                        val headerPrefix = if (hasPrefix) "" else prefix
                        hasPrefix = true
                        val text = buildAnnotatedString {
                            append(headerPrefix)
                            part.forEach { run ->
                                val span = run.span(linkColor)
                                val link = webLink(run.attribute("link") as? String)
                                if (link == null) withStyle(span) { append(run.text) }
                                else withLink(LinkAnnotation.Url(link, TextLinkStyles(style = span))) { append(run.text) }
                            }
                        }
                        Text(text,
                            Modifier.fillMaxWidth().padding(start = (indent * 14).dp)
                                .then(if (header != null) Modifier.semantics { heading() } else Modifier),
                            style = if (quote) textStyle.copy(fontStyle = FontStyle.Italic) else textStyle, textAlign = alignment)
                    } else {
                        val media = moment.embeddedPhoto(embed)
                        if (media == null) Text(embedLabel(embed), style = type.bodyMedium, color = colors.onSurfaceVariant)
                        else PhotoTile(media, model, Modifier.fillMaxWidth().height(200.dp)) { showPhoto(media) }
                    }
                }
                if (line.runs.isEmpty()) Spacer(Modifier.height(10.dp))
            }
        }
    }
}

internal fun Moment.embeddedPhoto(run: DeltaRun): JournalPhoto? {
    val source = run.mediaSource() ?: return null
    photos.find { it.matchesEmbed(source) }?.let { return it }
    val embed = org.json.JSONObject(checkNotNull(run.embed))
    val kind = listOf("image", "video", "audio").firstOrNull(embed::has) ?: return null
    val image = kind == "image"
    val name = tr(if (image) R.string.text_image_in_entry else R.string.text_media_attachment)
    return JournalPhoto(source, name, "ready", source, source, image = image, mediaKind = kind)
}

private fun embedLabel(run: DeltaRun): String {
    val embed = run.embed?.let { org.json.JSONObject(it) } ?: return tr(R.string.text_attachment)
    return when {
        embed.has("video") -> tr(R.string.text_video)
        embed.has("audio") -> tr(R.string.text_audio)
        embed.has("formula") -> embed.optString("formula", tr(R.string.text_formula))
        embed.has("divider") -> "────────"
        else -> tr(R.string.text_attachment)
    }
}


@Composable
fun PhotoTile(photo: JournalPhoto, model: JournalModel, modifier: Modifier = Modifier, open: (() -> Unit)? = null) {
    val shape = MaterialTheme.shapes.medium
    val content: @Composable () -> Unit = {
        if (photo.mediaKind == "video" && photo.thumbnail != null && photo.thumbnail != photo.original) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                PhotoImage(model, photo.thumbnail, null, null, photo.name, Modifier.fillMaxSize(), allowOriginal = false)
                Surface(shape = MaterialTheme.shapes.large, color = androidx.compose.ui.graphics.Color.Black.copy(alpha = .7f)) {
                    Text("▶", Modifier.padding(horizontal = 10.dp, vertical = 3.dp).semantics { contentDescription = tr(R.string.text_video) }, color = androidx.compose.ui.graphics.Color.White)
                }
            }
        } else if (!photo.image) Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
            Text((if (photo.pending) tr(R.string.text_processing) else "▶  ") + photo.name, maxLines = 3, overflow = TextOverflow.Ellipsis)
        } else PhotoImage(model, photo.thumbnail, photo.original, photo.local, photo.name,
            Modifier.fillMaxSize(), status = photo.status, allowOriginal = true, galleryId = photo.id, mediaId = photo.id.takeUnless { it == photo.immichId })
    }
    if (open == null) Surface(modifier, shape, color = MaterialTheme.colorScheme.surfaceContainer) { content() }
    else Surface(onClick = open, modifier = modifier, shape = shape, color = MaterialTheme.colorScheme.surfaceContainer) { content() }
}

@Composable
fun PhotoImage(
    model: JournalModel, thumbnail: String?, original: String?, local: PickedPhoto?, name: String,
    modifier: Modifier = Modifier, status: String = "ready", allowOriginal: Boolean = true, mediaId: String? = null, galleryId: String? = null,
) {
    val bitmap by produceState<Bitmap?>(null, model.server, thumbnail, original, local, status, mediaId, model.snapshot.cached, allowOriginal) {
        value = null
        value = model.loadPhoto(listOfNotNull(thumbnail, original.takeIf { allowOriginal }), local, mediaId, status, 340)
    }
    val colors = MaterialTheme.colorScheme
    val image = bitmap
    if (image != null) {
        Image(image.asImageBitmap(), contentDescription = name, modifier = modifier.gallerySource(galleryId, image),
            contentScale = ContentScale.Crop)
    } else {
        Box(modifier.background(colors.surfaceContainer), contentAlignment = Alignment.Center) {
            Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Mark(Glyph.Photo, size = 24, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Text(when (status.lowercase()) {
                    "failed", "error" -> tr(R.string.text_processing_failed)
                    "pending", "processing", "queued" -> tr(R.string.text_processing_178)
                    else -> name
                }, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

internal suspend fun JournalModel.loadPhoto(
    urls: List<String>, local: PickedPhoto?, mediaId: String?, status: String, side: Int,
): Bitmap? {
    suspend fun attempt(url: String?): Bitmap? = try {
        image(url, local, side)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    if (local != null) return attempt(null)
    for (url in urls.distinct()) attempt(url)?.let { return it }
    if (mediaId == null || server == null || snapshot.cached || status == "failed" ||
        runCatching { java.util.UUID.fromString(mediaId) }.isFailure) return null
    val signed = try {
        (api("/media/$mediaId/sign") as? org.json.JSONObject)?.textOrNull("signed_url")
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    return signed?.let { attempt(it) }
}

internal fun visualMediaPickerType(formats: MediaFormats?) = when {
    formats?.videos?.isEmpty() == true -> ActivityResultContracts.PickVisualMedia.ImageOnly
    formats?.images?.isEmpty() == true -> ActivityResultContracts.PickVisualMedia.VideoOnly
    else -> ActivityResultContracts.PickVisualMedia.ImageAndVideo
}

@Composable
internal fun rememberVisualMediaPicker(remaining: Int, formats: MediaFormats?, picked: (List<android.net.Uri>) -> Unit): () -> Unit {
    val single = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { picked(listOf(it)) }
    }
    val contract = remember(remaining) { ActivityResultContracts.PickMultipleVisualMedia(remaining.coerceAtLeast(2)) }
    val multiple = rememberLauncherForActivityResult(contract, picked)
    return {
        val request = PickVisualMediaRequest(visualMediaPickerType(formats))
        if (remaining == 1) single.launch(request) else if (remaining > 1) multiple.launch(request)
    }
}

internal enum class MediaSource { Device, Immich, Both }

internal fun JournalModel.mediaSources(session: WritingSession): MediaSource? {
    val device = session.picks.size < 10 && snapshot.mediaFormats?.permitsVisualMedia != false
    val immich = server != null && !snapshot.cached && immichStatus?.connected != false && session.immichAssets.size < 100
    return when {
        device && immich -> MediaSource.Both
        device -> MediaSource.Device
        immich -> MediaSource.Immich
        else -> null
    }
}

@Composable
fun EditorAttachments(session: WritingSession, old: Moment?, model: JournalModel, openMediaPicker: () -> Unit) {
    val busy = model.busy
    var removing by remember { mutableStateOf<JournalPhoto?>(null) }
    var preview by rememberSaveable { mutableStateOf<String?>(null) }
    val placed = session.document.runs.mapNotNull(DeltaRun::mediaSource).toSet()
    fun insertAction(photo: JournalPhoto, source: String, kind: String): (() -> Unit)? =
        if (session.original.checkIn || kind !in setOf("image", "audio", "video") || source in placed || placed.any(photo::matchesEmbed)) null else { { session.insertMedia(kind, source) } }
    val known = (session.committed ?: old)?.photos.orEmpty()
        .filter { photo -> session.removals.none { it.id == photo.id } }
    Text(tr(R.string.editor_media_section), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    AssistChip(openMediaPicker, { Text(tr(R.string.media_photos_and_videos)) },
        enabled = !busy && !model.recordingVoice && model.mediaSources(session) != null, leadingIcon = { Mark(Glyph.Photo, size = 19) })
    Text(tr(R.string.media_local_size_policy, ATTACHMENT_LIMIT_MIB), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    model.snapshot.mediaFormats?.let { formats ->
        var showFormats by rememberSaveable { mutableStateOf(false) }
        TextButton({ showFormats = true }) { Text(tr(R.string.media_formats_title)) }
        if (showFormats) AlertDialog(onDismissRequest = { showFormats = false }, title = { Text(tr(R.string.media_formats_title)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
                listOf(R.string.text_photo to formats.images, R.string.text_video to formats.videos, R.string.text_audio to formats.audio)
                    .forEach { (label, extensions) ->
                        Text(tr(R.string.media_format_group, tr(label), extensions.sorted().joinToString(", ").ifEmpty { tr(R.string.media_format_none) }))
                    }
            } }, confirmButton = { TextButton({ showFormats = false }) { Text(tr(R.string.text_close)) } })
    }
    if (!session.original.checkIn) CaptureActions(model, enabled = !busy && session.picks.size < 10)
    val type = MaterialTheme.typography
    Row {
        if (session.canUndo) TextButton(session::undo, enabled = !busy) { Text(tr(R.string.editor_undo)) }
        if (session.canRedo) TextButton(session::redo, enabled = !busy) { Text(tr(R.string.editor_redo)) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(JournalLayout.RowGap), verticalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
        known.forEach { photo ->
            EditorPhoto(photo, model, busy, { preview = photo.id }, { removing = photo }, insertAction(photo, photo.id, photo.mediaKind))
        }
        session.picks.forEach { pick ->
            val photo = JournalPhoto.local(pick)
            EditorPhoto(photo, model, busy || pick.id == session.pendingPost?.pickId, { preview = photo.id }, { session.unpickPhoto(pick) }, insertAction(photo, pendingPick(pick), photo.mediaKind))
        }
        session.immichAssets.forEach { assets ->
            val photo = assets.asAttachment()
            EditorPhoto(photo, model, busy, { preview = photo.id }, {
                session.unpickImmich(assets)
            }, insertAction(photo, pendingImmich(assets), assets.mediaKind))
        }
    }
    if (session.removals.isNotEmpty()) {
        Text(tr(R.string.text_selected_photos_will_be_removed_when_you_save), style = type.bodySmall)
    }
    if (preview != null) {
        val photos = known + session.picks.map(JournalPhoto::local) + session.immichAssets.map { it.asAttachment() }
        photos.firstOrNull { it.id == preview }?.let { selected ->
            PhotoViewer(selected, photos, model) { preview = null }
        }
    }
    removing?.let { photo ->
        AlertDialog(
            onDismissRequest = { removing = null }, title = { Text(tr(R.string.text_remove_photo_from_entry)) },
            text = { Text(photo.name) },
            confirmButton = { Button({ session.removeAttachment(photo); removing = null }) { Text(tr(R.string.text_remove)) } },
            dismissButton = { TextButton({ removing = null }) { Text(tr(R.string.text_cancel)) } },
        )
    }
}

@Composable
private fun EditorPhoto(photo: JournalPhoto, model: JournalModel, busy: Boolean, open: () -> Unit, remove: () -> Unit, insert: (() -> Unit)?) {
    Column(Modifier.width(108.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PhotoTile(photo, model, Modifier.fillMaxWidth().height(92.dp), open = open)
        if (insert != null) TextButton(insert, enabled = !busy) { Text(tr(R.string.editor_place_in_text)) }
        TextButton(remove, enabled = !busy) { Text(tr(R.string.text_remove)) }
    }
}
