package app.linesikeep.android

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

@Suppress("DEPRECATION")
internal fun Activity.confirmJournalCredential(): Intent? =
    getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(tr(R.string.lock_title), null)

internal val LocalSetJournalLock = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

@Composable
internal fun DeviceJournalGate(content: @Composable () -> Unit) {
    val activity = LocalActivity.current as MainActivity
    val enabled = LocalReadingPrefs.current.lock
    var locked by remember { mutableStateOf(enabled) }
    val holder = rememberSaveableStateHolder()
    var resumed by remember { mutableIntStateOf(0) }
    var lockPreferenceRequest by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val confirm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            lockPreferenceRequest?.let { activity.readingStore().edit { putBoolean("lock", it) } }
            locked = false
        }
        lockPreferenceRequest = null
    }
    DisposableEffect(activity, enabled) {
        val window = activity.window
        if (enabled) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // Home followed by a quick return can skip ON_STOP during the task transition.
        val userLeft = Runnable { if (enabled) locked = true }
        activity.addOnUserLeaveHintListener(userLeft)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && enabled) locked = true
            if (event == Lifecycle.Event.ON_RESUME) resumed++
        }
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            activity.removeOnUserLeaveHintListener(userLeft)
            if (enabled) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    if (!enabled || !locked) {
        CompositionLocalProvider(LocalSetJournalLock provides { next: Boolean ->
            activity.confirmJournalCredential()?.let { intent ->
                lockPreferenceRequest = next
                confirm.launch(intent)
            }
        }) { holder.SaveableStateProvider("journal") { content() } }
    } else {
        val secure = remember(resumed) { activity.getSystemService(KeyguardManager::class.java).isDeviceSecure }
        BackHandler { activity.moveTaskToBack(true) }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) {
                Mark(Glyph.Lock, size = 32)
                Text(tr(R.string.lock_title), style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(12.dp))
                Button({
                    val challenge = activity.confirmJournalCredential()
                    if (challenge != null) { lockPreferenceRequest = null; confirm.launch(challenge) } else activity.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                }) { Text(tr(if (secure) R.string.lock_unlock else R.string.lock_setup)) }
            }
        }
    }
}
