package app.linesikeep.android

import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import java.util.Locale
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalizedCatalogTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun language(locale: Locale) {
        appResources = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
            setLocale(locale)
        }).resources
    }

    @After fun resetLanguage() { appResources = context.resources }

    @Test fun localPromptsFollowLanguageAndServerQuestionsStayVerbatim() {
        language(Locale.ENGLISH)
        val english = promptResources.associateWith { tr(it) }
        val device = Snapshot(emptyList(), emptyList(), emptyList(), Prompt(""))
        val local = device.devicePrompt()
        language(Locale.GERMAN)
        english.forEach { (id, text) ->
            assertTrue(text.isNotBlank() && tr(id).isNotBlank())
            assertNotEquals(text, tr(id))
        }
        assertNotEquals(local.text, device.devicePrompt().text)
        assertNull(device.devicePrompt().id)
        for (personal in listOf(false, true)) {
            val row = JSONObject().put("text", "Describe the violet test tile.").put("id", "server-id")
            if (personal) row.put("user_id", "owner")
            val expected = Prompt("Describe the violet test tile.", "server-id", personal)
            val snapshot = Snapshot(emptyList(), emptyList(), emptyList(), row.toPrompt())
            assertEquals(expected, snapshot.dailyPrompt())
            assertEquals(expected, ReadCache.decode(ReadCache.encode(snapshot, null)).dailyPrompt())
        }
    }

    @Test fun translatedNamesAreScopedAndEditingOtherFieldsKeepsTheOriginal() {
        language(Locale.GERMAN)
        val mood = Mood("id", "Awesome", 4)
        val local = Mood("okay", "Okay", 2)
        assertEquals("Großartig", mood.label)
        assertEquals("Geht so", local.label)
        assertEquals("Eigene Stimmung", Mood("id", "Eigene Stimmung", 4).label)
        val names = listOf("Steps", "Sleep", "Exercise", "Work", "Family", "Journaling")
        assertEquals(listOf("Schritte", "Schlaf", "Sport", "Arbeit", "Familie", "Tagebuch schreiben"),
            names.map(LibrarySection.Activities::labelFor))
        val row = JSONObject().put("id", "a").put("name", "Work")
        assertEquals("Work", LibrarySection.Activities.nameForSave(row, "Arbeit"))
        assertEquals("Office", LibrarySection.Activities.nameForSave(row, "Office"))
        assertEquals("Work", LibrarySection.Tags.displayName(row))
        val item = Moment("m", LocalDate.now(), labels = listOf("Work"), tagNames = listOf("Work"), activities = mapOf("a" to "Work"))
        assertEquals(listOf("Work", "Arbeit"), item.readerLabels())
        assertEquals("Tägliche Stimmungen", LibrarySection.MoodGroups.labelFor("Daily Moods"))
        assertEquals("Alltag", LibrarySection.ActivityGroups.labelFor("Life Flow"))
        assertEquals("Achtsamkeit", LibrarySection.GoalCategories.labelFor("Mindfulness"))
        assertEquals("2 Anhänge", appResources.getQuantityString(R.plurals.timeline_attachments, 2, 2))
        language(Locale.ENGLISH)
        assertEquals("Awesome", mood.label)
        assertEquals("Okay", local.label)
        assertEquals("Work", LibrarySection.Activities.displayName(row))
    }
}
