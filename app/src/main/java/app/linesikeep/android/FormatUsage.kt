package app.linesikeep.android

internal enum class FormatTool {
    Bold, Italic, Link, Heading2, Checklist, Quote, Underline, Strike, Heading1, Heading3, Paragraph, Bullets, Numbers;

    companion object {
        fun fromStyle(key: String, value: Any? = null): FormatTool? = when (key) {
            "bold" -> Bold
            "italic" -> Italic
            "underline" -> Underline
            "strike" -> Strike
            "link" -> Link
            "blockquote" -> Quote
            "list" -> when (value) {
                "bullet" -> Bullets
                "ordered" -> Numbers
                "checked", "unchecked" -> Checklist
                else -> null
            }
            "header" -> when (value) {
                1 -> Heading1
                2 -> Heading2
                3 -> Heading3
                else -> null
            }
            else -> null
        }
    }
}

/** Freeze the layout for one editing session. Only tool identifiers leave this object. */
internal class FormatUsage(saved: String = "", private val save: (String) -> Unit = {}) {
    private val recent = saved.split(',').mapNotNull { name -> FormatTool.entries.find { it.name == name } }
        .take(WINDOW).toMutableList()

    val order = FormatTool.entries.sortedWith(
        compareByDescending<FormatTool> { tool -> recent.count { it == tool } }.thenBy { recent.indexOf(it) }
    )

    fun record(tool: FormatTool?) {
        if (tool == null) return
        recent.add(0, tool)
        if (recent.size > WINDOW) recent.removeAt(WINDOW)
        save(recent.joinToString(",") { it.name })
    }

    private companion object { const val WINDOW = 64 }
}


internal enum class ToolContext { Plain, Selection, Link, List, Checklist, Heading }

internal fun toolContext(link: Boolean, selection: Boolean, checklist: Boolean, list: Boolean, heading: Boolean) = when {
    link -> ToolContext.Link
    selection -> ToolContext.Selection
    checklist -> ToolContext.Checklist
    list -> ToolContext.List
    heading -> ToolContext.Heading
    else -> ToolContext.Plain
}

// Keep the two favorites anchored. Promote relevant tools without duplicating them.
internal fun contextualFormats(order: List<FormatTool>, context: ToolContext): List<FormatTool> {
    val promoted = when (context) {
        ToolContext.Selection -> listOf(FormatTool.Bold, FormatTool.Italic, FormatTool.Link, FormatTool.Strike)
        ToolContext.Heading -> listOf(FormatTool.Heading1, FormatTool.Heading2, FormatTool.Heading3, FormatTool.Paragraph)
        ToolContext.List, ToolContext.Checklist -> listOf(FormatTool.Bullets, FormatTool.Numbers, FormatTool.Checklist)
        ToolContext.Link -> listOf(FormatTool.Link)
        ToolContext.Plain -> return order
    }
    return (order.take(2) + promoted + order).distinct()
}
