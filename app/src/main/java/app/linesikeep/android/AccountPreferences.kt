package app.linesikeep.android

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.time.LocalTime
import java.util.Locale

internal data class AccountPreferences(
    val theme: String, val goal: String, val prompt: Boolean, val push: Boolean, val time: String?,
) {
    companion object {
        fun read(row: JSONObject) = AccountPreferences(
            row.optString("theme", "light"), row.textOrNull("writing_goal_daily").orEmpty(),
            row.optBoolean("daily_prompt_enabled", true), row.optBoolean("push_notifications", true),
            row.textOrNull("reminder_time"),
        )
    }

    /** PUT is partial. Preserve account fields edited in another client while this screen is open. */
    fun changes(previous: AccountPreferences): JSONObject = JSONObject().apply {
        if (goal != previous.goal) {
            val words = goal.toIntOrNull()
            require(words != null && words in 1..10000)
            put("writing_goal_daily", words)
        }
        if (theme != previous.theme) put("theme", theme)
        if (prompt != previous.prompt) put("daily_prompt_enabled", prompt)
        if (push != previous.push) put("push_notifications", push)
        if (time != previous.time) put("reminder_time", time ?: JSONObject.NULL)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountPreferenceEditor(original: AccountPreferences, model: JournalModel, save: (AccountPreferences) -> Unit) {
    var theme by rememberSaveable(original) { mutableStateOf(original.theme) }
    var goal by rememberSaveable(original) { mutableStateOf(original.goal) }
    var prompt by rememberSaveable(original) { mutableStateOf(original.prompt) }
    var push by rememberSaveable(original) { mutableStateOf(original.push) }
    var time by rememberSaveable(original) { mutableStateOf(original.time) }
    val context = LocalContext.current
    val enabled = !model.busy
    val current = AccountPreferences(theme, goal, prompt, push, time)
    val goalValid = goal == original.goal || goal.toIntOrNull()?.let { it in 1..10000 } == true
    Text(tr(R.string.ins_account), style = MaterialTheme.typography.titleLarge)
    Text(tr(R.string.ins_server_theme), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("light" to R.string.theme_light, "dark" to R.string.theme_dark, "auto" to R.string.theme_system).forEach { (key, label) ->
            FilterChip(theme == key, { theme = key }, { Text(tr(label)) }, enabled = enabled)
        }
    }
    OutlinedTextField(goal, { goal = it }, singleLine = true, enabled = enabled,
        label = { Text(tr(R.string.ins_word_goal)) }, isError = !goalValid,
        supportingText = { if (!goalValid) Text(tr(R.string.ins_goal_range)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    PreferenceToggle(tr(R.string.ins_daily_prompt), prompt, enabled) { prompt = it }
    PreferenceToggle(tr(R.string.ins_push), push, enabled) { push = it }
    Text(tr(R.string.ins_reminder_time), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton({
            val initial = time?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: LocalTime.of(20, 0)
            TimePickerDialog(context, { _, h, m -> time = String.format(Locale.ROOT, "%02d:%02d", h, m) },
                initial.hour, initial.minute, DateFormat.is24HourFormat(context)).show()
        }, enabled = enabled) { Text(time?.let { reminderLabel(it, DateFormat.is24HourFormat(context), appLocale()) } ?: tr(R.string.ins_time_choose)) }
        if (time != null) TextButton({ time = null }, enabled = enabled) { Text(tr(R.string.ins_time_clear)) }
    }
    Button({ save(current) }, enabled = enabled && goalValid && current != original) { Text(tr(R.string.ins_save_prefs)) }
}

@Composable
private fun PreferenceToggle(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change)
        .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, null, enabled = enabled)
    }
}
