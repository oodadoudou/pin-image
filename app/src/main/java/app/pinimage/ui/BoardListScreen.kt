package app.pinimage.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.pinimage.R
import app.pinimage.board.Board
import app.pinimage.board.BoardBackground
import app.pinimage.board.contentBounds
import app.pinimage.float.MediaKind
import app.pinimage.util.rememberThumbnail

@Composable
fun BoardListScreen(boards: List<Board>, onCreate: () -> Unit, onOpen: (Board) -> Unit, onDelete: (Board) -> Unit) {
    var deleting by remember { mutableStateOf<Board?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = maxWidth < 480.dp
        val side = if (narrow) 16.dp else 24.dp
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(stringResource(R.string.tab_board), Modifier.padding(horizontal = side)) {
                MainAction(R.drawable.ic_plus, stringResource(R.string.new_board), onCreate, showLabel = !narrow)
            }
            if (boards.isEmpty()) {
                EmptyState(R.drawable.ic_board, stringResource(R.string.boards_empty), Modifier.fillMaxSize().padding(bottom = 60.dp))
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (narrow) 130.dp else 220.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (narrow) 12.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(if (narrow) 12.dp else 16.dp),
                    contentPadding = PaddingValues(start = side, end = side, top = 4.dp, bottom = 24.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(boards, key = { it.id }) { board -> BoardCard(board, { onOpen(board) }, { deleting = board }) }
                }
            }
        }
    }
    deleting?.let { board ->
        ConfirmDialog(
            title = stringResource(R.string.delete_board_title, board.title()),
            confirm = stringResource(R.string.delete),
            danger = true,
            onConfirm = { onDelete(board); deleting = null },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun Board.title(): String = if (name == "New Board") stringResource(R.string.new_board) else name

@Composable
private fun BoardCard(board: Board, onOpen: () -> Unit, onDelete: () -> Unit) {
    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            BoardPreview(board, Modifier.aspectRatio(1.25f))
            Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(board.title(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        pluralStringResource(R.plurals.board_image_count, board.objects.size, board.objects.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconAction(R.drawable.ic_trash, stringResource(R.string.delete), onDelete, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun BoardPreview(board: Board, modifier: Modifier = Modifier) {
    val previewObjects = board.objects.sortedBy { it.zIndex }.takeLast(12)
    val images = previewObjects.associate { it.id to rememberThumbnail(it.imageUri, MediaKind.Image).value?.asImageBitmap() }
    Canvas(modifier = modifier.fillMaxWidth()) {
        val bounds = board.contentBounds()
        val scale = minOf(size.width / bounds.width, size.height / bounds.height)
        val originX = (size.width - bounds.width * scale) / 2f - bounds.left * scale
        val originY = (size.height - bounds.height * scale) / 2f - bounds.top * scale
        when (board.background) {
            BoardBackground.White -> drawRect(Color.White)
            BoardBackground.Black -> drawRect(Color.Black)
            BoardBackground.Transparent -> {
                drawRect(Color(0xFFE7E7E7))
                val cell = 12.dp.toPx()
                var y = 0f
                var row = 0
                while (y < size.height) {
                    var x = 0f
                    var col = 0
                    while (x < size.width) {
                        if ((row + col) % 2 == 0) {
                            drawRect(
                                Color.White,
                                topLeft = Offset(x, y),
                                size = androidx.compose.ui.geometry.Size(cell, cell),
                            )
                        }
                        x += cell
                        col++
                    }
                    y += cell
                    row++
                }
            }
        }
        previewObjects.forEach { obj ->
            val image = images[obj.id] ?: return@forEach
            val w = (obj.width * scale).toInt().coerceAtLeast(1)
            val h = (obj.height * scale).toInt().coerceAtLeast(1)
            val centerX = originX + (obj.x + obj.width / 2f) * scale
            val centerY = originY + (obj.y + obj.height / 2f) * scale
            withTransform({
                translate(centerX, centerY)
                rotate(obj.rotation, pivot = Offset.Zero)
                scale(if (obj.flipH) -1f else 1f, if (obj.flipV) -1f else 1f, pivot = Offset.Zero)
            }) {
                drawImage(image = image, dstOffset = IntOffset(-w / 2, -h / 2), dstSize = IntSize(w, h))
            }
        }
    }
}
