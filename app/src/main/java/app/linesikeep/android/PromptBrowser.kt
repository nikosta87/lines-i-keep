package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.random.Random

internal data class PromptFilters(val query: String, val category: String?, val level: String?, val duration: String?) {
    fun path(random: Boolean = false, offset: Int = 0, limit: Int = 30): String {
        val params = mutableListOf<String>()
        fun add(key: String, value: String?) {
            if (!value.isNullOrBlank()) params += key + "=" + URLEncoder.encode(value, "UTF-8")
        }
        add("category", category)
        add("difficulty_level", level)
        if (!random) {
            add("q", query.trim())
            add("min_minutes", duration?.substringBefore('-'))
            add("max_minutes", duration?.substringAfter('-', "")?.ifEmpty { null })
            add("offset", offset.toString())
            add("limit", limit.toString())
        }
        return (if (random) "/prompts/random" else "/prompts/") + if (params.isEmpty()) "" else params.joinToString("&", "?")
    }

    fun randomPath(total: Int, pick: (Int) -> Int = Random.Default::nextInt) =
        if (query.isBlank() && duration == null) path(random = true) else path(offset = pick(total), limit = 1)
}

private val promptCategoryLabels = mapOf(
    "gratitude" to R.string.m8_cat_gratitude,
    "reflection" to R.string.m8_cat_reflection,
    "emotions" to R.string.m8_cat_emotions,
    "mindfulness" to R.string.m8_cat_mindfulness,
    "self_discovery" to R.string.m8_cat_self_discovery,
    "goals" to R.string.m8_cat_goals,
    "productivity" to R.string.m8_cat_productivity,
    "growth" to R.string.m8_cat_growth,
    "relationships" to R.string.m8_cat_relationships,
    "family" to R.string.m8_cat_family,
    "love" to R.string.m8_cat_love,
    "social" to R.string.m8_cat_social,
    "creativity" to R.string.m8_cat_creativity,
    "dreams" to R.string.m8_cat_dreams,
    "memories" to R.string.m8_cat_memories,
    "self_care" to R.string.m8_cat_self_care,
    "health" to R.string.m8_cat_health,
    "spirituality" to R.string.m8_cat_spirituality,
    "general" to R.string.m8_cat_general,
)

private fun categoryLabel(key: String) = promptCategoryLabels[key]?.let { tr(it) } ?: key.replace('_', ' ')

private enum class PromptSource(val title: Int) {
    Server(R.string.server_prompts), Device(R.string.local_prompts), Answers(R.string.m8_answers)
}

@Composable
internal fun PromptBrowser(model: JournalModel, choose: (Prompt) -> Unit) {
    var source by rememberSaveable { mutableStateOf(PromptSource.Server) }
    val online = model.server != null && !model.snapshot.cached
    val current = if (online) source else PromptSource.Device
    val serverQuery = rememberSaveable { mutableStateOf("") }
    val localQuery = rememberSaveable { mutableStateOf("") }
    var query by if (current == PromptSource.Device) localQuery else serverQuery
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var level by rememberSaveable { mutableStateOf<String?>(null) }
    var duration by rememberSaveable { mutableStateOf<String?>(null) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (online) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PromptSource.entries.forEach { option ->
                FilterChip(current == option, { source = option }, { Text(tr(option.title)) })
            }
        }
        if (current == PromptSource.Answers) { PromptInsights(model); return@Column }
        val daily = if (current == PromptSource.Device) model.snapshot.devicePrompt() else model.snapshot.dailyPrompt()
        Text(tr(R.string.m8_daily_prompt), style = MaterialTheme.typography.titleSmall)
        TextButton({ choose(daily) }) { Text(daily.text) }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr(R.string.text_search_term)) })
        if (current == PromptSource.Device) {
            DeviceQuestions(query.trim(), choose)
            return@Column
        }
        val filters = PromptFilters(query.trim(), category, level, duration)
        val active = listOfNotNull(category, level, duration).size
        TextButton({ expanded = !expanded }) { Text(tr(R.string.m8_filters, active)) }
        key(model.server, filters) {
            var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
            var categories by remember { mutableStateOf(emptyList<String>()) }
            var offset by remember { mutableIntStateOf(0) }
            var next by remember { mutableStateOf<Int?>(null) }
            var total by remember { mutableIntStateOf(0) }
            var attempt by remember { mutableIntStateOf(0) }
            var loading by remember { mutableStateOf(true) }
            var error by remember { mutableStateOf(false) }
            var shuffling by remember { mutableStateOf(false) }
            var shuffleError by remember { mutableStateOf(false) }
            var shuffled by remember { mutableStateOf<JSONObject?>(null) }
            val scope = rememberCoroutineScope()
            LaunchedEffect(offset, attempt) {
                loading = true
                error = false
                try {
                    if (offset == 0 && query.isNotBlank()) delay(250)
                    val page = model.api(filters.path(offset = offset)) as JSONObject
                    rows = (rows + page.rows()).distinctBy { it.recordId }
                    next = page.optInt("next_offset").takeIf { it > offset }
                    total = page.getInt("total")
                    categories = page.optJSONObject("category_counts")?.keys()?.asSequence()?.sorted()?.toList().orEmpty()
                } catch (e: CancellationException) { throw e } catch (_: Exception) { error = true }
                finally { loading = false }
            }
            if (expanded) {
                val all = tr(R.string.m8_all)
                CatalogChoice(tr(R.string.m8_category), category?.let(::categoryLabel) ?: all,
                    listOf(null to all) + (categories + listOfNotNull(category)).distinct().map { it to categoryLabel(it) }) { category = it }
                CatalogChoice(tr(R.string.m8_level), level ?: all, listOf(null to all) + (1..5).map { it.toString() to it.toString() }) { level = it }
                val minutes = listOf(null to all) + listOf("0-5" to "≤5", "6-10" to "6–10", "11-15" to "11–15", "16" to "16+")
                CatalogChoice(tr(R.string.m8_minutes), minutes.toMap()[duration] ?: all, minutes) { duration = it }
                if (active > 0 || query.isNotBlank()) TextButton({ query = ""; category = null; level = null; duration = null }) { Text(tr(R.string.text_clear_search)) }
            }
            fun shuffle() { scope.launch {
                shuffling = true
                shuffleError = false
                try {
                    val response = model.api(filters.randomPath(total)) as JSONObject
                    shuffled = if (response.has("items")) response.rows().firstOrNull() else response
                    if (shuffled == null) total = 0
                } catch (e: CancellationException) { throw e }
                catch (e: ServerException) { if (e.status == 404) { total = 0; shuffled = null } else shuffleError = true }
                catch (_: Exception) { shuffleError = true }
                finally { shuffling = false }
            } }
            OutlinedButton({ shuffle() }, enabled = total > 0 && !shuffling && !loading) { Text(tr(R.string.m8_shuffle)) }
            if (shuffleError) ErrorPanel(tr(R.string.text_could_not_complete_the_action_try_again), tr(R.string.text_try_again), { shuffle() })
            if (loading || shuffling) LinearProgressIndicator(Modifier.fillMaxWidth())
            shuffled?.let { Text(tr(R.string.m8_random_pick), style = MaterialTheme.typography.titleSmall); PromptResult(it, choose) }
            if (error) ErrorPanel(tr(R.string.text_could_not_complete_the_action_try_again), tr(R.string.text_try_again), { attempt++ })
            if (!loading && !error && rows.isEmpty()) EmptyCard(tr(R.string.text_no_results))
            rows.forEach { row -> key(row.recordId) { PromptResult(row, choose) } }
            next?.let { cursor -> if (!error) TextButton({ offset = cursor }, enabled = !loading) { Text(tr(R.string.text_load_more)) } }
        }
    }
}

