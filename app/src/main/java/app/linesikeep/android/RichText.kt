package app.linesikeep.android

import androidx.compose.ui.graphics.Color
import androidx.core.graphics.toColorInt
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

const val EMBED_MARKER = '\uFFFC'

data class DeltaRun(val text: String, val attrs: String? = null, val embed: String? = null) {
    fun attributes(): JSONObject = attrs?.let(::JSONObject) ?: JSONObject()
    fun attribute(key: String): Any? = attributes().opt(key).takeUnless { it == JSONObject.NULL }
    fun withAttribute(key: String, value: Any?): DeltaRun {
        val json = attributes()
        if (value == null) json.remove(key) else json.put(key, value)
        return copy(attrs = json.takeIf { it.length() > 0 }?.toString())
    }

    internal fun withMediaSource(source: String): DeltaRun {
        val value = JSONObject(checkNotNull(embed))
        val kind = mediaEmbedKeys.first(value::has)
        val body = value.optJSONObject(kind)
        if (body == null) value.put(kind, source)
        else body.put(listOf("url", "src", "id").first(body::has), source)
        return copy(embed = value.toString())
    }

    fun mediaSource(): String? = embed?.let { raw ->
        val embed = JSONObject(raw)
        val value = mediaEmbedKeys.firstOrNull(embed::has)?.let(embed::opt)
        when (value) {
            is String -> value
            is JSONObject -> value.textOrNull("url") ?: value.textOrNull("src") ?: value.textOrNull("id")
            else -> null
        }
    }
}

private val mediaEmbedKeys = listOf("image", "video", "audio")

// Keep the server's durable media identity in editable offline copies.
fun RichDocument.durable(photos: List<JournalPhoto>): RichDocument? {
    val converted = runs.map { run ->
        val obj = run.embed?.let(::JSONObject) ?: return@map run
        val field = mediaEmbedKeys.firstOrNull(obj::has) ?: return@map run
        val nested = obj.optJSONObject(field)
        val source = nested ?: obj
        val key = if (nested == null) field else listOf("url", "src", "id").firstOrNull(nested::has) ?: return null
        val src = source.optString(key)
        val id = photos.firstOrNull { it.matchesEmbed(src) }?.id
            ?: runCatching { java.util.UUID.fromString(src).toString() }.getOrNull() ?: return null
        source.put(key, id)
        run.copy(embed = obj.toString())
    }
    return copy(runs = converted)
}

data class RichDocument(val runs: List<DeltaRun>, val ending: String? = null) {
    val text: String get() = runs.joinToString("") { it.text }
    val plain: String get() = runs.filter { it.embed == null }.joinToString("") { it.text }

    internal fun hasChecklist(): Boolean {
        fun isTask(run: DeltaRun) = when (run.attribute("list")) {
            "checked", "unchecked" -> true
            else -> false
        }
        return ending?.let { isTask(DeltaRun("\n", it)) } == true || runs.any(::isTask)
    }

    fun toDelta(): JSONObject {
        val ops = JSONArray()
        merge(runs + DeltaRun("\n", ending)).forEach { run ->
            // Journiv limits each insert to 100,000 Unicode characters.
            val chunks = if (run.embed == null) splitForServer(run.text) else listOf(run.text)
            chunks.forEach { chunk ->
                ops.put(JSONObject().apply {
                    put("insert", run.embed?.let(::JSONObject) ?: chunk)
                    run.attrs?.let { put("attributes", JSONObject(it)) }
                })
            }
        }
        require(ops.length() <= 10_000) { tr(R.string.text_the_entry_has_too_many_separate_formatting_spans) }
        return JSONObject().put("ops", ops)
    }

    fun replace(start: Int, end: Int, inserted: String, insertionAttrs: String? = null): RichDocument {
        val size = runs.sumOf { it.text.length }
        val from = start.coerceIn(0, size)
        val until = end.coerceIn(from, size)
        val prefix = slice(0, from)
        val suffix = slice(until, size)
        val nearby = slice(from, (from + 1).coerceAtMost(size)).firstOrNull { it.embed == null && it.text != "\n" }
            ?: prefix.lastOrNull()?.takeIf { it.embed == null && !it.text.endsWith('\n') }
        val inline = JSONObject(insertionAttrs ?: nearby?.attrs ?: "{}").apply { blockKeys.forEach(::remove) }
            .takeIf { it.length() > 0 }?.toString()
        val block = blockAttrsAt(from)
        if (inserted.isEmpty()) return copy(runs = merge(prefix + suffix))
        val additions = mutableListOf<DeltaRun>()
        var startOfLine = 0
        inserted.forEachIndexed { index, ch ->
            if (ch == '\n') {
                if (index > startOfLine) additions += DeltaRun(inserted.substring(startOfLine, index), inline)
                additions += DeltaRun("\n", block)
                startOfLine = index + 1
            }
        }
        if (startOfLine < inserted.length) additions += DeltaRun(inserted.substring(startOfLine), inline)
        return copy(runs = merge(prefix + additions + suffix))
    }

