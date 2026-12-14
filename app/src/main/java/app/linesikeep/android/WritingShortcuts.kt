@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.linesikeep.android

import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.ui.text.TextRange

/** A shortcut consumes its own punctuation and leaves other styles on the original text intact. */
internal data class ShortcutResult(val document: RichDocument, val nextStyle: DeltaRun?, val tool: FormatTool?)

internal fun TextFieldBuffer.applyWritingShortcut(document: RichDocument): ShortcutResult? {
    if (changes.changeCount != 1 || !originalSelection.collapsed || !selection.collapsed) return null
    val before = changes.getOriginalRange(0)
    val after = changes.getRange(0)
    if (!before.collapsed || after.length != 1 || before.start != originalSelection.start ||
        after.end != selection.end) return null

    val content = asCharSequence()
    val cursor = selection.end
    val last = content[cursor - 1]
    if (last !in " *_~)") return null
    if (last == ' ' && cursor >= 2 && content[cursor - 2] !in "#>-*.]") return null
    val lineStart = content.lastIndexOf('\n', cursor - 1) + 1
    val line = content.subSequence(lineStart, cursor).toString()
    if (last == ' ') {
        val marker = line.trimStart(' ', '\t')
        val (key, value) = blockShortcuts[marker] ?: return null
        val leading = line.length - marker.length
        if (leading > 0 && key != "list") return null
        val current = document.selectedParagraphFormats(cursor, cursor).first()
        if (paragraphStyles.any { current.attribute(it) != null }) return null
        var result = document.replace(lineStart, cursor, "").block(lineStart, lineStart, key, value)
        if (leading > 0) {
            val tabs = line.take(leading).count { it == '\t' }
            result = result.indent(lineStart, lineStart, tabs + (leading - tabs) / 2)
        }
        replace(lineStart, cursor, "")
        selection = TextRange(lineStart)
        return ShortcutResult(result, null, FormatTool.fromStyle(key, value))
    }

    val match = inlineShortcut(line) ?: return null
    val start = lineStart + match.start
    val innerStart = lineStart + match.textRange.first
    val innerEnd = lineStart + match.textRange.last + 1
    val label = line.substring(match.textRange)
    if (EMBED_MARKER in label) return null

    val result = document.replace(innerEnd, cursor, "").replace(start, innerStart, "")
        .inline(start, start + label.length, match.key, match.value)
    val end = start + label.length
    val continued = result.slice(end - 1, end).single().withAttribute(match.key, null)
    replace(start, cursor, label)
    selection = TextRange(end)
    // An empty attribute object explicitly ends the shortcut's styling for the next character.
    return ShortcutResult(result, continued.copy(attrs = continued.attrs ?: "{}"), FormatTool.fromStyle(match.key))
}

private val blockShortcuts: Map<String, Pair<String, Any>> = mapOf(
    "# " to ("header" to 1), "## " to ("header" to 2), "### " to ("header" to 3),
    "> " to ("blockquote" to true), "- " to ("list" to "bullet"), "* " to ("list" to "bullet"),
    "1. " to ("list" to "ordered"), "[] " to ("list" to "unchecked"), "[ ] " to ("list" to "unchecked"),
    "[x] " to ("list" to "checked"), "[X] " to ("list" to "checked"),
)
private val paragraphStyles = listOf("header", "list", "blockquote", "code-block")

private data class InlineShortcut(val start: Int, val textRange: IntRange, val key: String, val value: Any)

private fun inlineShortcut(line: String): InlineShortcut? {
    if (line.last() == ')') {
        val divider = line.lastIndexOf("](")
        if (divider < 1) return null
        val opener = line.lastIndexOf('[', divider - 1)
        if (opener < 0 || opener + 1 == divider ||
            (opener > 0 && line[opener - 1] in "!\\[")) return null
        val label = (opener + 1) until divider
        if (']' in line.subSequence(label.first, divider)) return null
        val url = line.substring(divider + 2, line.lastIndex)
        if (url.any { it.isWhitespace() || it == ')' }) return null
        val address = webLink(url) ?: return null
        return InlineShortcut(opener, label, "link", address)
    }

    val marker = line.last()
    val doubled = line.length >= 2 && line[line.lastIndex - 1] == marker
    if (marker == '~' && !doubled) return null
    val width = if (doubled) 2 else 1
    val end = line.length - width
    if (end <= width) return null
    val opener = line.lastIndexOf(marker, end - 1) - width + 1
    if (opener < 0 || (opener > 0 && !line[opener - 1].isWhitespace())) return null
    if (line[opener] != marker) return null
    val start = opener + width
    if (start >= end || line[start].isWhitespace() || line[end - 1].isWhitespace()) return null
    if (marker != '~' && line.subSequence(start, end).any { it == '*' || it == '_' }) return null
    val key = when {
        marker == '~' -> "strike"
        doubled -> "bold"
        else -> "italic"
    }
    return InlineShortcut(opener, start until end, key, true)
}
