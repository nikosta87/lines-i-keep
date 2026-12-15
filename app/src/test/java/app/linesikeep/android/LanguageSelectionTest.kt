package app.linesikeep.android

import java.time.LocalDate
import java.time.format.FormatStyle
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class LanguageSelectionTest {
    private val languages = listOf("en", "de", "pt-BR", "pt-PT", "zh-Hant")

    @Test fun systemLanguageIsSeparateFromARegionalOverride() {
        assertEquals("", selectedLanguageTag(null, languages))
        assertEquals("pt-BR", selectedLanguageTag(Locale.forLanguageTag("pt-BR"), languages))
        assertEquals("pt-PT", selectedLanguageTag(Locale.forLanguageTag("pt-PT-u-nu-latn"), languages))
        assertEquals("zh-Hant", selectedLanguageTag(Locale.forLanguageTag("zh-Hant"), languages))
        assertEquals("de", selectedLanguageTag(Locale.forLanguageTag("de-AT"), languages))
        assertNull(selectedLanguageTag(Locale.forLanguageTag("pt-AO"), languages))
    }

    @Test fun displayDatesRespectRegionalOrderWithoutChangingServerValues() {
        val raw = "2026-03-04"
        val day = LocalDate.parse(raw)
        assertEquals("March 4, 2026", dayLabel(day, FormatStyle.LONG, Locale.US))
        assertEquals("4 March 2026", dayLabel(day, FormatStyle.LONG, Locale.UK))
        assertEquals("4. März 2026", serverDayLabel(raw, FormatStyle.LONG, Locale.GERMANY))
        assertEquals("unknown", serverDayLabel("unknown", FormatStyle.MEDIUM, Locale.US))
        assertEquals("unknown", reminderLabel("unknown", true, Locale.US))
        assertEquals(raw, day.toString())
    }

    @Test fun displayNumbersUseTheAppLocaleWithoutThousandsSeparators() {
        assertEquals("2026", displayNumber(2026, Locale.GERMANY))
        assertEquals("٢٠٢٦", displayNumber(2026, Locale.forLanguageTag("ar-EG")))
    }
}
