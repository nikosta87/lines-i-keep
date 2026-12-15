package app.linesikeep.android

import android.content.ContextWrapper
import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class StarterLanguageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val folder = TemporaryFolder(context.cacheDir)
    private val storage = object : ContextWrapper(context) {
        override fun getFilesDir(): File = folder.root
    }

    private fun language(locale: Locale) {
        appResources = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
            setLocale(locale)
        }).resources
    }

    @After fun resetLanguage() { appResources = context.resources }

    @Test fun germanFirstLaunchUsesStableJournalAndMoodNamesAcrossReopening() = runBlocking {
        language(Locale.GERMAN)
        val repo = JournalData(storage)
        val initial = repo.deviceDiary()
        assertEquals(listOf(Journal("personal", "Personal"), Journal("gratitude", "Gratitude")), initial.journals)
        assertEquals(listOf("Persönlich", "Dankbarkeit"), initial.journals.map { it.label })
        assertEquals(listOf(
            Mood("great", "Very good", 4), Mood("good", "Good", 3), Mood("okay", "Okay", 2),
            Mood("low", "Low", 1), Mood("hard", "Struggling", 0),
        ), initial.moods)
        assertEquals("Gut", initial.moods.single { it.id == "good" }.label)
        for (duplicate in listOf("personal", " Persönlich ", "GRATITUDE", "Dankbarkeit")) {
            assertTrue(runCatching { repo.newJournal(duplicate, null) }.exceptionOrNull() is IllegalArgumentException)
        }
        val custom = repo.newJournal("Mein Tagebuch", "🌿")
        val file = File(folder.root, "device-diary")
        val before = file.readBytes()
        language(Locale.ENGLISH)
        val reopened = JournalData(storage).deviceDiary()
        assertEquals(initial.moods, reopened.moods)
        assertEquals("Good", reopened.moods.single { it.id == "good" }.label)
        assertEquals(initial.journals + custom, reopened.journals)
        assertEquals(listOf("Personal", "Gratitude", "Mein Tagebuch"), reopened.journals.map { it.label })
        assertArrayEquals(before, file.readBytes())
    }

    @Test fun oldTranslatedTitlesAndCustomNamesSurviveOtherWrites() = runBlocking {
        language(Locale.ENGLISH)
        val file = EncryptedFile(File(folder.root, "device-diary"), "journiv-device-diary")
        val journals = JSONArray()
            .put(JSONObject().put("id", "personal").put("title", "Persönlich"))
            .put(JSONObject().put("id", "gratitude").put("title", "A different name"))
            .put(JSONObject().put("id", "custom").put("title", "Dankbarkeit"))
        file.write(JSONObject().put("journals", journals).put("moments", JSONArray()))
        val repo = JournalData(storage)
        assertEquals(listOf("Personal", "A different name", "Dankbarkeit"), repo.deviceDiary().journals.map { it.label })
        for (duplicate in listOf("Personal", "Persönlich", "Dankbarkeit")) {
            assertTrue(runCatching { repo.newJournal(duplicate, null) }.exceptionOrNull() is IllegalArgumentException)
        }
        repo.newJournal("Notes", null)
        val saved = checkNotNull(file.read()).getJSONArray("journals").objects()
        assertEquals(listOf("Persönlich", "A different name", "Dankbarkeit", "Notes"), saved.map { it.getString("title") })
    }
}
