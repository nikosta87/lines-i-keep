@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import android.net.Uri

enum class LibrarySection(private val titleRes: Int, val path: String, val field: String = "name", val editable: Boolean = true) {
    Search(R.string.text_search_server, "/moments", editable = false),
    Journals(R.string.text_journals, "/journals/", "title"), Tags(R.string.text_tags, "/tags/"), People(R.string.text_people, "/people/"),
    Activities(R.string.text_activities, "/activities"), Moods(R.string.text_moods, "/moods/"),
    PeopleGroups(R.string.text_people_groups, "/people-groups/"), ActivityGroups(R.string.text_activity_groups, "/activity-groups/"),
    MoodGroups(R.string.text_mood_groups, "/moods/groups"), Goals(R.string.text_goals, "/goals", "title"),
    GoalCategories(R.string.m8_categories, "/goal-categories"),
    Prompts(R.string.text_writing_prompts, "/prompts/", "text", false), Memories(R.string.text_memories, "/moments/memories", editable = false),
    Drafts(R.string.text_server_drafts, "/entries/drafts", "title", false), Media(R.string.text_media, "/media", editable = false),
    Faces(R.string.text_people_from_immich, "/integrations/immich/people", editable = false),
    Insights(R.string.text_server_statistics, "/analytics/dashboard", editable = false),
    Account(R.string.text_account_and_data_transfer, "/users/me", editable = false);

    val title get() = tr(titleRes)
}

internal val JSONObject.recordId: String get() = getString("id")
internal fun Any?.rows(key: String = "items"): List<JSONObject> = when (this) {
    is JSONArray -> objects()
    is JSONObject -> getJSONArray(key).objects()
    else -> emptyList()
}

@Composable
internal fun RequestStatus(model: JournalModel) {
    if (model.operation == Operation.Library) LinearProgressIndicator(Modifier.fillMaxWidth())
    model.failure?.takeIf { it.operation == Operation.Library }?.let { ErrorPanel(it.message) }
}

private val libraryGroups = listOf(
    R.string.library_browse to listOf(LibrarySection.Drafts, LibrarySection.Media, LibrarySection.Memories, LibrarySection.Prompts, LibrarySection.Search),
    R.string.library_organize to listOf(LibrarySection.Journals, LibrarySection.Tags, LibrarySection.People, LibrarySection.PeopleGroups, LibrarySection.Faces),
    R.string.library_tracking to listOf(LibrarySection.Moods, LibrarySection.MoodGroups, LibrarySection.Activities, LibrarySection.ActivityGroups,
        LibrarySection.Goals, LibrarySection.GoalCategories, LibrarySection.Insights),
    R.string.text_profile to listOf(LibrarySection.Account),
)

