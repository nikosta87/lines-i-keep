@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** App-specific layout roles complement MaterialTheme's color, type, shape and motion roles. */
@Immutable
internal data class JournalLayout(val width: Dp, val height: Dp) {
    val margin = when {
        width < 360.dp -> 12.dp
        width < 600.dp -> 16.dp
        else -> 24.dp
    }
    val rail = width >= 600.dp && height >= 480.dp
    fun supportsPanes(fontScale: Float) = width >= 840.dp && height >= 480.dp && width / fontScale >= 720.dp
    val railAction = rail && height >= 560.dp
    val largeAction = railAction && width >= 840.dp
    val mediumAction = width >= 360.dp && height >= 560.dp
    val actionClearance = if (railAction) PageEnd else if (mediumAction) 112.dp else 88.dp

    fun pagePadding(bottom: Dp = PageEnd) = PaddingValues(start = margin, end = margin, top = 12.dp, bottom = bottom)

    companion object {
        val PageEnd = 28.dp
        val ReadingWidth = 680.dp
        val WritingWidth = 760.dp
        val MinTouch = 48.dp
        val BarHeight = 56.dp
        val CardPadding = 16.dp
        val RowGap = 8.dp
        val SectionGap = 20.dp
        val ToolbarKey = 36.dp
    }
}

internal val LocalJournalLayout = staticCompositionLocalOf { JournalLayout(360.dp, 640.dp) }

/** Keep the date legible before using any extra space for text actions. */
internal enum class EntryBarLayout {
    Icons, SaveLabel, Full;

    companion object {
        fun forWindow(width: Dp, fontScale: Float) = when {
            width / fontScale < 350.dp -> Icons
            width / fontScale < 390.dp -> SaveLabel
            else -> Full
        }
    }
}

@Composable
internal fun entryBarLayout() = EntryBarLayout.forWindow(LocalJournalLayout.current.width, LocalDensity.current.fontScale)

@Composable
internal fun ActionHint(label: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
        focusable = false,
        content = content,
    )
}

/** Only for mutually exclusive choices. Keep an existing selection when tapped again. */
@Composable
internal fun ChoicePair(first: String, second: String, secondSelected: Boolean,
                        modifier: Modifier = Modifier, enabled: Boolean = true, choose: (Boolean) -> Unit) {
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        repeat(2) { index ->
            val trailing = index == 1
            val active = secondSelected == trailing
            ToggleButton(
                checked = active,
                onCheckedChange = { if (!active) choose(trailing) },
                enabled = enabled,
                modifier = Modifier.weight(1f).heightIn(min = JournalLayout.MinTouch).semantics {
                    role = Role.RadioButton
                    selected = active
                },
                shapes = if (trailing) ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else ButtonGroupDefaults.connectedLeadingButtonShapes(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text(if (trailing) second else first)
            }
        }
    }
}


internal val LocalTabReselection = androidx.compose.runtime.compositionLocalOf { 0 }

@Composable
internal fun OnTabReselected(action: suspend () -> Unit) {
    val request = LocalTabReselection.current
    var last by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(request) }
    androidx.compose.runtime.LaunchedEffect(request) {
        if (request != last) {
            last = request
            action()
        }
    }
}
