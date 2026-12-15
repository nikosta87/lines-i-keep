package app.linesikeep.android

import org.json.JSONObject

// These are display aliases for the exact starter names. Never translate arbitrary names
// globally: a person, a tag or a journal can have the same name as an activity.
private val moodLabels = mapOf(
    "Awesome" to R.string.starter_awesome, "Good" to R.string.text_good, "Meh" to R.string.starter_meh,
    "Bad" to R.string.starter_bad, "Awful" to R.string.starter_awful,
    "Happy" to R.string.text_happy, "Sad" to R.string.text_sad, "Calm" to R.string.text_calm,
    "Excited" to R.string.text_excited, "Anxious" to R.string.starter_anxious, "Tired" to R.string.text_tired,
    "Neutral" to R.string.text_neutral, "Angry" to R.string.text_angry, "Worried" to R.string.text_worried,
)
private val activityLabels = mapOf(
    "Steps" to R.string.starter_steps, "Sleep" to R.string.starter_sleep, "Exercise" to R.string.starter_exercise,
    "Work" to R.string.starter_work, "Family" to R.string.m8_cat_family, "Journaling" to R.string.starter_journaling,
)

internal fun LibrarySection.labelFor(raw: String): String {
    val resource = when (this) {
        LibrarySection.Moods -> moodLabels[raw]
        LibrarySection.MoodGroups -> if (raw == "Daily Moods") R.string.starter_mood_group else null
        LibrarySection.Activities -> activityLabels[raw]
        LibrarySection.ActivityGroups -> when (raw) {
            "Wellness" -> R.string.starter_wellness
            "Life Flow" -> R.string.starter_life
            else -> null
        }
        LibrarySection.Goals -> if (raw == "Journal 5 days this week") R.string.starter_goal else null
        LibrarySection.GoalCategories -> if (raw == "Mindfulness") R.string.m8_cat_mindfulness else null
        else -> null
    }
    return resource?.let { tr(it) } ?: raw
}

internal fun LibrarySection.displayName(row: JSONObject) = labelFor(row.optString(field))

// A change of color, position or group must not rename the record on the server.
internal fun LibrarySection.nameForSave(row: JSONObject, input: String): String {
    val raw = row.optString(field)
    return if (input.trim() == labelFor(raw)) raw else input.trim()
}

internal val Mood.label: String get() = when (id) {
    "great" -> tr(R.string.text_very_good)
    "good" -> tr(R.string.text_good)
    "okay" -> tr(R.string.text_okay)
    "low" -> tr(R.string.text_low)
    "hard" -> tr(R.string.text_struggling)
    else -> LibrarySection.Moods.labelFor(name)
}

// Earlier device diaries saved starter titles in the language selected at creation.
internal val Journal.label: String get() = when {
    id == "personal" && name in setOf("Personal", "Persönlich") -> tr(R.string.text_personal)
    id == "gratitude" && name in setOf("Gratitude", "Dankbarkeit") -> tr(R.string.text_gratitude)
    else -> name
}

internal fun Journal.matchesLocalTitle(title: String) =
    name.equals(title, ignoreCase = true) || label.equals(title, ignoreCase = true)

internal fun contextLabel(kind: String, raw: String) =
    if (kind == ContextKind.ACTIVITIES) LibrarySection.Activities.labelFor(raw) else raw

internal fun Moment.readerLabels(): List<String> {
    val otherNames = tagNames + people.values
    return (labels.filter { it !in activities.values || it in otherNames } +
        activities.values.map { LibrarySection.Activities.labelFor(it) }).distinct()
}

internal fun goalLogLabel(raw: String) = when (raw) {
    "success" -> tr(R.string.starter_completed)
    "fail" -> tr(R.string.starter_failed)
    "skipped" -> tr(R.string.starter_skipped)
    else -> raw
}

// Journiv searches the stored English name. Merge starter matches on the first page
// without changing offsets or excluding a custom activity with the translated name.
internal suspend fun JournalModel.activityMatches(term: String, page: List<JSONObject>): List<JSONObject> {
    val query = term.trim()
    if (query.isBlank()) return page
    val aliases = activityLabels.filter { (name, label) ->
        !name.contains(query, true) && tr(label).contains(query, true)
    }.keys
    if (aliases.isEmpty()) return page
    val extra = aliases.flatMap { name ->
        api("/activities?limit=200&search=$name").rows().filter { it.optString("name") == name }
    }
    return (extra + page).distinctBy { it.recordId }
}
