@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package app.linesikeep.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun CaptureActions(model: JournalModel, enabled: Boolean, compactAudio: Boolean = false) {
    val context = LocalContext.current
    val session = model.editor ?: return
    val folder = File(context.cacheDir, "capture")
    fun file(ext: String): File { folder.mkdirs(); return File.createTempFile("Lines-I-Keep-", ext, folder) }
    fun uri(f: File): Uri = FileProvider.getUriForFile(context, context.packageName + ".capture", f)
    var path by rememberSaveable { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf("") }
    fun attachCapture(f: File) {
        model.viewModelScope.launch {
            var handedOff = false
            try {
                snapshotFlow { model.busy }.first { !it }
                if (model.editor === session) {
                    model.pickCapture(uri(f), f)
                    handedOff = true
                }
            } finally {
                if (!handedOff) f.delete()
            }
        }
    }
    fun finishCapture(ok: Boolean) {
        path?.let { p -> val f = File(p); if (ok) attachCapture(f) else f.delete() }
        path = null
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture(), ::finishCapture)
    val video = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo(), ::finishCapture)
    // Declaring CAMERA for QR scanning also makes it mandatory for delegated capture.
    var pendingCapture by remember(session) { mutableStateOf<String?>(null) }
    val capture = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val extension = pendingCapture ?: return@rememberLauncherForActivityResult
        pendingCapture = null
        if (!allowed) { error = tr(R.string.camera_capture_permission); return@rememberLauncherForActivityResult }
        if (model.editor !== session || !enabled || model.recordingVoice) return@rememberLauncherForActivityResult
        val f = file(extension)
        path = f.path
        try {
            if (extension == ".mp4") video.launch(uri(f)) else camera.launch(uri(f))
        } catch (_: ActivityNotFoundException) {
            finishCapture(false)
            error = tr(R.string.text_no_camera_app_available)
        } catch (_: SecurityException) {
            finishCapture(false)
            error = tr(R.string.camera_capture_permission)
        }
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { model.pickPhotos(listOf(it)) } }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) { error = tr(R.string.text_microphone_permission_required); return@rememberLauncherForActivityResult }
        model.startVoice(session)
    }
    val formats = model.snapshot.mediaFormats
    val documentTypes = formats?.audioMimeTypes() ?: arrayOf("audio/*", "application/ogg")
    val canRecord = formats?.permits("capture.m4a") != false
    if (compactAudio) {
        if (!model.recordingVoice) {
            ToolbarKey(tr(R.string.text_voice_memo), enabled && canRecord, action = { microphone.launch(Manifest.permission.RECORD_AUDIO) }) {
                ToolIcon(R.drawable.ic_search_mic)
            }
        } else {
            ToolbarKey(tr(R.string.text_stop_recording), true, true, { model.finishVoice(keep = true) }) {
                Box(Modifier.size(14.dp).background(MaterialTheme.colorScheme.error, RoundedCornerShape(3.dp)))
            }
            ToolbarKey(tr(R.string.text_discard), true, action = { model.finishVoice(keep = false) }) { Mark(Glyph.Close, size = 20) }
        }
        if (error.isNotBlank()) AlertDialog(onDismissRequest = { error = "" }, text = { Text(error) },
            confirmButton = { TextButton({ error = "" }) { Text(tr(R.string.text_close)) } })
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!model.recordingVoice) {
            TextButton({ files.launch(documentTypes) }, enabled = enabled && documentTypes.isNotEmpty()) { Text(tr(R.string.media_audio_file)) }
            val cameraExtension = if (formats?.permits("photo.jpg") == false && formats.permits("photo.jpeg")) ".jpeg" else ".jpg"
            listOf(tr(R.string.text_camera) to cameraExtension, tr(R.string.text_record_video) to ".mp4").forEach { (label, ext) ->
                TextButton({
                    error = ""
                    pendingCapture = ext
                    capture.launch(Manifest.permission.CAMERA)
                }, enabled = enabled && pendingCapture == null && formats?.permits("capture$ext") != false) { Text(label) }
            }
            TextButton({ microphone.launch(Manifest.permission.RECORD_AUDIO) }, enabled = enabled && canRecord) { Text(tr(R.string.text_voice_memo)) }
        } else {
            Button({ model.finishVoice(keep = true) }) { Text(tr(R.string.text_stop_recording)) }
            TextButton({ model.finishVoice(keep = false) }) { Text(tr(R.string.text_discard)) }
        }
    }
    if (error.isNotBlank()) Text(error)
}
