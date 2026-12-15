@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package app.linesikeep.android

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private enum class InsightTab(val label: Int) {
    Writing(R.string.ins_writing), Mood(R.string.ins_mood), Journals(R.string.text_journals), Tags(R.string.ins_tag_analytics)
}

@Composable
fun ServerInsights(model: JournalModel) {
    var tab by rememberSaveable { mutableStateOf(InsightTab.Writing) }
    var period by rememberSaveable { mutableIntStateOf(30) }
    val today = LocalDate.now(runCatching { ZoneId.of(model.snapshot.zoneId) }.getOrDefault(ZoneId.systemDefault()))
    val start = today.minusDays(period - 1L)
    Page {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            InsightTab.entries.forEach { option ->
                FilterChip(tab == option, { tab = option }, { Text(tr(option.label)) })
            }
        }
        if (tab == InsightTab.Writing || tab == InsightTab.Mood) PeriodFilter(period) { period = it }
        when (tab) {
            InsightTab.Writing -> {
                InsightData(model, "/analytics/writing-patterns?days=$period") { patterns ->
                    val entries = patterns.getJSONArray("entries_by_day").objects()
                    Text(tr(R.string.text_entries_words, entries.sumOf { it.getInt("entry_count") }, entries.sumOf { it.getInt("total_words") }),
                        style = MaterialTheme.typography.titleLarge)
                    var words by rememberSaveable { mutableStateOf(false) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(!words, { words = false }, { Text(tr(R.string.ins_entry_count)) })
                        FilterChip(words, { words = true }, { Text(tr(R.string.ins_word_count)) })
                    }
                    val daily = entries.associate { row ->
                        LocalDate.parse(row.getString("date")) to row.getInt(if (words) "total_words" else "entry_count")
                    }
                    // The writing endpoint returns its own UTC-based window (including its first date).
                    val end = LocalDate.now(java.time.ZoneOffset.UTC)
                    val begin = end.minusDays(period.toLong())
                    Trend(daily, begin, end, if (words) R.string.ins_word_trend else R.string.ins_writing_trend)
                }
                InsightData(model, "/analytics/productivity") {
                    Text(tr(R.string.ins_month), style = MaterialTheme.typography.titleLarge)
                    Text(tr(R.string.text_entries_words, it.getInt("current_month_entries"), it.getInt("current_month_words")))
                    Text(tr(R.string.ins_month_growth, it.getDouble("entry_growth_percentage")))
                }
                InsightData(model, "/analytics/writing-streak") {
                    Text(tr(R.string.text_entire_history), style = MaterialTheme.typography.titleLarge)
                    val days = it.getInt("current_streak")
                    Text(pluralStringResource(R.plurals.text_day_streak_longest_streak, days, days, it.getInt("longest_streak")))
                    Text(tr(R.string.text_entries_words, it.getInt("total_entries"), it.getInt("total_words")))
                }
                InsightData(model, "/prompts/analytics/statistics", optional = true) {
                    Text(tr(R.string.text_writing_prompts_responses, it.getInt("total_answers")))
                }
            }
            InsightTab.Mood -> {
                InsightData(model, "/moods/analytics/statistics?start_date=$start&end_date=$today") { mood ->
                    if (mood.getInt("total_logs") == 0) Text(tr(R.string.text_no_check_ins_during_this_period)) else {
                        val points = mood.getJSONArray("daily_trends").objects()
                        val categories = points.map { it.getString("category") }.distinct().sorted()
                        var category by rememberSaveable { mutableStateOf<String?>(null) }
                        val active = category?.takeIf { it in categories }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (listOf(null) + categories).forEach { value -> FilterChip(active == value, { category = value }, { Text(categoryName(value)) }) }
                        }
                        val daily = points.filter { active == null || it.getString("category") == active }
                            .groupBy { LocalDate.parse(it.getString("date")) }.mapValues { (_, rows) -> rows.sumOf { it.getInt("count") } }
                        Trend(daily, start, today, R.string.ins_mood_trend)
                        Text(tr(R.string.text_moods_during_this_period), style = MaterialTheme.typography.titleMedium)
                        mood.getJSONArray("mood_counts").objects().forEach { Text("${LibrarySection.Moods.labelFor(it.getString("mood"))} · ${it.getInt("count")}") }
                    }
                }
                InsightData(model, "/moods/analytics/streak") {
                    Text(tr(R.string.text_entire_history), style = MaterialTheme.typography.titleLarge)
                    val days = it.getInt("current_streak")
                    Text(pluralStringResource(R.plurals.ins_mood_streak, days, days, it.getInt("total_days_logged")))
                }
            }
            InsightTab.Journals -> InsightData(model, "/analytics/journals") {
                Text(tr(R.string.text_entire_history), style = MaterialTheme.typography.titleLarge)
                val journals = it.getJSONArray("journals").objects()
                if (journals.isEmpty()) Text(tr(R.string.ins_empty))
                journals.forEach { journal ->
                    Text(journal.getString("title"), style = MaterialTheme.typography.titleMedium)
                    Text(tr(R.string.text_entries_words, journal.getInt("entry_count"), journal.getInt("total_words")))
                }
            }
            InsightTab.Tags -> if (model.snapshot.plus) TagInsights(model) else Text(tr(R.string.ins_plus_required))
        }
    }
}

