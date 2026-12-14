package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ContextChoiceTest {
    @Test fun legacyDraftsKeepContextChangesAndWriteStableKeys() {
        val legacyKinds = mapOf(
            "Tags" to "tags",
            "Personen" to "people",
            "Aktivitäten" to "activities",
            "Ort" to "place",
            "Wetter" to "weather",
        )
        for ((legacy, canonical) in legacyKinds) {
            val item = JSONObject().put("kind", legacy).put("id", "sample")
                .put("name", "User-provided label").put("remove", true).put("data", "payload")
            val loaded = ContextChoice.fromJson(item)
            assertEquals(ContextChoice(canonical, "sample", "User-provided label", true, "payload"), loaded)
            assertEquals(canonical, loaded.json().getString("kind"))
            assertEquals(loaded, ContextChoice.fromJson(loaded.json()))
        }
    }
}
