package app.linesikeep.android

import android.app.Activity
import androidx.compose.animation.animateContentSize
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

private enum class SearchPeriod(val label: Int) {
    Month(R.string.search_this_month), LastYear(R.string.search_last_year);

    fun range(today: LocalDate): ClosedRange<LocalDate> = when (this) {
        Month -> today.withDayOfMonth(1)..today.withDayOfMonth(today.lengthOfMonth())
        LastYear -> LocalDate.of(today.year - 1, 1, 1)..LocalDate.of(today.year - 1, 12, 31)
    }
}

private enum class SearchField(val label: Int, val multiple: Boolean = false) {
    Journal(R.string.text_journal), Person(R.string.text_people, true), Activity(R.string.search_activity, true),
    Tag(R.string.text_tags, true), Goal(R.string.search_goal),
}

private fun SearchField.display(option: SearchOption): String = when (this) {
    SearchField.Activity -> LibrarySection.Activities.labelFor(option.name)
    SearchField.Goal -> LibrarySection.Goals.labelFor(option.name)
    SearchField.Journal -> Journal(option.id, option.name).label
    else -> option.name
}

private class SearchSuggestion(val label: String, val remove: () -> Unit)

private data class SearchOption(val id: String, val name: String, val count: Int = 0) : java.io.Serializable

private const val LEGACY_TAG_PREFIX = "legacy:"

private fun List<SearchOption>.toggle(option: SearchOption): List<SearchOption> =
    if (any { it.id == option.id }) filterNot { it.id == option.id } else this + option

private fun List<SearchOption>.ids() = mapTo(mutableSetOf(), SearchOption::id)
private const val MILLIS_PER_DAY = 86_400_000L

