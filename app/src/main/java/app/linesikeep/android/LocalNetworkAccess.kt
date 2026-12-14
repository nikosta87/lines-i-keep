package app.linesikeep.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri

internal fun hasLocalNetworkAccess(context: Context): Boolean =
    Build.VERSION.SDK_INT < 37 ||
        context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

/** Only a foreground action may request access. Workers leave the encrypted outbox intact. */
@Composable
internal fun LocalNetworkPanel(enabled: Boolean, onGranted: () -> Unit) {
    if (Build.VERSION.SDK_INT < 37) return
    val activity = checkNotNull(LocalActivity.current)
    val permission = Manifest.permission.ACCESS_LOCAL_NETWORK
    var needsSettings by rememberSaveable { mutableStateOf(false) }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (hasLocalNetworkAccess(activity)) onGranted()
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onGranted()
        else needsSettings = !activity.shouldShowRequestPermissionRationale(permission)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                tr(if (needsSettings) R.string.local_network_settings_hint else R.string.local_network_reason),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(enabled = enabled, onClick = {
                when {
                    hasLocalNetworkAccess(activity) -> onGranted()
                    needsSettings -> settings.launch(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${activity.packageName}".toUri())
                    )
                    else -> request.launch(permission)
                }
            }) {
                Text(tr(if (needsSettings) R.string.local_network_settings else R.string.local_network_allow))
            }
        }
    }
}

@Composable
internal fun SyncIssue(model: JournalModel, message: String) {
    if (model.localAccessBlocked) LocalNetworkPanel(!model.busy, model::refresh)
    else ErrorPanel(message, tr(R.string.text_try_again), model::refresh, enabled = !model.busy)
}
