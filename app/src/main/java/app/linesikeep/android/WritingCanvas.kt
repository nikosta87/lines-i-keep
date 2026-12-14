@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.linesikeep.android

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.input.key.*
import android.view.KeyEvent as AndroidKey
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.pluralStringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.dp

@Composable
internal fun WritingCanvas(model: JournalModel, input: WritingSession, prompt: String?, enabled: Boolean, insertOpen: Boolean,
                           requestWritingFocus: Boolean, focusHandled: () -> Unit,
                           onInsert: () -> Unit, openMediaPicker: (MediaSource) -> Unit, onDetails: () -> Unit, onSave: () -> Unit, onMedia: (List<Uri>, () -> Unit) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    // The transfer holds the keyboard's temporary read grant. Keep it until the private copy completes.
    val activeTransfers = remember { mutableSetOf<TransferableContent>() }
    val bodyFocus = remember { FocusRequester() }
    var editLink by rememberSaveable { mutableStateOf(false) }
    val titleFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var editingBody by remember { mutableStateOf(false) }
    var editingTitle by remember { mutableStateOf(false) }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val typing = editingBody && imeVisible
    // A media undo writes the recovery file asynchronously. Disabling the field would drop IME focus.
    val keepInputConnection = editingBody && !insertOpen && model.operation == Operation.Media
    val pauseEdits = remember { InputTransformation { revertAllChanges() } }
    val sources = model.mediaSources(input)
    var choosingSource by remember(input, input.body.selection, input.title.selection, imeVisible, sources) { mutableStateOf(false) }
    var restoreAfterInsert by rememberSaveable { mutableStateOf(false) }
    var restoreTitle by rememberSaveable { mutableStateOf(false) }
    var restoreIme by rememberSaveable { mutableStateOf(false) }
    var resumeLinkKeyboard by rememberSaveable { mutableStateOf(false) }
    var restoreAfterLink by rememberSaveable { mutableStateOf(false) }
    fun browse(source: MediaSource) {
        choosingSource = false
        restoreAfterInsert = true
        restoreTitle = editingTitle
        restoreIme = imeVisible
        keyboard?.hide()
        openMediaPicker(source)
    }
    fun openLink() {
        resumeLinkKeyboard = imeVisible
        editLink = true
    }
    LaunchedEffect(requestWritingFocus, enabled) {
        if (requestWritingFocus && enabled && !insertOpen && !editLink) {
            bodyFocus.requestFocus()
            withFrameNanos { }
            keyboard?.show()
            focusHandled()
        }
    }
    LaunchedEffect(editLink) {
        if (!editLink && restoreAfterLink) {
            restoreAfterLink = false
            withFrameNanos { }
            bodyFocus.requestFocus()
            if (resumeLinkKeyboard) keyboard?.show()
        }
    }
    LaunchedEffect(insertOpen, enabled) {
        if (enabled && !insertOpen && restoreAfterInsert) {
            restoreAfterInsert = false
            withFrameNanos { }
            (if (restoreTitle) titleFocus else bodyFocus).requestFocus()
            if (restoreIme) keyboard?.show() else keyboard?.hide()
        }
    }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val accent = LocalJournalAccent.current.fill
    val formattedOutput = remember(input, accent) { editorFormatting(input, accent) }
    val fieldColors = TextFieldDefaults.colors(
        focusedContainerColor = colors.surface,
        unfocusedContainerColor = colors.surface,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
    )
    val titleLabel = tr(R.string.text_title_optional)
    val bodyLabel = tr(R.string.text_your_entry)
    Box(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .onPreviewKeyEvent { event ->
                if (!enabled || event.type != KeyEventType.KeyDown || event.isAltPressed) return@onPreviewKeyEvent false
                val key = event.nativeKeyEvent.keyCode
                val command = event.isCtrlPressed || event.isMetaPressed
                if (command && key == AndroidKey.KEYCODE_S && !event.isShiftPressed) {
                    onSave()
                    return@onPreviewKeyEvent true
                }
                if (!editingBody) return@onPreviewKeyEvent false
                if (key == AndroidKey.KEYCODE_TAB && !command) {
                    val range = input.body.selection
                    if (!input.document.selectedParagraphFormats(range.min, range.max).all { it.attribute("list") != null }) {
                        return@onPreviewKeyEvent false
                    }
                    input.indent(if (event.isShiftPressed) -1 else 1)
                    return@onPreviewKeyEvent true
                }
                if (!command) return@onPreviewKeyEvent false
                when {
                    key == AndroidKey.KEYCODE_Z && event.isShiftPressed -> input.redo()
                    key == AndroidKey.KEYCODE_Z -> input.undo()
                    key == AndroidKey.KEYCODE_Y -> input.redo()
                    event.isShiftPressed -> return@onPreviewKeyEvent false
                    key == AndroidKey.KEYCODE_B -> input.inline("bold")
                    key == AndroidKey.KEYCODE_I -> input.inline("italic")
                    key == AndroidKey.KEYCODE_U -> input.inline("underline")
                    key == AndroidKey.KEYCODE_K -> openLink()
                    else -> return@onPreviewKeyEvent false
                }
                true
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = JournalLayout.WritingWidth).fillMaxSize()) {
            if (!typing) {
                if (prompt != null) {
                    Text(prompt, Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = type.titleMedium, color = colors.primary)
                }
                TextField(
                    state = input.title,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp).focusRequester(titleFocus)
                        .onFocusChanged { editingTitle = it.isFocused }.semantics { contentDescription = titleLabel },
                    placeholder = { Text(titleLabel, style = type.headlineSmall) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = type.headlineSmall,
                    enabled = enabled,
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    onKeyboardAction = { bodyFocus.requestFocus() },
                )
                HorizontalDivider()
            }
            val scroll = rememberScrollState()
            var getLayout by remember { mutableStateOf<(() -> TextLayoutResult?)?>(null) }
            Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 22.dp, vertical = 8.dp).clipToBounds()) {
                if (input.body.text.isEmpty()) Text(bodyLabel, style = type.journalProse, color = colors.onSurfaceVariant)
                BasicTextField(
                    state = input.body,
                    modifier = Modifier.fillMaxSize().focusRequester(bodyFocus)
                        .appendTextContextMenuComponents {
                            if (enabled && !input.body.selection.collapsed) {
                                separator()
                                item("linesikeep.bold", tr(R.string.text_bold)) { input.inline("bold"); close() }
                                item("linesikeep.italic", tr(R.string.text_italic)) { input.inline("italic"); close() }
                                item("linesikeep.link", tr(R.string.editor_link_action)) { close(); openLink() }
                            }
                        }
                        .contentReceiver { transfer ->
                            if (!enabled) return@contentReceiver transfer
                            val accepted = mutableListOf<Uri>()
                            val remaining = transfer.consume { item ->
                                val uri = item.uri ?: return@consume false
                                if (uri.scheme != ContentResolver.SCHEME_CONTENT) return@consume false
                                val type = try {
                                    resolver.getType(uri)?.substringBefore('/')
                                } catch (_: RuntimeException) {
                                    // A stale or inaccessible provider item can still carry a plain-text fallback.
                                    null
                                }
                                if (type != "image" && type != "video" && type != "audio") return@consume false
                                accepted += uri
                                true
                            }
                            if (accepted.isNotEmpty()) {
                                activeTransfers += transfer
                                onMedia(accepted) { activeTransfers.remove(transfer) }
                            }
                            remaining
                        }
                        .onFocusChanged { editingBody = it.isFocused }
                        .semantics { contentDescription = bodyLabel },
                    inputTransformation = if (enabled) input.transform else pauseEdits,
                    outputTransformation = formattedOutput,
                    enabled = enabled || keepInputConnection,
                    textStyle = type.journalProse.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(accent),
                    scrollState = scroll,
                    onTextLayout = { getLayout = it },
                )
                val layout = getLayout?.invoke()
                EditorImageLayer(input, model, layout, scroll)
                EditorTaskTargets(input, layout, scroll, enabled)
            }
            if (!imeVisible) {
                val body = input.body.text
                val words by produceState(0, body) {
                    delay(240)
                    value = withContext(Dispatchers.Default) { countEntryWords(body) }
                }
                if (words > 0) {
                    val count = pluralStringResource(R.plurals.editor_word_count, words, words)
                    val minutes = (words + 100) / 200
                    Text(if (minutes > 0) tr(R.string.editor_read_time, count, minutes) else count,
                        Modifier.align(Alignment.End).padding(end = 6.dp), style = type.labelSmall,
                        color = colors.onSurfaceVariant)
                }
            }
            if (choosingSource) {
                MediaSourceBar(enabled, choose = ::browse, close = { choosingSource = false })
            } else FormattingToolbar(input, enabled, editingTitle, focusBody = { bodyFocus.requestFocus() },
                onInsert = {
                    restoreAfterInsert = true
                    restoreTitle = editingTitle
                    restoreIme = imeVisible
                    onInsert()
                }, onLink = ::openLink, onDetails = onDetails,
                onPickVisualMedia = {
                    if (imeVisible && sources == MediaSource.Both) choosingSource = true
                    else if (sources != null) browse(sources)
                }, canPickVisualMedia = sources != null,
                audio = { CaptureActions(model, enabled && input.picks.size < 10, compactAudio = true) })
        }
    }
    if (editLink) EditorLinkDialog(input) {
        restoreAfterLink = true
        editLink = false
    }

}

