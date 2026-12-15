@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.linesikeep.android

import android.os.Build
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.collectLatest
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.FormatStyle

@Composable
fun JournalPage(
    model: JournalModel, snapshot: Snapshot, connected: Boolean, busy: Boolean, open: (Moment) -> Unit,
    usePrompt: () -> Unit, checkIn: () -> Unit, loadOlder: () -> Unit, togglePin: (Moment) -> Unit, refresh: () -> Unit, createJournal: () -> Unit,
    draftCard: @Composable () -> Unit, syncError: @Composable () -> Unit,
    chooseJournal: () -> Unit, refreshing: Boolean, state: LazyListState, selectedId: String?,
) {
    var pinnedOnly by rememberSaveable { mutableStateOf(false) }
    val selection = model.timelineJournals
    val journalId = selection.selected
    val removed = (model.deferredRemoval as? DeferredRemoval.Demo)?.value
    val moments = remember(snapshot.moments, selection, pinnedOnly, removed) {
        snapshot.timeline.filter { moment ->
            moment != removed && (!pinnedOnly || moment.pinned) && selection.includes(moment.journalId)
        }
    }
    LaunchedEffect(snapshot.nextCursor, pinnedOnly, selection) {
        if (snapshot.nextCursor != null && (pinnedOnly || journalId != null || selection.hidden.isNotEmpty() && moments.isEmpty())) loadOlder()
    }
    val grouped = remember(moments) { moments.groupBy(Moment::date) }
    val today = snapshot.todayInJournalZone()
    val daily = remember(snapshot.prompt, today, appLocale()) { snapshot.dailyPrompt() }
    val journalList: @Composable () -> Unit = {
        LazyColumn(
            state = state,
            modifier = Modifier.widthIn(max = JournalLayout.ReadingWidth).fillMaxWidth().fillMaxHeight(),
            contentPadding = LocalJournalLayout.current.run { pagePadding(actionClearance) },
            verticalArrangement = Arrangement.spacedBy(JournalLayout.RowGap),
        ) {
            item(key = "header") {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = pinnedOnly, onClick = { pinnedOnly = !pinnedOnly },
                        label = { Text(tr(R.string.text_pinned)) }, leadingIcon = {
                            Mark(if (pinnedOnly) Glyph.Check else Glyph.Pin, size = 16)
                        })
                    TimelineViewMenu()
                    FilledTonalButton(onClick = checkIn, enabled = !busy, contentPadding = PaddingValues(horizontal = 14.dp)) {
                        Mark(Glyph.Plus, size = 16)
                        Spacer(Modifier.width(4.dp))
                        Text(tr(R.string.text_record_mood))
                    }
                }
                BackupReminderRow(model)
                if (LocalReadingPrefs.current.showPrompt && daily.text.isNotBlank()) TextButton(onClick = usePrompt, enabled = !busy) {
                    Mark(Glyph.Spark, description = tr(R.string.home_use_prompt), size = 17)
                    Spacer(Modifier.width(6.dp))
                    Text(daily.text, style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = journalSerif, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic))
                }
                syncError()
                draftCard()
            }
            if (moments.isEmpty()) {
                item(key = "empty") {
                    EmptyCard(when {
                        pinnedOnly -> tr(R.string.text_no_pinned_moments_here_yet)
                        journalId != null -> tr(R.string.text_this_journal_has_no_entries_yet)
                        selection.hidden.isNotEmpty() -> tr(R.string.timeline_no_visible)
                        !connected -> tr(R.string.local_empty)
                        else -> tr(R.string.text_your_entries_and_check_ins_will_appear_here)
                    })
                    if (pinnedOnly) TextButton({ pinnedOnly = false }) { Text(tr(R.string.text_clear_pin_filter)) }
                    else if (journalId != null) TextButton({ model.selectTimelineJournal(null) }) { Text(tr(R.string.text_show_all_moments)) }
                    else if (selection.hidden.isNotEmpty()) TextButton(chooseJournal) { Text(tr(R.string.timeline_visibility)) }
                    else if (snapshot.journals.isEmpty() && connected && !snapshot.cached) {
                        TextButton(createJournal, enabled = !busy) { Text(tr(R.string.text_new_journal)) }
                    }
                }
            }
            grouped.forEach { (date, entries) ->
                item(key = "day-$date") {
                    val label = when (date) {
                        today -> monthDayLabel(today, weekday = true, locale = appLocale())
                        today.minusDays(1) -> tr(R.string.home_yesterday)
                        else -> dayLabel(date, FormatStyle.LONG, appLocale())
                    }
                    Text(label, Modifier.padding(top = 10.dp, bottom = 3.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(entries, key = { moment -> "moment-" + moment.id }) { moment ->
                    Box(Modifier.animateItem()) {
                        MomentRow(moment, snapshot, open, if (snapshot.cached) null else togglePin, !busy,
                            showDate = false, model = model, selected = moment.id == selectedId,
                            view = LocalReadingPrefs.current.timelineView)
                    }
                }
            }
            if (snapshot.nextCursor != null) item { OutlinedButton(loadOlder, enabled = !busy) { Text(tr(R.string.text_load_older_moments)) } }
        }
    }
    Box(
        Modifier.fillMaxSize().imePadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.TopCenter,
    ) {
        if (connected) {
            PullToRefreshBox(refreshing, onRefresh = refresh, contentAlignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize().semantics {
                    if (!busy) customActions = listOf(androidx.compose.ui.semantics.CustomAccessibilityAction(tr(R.string.text_refresh)) {
                        refresh()
                        true
                    })
                }) { journalList() }
        } else {
            journalList()
        }
    }
}

