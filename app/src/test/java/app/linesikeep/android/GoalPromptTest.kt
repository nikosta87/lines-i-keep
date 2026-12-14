package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GoalPromptTest {
    @Test fun editSendsOnlyChangedFieldsAndExplicitlyClearsOptionalLinks() {
        val goal = GoalFields.read(JSONObject("""{"id":"g","activity_id":"a","category_id":"c","reminder_time":"08:15","title":"Walk","target_count":2}"""))
        assertEquals(0, goal.changes(goal, false).length())
        val changes = goal.copy(category = null, reminder = null, paused = true).changes(goal, false)
        assertEquals(setOf("category_id", "reminder_time", "is_paused"), changes.keys().asSequence().toSet())
        assertTrue(changes.isNull("category_id"))
        assertTrue(changes.isNull("reminder_time"))
        assertTrue(changes.getBoolean("is_paused"))
    }

    @Test fun creatingAvoidGoalUsesServerFieldNamesAndIgnoresPresentationFields() {
        val base = GoalFields.read(JSONObject())
        val patch = base.copy(title = " Snack ", type = "avoid", activity = "food", frequency = "weekly").changes(base, true)
        assertEquals("avoid", patch.getString("goal_type"))
        assertEquals("Snack", patch.getString("title"))
        assertEquals("food", patch.getString("activity_id"))
        assertEquals("weekly", patch.getString("frequency_type"))
    }

    @Test fun goalStylePreservesOriginalAlphaAndUnknownIconsWhenEditingOtherFields() {
        val row = JSONObject().put("icon", "future-icon").put("color_value", 0x7f112233)
        assertEquals(0, JSONObject().apply { putGoalStyle(row, "#112233", "future-icon") }.length())
        val removed = JSONObject().apply { putGoalStyle(row, "", null) }
        assertEquals(setOf("color_value", "icon"), removed.keys().asSequence().toSet())
        assertTrue(removed.isNull("color_value"))
        assertTrue(removed.isNull("icon"))
    }

    @Test fun filteredShuffleSamplesServerTotalAndPreservesAllFilters() {
        val filters = PromptFilters("one & two", "a/b", "4", "6-10")
        val path = filters.randomPath(134) { bound -> bound - 1 }
        assertEquals("/prompts/?category=a%2Fb&difficulty_level=4&q=one+%26+two&min_minutes=6&max_minutes=10&offset=133&limit=1", path)
        assertEquals("/prompts/random?category=a%2Fb&difficulty_level=4", filters.copy(query = "", duration = null).randomPath(134))
        assertFalse(filters.copy(duration = "16").path().contains("max_minutes"))
    }

    @Test fun goalFeedbackUsesNewIdsWithoutRenotifyingForRenames() {
        assertEquals(listOf("New"), newlyCompletedGoals(mapOf("1" to "Old"), mapOf("1" to "Renamed", "2" to "New")))
        assertTrue(newlyCompletedGoals(mapOf("1" to "Old"), emptyMap()).isEmpty())
    }
}
