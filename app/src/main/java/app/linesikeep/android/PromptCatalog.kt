package app.linesikeep.android

import org.json.JSONObject
import java.time.LocalDate

// Stable order within each of the eight independent writing themes.
internal val promptResources = listOf(
    R.string.lik_window_1, R.string.lik_window_2, R.string.lik_window_3, R.string.lik_window_4,
    R.string.lik_window_5, R.string.lik_window_6, R.string.lik_window_7, R.string.lik_window_8,
    R.string.lik_window_9, R.string.lik_window_10, R.string.lik_window_11, R.string.lik_window_12,
    R.string.lik_window_13, R.string.lik_window_14, R.string.lik_window_15, R.string.lik_window_16,
    R.string.lik_pockets_1, R.string.lik_pockets_2, R.string.lik_pockets_3, R.string.lik_pockets_4,
    R.string.lik_pockets_5, R.string.lik_pockets_6, R.string.lik_pockets_7, R.string.lik_pockets_8,
    R.string.lik_pockets_9, R.string.lik_pockets_10, R.string.lik_pockets_11, R.string.lik_pockets_12,
    R.string.lik_pockets_13, R.string.lik_pockets_14, R.string.lik_pockets_15, R.string.lik_pockets_16,
    R.string.lik_routes_1, R.string.lik_routes_2, R.string.lik_routes_3, R.string.lik_routes_4,
    R.string.lik_routes_5, R.string.lik_routes_6, R.string.lik_routes_7, R.string.lik_routes_8,
    R.string.lik_routes_9, R.string.lik_routes_10, R.string.lik_routes_11, R.string.lik_routes_12,
    R.string.lik_routes_13, R.string.lik_routes_14, R.string.lik_routes_15, R.string.lik_routes_16,
    R.string.lik_voices_1, R.string.lik_voices_2, R.string.lik_voices_3, R.string.lik_voices_4,
    R.string.lik_voices_5, R.string.lik_voices_6, R.string.lik_voices_7, R.string.lik_voices_8,
    R.string.lik_voices_9, R.string.lik_voices_10, R.string.lik_voices_11, R.string.lik_voices_12,
    R.string.lik_voices_13, R.string.lik_voices_14, R.string.lik_voices_15, R.string.lik_voices_16,
    R.string.lik_table_1, R.string.lik_table_2, R.string.lik_table_3, R.string.lik_table_4,
    R.string.lik_table_5, R.string.lik_table_6, R.string.lik_table_7, R.string.lik_table_8,
    R.string.lik_table_9, R.string.lik_table_10, R.string.lik_table_11, R.string.lik_table_12,
    R.string.lik_table_13, R.string.lik_table_14, R.string.lik_table_15, R.string.lik_table_16,
    R.string.lik_hands_1, R.string.lik_hands_2, R.string.lik_hands_3, R.string.lik_hands_4,
    R.string.lik_hands_5, R.string.lik_hands_6, R.string.lik_hands_7, R.string.lik_hands_8,
    R.string.lik_hands_9, R.string.lik_hands_10, R.string.lik_hands_11, R.string.lik_hands_12,
    R.string.lik_hands_13, R.string.lik_hands_14, R.string.lik_hands_15, R.string.lik_hands_16,
    R.string.lik_intervals_1, R.string.lik_intervals_2, R.string.lik_intervals_3, R.string.lik_intervals_4,
    R.string.lik_intervals_5, R.string.lik_intervals_6, R.string.lik_intervals_7, R.string.lik_intervals_8,
    R.string.lik_intervals_9, R.string.lik_intervals_10, R.string.lik_intervals_11, R.string.lik_intervals_12,
    R.string.lik_intervals_13, R.string.lik_intervals_14, R.string.lik_intervals_15, R.string.lik_intervals_16,
    R.string.lik_postcards_1, R.string.lik_postcards_2, R.string.lik_postcards_3, R.string.lik_postcards_4,
    R.string.lik_postcards_5, R.string.lik_postcards_6, R.string.lik_postcards_7, R.string.lik_postcards_8,
    R.string.lik_postcards_9, R.string.lik_postcards_10, R.string.lik_postcards_11, R.string.lik_postcards_12,
    R.string.lik_postcards_13, R.string.lik_postcards_14, R.string.lik_postcards_15, R.string.lik_postcards_16,
)

internal fun JSONObject.toPrompt() = Prompt(getString("text"), textOrNull("id"), !isNull("user_id"))

internal fun dailyQuestion(date: LocalDate): Int {
    // A stride of 17 rotates between themes and is coprime to the 128 questions.
    val index = Math.floorMod(date.toEpochDay() * 17, promptResources.size.toLong())
    return promptResources[index.toInt()]
}

internal fun Snapshot.devicePrompt() = Prompt(tr(dailyQuestion(todayInJournalZone())))

internal fun Snapshot.dailyPrompt(): Prompt =
    if (prompt.id != null || prompt.personal) prompt else devicePrompt()
