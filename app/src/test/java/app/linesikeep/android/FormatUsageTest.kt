package app.linesikeep.android

import org.junit.Assert.*
import org.junit.Test

class FormatUsageTest {
    @Test fun frequencyLeadsNextSessionWithRecencyBreakingTiesAndStableDefaults() {
        var saved = ""
        val first = FormatUsage { saved = it }
        first.record(FormatTool.Numbers)
        first.record(FormatTool.Heading3)
        first.record(FormatTool.Numbers)
        first.record(FormatTool.Quote)
        assertEquals(FormatTool.entries, first.order)
        val next = FormatUsage(saved).order
        assertEquals(listOf(FormatTool.Numbers, FormatTool.Quote, FormatTool.Heading3,
            FormatTool.Bold, FormatTool.Italic, FormatTool.Link), next.take(6))
        assertEquals(FormatTool.entries.toSet(), next.toSet())
        assertEquals(FormatTool.entries.size, next.size)
    }

    @Test fun recentToolsReplaceStaleHabitsAndUnknownPreferencesAreIgnored() {
        var saved = ""
        val first = FormatUsage("unrecognized,Underline") { saved = it }
        assertEquals(FormatTool.Underline, first.order.first())
        repeat(64) { first.record(FormatTool.Checklist) }
        assertEquals(64, saved.split(',').size)
        assertEquals(listOf(FormatTool.Checklist, FormatTool.Bold), FormatUsage(saved).order.take(2))
        assertEquals(FormatTool.entries, FormatUsage().order)
    }

    @Test fun onlyKnownToolNamesAreStoredIncludingStylesFromShortcuts() {
        var saved = ""
        val first = FormatUsage { saved = it }
        first.record(FormatTool.fromStyle("list", "checked"))
        first.record(FormatTool.fromStyle("list", "unchecked"))
        first.record(FormatTool.fromStyle("header", 1))
        first.record(FormatTool.fromStyle("link", "https://example.org/private"))
        first.record(FormatTool.fromStyle("unknown"))
        assertEquals("Link,Heading1,Checklist,Checklist", saved)
    }
}