@Composable
internal fun JournalDialogs(model: JournalModel, choosingJournal: Boolean, creating: Boolean,
                            choose: (Boolean) -> Unit, create: (Boolean) -> Unit) {
    var journalName by rememberSaveable { mutableStateOf("") }
    var journalIcon by rememberSaveable { mutableStateOf<String?>(null) }
    val busy = model.busy
    val creationError = model.failure?.takeIf { it.operation == Operation.Journal }?.message
    val closeCreate = {
        if (!busy) {
            create(false)
            journalName = ""
            journalIcon = null
            model.clearFailure()
        }
    }
    if (choosingJournal) TimelineVisibilityDialog(model, close = { choose(false) }, create = {
        choose(false)
        create(true)
    })
    if (creating) AlertDialog(
        onDismissRequest = closeCreate,
        title = { Text(tr(R.string.text_new_journal)) },
        text = {
            Column {
                creationError?.let { ErrorPanel(it) }
                OutlinedTextField(journalName, { journalName = it; model.clearFailure() }, label = { Text(tr(R.string.text_name)) }, singleLine = true, enabled = !busy)
                JournalIconField(journalIcon, null, enabled = !busy) { journalIcon = it }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    model.createJournal(journalName.trim(), journalIcon) {
                        create(false)
                        journalName = ""
                        journalIcon = null
                    }
                },
                enabled = !busy && journalName.isNotBlank(),
            ) { Text(if (busy) tr(R.string.text_creating) else tr(R.string.text_create)) }
        },
        dismissButton = { TextButton(closeCreate, enabled = !busy) { Text(tr(R.string.text_cancel)) } },
    )
}

