package app.linesikeep.android

import java.net.URLEncoder
import java.time.LocalDate

internal data class EntryQuery(
    val text: String = "",
    val moodIds: Set<String> = emptySet(),
    val days: ClosedRange<LocalDate>? = null,
    val tagIds: Set<String> = emptySet(),
    val photos: Boolean = false,
    val checklists: Boolean = false,
    val journal: String? = null,
    val personIds: Set<String> = emptySet(),
    val activityIds: Set<String> = emptySet(),
    val allPeople: Boolean = false,
    val goal: String? = null,
    val tagNames: Set<String> = emptySet(),
) {
    init { require(days == null || !days.isEmpty()) }

    fun url(cursor: String?) = buildString {
        append("/moments?include_media=thumbnails&limit=").append(if (checklists) 16 else 50)
        fun parameter(key: String, value: String) {
            append('&').append(key).append('=').append(URLEncoder.encode(value, Charsets.UTF_8.name()))
        }
        if (text.isNotEmpty()) parameter("search", text)
        journal?.let { parameter("journal_id", it) }
        goal?.let { parameter("goal_id", it) }
        for (id in moodIds.sorted()) parameter("mood_ids", id)
        for (id in tagIds.sorted()) parameter("tag_ids", id)
        for (id in activityIds.sorted()) parameter("activity_ids", id)
        for (id in personIds.sorted()) parameter("person_ids", id)
        if (personIds.isNotEmpty()) parameter("people_match", if (allPeople) "all" else "any")
        days?.let { parameter("start_date", it.start.toString()); parameter("end_date", it.endInclusive.toString()) }
        if (cursor != null) append(cursor)
    }

    fun matchesLocal(moment: Moment): Boolean {
        if (days != null && moment.date !in days) return false
        if (journal != null && journal != moment.journalId || goal != null && goal !in moment.goals) return false
        if (personIds.isNotEmpty()) {
            val matches = if (allPeople) moment.people.keys.containsAll(personIds) else personIds.any(moment.people::containsKey)
            if (!matches) return false
        }
        if (activityIds.isNotEmpty() && activityIds.none(moment.activities::containsKey)) return false
        if (moodIds.isNotEmpty() && moodIds.none { it == moment.moodId || it in moment.linkedMoodIds }) return false
        if (tagIds.isNotEmpty() || tagNames.isNotEmpty()) {
            val matches = if (moment.tags.isEmpty()) moment.tagNames.any(tagNames::contains) else tagIds.any(moment.tags::containsKey)
            if (!matches) return false
        }
        if (photos && moment.photos.none { it.image } || checklists && moment.rich?.hasChecklist() != true) return false
        return text.isEmpty() || listOf(moment.title, moment.body, moment.note).any { it.contains(text, ignoreCase = true) }
    }
}
