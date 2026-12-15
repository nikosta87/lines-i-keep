@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.linesikeep.android

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

@Composable
internal fun CalendarPage(
    model: JournalModel, snapshot: Snapshot, open: (Moment) -> Unit, selected: LocalDate,
    selectDay: (LocalDate) -> Unit, write: () -> Unit, inlineWrite: (Boolean) -> Unit,
) {
    val today = snapshot.todayInJournalZone()
    val month = YearMonth.from(selected)
    val colors = MaterialTheme.colorScheme
    val visibleDates = remember(month, snapshot.weekStart) {
        calendarRows(month, snapshot.weekStart, null).flatten().filterNotNull()
    }
    val days = remember(snapshot.moments) { snapshot.timeline.groupBy(Moment::date) }
    var summaries by remember(visibleDates, model.server, snapshot.cached) { mutableStateOf<Map<LocalDate, Int>?>(null) }
    var monthIssue by remember(month, snapshot) { mutableStateOf(false) }
    var monthAttempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(month, snapshot, monthAttempt, model.server) {
        if (model.server != null && !snapshot.cached) try {
            monthIssue = false
            summaries = model.api("/moments/calendar?start_date=${visibleDates.first()}&end_date=${visibleDates.last()}").rows()
                .associate { LocalDate.parse(it.getString("logged_date_tz")) to it.getInt("moment_count") }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { monthIssue = true }
    }
    var remoteDay by remember(selected, snapshot) { mutableStateOf<List<Moment>?>(null) }
    var dayIssue by remember(selected, snapshot) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val fetchDay = model.server != null && !snapshot.cached && snapshot.nextCursor != null
    LaunchedEffect(selected, snapshot, attempt, fetchDay) {
        if (fetchDay) {
            dayIssue = false
            try {
                val entries = mutableListOf<Moment>()
                var cursor = ""
                do {
                    val result = model.api("/moments?limit=100&include_media=thumbnails&start_date=$selected&end_date=$selected$cursor") as org.json.JSONObject
                    entries += result.rows().map { it.toMoment() }
                    cursor = result.momentCursor()?.takeUnless { it == cursor }.orEmpty()
                } while (cursor.isNotEmpty())
                remoteDay = entries.distinctBy { it.id }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { dayIssue = true }
        }
    }
    var streak by remember(model.server, snapshot) { mutableStateOf<Int?>(null) }
    LaunchedEffect(model.server, snapshot) {
        if (model.server == null) {
            val writingDates = snapshot.moments.filter { it.entryId != null && !it.draftEntry }.mapTo(hashSetOf()) { it.date }
            val start = if (today in writingDates) today else today.minusDays(1)
            streak = generateSequence(start) { it.minusDays(1) }.takeWhile(writingDates::contains).count()
        } else if (!snapshot.cached) {
            try {
                streak = (model.api("/analytics/writing-streak") as org.json.JSONObject).getInt("current_streak")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { streak = null }
        }
    }
    val list = key(selected) { rememberLazyListState() }
    val headerScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var compact by rememberSaveable { mutableStateOf(false) }
    var colorsEnabled by rememberSaveable { mutableStateOf(true) }
    var preferred by rememberSaveable { mutableIntStateOf(selected.dayOfMonth) }
    val layout = LocalJournalLayout.current
    val moments = remoteDay ?: days[selected].orEmpty()
    val loading = fetchDay && remoteDay == null && !dayIssue
    val empty = moments.isEmpty() && !loading && !dayIssue
    val useInlineWrite = empty && !layout.railAction
    SideEffect { inlineWrite(useInlineWrite) }

    val counts = remember(days, summaries, visibleDates, remoteDay, selected) {
        val known = mutableMapOf<LocalDate, Int>()
        for (day in visibleDates) {
            val count = summaries?.get(day) ?: if (summaries == null) days[day]?.size else null
            if (count != null && count > 0) known[day] = count
        }
        remoteDay?.let { known[selected] = it.size }
        known
    }
    val monthCounts = if (summaries != null || model.server == null || !snapshot.cached && snapshot.nextCursor == null) {
        counts.filterKeys { YearMonth.from(it) == month }
    } else null
    val dayMoods = remember(visibleDates, days, snapshot.moods, remoteDay, selected) {
        val known = snapshot.moods.associateBy { it.id }
        visibleDates.associateWith { date ->
            val entries = if (date == selected) moments else days[date].orEmpty()
            entries.take(3).map { known[it.moodId] }
        }
    }
    val markers = CalendarMarkers(counts, dayMoods, colorsEnabled)
    fun chooseDay(day: LocalDate) {
        preferred = day.dayOfMonth
        selectDay(day)
    }
    fun chooseMonth(target: YearMonth) {
        selectDay(target.atPreferredDay(preferred))
    }
    fun toggle() {
        compact = !compact
        scope.launch {
            headerScroll.scrollTo(0)
            list.scrollToItem(0)
        }
    }
    OnTabReselected {
        compact = false
        headerScroll.scrollTo(0)
        list.animateScrollToItem(0)
    }
    val density = LocalDensity.current
    val changeMode by rememberUpdatedState(::toggle)
    val headerPull = remember(compact, density) { CalendarPull(compact, density, false) { changeMode() } }
    val dayPull = remember(compact, density, selected) { CalendarPull(compact, density, true) { changeMode() } }
    val base = lerp(colors.surfaceContainerLowest, colors.primary, .055f)
    val paper = colors.surfaceContainerLowest
    val margin = if (layout.width < 360.dp) layout.margin else JournalLayout.SectionGap
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.TopCenter) {
        val short = maxHeight < 755.dp
        val thumbnail = when {
            short && visibleDates.size > 35 -> 52.dp
            short -> 64.dp
            visibleDates.size > 35 -> 80.dp
            else -> 100.dp
        }
        val headerLimit = (maxHeight - 184.dp).coerceAtLeast(maxHeight * .42f)
        val split = maxHeight < 450.dp && maxWidth >= 584.dp
        val header: @Composable (Modifier) -> Unit = { bounds ->
            // On a very short window the grid can still scroll to its last row and month strip.
            Column(bounds.animateContentSize()
                .clipToBounds().layout { measurable, constraints ->
                    val child = measurable.measure(constraints)
                    val pull = (headerPull.offset + dayPull.offset).roundToInt()
                    val height = (child.height + pull).coerceIn(constraints.minHeight, constraints.maxHeight)
                    layout(child.width, height) { child.place(0, 0) }
                }.nestedScroll(headerPull).verticalScroll(headerScroll)) {
                CalendarHeader(month, compact, ::toggle, { chooseDay(today) }, monthCounts,
                    streak.takeIf { month == YearMonth.from(today) }, colorsEnabled, short) { colorsEnabled = it }
                CalendarGrid(selected, today, snapshot.weekStart, preferred, markers, compact, ::chooseDay, ::chooseMonth, short, split)
                Spacer(Modifier.height(if (short) 2.dp else 6.dp))
            }
        }
        val agenda: @Composable (Modifier) -> Unit = { bounds ->
            key(selected) {
                val current = selected.dayPage
                val pager = remember { PagerState(currentPage = current) { lastCalendarDay.dayPage + 1 } }
                LaunchedEffect(pager) {
                    val page = snapshotFlow { pager.settledPage }.first { it != current }
                    chooseDay(dateOnDayPage(page))
                }
                HorizontalPager(pager, bounds
                    .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(paper),
                    flingBehavior = PagerDefaults.flingBehavior(pager, snapPositionalThreshold = .19f)
                ) { page ->
                    // Peeking at the next day uses the timeline only. Fetch it once the swipe settles.
                    val date = dateOnDayPage(page)
                    val active = page == current
                    val entries = if (active) moments else days[date].orEmpty()
                    val waiting = if (active) loading else fetchDay
                    val failed = active && dayIssue
                    val noEntries = entries.isEmpty() && !waiting && !failed
                    LazyColumn(Modifier.fillMaxSize().nestedScroll(dayPull),
                        state = if (active) list else rememberLazyListState(),
                        contentPadding = PaddingValues(bottom = if (layout.railAction || noEntries) JournalLayout.PageEnd else 88.dp)
                    ) {
                        item("day") {
                            CalendarHandle(compact, ::toggle)
                            FlowRow(Modifier.fillMaxWidth().padding(horizontal = margin), horizontalArrangement = Arrangement.SpaceBetween,
                                itemVerticalAlignment = Alignment.CenterVertically) {
                                Text(monthDayLabel(date, weekday = true, locale = appLocale()),
                                    Modifier.padding(end = 5.dp).semantics {
                                        heading()
                                        if (active) liveRegion = LiveRegionMode.Polite
                                    }, style = MaterialTheme.typography.headlineSmall)
                                if (entries.isNotEmpty() && !waiting && !failed) {
                                    Text(pluralStringResource(R.plurals.calendar_entries, entries.size, entries.size),
                                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                            Column(Modifier.padding(horizontal = margin)) {
                                if (active && monthIssue) ErrorPanel(tr(R.string.calendar_month_error), tr(R.string.text_try_again), { monthAttempt++ })
                                if (failed) ErrorPanel(tr(R.string.text_could_not_load_this_day), tr(R.string.text_try_again), { attempt++ })
                                if (active && waiting) LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = tr(R.string.loading_day) })
                                if (noEntries) {
                                    Text(tr(if (snapshot.cached) R.string.calendar_no_cached_moments else R.string.text_no_moments_for_this_day_yet),
                                        Modifier.padding(top = 20.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                                    if (!layout.railAction) TextButton(write, enabled = active && !model.busy, contentPadding = PaddingValues(0.dp)) {
                                        Mark(Glyph.Write, size = 18)
                                        Spacer(Modifier.width(8.dp))
                                        Text(tr(R.string.text_write_an_entry))
                                    }
                                }
                            }
                        }
                        itemsIndexed(entries, key = { _, moment -> "moment-" + moment.id }) { index, moment ->
                            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = margin), color = colors.outlineVariant.copy(alpha = .55f))
                            CalendarEntry(moment, snapshot, model, open, compact, !compact && entries.size > 1, markers.colorsEnabled, thumbnail,
                                Modifier.fillMaxWidth().padding(horizontal = margin))
                        }
                    }
                }
            }
        }
        if (split) {
            val gridWidth = (maxWidth * .5f).coerceAtLeast(JournalLayout.MinTouch * 7)
            Row(Modifier.fillMaxSize().background(base)) {
                header(Modifier.width(gridWidth))
                agenda(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.widthIn(max = JournalLayout.ReadingWidth).fillMaxSize().background(base)) {
                header(Modifier.fillMaxWidth().heightIn(max = headerLimit))
                agenda(Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

@Composable
private fun CalendarEntry(
    moment: Moment, snapshot: Snapshot, model: JournalModel, open: (Moment) -> Unit, week: Boolean,
    condensed: Boolean, colorsEnabled: Boolean, thumbnail: androidx.compose.ui.unit.Dp, modifier: Modifier,
) {
    val (title, preview, context, mood) = momentSummary(moment, snapshot, false, model)
    val photo = moment.photos.firstOrNull { it.image }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val widePhoto = week || LocalDensity.current.fontScale > 1.4f
    val picture: @Composable (Modifier) -> Unit = { bounds ->
        if (photo != null) PhotoImage(model, photo.thumbnail, photo.original, photo.local, photo.name,
            bounds.clip(MaterialTheme.shapes.medium), status = photo.status, mediaId = photo.id)
    }
    Column(modifier.clickable { open(moment) }.padding(vertical = if (condensed) 9.dp else 11.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (mood != null && colorsEnabled) {
                        Spacer(Modifier.size(7.dp).background(mood.calendarColor(), CircleShape)
                            .semantics { contentDescription = mood.label })
                    }
                    val details = listOfNotNull(context.takeIf(String::isNotBlank),
                        mood?.label?.takeIf { week && colorsEnabled }).joinToString(" · ")
                    if (details.isNotEmpty()) Text(details, Modifier.weight(1f), style = type.labelMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                    if (moment.pinned) Mark(Glyph.Pin, description = tr(R.string.text_pinned), size = 16, color = colors.primary)
                }
                Text(title, style = type.titleLarge.copy(fontFamily = journalSerif), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!condensed && preview.isNotBlank()) Text(preview, style = type.bodyMedium, maxLines = if (week) 5 else 3,
                    overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TimelineMedia(moment, model, !model.busy)
                    if (photo == null && moment.mediaCount > 0 && moment.photos.none { it.mediaKind in setOf("video", "audio") }) {
                        Mark(Glyph.Photo, description = tr(R.string.text_media), size = 16)
                        Text(displayNumber(moment.mediaCount, appLocale()), style = type.labelMedium)
                    }
                }
            }
            if (!widePhoto) picture(Modifier.width(if (condensed) 52.dp else thumbnail).aspectRatio(1.08f))
        }
        if (widePhoto) picture(Modifier.fillMaxWidth().padding(top = 8.dp).height(155.dp))
    }
}
