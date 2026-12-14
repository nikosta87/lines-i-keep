package app.linesikeep.android

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ContextSearchTest {
    private val last = LocalDate.of(2026, 11, 30)
    private val first = last.minusDays(2)
    private val query = EntryQuery(text = "Hill & Valley", days = first..last,
        moodIds = setOf("good", "calm"), tagIds = setOf("tag1", "tag2"), journal = "j",
        personIds = setOf("p1", "p2"), activityIds = setOf("a1", "a2"), allPeople = true, goal = "g")
    private val row = Moment("entry", last, title = "Hill & Valley", journalId = "j", moodId = "calm",
        tags = mapOf("tag2" to "Nature"), people = mapOf("p1" to "Alex", "p2" to "Jan"),
        activities = mapOf("a2" to "Walk"), goals = mapOf("g" to "Go out"))

    @Test fun everyPageSendsTheSameFiltersAsRepeatedQueryKeys() {
        val url = query.url(null)
        val params = url.substringAfter('?').split('&')
        assertEquals(setOf("include_media=thumbnails", "limit=50", "search=Hill+%26+Valley", "mood_ids=calm", "mood_ids=good",
            "start_date=2026-11-28", "end_date=2026-11-30", "tag_ids=tag1", "tag_ids=tag2", "journal_id=j",
            "person_ids=p1", "person_ids=p2", "people_match=all", "activity_ids=a1", "activity_ids=a2", "goal_id=g"), params.toSet())
        assertEquals(params.toSet().size, params.size)
        val cursor = "&cursor_logged_at_utc=2026-11-29T19%3A30%3A00Z&cursor_id=next"
        assertEquals(url + cursor, query.url(cursor))
        assertTrue(query.copy(allPeople = false).url(null).contains("&people_match=any"))
        assertFalse(query.copy(personIds = emptySet()).url(null).contains("people_match="))
        assertEquals("/moments?include_media=thumbnails&limit=50", EntryQuery(tagNames = setOf("Legacy tag")).url(null))
    }

    @Test fun fieldGroupsIntersectWhileSelectedValuesAllowAlternatives() {
        assertTrue(query.matchesLocal(row))
        assertTrue(query.matchesLocal(row.copy(tags = mapOf("tag1" to "T"), activities = mapOf("a1" to "A"),
            moodId = "other", linkedMoodIds = setOf("good"))))
        for (negative in listOf(row.copy(journalId = null), row.copy(people = mapOf("p1" to "Alex")),
            row.copy(tags = mapOf("other" to "Nature")), row.copy(activities = mapOf("other" to "Walk")),
            row.copy(goals = mapOf("other" to "Go out")), row.copy(moodId = null), row.copy(title = ""))) {
            assertFalse(query.matchesLocal(negative))
        }
        val any = query.copy(allPeople = false)
        assertTrue(any.matchesLocal(row.copy(people = mapOf("p2" to "Jan"))))
        assertFalse(any.matchesLocal(row.copy(people = mapOf("other" to "Jan"))))
        assertTrue(query.copy(personIds = emptySet()).matchesLocal(row.copy(people = emptyMap())))
    }

    @Test fun rangeIncludesBothEndpointsAndAllowsSingleDay() {
        assertTrue(query.matchesLocal(row.copy(date = first)))
        assertTrue(query.matchesLocal(row.copy(date = last)))
        assertFalse(query.matchesLocal(row.copy(date = first.minusDays(1))))
        assertFalse(query.matchesLocal(row.copy(date = last.plusDays(1))))
        assertTrue(query.copy(days = last..last).matchesLocal(row))
        assertThrows(IllegalArgumentException::class.java) { query.copy(days = last..first) }
    }

    @Test fun oldCacheUsesOnlyRecordedTagNamesAndNeverInventsGoalOrPersonMatches() {
        val legacy = row.copy(tagNames = listOf("Nature"), tags = emptyMap(), goals = emptyMap(), people = emptyMap(),
            labels = listOf("p1", "Go out"))
        val filter = EntryQuery(tagIds = setOf("t"), tagNames = setOf("Nature"))
        assertTrue(filter.matchesLocal(legacy))
        assertFalse(filter.matchesLocal(row.copy(tags = mapOf("other" to "Nature"))))
        assertFalse(filter.copy(personIds = setOf("p1")).matchesLocal(legacy))
        assertFalse(filter.copy(goal = "g").matchesLocal(legacy))
    }
}