@Composable
fun InsightsPage(snapshot: Snapshot) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val locale = appLocale()
    val today = snapshot.todayInJournalZone()
    val week = (6L downTo 0L).map { today.minusDays(it) }
    val thisWeek = snapshot.moments.filter { it.date in week }
    val counts = snapshot.moments.filter { it.date in today.minusDays(29)..today }.groupingBy(Moment::moodId).eachCount()
    val moodTotal = counts.filterKeys { it != null }.values.sum()
    Page {
        PageIntroduction(tr(R.string.text_your_writing_rhythm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard(Modifier.weight(1f), displayNumber(snapshot.moments.count { it.entryId != null }, locale),
                tr(R.string.text_entries_652), true)
            StatCard(Modifier.weight(1f), displayNumber(thisWeek.map(Moment::date).distinct().size, locale),
                tr(R.string.text_active_days), false)
        }
        Spacer(Modifier.height(14.dp))
        Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(tr(R.string.text_last_7_days), style = type.titleLarge)
                Spacer(Modifier.height(14.dp))
                val dayCounts = thisWeek.groupingBy(Moment::date).eachCount()
                val max = dayCounts.values.maxOrNull()?.coerceAtLeast(1) ?: 1
                WeekdayRow(week, gap = 6.dp) { date, label, fullName ->
                    val count = dayCounts[date] ?: 0
                    val spoken = pluralStringResource(R.plurals.insights_weekday_moments, count, fullName, count)
                    Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = spoken },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(60.dp), contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.width(19.dp).height((5 + 55f * count / max).dp)
                                .background(if (count > 0) colors.primary else colors.outlineVariant, CircleShape))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(label, style = type.labelMedium)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(tr(R.string.text_moods), style = type.headlineMedium)
        Text(tr(R.string.text_last_30_days), style = type.bodyMedium, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        val used = snapshot.moods.filter { (counts[it.id] ?: 0) > 0 }.sortedByDescending { counts[it.id] }
        if (used.isEmpty()) EmptyCard(tr(R.string.text_your_check_ins_will_appear_here_as_a))
        used.forEach { mood ->
            val count = counts.getValue(mood.id)
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                MoodMark(mood, size = 23, color = colors.primary)
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(mood.label, style = type.titleMedium)
                    LinearProgressIndicator(progress = { count.toFloat() / moodTotal },
                        modifier = Modifier.fillMaxWidth().padding(top = 5.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(displayNumber(count, locale), style = type.labelLarge)
            }
        }
    }
}

@Composable
private fun StatCard(modifier: Modifier, value: String, label: String, primary: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge,
        color = if (primary) colors.primaryContainer else colors.tertiaryContainer,
        contentColor = if (primary) colors.onPrimaryContainer else colors.onTertiaryContainer) {
        Column(Modifier.padding(16.dp)) {
            Text(value, style = MaterialTheme.typography.displayMedium)
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun LoginPage(model: JournalModel) {
    val form = rememberSaveable(saver = ServerForm.saver) { ServerForm(null) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val busy = model.busy
    val servers = form.addresses
    val enabled = servers != null && (!servers.needsHttpConsent || form.confirmed) && email.isNotBlank() && password.isNotEmpty() && !busy
    val submit = {
        if (enabled) {
            passwordVisible = false
            focus.clearFocus()
            model.connect(checkNotNull(servers).external, email, password, form.confirmed, servers.home)
        }
    }
    Page(Modifier.imePadding()) {
        PageIntroduction(tr(R.string.text_sign_in_with_an_existing_journiv_account))
        val connectionFailure = model.failure?.takeIf { it.operation == Operation.Connect }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            ServerFields(form, model)
            OutlinedTextField(email, { email = it; model.clearFailure() }, Modifier.fillMaxWidth(),
                label = { Text(tr(R.string.text_email)) }, singleLine = true, enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }))
            OutlinedTextField(password, { password = it; model.clearFailure() }, Modifier.fillMaxWidth(),
                label = { Text(tr(R.string.text_password)) }, singleLine = true, enabled = !busy,
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }, enabled = !busy) {
                        Mark(if (passwordVisible) Glyph.EyeOff else Glyph.Eye,
                            description = if (passwordVisible) tr(R.string.text_hide_password) else tr(R.string.text_show_password), size = 22)
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }))
            HttpConsent(form, model)
            if (connectionFailure != null && !connectionFailure.localAccessBlocked) ErrorPanel(connectionFailure.message)
            if (connectionFailure?.localAccessBlocked == true) {
                LocalNetworkPanel(!busy) {
                    model.clearFailure()
                    submit()
                }
            } else Button(submit, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 51.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Mark(Glyph.Lock, size = 18)
                Spacer(Modifier.width(8.dp))
                Text(if (model.operation == Operation.Connect) tr(R.string.text_signing_in) else tr(R.string.text_sign_in))
            }
            LoginOptions(model, servers?.external, form.confirmed, email, password, servers?.home)
        }
    }
}

