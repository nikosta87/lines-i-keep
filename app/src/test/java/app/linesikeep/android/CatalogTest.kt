package app.linesikeep.android

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CatalogTest {
    @Test fun compactIsTheDefaultAndStableKeysSurviveLanguageChanges() {
        assertEquals(TimelineView.Compact, TimelineView.fromPreference(null))
        assertEquals(TimelineView.Compact, TimelineView.fromPreference("invalid"))
        TimelineView.entries.forEach { assertEquals(it, TimelineView.fromPreference(it.key)) }
        val moment = Moment("m", LocalDate.now(), photos = listOf(JournalPhoto("one", "a", "ready")))
        assertEquals(1, moment.attachmentCount)
        assertEquals(5, moment.copy(mediaCount = 5).attachmentCount)
    }

    @Test fun rotationCoversEachTopicAndEveryQuestionBeforeRepeating() {
        val today = LocalDate.of(2026, 12, 13)
        assertEquals(128, promptResources.size)
        val days = (0L until 128L).map { dailyQuestion(today.plusDays(it)) }
        assertEquals(128, days.distinct().size)
        assertEquals(promptResources.toSet(), days.toSet())
        assertEquals(8, days.take(8).map { promptResources.indexOf(it) / 16 }.distinct().size)
        assertEquals(dailyQuestion(today), dailyQuestion(today.plusDays(128)))
        assertTrue(dailyQuestion(LocalDate.of(1920, 5, 1)) in promptResources)
    }

    @Test fun cacheKeepsTheOriginalDataAndPromptOwnership() {
        val moment = Moment("m", LocalDate.now(), promptId = "p", promptText = "Personal", personalPrompt = true,
            activities = mapOf("a" to "Work"))
        val snapshot = Snapshot(listOf(moment), listOf(Mood("a", "Awesome", 4)), emptyList(), Prompt("Personal", "p", true))
        val restored = ReadCache.decode(ReadCache.encode(snapshot, null))
        assertEquals(snapshot.prompt, restored.prompt)
        assertEquals(snapshot.moods, restored.moods)
        assertTrue(restored.moments.single().personalPrompt)
        assertEquals(moment.activities, restored.moments.single().activities)
    }
}
