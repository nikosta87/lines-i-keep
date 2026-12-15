package app.linesikeep.android

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.Locale

internal data class GoalFields(
    val title: String, val type: String, val frequency: String, val target: String,
    val activity: String?, val category: String?, val reminder: String?, val paused: Boolean
) {
    companion object {
        fun read(row: JSONObject) = GoalFields(row.optString("title"), row.optString("goal_type", "achieve"),
            row.optString("frequency_type", "daily"), row.optInt("target_count", 1).toString(),
            row.textOrNull("activity_id"), row.textOrNull("category_id"), row.textOrNull("reminder_time"), row.optBoolean("is_paused"))
    }

    fun changes(previous: GoalFields, creating: Boolean) = JSONObject().apply {
        if (creating || title.trim() != previous.title) put("title", title.trim())
        if (type != previous.type) put("goal_type", type)
        if (frequency != previous.frequency) put("frequency_type", frequency)
        if (target != previous.target) put("target_count", target.toInt())
        if (activity != previous.activity) put("activity_id", activity ?: JSONObject.NULL)
        if (category != previous.category) put("category_id", category ?: JSONObject.NULL)
        if (reminder != previous.reminder) put("reminder_time", reminder ?: JSONObject.NULL)
        if (paused != previous.paused) put("is_paused", paused)
    }
}

@Composable
internal fun CatalogChoice(label: String, selected: String, choices: List<Pair<String?, String>>, enabled: Boolean = true,
                           select: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, enabled = enabled) { Text(tr(R.string.m8_choice, label, selected)) }
        DropdownMenu(open, { open = false }) {
            choices.forEach { (key, name) -> DropdownMenuItem(text = { Text(name) }, onClick = { open = false; select(key) }) }
        }
    }
}

@Composable
internal fun GoalEdit(row: JSONObject, model: JournalModel, close: () -> Unit, save: (JSONObject) -> Unit) {
    val base = remember(row) { GoalFields.read(row) }
    var title by rememberSaveable { mutableStateOf(LibrarySection.Goals.displayName(row)) }
    var type by rememberSaveable { mutableStateOf(base.type) }
    var frequency by rememberSaveable { mutableStateOf(base.frequency) }
    var target by rememberSaveable { mutableStateOf(base.target) }
    var activity by rememberSaveable { mutableStateOf(base.activity) }
    var category by rememberSaveable { mutableStateOf(base.category) }
    var reminder by rememberSaveable { mutableStateOf(base.reminder) }
    var color by rememberSaveable { mutableStateOf(row.argbHex()) }
    var icon by rememberSaveable { mutableStateOf(row.textOrNull("icon")) }
    val validColor = color.isBlank() || normalizedHex(color) != null
    var chooseTime by rememberSaveable { mutableStateOf(false) }
    var paused by rememberSaveable { mutableStateOf(base.paused) }
    var activities by remember { mutableStateOf(emptyList<JSONObject>()) }
    var categories by remember { mutableStateOf(emptyList<JSONObject>()) }
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(model.server, attempt) {
        error = false
        try {
            categories = model.api("/goal-categories").rows()
            val all = mutableListOf<JSONObject>()
            do {
                val batch = model.api("/activities?limit=200&offset=${all.size}").rows()
                all += batch
            } while (batch.size == 200)
            activities = all
            ready = true
        } catch (e: CancellationException) { throw e } catch (_: Exception) { error = true }
    }
    val none = tr(R.string.m8_none)
    val context = LocalContext.current
    val types = listOf("achieve" to tr(R.string.m8_achieve), "avoid" to tr(R.string.m8_avoid))
    val frequencies = listOf("daily" to tr(R.string.text_daily), "weekly" to tr(R.string.text_weekly), "monthly" to tr(R.string.text_monthly))
    AlertDialog(onDismissRequest = { if (!model.busy) close() }, title = { Text(tr(R.string.text_goals)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RequestStatus(model)
            OutlinedTextField(title, { title = it }, singleLine = true, label = { Text(tr(R.string.text_name)) })
            CatalogChoice(tr(R.string.m8_type), types.toMap()[type] ?: type, types) { it?.let { type = it } }
            CatalogChoice(tr(R.string.m8_frequency), frequencies.toMap()[frequency] ?: frequency, frequencies) { it?.let { frequency = it } }
            OutlinedTextField(target, { target = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(tr(R.string.text_target_count)) })
            if (!ready && !error) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error) ErrorPanel(tr(R.string.text_could_not_complete_the_action_try_again), tr(R.string.text_try_again), { attempt++ })
            val activityOptions = listOf(null to none) + activities.map { it.recordId to LibrarySection.Activities.displayName(it) }
            val categoryOptions = listOf(null to none) + categories.map { it.recordId to LibrarySection.GoalCategories.displayName(it) }
            CatalogChoice(tr(R.string.search_activity), activityOptions.toMap()[activity] ?: tr(R.string.m8_linked), activityOptions, ready) { activity = it }
            CatalogChoice(tr(R.string.m8_category), categoryOptions.toMap()[category] ?: row.optJSONObject("category")?.let(LibrarySection.GoalCategories::displayName) ?: tr(R.string.m8_linked), categoryOptions, ready) { category = it }
            TextButton({ chooseTime = true }) { Text(tr(R.string.m8_choice, tr(R.string.m8_reminder),
                reminder?.let { reminderLabel(it, DateFormat.is24HourFormat(context), appLocale()) } ?: none)) }
            if (reminder != null) TextButton({ reminder = null }) { Text(tr(R.string.m8_remove_time)) }
            Text(tr(R.string.m8_reminder_hint), style = MaterialTheme.typography.bodySmall)
            EntityColorField(color, validColor, true) { color = it }
            JournalIconField(icon, normalizedHex(color), enabled = !model.busy) { icon = it }
            FilterChip(paused, { paused = !paused }, { Text(tr(R.string.m8_paused)) })
        } }, confirmButton = { Button({
            val changes = GoalFields(LibrarySection.Goals.nameForSave(row, title), type, frequency, target, activity, category, reminder, paused)
                .changes(base, !row.has("id")).apply { putGoalStyle(row, color, icon) }
            if (changes.length() == 0) close() else save(changes)
        }, enabled = title.trim().length in 1..200 && validColor && (target.toIntOrNull() ?: 0) > 0 && !model.busy) { Text(tr(R.string.text_save)) } },
        dismissButton = { TextButton(close, enabled = !model.busy) { Text(tr(R.string.text_cancel)) } })
    if (chooseTime) DisposableEffect(context) {
        val parts = reminder.orEmpty().split(":")
        val picker = TimePickerDialog(context, { _, h, m -> reminder = String.format(Locale.ROOT, "%02d:%02d", h, m) },
            parts.firstOrNull()?.toIntOrNull()?.coerceIn(0, 23) ?: 9, parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0,
            DateFormat.is24HourFormat(context))
        picker.setOnDismissListener { chooseTime = false }
        picker.show()
        onDispose { picker.setOnDismissListener(null); picker.dismiss() }
    }
}