    fun reconcile(value: String): RichDocument {
        val before = text
        if (before == value) return this
        val prefix = before.commonPrefixWith(value).length
        val suffix = before.substring(prefix).commonSuffixWith(value.substring(prefix)).length
        return replace(prefix, before.length - suffix, value.substring(prefix, value.length - suffix))
    }

    fun inline(start: Int, end: Int, key: String, value: Any?): RichDocument {
        val selected = slice(start, end).flatMap { run ->
            if (run.embed != null) listOf(run) else splitLines(run).map {
                if (it.text == "\n") it else it.withAttribute(key, value)
            }
        }
        return copy(runs = merge(slice(0, start) + selected + slice(end, runs.sumOf { it.text.length })))
    }

    fun inlineValue(start: Int, end: Int, key: String): Any? {
        val selected = slice(start, end).filter { it.embed == null && it.text.any { char -> char != '\n' } }
        val first = selected.firstOrNull()?.attribute(key)
        return first.takeIf { selected.all { run -> run.attribute(key) == first } }
    }

    private fun paragraphBreaks(content: String, start: Int, end: Int): IntRange {
        fun nextBreak(index: Int) = content.indexOf('\n', index).let { if (it < 0) content.length else it }
        return nextBreak(start)..nextBreak((end - 1).coerceAtLeast(start))
    }

    fun selectedParagraphFormats(start: Int, end: Int): List<DeltaRun> =
        paragraphFormats(paragraphBreaks(text, start, end))

    private fun paragraphFormats(breaks: IntRange): List<DeltaRun> {
        // Newlines carry Quill's paragraph attributes, including the implicit final newline.
        val earlier = slice(breaks.first, breaks.last).filter { '\n' in it.text }
        return earlier.flatMap(::splitLines).filter { it.text == "\n" } + blockAt(breaks.last)
    }

    fun block(start: Int, end: Int, key: String, value: Any?): RichDocument {
        val formats = selectedParagraphFormats(start, end)
        val task = key == "list" && value in listOf("checked", "unchecked")
        val already = formats.all { if (task) it.attribute("list") in listOf("checked", "unchecked") else it.attribute(key) == value }
        return setParagraphStyle(start, end, key, if (already) null else value)
    }

    fun setParagraphStyle(start: Int, end: Int, key: String, value: Any?): RichDocument =
        mapParagraphs(start, end) { run ->
            val stripped = listOf("header", "list", "blockquote", "code-block").fold(run) { current, name ->
                current.withAttribute(name, null)
            }
            val line = if (value == null) stripped else stripped.withAttribute(key, value)
            if (line.attribute("list") == null) line.withAttribute("indent", null) else line
        }

    fun indent(start: Int, end: Int, delta: Int): RichDocument = mapParagraphs(start, end) { run ->
        if (run.attribute("list") == null) run else {
            val level = ((run.attribute("indent") as? Number)?.toInt() ?: 0) + delta
            run.withAttribute("indent", level.coerceIn(0, 5).takeIf { it > 0 })
        }
    }

    fun insertEmbed(at: Int, kind: String, source: String): Pair<RichDocument, Int> {
        require(kind in mediaEmbedKeys)
        val before = slice(0, at)
        val after = slice(at, text.length)
        val additions = buildList {
            if (before.lastOrNull()?.text?.endsWith('\n') == false) add(DeltaRun("\n", blockAttrsAt(at)))
            add(DeltaRun(EMBED_MARKER.toString(), embed = JSONObject().put(kind, source).toString()))
            if (after.firstOrNull()?.text?.startsWith('\n') != true) add(DeltaRun("\n"))
        }
        return copy(runs = merge(before + additions + after)) to (at + additions.sumOf { it.text.length })
    }

    /** A link may span several Quill runs when words inside it have other styles. */
    fun linkAt(caret: Int): IntRange? {
        var offset = 0
        var link: String? = null
        var start = 0
        for (run in runs + DeltaRun("\n")) {
            val next = if (run.embed == null) run.attribute("link") as? String else null
            if (next != link) {
                if (link != null && caret in start..offset) return start until offset
                link = next
                start = offset
            }
            offset += run.text.length
        }
        return null
    }

    private fun mapParagraphs(start: Int, end: Int, apply: (DeltaRun) -> DeltaRun): RichDocument {
        val content = text
        val breaks = paragraphBreaks(content, start, end)
        var offset = 0
        val updated = runs.flatMap(::splitLines).map { run ->
            val result = if (run.text == "\n" && offset in breaks) apply(run) else run
            offset += run.text.length
            result
        }
        return RichDocument(merge(updated), if (breaks.last == content.length) apply(DeltaRun("\n", ending)).attrs else ending)
    }

    private fun blockAttrsAt(index: Int): String? {
        val content = text
        val end = content.indexOf('\n', index)
        return blockAt(if (end < 0) content.length else end).attrs
    }