private fun searchParameter(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
private data class SearchPage(val items: List<Moment>, val cursor: String?)

private suspend fun fetchSearchPage(model: JournalModel, query: EntryQuery, cursor: String?): SearchPage = model.accountRead {
    val response = model.api(query.url(cursor)) as JSONObject
    val moments = response.rows().map { it.toMoment() }.filter { !query.photos || it.photos.any(JournalPhoto::image) }
    val matches = if (!query.checklists) moments else coroutineScope {
        // The listing contains plain text previews. Read full Delta only for candidates,
        // limiting concurrent requests and dropping stale work when the user changes filters.
        moments.filter { it.entryId != null }.chunked(3).flatMap { group ->
            group.map { moment ->
                async {
                    val entry = ifServerResourcePresent { model.api("/entries/${moment.entryId}") as JSONObject }
                    val delta = entry?.optJSONObject("content_delta")
                    moment.takeIf { delta?.optJSONArray("ops")?.objects().orEmpty().any {
                        it.optJSONObject("attributes")?.optString("list") in setOf("checked", "unchecked")
                    } }
                }
            }.awaitAll().filterNotNull()
        }
    }
    SearchPage(matches, response.momentCursor())
}

@Composable
fun JournalSearchPage(model: JournalModel, open: (Moment) -> Unit) {
    // Pre-1.10 search stored individual choices. Start a fresh selection after upgrading.
    key("search-multi-v1") { SearchContent(model, open) }
}

@Composable
private fun SearchContent(model: JournalModel, open: (Moment) -> Unit) {
    val snapshot = model.snapshot
    val online = model.server != null && !snapshot.cached
    var text by rememberSaveable { mutableStateOf("") }
    var moods by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var period by rememberSaveable { mutableStateOf<SearchPeriod?>(null) }
    var startDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var endDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var pickingDates by rememberSaveable { mutableStateOf(false) }
    var photos by rememberSaveable { mutableStateOf(false) }
    var checklists by rememberSaveable { mutableStateOf(false) }
    // A name supplied by an older offline cache must never become a server-side ID.
    var selectedTags by rememberSaveable { mutableStateOf(emptyList<SearchOption>()) }
    LaunchedEffect(online) {
        if (online) selectedTags = selectedTags.filterNot { it.id.startsWith(LEGACY_TAG_PREFIX) }
    }
    var journals by rememberSaveable { mutableStateOf(emptyList<SearchOption>()) }
    var people by rememberSaveable { mutableStateOf(emptyList<SearchOption>()) }
    var allPeople by rememberSaveable { mutableStateOf(false) }
    var activities by rememberSaveable { mutableStateOf(emptyList<SearchOption>()) }
    var goals by rememberSaveable { mutableStateOf(emptyList<SearchOption>()) }
    var picker by rememberSaveable { mutableStateOf<SearchField?>(null) }
    var filtersExpanded by rememberSaveable { mutableStateOf(false) }
    val start = startDay?.let(LocalDate::ofEpochDay)
    val end = endDay?.let(LocalDate::ofEpochDay)
    val days = if (start != null && end != null) start..end else period?.range(snapshot.todayInJournalZone())
    val query = EntryQuery(text = text.trim(), moodIds = moods, days = days,
        tagIds = selectedTags.filterNot { it.id.startsWith(LEGACY_TAG_PREFIX) }.ids(), photos = photos, checklists = checklists,
        journal = journals.firstOrNull()?.id, personIds = people.ids(), activityIds = activities.ids(),
        allPeople = allPeople && people.size > 1, goal = goals.firstOrNull()?.id,
        tagNames = if (online) emptySet() else selectedTags.mapTo(mutableSetOf(), SearchOption::name))
    val filterCount = listOf(moods.isNotEmpty(), days != null, photos, checklists, selectedTags.isNotEmpty(),
        journals.isNotEmpty(), people.isNotEmpty(), activities.isNotEmpty(), goals.isNotEmpty()).count { it }
    val relax = when {
        checklists -> SearchSuggestion(tr(R.string.search_checklists)) { checklists = false }
        photos -> SearchSuggestion(tr(R.string.text_photos)) { photos = false }
        days != null -> SearchSuggestion(tr(R.string.search_date_range)) { period = null; startDay = null; endDay = null }
        journals.isNotEmpty() -> SearchSuggestion(tr(SearchField.Journal.label)) { journals = emptyList() }
        goals.isNotEmpty() -> SearchSuggestion(tr(SearchField.Goal.label)) { goals = emptyList() }
        people.isNotEmpty() -> SearchSuggestion(tr(SearchField.Person.label)) { people = emptyList(); allPeople = false }
        selectedTags.isNotEmpty() -> SearchSuggestion(tr(SearchField.Tag.label)) { selectedTags = emptyList() }
        moods.isNotEmpty() -> SearchSuggestion(tr(R.string.text_moods)) { moods = emptySet() }
        activities.isNotEmpty() -> SearchSuggestion(tr(SearchField.Activity.label)) { activities = emptyList() }
        else -> null
    }
    val list = rememberLazyListState()
    OnTabReselected { list.animateScrollToItem(0) }
    val focus = LocalFocusManager.current
    var voiceMessage by rememberSaveable { mutableStateOf<Int?>(null) }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val transcript = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull { it.isNotBlank() }
            if (transcript == null) voiceMessage = R.string.search_voice_empty
            else {
                text = transcript.trim()
                voiceMessage = null
            }
        } else if (result.resultCode != Activity.RESULT_CANCELED) {
            voiceMessage = if (result.resultCode == RecognizerIntent.RESULT_NO_MATCH) R.string.search_voice_empty
                else R.string.search_voice_unavailable
        }
    }
    val tags = remember(snapshot.moments) {
        val names = snapshot.moments.flatMap { (it.tagNames + it.tags.values).distinct() }.groupingBy { it }.eachCount()
        val known = snapshot.moments.flatMap { it.tags.entries }.distinctBy { it.key }.map { (id, name) ->
            SearchOption(id, name, names[name] ?: 0)
        }
        val knownNames = known.mapTo(mutableSetOf(), SearchOption::name)
        val legacy = names.filterKeys { it !in knownNames }.map { (name, count) ->
            SearchOption(LEGACY_TAG_PREFIX + name, name, count)
        }
        (known + legacy).sortedByDescending { it.count }
    }
    var popular by remember(online, model.workspaceVersion) { mutableStateOf(emptyList<SearchOption>()) }
    var tagsFailed by remember(online, model.workspaceVersion) { mutableStateOf(false) }
    var tagRetry by remember { mutableIntStateOf(0) }
    LaunchedEffect(online, snapshot, tagRetry) {
        if (online) try {
            tagsFailed = false
            popular = model.api("/tags/popular?limit=8").rows().map(::searchTag).filter { it.count > 0 }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { tagsFailed = true }
    }
    val suggestions = if (online) popular else tags.take(8)

    var results by remember(query, online, snapshot) { mutableStateOf(emptyList<Moment>()) }
    var cursor by remember(query, online, snapshot) { mutableStateOf<String?>(null) }
    var loading by remember(query, online, snapshot) { mutableStateOf(true) }
    var failed by remember(query, online, snapshot) { mutableStateOf(false) }
    var fetch by remember(query, online, snapshot) { mutableIntStateOf(0) }
    LaunchedEffect(query, online, snapshot, fetch) {
        loading = true
        failed = false
        try {
            if (online) {
                if (fetch == 0 && query.text.isNotEmpty()) delay(275)
                val page = fetchSearchPage(model, query, cursor)
                results = (results + page.items).distinctBy(Moment::id)
                cursor = page.cursor.takeUnless { it == cursor }
            } else results = withContext(Dispatchers.Default) { snapshot.timeline.filter(query::matchesLocal) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }

    Box(Modifier.fillMaxSize().imePadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.TopCenter) {
        LazyColumn(state = list, modifier = Modifier.widthIn(max = JournalLayout.ReadingWidth).fillMaxSize(),
            contentPadding = LocalJournalLayout.current.pagePadding(),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item(key = "query") {
                SearchControls(text, onText = { text = it; voiceMessage = null }, voice = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, appLocale().toLanguageTag())
                    try {
                        voiceMessage = null
                        speech.launch(intent)
                    } catch (_: ActivityNotFoundException) { voiceMessage = R.string.search_voice_unavailable }
                    catch (_: SecurityException) { voiceMessage = R.string.search_voice_unavailable }
                }, filterCount = filterCount, expanded = filtersExpanded, toggle = {
                    focus.clearFocus()
                    filtersExpanded = !filtersExpanded
                })
                voiceMessage?.let { Text(tr(it), style = MaterialTheme.typography.bodySmall) }
            }
            item(key = "shortcuts") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
                    val range = tr(R.string.search_date_range)
                    FilterChip(days != null, { focus.clearFocus(); pickingDates = true },
                        label = { Text(range) }, trailingIcon = { Mark(Glyph.Down, size = 14) })
                    ContextFilterChip(SearchField.Person, people, allPeople) { focus.clearFocus(); picker = SearchField.Person }
                    ContextFilterChip(SearchField.Tag, selectedTags) { focus.clearFocus(); picker = SearchField.Tag }
                }
            }
            if (filterCount > 0) item(key = "criteria") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically, modifier = Modifier.animateContentSize()) {
                    if (days != null) {
                        val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(appLocale())
                        ActiveCriterion(period?.let { tr(it.label) } ?: tr(R.string.search_dates_selected,
                            formatter.format(days.start), formatter.format(days.endInclusive))) {
                            period = null
                            startDay = null
                            endDay = null
                        }
                    }
                    people.forEach { person ->
                        ActiveCriterion(person.name, tr(SearchField.Person.label)) {
                            people = people - person
                            if (people.size < 2) allPeople = false
                        }
                    }
                    selectedTags.forEach { tag -> ActiveCriterion("#${tag.name}") { selectedTags = selectedTags - tag } }
                    journals.forEach { journal -> ActiveCriterion(SearchField.Journal.display(journal), tr(SearchField.Journal.label)) { journals = emptyList() } }
                    activities.forEach { item -> ActiveCriterion(SearchField.Activity.display(item), tr(SearchField.Activity.label)) { activities = activities - item } }
                    goals.forEach { goal -> ActiveCriterion(SearchField.Goal.display(goal), tr(SearchField.Goal.label)) { goals = emptyList() } }
                    moods.forEach { id ->
                        val mood = snapshot.moods.find { it.id == id }
                        ActiveCriterion(mood?.label ?: tr(R.string.text_moods), tr(R.string.text_moods)) { moods = moods - id }
                    }
                    if (photos) ActiveCriterion(tr(R.string.text_photos)) { photos = false }
                    if (checklists) ActiveCriterion(tr(R.string.search_checklists)) { checklists = false }
                    TextButton(onClick = {
                        period = null
                        startDay = null
                        endDay = null
                        moods = emptySet()
                        photos = false
                        checklists = false
                        selectedTags = emptyList()
                        allPeople = false
                        journals = emptyList()
                        people = emptyList()
                        activities = emptyList()
                        goals = emptyList()
                    }) { Text(tr(R.string.search_clear_filters)) }
                }
            }
            if (filtersExpanded && snapshot.moods.isNotEmpty()) item {
                SearchChips(tr(R.string.text_moods)) {
                    snapshot.moods.forEach { item ->
                        FilterChip(selected = item.id in moods, onClick = { moods = if (item.id in moods) moods - item.id else moods + item.id },
                            label = { Text(item.label) }, leadingIcon = { MoodMark(item, size = 18) })
                    }
                }
            }
            if (filtersExpanded) item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ContextFilterChip(SearchField.Journal, journals) { picker = SearchField.Journal }
                    ContextFilterChip(SearchField.Activity, activities) { picker = SearchField.Activity }
                    ContextFilterChip(SearchField.Goal, goals) { picker = SearchField.Goal }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SearchPeriod.entries.forEach { item ->
                        FilterChip(period == item, {
                            period = item.takeUnless { period == it }
                            startDay = null
                            endDay = null
                        }, label = { Text(tr(item.label)) })
                    }
                    FilterChip(photos, { photos = !photos }, label = { Text(tr(R.string.text_photos)) })
                    FilterChip(checklists, { checklists = !checklists }, label = { Text(tr(R.string.search_checklists)) })
                }
            }
            if (filtersExpanded && (tagsFailed || suggestions.isNotEmpty() || selectedTags.isNotEmpty())) item {
                Text(tr(R.string.search_tags), style = MaterialTheme.typography.titleMedium)
                if (tagsFailed) TextButton({ tagRetry++ }) { Text(tr(R.string.text_try_again)) }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val choices = (selectedTags + suggestions).distinctBy(SearchOption::id)
                    choices.forEach { item ->
                        FilterChip(selectedTags.any { it.id == item.id }, { selectedTags = selectedTags.toggle(item) },
                            label = { Text("#${item.name}") })
                    }
                }
            }
            item {
                if (snapshot.cached) Text(tr(R.string.search_cached_scope), style = MaterialTheme.typography.bodySmall)
                if (!loading || results.isNotEmpty()) {
                    val label = if (cursor == null && !failed) R.plurals.search_matches else R.plurals.search_matches_loaded
                    Text(pluralStringResource(label, results.size, results.size), Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium)
                }
                if (results.size > 1) Text(tr(R.string.search_newest), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            items(results, key = Moment::id) { moment -> MomentRow(moment, snapshot, open, model = model) }
            if (failed) item {
                ErrorPanel(tr(R.string.search_failed), tr(R.string.text_try_again), { fetch++ })
            } else if (!loading && cursor != null) item {
                OutlinedButton({ fetch++ }, Modifier.fillMaxWidth()) { Text(tr(R.string.search_more)) }
            } else if (!loading && results.isEmpty()) item {
                EmptyCard(tr(R.string.text_no_matching_entries_found))
                if (relax != null) {
                    TextButton(relax.remove) { Text(tr(R.string.search_relax, relax.label)) }
                }
            }
        }
    }
    picker?.let { field ->
        key(field) {
            val local = remember(snapshot, tags, field) {
                when (field) {
                    SearchField.Tag -> tags
                    SearchField.Journal -> (snapshot.journals + snapshot.archivedSearchJournals)
                        .distinctBy(Journal::id).map { SearchOption(it.id, it.name) }
                    SearchField.Person, SearchField.Activity, SearchField.Goal -> snapshot.moments.flatMap {
                        when (field) {
                            SearchField.Person -> it.people
                            SearchField.Activity -> it.activities
                            else -> it.goals
                        }.entries
                    }.distinctBy { it.key }.map { SearchOption(it.key, it.value) }
                }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            }
            val selected = when (field) {
                SearchField.Journal -> journals
                SearchField.Person -> people
                SearchField.Activity -> activities
                SearchField.Tag -> selectedTags
                SearchField.Goal -> goals
            }
            SearchOptionPicker(model, field, online, local, selected, allPeople, { choices, matchAll ->
                when (field) {
                    SearchField.Journal -> journals = choices
                    SearchField.Person -> { people = choices; allPeople = matchAll && choices.size > 1 }
                    SearchField.Activity -> activities = choices
                    SearchField.Tag -> selectedTags = choices
                    SearchField.Goal -> goals = choices
                }
                picker = null
            }, { picker = null })
        }
    }
    if (pickingDates) DateSearchDialog(days, close = { pickingDates = false }) { range ->
        startDay = range?.start?.toEpochDay()
        endDay = range?.endInclusive?.toEpochDay()
        period = null
        pickingDates = false
    }
}

