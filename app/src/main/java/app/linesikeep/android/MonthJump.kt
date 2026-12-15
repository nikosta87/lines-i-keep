package app.linesikeep.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import java.time.YearMonth
import java.time.LocalDate
import kotlinx.coroutines.launch

@Composable
internal fun CalendarMonthStrip(selected: LocalDate, choose: (YearMonth) -> Unit) {
    val month = YearMonth.from(selected)
    val locale = appLocale()
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val scale = density.fontScale.coerceAtLeast(1f)
    val names = remember(locale) { List(12) { monthAbbreviation(YearMonth.of(2000, it + 1), locale) } }
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    // Keep an equal stride for centering, including languages with longer month abbreviations.
    val widest = remember(names, style, measurer) { names.maxOf { measurer.measure(it, style).size.width } }
    val minimum = with(density) { widest.toDp() } + 16.dp
    HorizontalDivider(Modifier.padding(horizontal = JournalLayout.SectionGap), color = scheme.outlineVariant.copy(alpha = .45f))
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        val width = maxOf(minimum, (if (maxWidth < 360.dp) 55.dp else 60.dp) * scale)
        val inset = ((maxWidth - width) / 2).coerceAtLeast(0.dp)
        val index = month.stripIndex
        val list = rememberLazyListState(initialFirstVisibleItemIndex = index)
        val scope = rememberCoroutineScope()
        LaunchedEffect(selected, width, maxWidth) {
            // Padding places item zero at the center, so item offsets stay independent of screen width.
            if (list.firstVisibleItemIndex != index || list.firstVisibleItemScrollOffset != 0) {
                list.animateScrollToItem(index)
            }
        }
        LazyRow(Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = tr(R.string.calendar_jump) },
            state = list, contentPadding = PaddingValues(horizontal = inset), verticalAlignment = Alignment.CenterVertically) {
            items(9999 * 13, contentType = { it % 13 == 0 }) { position ->
                val target = monthAtStripIndex(position)
                if (target == null) {
                    Row(Modifier.width(width), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly) {
                        VerticalDivider(Modifier.height(16.dp))
                        Text(displayNumber(position / 13 + 1, locale), style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant)
                        VerticalDivider(Modifier.height(16.dp))
                    }
                } else {
                    val active = target == month
                    val name = names[target.monthValue - 1]
                    val label = remember(target, locale) { monthYearLabel(target, locale) }
                    Box(Modifier.width(width).heightIn(min = JournalLayout.MinTouch).clip(CircleShape)
                        .selectable(active, role = Role.RadioButton) {
                            if (active) scope.launch { list.animateScrollToItem(index) } else choose(target)
                        },
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 3.dp).heightIn(min = 34.dp)
                            .background(if (active) scheme.primary else lerp(scheme.surface, scheme.primary, .09f), CircleShape)
                            .padding(vertical = 5.dp), contentAlignment = Alignment.Center) {
                            Text(name, Modifier.clearAndSetSemantics { contentDescription = label },
                                color = if (active) scheme.onPrimary else scheme.onSurface,
                                style = style)
                        }
                    }
                }
            }
        }
    }
}
