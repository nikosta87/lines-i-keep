package app.linesikeep.android

import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.ext.SdkExtensions
import android.widget.photopicker.EmbeddedPhotoPickerFeatureInfo
import android.widget.photopicker.EmbeddedPhotoPickerProviderFactory
import android.widget.photopicker.EmbeddedPhotoPickerSession
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.photopicker.embedded.EmbeddedPhotoPickerView
import androidx.photopicker.embedded.ExperimentalPhotoPickerApi
import kotlinx.coroutines.delay

internal fun supportsEmbeddedPicker(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= 15

@Composable
internal fun DevicePhotoPicker(
    modifier: Modifier,
    selected: List<Uri>,
    maxSelection: Int,
    mimeTypes: List<String>,
    expanded: Boolean,
    onSelected: (List<Uri>) -> Unit,
    onDeselected: (List<Uri>) -> Unit,
    onUnavailable: () -> Unit,
    onSelectionComplete: () -> Unit = {},
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= 15
    ) {
        SystemPickerSurface(modifier, selected, maxSelection, mimeTypes, expanded,
            onSelected, onDeselected, onUnavailable, onSelectionComplete)
    } else {
        LaunchedEffect(Unit) { onUnavailable() }
    }
}

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@RequiresExtension(extension = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, version = 15)
@OptIn(ExperimentalPhotoPickerApi::class)
@Composable
private fun SystemPickerSurface(
    modifier: Modifier,
    selected: List<Uri>,
    maxSelection: Int,
    mimeTypes: List<String>,
    expanded: Boolean,
    onSelected: (List<Uri>) -> Unit,
    onDeselected: (List<Uri>) -> Unit,
    onUnavailable: () -> Unit,
    onSelectionComplete: () -> Unit,
) {
    val grant by rememberUpdatedState(onSelected)
    val revoke by rememberUpdatedState(onDeselected)
    val complete by rememberUpdatedState(onSelectionComplete)
    val unavailable by rememberUpdatedState(onUnavailable)
    val dark = LocalReadingPrefs.current.appearance.useDarkAppearance(isSystemInDarkTheme())
    val context = LocalContext.current.applicationContext
    val provider = remember(context) {
        try {
            EmbeddedPhotoPickerProviderFactory.create(context)
        } catch (_: RuntimeException) {
            // Some system images expose the SDK extension before its picker service is available.
            null
        }
    }
    if (provider == null) {
        LaunchedEffect(Unit) { unavailable() }
        return
    }

    // Seed each newly opened system session from the sheet. Ordinary selections keep its grid and scroll position.
    key(maxSelection, mimeTypes, dark) {
        var session by remember { mutableStateOf<EmbeddedPhotoPickerSession?>(null) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(session, lifecycle) {
            if (session == null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                // A failed system bind can leave the initial open request without a callback.
                delay(15_000)
                unavailable()
            }
        }
        AndroidView(
            modifier = modifier,
            factory = { context ->
                EmbeddedPhotoPickerView(context).apply {
                    addEmbeddedPhotoPickerStateChangeListener(object : EmbeddedPhotoPickerView.EmbeddedPhotoPickerStateChangeListener {
                        override fun onSessionOpened(newSession: EmbeddedPhotoPickerSession) {
                            if (isAttachedToWindow) session = newSession else newSession.close()
                        }

                        override fun onSessionError(throwable: Throwable) {
                            if (isAttachedToWindow) unavailable()
                        }

                        override fun onUriPermissionGranted(uris: List<Uri>) {
                            if (isAttachedToWindow) grant(uris)
                        }

                        override fun onUriPermissionRevoked(uris: List<Uri>) {
                            if (isAttachedToWindow) revoke(uris)
                        }

                        override fun onSelectionComplete() {
                            if (isAttachedToWindow) complete()
                        }
                    })
                    setProvider(provider)
                    setEmbeddedPhotoPickerFeatureInfo(EmbeddedPhotoPickerFeatureInfo.Builder()
                        .setMaxSelectionLimit(maxSelection)
                        .setOrderedSelection(maxSelection > 1)
                        .setMimeTypes(mimeTypes)
                        .setPreSelectedUris(selected)
                        .setThemeNightMode(if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
                        .build())
                }
            },
        )
        LaunchedEffect(session, expanded) {
            session?.notifyPhotoPickerExpanded(expanded)
        }
    }
}
