@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.linesikeep.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun MediaSourceBar(enabled: Boolean, choose: (MediaSource) -> Unit, close: () -> Unit) {
    Column {
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Mark(Glyph.Close, description = tr(R.string.text_cancel)) }
            FilledTonalButton({ choose(MediaSource.Device) }, Modifier.weight(1f), enabled = enabled,
                contentPadding = PaddingValues(horizontal = 6.dp)) { Text(tr(R.string.picker_device)) }
            FilledTonalButton({ choose(MediaSource.Immich) }, Modifier.weight(1f), enabled = enabled,
                contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Immich") }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun FormattingToolbar(session: WritingSession, enabled: Boolean, editingTitle: Boolean, focusBody: () -> Unit,
                              onInsert: () -> Unit, onLink: () -> Unit, onPickVisualMedia: () -> Unit, canPickVisualMedia: Boolean,
                              onDetails: () -> Unit, audio: @Composable () -> Unit) {
    val selection = session.body.selection
    val document = session.document
    val blocks = remember(document, selection) { document.selectedParagraphFormats(selection.min, selection.max) }
    val checklist = blocks.isNotEmpty() && blocks.all { it.attribute("list") in setOf("checked", "unchecked") }
    val list = blocks.isNotEmpty() && blocks.all { it.attribute("list") != null }
    var help by rememberSaveable { mutableStateOf(false) }

    val context = if (editingTitle) ToolContext.Plain else toolContext(session.linkAddress() != null,
        !selection.collapsed, checklist, list, blocks.isNotEmpty() && blocks.all { it.attribute("header") != null })
    val tools = remember(session, context) { contextualFormats(session.formats.order, context) }
    val scroll = rememberScrollState()
    LaunchedEffect(context) { scroll.scrollTo(0) }
    fun edit(action: () -> Unit) { focusBody(); action() }
    val colors = MaterialTheme.colorScheme
    Column {
        HorizontalDivider(color = colors.outlineVariant)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(scroll).padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                tools.forEachIndexed { index, tool ->
                    if (index == 2 && context != ToolContext.Plain) {
                        if (context == ToolContext.Link) {
                            ToolbarKey(tr(R.string.text_remove_link), enabled, action = { edit { session.link("", "") } }) {
                                ToolIcon(R.drawable.ic_editor_unlink)
                            }
                        }
                        if (context == ToolContext.Checklist) {
                            val checked = blocks.all { it.attribute("list") == "checked" }
                            ToolbarKey(tr(if (checked) R.string.editor_uncheck_item else R.string.editor_check_item), enabled, checked,
                                { edit(session::toggleChecklist) }) { Mark(Glyph.Check, size = 20) }
                        }
                        if (context == ToolContext.List || context == ToolContext.Checklist) {
                            ToolbarKey(tr(R.string.editor_outdent), enabled && blocks.any { ((it.attribute("indent") as? Number)?.toInt() ?: 0) > 0 },
                                action = { edit { session.indent(-1) } }) { ToolIcon(R.drawable.ic_editor_outdent) }
                            ToolbarKey(tr(R.string.editor_indent), enabled && blocks.any { ((it.attribute("indent") as? Number)?.toInt() ?: 0) < 5 },
                                action = { edit { session.indent(1) } }) { ToolIcon(R.drawable.ic_editor_indent) }
                        }
                    }
                    if (index == (if (context == ToolContext.Plain) 3 else 6)) {
                        ToolbarKey(tr(R.string.media_photos_and_videos), enabled && canPickVisualMedia,
                            action = onPickVisualMedia) { Mark(Glyph.Photo, size = 20) }
                    }
                    if (index == 6) {
                        audio()
                        ToolbarKey(tr(R.string.text_moment_details), enabled, action = onDetails) { MoodMark(3, size = 20) }
                        ToolbarKey(tr(R.string.editor_insert), enabled, action = onInsert) { Mark(Glyph.Plus, size = 20) }
                        ToolDivider()
                    }
                    key(tool) {
                        when (tool) {
                            FormatTool.Bold -> InlineTool(session, "bold", "B", R.string.text_bold, enabled, focusBody)
                            FormatTool.Italic -> InlineTool(session, "italic", "I", R.string.text_italic, enabled, focusBody)
                            FormatTool.Underline -> InlineTool(session, "underline", "U", R.string.text_underline, enabled, focusBody)
                            FormatTool.Strike -> InlineTool(session, "strike", "S", R.string.text_strikethrough, enabled, focusBody)
                            FormatTool.Link -> ToolbarKey(tr(if (session.linkAddress() == null) R.string.text_insert_link else R.string.editor_edit_link),
                                enabled, action = onLink) { ToolIcon(R.drawable.ic_editor_link) }
                            FormatTool.Heading1, FormatTool.Heading2, FormatTool.Heading3 -> {
                                val level = when (tool) {
                                    FormatTool.Heading1 -> 1
                                    FormatTool.Heading2 -> 2
                                    else -> 3
                                }
                                ToolbarKey(tr(R.string.editor_heading_level, level), enabled, blocks.all { it.attribute("header") == level },
                                    { edit { session.block("header", level) } }) {
                                    Text("H$level", style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(10.sp, 14.sp))
                                }
                            }
                            FormatTool.Checklist -> {
                                ToolbarKey(tr(R.string.editor_checklist), enabled, checklist,
                                    { edit { session.block("list", "unchecked") } }) { ToolIcon(R.drawable.ic_editor_checklist) }
                            }
                            FormatTool.Quote -> ToolbarKey(tr(R.string.text_quote), enabled, blocks.all { it.attribute("blockquote") == true },
                                { edit { session.block("blockquote", true) } }) { ToolIcon(R.drawable.ic_editor_quote) }
                            FormatTool.Paragraph -> ToolbarKey(tr(R.string.editor_plain), enabled, blocks.all { it.attribute("header") == null &&
                                it.attribute("list") == null && it.attribute("blockquote") == null && it.attribute("code-block") == null },
                                { edit(session::normalParagraph) }) { Text("¶", maxLines = 1, fontSize = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) 14.sp else 18.sp) }
                            FormatTool.Bullets -> ToolbarKey(tr(R.string.text_bulleted_list), enabled, blocks.all { it.attribute("list") == "bullet" },
                                { edit { session.block("list", "bullet") } }) { ToolIcon(R.drawable.ic_editor_bullets) }
                            FormatTool.Numbers -> ToolbarKey(tr(R.string.text_numbered_list), enabled, blocks.all { it.attribute("list") == "ordered" },
                                { edit { session.block("list", "ordered") } }) { ToolIcon(R.drawable.ic_editor_numbered) }
                        }
                    }
                }
                ToolbarKey(tr(R.string.editor_shortcuts), enabled, action = { help = true }) { Text("?", maxLines = 1, fontSize = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) 14.sp else 18.sp) }
            }
            ToolDivider()
            val titleHistory = if (editingTitle) session.title.undoState else null
            ToolbarKey(tr(R.string.editor_undo), enabled && (titleHistory?.canUndo ?: session.canUndo),
                action = { if (titleHistory != null) titleHistory.undo() else edit(session::undo) }) {
                ToolIcon(R.drawable.ic_editor_undo)
            }
            ToolbarKey(tr(R.string.editor_redo), enabled && (titleHistory?.canRedo ?: session.canRedo),
                action = { if (titleHistory != null) titleHistory.redo() else edit(session::redo) }) {
                ToolIcon(R.drawable.ic_editor_redo)
            }
        }
    }
    if (help) AlertDialog(onDismissRequest = { help = false }, title = { Text(tr(R.string.editor_shortcuts)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
            Text(tr(R.string.editor_shortcut_blocks)); Text(tr(R.string.editor_shortcut_inline))
        } }, confirmButton = { TextButton({ help = false }) { Text(tr(R.string.text_close)) } })
}

