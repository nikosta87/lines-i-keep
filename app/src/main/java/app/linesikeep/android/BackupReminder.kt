package app.linesikeep.android

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Device copies always include attachments. An account scope names the selected journal IDs. */
internal data class BackupScope(val drafts: Boolean, val journals: Set<String>, val media: Boolean) {
    init {
        require(journals.none(String::isBlank))
        require(if (journals.isEmpty()) media else !drafts)
    }

    fun covers(required: BackupScope): Boolean =
        journals.isEmpty() == required.journals.isEmpty() && journals.containsAll(required.journals) &&
            (drafts || !required.drafts) && (media || !required.media)

    fun json() = JSONObject().put("drafts", drafts).put("journals", JSONArray(journals.sorted())).put("media", media)

    companion object {
        fun read(data: JSONObject): BackupScope {
            val ids = data.getJSONArray("journals")
            return BackupScope(data.getBoolean("drafts"), List(ids.length()) { ids.getString(it) }.toSet(),
                data.getBoolean("media"))
        }
    }
}

internal data class BackupReminder(val scope: BackupScope, val lastMatching: Long, val snoozeUntil: Long = 0) {
    init {
        require(lastMatching > 0 && snoozeUntil >= 0)
    }

    fun after(completed: BackupScope?, now: Long) =
        if (completed?.covers(scope) == true) copy(lastMatching = now, snoozeUntil = 0) else this

    fun json() = JSONObject().put("scope", scope.json()).put("lastMatching", lastMatching).put("snoozeUntil", snoozeUntil)

    companion object {
        fun read(data: JSONObject) = BackupReminder(BackupScope.read(data.getJSONObject("scope")),
            data.getLong("lastMatching"), data.getLong("snoozeUntil"))
    }
}

/** Elapsed 24-hour periods, unaffected by daylight saving or the diary's time zone. */
internal fun BackupStatus.reminderDue(now: Long): Boolean {
    val rule = reminder ?: return false
    return !unavailable && !failed && skipped == 0 && linked == 0 && last in 1..now &&
        now >= rule.snoozeUntil && now - rule.lastMatching >= TimeUnit.DAYS.toMillis(14)
}

internal fun BackupStatus.withReminder(enabled: Boolean, now: Long): BackupStatus {
    check(!unavailable && enabled == (reminder == null))
    if (!enabled) return copy(reminder = null)
    check(last in 1..now)
    return copy(reminder = BackupReminder(checkNotNull(lastScope), last))
}

internal fun BackupStatus.snoozed(now: Long): BackupStatus {
    check(reminderDue(now))
    return copy(reminder = checkNotNull(reminder).copy(snoozeUntil = Math.addExact(now, TimeUnit.DAYS.toMillis(7))))
}
