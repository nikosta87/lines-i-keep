package app.linesikeep.android

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri

@Composable
internal fun AboutJournal() {
    val context = LocalContext.current
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    var privacy by rememberSaveable { mutableStateOf(false) }
    var licenses by rememberSaveable { mutableStateOf(false) }
    var noBrowser by rememberSaveable { mutableStateOf(false) }
    Spacer(Modifier.height(18.dp))
    Text("${tr(R.string.app_name)} · $version", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton({ privacy = true }) { Text(tr(R.string.about_privacy)) }
        TextButton({
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/nikosta87/lines-i-keep/issues".toUri()))
            } catch (_: ActivityNotFoundException) { noBrowser = true }
        }) { Text(tr(R.string.about_feedback)) }
        TextButton({ licenses = true }) { Text(tr(R.string.about_licenses)) }
    }
    if (licenses) LicenseBrowser { licenses = false }
    if (privacy || noBrowser) AlertDialog(onDismissRequest = { privacy = false; noBrowser = false },
        title = { Text(tr(if (privacy) R.string.about_privacy else R.string.about_feedback)) },
        text = { Text(tr(if (privacy) R.string.about_privacy_detail else R.string.about_browser_missing)) },
        confirmButton = { TextButton({ privacy = false; noBrowser = false }) { Text(tr(R.string.settings_done)) } })
}
