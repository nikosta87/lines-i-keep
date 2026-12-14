package app.linesikeep.android

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LocalPhotoReferencesTest {
    @Test fun collectsEveryDraftAndLegacyRecoveryIncludingEmbedOnlyPhotos() {
        val references = LocalPhotoReferences()
        references.collectShelf(JSONObject("""{
          "draft_schema":2,"drafts":[{"picks":[{"id":"draft-photo"}]},
          {"savedMoment":{"media":[{"local":{"id":"existing-photo"}}]}}],
          "recovery":{"removals":[{"local":{"id":"removed-photo"}}],"pending_post":{"pick":"upload"}}
        }"""))
        references.collectShelf(JSONObject("""{"delta":{"ops":[{"insert":{"image":"journiv-pending:file/embed"}}]}}"""))
        references.collectMoment(JSONObject("""{"entry":{"content_delta":{"ops":[{"insert":{"image":{"id":"demo"}}}]}}}"""))
        assertEquals(setOf("draft-photo", "existing-photo", "removed-photo", "upload", "embed", "demo"), references.ids)
    }

    @Test fun malformedReferenceContainersAbortCollection() {
        for (row in listOf("""{"picks":"invalid"}""", """{"draft_schema":2,"drafts":[],"recovery":"invalid"}""")) {
            assertThrows(JSONException::class.java) { LocalPhotoReferences().collectShelf(JSONObject(row)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            LocalPhotoReferences().collectShelf(JSONObject("""{"draft_schema":3}"""))
        }
    }
}
