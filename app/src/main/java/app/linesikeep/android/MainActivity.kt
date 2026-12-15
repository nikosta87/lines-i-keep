@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.linesikeep.android

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import android.content.res.Configuration
import android.content.res.Resources
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.text.TextAutoSize
import androidx.activity.viewModels
import java.time.Instant
import java.time.ZoneId
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MainActivity : AppCompatActivity() {
    private val model: JournalModel by viewModels()

    private var widgetEntryRequested by mutableStateOf(false)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        widgetEntryRequested = intent.action == ACTION_NEW_ENTRY
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("widgetEntryRequested", widgetEntryRequested)
    }

    override fun attachBaseContext(base: android.content.Context) {
        base.migrateLegacyLanguage()
        super.attachBaseContext(base)
    }

    override fun onStop() {
        model.finishVoice()
        model.flushEditorRecovery()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        widgetEntryRequested = savedInstanceState?.getBoolean("widgetEntryRequested") ?: (intent.action == ACTION_NEW_ENTRY)
        appResources = resources
        val store = readingStore()
        val useDarkBars: (Resources) -> Boolean = { res ->
            val systemDark = (res.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            store.getString("mode", "system").useDarkAppearance(systemDark)
        }
        val statusBar = SystemBarStyle.auto(0, 0, useDarkBars)
        // AndroidX's light/dark navigation scrims keep three-button navigation legible on older APIs.
        val navigationBar = SystemBarStyle.auto(0xE6FFFFFF.toInt(), 0x801B1B1B.toInt(), useDarkBars)
        enableEdgeToEdge(statusBar, navigationBar)
        setContent {
            LaunchedEffect(Unit) { model.updateLanguage() }
            LinesIKeepTheme(model.palette) {
                LaunchedEffect(LocalReadingPrefs.current.appearance) { enableEdgeToEdge(statusBar, navigationBar) }
                DeviceJournalGate {
                    if (model.choosingDiary && model.overlay == null) {
                        DiaryWelcome(onDevice = model::finishDiaryChoice, onConnect = { model.overlay = Overlay.Login })
                        return@DeviceJournalGate
                    }
                    MonitorWifiRoute(model)
                    LaunchedEffect(widgetEntryRequested, model.choosingDiary, model.busy, model.dataReady, model.loadFailure) {
                        if (widgetEntryRequested && !model.choosingDiary && !model.busy && (model.dataReady || model.loadFailure != null)) {
                            widgetEntryRequested = false
                            if (model.dataReady && model.overlay !is Overlay.Write) model.start(Overlay.Write(model.snapshot.todayInJournalZone()))
                        }
                    }
                    val gallerySources = remember(model.workspaceVersion) { mutableMapOf<String, GallerySource>() }
                    CompositionLocalProvider(LocalGallerySources provides gallerySources) { JournalApp(model) }
                }
            }
        }
    }
}

enum class Tab(private val labelRes: Int, val icon: Glyph) {
    Journal(R.string.feed_entries, Glyph.Journal),
    Calendar(R.string.text_calendar, Glyph.Calendar), Search(R.string.text_search, Glyph.Search),
    Settings(R.string.text_settings, Glyph.Settings);

    val label get() = tr(labelRes)
}

sealed interface Overlay {
    data class Library(
        val section: LibrarySection? = null,
        val filter: Pair<String, String>? = null,
        val parent: Library? = null,
        val accountTab: AccountTab = AccountTab.Profile,
    ) : Overlay
    data class Context(val moment: Moment) : Overlay
    data object Insights : Overlay
    data object Trash : Overlay
    data object Login : Overlay
    data object Immich : Overlay
    data class Backups(
        val page: BackupPage = BackupPage.Home, val id: String? = null,
        val revision: String? = null, val parent: Backups? = null,
    ) : Overlay
    data class Read(val moment: Moment) : Overlay
    data class Write(
        val date: LocalDate,
        val moment: Moment? = null,
        val mood: Mood? = null,
        val prompt: Prompt? = null,
        val checkIn: Boolean = false,
        val draft: EntryDraft? = null,
        val chooseDate: Boolean = false,
    ) : Overlay
}

