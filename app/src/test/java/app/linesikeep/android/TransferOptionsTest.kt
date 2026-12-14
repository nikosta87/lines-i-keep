package app.linesikeep.android

import java.time.ZoneId
import java.util.Locale
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TransferOptionsTest {
    @Test fun transferDatesRespectTheAccountZoneClockAndDaylightSavingTransition() {
        val berlin = TransferTime(ZoneId.of("Europe/Berlin"), Locale.GERMANY, true)
        val losAngeles = TransferTime(ZoneId.of("America/Los_Angeles"), Locale.US, false)
        val before = "2026-03-29T00:30:00Z"
        assertEquals("29.03.2026 · 01:30", berlin.format(before))
        assertEquals("29.03.2026 · 03:30", berlin.format("2026-03-29T03:30:15.4321+02:00"))
        assertEquals("Mar 28, 2026 · 5:30 PM", losAngeles.format(before))
        assertEquals(berlin.format(before), berlin.format("2026-03-29 00:30:00"))
        assertEquals("unknown", berlin.format("unknown"))
    }

    @Test fun zoneQueriesMatchAccentsSpacesAndTheOriginalZoneId() {
        assertEquals("zurich", "  Zürich ".zoneSearchKey())
        assertEquals("america new york", "America/New_York".zoneSearchKey())
        assertEquals("utc-05:00", "UTC−05:00".zoneSearchKey())
    }

    @Test fun selectedExportNeverWidensAnEmptySelectionToAllJournals() {
        assertTrue(runCatching { exportRequest(false, emptyList(), true) }.isFailure)
        val selected = exportRequest(false, listOf("travel", "travel"), false)
        assertEquals("journal", selected.getString("export_type"))
        assertEquals(1, selected.getJSONArray("journal_ids").length())
        assertFalse(selected.getBoolean("include_media"))
        assertFalse(exportRequest(true, listOf("travel"), true).has("journal_ids"))
    }

    @Test fun editingPublicSlugPreservesIndexingUnlessExplicitlyChanged() {
        val original = JSONObject().put("slug", "old").put("is_indexed", true)
        val rename = publishingChanges(original, "new-name", true)
        assertEquals("new-name", rename.getString("slug"))
        assertFalse(rename.has("is_indexed"))
        val privacy = publishingChanges(original, "old", false)
        assertFalse(privacy.has("slug"))
        assertFalse(privacy.getBoolean("is_indexed"))
    }
}
