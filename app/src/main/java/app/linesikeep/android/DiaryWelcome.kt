package app.linesikeep.android

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun DiaryWelcome(onDevice: () -> Unit, onConnect: () -> Unit) {
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 440.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(80.dp).clip(MaterialTheme.shapes.extraLarge)
                    .background(colorResource(R.color.launcher_pine))) {
                    Image(painterResource(R.drawable.ic_lines_foreground), contentDescription = null,
                        modifier = Modifier.fillMaxSize().scale(1.3f))
                }
                Spacer(Modifier.height(20.dp))
                Text(tr(R.string.app_name), Modifier.semantics { heading() }, style = type.displayMedium,
                    textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(tr(R.string.welcome_question), style = type.bodyLarge, textAlign = TextAlign.Center,
                    color = colors.onSurfaceVariant)
                Spacer(Modifier.height(32.dp))
                DiaryOption(tr(R.string.welcome_local), tr(R.string.welcome_local_detail), true, onDevice)
                Spacer(Modifier.height(12.dp))
                DiaryOption(tr(R.string.connect_to_journiv), tr(R.string.welcome_server_detail), false, onConnect)
                Spacer(Modifier.height(20.dp))
                Text(tr(R.string.welcome_later), style = type.bodyMedium, color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun DiaryOption(title: String, detail: String, primary: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
        shape = MaterialTheme.shapes.large,
        color = if (primary) colors.primary else colors.surfaceContainerHigh,
        contentColor = if (primary) colors.onPrimary else colors.onSurface) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium)
            }
            Mark(Glyph.Forward, size = 20)
        }
    }
}