    private fun blockAt(index: Int): DeltaRun = slice(index, index + 1).firstOrNull() ?: DeltaRun("\n", ending)

    fun slice(from: Int, to: Int): List<DeltaRun> {
        var offset = 0
        return runs.mapNotNull { run ->
            val start = (from - offset).coerceIn(0, run.text.length)
            val end = (to - offset).coerceIn(0, run.text.length)
            offset += run.text.length
            if (start >= end) null else run.copy(text = run.text.substring(start, end))
        }
    }

    companion object {
        fun plain(value: String) = RichDocument(if (value.isEmpty()) emptyList() else listOf(DeltaRun(value)))

        fun fromDelta(delta: JSONObject?, fallback: String = ""): RichDocument {
            val ops = delta?.optJSONArray("ops") ?: return plain(fallback)
            val runs = ops.objects().mapNotNull { op ->
                val attrs = op.optJSONObject("attributes")?.takeIf { it.length() > 0 }?.toString()
                when (val insert = op.opt("insert")) {
                    is String -> insert.takeIf { it.isNotEmpty() }?.let { DeltaRun(it, attrs) }
                    is JSONObject -> DeltaRun(EMBED_MARKER.toString(), attrs, insert.toString())
                    else -> null
                }
            }.toMutableList()
            val last = runs.lastOrNull()
            val ending = if (last?.embed == null && last?.text?.endsWith('\n') == true) {
                runs.removeAt(runs.lastIndex)
                if (last.text.length > 1) runs.add(last.copy(text = last.text.dropLast(1)))
                last.attrs
            } else null
            return RichDocument(merge(runs), ending)
        }
    }
}

private val blockKeys = listOf("header", "list", "blockquote", "code-block", "indent", "align", "direction")
private fun merge(runs: List<DeltaRun>): List<DeltaRun> {
    val merged = mutableListOf<DeltaRun>()
    val text = StringBuilder()
    var attrs: String? = null
    fun flush() {
        if (text.isNotEmpty()) merged += DeltaRun(text.toString(), attrs)
        text.clear()
    }
    runs.forEach { run ->
        if (run.embed != null) {
            flush()
            merged += run
        } else {
            if (attrs != run.attrs) flush()
            attrs = run.attrs
            text.append(run.text)
        }
    }
    flush()
    return merged
}

fun splitLines(run: DeltaRun): List<DeltaRun> {
    if (run.embed != null || '\n' !in run.text) return listOf(run)
    val result = mutableListOf<DeltaRun>()
    var previous = 0
    run.text.forEachIndexed { index, char ->
        if (char == '\n') {
            if (previous < index) result += run.copy(text = run.text.substring(previous, index))
            result += run.copy(text = "\n")
            previous = index + 1
        }
    }
    if (previous < run.text.length) result += run.copy(text = run.text.substring(previous))
    return result
}

private fun splitForServer(value: String): List<String> {
    if (value.length <= 100_000) return listOf(value)
    val parts = mutableListOf<String>()
    var start = 0
    while (start < value.length) {
        var end = (start + 100_000).coerceAtMost(value.length)
        if (end < value.length && value[end].isLowSurrogate()) end--
        parts += value.substring(start, end)
        start = end
    }
    return parts
}

fun webLink(value: String?): String? {
    val uri = value?.trim()?.let { runCatching { URI(it) }.getOrNull() } ?: return null
    return when (uri.scheme?.lowercase()) {
        "http", "https" -> uri.toString().takeIf { uri.host != null && uri.userInfo == null }
        "mailto" -> uri.toString().takeIf {
            uri.isOpaque && uri.schemeSpecificPart.substringBefore('?').isNotBlank() &&
                uri.schemeSpecificPart.none(Char::isISOControl)
        }
        else -> null
    }
}

fun DeltaRun.span(accent: Color): SpanStyle {
    val a = attributes()
    val underline = a.optBoolean("underline") || webLink(a.textOrNull("link")) != null
    val strike = a.optBoolean("strike")
    return SpanStyle(
        color = a.textOrNull("color")?.let(::parseColor) ?: if (a.has("link") || embed != null) accent else Color.Unspecified,
        background = a.textOrNull("background")?.let(::parseColor) ?: Color.Unspecified,
        fontWeight = if (a.optBoolean("bold")) FontWeight.Bold else null,
        fontStyle = if (a.optBoolean("italic")) FontStyle.Italic else null,
        fontFamily = if (a.optString("font") == "monospace" || a.optBoolean("code")) FontFamily.Monospace
            else if (a.optString("font") == "serif") FontFamily.Serif else null,
        fontSize = when (a.optString("size")) { "small" -> 13.sp; "large" -> 20.sp; "huge" -> 28.sp; else -> androidx.compose.ui.unit.TextUnit.Unspecified },
        textDecoration = when {
            underline && strike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
            underline -> TextDecoration.Underline
            strike -> TextDecoration.LineThrough
            else -> null
        },
    )
}

private fun parseColor(value: String): Color? =
    runCatching { Color(value.toColorInt()) }.getOrNull()
