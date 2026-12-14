package app.linesikeep.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackupOwnershipTest {
    @Test fun deviceDraftSelectionExcludesPendingWorkEvenWithAnUnknownStatus() {
        val local = JSONObject().put("draft_id", "private").put("immich", JSONArray())
        assertTrue(local.isPrivateDeviceDraft())
        for ((key, value) in listOf(
            "send_ticket" to "pending", "send_status" to "future-version", "pending_post" to JSONObject(),
            "server_draft_intent" to true, "import_unconfirmed" to true, "immich" to JSONArray().put(JSONObject()),
        )) {
            assertFalse(key, JSONObject(local.toString()).put(key, value).isPrivateDeviceDraft())
        }
    }

    @Test fun previewDistinguishesOldDeviceFilesFromServerMediaAndRejectsInvalidScope() {
        val manifest = JSONObject().put("files", JSONArray().put("photo"))
        fun preview() = RestorePreview(RestoreCount(1, 0, 0), 1, manifest, ByteArray(32))
        val old = preview()
        assertFalse(old.fromServer)
        assertTrue(old.includeMedia)
        assertEquals(1, old.media)
        manifest.put("source", "journiv").put("include_media", true).put("skipped_media", 2).put("linked_media", 3)
        val remote = preview()
        assertTrue(remote.fromServer)
        assertEquals(2, remote.skippedMedia)
        assertEquals(3, remote.linkedMedia)
        manifest.put("include_media", false)
        assertThrows(IllegalArgumentException::class.java) { preview() }
        manifest.put("files", JSONArray())
        assertFalse(preview().includeMedia)
        manifest.put("source", "unknown")
        assertThrows(IllegalArgumentException::class.java) { preview() }
    }
}
