package app.linesikeep.android

import java.time.ZoneId
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TransferOptionsTest {
    @Test fun transferInstantsRespectExplicitOffsetsAndDefaultToUtcAcrossDaylightSaving() {
        val zone = ZoneId.of("Europe/Berlin")
        val before = transferTimeInZone("2026-03-29T00:30:00Z", zone)
        assertEquals("2026-03-29T01:30", before?.toLocalDateTime().toString())
        assertEquals(before, transferTimeInZone("2026-03-29 00:30:00", zone))
        val after = transferTimeInZone("2026-03-29T03:30:15.4321+02:00", zone)
        assertEquals("2026-03-29T03:30:15.432100", after?.toLocalDateTime().toString())
        assertNull(transferTimeInZone("unknown", zone))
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
