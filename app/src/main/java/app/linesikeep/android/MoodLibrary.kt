package app.linesikeep.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

internal fun moodMembers(row: JSONObject): List<String> = row.optJSONArray("moods")?.objects().orEmpty().map { it.recordId }

internal fun moveMoodItem(ids: List<String>, from: Int, to: Int): List<String> =
    ids.toMutableList().apply { add(to, removeAt(from)) }

internal fun moodOrderPayload(ids: List<String>, groups: Boolean): JSONObject =
    if (groups) JSONObject().put("updates", JSONArray(ids.mapIndexed { index, id -> JSONObject().put("id", id).put("position", index) }))
    else JSONObject().put("mood_ids", JSONArray(ids))

internal fun JSONObject.argbHex(): String = if (isNull("color_value")) "" else
    String.format(Locale.ROOT, "#%06X", getLong("color_value") and 0xffffffL)

private val rgb = Regex("#?[0-9a-fA-F]{6}")
internal fun normalizedHex(value: String): String? = value.trim().takeIf(rgb::matches)?.let {
    "#" + it.removePrefix("#").uppercase(Locale.ROOT)
}

internal fun moodDefinitionPayload(row: JSONObject, group: Boolean, name: String, score: Int,
                                   color: String, members: List<String>, icon: String? = row.textOrNull("icon")): JSONObject {
    val creating = !row.has("id")
    val hex = normalizedHex(color)
    require(color.isBlank() || hex != null)
    val oldColor = row.argbHex()
    require(group || oldColor.isEmpty() || hex != null)
    return JSONObject().apply {
        if (creating || name.trim() != row.optString("name")) put("name", name.trim())
        if (!group && (creating || score != row.optInt("score"))) put("score", score)
        if (hex.orEmpty() != oldColor) put("color_value", hex?.let { 0xff000000L or it.drop(1).toLong(16) } ?: JSONObject.NULL)
        if (group && members != moodMembers(row)) put("mood_ids", JSONArray(members))
        if (group && icon != row.textOrNull("icon")) put("icon", icon ?: JSONObject.NULL)
    }
}

@Composable
private fun MoodSwatch(hex: String) {
    val color = normalizedHex(hex)?.let { Color((0xff000000L or it.drop(1).toLong(16)).toInt()) }
    Box(Modifier.size(20.dp).background(color ?: MaterialTheme.colorScheme.surface, CircleShape)
        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

@Composable
internal fun MoodLibraryHeading(row: JSONObject, section: LibrarySection) {
    val hex = row.argbHex()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (section == LibrarySection.MoodGroups && !row.textOrNull("icon").isNullOrBlank()) {
            JournalIconMark(row.textOrNull("icon"), hex.takeIf(String::isNotEmpty))
        } else if (hex.isNotEmpty()) MoodSwatch(hex)
        Text(section.displayName(row), style = MaterialTheme.typography.titleMedium)
    }
    val members = row.optJSONArray("moods")?.objects().orEmpty()
    val summary = when {
        section == LibrarySection.Moods -> tr(R.string.text_mood_score, row.optInt("score", 3))
        members.isEmpty() -> tr(R.string.mood_group_empty)
        else -> members.joinToString { LibrarySection.Moods.displayName(it) }
    }
    Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun MoodOrderControls(name: String, index: Int, count: Int, enabled: Boolean, move: (Int) -> Unit) {
    if (count < 2) return
    Row {
        IconButton({ move(index - 1) }, enabled = enabled && index > 0) { Mark(Glyph.Up, description = tr(R.string.mood_move_up, name)) }
        IconButton({ move(index + 1) }, enabled = enabled && index < count - 1) { Mark(Glyph.Down, description = tr(R.string.mood_move_down, name)) }
    }
}

@Composable
internal fun MoodDefinitionEdit(section: LibrarySection, row: JSONObject, model: JournalModel, close: () -> Unit, save: (JSONObject) -> Unit) {
    val group = section == LibrarySection.MoodGroups
    var name by rememberSaveable { mutableStateOf(section.displayName(row)) }
    var score by rememberSaveable { mutableIntStateOf(row.optInt("score", 3)) }
    val initialColor = row.argbHex()
    var color by rememberSaveable { mutableStateOf(initialColor) }
    var icon by rememberSaveable { mutableStateOf(row.textOrNull("icon")) }
    val initialMembers = remember(row) { moodMembers(row) }
    var selected by rememberSaveable { mutableStateOf(initialMembers) }
    val validColor = normalizedHex(color) != null || color.isBlank() && (group || initialColor.isEmpty())
    val payload = if (validColor) moodDefinitionPayload(row, group, section.nameForSave(row, name), score, color, selected, icon) else null
    AlertDialog(onDismissRequest = { if (!model.busy) close() }, title = {
        Text(tr(if (group) R.string.mood_group_title else R.string.mood_title))
    }, text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RequestStatus(model)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr(R.string.text_name)) })
        if (!group) {
            Text(tr(R.string.text_mood_score, score))
            Slider(score.toFloat(), { score = it.roundToInt() }, valueRange = 1f..5f, steps = 3)
        }
        EntityColorField(color, validColor, group || initialColor.isEmpty()) { color = it }
        if (group) {
            JournalIconField(icon, normalizedHex(color), enabled = !model.busy) { icon = it }
            MoodMembershipFields(model, row, selected) { selected = it }
        }
    } }, confirmButton = {
        Button({ payload?.let(save) }, enabled = !model.busy && name.isNotBlank() && name.trim().length <= 100 && (payload?.length() ?: 0) > 0) {
            Text(tr(R.string.text_save))
        }
    }, dismissButton = { TextButton(close, enabled = !model.busy) { Text(tr(R.string.text_cancel)) } })
}

