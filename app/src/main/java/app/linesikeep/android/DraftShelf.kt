package app.linesikeep.android

import org.json.JSONArray
import org.json.JSONObject

/** The saved drafts and in-progress editor share one atomic commit, including upload checkpoints. */
internal data class DraftShelf(val saved: List<JSONObject>, val recovery: JSONObject?) {
    fun store(row: JSONObject, autosave: Boolean): DraftShelf {
        if (autosave) return copy(recovery = row)
        val id = row.id()
        return DraftShelf(listOf(row) + saved.filterNot { it.id() == id }, recovery?.takeUnless { it.id() == id })
    }

    fun discard(id: String, recoveryOnly: Boolean): DraftShelf = DraftShelf(
        if (recoveryOnly) saved else saved.filterNot { it.id() == id },
        recovery?.takeUnless { it.id() == id },
    )

    fun json() = JSONObject().put("draft_schema", 2).put("drafts", JSONArray(saved)).put("recovery", recovery)

    companion object {
        fun decode(file: JSONObject?, oldRecovery: JSONObject?): DraftShelf {
            if (file != null && file.has("draft_schema")) {
                require(file.getInt("draft_schema") == 2)
                return DraftShelf(file.getJSONArray("drafts").objects(),
                    if (file.isNull("recovery")) null else file.getJSONObject("recovery"))
            }
            // Legacy versions did not record which editing session owned the recovery file.
            // If the contents differ, keep both versions during migration.
            val preserveBoth = file != null && oldRecovery != null &&
                file.id() == "legacy-slot" && oldRecovery.id() == "legacy-slot" &&
                file.toString() != oldRecovery.toString()
            val recovery = if (preserveBoth) JSONObject(oldRecovery.toString()).put("draft_id", "legacy-recovery") else oldRecovery
            return DraftShelf(listOfNotNull(file), recovery)
        }

        private fun JSONObject.id() = textOrNull("draft_id") ?: "legacy-slot"
    }
}