@Composable
private fun PromptResult(row: JSONObject, choose: (Prompt) -> Unit) {
    val prompt = remember(row) { row.toPrompt() }
    TextButton({ choose(prompt) }, Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Text(prompt.text)
            val info = listOfNotNull(row.textOrNull("category")?.let(::categoryLabel), row.optInt("difficulty_level").takeIf { it > 0 }?.let { tr(R.string.m8_level_n, it) },
                row.optInt("estimated_time_minutes").takeIf { it > 0 }?.let { tr(R.string.m8_minutes_n, it) },
                row.optInt("answered_count").takeIf { it > 0 }?.let { pluralStringResource(R.plurals.m8_answer_count, it, it) })
            if (info.isNotEmpty()) Text(info.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PromptInsights(model: JournalModel) {
    var attempt by remember { mutableIntStateOf(0) }
    var stats by remember { mutableStateOf<JSONObject?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(model.server, attempt) {
        failed = false
        try { stats = model.api("/prompts/analytics/statistics") as JSONObject }
        catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
    }
    if (failed) ErrorPanel(tr(R.string.text_could_not_complete_the_action_try_again), tr(R.string.text_try_again), { attempt++ })
    else if (stats == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    stats?.let { result ->
        if (result.optInt("total_answers") == 0) { EmptyCard(tr(R.string.m8_no_answers)); return@let }
        val days = result.getInt("current_streak")
        Text(pluralStringResource(R.plurals.m8_summary, days, result.getInt("total_answers"),
            result.getInt("prompts_answered"), days))
        result.optJSONObject("most_used_prompt")?.let { Text(tr(R.string.m8_most_used, it.toPrompt().text, it.getInt("answered_count"))) }
        listOf("favorite_categories" to R.string.m8_favorites, "completion_trend" to R.string.m8_weeks).forEach { (field, heading) ->
            val rows = result.optJSONArray(field)?.objects().orEmpty()
            if (rows.isNotEmpty()) Text(tr(heading), style = MaterialTheme.typography.titleMedium)
            rows.forEach { Text(tr(R.string.m8_choice, it.textOrNull("category")?.let(::categoryLabel) ?: it.optString("week_start"), it.getInt("answered_count").toString())) }
        }
    }
}

@Composable
private fun DeviceQuestions(query: String, choose: (Prompt) -> Unit) {
    val matches = remember(query, appLocale()) {
        promptResources.map { tr(it) }.filter { it.contains(query, ignoreCase = true) }
    }
    var limit by remember(query) { mutableIntStateOf(15) }
    var random by remember(query, appLocale()) { mutableStateOf<String?>(null) }
    if (matches.isEmpty()) EmptyCard(tr(R.string.text_no_results))
    else {
        OutlinedButton({ random = matches.random() }) { Text(tr(R.string.m8_shuffle)) }
        random?.let { text ->
            Text(tr(R.string.m8_random_pick), style = MaterialTheme.typography.titleSmall)
            TextButton({ choose(Prompt(text)) }) { Text(text) }
        }
        matches.take(limit).forEach { text -> TextButton({ choose(Prompt(text)) }) { Text(text) } }
        if (limit < matches.size) TextButton({ limit += 15 }) { Text(tr(R.string.text_load_more)) }
    }
}
