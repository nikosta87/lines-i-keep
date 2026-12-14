@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.linesikeep.android

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlin.math.roundToInt

// Preserve insertion order across source switches and rotations. Never persist signed media URLs.
private val choicesSaver = listSaver<List<MediaChoice>, String>(
    save = { choices ->
        choices.flatMap { choice ->
            when (choice) {
                is MediaChoice.Device -> listOf("device", choice.uri.toString(), "")
                is MediaChoice.Immich -> listOf(choice.asset.mediaKind, choice.asset.id, choice.asset.title)
            }
        }
    },
    restore = { fields ->
        fields.chunked(3).map { (kind, id, label) ->
            if (kind == "device") MediaChoice.Device(id.toUri())
            else MediaChoice.Immich(ImmichAsset(id, label, null, kind == "image"))
        }
    },
)

@Composable
internal fun JournalMediaPicker(model: JournalModel, session: WritingSession, initialSource: MediaSource,
                                close: () -> Unit, onInserted: () -> Unit) {
    val preferences = LocalContext.current.readingStore()
    val canBrowse = model.server != null && !model.snapshot.cached
    val formats = model.snapshot.mediaFormats
    val deviceSlots = if (formats?.permitsVisualMedia == false) 0 else (10 - session.picks.size).coerceAtLeast(0)
    var immich by rememberSaveable {
        mutableStateOf(canBrowse && when (initialSource) {
            MediaSource.Device -> false
            MediaSource.Immich -> true
            MediaSource.Both -> preferences.getBoolean("mediaSourceImmich", false)
        })
    }
    val viewingImmich = immich && canBrowse
    var choices by rememberSaveable(session.original.draftId, stateSaver = choicesSaver) { mutableStateOf(emptyList<MediaChoice>()) }
    val deviceUris = choices.filterIsInstance<MediaChoice.Device>().map { it.uri }
    val chooseDevice: (List<Uri>) -> Unit = { uris ->
        if (model.operation != Operation.Media && model.editor === session) {
            val current = choices.filterIsInstance<MediaChoice.Device>().mapTo(mutableSetOf()) { it.uri }
            val additions = uris.distinct().filterNot { it in current }.take((deviceSlots - current.size).coerceAtLeast(0))
            choices = choices + additions.map { MediaChoice.Device(it) }
        }
    }
    val systemPicker = rememberVisualMediaPicker(deviceSlots - deviceUris.size, formats, chooseDevice)
    var embedded by remember { mutableStateOf(supportsEmbeddedPicker()) }
    var launchedClassic by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(viewingImmich, embedded, deviceSlots) {
        // On first use, let an account with both sources choose before opening a separate activity.
        val preferredDevice = initialSource == MediaSource.Device || !canBrowse || preferences.contains("mediaSourceImmich")
        if (preferredDevice && !viewingImmich && !embedded && !launchedClassic && deviceSlots > 0) {
            launchedClassic = true
            systemPicker()
        }
    }
    var visited by rememberSaveable { mutableStateOf(false) }
    var initialized by remember(model) { mutableStateOf(false) }
    LaunchedEffect(viewingImmich, model.busy) {
        if (viewingImmich && !initialized && !model.busy) {
            initialized = true
            // A rotation keeps the model's pages. A restored activity in a new process needs fresh URLs.
            if (!visited || model.immichAssets.isEmpty() && model.failure?.operation != Operation.Immich) model.browseImmich()
            visited = true
        }
    }
    val importing = model.operation == Operation.Media
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded),
        confirmValueChange = { it != SheetValue.Hidden || model.operation != Operation.Media })
    val grid = rememberLazyGridState()
    ModalBottomSheet(onDismissRequest = { if (!importing) close() }, sheetState = sheet,
        contentWindowInsets = { WindowInsets(0) }) {
        var visiblePixels by remember { mutableIntStateOf(0) }
        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { coordinates ->
            // The sheet extends below the window while partially expanded. Keep Add above its visible edge.
            visiblePixels = (coordinates.findRootCoordinates().size.height - coordinates.positionInRoot().y.roundToInt())
                .coerceIn(0, coordinates.size.height)
        }) {
            val visibleHeight = if (visiblePixels > 0) with(LocalDensity.current) { visiblePixels.toDp() } else maxHeight / 2
            Column(Modifier.fillMaxWidth().height(visibleHeight).navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = close, enabled = !importing) { Mark(Glyph.Close, description = tr(R.string.text_close)) }
                    if (canBrowse) {
                        ChoicePair(tr(R.string.picker_device), "Immich", viewingImmich,
                            Modifier.weight(1f).padding(end = JournalLayout.RowGap), enabled = !importing) { sourceImmich ->
                            immich = sourceImmich
                            preferences.edit { putBoolean("mediaSourceImmich", sourceImmich) }
                            if (!sourceImmich && !embedded && deviceUris.size < deviceSlots) {
                                launchedClassic = true
                                systemPicker()
                            }
                        }
                    } else Text(tr(R.string.media_photos_and_videos), style = MaterialTheme.typography.titleLarge)
                }
                val attached = remember(session.immichAssets, session.committed) {
                    (session.immichAssets.map { it.id } + session.committed?.photos.orEmpty().mapNotNull { it.immichId }).toSet()
                }
                val effective = choices.filterNot { it is MediaChoice.Immich && it.asset.id in attached }
                fun addSelection() {
                    if (model.busy) return
                    val latest = model.immichAssets.associateBy { it.id }
                    // Native Done may arrive in the same frame as the final URI grant.
                    val selected = choices.mapNotNull { choice ->
                        when (choice) {
                            is MediaChoice.Device -> choice
                            is MediaChoice.Immich -> if (choice.asset.id in attached) null
                                else MediaChoice.Immich(latest[choice.asset.id] ?: choice.asset)
                        }
                    }
                    if (selected.isNotEmpty()) model.insertMediaChoices(session, selected) {
                        if (canBrowse) preferences.edit { putBoolean("mediaSourceImmich", viewingImmich) }
                        onInserted()
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when {
                        importing -> LoadingIndicator(Modifier.align(Alignment.Center))
                        viewingImmich -> ImmichGrid(model, grid, effective, attached, 100 - session.immichAssets.size,
                            onChoice = { asset, checked ->
                                if (model.operation != Operation.Media) {
                                    val without = choices.filterNot { it is MediaChoice.Immich && it.asset.id == asset.id }
                                    val hasRoom = without.count { it is MediaChoice.Immich } + session.immichAssets.size < 100
                                    if (!checked) choices = without
                                    else if (hasRoom) choices = without + MediaChoice.Immich(asset)
                                }
                            })
                        deviceSlots == 0 -> Text(tr(R.string.picker_device_unavailable), Modifier.align(Alignment.Center).padding(16.dp))
                        embedded -> DevicePhotoPicker(modifier = Modifier.fillMaxSize(), selected = deviceUris, maxSelection = deviceSlots,
                            mimeTypes = remember(formats) { buildList {
                                if (formats?.images?.isEmpty() != true) add("image/*")
                                if (formats?.videos?.isEmpty() != true) add("video/*")
                            } }, expanded = sheet.currentValue == SheetValue.Expanded,
                            onSelected = chooseDevice, onDeselected = { uris ->
                                if (model.operation != Operation.Media) choices = choices.filterNot { it is MediaChoice.Device && it.uri in uris }
                            },
                            onUnavailable = { embedded = false }, onSelectionComplete = ::addSelection)
                        else -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            OutlinedButton(systemPicker, enabled = !importing && deviceUris.size < deviceSlots) { Text(tr(R.string.picker_open_device)) }
                            if (deviceUris.isNotEmpty()) TextButton({ choices = choices.filterNot { it is MediaChoice.Device } },
                                enabled = !importing) { Text(tr(R.string.picker_clear_device, deviceUris.size)) }
                        }
                    }
                }
                model.failure?.takeIf { it.operation == Operation.Media }?.let { ErrorPanel(it.message) }
                if (effective.isNotEmpty()) {
                    Button(::addSelection,
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        enabled = !model.busy) {
                        Text(tr(R.string.text_add, effective.size))
                    }
                }
            }
        }
    }
}