@Composable
private fun EditorTaskTargets(session: WritingSession, layout: TextLayoutResult?, scroll: ScrollState, enabled: Boolean) {
    if (layout == null) return
    val markers = remember(layout) { layout.layoutInput.text.spanStyles.filter { it.item == checklistMarkerStyle } }
    if (markers.isEmpty()) return
    val tasks = remember(session.document) { session.document.editorTasks() }
    if (tasks.size != markers.size) return
    val density = LocalDensity.current
    val fallback = tr(R.string.editor_checklist)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        for ((index, marker) in markers.withIndex()) {
            val rect = layout.getBoundingBox(marker.start)
            val top = rect.top.roundToInt()
            val viewport = constraints.maxHeight
            val visible by remember(scroll, rect, viewport) {
                derivedStateOf { top - scroll.value < viewport && top + rect.height > scroll.value }
            }
            if (!visible) continue
            val task = tasks[index]
            Box(Modifier.offset { IntOffset(rect.left.roundToInt(), top - scroll.value) }
                .size(with(density) { rect.width.toDp() + 4.dp }, with(density) { rect.height.toDp() })
                .toggleable(task.checked, enabled = enabled, role = Role.Checkbox) { session.toggleChecklistItem(task.offset) }
                .semantics { contentDescription = task.text.ifBlank { fallback } })
        }
    }
}

