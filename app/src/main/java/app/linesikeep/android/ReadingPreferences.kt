package app.linesikeep.android

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

internal data class ReadingPrefs(
    val appearance: String = "system",
    val serif: Boolean = true,
    val size: Int = 19,
    val showPrompt: Boolean = true,
    val lock: Boolean = false,
    val reminder: Boolean = false,
    val reminderMinute: Int = 20 * 60 + 30,
    val timelineView: TimelineView = TimelineView.Compact,
)
internal fun String?.useDarkAppearance(systemDark: Boolean): Boolean = when (this) {
    "light" -> false
    "dark" -> true
    else -> systemDark
}

internal val LocalReadingPrefs = staticCompositionLocalOf { ReadingPrefs() }

internal fun Context.readingStore(): SharedPreferences = getSharedPreferences("reading", Context.MODE_PRIVATE)
private fun SharedPreferences.readPrefs() = ReadingPrefs(
    getString("mode", "system") ?: "system", getBoolean("serif", true), getInt("size", 19).coerceIn(16, 24),
    getBoolean("prompt", true), getBoolean("lock", false), getBoolean("reminder", false),
    getInt("minute", 1230).coerceIn(0, 1439),
    TimelineView.fromPreference(getString("timeline_view", null)),
)

@Composable
internal fun rememberReadingPrefs(): ReadingPrefs {
    val context = LocalContext.current
    LaunchedEffect(context) { JournalReminder.ensureScheduled(context) }
    val store = context.readingStore()
    var prefs by remember(store) { mutableStateOf(store.readPrefs()) }
    DisposableEffect(store) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> prefs = store.readPrefs() }
        store.registerOnSharedPreferenceChangeListener(listener)
        prefs = store.readPrefs()
        onDispose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return prefs
}