@Composable
private fun ImmichGrid(model: JournalModel, grid: androidx.compose.foundation.lazy.grid.LazyGridState,
                       choices: List<MediaChoice>, attached: Set<String>, available: Int,
                       onChoice: (ImmichAsset, Boolean) -> Unit) {
    val assets = model.immichAssets
    val error = model.failure?.takeIf { it.operation == Operation.Immich }
    val orders = remember(choices) { buildMap {
        choices.forEachIndexed { index, choice -> if (choice is MediaChoice.Immich) put(choice.asset.id, index + 1) }
    } }
    val nearEnd by remember(grid, assets.size) {
        derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= assets.size - 6 }
    }
    LaunchedEffect(nearEnd, assets.size, model.immichMore, model.busy, error) {
        if (nearEnd && model.immichMore && !model.busy && error == null) model.browseImmich(restart = false)
    }
    Column(Modifier.fillMaxSize()) {
        if (model.operation == Operation.Immich) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error != null) ErrorPanel(error.message, tr(R.string.text_try_again),
            { model.browseImmich(restart = !model.immichMore) }, !model.busy)
        if (assets.isEmpty() && !model.busy && error == null && !model.immichMore) {
            Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                Text(tr(if (model.immichStatus?.connected == false) R.string.text_connect_immich_in_journiv_settings_first else R.string.text_no_photos_found_in_immich))
            }
        } else {
            LazyVerticalGrid(GridCells.Adaptive(104.dp), state = grid, modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(assets, key = ImmichAsset::id) { asset ->
                    val order = orders[asset.id]
                    val included = asset.id in attached
                    val label = if (asset.photo) asset.title else tr(R.string.immich_video_label, asset.title)
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).toggleable(order != null || included,
                        enabled = !included && model.operation != Operation.Media && (order != null || orders.size < available),
                        role = Role.Checkbox, onValueChange = { onChoice(asset, it) }).semantics {
                            contentDescription = label
                            if (included) stateDescription = tr(R.string.picker_already_added)
                            if (order != null) stateDescription = tr(R.string.picker_selection_position, order)
                        }) {
                        PhotoImage(model, asset.thumbnail, null, null, asset.title, Modifier.fillMaxSize().clearAndSetSemantics {}, allowOriginal = false)
                        if (!asset.photo) {
                            Box(Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color.Black.copy(alpha = .64f), CircleShape).size(24.dp),
                                contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ic_media_play), null, Modifier.size(17.dp), tint = Color.White)
                            }
                        }
                        if (order != null || included) {
                            val colors = MaterialTheme.colorScheme
                            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).background(
                                if (included) colors.surfaceContainerHigh else colors.primary, CircleShape)
                                .sizeIn(minWidth = 26.dp, minHeight = 26.dp).padding(horizontal = 5.dp).clearAndSetSemantics {},
                                contentAlignment = Alignment.Center) {
                                if (included) Mark(Glyph.Check, size = 16, color = colors.onSurface)
                                else Text(order.toString(), color = colors.onPrimary, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}
