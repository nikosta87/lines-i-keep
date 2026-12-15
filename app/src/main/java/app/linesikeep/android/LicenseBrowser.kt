package app.linesikeep.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val licenseDocuments = linkedMapOf(
    "GPL-3.0" to "GNU GPLv3",
    "NOTICE" to "Lines I Keep",
    "Apache-2.0" to "Apache 2.0",
    "Components" to "Android",
    "inter_OFL" to "Inter · OFL",
    "newsreader_OFL" to "Newsreader · OFL",
    "lucide" to "Lucide & Feather · ISC / MIT",
    "Tailwind-MIT" to "Tailwind CSS · MIT",
    "Protobuf-33.6" to "Protobuf · BSD",
    "ZXing-Barcode4J" to "ZXing Core · Barcode4J",
    "OkHttp-PSL" to "Public Suffix List",
    "MPL-2.0" to "Mozilla Public License 2.0",
    "Unicode-3.0" to "Unicode · IDNA",
    "Kotlin-ThreeTenBP" to "ThreeTenBP · BSD",
    "Kotlin-Boost" to "Boost 1.0",
)

@Composable
internal fun LicenseBrowser(close: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val current = selected?.takeIf { it in licenseDocuments }
    val listScroll = rememberScrollState()
    fun label(key: String) = when (key) {
        "GPL-3.0" -> "Lines I Keep · GNU GPLv3"
        "NOTICE" -> tr(R.string.about_notice)
        "Components" -> tr(R.string.about_libraries)
        else -> licenseDocuments.getValue(key)
    }
    fun back() {
        if (current == null) close() else selected = null
    }
    AlertDialog(
        onDismissRequest = ::back,
        title = { Text(current?.let(::label) ?: tr(R.string.about_licenses)) },
        text = {
            if (current == null) {
                Column(Modifier.fillMaxWidth().verticalScroll(listScroll)) {
                    Text(tr(R.string.about_project_license), style = MaterialTheme.typography.bodyMedium)
                    SelectionContainer {
                        Text(
                            "https://github.com/nikosta87/lines-i-keep/releases/tag/v${BuildConfig.VERSION_NAME.removeSuffix("-debug")}",
                            Modifier.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    licenseDocuments.keys.forEach { key ->
                        TextButton({ selected = key }, Modifier.fillMaxWidth()) {
                            Text(label(key), Modifier.fillMaxWidth())
                        }
                    }
                }
            } else key(current) { LicenseText(current) }
        },
        confirmButton = { TextButton(onClick = ::back) {
            Text(tr(if (current == null) R.string.text_close else R.string.text_back))
        } },
    )
}

@Composable
private fun LicenseText(document: String) {
    val assets = LocalContext.current.assets
    val error = tr(R.string.about_license_error)
    val text by produceState<String?>(null, assets, document) {
        value = withContext(Dispatchers.IO) {
            try {
                assets.open("licenses/$document.txt").bufferedReader().use { it.readText() }
            } catch (_: IOException) { error }
        }
    }
    val body = text
    if (body == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
        SelectionContainer { Text(body, style = MaterialTheme.typography.bodyMedium) }
    }
}
