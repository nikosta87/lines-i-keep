package app.linesikeep.android

import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal enum class DiaryFormat(val mime: String, val suffix: String) {
    Pdf("application/pdf", "pdf"), Markdown("text/markdown", "md"), Text("text/plain", "txt"),
    Collection("application/zip", "zip"), Csv("text/csv", "csv")
}

internal data class ExportFilter(
    val journals: Set<String> = emptySet(),
    val dates: ClosedRange<LocalDate>? = null,
    val media: Boolean = false,
) {
    fun includes(moment: Moment) = (journals.isEmpty() || moment.journalId in journals) && (dates == null || moment.date in dates)
}

private fun String.escaped() = replace("\\", "\\\\").replace("<", "&lt;").replace(">", "&gt;")
    .replace("[", "\\[").replace("*", "\\*").replace("_", "\\_").replace("`", "\\`")

private fun RichDocument.markdown(): String = buildString {
    val line = StringBuilder()
    fun finish(run: DeltaRun) {
        val heading = run.attribute("header")?.toString()?.toIntOrNull()
        val prefix = when {
            heading != null -> "#".repeat(heading.coerceIn(1, 6)) + " "
            run.attribute("blockquote") == true -> "> "
            run.attribute("code-block") == true -> "    "
            else -> when (run.attribute("list")) {
                "ordered" -> "1. "
                "bullet" -> "- "
                "checked" -> "- [x] "
                "unchecked" -> "- [ ] "
                else -> ""
            }
        }
        append(prefix).appendLine(line)
        line.clear()
    }
    for (run in runs) {
        if (run.embed != null) continue
        run.text.split('\n').forEachIndexed { index, text ->
            if (index > 0) finish(run)
            if (text.isEmpty()) return@forEachIndexed
            var value = text.escaped()
            if (run.attribute("bold") == true) value = "**$value**"
            if (run.attribute("italic") == true) value = "*$value*"
            if (run.attribute("strike") == true) value = "~~$value~~"
            val link = run.attribute("link")?.toString()
            if (link != null && link.matches(Regex("""https?://[^\s()<>]+"""))) value = "[$value]($link)"
            line.append(value)
        }
    }
    if (line.isNotEmpty()) finish(DeltaRun("\n", ending))
}

internal fun Moment.readable(markdown: Boolean, paths: Map<String, String> = emptyMap()): String = buildString {
    if (title.isNotBlank()) appendLine(if (markdown) "# " + title.escaped() else title).appendLine()
    appendLine(date.toString()).appendLine()
    appendLine(if (markdown) rich?.markdown() ?: body.escaped() else body)
    if (note.isNotBlank() && note != body) appendLine().appendLine(if (markdown) note.escaped() else note)
    for (photo in photos) {
        val path = paths[photo.id]
        appendLine()
        appendLine(when {
            !markdown -> photo.name
            path == null -> photo.name.escaped()
            else -> "[${photo.name.escaped()}]($path)"
        })
    }
}

internal fun Moment.exportSingle(format: DiaryFormat, output: OutputStream) {
    val text = readable(format == DiaryFormat.Markdown)
    if (format != DiaryFormat.Pdf) {
        require(format in listOf(DiaryFormat.Text, DiaryFormat.Markdown))
        output.write(text.encodeToByteArray())
        return
    }
    val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f; color = Color.BLACK }
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, 499)
        .setLineSpacing(3f, 1f).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
    val document = PdfDocument()
    try {
        var start = 0
        var number = 1
        while (start < layout.lineCount) {
            val top = layout.getLineTop(start)
            var end = start + 1
            while (end < layout.lineCount && layout.getLineBottom(end) - top <= 738) end++
            val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, number++).create())
            page.canvas.apply {
                translate(48f, 48f)
                clipRect(0, 0, 499, layout.getLineBottom(end - 1) - top)
                translate(0f, -top.toFloat())
                layout.draw(this)
            }
            document.finishPage(page)
            start = end
        }
        document.writeTo(output)
    } finally { document.close() }
}

private fun String.csv(): String {
    val value = if (trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'$this" else this
    return "\"" + value.replace("\"", "\"\"") + "\""
}

internal fun exportCollection(
    diary: JSONObject, filter: ExportFilter, format: DiaryFormat, output: OutputStream, open: (String) -> InputStream,
) {
    val rows = diary.getJSONArray("moments").objects().map { it to it.toMoment() }.filter { filter.includes(it.second) }
    require(rows.isNotEmpty())
    if (format == DiaryFormat.Csv) {
        output.bufferedWriter().use { writer ->
            writer.write("date,time,timezone,journal_id,mood_id,activities\r\n")
            for ((_, m) in rows) {
                val fields = listOf(m.date.toString(), m.time, m.zone, m.journalId.orEmpty(), m.moodId.orEmpty(), m.activities.values.joinToString(" | "))
                writer.write(fields.joinToString(",") { it.csv() } + "\r\n")
            }
        }
        return
    }
    require(format == DiaryFormat.Collection)
    val journalIds = rows.mapTo(mutableSetOf()) { it.second.journalId }
    val journals = diary.getJSONArray("journals").objects().filter { it.getString("id") in journalIds }
    ZipOutputStream(output.buffered()).use { zip ->
        fun text(path: String, value: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(value.encodeToByteArray())
            zip.closeEntry()
        }
        val paths = mutableMapOf<String, String>()
        if (filter.media) rows.flatMap { it.second.photos }.mapNotNull { it.local }.distinctBy { it.id }.forEach { photo ->
            val id = UUID.fromString(photo.id).toString()
            val suffix = photo.name.substringAfterLast('.', "").takeIf { it.matches(Regex("[a-zA-Z0-9]{1,10}")) } ?: "bin"
            val path = "media/$id.$suffix"
            paths[id] = path
            zip.putNextEntry(ZipEntry(path))
            open(id).use { it.copyTo(zip) }
            zip.closeEntry()
        }
        text("diary.json", JSONObject().put("version", 1).put("journals", JSONArray(journals))
            .put("moments", JSONArray(rows.map { it.first })).put("files", JSONObject(paths)).toString())
        rows.forEachIndexed { i, (_, m) -> text("${m.date}-${i + 1}.md", m.readable(true, paths)) }
    }
}