internal fun JSONObject.putGoalStyle(original: JSONObject, color: String, icon: String?) {
    val hex = normalizedHex(color)
    require(color.isBlank() || hex != null)
    if (hex.orEmpty() != original.argbHex()) put("color_value", hex?.let { 0xff000000L or it.drop(1).toLong(16) } ?: JSONObject.NULL)
    if (icon != original.textOrNull("icon")) put("icon", icon ?: JSONObject.NULL)
}

@Composable
internal fun GoalCategoryEdit(row: JSONObject, model: JournalModel, close: () -> Unit, save: (JSONObject) -> Unit) {
    var name by rememberSaveable { mutableStateOf(LibrarySection.GoalCategories.displayName(row)) }
    var color by rememberSaveable { mutableStateOf(row.argbHex()) }
    var icon by rememberSaveable { mutableStateOf(row.textOrNull("icon")) }
    val valid = color.isBlank() || normalizedHex(color) != null
    AlertDialog(onDismissRequest = { if (!model.busy) close() }, title = { Text(tr(R.string.m8_categories)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RequestStatus(model)
            OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(tr(R.string.text_name)) })
            EntityColorField(color, valid, true) { color = it }
            JournalIconField(icon, normalizedHex(color), !model.busy) { icon = it }
        } }, confirmButton = { Button({
            val patch = JSONObject().apply {
                val raw = LibrarySection.GoalCategories.nameForSave(row, name)
                if (raw != row.optString("name")) put("name", raw)
                putGoalStyle(row, color, icon)
            }
            if (patch.length() == 0) close() else save(patch)
        }, enabled = name.trim().length in 1..100 && valid && !model.busy) { Text(tr(R.string.text_save)) } },
        dismissButton = { TextButton(close, enabled = !model.busy) { Text(tr(R.string.text_cancel)) } })
}

internal fun newlyCompletedGoals(previous: Map<String, String>, current: Map<String, String>) =
    current.filterKeys { it !in previous }.values.toList()
