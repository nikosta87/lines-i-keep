package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DraftShelfTest {
    private fun row(id: String, text: String) = JSONObject().put("draft_id", id).put("body", text)

    @Test fun replacingOneDraftOrDeletingItKeepsTheOther() {
        val shelf = DraftShelf(emptyList(), null).store(row("A", "original A"), false)
            .store(row("B", "original B"), false).store(row("A", "revised A"), false)
        val restored = DraftShelf.decode(JSONObject(shelf.json().toString()), null)
        assertEquals(listOf("revised A", "original B"), restored.saved.map { it.getString("body") })
        val active = restored.store(row("B", "typing B"), true)
        assertEquals("typing B", active.discard("A", false).recovery!!.getString("body"))
        assertEquals("original B", active.discard("A", false).saved.single().getString("body"))
        assertNull(active.discard("B", true).recovery)
        assertEquals(2, active.discard("B", true).saved.size)
    }

    @Test fun differentLegacyVersionsBothSurviveAndRecoveryIsNotReplayedAfterAnUploadCheckpoint() {
        val old = DraftShelf.decode(JSONObject().put("body","old"), JSONObject().put("body","last keystroke"))
        val promoted = old.store(old.recovery!!, false).store(row("B","new"), false)
        assertEquals(listOf("new","last keystroke","old"), promoted.saved.map { it.getString("body") })
        val inProgress = promoted.store(row("B","obsolete recovery"), true)
        val sent = inProgress.store(row("B","upload checkpoint"), false)
        assertNull(DraftShelf.decode(sent.json(), old.recovery).recovery)
        assertEquals("upload checkpoint", sent.saved.first().getString("body"))
    }

    @Test fun identicalLegacyFilesProduceOneDraft() {
        val old = DraftShelf.decode(JSONObject().put("body", "same"), JSONObject().put("body", "same"))
        assertEquals(1, old.store(old.recovery!!, false).saved.size)
    }
}