@Composable
internal fun EntityColorField(color: String, valid: Boolean, canClear: Boolean, choose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val names = androidx.compose.ui.res.stringArrayResource(R.array.mood_palette_names)
    val presets = listOf("EF4444", "F97316", "F59E0B", "EAB308", "84CC16", "22C55E", "10B981", "14B8A6",
        "06B6D4", "0EA5E9", "3B82F6", "6366F1", "8B5CF6", "A855F7", "D946EF", "EC4899", "F43F5E", "64748B",
        "6B7280", "71717A", "737373", "78716C")
    OutlinedTextField(color, choose, Modifier.fillMaxWidth(), singleLine = true, isError = !valid,
        label = { Text(tr(R.string.mood_color)) }, placeholder = { Text("#22C55E") },
        leadingIcon = { MoodSwatch(color) },
        supportingText = if (valid) null else { { Text(tr(R.string.mood_color_invalid)) } })
    Box {
        OutlinedButton({ open = true }) { Text(tr(R.string.mood_color_presets)) }
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 280.dp)) {
            if (canClear) DropdownMenuItem(text = { Text(tr(R.string.mood_no_color)) }, onClick = { choose(""); open = false })
            presets.forEachIndexed { index, hex ->
                DropdownMenuItem(text = { Text(names[index]) }, leadingIcon = { MoodSwatch(hex) }, onClick = { choose("#$hex"); open = false })
            }
        }
    }
}

@Composable
private fun MoodMembershipFields(model: JournalModel, row: JSONObject, selection: List<String>, change: (List<String>) -> Unit) {
    var catalog by remember(row) { mutableStateOf(emptyList<JSONObject>()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(row, attempt) {
        loading = true
        failed = false
        try { catalog = model.api("/moods/").rows() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    val names = (row.optJSONArray("moods")?.objects().orEmpty() + catalog).associate { it.recordId to LibrarySection.Moods.displayName(it) }
    Text(tr(R.string.text_moods), style = MaterialTheme.typography.titleMedium)
    selection.forEachIndexed { index, id ->
        val title = names[id] ?: id
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            MoodOrderControls(title, index, selection.size, !model.busy) { change(moveMoodItem(selection, index, it)) }
            IconButton({ change(selection - id) }, enabled = !model.busy) { Mark(Glyph.Close, description = tr(R.string.mood_group_remove, title)) }
        }
    }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    else if (failed) ErrorPanel(tr(R.string.mood_group_catalog_failed), tr(R.string.text_try_again), { attempt++ })
    else {
        val available = catalog.filterNot { it.recordId in selection }
        if (available.isNotEmpty()) {
            var open by remember { mutableStateOf(false) }
            Box {
                OutlinedButton({ open = true }, enabled = !model.busy) { Text(tr(R.string.mood_group_add)) }
                DropdownMenu(open, { open = false }, Modifier.heightIn(max = 280.dp)) {
                    available.forEach { mood ->
                        DropdownMenuItem(text = { Text(LibrarySection.Moods.displayName(mood)) }, onClick = { change(selection + mood.recordId); open = false })
                    }
                }
            }
        } else if (selection.isEmpty()) Text(tr(R.string.mood_group_empty))
    }
}
