package app.linesikeep.android

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.text.TextRange

internal data class EditorFrame(
    val document: RichDocument,
    val selection: TextRange,
    val typingStyle: DeltaRun?,
    val typingAt: Int,
    val prompt: Prompt?,
    val removals: List<JournalPhoto>,
    val picks: List<PickedPhoto>,
    val immichAssets: List<ImmichAsset>,
) {
    val weight: Long = document.runs.sumOf {
        32L + it.text.length + (it.attrs?.length ?: 0) + (it.embed?.length ?: 0)
    }
}

/** History is per writing session. Large entries retain fewer snapshots. */
internal class EditorHistory(private val files: PhotoUndoFiles) {
    private val past = mutableStateListOf<EditorFrame>()
    private val future = mutableStateListOf<EditorFrame>()
    private var lastTypedAt = -1
    private var lastTypedTime = 0L
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun target(redo: Boolean): EditorFrame? = (if (redo) future else past).lastOrNull()

    private fun releaseExpiredFiles() = files.releaseExpired {
        (past.asSequence() + future.asSequence()).flatMap { it.picks.asSequence() }.map { it.id }.toSet()
    }

    fun record(frame: EditorFrame, nextTypingCaret: Int? = null) {
        val now = android.os.SystemClock.uptimeMillis()
        val consecutive = nextTypingCaret != null && frame.selection.collapsed && frame.selection.start == lastTypedAt &&
            now - lastTypedTime < 800 && past.isNotEmpty()
        if (!consecutive) push(past, frame)
        future.clear()
        releaseExpiredFiles()
        lastTypedAt = nextTypingCaret ?: -1
        lastTypedTime = now
    }

    fun undo(current: EditorFrame): EditorFrame? = move(past, future, current)
    fun redo(current: EditorFrame): EditorFrame? = move(future, past, current)

    private fun move(from: MutableList<EditorFrame>, to: MutableList<EditorFrame>, current: EditorFrame): EditorFrame? {
        lastTypedAt = -1
        if (from.isEmpty()) return null
        push(to, current)
        return from.removeAt(from.lastIndex)
    }

    private fun push(list: MutableList<EditorFrame>, frame: EditorFrame) {
        list.add(frame)
        var weight = list.sumOf { it.weight }
        while (list.size > 100 || (weight > 1_000_000 && list.size > 1)) weight -= list.removeAt(0).weight
    }

    fun clear() {
        past.clear()
        future.clear()
        releaseExpiredFiles()
        lastTypedAt = -1
    }
}