@Composable
private fun ActiveCriterion(value: String, group: String? = null, remove: () -> Unit) {
    val label = group?.let { tr(R.string.search_filter_selection, it, value) } ?: value
    InputChip(selected = true, onClick = remove, label = {
        Text(value, Modifier.widthIn(max = 192.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }, trailingIcon = { Mark(Glyph.Close, size = 16) },
        modifier = Modifier.semantics { contentDescription = tr(R.string.remove_criterion, label) })
}

@Composable
private fun SearchControls(
    text: String, onText: (String) -> Unit, voice: () -> Unit,
    filterCount: Int, expanded: Boolean, toggle: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val label = tr(R.string.text_search_entries)
    val filters = tr(if (expanded) R.string.search_hide_filters else R.string.search_show_filters)
    val active = if (filterCount > 0) pluralStringResource(R.plurals.search_active_groups, filterCount, filterCount) else null
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
        TextField(text, onText, Modifier.weight(1f).semantics { contentDescription = label },
            singleLine = true, shape = MaterialTheme.shapes.extraLarge,
            colors = TextFieldDefaults.colors(focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                focusedContainerColor = colors.surfaceContainerHigh, unfocusedContainerColor = colors.surfaceContainerHigh),
            placeholder = { Text(label) },
            leadingIcon = { Mark(Glyph.Search) },
            trailingIcon = {
                Row {
                    if (text.isNotEmpty()) IconButton({ onText("") }) {
                        Mark(Glyph.Close, description = tr(R.string.text_clear_search))
                    }
                    IconButton(voice) { Icon(painterResource(R.drawable.ic_search_mic), tr(R.string.search_voice)) }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
        ActionHint(filters) {
            BadgedBox(badge = {
                if (active != null) Badge(Modifier.clearAndSetSemantics {}, containerColor = colors.primary,
                    contentColor = colors.onPrimary) { Text(filterCount.toString()) }
            }) {
                FilledTonalIconToggleButton(checked = expanded, onCheckedChange = { toggle() },
                    modifier = Modifier.semantics { active?.let { stateDescription = it } }) {
                    Mark(Glyph.Filters, description = filters)
                }
            }
        }
    }
}

@Composable
private fun SearchChips(label: String, content: @Composable RowScope.() -> Unit) {
    Text(label, style = MaterialTheme.typography.titleMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
private fun ContextFilterChip(field: SearchField, options: List<SearchOption>, allPeople: Boolean = false, open: () -> Unit) {
    val label = tr(field.label)
    val summary = when {
        options.isEmpty() -> label
        options.size == 1 -> label
        field == SearchField.Person -> pluralStringResource(if (allPeople) R.plurals.search_all_people_count else R.plurals.search_any_people_count, options.size, options.size)
        field == SearchField.Tag -> pluralStringResource(R.plurals.search_tag_count, options.size, options.size)
        else -> pluralStringResource(R.plurals.search_activities_count, options.size, options.size)
    }
    FilterChip(options.isNotEmpty(), open, label = {
        Text(summary,
            Modifier.widthIn(max = 200.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }, trailingIcon = { Mark(Glyph.Down, size = 14) })
}

private fun searchTag(json: JSONObject) = SearchOption(json.recordId, json.getString("name"), json.optInt("usage_count"))

@Composable
private fun SearchOptionPicker(model: JournalModel, field: SearchField, online: Boolean, local: List<SearchOption>,
                               selected: List<SearchOption>, allPeople: Boolean,
                               choose: (List<SearchOption>, Boolean) -> Unit, close: () -> Unit) {
    var pending by rememberSaveable { mutableStateOf(selected) }
    var matchAll by rememberSaveable { mutableStateOf(allPeople) }
    val remote = online && field != SearchField.Journal && field != SearchField.Goal
    val focus = LocalFocusManager.current
    var term by rememberSaveable { mutableStateOf("") }
    val search = term.trim()
    val remoteSearch = if (remote) search else ""
    var options by remember(remoteSearch, online) { mutableStateOf(emptyList<SearchOption>()) }
    var offset by remember(remoteSearch, online) { mutableIntStateOf(0) }
    var more by remember(remoteSearch, online) { mutableStateOf(false) }
    var busy by remember(remoteSearch, online) { mutableStateOf(true) }
    var failed by remember(remoteSearch, online) { mutableStateOf(false) }
    var request by remember(remoteSearch, online) { mutableIntStateOf(0) }
    LaunchedEffect(remoteSearch, request, online, local) {
        busy = true
        failed = false
        try {
            if (remote) {
                if (search.isNotEmpty() && offset == 0) delay(250)
                val page = "limit=50&offset=$offset"
                val q = searchParameter(search)
                val path = when (field) {
                    SearchField.Tag -> "/tags/?$page&search=$q"
                    SearchField.Person -> "/people/?$page&q=$q&include_archived=true"
                    SearchField.Activity -> "/activities?$page&search=$q"
                    SearchField.Journal, SearchField.Goal -> error("Catalog is searched locally")
                }
                val rows = model.api(path).rows()
                val results = if (field == SearchField.Activity && offset == 0) model.activityMatches(search, rows) else rows
                val next = (options + results.map(::searchTag)).distinctBy(SearchOption::id)
                more = rows.size == 50 && next.size > options.size
                offset += rows.size
                options = next
            } else if (online) {
                val path = if (field == SearchField.Journal) "/journals/?include_archived=true" else "/goals?include_archived=true"
                options = model.api(path).rows()
                    .map { SearchOption(it.recordId, it.getString("title")) }
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            } else options = local
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { busy = false }
    }
    val visible = remember(options, search, remote) {
        if (remote || search.isEmpty()) options else options.filter { field.display(it).contains(search, true) || it.name.contains(search, true) }
    }
    AlertDialog(onDismissRequest = close, title = { Text(tr(field.label)) }, text = {
        Column(Modifier.fillMaxWidth()) {
            OutlinedTextField(term, { term = it }, Modifier.fillMaxWidth(),
                label = { Text(tr(R.string.text_search_by_name)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                if (field == SearchField.Person) item(key = "matching") {
                    ChoicePair(tr(R.string.search_people_any), tr(R.string.search_people_all), matchAll,
                        Modifier.fillMaxWidth().padding(top = JournalLayout.RowGap), enabled = pending.size > 1) { matchAll = it }
                }
                if (field.multiple) item(key = "count") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(pluralStringResource(R.plurals.search_selected_count, pending.size, pending.size),
                            Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                        TextButton({ pending = emptyList(); matchAll = false }, enabled = pending.isNotEmpty()) {
                            Text(tr(R.string.search_clear_selection))
                        }
                    }
                }
                items(visible, key = { "choice-" + it.id }) { item ->
                    val checked = pending.any { it.id == item.id }
                    val select = if (field.multiple) Modifier.toggleable(checked, role = Role.Checkbox,
                        onValueChange = {
                            pending = pending.toggle(item)
                            if (pending.size < 2) matchAll = false
                        })
                    else Modifier.selectable(checked, role = Role.RadioButton, onClick = { choose(listOf(item), false) })
                    Row(Modifier.fillMaxWidth().then(select).heightIn(min = JournalLayout.MinTouch).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if (field == SearchField.Tag) "#${item.name}  ·  ${item.count}" else field.display(item),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        if (field.multiple) Checkbox(checked, onCheckedChange = null)
                        else if (checked) Mark(Glyph.Check, size = 18)
                    }
                }
                if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else if (failed) item { TextButton({ request++ }) { Text(tr(R.string.text_try_again)) } }
                else if (more) item { TextButton({ request++ }) { Text(tr(R.string.text_load_more)) } }
                else if (visible.isEmpty()) item {
                    Text(tr(if (!online && model.snapshot.cached) R.string.search_no_cached_options else R.string.search_no_options),
                        Modifier.padding(vertical = 12.dp))
                }
            }
        }
    }, dismissButton = {
        if (field.multiple) TextButton(close) { Text(tr(R.string.text_cancel)) }
        else if (selected.isNotEmpty()) TextButton({ choose(emptyList(), false) }) { Text(tr(R.string.search_remove_filter)) }
    }, confirmButton = {
        if (field.multiple) TextButton({ choose(pending, matchAll) }) { Text(tr(R.string.text_apply)) }
        else TextButton(close) { Text(tr(R.string.text_close)) }
    })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateSearchDialog(current: ClosedRange<LocalDate>?, close: () -> Unit, choose: (ClosedRange<LocalDate>?) -> Unit) {
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = current?.start?.toEpochDay()?.times(MILLIS_PER_DAY),
        initialSelectedEndDateMillis = current?.endInclusive?.toEpochDay()?.times(MILLIS_PER_DAY),
        yearRange = 1..9999,
    )
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                DateRangePicker(state, Modifier.weight(1f).widthIn(max = 620.dp).fillMaxWidth(),
                    title = { Text(tr(R.string.search_choose_dates), Modifier.padding(start = 16.dp, top = 12.dp)) })
                FlowRow(Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    if (current != null) TextButton({ choose(null) }) { Text(tr(R.string.search_remove_filter)) }
                    TextButton(close) { Text(tr(R.string.text_cancel)) }
                    Button({
                        val from = state.selectedStartDateMillis
                        val until = state.selectedEndDateMillis
                        if (from != null && until != null) choose(LocalDate.ofEpochDay(from / MILLIS_PER_DAY)..LocalDate.ofEpochDay(until / MILLIS_PER_DAY))
                    }, enabled = state.selectedStartDateMillis != null && state.selectedEndDateMillis != null) {
                        Text(tr(R.string.text_apply))
                    }
                }
            }
        }
    }
}
