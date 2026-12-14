package app.linesikeep.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MediaRepairTest {
    @Test fun queuedJobAndEmptyRepairAreDifferentResults() {
        val json = JSONObject().put("status", "accepted").put("scheduled_count", 3)
        assertEquals(RepairOutcome.Scheduled(3), repairResponse(null, json))
        assertThrows(IllegalArgumentException::class.java) { repairResponse(null, json.put("status", "completed")) }
        assertEquals(RepairOutcome.NothingMissing, repairResponse(null, json.put("scheduled_count", 0)))
    }

    @Test fun momentRepairAcceptsOnlyTheRequestedIdAndNeverGuessesCounts() {
        val row = JSONObject().put("moment_id", "m").put("message", "Processed 0 media files")
        assertEquals(RepairOutcome.MomentProcessed(0), repairResponse("m", row))
        assertEquals(RepairOutcome.MomentProcessed(null), repairResponse("m", row.put("message", "Processed request")))
        assertThrows(IllegalArgumentException::class.java) { repairResponse("other", row) }
    }

    @Test fun selectionIncludesCheckInsAndVideosWithoutSignedThumbnails() {
        val row = JSONObject().put("id", "moment").put("note", "Check-in").put("logged_date_tz", "2026-11-30")
        fun media(kind: String) = JSONArray().put(JSONObject().put("id", "attachment").put("media_type", kind))
        assertNull(RepairMoment.from(row.put("media", media("audio"))))
        assertEquals("moment", RepairMoment.from(row.put("media", media("video")))?.id)
        assertEquals("Check-in", RepairMoment.from(row.put("media", media("image")))?.name)
    }
}
