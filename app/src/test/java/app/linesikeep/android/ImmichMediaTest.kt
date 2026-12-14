package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ImmichMediaTest {
    @Test fun mixedAssetsKeepTypeForBothPreviewAndServerImport() {
        val row = JSONObject().put("id", "media-id").put("title", "Morning")
            .put("thumb_url", "/thumbnail").put("original_url", "/original")
        for (type in listOf("IMAGE", "VIDEO")) {
            val item = requireNotNull(ImmichAsset.fromServer(row.put("type", type)))
            assertEquals(type == "IMAGE", item.photo)
            val attachment = item.asAttachment()
            assertEquals(type.lowercase(), attachment.mediaKind)
            assertEquals(type == "IMAGE", attachment.image)
            assertEquals("/original", attachment.original)
            assertEquals("/thumbnail", attachment.thumbnail)
            assertEquals("media-id", attachment.immichId)
            val metadata = item.importMetadata()
            assertEquals(type, metadata.getString("type"))
            assertEquals("media-id", metadata.getString("id"))
            assertFalse(metadata.has("original_url"))
        }
        assertNull(ImmichAsset.fromServer(row.put("type", "OTHER")))
        assertNull(ImmichAsset.fromServer(row.put("type", "AUDIO")))
    }
}
