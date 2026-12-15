package app.linesikeep.android

import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

internal sealed interface BackupRequest {
    class Archive(
        val task: FileTask, val password: String, val drafts: Boolean, val selection: JournivSelection?,
    ) : BackupRequest
    class Download(private val target: String, private val revision: String, private val item: BackupItem) : BackupRequest {
        fun forTarget(id: String, version: String) = item.takeIf { target == id && revision == version }
    }
    class Export(val filter: ExportFilter, val format: DiaryFormat) : BackupRequest
}

private const val PICKER_LIFETIME = 10 * 60_000L

/** A late result from another launcher must not consume the active request. */
internal class PendingBackupRequest(
    val token: String, private val workspace: Int, private val owner: String?,
    private var request: BackupRequest?, private val expires: Long,
) {
    fun consume(token: String, workspace: Int, owner: String?, now: Long): BackupRequest? {
        if (token != this.token) return null
        val saved = request
        request = null
        return saved?.takeIf { this.workspace == workspace && this.owner == owner && now < expires }
    }
}

/**
 * App lock removes the whole diary composition while Android's file picker is open.
 * The request lives only in this activity's ViewModel until it returns, expires or the process dies.
 */
internal class BackupPickerState : ViewModel() {
    private var pending by mutableStateOf<PendingBackupRequest?>(null)
    private var timeout: Job? = null

    inner class Picker(private val token: String, private val model: JournalModel) {
        val waiting get() = pending?.token == token

        fun launch(request: BackupRequest, open: () -> Unit): Boolean {
            if (waiting) return false
            timeout?.cancel()
            pending = PendingBackupRequest(token, model.workspaceVersion, model.backupOwner, request,
                SystemClock.elapsedRealtime() + PICKER_LIFETIME)
            timeout = viewModelScope.launch {
                delay(PICKER_LIFETIME)
                pending = null
            }
            return try {
                open()
                true
            } catch (_: RuntimeException) {
                consume()
                false
            }
        }

        fun consume(): BackupRequest? {
            val saved = pending?.takeIf { it.token == token } ?: return null
            pending = null
            timeout?.cancel()
            return saved.consume(token, model.workspaceVersion, model.backupOwner, SystemClock.elapsedRealtime())
                ?.takeUnless { model.busy }
        }
    }
}

@Composable
internal fun rememberBackupPicker(model: JournalModel): BackupPickerState.Picker {
    val state = viewModel<BackupPickerState>()
    // Only the random correlation token is saved. A restored launcher with no request is inert.
    val token = rememberSaveable { UUID.randomUUID().toString() }
    return remember(state, token, model) { state.Picker(token, model) }
}