/** Match the shaped text's actual line geometry so wrapping, IME resizing and scrolling move images with the prose. */
@Composable
private fun EditorImageLayer(session: WritingSession, model: JournalModel, layout: TextLayoutResult?, scroll: ScrollState) {
    if (layout == null) return
    val positions = remember(layout) { layout.layoutInput.text.spanStyles.filter { it.item == inlineImageStyle } }
    if (positions.isEmpty()) return
    val photos = remember(session.document, session.picks, session.immichAssets, session.committed) {
        session.document.runs.mapNotNull(session::imagePhoto)
    }
    if (photos.size != positions.size) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val viewport = constraints.maxHeight
        positions.forEachIndexed { index, marker ->
            val line = layout.getLineForOffset(marker.start)
            val top = layout.getLineTop(line).roundToInt()
            val lastLine = layout.getLineForOffset(marker.end - 1)
            val height = (layout.getLineBottom(lastLine) - layout.getLineTop(line)).roundToInt().coerceAtLeast(1)
            val visible by remember(scroll, top, height, viewport) {
                derivedStateOf { top - scroll.value < viewport && top + height > scroll.value }
            }
            if (visible) {
                val photo = photos[index]
                key(index, photo.id) {
                    PhotoImage(model, photo.thumbnail, photo.original, photo.local, photo.name,
                        Modifier.fillMaxWidth().offset { IntOffset(0, top - scroll.value) }
                            .requiredHeight(with(density) { height.toDp() }).padding(vertical = 2.dp)
                            .clip(MaterialTheme.shapes.small), status = photo.status,
                        mediaId = photo.id.takeUnless { photo.immichId == it })
                }
            }
        }
    }
}

private fun countEntryWords(text: CharSequence): Int {
    var words = 0
    var inWord = false
    for (char in text) {
        if (char == EMBED_MARKER) continue
        val part = !char.isWhitespace()
        if (part && !inWord) words++
        inWord = part
    }
    return words
}
