package app.linesikeep.android

import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

internal data class TrashedMoment(val id: String, val removedAt: Long, val moment: Moment)
internal class TrashEditConflict : IOException()
internal class TrashTransferConflict : IOException()

internal object LocalTrashChanges {
    val revision = MutableStateFlow(0L)
    private val editors = java.util.WeakHashMap<Any, String>()
    private var moving: String? = null

    // The first recovery write can lag behind opening an editor in another window.
    @Synchronized fun beginEdit(window: Any, id: String, seen: Long): Boolean {
        if (moving == id || seen != revision.value) return false
        editors[window] = id
        return true
    }

    @Synchronized fun endEdit(window: Any) { editors.remove(window) }

    // Moves are serialized by the storage lock. Never block the UI lock on disk I/O.
    fun commitMove(id: String, write: () -> Unit) {
        synchronized(this) {
            if (id in editors.values) throw TrashEditConflict()
            moving = id
        }
        try { write() } finally { synchronized(this) { moving = null } }
    }
}

// Missing on older installations. A malformed collection must never look empty to media cleanup.
private fun JSONObject.trashRows(): List<JSONObject> =
    if (has("trash")) getJSONArray("trash").objects() else emptyList()

internal fun JSONObject.trashedMoments(): List<JSONObject> = trashRows().map { it.getJSONObject("moment") }

internal fun JSONObject.trashMomentIds(): Set<String> = trashedMoments().mapTo(mutableSetOf()) { it.getString("id") }

private fun JSONObject.trashItem() = TrashedMoment(
    getString("trashId"), getLong("removedAt"), getJSONObject("moment").toMoment(),
)

internal fun JSONObject.listTrash(): List<TrashedMoment> =
    trashRows().map { it.trashItem() }.sortedByDescending { it.removedAt }

/** Move the original JSON, including fields that a Moment cannot represent. Caller commits both arrays together. */
internal fun JSONObject.moveToTrash(expected: Moment): TrashedMoment {
    val rows = getJSONArray("moments").objects().toMutableList()
    val row = checkNotNull(rows.singleOrNull { it.getString("id") == expected.id })
    // A device entry has no server revision. Check the content that the user actually confirmed.
    check(row.toMoment() == expected && expected.id !in trashMomentIds())
    val item = JSONObject().put("trashId", UUID.randomUUID().toString())
        .put("removedAt", System.currentTimeMillis()).put("moment", row)
    rows.remove(row)
    put("moments", JSONArray(rows))
    put("trash", JSONArray(listOf(item) + trashRows()))
    return item.trashItem()
}

internal fun JSONObject.takeFromTrash(expected: TrashedMoment, restore: Boolean): JSONObject {
    val trash = trashRows().toMutableList()
    val item = checkNotNull(trash.singleOrNull { it.getString("trashId") == expected.id })
    // An old Undo or confirmation cannot affect a subsequent removal of the same original.
    check(item.trashItem() == expected)
    val row = item.getJSONObject("moment")
    val rows = getJSONArray("moments").objects()
    check(rows.none { it.getString("id") == expected.moment.id })
    trash.remove(item)
    check(trash.none { it.getJSONObject("moment").getString("id") == expected.moment.id })
    put("trash", JSONArray(trash))
    if (restore) put("moments", JSONArray(listOf(row) + rows))
    return row
}
