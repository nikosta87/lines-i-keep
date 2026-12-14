package app.linesikeep.android

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp

internal fun commitCalendarPull(distanceDp: Float, velocityDp: Float) =
    distanceDp >= 36f || (distanceDp >= 22f && velocityDp >= 510f)

// Work in the direction of the pending transition. Only direct drags can switch modes.
// The list uses pre-scroll to fold the month, then post-scroll to hand off a pull at the top.
internal class CalendarPull(
    private val compact: Boolean,
    private val density: Density,
    private val entries: Boolean,
    private val toggle: () -> Unit,
) : NestedScrollConnection {
    private val direction = if (compact) 1f else -1f
    private var distance by mutableFloatStateOf(0f)
    val offset: Float get() = direction * distance.coerceAtMost(with(density) { 95.dp.toPx() })

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        return if (distance > 0f || (entries && !compact)) drag(available.y) else Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
        if (source == NestedScrollSource.UserInput) drag(available.y) else Offset.Zero

    private fun drag(y: Float): Offset {
        val old = distance
        distance = (old + y * direction).coerceAtLeast(0f)
        return if (old == distance) Offset.Zero else Offset(0f, (distance - old) * direction)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (distance <= 0f) return Velocity.Zero
        val commit = commitCalendarPull(distance / density.density, direction * available.y / density.density)
        distance = 0f
        if (commit) toggle()
        return Velocity(0f, available.y)
    }
}