@Composable
private fun JournalApp(model: JournalModel) {
    val tab = model.tab
    val overlay = model.overlay
    val tabStates = key(model.workspaceVersion) { rememberSaveableStateHolder() }
    val timeline = key(model.workspaceVersion) { rememberLazyListState() }
    val uiScope = rememberCoroutineScope()
    val notices = remember { SnackbarHostState() }
    val snapshot = model.snapshot
    val today = snapshot.todayInJournalZone()
    val canWrite = model.dataReady && !model.busy
    val launchWrite: (Overlay.Write) -> Unit = { if (canWrite) model.start(it) }
    var calendarDay by rememberSaveable(model.workspaceVersion) { mutableStateOf(today.toString()) }
    val newEntry = { launchWrite(Overlay.Write(if (tab == Tab.Calendar) LocalDate.parse(calendarDay) else today)) }
    val closeOverlay = {
        if (!model.busy) {
            model.clearFailure()
            model.overlay = when (overlay) {
                is Overlay.Library -> overlay.parent
                is Overlay.Backups -> overlay.parent
                is Overlay.Context -> Overlay.Read(overlay.moment)
                is Overlay.Read -> model.readParent
                else -> null
            }
        }
    }

    val removal = model.deferredRemoval
    LaunchedEffect(removal, tab, overlay) {
        if (removal != null) {
            if (overlay != null || tab != Tab.Journal) {
                model.finishRemoval(removal, undo = true)
                return@LaunchedEffect
            }
            notices.currentSnackbarData?.dismiss()
            val label = if (removal is DeferredRemoval.Draft) R.string.removed_draft else R.string.removed_entry
            val result = notices.showSnackbar(tr(label), actionLabel = tr(R.string.undo_removal),
                withDismissAction = true, duration = SnackbarDuration.Long)
            model.finishRemoval(removal, undo = result == SnackbarResult.ActionPerformed)
        }
    }
    val moved = model.undoTrash
    LaunchedEffect(moved, tab, overlay) {
        if (moved != null) {
            if (overlay != null || tab != moved.tab) {
                model.finishTrashUndo(moved, undo = false)
                return@LaunchedEffect
            }
            notices.currentSnackbarData?.dismiss()
            val result = notices.showSnackbar(tr(R.string.trash_moved), actionLabel = tr(R.string.undo_removal),
                withDismissAction = true, duration = SnackbarDuration.Long)
            model.finishTrashUndo(moved, undo = result == SnackbarResult.ActionPerformed)
        }
    }
    val notice = model.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            notices.showSnackbar(notice)
            model.clearNotice(notice)
        }
    }
    val failure = model.failure
    LaunchedEffect(failure) {
        if (failure?.operation in listOf(Operation.Open, Operation.Disconnect) ||
            (failure?.operation in listOf(Operation.Draft, Operation.Delete) && model.overlay == null) ||
            (failure?.operation == Operation.Library && model.overlay == null && model.diaryOffer == null) ||
            (failure?.operation == Operation.Pin && model.overlay == null)) {
            notices.showSnackbar(checkNotNull(failure).message, withDismissAction = true, duration = SnackbarDuration.Long)
            if (model.failure == failure) model.clearFailure()
        }
    }

    BackHandler(overlay != null || tab != Tab.Journal || model.busy) {
        if (!model.busy) {
            if (overlay != null) closeOverlay() else model.navigate(Tab.Journal)
        }
    }

    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var calendarInlineWrite by remember(tab, calendarDay) { mutableStateOf(false) }
    var reselected by remember { mutableIntStateOf(0) }
    var journalChooser by rememberSaveable(model.workspaceVersion) { mutableStateOf(false) }
    var createJournal by rememberSaveable(model.workspaceVersion) { mutableStateOf(false) }
    val view = LocalView.current
    var handledPin by remember { mutableIntStateOf(model.pinFeedback) }
    LaunchedEffect(model.pinFeedback) {
        if (model.pinFeedback != handledPin) {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            handledPin = model.pinFeedback
        }
    }
    val writeLabel = if (tab == Tab.Calendar) tr(R.string.calendar_write_date,
        formatDate(LocalDate.parse(calendarDay), tr(R.string.text_mmmm_d_yyyy))) else tr(R.string.home_write)
    JournalWindow { layout ->
        val rail = layout.rail
        val effectiveWidth = layout.width.value / LocalDensity.current.fontScale
        val twoRowNavigation = effectiveWidth < 250f
        val split = tab == Tab.Journal && model.dataReady && layout.supportsPanes(LocalDensity.current.fontScale) &&
            (overlay == null || overlay is Overlay.Read && model.readParent == null && model.timelineJournals.includes(overlay.moment.journalId))
        val reader = (overlay as? Overlay.Read)?.takeIf { split }
        val destination = if (split) null else overlay
        val showWrite = destination == null && !keyboardVisible && (tab == Tab.Journal || tab == Tab.Calendar) && canWrite
        val scroll = key(model.workspaceVersion, tab) { TopAppBarDefaults.enterAlwaysScrollBehavior() }
        val showTimelineBar = destination == null && tab == Tab.Journal && model.dataReady
        val selectJournal: (String?) -> Unit = select@{ id ->
            if (split && model.busy) return@select
            if (reader != null) closeOverlay()
            model.selectTimelineJournal(id)
            timeline.requestScrollToItem(0)
            scroll.state.heightOffset = 0f
        }
        val navigate: (Tab) -> Unit = navigate@{ target ->
            if (split && model.busy) return@navigate
            if (reader != null && target != tab) closeOverlay()
            if (target == tab && tab != Tab.Journal) {
                reselected++
            } else if (tab == Tab.Journal && target == tab) {
                uiScope.launch {
                    timeline.animateScrollToItem(0)
                    scroll.state.heightOffset = 0f
                }
            } else model.navigate(target)
        }
        if (showTimelineBar) {
            JournalDialogs(model, journalChooser, createJournal, { journalChooser = it }, { createJournal = it })
        }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            snackbarHost = { SnackbarHost(notices, Modifier.imePadding()) },
            topBar = {
                when (val overlay = destination) {
                    null -> if (showTimelineBar) JournalTopBar(model, scroll, selectJournal) { journalChooser = true }
                    is Overlay.Library -> if (overlay.section != LibrarySection.Media) {
                        UtilityBar(overlay.section?.title ?: tr(R.string.text_library), closeOverlay)
                    }
                    is Overlay.Context -> UtilityBar(tr(R.string.text_moment_details), closeOverlay)
                    Overlay.Insights -> UtilityBar(tr(R.string.text_insights), closeOverlay)
                    Overlay.Trash -> UtilityBar(tr(R.string.trash_title), closeOverlay)
                    Overlay.Login -> UtilityBar(tr(R.string.connect_to_journiv), closeOverlay)
                    is Overlay.Backups -> UtilityBar(tr(overlay.page.title), closeOverlay)
                    Overlay.Immich -> UtilityBar("Immich", closeOverlay)
                    is Overlay.Read -> EntryBar(overlay.moment.date, closeOverlay, showWeekday = true,
                        dateEnabled = canWrite && model.canOpenEditor(overlay.moment),
                        changeDate = {
                            launchWrite(Overlay.Write(overlay.moment.date, moment = overlay.moment,
                                checkIn = overlay.moment.entryId == null, chooseDate = true))
                        }) {
                        key(overlay.moment.id, overlay.moment.entryId) { ReaderActions(overlay.moment, model) }
                    }
                    is Overlay.Write -> Unit
                }
            },
            bottomBar = {
                if (destination == null && !rail && !keyboardVisible) JournalNavigationBar(tab, twoRowNavigation, navigate)
            },
            floatingActionButton = {
                if (showWrite && !layout.railAction && !(tab == Tab.Calendar && calendarInlineWrite)) {
                    val readingDown by remember(timeline) {
                        derivedStateOf { timeline.canScrollBackward && timeline.lastScrolledForward }
                    }
                    key(tab) { EntryButton(writeLabel, medium = tab == Tab.Journal && layout.mediumAction && !readingDown, onClick = newEntry) }
                } else if (!split && overlay is Overlay.Read && canWrite && model.canOpenEditor(overlay.moment)) {
                    val quickLog = overlay.moment.entryId == null
                    EntryButton(tr(if (quickLog) R.string.text_edit_check_in else R.string.text_edit)) {
                        launchWrite(Overlay.Write(overlay.moment.date, moment = overlay.moment, checkIn = quickLog))
                    }
                }
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                if (destination == null && rail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        header = if (layout.railAction) ({
                            Box(Modifier.size(if (layout.largeAction) 112.dp else 96.dp), contentAlignment = Alignment.Center) {
                                if (showWrite) key(tab) {
                                    EntryButton(writeLabel, medium = true, large = layout.largeAction, onClick = newEntry)
                                }
                            }
                        }) else null,
                    ) {
                        Tab.entries.forEach { item ->
                            NavigationRailItem(tab == item, { navigate(item) },
                                icon = { Mark(item.icon, size = 23, filled = tab == item) }, label = { Text(item.label) })
                        }
                    }
                }
                val listModifier = if (split) Modifier.width((layout.width * 0.39f).coerceIn(322.dp, 460.dp)) else Modifier.weight(1f)
                Box(listModifier.fillMaxHeight().then(if (showTimelineBar) Modifier.nestedScroll(scroll.nestedScrollConnection) else Modifier).semantics {
                    if (destination == null) paneTitle = tab.label
                    isTraversalGroup = true
                }) {
                    when (val overlay = destination) {
                        null -> {
                            val loadIssue = model.loadFailure
                            if (!model.dataReady && tab != Tab.Settings) {
                                Page {
                                    if (loadIssue == null) {
                                        LoadingPanel(if (model.server == null) tr(R.string.opening_diary) else tr(R.string.text_loading_moments))
                                    } else {
                                        SyncIssue(model, loadIssue)
                                        DraftCards(model)
                                    }
                                }
                            } else {
                                Crossfade(tab, animationSpec = if (layout.supportsPanes(LocalDensity.current.fontScale))
                                    androidx.compose.animation.core.snap() else MaterialTheme.motionScheme.defaultEffectsSpec(),
                                    label = tr(R.string.text_navigation)) { current ->
                                    tabStates.SaveableStateProvider(current.name) {
                                        val draftCard: @Composable () -> Unit = {
                                            DraftCards(model)
                                        }
                                        val syncError: @Composable () -> Unit = {
                                            loadIssue?.let { SyncIssue(model, it) }
                                        }
                                        CompositionLocalProvider(LocalTabReselection provides reselected) {
                                            when (current) {
                                                Tab.Journal -> JournalPage(model, snapshot, model.server != null, model.busy, model::read, state = timeline, togglePin = model::setPinned,
                                                    usePrompt = { launchWrite(Overlay.Write(today, prompt = snapshot.dailyPrompt())) },
                                                    checkIn = { launchWrite(Overlay.Write(today, checkIn = true)) },
                                                    loadOlder = model::loadOlder, refresh = model::refresh, createJournal = { createJournal = true },
                                                    draftCard = draftCard, syncError = syncError, selectedId = reader?.moment?.id,
                                                    chooseJournal = { journalChooser = true }, refreshing = model.operation == Operation.Load)
                                                Tab.Calendar -> CalendarPage(model, snapshot, model::read, LocalDate.parse(calendarDay),
                                                    selectDay = { calendarDay = it.toString() }, write = newEntry,
                                                    inlineWrite = { calendarInlineWrite = it })
                                                Tab.Search -> JournalSearchPage(model, model::read)
                                                Tab.Settings -> SettingsPage(model, insights = { model.overlay = Overlay.Insights }) {
                                                    model.clearFailure()
                                                    model.overlay = Overlay.Login
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Overlay.Insights -> if (model.server != null && !snapshot.cached) ServerInsights(model) else InsightsPage(snapshot)
                        Overlay.Trash -> if (model.server == null) TrashPage(model)
                        is Overlay.Library -> key(overlay) { LibraryPage(model, overlay, closeOverlay) }
                        is Overlay.Context -> key(overlay.moment.id) { MomentContextPage(model, overlay.moment) }
                        Overlay.Login -> LoginPage(model)
                        is Overlay.Backups -> key(model.workspaceVersion, model.backupOwner) { BackupManager(model, overlay) }
                        Overlay.Immich -> ImmichSettings(model)
                        is Overlay.Read -> ReadPage(overlay.moment, snapshot, model, model.busy)
                        is Overlay.Write -> key(overlay) { WritePage(overlay, model) }
                    }
                    val journalRefreshing = tab == Tab.Journal && model.server != null && model.operation == Operation.Load
                    if (model.busy && model.dataReady && overlay != Overlay.Login && overlay !is Overlay.Write && !journalRefreshing) {
                        LinearProgressIndicator(Modifier.align(Alignment.TopCenter).fillMaxWidth())
                    }
                }
                if (split) {
                    VerticalDivider()
                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().semantics { isTraversalGroup = true }) {
                        val pane = JournalLayout(maxWidth, maxHeight)
                        CompositionLocalProvider(LocalJournalLayout provides pane) {
                            if (reader == null) Text(tr(R.string.reader_empty), Modifier.align(Alignment.Center).padding(24.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.journalProse)
                            else key(reader.moment.id) {
                                val item = reader.moment
                                val editable = canWrite && model.canOpenEditor(item)
                                fun edit(date: Boolean) = launchWrite(Overlay.Write(item.date, moment = item,
                                    checkIn = item.entryId == null, chooseDate = date))
                                Column {
                                    EntryBar(item.date, closeOverlay, dateEnabled = editable, changeDate = { edit(true) }) {
                                        ReaderActions(item, model)
                                    }
                                    ReadPage(item, snapshot, model, model.busy)
                                }
                                if (editable) Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                                    EntryButton(tr(if (item.entryId == null) R.string.text_edit_check_in else R.string.text_edit)) { edit(false) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JournalNavigationBar(current: Tab, twoRows: Boolean, navigate: (Tab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val columns = if (twoRows) 2 else 4
    Surface(color = colors.surfaceContainer, modifier = Modifier.semantics { isTraversalGroup = true; traversalIndex = 1f }) {
        BoxWithConstraints(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).selectableGroup()) {
            val width = maxWidth / columns
            val rowHeight = if (twoRows) JournalLayout.MinTouch else 64.dp
            val indicator = if (twoRows) width - 12.dp else minOf(width - 8.dp, 64.dp)
            val left by animateDpAsState(width * (current.ordinal % columns) + (width - indicator) / 2,
                MaterialTheme.motionScheme.fastSpatialSpec())
            val top by animateDpAsState(rowHeight * (current.ordinal / columns) + 4.dp,
                MaterialTheme.motionScheme.fastSpatialSpec())
            Box(Modifier.offset { IntOffset(left.roundToPx(), top.roundToPx()) }.size(indicator, if (twoRows) 40.dp else 32.dp)
                .background(colors.secondaryContainer, CircleShape))
            Column {
                Tab.entries.chunked(columns).forEach { items ->
                    Row {
                        items.forEach { item ->
                            val active = current == item
                            val tint by animateColorAsState(if (active) colors.onSecondaryContainer else colors.onSurfaceVariant)
                            val slot = Modifier.width(width).heightIn(min = rowHeight)
                                .selectable(active, role = Role.Tab, onClick = { navigate(item) })
                            val icon: @Composable () -> Unit = { Mark(item.icon, size = 23, color = tint, filled = active) }
                            if (twoRows) {
                                Row(slot.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically) {
                                    icon()
                                    Spacer(Modifier.width(5.dp))
                                    Text(item.label, style = MaterialTheme.typography.labelSmall, color = tint,
                                        maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.sp))
                                }
                            } else Column(slot, horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.height(40.dp), contentAlignment = Alignment.Center) { icon() }
                                Text(item.label, style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    color = if (active) colors.onSurface else colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JournalWindow(content: @Composable (JournalLayout) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = remember(maxWidth, maxHeight) { JournalLayout(maxWidth, maxHeight) }
        CompositionLocalProvider(LocalJournalLayout provides layout) { content(layout) }
    }
}

@Composable
private fun EntryButton(label: String, medium: Boolean = false, large: Boolean = false, onClick: () -> Unit) {
    val accent = LocalJournalAccent.current
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val modifier = Modifier.animateFloatingActionButton(visible = visible, alignment = Alignment.Center)
    ActionHint(label) {
        val diameter by animateDpAsState(if (large) 96.dp else if (medium) 80.dp else 56.dp,
            MaterialTheme.motionScheme.defaultSpatialSpec())
        val icon by animateDpAsState(if (large) 36.dp else if (medium) 28.dp else 24.dp,
            MaterialTheme.motionScheme.defaultSpatialSpec())
        FloatingActionButton(onClick, modifier.size(diameter), shape = RoundedCornerShape(diameter * .28f),
            containerColor = accent.fill, contentColor = accent.content) {
            Mark(Glyph.Write, description = label, size = icon.value.toInt())
        }
    }
}

@Composable
private fun JournalTopBar(model: JournalModel, scroll: TopAppBarScrollBehavior, select: (String?) -> Unit, visibility: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val wide = LocalJournalLayout.current.width.value / LocalDensity.current.fontScale >= 560f
    TopAppBar(
        modifier = Modifier.semantics { isTraversalGroup = true; traversalIndex = -1f },
        title = { JournalSwitcher(model.snapshot.journals, model.timelineJournals, select) },
        navigationIcon = {
            val label = tr(R.string.timeline_visibility)
            ActionHint(label) {
                IconButton(visibility, enabled = !model.busy) {
                    Mark(if (model.timelineJournals.hidden.isEmpty()) Glyph.Eye else Glyph.EyeOff,
                        description = label, color = colors.primary)
                }
            }
        },
        actions = {
            if (model.server != null) {
                val label = tr(R.string.text_library)
                val open = { model.overlay = Overlay.Library() }
                if (wide) TextButton(open, enabled = !model.busy) { Text(label) }
                else ActionHint(label) {
                    IconButton(open, enabled = !model.busy) {
                        Icon(painterResource(R.drawable.ic_journal_book_marked), label)
                    }
                }
            } else {
                Surface(color = colors.surfaceContainer, shape = CircleShape) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).background(colors.primary, CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text(tr(R.string.local_badge), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.width(7.dp))
            }
        },
        expandedHeight = JournalLayout.BarHeight,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface, scrolledContainerColor = colors.surface),
        scrollBehavior = scroll,
    )
}

@Composable
fun UtilityBar(title: String, back: () -> Unit) {
    val largeText = LocalDensity.current.fontScale >= 1.5f
    TopAppBar(
        title = {
            Text(title, Modifier.semantics { heading() },
                style = if (largeText) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        expandedHeight = if (largeText) 88.dp else JournalLayout.BarHeight,
        navigationIcon = { IconButton(onClick = back) { Mark(Glyph.Back, description = tr(R.string.text_back)) } },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

@Composable
fun Page(
    modifier: Modifier = Modifier,
    bottomSpace: Dp = JournalLayout.PageEnd,
    maxContentWidth: Dp = JournalLayout.ReadingWidth,
    scrollState: androidx.compose.foundation.ScrollState = rememberScrollState(),
    horizontalPadding: Dp = LocalJournalLayout.current.margin,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = maxContentWidth).fillMaxWidth().verticalScroll(scrollState)
                .padding(start = horizontalPadding, end = horizontalPadding, top = 12.dp, bottom = bottomSpace),
            content = content,
        )
    }
}

internal fun List<EntryDraft>.prioritizeDraftsForReview(): List<EntryDraft> = sortedBy { draft ->
    when (draft.sendStatus) {
        SendStatus.Conflict -> 0
        SendStatus.Review -> 1
        SendStatus.Waiting, null -> 2
    }
}

@Composable
private fun DraftCards(model: JournalModel) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val journals = model.timelineJournals
    val removed = (model.deferredRemoval as? DeferredRemoval.Draft)?.value
    val drafts = remember(model.drafts, journals, removed) {
        model.drafts.filter { it != removed && journals.includesDraft(it) }.prioritizeDraftsForReview()
    }
    val visibleDrafts = if (expanded) drafts else drafts.take(2)
    visibleDrafts.forEach { draft ->
        key(draft.draftId) {
            DraftCard(draft, !model.busy, { model.resumeDraft(draft) }, model::requestDraftRemoval)
        }
    }
    if (drafts.size > 2) {
        TextButton({ expanded = !expanded }) {
            Text(if (expanded) tr(R.string.editor_fewer_drafts) else tr(R.string.editor_all_drafts, drafts.size))
        }
    }
}

@Composable
fun DraftCard(draft: EntryDraft, enabled: Boolean, open: () -> Unit, delete: (EntryDraft) -> Unit) {
    var confirm by remember(draft) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val headline = draft.title.ifBlank { draft.body.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty() }.ifBlank { tr(R.string.text_untitled) }
    Surface(onClick = open, enabled = enabled, shape = MaterialTheme.shapes.large,
        color = colors.tertiaryContainer, contentColor = colors.onTertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(JournalLayout.CardPadding), verticalAlignment = Alignment.CenterVertically) {
            Mark(Glyph.Edit, size = 22)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(tr(draft.sendStatus?.label ?: R.string.text_continue_draft), style = MaterialTheme.typography.titleMedium)
                if (draft.sendStatus == SendStatus.Review || draft.sendStatus == SendStatus.Conflict) {
                    draft.sendError?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
                Text(headline, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            IconButton({ confirm = true }, enabled = enabled) {
                Mark(Glyph.Delete, description = tr(R.string.text_delete_draft))
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(tr(R.string.text_delete_draft_721)) },
        text = { Text(tr(draft.sendStatus.deleteDraftMessage)) },
        confirmButton = { TextButton({ confirm = false; delete(draft) }, enabled = enabled) { Text(tr(R.string.text_delete)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(tr(R.string.text_cancel)) } },
    )
    Spacer(Modifier.height(12.dp))
}

@Composable
fun ErrorPanel(message: String, action: String? = null, retry: (() -> Unit)? = null, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.errorContainer, contentColor = colors.onErrorContainer,
        shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
            if (action != null && retry != null) {
                TextButton(retry, enabled = enabled, colors = ButtonDefaults.textButtonColors(contentColor = colors.onErrorContainer)) {
                    Text(action)
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun LoadingPanel(message: String) {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        LoadingIndicator()
        Spacer(Modifier.height(14.dp))
        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun MoodGrid(moods: List<Mood>, selected: String?, enabled: Boolean, actions: Boolean = false, choose: (Mood) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tones = listOf(colors.surfaceContainerHighest, colors.tertiaryContainer, colors.surfaceContainerHighest,
        colors.secondaryContainer, colors.primaryContainer)
    val inks = listOf(colors.onSurfaceVariant, colors.onTertiaryContainer, colors.onSurfaceVariant,
        colors.onSecondaryContainer, colors.onPrimaryContainer)
    BoxWithConstraints(if (actions) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().selectableGroup()) {
        val fontScale = LocalDensity.current.fontScale
        val columns = (maxWidth.value / (56f * fontScale.coerceIn(1f, 2f))).toInt()
            .coerceIn(2, 5).coerceAtMost(moods.size.coerceAtLeast(1))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            moods.chunked(columns).forEach { group ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    group.forEach { mood ->
                        val active = selected == mood.id
                        val container = if (active) colors.primary else tones[mood.face]
                        val ink = if (active) colors.onPrimary else inks[mood.face]
                        val touch = if (actions) {
                            Modifier.clickable(enabled = enabled, role = Role.Button) { choose(mood) }
                                .semantics { if (active) stateDescription = tr(R.string.text_last_recorded) }
                        } else {
                            Modifier.selectable(active, enabled = enabled, role = Role.RadioButton) { choose(mood) }
                        }
                        Column(
                            Modifier.weight(1f).heightIn(min = 68.dp).then(touch).padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Surface(shape = RoundedCornerShape(if (active) 14.dp else 19.dp), color = container, contentColor = ink) {
                                Box(Modifier.size(43.dp), contentAlignment = Alignment.Center) { MoodMark(mood) }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(mood.label, style = MaterialTheme.typography.labelMedium,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                    repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun MomentList(moments: List<Moment>, snapshot: Snapshot, open: (Moment) -> Unit, showDate: Boolean = true, model: JournalModel) {
    moments.forEach { moment ->
        MomentRow(moment, snapshot, open, showDate = showDate, model = model)
        Spacer(Modifier.height(5.dp))
    }
}

@Composable
fun PinButton(moment: Moment, enabled: Boolean, toggle: (Moment) -> Unit) {
    FilledTonalButton(onClick = { toggle(moment) }, enabled = enabled) {
        Mark(Glyph.Pin, size = 17)
        Spacer(Modifier.width(6.dp))
        Text(if (moment.pinned) tr(R.string.text_unpin) else tr(R.string.text_pin))
    }
}

internal data class MomentSummary(
    val title: String, val preview: String, val contextLine: String, val mood: Mood?, val localTime: String?,
)

@Composable
internal fun momentSummary(moment: Moment, snapshot: Snapshot, showDate: Boolean, model: JournalModel): MomentSummary {
    val mood = snapshot.moods.find { it.id == moment.moodId }
    val journal = snapshot.journals.find { it.id == moment.journalId }
    val checkIn = moment.entryId == null
    val lines = remember(moment.title, moment.body) {
        moment.body.lineSequence().map { it.replace(EMBED_MARKER.toString(), "").trim() }
            .filter { it.isNotEmpty() && it != moment.title.trim() }.take(3).toList()
    }
    val untitledEntry = !checkIn && moment.title.isBlank()
    val title = moment.title.ifBlank {
        if (checkIn) mood?.label ?: tr(R.string.text_check_in) else lines.firstOrNull() ?: tr(R.string.text_untitled)
    }
    val preview = (if (untitledEntry) lines.drop(1) else lines).joinToString(" ")
    val use24 = when (snapshot.clock) {
        "twenty_four_hour" -> true
        "twelve_hour" -> false
        else -> android.text.format.DateFormat.is24HourFormat(androidx.compose.ui.platform.LocalContext.current)
    }
    val locale = appLocale()
    val time = remember(moment.time, moment.zone, snapshot.zoneId, locale, use24) {
        val zone = sequenceOf(moment.zone, snapshot.zoneId)
            .mapNotNull { runCatching { ZoneId.of(it) }.getOrNull() }.firstOrNull() ?: ZoneId.systemDefault()
        runCatching { Instant.parse(moment.time).atZone(zone)
            .format(DateTimeFormatter.ofPattern(if (use24) "HH:mm" else "h:mm a", locale)) }.getOrNull()
    }
    val contextLine = listOfNotNull(
        if (showDate) formatDate(moment.date, tr(R.string.text_mmm_d)) else null,
        time, moment.place.ifBlank { journal?.label.orEmpty() }.takeIf(String::isNotBlank),
        if (!snapshot.cached && model.loadFailure == null && moment.id in snapshot.sentIds && model.drafts.none { it.savedMoment?.id == moment.id }) tr(R.string.outbox_synced) else null,
    ).joinToString("  ·  ")
    return MomentSummary(title, preview, contextLine, mood, time)
}

@Composable
internal fun MomentRow(moment: Moment, snapshot: Snapshot, open: (Moment) -> Unit,
              togglePin: ((Moment) -> Unit)? = null, enabled: Boolean = true, showDate: Boolean = true, model: JournalModel, selected: Boolean = false,
              view: TimelineView = TimelineView.Large) {
    val colors = MaterialTheme.colorScheme
    val (title, preview, contextLine, mood) = momentSummary(moment, snapshot, showDate, model)
    val large = view == TimelineView.Large
    val cover = if (large) moment.photos.firstOrNull { it.image } else null
    val padding = if (large) 12.dp else 8.dp
    val checkIn = moment.entryId == null
    val pin: @Composable () -> Unit = {
        if (togglePin != null) {
            val label = tr(if (moment.pinned) R.string.text_unpin else R.string.text_pin)
            ActionHint(label) {
                IconToggleButton(checked = moment.pinned, onCheckedChange = { togglePin(moment) }, enabled = enabled) {
                    val fill by animateColorAsState(if (moment.pinned) colors.primary else Color.Transparent)
                    val radius by animateDpAsState(if (moment.pinned) 12.dp else 18.dp)
                    Box(Modifier.size(36.dp).background(fill, RoundedCornerShape(radius)), contentAlignment = Alignment.Center) {
                        Mark(Glyph.Pin, description = label, size = 20,
                            color = if (moment.pinned) colors.onPrimary else colors.onSurfaceVariant)
                    }
                }
            }
        } else if (moment.pinned) Mark(Glyph.Pin, description = tr(R.string.text_pinned), size = 19, color = colors.primary)
    }
    Surface(onClick = { open(moment) }, enabled = enabled, shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.primaryContainer else colors.surfaceContainerLow,
        border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, colors.primary) else null,
        modifier = Modifier.fillMaxWidth().semantics { if (selected) this.selected = true }) {
        Column {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = padding, bottom = padding)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (contextLine.isNotEmpty()) Text(contextLine, style = MaterialTheme.typography.labelMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.primary)
                    Text(title, style = (if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium).copy(fontFamily = journalSerif),
                        maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis)
                    if (preview.isNotBlank()) Text(preview, style = MaterialTheme.typography.bodyMedium, maxLines = if (large) 2 else 1,
                        overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                    FlowRow(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(JournalLayout.RowGap), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (moment.tagNames.isNotEmpty()) Text(moment.tagNames.take(2).joinToString("  ") { "#$it" },
                            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.primary)
                        if (!checkIn && mood != null) Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            MoodMark(mood, size = 15)
                            Text(mood.label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        }
                        if (view == TimelineView.TextOnly) AttachmentCount(moment)
                        else TimelineMedia(moment, model, enabled)
                        if (large && cover == null && moment.mediaCount > 0 && moment.photos.none { it.mediaKind in setOf("video", "audio") }) Row(verticalAlignment = Alignment.CenterVertically) {
                            Mark(Glyph.Photo, description = tr(R.string.text_media), size = 15)
                            Text(moment.mediaCount.toString(), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                if (cover == null) pin()
            }
            if (view == TimelineView.Compact) TimelineThumbnails(moment, model)
            if (cover != null) Box {
                PhotoImage(model, cover.thumbnail, cover.original, cover.local, cover.name,
                    Modifier.fillMaxWidth().height(144.dp), status = cover.status, mediaId = cover.id)
                if (togglePin != null || moment.pinned) {
                    Surface(Modifier.align(Alignment.TopEnd).padding(6.dp), shape = CircleShape, color = colors.surface) {
                        Box(Modifier.size(if (togglePin != null) 48.dp else 32.dp), contentAlignment = Alignment.Center) { pin() }
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyCard(message: String) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Text(message, Modifier.fillMaxWidth().padding(18.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PageIntroduction(text: String) {
    Text(text, Modifier.padding(bottom = JournalLayout.CardPadding), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

fun formatDate(date: LocalDate, pattern: String): String = date.format(DateTimeFormatter.ofPattern(pattern, appLocale()))