@Composable
private fun InlineTool(session: WritingSession, key: String, symbol: String, label: Int, enabled: Boolean, focusBody: () -> Unit) {
    ToolbarKey(tr(label), enabled, session.inlineSelected(key) == true, { focusBody(); session.inline(key) }) {
        Text(symbol, maxLines = 1, fontSize = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) 14.sp else 18.sp, fontWeight = if (key == "bold") FontWeight.Bold else FontWeight.Normal,
            fontStyle = if (key == "italic") FontStyle.Italic else FontStyle.Normal,
            textDecoration = when (key) {
                "underline" -> TextDecoration.Underline
                "strike" -> TextDecoration.LineThrough
                else -> null
            })
    }
}

@Composable
internal fun ToolbarKey(label: String, enabled: Boolean, selected: Boolean? = null, action: () -> Unit,
                        content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val control = if (selected == null) Modifier.clickable(enabled, role = Role.Button, onClick = action)
        else Modifier.toggleable(selected, enabled = enabled, role = Role.Checkbox, onValueChange = { action() })
    ActionHint(label) {
        Box(Modifier.size(JournalLayout.MinTouch).then(control).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            val active = selected == true
            val ink by animateColorAsState(if (active) colors.onPrimary else colors.onSurface)
            val fill by animateColorAsState(if (active) colors.primary else colors.surfaceContainer)
            val radius by animateDpAsState(if (active) 16.dp else 8.dp)
            Box(Modifier.size(JournalLayout.ToolbarKey).background(fill, RoundedCornerShape(radius)).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalContentColor provides if (enabled) ink else colors.onSurface.copy(alpha = .38f)) { content() }
            }
        }
    }
}

@Composable
private fun ToolDivider() = VerticalDivider(Modifier.height(24.dp).padding(horizontal = 3.dp))

@Composable
internal fun ToolIcon(drawable: Int) = Icon(painterResource(drawable), null, Modifier.size(20.dp))

@Composable
internal fun EditorLinkDialog(session: WritingSession, dismiss: () -> Unit) {
    val initial = remember { session.linkAddress() }
    var url by rememberSaveable { mutableStateOf(initial.orEmpty()) }
    var label by rememberSaveable { mutableStateOf("") }
    val isInsertion = session.body.selection.collapsed && initial == null
    val valid = webLink(url)
    val urlFocus = remember { FocusRequester() }
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(tr(if (initial == null) R.string.text_insert_link else R.string.editor_edit_link)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
                OutlinedTextField(url, { url = it }, label = { Text(tr(R.string.text_web_address)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true,
                    supportingText = { Text(tr(R.string.editor_link_hint)) }, isError = url.isNotBlank() && valid == null,
                    modifier = Modifier.fillMaxWidth().focusRequester(urlFocus))
                LaunchedEffect(Unit) { urlFocus.requestFocus() }
                if (isInsertion) OutlinedTextField(label, { label = it }, label = { Text(tr(R.string.text_link_text_optional)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                if (initial != null) TextButton({ session.link("", ""); dismiss() }) { Text(tr(R.string.text_remove_link)) }
            }
        },
        confirmButton = { Button({
            valid?.let { session.link(it, if (isInsertion) label.ifBlank { it } else ""); dismiss() }
        }, enabled = valid != null) { Text(tr(R.string.text_apply)) } },
        dismissButton = { TextButton(dismiss) { Text(tr(R.string.text_cancel)) } },
    )
}