@Composable
fun LibraryPage(model: JournalModel, screen: Overlay.Library, back: () -> Unit) {
    val section = screen.section
    val filter = screen.filter
    fun open(section: LibrarySection, filter: Pair<String, String>? = null) {
        model.clearFailure()
        model.overlay = Overlay.Library(section, filter, parent = screen)
    }
    if (section == null) {
        Page {
            libraryGroups.forEach { (label, destinations) ->
                SettingsGroup(tr(label)) {
                    destinations.forEach { destination ->
                        ListItem(
                            onClick = { open(destination) },
                            trailingContent = { Mark(Glyph.Forward, size = 18) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        ) { Text(destination.title) }
                    }
                }
            }
        }
        return
    }
    if (section == LibrarySection.Account) { AccountPage(model, screen.accountTab); return }
    if (section == LibrarySection.Insights) { ServerInsights(model); return }
    if (section == LibrarySection.Media) { MediaLibraryGrid(model, back); return }
    if (section == LibrarySection.Prompts) {
        Page { PromptBrowser(model) { prompt -> model.start(Overlay.Write(model.snapshot.todayInJournalZone(), prompt = prompt)) } }
        return
    }
    val paged = section in listOf(LibrarySection.Tags, LibrarySection.People, LibrarySection.Activities,
        LibrarySection.Drafts, LibrarySection.Search, LibrarySection.Faces)
    var records by remember { mutableStateOf(emptyList<JSONObject>()) }
    var next by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var applied by rememberSaveable { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }
    var includeArchivedPeople by rememberSaveable { mutableStateOf(false) }
    var merging by remember(section) { mutableStateOf<JSONObject?>(null) }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var linking by remember { mutableStateOf<JSONObject?>(null) }
    var deleting by remember { mutableStateOf<JSONObject?>(null) }
    var history by remember { mutableStateOf<List<JSONObject>?>(null) }
    val searchable = section in listOf(LibrarySection.Search, LibrarySection.People, LibrarySection.Tags, LibrarySection.Activities, LibrarySection.Faces)
    suspend fun load(continuation: String? = null, removedDraft: String? = null) {
        val args = mutableListOf<String>()
        if (section == LibrarySection.Search && filter != null) args += filter.first + "=" + Uri.encode(filter.second)
        if (paged) args += "limit=40"
        if (section == LibrarySection.Journals || section == LibrarySection.Goals ||
            section == LibrarySection.People && includeArchivedPeople) args += "include_archived=true"
        if (searchable && applied.isNotBlank()) {
            args += "search=${Uri.encode(applied)}"
        }
        continuation?.let(args::add)
        val result = model.api(section.path + if (args.isEmpty()) "" else args.joinToString("&", "?"))
        val batch = result.rows(if (section == LibrarySection.Faces) "people" else "items")
        val results = if (section == LibrarySection.Activities && continuation == null) model.activityMatches(applied, batch) else batch
        records = if (continuation == null) results.filterNot { removedDraft != null && it.recordId == removedDraft } else (records + batch).distinctBy { it.optString("id", it.optString("external_person_id")) }
        next = when {
            !paged -> null
            section == LibrarySection.Faces -> (result as JSONObject).takeIf { it.optBoolean("has_more") }?.let { "page=${it.getInt("page") + 1}" }
            section == LibrarySection.Search -> (result as JSONObject).textOrNull("next_cursor_id")?.let {
                "cursor_id=${Uri.encode(it)}&cursor_logged_at_utc=${Uri.encode(result.getString("next_cursor_logged_at_utc"))}"
            }
            batch.size == 40 -> "offset=${(continuation?.substringAfter("offset=")?.toIntOrNull() ?: 0) + batch.size}"
            else -> null
        }
        ready = true
    }
    suspend fun currentDraft(id: String): JSONObject? = ifServerResourcePresent {
        model.api("/entries/${Uri.encode(id)}") as JSONObject
    }?.takeIf { it.getBoolean("is_draft") }

    suspend fun removeDraftRow(id: String) {
        records = records.filterNot { it.recordId == id }
        load(removedDraft = id)
    }

    fun reload() = model.libraryAction { load() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun search() {
        if (model.busy) return
        applied = query.trim()
        keyboard?.hide()
        reload()
    }
    LaunchedEffect(section) { reload() }
    fun mutate(path: String, method: String, payload: Any? = null, expectedOrder: List<String>? = null) = model.libraryAction {
        if (expectedOrder != null && model.api(if (section == LibrarySection.Goals) section.path + "?include_archived=true" else section.path).rows().map { it.recordId } != expectedOrder) {
            load()
            throw IllegalArgumentException(tr(R.string.mood_order_changed))
        }
        model.api(path, method, payload)
        load()
        if (section in listOf(LibrarySection.Journals, LibrarySection.Moods, LibrarySection.People, LibrarySection.Tags)) model.reloadLibrarySnapshot()
    }
    fun restorePerson(row: JSONObject, path: String) = model.libraryAction {
        val restored = try {
            model.api("$path/restore", "POST") as JSONObject
        } catch (error: ServerException) {
            when (error.status) {
                400, 409 -> throw IllegalArgumentException(tr(R.string.library_restore_name_conflict, row.getString("name")))
                404 -> throw IllegalArgumentException(tr(R.string.library_restore_missing))
                else -> throw error
            }
        }
        records = records.map { if (it.recordId == restored.recordId) restored else it }
        try { load() } finally { model.reloadLibrarySnapshot() }
    }
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = LocalJournalLayout.current.pagePadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (model.operation == Operation.Library || model.failure?.operation == Operation.Library) {
            stickyHeader(key = "library-status") {
                Surface(color = MaterialTheme.colorScheme.surface) { RequestStatus(model) }
            }
        }
        item(key = "library-controls") {
            if (searchable) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(if (section == LibrarySection.Search) tr(R.string.text_search_entries_on_the_server) else tr(R.string.text_search_term)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton({ query = ""; search() }, enabled = !model.busy) {
                        Mark(Glyph.Close, description = tr(R.string.text_clear_search))
                    }
                })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
                if (section == LibrarySection.People) FilterChip(includeArchivedPeople, {
                    includeArchivedPeople = !includeArchivedPeople
                    reload()
                }, enabled = !model.busy, label = { Text(tr(R.string.library_include_archived_people)) })
                OutlinedButton({ if (searchable) search() else reload() }, enabled = !model.busy) { Text(if (searchable) tr(R.string.text_search) else tr(R.string.text_refresh)) }
                if (section.editable) Button({ editing = JSONObject() }, enabled = !model.busy) { Text(tr(R.string.text_create_new)) }
                if (section == LibrarySection.Goals) TextButton({ open(LibrarySection.GoalCategories) },
                    enabled = !model.busy) { Text(tr(R.string.m8_categories)) }
                if (section == LibrarySection.Moods) TextButton({ open(LibrarySection.MoodGroups) },
                    enabled = !model.busy) { Text(tr(R.string.text_mood_groups)) }
            }
            if (section == LibrarySection.Tags) UnusedTagCleanup(model) {
                try { load() } finally { model.reloadLibrarySnapshot() }
            }
            if (ready && records.isEmpty()) EmptyCard(tr(R.string.text_no_results))
        }
        items(records, key = { it.optString("id", it.optString("external_person_id")) }) { row ->
            val id = row.optString("id", row.optString("external_person_id"))
            val path = section.path.trimEnd('/') + "/" + Uri.encode(id)
            val archived = row.optBoolean("is_archived") || row.textOrNull("archived_at") != null
            val name = row.textOrNull(section.field)?.let(section::labelFor) ?: row.optJSONObject("entry")?.textOrNull("title") ?: row.textOrNull("note")
                ?: row.textOrNull("alt_text") ?: row.textOrNull("logged_date_tz") ?: row.textOrNull("media_type") ?: tr(R.string.text_untitled)
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    val hasMenu = section == LibrarySection.People || section == LibrarySection.Tags || section == LibrarySection.Goals
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            when (section) {
                                LibrarySection.People -> PersonPhotoHeader(model, row) { updated ->
                                    records = records.map { if (it.recordId == updated.recordId) updated else it }
                                }
                                LibrarySection.Journals, LibrarySection.Goals, LibrarySection.GoalCategories -> {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
                                        JournalIconMark(row.textOrNull("icon"), row.textOrNull("color") ?: row.argbHex().ifEmpty { null })
                                        Text(name, style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                                LibrarySection.Moods, LibrarySection.MoodGroups -> MoodLibraryHeading(row, section)
                                else -> Text(name, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        if (hasMenu) {
                            RecordMenu(name, enabled = !model.busy) { close ->
                                fun choose(action: () -> Unit) {
                                    close()
                                    model.clearFailure()
                                    action()
                                }
                                if (section == LibrarySection.Goals) {
                                    DropdownMenuItem(text = { Text(tr(R.string.text_history)) }, onClick = {
                                        choose { model.libraryAction { history = model.api("$path/logs").rows() } }
                                    })
                                    val index = records.indexOf(row)
                                    fun move(to: Int) = choose {
                                        val previous = records.map { it.recordId }
                                        val changes = moodOrderPayload(moveMoodItem(previous, index, to), groups = true)
                                        mutate(section.path + "/reorder", "PUT", changes, expectedOrder = previous)
                                    }
                                    if (index > 0) DropdownMenuItem(text = { Text(tr(R.string.text_move_up)) }, onClick = { move(index - 1) })
                                    if (index < records.lastIndex) DropdownMenuItem(text = { Text(tr(R.string.library_move_down)) }, onClick = { move(index + 1) })
                                } else {
                                    DropdownMenuItem(text = { Text(tr(R.string.library_merge)) }, onClick = { choose { merging = row } })
                                }
                                if (section != LibrarySection.Tags) {
                                    DropdownMenuItem(text = { Text(tr(if (archived) R.string.text_restore else R.string.text_archive)) },
                                        onClick = { choose {
                                            when {
                                                section == LibrarySection.Goals && archived -> mutate("$path/unarchive", "POST")
                                                section == LibrarySection.Goals -> mutate("$path/archive", "PATCH")
                                                archived -> restorePerson(row, path)
                                                else -> deleting = row
                                            }
                                        } })
                                }
                                if (section != LibrarySection.People) {
                                    HorizontalDivider()
                                    DropdownMenuItem(text = { Text(tr(R.string.text_delete), color = MaterialTheme.colorScheme.error) },
                                        onClick = { choose { deleting = row } })
                                }
                            }
                        }
                    }
                    if (section == LibrarySection.Goals) {
                        val goal = GoalFields.read(row)
                        Text(listOfNotNull(tr(if (goal.type == "avoid") R.string.m8_avoid else R.string.m8_achieve),
                            tr(R.string.m8_progress, row.optInt("current_period_completed"), row.optInt("target_count", 1)).takeIf { goal.type == "achieve" },
                            row.optJSONObject("category")?.let(LibrarySection.GoalCategories::displayName), goal.reminder,
                            tr(R.string.m8_paused).takeIf { goal.paused }).joinToString(" · "))
                    }
                    if (archived) Text(tr(R.string.text_archived))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
                        if (section.editable) {
                            TextButton({ editing = row }, enabled = !model.busy, modifier = Modifier.semantics {
                                contentDescription = tr(R.string.library_edit_named, name)
                            }) { Text(tr(R.string.text_edit)) }
                            if (!hasMenu) TextButton({ deleting = row }, enabled = !model.busy) { Text(tr(R.string.text_delete)) }
                        }
                        if (section == LibrarySection.Moods || section == LibrarySection.MoodGroups) {
                            val index = records.indexOf(row)
                            MoodOrderControls(name, index, records.size, !model.busy) { to ->
                                val previous = records.map { it.recordId }
                                val ordered = moveMoodItem(previous, index, to)
                                val groups = section == LibrarySection.MoodGroups
                                mutate(if (groups) "/moods/groups/reorder" else "/moods/reorder", "PUT", moodOrderPayload(ordered, groups), previous)
                            }
                        }
                        if (section == LibrarySection.GoalCategories) {
                            val index = records.indexOf(row)
                            MoodOrderControls(name, index, records.size, !model.busy) { to ->
                                val previous = records.map { it.recordId }
                                val changes = moodOrderPayload(moveMoodItem(previous, index, to), groups = true)
                                mutate(section.path + "/reorder", "PUT", changes, expectedOrder = previous)
                            }
                        }
                        if (section == LibrarySection.Journals) {
                            TextButton({ mutate(path, "PUT", JSONObject().put("is_favorite", !row.optBoolean("is_favorite"))) }, enabled = !model.busy) {
                                Text(if (row.optBoolean("is_favorite")) tr(R.string.text_remove_from_favorites) else tr(R.string.text_add_to_favorites))
                            }
                            val i = records.indexOf(row)
                            if (i > 0 && records[i-1].optBoolean("is_favorite") == row.optBoolean("is_favorite")) TextButton({
                                val reordered = records.toMutableList().apply { add(i - 1, removeAt(i)) }
                                mutate("/journals/reorder", "PUT", JSONObject().put("updates", JSONArray(reordered.mapIndexed { pos, journal ->
                                    JSONObject().put("id", journal.recordId).put("position", pos)
                                })))
                            }, enabled = !model.busy) { Text(tr(R.string.text_move_up)) }
                        }
                        if (section == LibrarySection.Journals) {
                            TextButton({ mutate(path + if (archived) "/unarchive" else "/archive", "POST") }, enabled = !model.busy) {
                                Text(if (archived) tr(R.string.text_restore) else tr(R.string.text_archive))
                            }
                        }
                        val filterName = when (section) {
                            LibrarySection.Tags -> "tag_ids"
                            LibrarySection.People -> "person_ids"
                            LibrarySection.Activities -> "activity_ids"
                            LibrarySection.Moods -> "mood_ids"
                            LibrarySection.Journals -> "journal_id"
                            LibrarySection.Goals -> "goal_id"
                            else -> null
                        }
                        if (filterName != null) TextButton({ open(LibrarySection.Search, filterName to id) }, enabled = !model.busy,
                            modifier = Modifier.semantics { contentDescription = tr(R.string.library_related_named, name) }) {
                            Text(tr(R.string.text_related_moments))
                        }
                        when (section) {
                            LibrarySection.Goals -> {
                                if (!archived && !row.optBoolean("is_paused")) TextButton({ mutate("$path/toggle", "POST", JSONObject().put("logged_date", model.snapshot.todayInJournalZone().toString())) }, enabled = !model.busy) {
                                    Text(tr(R.string.m8_toggle_manual))
                                }
                            }
                            LibrarySection.Drafts -> {
                                Button({ model.libraryAction {
                                    val entry = currentDraft(id)
                                    if (entry == null || ifServerResourcePresent { model.readRemote(entry.getString("moment_id")) } == null) {
                                        removeDraftRow(id)
                                    }
                                } }, enabled = !model.busy) { Text(tr(R.string.text_open_moment)) }
                                TextButton({ deleting = row }, enabled = !model.busy) { Text(tr(R.string.text_delete_draft)) }
                            }
                            LibrarySection.Memories, LibrarySection.Search ->
                                Button({ model.libraryAction { model.readRemote(row.textOrNull("moment_id") ?: id) } }, enabled = !model.busy) { Text(tr(R.string.text_open_moment)) }
                            LibrarySection.Faces -> if (row.isNull("mapped_person")) TextButton({ linking = row }, enabled = !model.busy) {
                                Text(tr(R.string.text_import_person))
                            } else Text(tr(R.string.text_linked))
                            else -> Unit
                        }
                    }
                }
            }
        }
        next?.let { cursor -> item { OutlinedButton({ model.libraryAction { load(cursor) } }, enabled = !model.busy) { Text(tr(R.string.text_load_more)) } } }
    }
    merging?.let { source ->
        LibraryMergeDialog(model, section, source, close = { merging = null }) { target ->
            model.libraryAction {
                val updated = try {
                    model.api(mergeLibraryPath(section, source, target), "POST") as JSONObject
                } catch (error: ServerException) {
                    when (error.status) {
                        404 -> throw IllegalArgumentException(tr(R.string.library_merge_missing))
                        400, 409 -> throw IllegalArgumentException(tr(if (section == LibrarySection.People)
                            R.string.library_merge_person_invalid else R.string.library_merge_tag_invalid))
                        else -> throw error
                    }
                }
                records = confirmedMergeRows(records, section, source.recordId, updated, includeArchivedPeople)
                next = null
                merging = null
                try { load() } finally { model.reloadLibrarySnapshot() }
            }
        }
    }
    linking?.let { face ->
        var term by remember(face) { mutableStateOf(face.textOrNull("name").orEmpty()) }
        var options by remember(face) { mutableStateOf(emptyList<JSONObject>()) }
        fun importPerson(person: JSONObject?) = model.libraryAction {
            val item = JSONObject().put("external_person_id", face.getString("external_person_id"))
                .put("mode", if (person == null) "create" else "link").put("person_id", person?.recordId).put("name", term.trim())
            val result = model.api("/integrations/immich/people/import", "POST", JSONObject().put("people", JSONArray().put(item)))
            require(result.rows("results").single().isNull("error")) { tr(R.string.text_could_not_import_this_person) }
            linking = null
            load()
        }
        AlertDialog(onDismissRequest = { if (!model.busy) linking = null }, title = { Text(tr(R.string.text_import_person_from_immich)) },
            text = { Column {
                RequestStatus(model)
                OutlinedTextField(term, { term = it }, label = { Text(tr(R.string.text_name)) }, singleLine = true)
                TextButton({ model.libraryAction { options = model.api("/people/?q=${Uri.encode(term)}&limit=50").rows() } }, enabled = !model.busy) { Text(tr(R.string.text_find_existing_person)) }
                LazyColumn(Modifier.heightIn(max = 240.dp)) { items(options, key = { it.recordId }) { person ->
                    TextButton({ importPerson(person) }, enabled = !model.busy) { Text(tr(R.string.text_link_to, person.getString("name"))) }
                } }
            } }, confirmButton = { Button({ importPerson(null) }, enabled = term.isNotBlank() && !model.busy) { Text(tr(R.string.text_create_new)) } },
            dismissButton = { TextButton({ linking = null }, enabled = !model.busy) { Text(tr(R.string.text_cancel)) } })
    }
    editing?.let { row ->
        LibraryEdit(section, row, model, { editing = null }) { payload ->
            val id = row.textOrNull("id")
            model.libraryAction {
                if (section == LibrarySection.MoodGroups && id != null && payload.has("mood_ids")) {
                    val latest = model.api(section.path).rows().find { it.recordId == id }
                    require(latest != null && moodMembers(latest) == moodMembers(row)) { tr(R.string.mood_group_changed) }
                }
                model.api(if (id == null) section.path else section.path.trimEnd('/') + "/" + Uri.encode(id), if (id == null) "POST" else "PUT", payload)
                editing = null
                load()
                if (section == LibrarySection.Journals || section == LibrarySection.Moods) model.reloadLibrarySnapshot()
            }
        }
    }
    deleting?.let { row ->
        var titleConfirmation by remember(row) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(tr(if (section == LibrarySection.People)
            R.string.library_archive_person_title else R.string.text_confirm_deletion)) },
            text = { Column {
                if (section == LibrarySection.Journals) {
                    Text(tr(R.string.text_the_entries_in_this_journal_will_lose_their, row.optString(section.field)))
                    OutlinedTextField(titleConfirmation, { titleConfirmation = it }, singleLine = true)
                } else if (section == LibrarySection.MoodGroups || section == LibrarySection.Moods) {
                    Text(tr(if (section == LibrarySection.MoodGroups) R.string.mood_group_delete_confirm
                        else R.string.mood_delete_confirm, section.displayName(row)))
                } else if (section == LibrarySection.People) {
                    Text(tr(R.string.library_archive_person_confirm, row.getString("name")))
                } else if (section == LibrarySection.GoalCategories) {
                    Text(tr(R.string.m8_delete_category, section.displayName(row)))
                } else if (section == LibrarySection.Drafts) {
                    Text(tr(R.string.server_draft_delete_confirm, row.textOrNull("title") ?: tr(R.string.text_untitled)))
                } else Text(tr(R.string.text_remove_from_your_library, section.displayName(row)))
            } },
            confirmButton = { TextButton({
                deleting = null
                if (section == LibrarySection.Drafts) model.libraryAction {
                    val id = row.recordId
                    if (currentDraft(id) != null) {
                        ifServerResourcePresent { model.api("/entries/${Uri.encode(id)}", "DELETE") }
                    }
                    removeDraftRow(id)
                    model.reloadLibrarySnapshot()
                } else mutate(section.path.trimEnd('/') + "/" + Uri.encode(row.recordId), "DELETE")
            }, enabled = !model.busy && (section != LibrarySection.Journals || titleConfirmation == row.optString(section.field))) {
                Text(tr(if (section == LibrarySection.People) R.string.text_archive else R.string.text_delete))
            } },
            dismissButton = { TextButton({ deleting = null }) { Text(tr(R.string.text_cancel)) } })
    }
    history?.let { logs -> AlertDialog(onDismissRequest = { history = null }, title = { Text(tr(R.string.text_goal_history)) },
        text = { LazyColumn { if (logs.isEmpty()) item { Text(tr(R.string.text_no_completions_yet)) }; items(logs) { Text(serverDayLabel(it.optString("logged_date"), java.time.format.FormatStyle.MEDIUM, appLocale()) + " · " + goalLogLabel(it.optString("status"))) } } },
        confirmButton = { TextButton({ history = null }) { Text(tr(R.string.text_close)) } }) }
}