@Composable
private fun PeriodFilter(value: Int, change: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(7, 30, 90, 365).forEach { days -> FilterChip(days == value, { change(days) }, { Text(pluralStringResource(R.plurals.text_days, days, days)) }) }
    }
}

@Composable
private fun categoryName(value: String?) = when (value?.lowercase()) {
    null -> tr(R.string.ins_all)
    "positive" -> tr(R.string.ins_positive)
    "neutral" -> tr(R.string.ins_neutral)
    "negative" -> tr(R.string.ins_negative)
    else -> value.orEmpty()
}

/** One request per section so an older or unlicensed endpoint cannot hide the rest of the report. */
@Composable
private fun InsightData(model: JournalModel, path: String, plus: Boolean = false, optional: Boolean = false, content: @Composable (JSONObject) -> Unit) {
    var retry by remember(path) { mutableIntStateOf(0) }
    var value by remember(model.server, path, retry) { mutableStateOf<JSONObject?>(null) }
    var error by remember(model.server, path, retry) { mutableStateOf<String?>(null) }
    var hidden by remember(model.server, path, retry) { mutableStateOf(false) }
    LaunchedEffect(model.server, path, retry) {
        try { value = model.api(path) as JSONObject }
        catch (e: CancellationException) { throw e }
        catch (e: ServerException) {
            hidden = optional && e.status in listOf(403, 404)
            error = tr(when {
                plus && e.status == 403 -> R.string.ins_plus_required
                plus && e.status == 503 -> R.string.ins_plus_unavailable
                else -> R.string.ins_load_failed
            })
        } catch (_: Exception) { error = tr(R.string.ins_load_failed) }
    }
    when {
        hidden -> Unit
        value != null -> content(checkNotNull(value))
        error != null -> ErrorPanel(checkNotNull(error), tr(R.string.text_try_again), { retry++ })
        else -> LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

internal data class TrendBucket(val first: LocalDate, val last: LocalDate, val count: Int)

internal fun trendBuckets(points: Map<LocalDate, Int>, first: LocalDate, last: LocalDate): List<TrendBucket> {
    val days = (last.toEpochDay() - first.toEpochDay() + 1).coerceAtLeast(1)
    val width = (days + 11) / 12
    return buildList {
        var date = first
        while (date <= last) {
            val end = minOf(last, date.plusDays(width - 1))
            var total = 0
            var day = date
            while (day <= end) { total += points[day] ?: 0; day = day.plusDays(1) }
            add(TrendBucket(date, end, total))
            date = end.plusDays(1)
        }
    }
}

@Composable
private fun Trend(points: Map<LocalDate, Int>, start: LocalDate, end: LocalDate, label: Int) {
    Text(tr(label), style = MaterialTheme.typography.titleMedium)
    if (points.values.none { it > 0 }) { Text(tr(R.string.ins_empty)); return }
    val buckets = remember(points, start, end) { trendBuckets(points, start, end) }
    val peak = buckets.maxOf { it.count }.coerceAtLeast(1)
    val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(appLocale())
    val color = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().height(80.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom) {
        buckets.forEach { bucket ->
            Box(Modifier.weight(1f).fillMaxHeight((bucket.count.toFloat() / peak).coerceIn(0f,1f)).background(color))
        }
    }
    Text("${start.format(format)} – ${end.format(format)}", style = MaterialTheme.typography.labelMedium)
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton({ expanded = !expanded }) { Text(tr(if (expanded) R.string.ins_hide_values else R.string.ins_show_values)) }
    if (expanded) buckets.forEach {
        val date = if (it.first == it.last) it.first.format(format) else "${it.first.format(format)} – ${it.last.format(format)}"
        Text("$date · ${it.count}")
    }
}

@Composable
private fun TagInsights(model: JournalModel) {
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var choose by rememberSaveable { mutableStateOf(false) }
    var days by rememberSaveable { mutableIntStateOf(365) }
    if (tag == null) {
        InsightData(model, "/tags/analytics", plus = true) { data ->
            Text(tr(R.string.ins_tag_counts, data.getInt("total_tags"), data.getInt("used_tags"), data.getInt("unused_tags")))
            val ranking = data.getJSONArray("tag_usage_ranking").objects()
            if (ranking.isNotEmpty()) Text(tr(R.string.ins_frequent_tags), style = MaterialTheme.typography.titleMedium)
            ranking.forEach { row ->
                TextButton({ tag = row.recordId }) { Text("${row.getString("name")} · ${row.getInt("usage_count")}") }
            }
            val distribution = data.optJSONObject("tag_distribution")
            if (distribution != null && distribution.length() > 0) {
                Text(tr(R.string.ins_tag_distribution), style = MaterialTheme.typography.titleMedium)
                distribution.keys().asSequence().sorted().forEach { Text("$it · ${distribution.getInt(it)}") }
            }
            TagHistory(data)
            OutlinedButton({ choose = true }) { Text(tr(R.string.ins_choose_tag)) }
        }
    } else {
        TextButton({ tag = null }) { Text(tr(R.string.ins_all_tags)) }
        PeriodFilter(days) { days = it }
        InsightData(model, "/tags/${Uri.encode(tag)}/analytics?days=$days", plus = true) { data ->
            Text(data.getString("tag_name"), style = MaterialTheme.typography.titleLarge)
            Text(tr(R.string.ins_usage, data.getInt("usage_count")))
            val trend = when (data.optString("trend")) {
                "increasing" -> R.string.ins_up
                "decreasing" -> R.string.ins_down
                "stable" -> R.string.ins_stable
                else -> R.string.ins_insufficient
            }
            Text(tr(trend))
            if (!data.isNull("growth_rate")) Text(tr(R.string.ins_tag_growth, data.getDouble("growth_rate")))
            val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(appLocale())
            val zone = runCatching { ZoneId.of(model.snapshot.zoneId) }.getOrDefault(ZoneId.systemDefault())
            listOf("first_used" to R.string.ins_first_use, "last_used" to R.string.ins_last_use).forEach { (key, label) ->
                data.textOrNull(key)?.let { raw ->
                    val date = runCatching { java.time.OffsetDateTime.parse(raw).atZoneSameInstant(zone).toLocalDate() }
                        .getOrElse { runCatching { LocalDate.parse(raw.take(10)) }.getOrNull() }
                    if (date != null) Text(tr(label, date.format(dateFormat)))
                }
            }
            data.optJSONObject("peak_month")?.let {
                val count = it.getInt("count")
                Text(pluralStringResource(R.plurals.ins_peak, count, it.getString("month"), count))
            }
            TagHistory(data)
        }
    }
    if (choose) TagChooser(model, { choose = false }) { tag = it; choose = false }
}

@Composable
private fun TagHistory(data: JSONObject) {
    val usage = data.optJSONObject("usage_over_time") ?: return
    if (usage.length() == 0) { Text(tr(R.string.ins_empty)); return }
    Text(tr(R.string.ins_tag_history), style = MaterialTheme.typography.titleMedium)
    usage.keys().asSequence().sorted().forEach { Text("$it · ${usage.getInt(it)}") }
}

@Composable
private fun TagChooser(model: JournalModel, close: () -> Unit, select: (String) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable(search) { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var rows by remember(search, page, retry) { mutableStateOf<List<JSONObject>?>(null) }
    var failure by remember(search, page, retry) { mutableStateOf(false) }
    LaunchedEffect(model.server, search, page, retry) {
        try {
            if (search.isNotBlank()) kotlinx.coroutines.delay(200)
            rows = model.api("/tags/?limit=25&offset=${page * 25}&search=${Uri.encode(search.trim())}").rows()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failure = true }
    }
    AlertDialog(onDismissRequest = close, title = { Text(tr(R.string.ins_choose_tag)) }, text = {
        Column {
            OutlinedTextField(search, { search = it; page = 0 }, singleLine = true, label = { Text(tr(R.string.ins_find_tag)) })
            when {
                failure -> ErrorPanel(tr(R.string.ins_load_failed), tr(R.string.text_try_again), { retry++ })
                rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                rows.orEmpty().isEmpty() -> Text(tr(R.string.ins_empty))
                else -> androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 270.dp)) {
                    val options = rows.orEmpty()
                    items(options.size, key = { options[it].recordId }) { index ->
                        val row = options[index]
                        TextButton({ select(row.recordId) }) { Text(row.getString("name")) }
                    }
                }
            }
            Row {
                if (page > 0) TextButton({ page-- }) { Text(tr(R.string.ins_previous)) }
                if (rows?.size == 25) TextButton({ page++ }) { Text(tr(R.string.ins_next)) }
            }
        }
    }, confirmButton = { TextButton(close) { Text(tr(R.string.text_close)) } })
}