@Composable
fun ReadPage(
    moment: Moment, snapshot: Snapshot, model: JournalModel, busy: Boolean,
) {
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    val mood = snapshot.moods.find { it.id == moment.moodId }
    val journal = snapshot.journals.find { it.id == moment.journalId }
    val media = remember(moment) {
        (moment.rich?.runs.orEmpty().mapNotNull(moment::embeddedPhoto) + moment.photos).distinctBy { it.id }
    }
    var viewing by rememberSaveable(moment.id) { mutableStateOf<String?>(null) }
    Page(Modifier.semantics {
        paneTitle = moment.title.ifBlank { tr(if (moment.entryId == null) R.string.text_moment else R.string.text_entry) }
    }, bottomSpace = 88.dp) {
        if (moment.title.isNotBlank()) {
            Text(moment.title, Modifier.padding(bottom = JournalLayout.RowGap).semantics { heading() }, style = type.displayMedium)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(JournalLayout.RowGap),
            itemVerticalAlignment = Alignment.CenterVertically, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (journal != null) ReadTag(journal.label) { JournalIconMark(journal.icon, journal.color, size = 17) }
            if (mood != null) ReadTag(mood.label) { MoodMark(mood, size = 19) }
            PinButton(moment, !busy && !snapshot.cached, model::setPinned)
        }
        model.failure?.takeIf { it.operation == Operation.Pin }?.let { ErrorPanel(it.message) }
        Spacer(Modifier.height(10.dp))
        val labels = moment.readerLabels()
        if (labels.isNotEmpty()) Text(labels.joinToString(" · "), style = type.labelLarge)
        if (moment.place.isNotBlank()) Text(moment.place)
        if (moment.weather.isNotBlank()) Text(moment.weather)
        moment.promptText?.let { Text(it, style = type.titleMedium) }
        model.failure?.takeIf { it.operation == Operation.Library || it.operation == Operation.ExportPdf }?.let { ErrorPanel(it.message) }
        RichEntry(moment, model) { viewing = it.id }
        val mediaError = model.failure?.takeIf { it.operation == Operation.Media }?.message
        if (moment.mediaError || mediaError != null) {
            Spacer(Modifier.height(10.dp))
            ErrorPanel(mediaError ?: tr(R.string.text_could_not_load_photos), tr(R.string.text_reload_photos), { model.reloadPhotos(moment) }, !busy && !snapshot.cached)
        }
        val inline = moment.rich?.runs?.mapNotNull(DeltaRun::mediaSource).orEmpty()
        val gallery = moment.photos.filter { photo -> inline.none(photo::matchesEmbed) }
        if (gallery.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text(tr(if (gallery.any { !it.image }) R.string.gallery_media else R.string.text_photos), Modifier.semantics { heading() }, style = type.titleLarge)
            Spacer(Modifier.height(7.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(JournalLayout.RowGap), verticalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
                gallery.forEach { photo -> PhotoTile(photo, model, Modifier.size(112.dp)) { viewing = photo.id } }
            }
        }
        if (model.server != null && !snapshot.cached && moment.photos.any { it.pending } && !moment.mediaError && mediaError == null) {
            TextButton({ model.reloadPhotos(moment) }, enabled = !busy) { Text(tr(R.string.text_refresh_photos)) }
        }
    }
    media.find { it.id == viewing }?.let { PhotoViewer(it, media, model) { viewing = null } }
}

@Composable
private fun ReadTag(label: String, icon: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            icon()
            Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun WritePage(screen: Overlay.Write, model: JournalModel) {
    val snapshot = model.snapshot
    val old = screen.moment
    val saved = screen.draft
    val input = model.editor ?: return
    val title = input.title.text
    val body = input.body.text
    val selectedMood = input.moodId
    val selectedJournal = input.journalId
    var confirm by rememberSaveable { mutableStateOf(false) }
    var overwriteDialog by rememberSaveable { mutableStateOf(false) }
    var savingServerDraft by rememberSaveable { mutableStateOf(false) }
    var discardOnly by rememberSaveable { mutableStateOf(false) }
    var insertOpen by rememberSaveable { mutableStateOf(false) }
    var mediaPicker by rememberSaveable { mutableStateOf<MediaSource?>(null) }
    var showExtras by rememberSaveable { mutableStateOf(saved?.savedMoment != null && input.picks.isNotEmpty()) }
    var placeOpen by rememberSaveable { mutableStateOf(false) }
    var contextOpen by rememberSaveable { mutableStateOf(false) }
    var choosingDate by rememberSaveable(input.original.draftId) { mutableStateOf(screen.chooseDate) }
    if (choosingDate) EntryDatePicker(input, snapshot) { choosingDate = false }
    var savedTime by remember(input) { mutableStateOf<String?>(null) }
    val editorContext = androidx.compose.ui.platform.LocalContext.current
    var focusWriting by rememberSaveable { mutableStateOf(saved == null && old == null && !screen.checkIn) }
    val recording = model.recordingVoice
    var localStatus by remember(input) { mutableStateOf<Int?>(null) }
    LaunchedEffect(input) {
        snapshotFlow { if (model.busy || !input.changed) null else input.draft() }
            .collectLatest { copy ->
                if (model.busy) return@collectLatest
                localStatus = if (copy != null) R.string.editor_changes_pending else null
                try {
                    kotlinx.coroutines.delay(400)
                    val stored = model.recoverText(input)
                    if (stored && copy != null) savedTime = android.text.format.DateFormat.getTimeFormat(editorContext).format(java.util.Date())
                    localStatus = when {
                        copy == null -> null
                        stored -> R.string.editor_saved_locally
                        else -> R.string.editor_no_local_draft
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { localStatus = R.string.editor_recovery_failed }
            }
    }
    val busy = model.busy || recording
    val connected = model.server != null
    val hasText = title.isNotBlank() || body.isNotBlank()
    val changed = input.changed
    val hasContent = hasText || input.picks.isNotEmpty() || input.immichAssets.isNotEmpty() ||
        input.document.runs.any { it.embed != null } || input.committed?.photos?.isNotEmpty() == true
    val quickContent = selectedMood != null || body.isNotBlank() || input.picks.isNotEmpty() || input.immichAssets.isNotEmpty() ||
        input.additions.any { !it.remove && it.kind != ContextKind.WEATHER }
    val canKeepDraft = if (screen.checkIn) quickContent || changed && input.committed != null
        else hasContent || input.additions.isNotEmpty()
    val limit = 500
    val bodyError = screen.checkIn && body.length > limit
    val validContent = if (screen.checkIn) quickContent || input.committed != null
        else selectedJournal != null && (hasContent || old != null)
    val valid = model.dataReady && !bodyError && validContent
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val focus = LocalFocusManager.current
    val close = {
        if (!busy) {
            if (changed) {
                focus.clearFocus()
                confirm = true
            } else {
                model.closeEditor(screen)
            }
        }
    }
    val keep = {
        focus.clearFocus()
        model.keepDraft(screen)
    }
    var removedNames by rememberSaveable { mutableStateOf<List<String>?>(null) }
    fun requestSave(asDraft: Boolean) {
        if (!valid || busy) return
        focus.clearFocus()
        savingServerDraft = asDraft
        val names = if (connected) input.implicitMediaRemovals() else emptyList()
        if (names.isEmpty()) model.save(screen, asDraft) else removedNames = names.toList()
    }
    val save = { requestSave(false) }

    val savedStatus = when {
        model.operation == Operation.Save && connected && snapshot.cached -> R.string.sync_waiting
        model.operation == Operation.Save && connected -> R.string.syncing_now
        model.failure?.operation == Operation.Save && connected -> R.string.sync_unsuccessful
        changed -> localStatus ?: R.string.editor_changes_pending
        saved != null -> R.string.editor_saved_locally
        old != null && connected && !snapshot.cached -> R.string.outbox_synced
        old?.entryId != null -> R.string.editor_saved_locally
        else -> null
    }
    fun returnToText() {
        focus.clearFocus()
        showExtras = false
        focusWriting = true
    }
    val sidePanel = !screen.checkIn && LocalJournalLayout.current.supportsPanes(LocalDensity.current.fontScale)
    val detailsShown = showExtras || contextOpen
    val back = {
        if (showExtras && !busy) returnToText()
        else if (contextOpen && !busy) contextOpen = false
        else close()
    }
    BackHandler(onBack = back)
    val mode = when {
        screen.checkIn -> R.string.text_record_mood
        saved?.savedMoment != null || old == null && input.committed != null -> R.string.text_finish_attachments
        old != null -> R.string.text_edit_entry
        saved != null -> R.string.text_edit_draft
        else -> R.string.text_new_entry
    }
    val barLayout = entryBarLayout()
    val timeInBar = screen.checkIn && barLayout == EntryBarLayout.Full
    val success = savedStatus == R.string.editor_saved_locally || savedStatus == R.string.outbox_synced
    val status = when {
        savedStatus == R.string.editor_saved_locally && savedTime != null && barLayout == EntryBarLayout.Full ->
            "✓ " + tr(R.string.editor_local_time, savedTime.orEmpty())
        success -> "✓ " + tr(checkNotNull(savedStatus))
        savedStatus != null -> tr(savedStatus)
        else -> null
    }
    Column(Modifier.fillMaxSize().imePadding().semantics { paneTitle = tr(mode) }) {
        EntryBar(input.date, back, dateEnabled = !busy, changeDate = { choosingDate = true }, status = status,
            success = success, alert = savedStatus in listOf(R.string.sync_unsuccessful, R.string.editor_recovery_failed, R.string.editor_no_local_draft)) {
            if (timeInBar) {
                EntryTimeButton(input, !busy, snapshot)
            } else if (!screen.checkIn) {
                if (writerJournalInBar()) WriterJournal(input, snapshot, !busy)
                val label = tr(when {
                    showExtras -> R.string.editor_continue
                    contextOpen -> R.string.editor_hide_details
                    else -> R.string.editor_show_details
                })
                val details = { if (showExtras) returnToText() else contextOpen = !contextOpen }
                if (barLayout == EntryBarLayout.Full && !showExtras) {
                    TextButton(details, enabled = !busy, modifier = Modifier.semantics { contentDescription = label }) {
                        Text(tr(R.string.editor_compact_details))
                        Mark(if (contextOpen) Glyph.Up else Glyph.Down, size = 16)
                    }
                } else ActionHint(label) {
                    IconButton(details, enabled = !busy) {
                        Mark(if (showExtras) Glyph.Write else if (contextOpen) Glyph.Up else Glyph.Info, description = label)
                    }
                }
            }
            val saveLabel = tr(if (screen.checkIn || snapshot.cached) R.string.text_save else R.string.settings_done)
            if (model.operation == Operation.Save) {
                CircularProgressIndicator(Modifier.padding(horizontal = 16.dp).size(20.dp), strokeWidth = 2.dp)
            } else if (barLayout == EntryBarLayout.Icons) {
                ActionHint(saveLabel) {
                    FilledTonalIconButton(save, enabled = !busy && valid) { Mark(Glyph.Check, description = saveLabel) }
                }
            } else {
                FilledTonalButton(save, modifier = Modifier.padding(end = 8.dp), enabled = !busy && valid,
                    contentPadding = PaddingValues(horizontal = JournalLayout.CardPadding)) { Text(saveLabel) }
            }
        }
        if (input.pendingPost != null && !busy) {
            ErrorPanel(tr(R.string.post_retry_pending), tr(R.string.post_retry_check),
                { requestSave(input.pendingPost?.serverDraft == true) }, enabled = valid)
        }
        val error = model.failure?.takeIf { it.operation in listOf(Operation.Save, Operation.Draft, Operation.Media) }
        if (!confirm && error != null) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = JournalLayout.ReadingWidth).padding(horizontal = 20.dp)) {
                    val savedWithPendingMedia = error.operation == Operation.Save && input.committed != null &&
                        (input.picks.isNotEmpty() || input.immichAssets.isNotEmpty() || input.removals.isNotEmpty())
                    Column {
                    if (error.status == 409 && (input.committed?.entryId != null || savingServerDraft && input.committed != null)) {
                        TextButton({ overwriteDialog = true }, enabled = !busy) { Text(tr(R.string.editor_overwrite)) }
                    }
                    if (error.status == 409) {
                        Button({ model.keepConflictCopy() }) { Text(tr(R.string.text_save_my_text_as_a_draft_copy)) }
                    }
                    ErrorPanel(if (savedWithPendingMedia) tr(R.string.text_entry_saved_some_attachments_are_still_pending, error.message) else error.message)
                    }
                }
            }
        }
        AnimatedVisibility(!sidePanel && !screen.checkIn && contextOpen && !showExtras) {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                EditorContextTray(model, input, old, !busy, maxHeight * 0.36f) {
                    focus.clearFocus()
                    contextOpen = false
                    showExtras = true
                }
            }
        }
        Row(Modifier.fillMaxSize()) {
            if (!screen.checkIn && (!showExtras || sidePanel)) Column(Modifier.weight(1f)) {
                if (selectedJournal == null && model.dataReady && (!snapshot.cached || snapshot.journals.isNotEmpty())) {
                    if (snapshot.journals.isEmpty()) {
                        Text(tr(R.string.text_create_a_journal_in_the_journal_tab_first),
                            Modifier.padding(horizontal = 16.dp), style = type.bodyMedium)
                    } else {
                        if (!writerJournalInBar() && !contextOpen) WriterJournal(input, snapshot, !busy)
                    }
                }
                WritingCanvas(model, input, input.prompt?.text?.takeUnless { input.document.plain.startsWith(it) }, enabled = !busy, insertOpen = insertOpen || mediaPicker != null,
                    requestWritingFocus = focusWriting, focusHandled = { focusWriting = false },
                    onInsert = { focus.clearFocus(); insertOpen = true }, openMediaPicker = { mediaPicker = it }, onMedia = model::pickPhotos,
                    onDetails = { if (showExtras) returnToText() else contextOpen = !contextOpen },
                    onSave = save)
            }
            if (sidePanel && detailsShown) VerticalDivider()
            if (screen.checkIn || showExtras || sidePanel && contextOpen) Page(
                modifier = if (sidePanel) Modifier.width(344.dp).semantics { paneTitle = tr(R.string.editor_compact_details) } else Modifier
            ) {
                if (!screen.checkIn && !sidePanel) {
                    OutlinedTextField(state = input.title, label = { Text(tr(R.string.text_title_optional)) },
                        lineLimits = TextFieldLineLimits.SingleLine, enabled = !busy, modifier = Modifier.fillMaxWidth())
                }
                if (!timeInBar) {
                    EntryTimeButton(input, !busy, snapshot)
                    Spacer(Modifier.height(12.dp))
                }
                input.prompt?.let { Text(it.text, style = type.titleMedium, color = colors.primary) }
                if (screen.checkIn) {
                    if (snapshot.moods.isNotEmpty()) {
                        Text(tr(R.string.text_mood_optional), Modifier.semantics { heading() }, style = type.titleMedium)
                        MoodGrid(snapshot.moods, selectedMood, !busy) { input.moodId = it.id.takeUnless { id -> id == selectedMood } }
                    }
                    OutlinedTextField(state = input.body, modifier = Modifier.fillMaxWidth(),
                        label = { Text(tr(R.string.text_note_optional)) },
                        supportingText = { Text(if (bodyError) tr(R.string.text_shorten_the_text_to_characters_or_fewer, limit)
                            else tr(R.string.text_characters, body.length, limit)) },
                        isError = bodyError, lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3),
                        enabled = !busy, shape = MaterialTheme.shapes.medium)
                }
                if (screen.checkIn) {
                    EditorAttachments(input, old, model) { focus.clearFocus(); mediaPicker = model.mediaSources(input) }
                    val placeChange = input.additions.lastOrNull { it.kind == ContextKind.PLACE }
                    val placeName = if (placeChange != null) placeChange.name else input.committed?.place.orEmpty()
                    AssistChip({ placeOpen = !placeOpen }, { Text(placeName.ifBlank { tr(R.string.text_place) }) },
                        enabled = !busy, leadingIcon = { Mark(if (placeOpen) Glyph.Up else Glyph.Down, size = 18) })
                    if (placeOpen) EditorContextPicker(input, model, fixedKind = ContextKind.PLACE)
                    if (connected && !snapshot.cached) EditorContextPicker(input, model, includePlace = false)
                }
                if (!screen.checkIn) {
                    val showJournals = !writerJournalInBar() || snapshot.journals.isEmpty()
                    val journalName = snapshot.journals.find { it.id == selectedJournal }?.label
                        ?: if (old?.journalId != null && selectedJournal == old.journalId) tr(R.string.text_archived_journal) else tr(R.string.text_choose_journal)
                    if (showJournals || snapshot.moods.isNotEmpty()) Surface(
                        shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLow, modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            if (showJournals) Text(journalName, style = type.titleMedium)
                            if (snapshot.journals.isEmpty()) {
                                Text(if (model.dataReady) tr(R.string.text_create_a_journal_in_the_journal_tab_first)
                                    else tr(R.string.text_connect_to_your_journiv_server_to_save_the),
                                    Modifier.padding(bottom = 10.dp), style = type.bodyMedium)
                            } else if (showJournals) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    snapshot.journals.forEach { journal ->
                                        FilterChip(selectedJournal == journal.id, {
                                            input.journalId = journal.id
                                        }, { Text(journal.label) }, enabled = !busy, leadingIcon = { JournalIconMark(journal.icon, journal.color, size = 17) })
                                    }
                                }
                            }
                            if (snapshot.moods.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Text(tr(R.string.text_mood_optional), Modifier.semantics { heading() }, style = type.titleMedium)
                                Spacer(Modifier.height(5.dp))
                                MoodGrid(snapshot.moods, selectedMood, !busy) { mood ->
                                    input.moodId = mood.id
                                }
                                if (selectedMood != null) TextButton({
                                    input.moodId = null
                                }, enabled = !busy) { Text(tr(R.string.text_remove_mood)) }
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    if (mode == R.string.text_finish_attachments) {
                        Text(tr(mode), Modifier.semantics { heading() }, style = type.titleMedium)
                    }
                    EditorAttachments(input, old, model) { focus.clearFocus(); mediaPicker = model.mediaSources(input) }
                    if (connected && !snapshot.cached) EditorContextPicker(input, model)
                    if (canKeepDraft || saved != null || connected) {
                        Spacer(Modifier.height(7.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(JournalLayout.RowGap)) {
                            if (connected && !model.snapshot.cached && valid && (old?.entryId == null || old.draftEntry))
                                TextButton({ requestSave(true) }, enabled = !busy) { Text(tr(R.string.text_save_draft_on_server)) }
                            if (canKeepDraft) TextButton(keep, enabled = !busy) { Text(tr(R.string.text_save_as_draft)) }
                            if (saved != null) TextButton({
                                discardOnly = true
                                confirm = true
                            }, enabled = !busy) { Text(tr(R.string.text_delete_draft)) }
                        }
                    }
                }
            }
        }
    }
    removedNames?.let { names ->
        AlertDialog(onDismissRequest = { removedNames = null },
            title = { Text(tr(R.string.editor_remove_inline_title)) },
            text = { Text(tr(R.string.editor_remove_inline_detail, names.joinToString(", "))) },
            confirmButton = { Button({ removedNames = null; model.save(screen, savingServerDraft) }) { Text(tr(R.string.text_save)) } },
            dismissButton = { TextButton({ removedNames = null }) { Text(tr(R.string.text_back_to_editor)) } })
    }
    if (input.confirmImportRetry) AlertDialog(
        onDismissRequest = { input.confirmImportRetry = false },
        title = { Text(tr(R.string.outbox_import_title)) },
        text = { Text(tr(R.string.outbox_import_detail)) },
        confirmButton = { TextButton({
            input.confirmImportRetry = false
            model.save(screen, savingServerDraft, confirmedImport = true)
        }, enabled = valid && !busy) { Text(tr(R.string.post_retry_send)) } },
        dismissButton = { TextButton({ input.confirmImportRetry = false }) { Text(tr(R.string.text_cancel)) } },
    )
    if (overwriteDialog) AlertDialog(
        onDismissRequest = { overwriteDialog = false },
        title = { Text(tr(R.string.editor_overwrite)) },
        text = { Text(tr(R.string.editor_overwrite_reason)) },
        confirmButton = { Button({ overwriteDialog = false; model.save(screen, savingServerDraft, overwriteConflict = true) }) {
            Text(tr(R.string.editor_overwrite))
        } },
        dismissButton = { TextButton({ overwriteDialog = false }) { Text(tr(R.string.text_back_to_editor)) } },
    )
    val pending = input.pendingPost
    if (input.confirmResend && pending != null) AlertDialog(
        onDismissRequest = { input.confirmResend = false },
        title = { Text(tr(R.string.post_retry_title)) },
        text = { Text(tr(R.string.post_retry_explain)) },
        confirmButton = { TextButton({
            input.confirmResend = false
            model.save(screen, confirmedResend = pending)
        }, enabled = valid && !busy) { Text(tr(R.string.post_retry_send)) } },
        dismissButton = { TextButton({ input.confirmResend = false }) { Text(tr(R.string.text_cancel)) } },
    )
    if (insertOpen && mediaPicker == null) EditorInsertSheet(model, input, old, recording,
        close = { insertOpen = false }, details = { insertOpen = false; showExtras = true },
        openMediaPicker = { mediaPicker = model.mediaSources(input) })
    mediaPicker?.let { source ->
        JournalMediaPicker(model, input, source, close = { mediaPicker = null }, onInserted = {
            mediaPicker = null
            insertOpen = false
            if (showExtras && !screen.checkIn) returnToText()
        })
    }
    if (confirm) {
        val dismiss = {
            if (!busy) {
                confirm = false
                discardOnly = false
                model.clearFailure()
            }
        }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(if (discardOnly) tr(R.string.text_delete_draft_721) else tr(R.string.text_keep_changes)) },
            text = {
                Column {
                    model.failure?.takeIf { it.operation == Operation.Draft }?.let { ErrorPanel(it.message) }
                    Text(when {
                        discardOnly -> tr(saved?.sendStatus.deleteDraftMessage)
                        saved != null -> tr(R.string.text_save_your_changes_to_the_draft_or_restore)
                        canKeepDraft -> tr(R.string.text_you_can_come_back_to_this_entry_later)
                        else -> tr(R.string.text_you_have_unsaved_changes)
                    })
                }
            },
            confirmButton = {
                if (!discardOnly && canKeepDraft) Button(keep, enabled = !busy) { Text(tr(R.string.text_save_as_draft)) }
                else TextButton({ if (discardOnly) model.drafts.find(input.original::ownsDraft)?.let(model::deleteDraft) else model.closeEditor(screen) }, enabled = !busy) {
                    Text(if (discardOnly) tr(R.string.text_delete) else tr(R.string.text_discard))
                }
            },
            dismissButton = {
                if (!discardOnly && canKeepDraft) {
                    FlowRow(horizontalArrangement = Arrangement.End) {
                        TextButton({ model.closeEditor(screen) }, enabled = !busy) { Text(tr(R.string.text_discard)) }
                        TextButton(dismiss, enabled = !busy) { Text(tr(R.string.text_back_to_editor)) }
                    }
                } else {
                    TextButton(dismiss, enabled = !busy) { Text(tr(R.string.text_back_to_editor)) }
                }
            },
        )
    }
}
