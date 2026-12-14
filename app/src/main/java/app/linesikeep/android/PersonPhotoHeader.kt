package app.linesikeep.android

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

@Composable
internal fun PersonPhotoHeader(model: JournalModel, person: JSONObject, updated: (JSONObject) -> Unit) {
    val id = person.recordId
    val name = person.getString("name")
    val url = person.textOrNull("profile_image_url")
    val revision = person.textOrNull("updated_at")
    val workspace = model.workspaceVersion
    var image by remember(workspace, id, url, revision) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(workspace, id, url, revision) {
        if (url != null) {
            image = try { model.personPhoto(id, url, revision) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        }
    }
    var menu by remember { mutableStateOf(false) }
    var removing by rememberSaveable(id) { mutableStateOf(false) }
    var pickerWorkspace by rememberSaveable(id) { mutableStateOf<Int?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (pickerWorkspace == model.workspaceVersion && uri != null) {
            model.libraryAction { updated(model.updatePersonPhoto(id, uri)) }
        }
        pickerWorkspace = null
    }
    fun pick() {
        menu = false
        pickerWorkspace = workspace
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center) {
            val photo = image
            if (photo != null) Image(photo.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(name.trim().take(1).uppercase(appLocale()), color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Box {
                TextButton(onClick = { if (url == null) pick() else menu = true }, enabled = !model.busy) {
                    Text(tr(if (url == null) R.string.person_photo_add else R.string.person_photo_change))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(tr(R.string.person_photo_choose)) }, onClick = ::pick)
                    DropdownMenuItem(text = { Text(tr(R.string.person_photo_remove)) },
                        onClick = { menu = false; removing = true })
                }
            }
        }
    }
    if (removing) AlertDialog(onDismissRequest = { removing = false },
        title = { Text(tr(R.string.person_photo_confirm, name)) },
        confirmButton = { TextButton({
            removing = false
            model.libraryAction { updated(model.updatePersonPhoto(id, null)) }
        }, enabled = !model.busy) { Text(tr(R.string.text_remove)) } },
        dismissButton = { TextButton({ removing = false }) { Text(tr(R.string.text_cancel)) } })
}
