package app.linesikeep.android

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
internal fun NextcloudScanner(onResult: (NextcloudLogin) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val rotation = LocalView.current.display?.rotation ?: 0
    val result by rememberUpdatedState(onResult)
    var camera by remember { mutableStateOf<NextcloudCamera?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var degrees by remember { mutableIntStateOf(0) }
    var mirror by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) ready = true else error = R.string.nextcloud_scanner_denied
    }
    fun start() {
        error = 0
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) ready = true
        else permission.launch(Manifest.permission.CAMERA)
    }
    fun stop() {
        camera?.close()
        camera = null
        preview = null
    }
    fun cancel() { stop(); onDismiss() }
    LaunchedEffect(Unit) { start() }
    if (ready && error == 0) DisposableEffect(lifecycle, rotation) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    camera = NextcloudCamera(context.applicationContext, rotation,
                        onFrame = { frame, angle, front -> preview = frame; degrees = angle; mirror = front },
                        onResult = { ready = false; result(it) },
                        onError = { ready = false; error = it },
                    ).also { it.start() }
                }
                Lifecycle.Event.ON_PAUSE -> stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); stop() }
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = ::cancel,
        title = { Text(tr(R.string.nextcloud_scanner_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (error != 0) {
                    Text(tr(error), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error)
                } else {
                    Surface(Modifier.fillMaxWidth().aspectRatio(1f), shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            val frame = preview
                            if (frame == null) CircularProgressIndicator()
                            else Image(frame.asImageBitmap(), null, Modifier.fillMaxSize()
                                .graphicsLayer { scaleX = if (mirror) -1f else 1f }
                                .graphicsLayer { rotationZ = degrees.toFloat() })
                        }
                    }
                    Text(tr(R.string.nextcloud_scanner_hint))
                }
            }
        },
        confirmButton = {
            if (error != 0) TextButton(::start) { Text(tr(R.string.text_try_again)) }
        },
        dismissButton = { TextButton(::cancel) { Text(tr(R.string.text_cancel)) } },
    )
}
