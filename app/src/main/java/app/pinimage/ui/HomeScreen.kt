package app.pinimage.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.pinimage.R
import app.pinimage.data.Group
import app.pinimage.data.LibraryMetadataStore
import app.pinimage.float.MediaKind
import app.pinimage.float.Pins
import app.pinimage.update.Release
import app.pinimage.update.UpdateState
import app.pinimage.util.rememberThumbnail

class HomeActions(
    val allowOverlay: () -> Unit,
    val toggleCapture: () -> Unit,
    val setPinsShown: (Boolean) -> Unit,
    val addImage: () -> Unit,
    val addFile: () -> Unit,
    val toggle: (String) -> Unit,
    val remove: (Set<String>) -> Unit,
    val pin: (List<String>) -> Unit,
    val showGroup: (String?) -> Unit,
    val createGroup: (String) -> String,
    val renameGroup: (String, String) -> Unit,
    val deleteGroup: (String) -> Unit,
    val moveTo: (Set<String>, String?) -> Unit,
    val update: (Release) -> Unit,
    val retryUpdate: () -> Unit,
)

@Composable
fun HomeScreen(
    library: List<String>,
    groups: List<Group>,
    group: Group?,
    pins: Pins,
    hasPins: Boolean,
    metadata: LibraryMetadataStore,
    canOverlay: Boolean,
    captureOn: Boolean,
    update: UpdateState,
    actions: HomeActions,
) {
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var removing by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var moving by remember { mutableStateOf(false) }
    var names by remember { mutableIntStateOf(0) }
    val items = remember(library, group) {
        val members = group?.uris?.toSet()
        if (members == null) library else library.filter { it in members }
    }
    val grid = rememberLazyGridState()

    LaunchedEffect(items) { selected = selected.intersect(items.toSet()) }
    // The grid holds on to what it shows, so new files would arrive above it, out of sight.
    val newest = items.firstOrNull()
    LaunchedEffect(newest, group?.id) { grid.scrollToItem(0) }
    BackHandler(selected.isNotEmpty()) { selected = emptySet() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = maxWidth < 480.dp
        val side = if (narrow) 16.dp else 24.dp
        Column(Modifier.fillMaxSize()) {
            if (selected.isEmpty()) {
                ScreenHeader(stringResource(R.string.tab_home), Modifier.padding(horizontal = side)) {
                    UpdateAction(update, narrow, actions.update)
                    if (hasPins) {
                        val shown = pins.shown.isNotEmpty()
                        IconAction(
                            if (shown) R.drawable.ic_eye_off else R.drawable.ic_eye,
                            stringResource(if (shown) R.string.hide_pins else R.string.show_pins),
                            onClick = { actions.setPinsShown(!shown) },
                        )
                    }
                    IconAction(R.drawable.ic_capture, stringResource(R.string.capture_button), actions.toggleCapture, on = captureOn)
                    IconAction(R.drawable.ic_file, stringResource(R.string.add_file), actions.addFile)
                    Spacer(Modifier.size(4.dp))
                    MainAction(R.drawable.ic_plus, stringResource(R.string.add_image), actions.addImage, showLabel = !narrow)
                }
            } else {
                ScreenHeader(if (narrow) "${selected.size}" else stringResource(R.string.selected_count, selected.size), Modifier.padding(horizontal = side)) {
                    IconAction(R.drawable.ic_pin, stringResource(R.string.pin), { actions.pin(items.filter { it in selected }); selected = emptySet() })
                    IconAction(R.drawable.ic_group, stringResource(R.string.move_to_group), { moving = true })
                    IconAction(R.drawable.ic_rename, stringResource(R.string.rename), { renaming = selected.first() }, enabled = selected.size == 1)
                    IconAction(R.drawable.ic_trash, stringResource(R.string.remove), { removing = true })
                    IconAction(R.drawable.ic_close, stringResource(R.string.cancel), { selected = emptySet() })
                }
            }
            if (!canOverlay) Notice(stringResource(R.string.allow_overlay), stringResource(R.string.allow), side, actions.allowOverlay)
            // A failed check on its own stays in the settings: nothing was lost by it.
            if (update is UpdateState.Failed && update.release != null) {
                Notice(stringResource(update.problem.message), stringResource(R.string.retry), side, actions.retryUpdate)
            }
            if (library.isNotEmpty() || groups.isNotEmpty()) GroupRow(groups, group, side, actions)
            if (items.isEmpty()) {
                EmptyState(R.drawable.ic_image, stringResource(R.string.library_empty), Modifier.fillMaxSize().padding(bottom = 60.dp))
            } else {
                LazyVerticalGrid(
                    state = grid,
                    columns = GridCells.Adaptive(if (narrow) 100.dp else 168.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (narrow) 10.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(if (narrow) 10.dp else 16.dp),
                    contentPadding = PaddingValues(start = side, end = side, top = 4.dp, bottom = 24.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(items, key = { it }) { uri ->
                        LibraryItem(
                            uri = uri,
                            name = remember(uri, names) { metadata.displayName(uri) },
                            kind = rememberKind(uri, metadata),
                            pinned = uri in pins.shown,
                            selected = if (selected.isEmpty()) null else uri in selected,
                            onClick = {
                                if (selected.isEmpty()) actions.toggle(uri)
                                else selected = if (uri in selected) selected - uri else selected + uri
                            },
                            onLongClick = { selected = selected + uri },
                        )
                    }
                }
            }
        }
    }

    if (removing) {
        ConfirmDialog(
            title = if (selected.size == 1) stringResource(R.string.remove_one_title) else stringResource(R.string.remove_many_title, selected.size),
            confirm = stringResource(R.string.remove),
            danger = true,
            onConfirm = { actions.remove(selected); selected = emptySet(); removing = false },
            onDismiss = { removing = false },
        ) { Text(stringResource(R.string.remove_message), style = MaterialTheme.typography.bodyMedium) }
    }
    renaming?.let { uri ->
        NameDialog(
            title = stringResource(R.string.rename),
            start = metadata.displayName(uri),
            onDone = { metadata.rename(uri, it); names++; renaming = null; selected = emptySet() },
            onDismiss = { renaming = null },
        )
    }
    if (moving) {
        MoveDialog(
            groups = groups,
            current = groups.firstOrNull { it.uris.containsAll(selected) }?.id,
            onMove = { target, newName ->
                actions.moveTo(selected, newName?.let(actions.createGroup) ?: target)
                moving = false
                selected = emptySet()
            },
            onDismiss = { moving = false },
        )
    }
}

@Composable
private fun Notice(text: String, action: String, side: Dp, onAction: () -> Unit) {
    Card(Modifier.padding(horizontal = side).padding(bottom = 12.dp), PaddingValues(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(end = 12.dp))
            SideAction(action, onAction)
        }
    }
}

@Composable
private fun UpdateAction(state: UpdateState, narrow: Boolean, onUpdate: (Release) -> Unit) {
    when (state) {
        is UpdateState.Available ->
            if (narrow) IconAction(R.drawable.ic_update, stringResource(R.string.update_to, state.release.version), { onUpdate(state.release) }, tint = MaterialTheme.colorScheme.primary)
            else SideAction(stringResource(R.string.update_to, state.release.version), { onUpdate(state.release) }, R.drawable.ic_update)
        is UpdateState.Downloading -> Text(
            stringResource(R.string.percent_value, (state.progress * 100).toInt()),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        else -> Unit
    }
}

@Composable
private fun rememberKind(uri: String, metadata: LibraryMetadataStore): MediaKind {
    val context = LocalContext.current
    return remember(uri) {
        val parsed = android.net.Uri.parse(uri)
        metadata.mediaKind(uri) ?: when {
            app.pinimage.util.PersistentImageStore.isPdf(context, parsed) -> MediaKind.Pdf
            app.pinimage.util.PersistentImageStore.isEpub(context, parsed) -> MediaKind.Epub
            else -> MediaKind.Image
        }
    }
}

/** [selected] is null while nothing is being selected. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryItem(
    uri: String,
    name: String,
    kind: MediaKind,
    pinned: Boolean,
    selected: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val picture by rememberThumbnail(uri, kind)
    val shape = MaterialTheme.shapes.small
    val haptics = LocalHapticFeedback.current
    val marked = selected == true || (selected == null && pinned)
    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(if (marked) 2.dp else 1.dp, if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
                .semantics { contentDescription = name; this.selected = marked }
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            val image = picture
            if (image != null) {
                Image(
                    image.asImageBitmap(),
                    contentDescription = null,
                    contentScale = if (kind == MediaKind.Image) ContentScale.Crop else ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(if (marked) 2.dp else 1.dp),
                )
            } else if (kind != MediaKind.Image) {
                Icon(
                    painterResource(if (kind == MediaKind.Pdf) R.drawable.ic_file else R.drawable.ic_book),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(32.dp),
                )
            }
            if (kind != MediaKind.Image) {
                Text(
                    if (kind == MediaKind.Pdf) "PDF" else "EPUB",
                    style = MaterialTheme.typography.labelSmall,
                    color = colorResource(R.color.icon),
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            when {
                selected != null -> Mark(if (selected) R.drawable.ic_check else null, Modifier.align(Alignment.TopEnd))
                pinned -> Mark(R.drawable.ic_pin, Modifier.align(Alignment.TopEnd))
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp).height(18.dp),
        )
    }
}

@Composable
private fun Mark(icon: Int?, modifier: Modifier) {
    Box(
        modifier = modifier
            .padding(8.dp)
            .size(24.dp)
            .background(if (icon == null) Color.Black.copy(alpha = 0.25f) else MaterialTheme.colorScheme.primary, CircleShape)
            .border(1.5.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(15.dp))
    }
}
