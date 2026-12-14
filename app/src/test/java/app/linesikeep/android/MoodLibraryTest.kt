package app.linesikeep.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MoodLibraryTest {
    private val source = JSONObject().put("id", "g").put("name", "Library")
        .put("color_value", 0x7f11aa22L)
        .put("moods", JSONArray().put(JSONObject().put("id", "a")).put(JSONObject().put("id", "b")))

    @Test fun changingMetadataPreservesExistingAlphaAndMemberships() {
        source.put("icon", "old-client-icon")
        val patch = moodDefinitionPayload(source, true, "Renamed", 3, "#11aa22", listOf("a", "b"))
        assertEquals(setOf("name"), patch.keys().asSequence().toSet())
        val clearIcon = moodDefinitionPayload(source, true, "Library", 3, "#11aa22", listOf("a", "b"), null)
        assertTrue(clearIcon.has("icon") && clearIcon.isNull("icon"))
    }

    @Test fun writesUnsignedOpaqueArgbAndExplicitlyClearsGroupColorAndMembers() {
        val patch = moodDefinitionPayload(JSONObject(), false, "Joy", 5, " 123abc ", emptyList())
        assertEquals(0xff123abcL, patch.getLong("color_value"))
        assertEquals(5, patch.getInt("score"))
        val clear = moodDefinitionPayload(source, true, "Library", 3, "", emptyList())
        assertTrue(clear.has("color_value") && clear.isNull("color_value"))
        assertEquals(0, clear.getJSONArray("mood_ids").length())
    }

    @Test fun rejectsUnsupportedMoodColorRemovalAndMalformedRgb() {
        assertThrows(IllegalArgumentException::class.java) { moodDefinitionPayload(source, false, "Joy", 4, "", emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { moodDefinitionPayload(source, true, "Joy", 4, "#zz0000", emptyList()) }
    }

    @Test fun preservesServerMembershipOrderAndUsesTypedReorderBodies() {
        val moved = moveMoodItem(moodMembers(source), 1, 0)
        assertEquals(listOf("b", "a"), moved)
        val edited = moodDefinitionPayload(source, true, "Library", 3, "#11AA22", moved)
        assertEquals("[\"b\",\"a\"]", edited.getJSONArray("mood_ids").toString())
        assertEquals("b", moodOrderPayload(moved, false).getJSONArray("mood_ids").getString(0))
        val updates = moodOrderPayload(moved, true).getJSONArray("updates")
        assertEquals("b", updates.getJSONObject(0).getString("id"))
        assertEquals(1, updates.getJSONObject(1).getInt("position"))
    }
}