@Composable
private fun RecordMenu(name: String, enabled: Boolean, items: @Composable (close: () -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, enabled = enabled) {
            Mark(Glyph.More, description = tr(R.string.library_actions_named, name))
        }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            items { expanded = false }
        }
    }
}

internal fun journalChanges(row: JSONObject, title: String, description: String, color: String?, icon: String?): JSONObject {
    val creating = !row.has("id")
    return JSONObject().apply {
        if (creating || title != row.optString("title")) put("title", title)
        if (description != row.textOrNull("description").orEmpty()) put("description", description)
        if (color != row.textOrNull("color")) put("color", color)
        putJournalIconChange(row.textOrNull("icon"), icon)
    }
}

@Composable
private fun LibraryEdit(section: LibrarySection, row: JSONObject, model: JournalModel, close: () -> Unit, save: (JSONObject) -> Unit) {
    if (section == LibrarySection.Goals) {
        GoalEdit(row, model, close, save)
        return
    }
    if (section == LibrarySection.GoalCategories) {
        GoalCategoryEdit(row, model, close, save)
        return
    }
    if (section == LibrarySection.Moods || section == LibrarySection.MoodGroups) {
        MoodDefinitionEdit(section, row, model, close, save)
        return
    }
    var name by remember(row) { mutableStateOf(section.displayName(row)) }
    var color by remember(row) { mutableStateOf(row.textOrNull("color")) }
    val originalIcon = row.textOrNull("icon")
    var icon by rememberSaveable(row.optString("id")) { mutableStateOf(originalIcon) }
    var description by remember(row) { mutableStateOf(row.textOrNull("description").orEmpty()) }
    val groupSource = when (section) {
        LibrarySection.Activities -> "/activity-groups/"
        LibrarySection.People -> "/people-groups/"
        else -> null
    }
    var groups by remember(row) { mutableStateOf(emptyList<JSONObject>()) }
    val originalGroups = remember(row) {
        when (section) {
            LibrarySection.Activities -> listOfNotNull(row.textOrNull("group_id"))
            LibrarySection.People -> row.optJSONArray("groups")?.objects().orEmpty().map { it.recordId }
            else -> emptyList()
        }
    }
    var selection by remember(row) { mutableStateOf(originalGroups) }
    LaunchedEffect(row) { if (groupSource != null) model.libraryAction { groups = model.api(groupSource).rows() } }
    AlertDialog(onDismissRequest = { if (!model.busy) close() }, title = { Text(section.title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            RequestStatus(model)
            OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(tr(R.string.text_name)) })
            if (section == LibrarySection.Journals) OutlinedTextField(description, { description = it }, label = { Text(tr(R.string.text_description)) })
            if (groups.isNotEmpty()) FlowRow { groups.forEach { group ->
                val id = group.recordId
                FilterChip(id in selection, { selection = if (id in selection) selection - id else if (section == LibrarySection.Activities) listOf(id) else selection + id },
                    { Text(if (section == LibrarySection.Activities) LibrarySection.ActivityGroups.displayName(group) else group.getString("name")) })
            } }
            if (section == LibrarySection.Journals) JournalIconField(icon, color, enabled = !model.busy) { icon = it }
            if (section == LibrarySection.Journals) FlowRow {
                listOf(tr(R.string.text_green) to "#22C55E", tr(R.string.text_red) to "#EF4444", tr(R.string.text_blue) to "#3B82F6").forEach { (title, value) ->
                    FilterChip(color == value, { color = value }, { Text(title) })
                }
            }
        } }, confirmButton = { Button({
            if (section == LibrarySection.Journals) {
                val changes = journalChanges(row, name.trim(), description, color, icon)
                if (changes.length() == 0) close() else save(changes)
            } else save(JSONObject().put(section.field, section.nameForSave(row, name)).apply {
                if (selection != originalGroups) when (section) {
                    LibrarySection.Activities -> put("group_id", selection.firstOrNull() ?: JSONObject.NULL)
                    LibrarySection.People -> put("group_ids", JSONArray(selection))
                    else -> Unit
                }
            })
        }, enabled = name.isNotBlank() && !model.busy) { Text(tr(R.string.text_save)) } },
        dismissButton = { TextButton(close, enabled = !model.busy) { Text(tr(R.string.text_cancel)) } })
}
