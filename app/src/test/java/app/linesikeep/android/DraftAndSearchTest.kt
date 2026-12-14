package app.linesikeep.android

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DraftAndSearchTest {
    private val date = LocalDate.of(2026, 11, 30)
    private val moment = Moment("same-moment", date)

    private fun draft(text: String) = EntryDraft(date, "", text, "journal", null, null, savedMoment = moment)

    @Test fun hidingTheSelectedJournalResetsItsFilterAndExcludesDraftsFromEitherJournal() {
        val scope = TimelineJournals(selected = "journal").withHidden(setOf("journal"))
        assertNull(scope.selected)
        assertTrue(scope.includes(null))
        assertTrue(scope.includes("other"))
        assertFalse(scope.includes("journal"))
        assertFalse(scope.includesDraft(draft("Draft").copy(sendStatus = SendStatus.Conflict)))
        val moved = draft("Moved").copy(journalId = "other", savedMoment = moment.copy(journalId = "journal"))
        assertFalse(scope.includesDraft(moved))
        assertTrue(scope.withHidden(emptySet()).includesDraft(moved))
        assertFalse(TimelineJournals(selected = "journal").includesDraft(moved))
    }

    @Test fun collapsedDraftCardsSurfaceConflictsAndTransfersThatNeedReview() {
        val local = draft("Recent local draft")
        val waiting = draft("Waiting for network").copy(sendStatus = SendStatus.Waiting)
        val review = draft("Review delivery").copy(sendStatus = SendStatus.Review)
        val conflict = draft("Older conflict").copy(sendStatus = SendStatus.Conflict)
        val drafts = listOf(local, waiting, review, conflict).prioritizeDraftsForReview()
        assertEquals(listOf(conflict, review), drafts.take(2))
        assertEquals(listOf(local, waiting), drafts.drop(2))
    }

    @Test fun separateEditsOfTheSameMomentCannotOwnEachOthersDraft() {
        val saved = draft("First version")
        val other = draft("Second version")
        assertFalse(other.ownsDraft(saved))
        assertFalse(other.ownsDraft(null))
        assertTrue(saved.copy(body = "Resumed and edited").ownsDraft(saved))
    }

    @Test fun checklistFilterRecognizesTheLastParagraphWithOrWithoutAnotherParagraph() {
        val filter = EntryQuery(checklists = true)
        for (state in listOf("checked", "unchecked")) {
            val style = """{"list":"$state"}"""
            val last = RichDocument(listOf(DeltaRun("Task")), style)
            assertTrue(filter.matchesLocal(moment.copy(rich = last)))
            val earlier = RichDocument(listOf(DeltaRun("Task"), DeltaRun("\n", style), DeltaRun("Next")))
            assertTrue(filter.matchesLocal(moment.copy(rich = earlier)))
        }
        assertFalse(filter.matchesLocal(moment.copy(rich = RichDocument.plain("Task"))))
    }
}
