package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class TrashArchiveTransferTest {
    private val date = LocalDate.of(2026, 12, 14)
    private fun moment(id: String) = Moment(id, date)
    private fun diary(vararg ids: String) = Snapshot(ids.map(::moment), emptyList(), emptyList(), Prompt(""))

    @Test fun archivedEditsBelongToTheirOriginalMomentRegardlessOfDraftId() {
        val trash = setOf("removed")
        val row = JSONObject().put("draft_id", "removed")
        assertFalse(row.editsTrashedMoment(trash))
        row.put("savedMoment", JSONObject.NULL)
        assertFalse(row.editsTrashedMoment(trash))
        row.put("savedMoment", JSONObject().put("id", "active"))
        assertFalse(row.editsTrashedMoment(trash))
        row.put("draft_id", "recovered-version").put("savedMoment", JSONObject().put("id", "removed"))
        assertTrue(row.editsTrashedMoment(trash))
        assertFalse(row.editsTrashedMoment(emptySet()))
        row.put("savedMoment", JSONObject())
        assertThrows(org.json.JSONException::class.java) { row.editsTrashedMoment(trash) }
    }

    @Test fun copyConfirmationCannotBeReusedAfterSwappingLiveAndTrashedRows() {
        val offer = DiaryOffer("account", "user@example.test", listOf("first", "second"), 0)
        assertEquals(2, offer.entries)
        assertTrue(offer.matches(diary("first", "second").moments))
        assertFalse(offer.matches(diary("first", "restored").moments))
        assertFalse(offer.matches(diary("second").moments))
        val retry = offer.copy(completed = 1)
        assertTrue(retry.matches(diary("second").moments))
        assertFalse(retry.matches(diary("restored").moments))
        assertFalse(retry.matches(emptyList()))
    }

    @Test fun receiptsSurviveRemovalAndOnlyLiveRowsMayResumeACheckpoint() {
        val history = JSONObject()
            .put("copied", JSONObject().put("remote", "receipt"))
            .put("unfinished", JSONObject().put("draft", JSONObject()))
        val before = history.toString()
        assertTrue(diary().pendingTransfer(history).isEmpty())
        assertTrue(diary("copied").pendingTransfer(history).isEmpty())
        assertEquals(listOf("unfinished", "new"), diary("copied", "unfinished", "new")
            .pendingTransfer(history).map { it.id })
        assertEquals(before, history.toString())
    }
}
