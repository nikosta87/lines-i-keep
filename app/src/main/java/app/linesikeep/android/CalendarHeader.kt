package app.linesikeep.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.time.YearMonth
import java.time.format.TextStyle

@Composable
internal fun CalendarHeader(
    month: YearMonth, compact: Boolean, toggle: () -> Unit, today: () -> Unit,
    counts: Map<java.time.LocalDate, Int>?, streak: Int?, colorsEnabled: Boolean, short: Boolean, setColors: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val locale = appLocale()
    val monthYear = remember(month, locale) { monthYearLabel(month, locale) }
    var showMenu by remember { mutableStateOf(false) }
    val switchLabel = tr(if (compact) R.string.month_expand else R.string.month_compact)
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth.value / scale
        val stacked = width < 303f
        val size = when {
            stacked -> type.headlineSmall
            compact -> type.headlineMedium
            width < 372f -> type.headlineLarge
            else -> type.displayMedium
        }
        val heading: @Composable () -> Unit = {
            Column(Modifier.clickable(role = Role.Button, onClickLabel = switchLabel, onClick = toggle)
                .clearAndSetSemantics { heading(); contentDescription = monthYear }
                .padding(start = JournalLayout.SectionGap, top = if (short) 6.dp else 12.dp, bottom = 8.dp)) {
                Text(displayNumber(month.year, locale), style = type.titleSmall, color = scheme.primary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale), style = size,
                        modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(5.dp))
                    Mark(if (compact) Glyph.Down else Glyph.Up, size = 17)
                }
            }
        }
        val actions: @Composable () -> Unit = {
            Row(Modifier.padding(top = 5.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(today, colors = ButtonDefaults.outlinedButtonColors(containerColor = scheme.surface),
                    contentPadding = PaddingValues(horizontal = 15.dp, vertical = 7.dp)) { Text(tr(R.string.text_today)) }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Mark(Glyph.More, description = tr(R.string.calendar_options))
                    }
                    DropdownMenu(showMenu, onDismissRequest = { showMenu = false }) {
                        Text(monthYear, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = type.titleMedium)
                        if (counts != null) {
                            val total = counts.values.sum()
                            val active = counts.values.count { it > 0 }
                            val summary = listOfNotNull(
                                pluralStringResource(R.plurals.calendar_month_moments, total, total),
                                pluralStringResource(R.plurals.calendar_active_days, active, active),
                                streak?.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.calendar_streak_days, it, it) })
                            Text(summary.joinToString(" · "), Modifier.widthIn(max = 280.dp).padding(horizontal = 16.dp),
                                style = type.bodyMedium, color = scheme.onSurfaceVariant)
                        }
                        HorizontalDivider(Modifier.padding(vertical = 10.dp))
                        Row(Modifier.widthIn(min = 240.dp).toggleable(colorsEnabled,
                            role = Role.Switch, onValueChange = setColors).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(tr(R.string.calendar_mood_colors), Modifier.weight(1f), style = type.labelLarge)
                            Switch(checked = colorsEnabled, onCheckedChange = null)
                        }
                        DropdownMenuItem(text = { Text(switchLabel) }, onClick = { showMenu = false; toggle() })
                    }
                }
            }
        }
        val background = Modifier.fillMaxWidth().heightIn(min = if (compact || short) 100.dp else 120.dp)
            .calendarLandscape(month.monthValue, scheme.surface.luminance() < .5f, compact || short, stacked)
        if (stacked) {
            Column(background) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) { actions() }
                heading()
            }
        } else {
            Row(background) {
                Box(Modifier.weight(1f)) { heading() }
                actions()
            }
        }
    }
}

@Composable
internal fun CalendarHandle(compact: Boolean, toggle: () -> Unit) {
    val label = tr(if (compact) R.string.month_expand else R.string.month_compact)
    Box(Modifier.fillMaxWidth().height(JournalLayout.MinTouch)
        .clickable(role = Role.Button, onClick = toggle)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Spacer(Modifier.size(38.dp, 4.dp).background(MaterialTheme.colorScheme.outline.copy(alpha = .55f), CircleShape))
    }
}
