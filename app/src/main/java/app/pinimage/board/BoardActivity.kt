package app.pinimage.board

import androidx.activity.ComponentActivity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.text.TextUtils
import android.util.TypedValue
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.pinimage.float.FloatController
import app.pinimage.util.BitmapLoader
import app.pinimage.util.saveBitmapToGallery
import app.pinimage.R
import app.pinimage.ui.kit.GroupGap
import app.pinimage.ui.kit.IconControl
import app.pinimage.ui.kit.WrapRow
import app.pinimage.ui.kit.askBeforeLosing
import app.pinimage.ui.kit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max

class BoardActivity : ComponentActivity() {

    private lateinit var boardView: BoardCanvas
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var board: Board = Board(id = UUID.randomUUID().toString(), name = "New Board", createdAt = System.currentTimeMillis())
    private var selectedId: String? = null
    private var originalBoard: Board? = null
    private var discardRequested = false
    private val undoHistory = ArrayDeque<Board>()
    private lateinit var undoButton: IconControl
    private lateinit var freeTransformButton: IconControl
    private lateinit var boardTools: View
    private lateinit var objectTools: View
    private var backgroundDots: Map<BoardBackground, BackgroundDot> = emptyMap()
    private var freeTransformEnabled = false

    private val editObject = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        val id = data.getStringExtra(app.pinimage.edit.EditActivity.EXTRA_ITEM_ID) ?: return@registerForActivityResult
        val uri = data.getStringExtra(app.pinimage.edit.EditActivity.EXTRA_RESULT_URI) ?: return@registerForActivityResult
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { BitmapLoader.load(this@BoardActivity, uri) }
            if (bmp != null) recordUndoState()
            board = board.copy(objects = board.objects.map { obj ->
                if (obj.id != id || bmp == null || bmp.width == 0) obj else {
                    val centerY = obj.y + obj.height / 2f
                    val newHeight = obj.width * bmp.height.toFloat() / bmp.width
                    obj.copy(imageUri = uri, y = centerY - newHeight / 2f, height = newHeight)
                }
            })
            boardView.setBoard(board)
        }
    }

    private val pickImages = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        uris.forEach { uri ->
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {}
            scope.launch {
                val stored = app.pinimage.util.PersistentImageStore.ensurePersistent(this@BoardActivity, uri.toString())
                val bmp = withContext(Dispatchers.IO) { BitmapLoader.load(this@BoardActivity, stored) }
                if (bmp != null) {
                    recordUndoState()
                    val maxW = board.canvasWidth * 0.4f
                    val scale = if (bmp.width > maxW) maxW / bmp.width else 1f
                    val w = bmp.width * scale
                    val h = bmp.height * scale
                    val obj = BoardObject(
                        id = UUID.randomUUID().toString(),
                        imageUri = stored,
                        x = (board.canvasWidth - w) / 2f + (kotlin.random.Random.nextInt(-50, 50)),
                        y = (board.canvasHeight - h) / 2f + (kotlin.random.Random.nextInt(-50, 50)),
                        width = w,
                        height = h,
                        zIndex = board.objects.size,
                    )
                    board = board.copy(objects = board.objects + obj)
                    boardView.setBoard(board)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (application as app.pinimage.PinImageApp).container.updater.workOpened()
        val boardId = savedInstanceState?.getString(EXTRA_BOARD_ID) ?: intent.getStringExtra(EXTRA_BOARD_ID)
        if (boardId != null) {
            val restored = (application as app.pinimage.PinImageApp).container.boards.get(boardId)
            if (restored != null) {
                board = restored
                originalBoard = restored
            }
        }

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        boardView = BoardCanvas(this).apply {
            setBoard(board)
            onSelect = { selected ->
                selectedId = selected?.id
                updateToolbarState()
            }
            onBoardChanged = { updated -> board = updated }
            onTransformStarted = { recordUndoState() }
        }
        root.addView(titleBar(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(boardView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(toolArea(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        updateToolbarState()
        setContentView(root)
    }

    private fun titleBar() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(6))
        undoButton = IconControl(context, R.drawable.ic_undo, R.string.undo) { undo() }
        addView(IconControl(context, R.drawable.ic_close, R.string.discard) { askDiscard() })
        addView(undoButton)
        addView(TextView(context).apply {
            text = if (board.name == "New Board") getString(R.string.new_board) else board.name
            setTextColor(getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.create(Typeface.DEFAULT, 600, false)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(IconControl(context, R.drawable.ic_export, R.string.export_png) { saveBoard() })
        addView(IconControl(context, R.drawable.ic_pin, R.string.pin) { pinBoard() })
        addView(IconControl(context, R.drawable.ic_check, R.string.done) { finishBoard() })
        addView(GroupGap(context, 4))
        addView(IconControl(context, R.drawable.ic_plus, R.string.add_image, filled = true) { launchImagePicker() })
    }

    /** Both rows keep their place, so choosing a picture never moves the board. */
    private fun toolArea() = FrameLayout(this).apply {
        setPadding(dp(8), dp(6), dp(8), dp(6))
        boardTools = WrapRow(context, centered = true).apply {
            BoardBackground.entries.forEach { choice ->
                val dot = BackgroundDot(context, choice) { setBackground(choice) }
                backgroundDots = backgroundDots + (choice to dot)
                addView(dot)
            }
            addView(GroupGap(context))
            addView(IconControl(context, R.drawable.ic_fit, R.string.fit_canvas) { fitCanvasToContent() })
        }
        objectTools = WrapRow(context, centered = true).apply {
            fun tool(icon: Int, label: Int, action: () -> Unit) = addView(IconControl(context, icon, label, action = action))
            tool(R.drawable.ic_crop, R.string.edit_image) { cropSelected() }
            freeTransformButton = IconControl(context, R.drawable.ic_free, R.string.free_transform) {
                freeTransformEnabled = !freeTransformEnabled
                boardView.setFreeTransformEnabled(freeTransformEnabled)
                freeTransformButton.paint(freeTransformEnabled)
            }
            addView(freeTransformButton)
            tool(R.drawable.ic_rotate_left, R.string.rotate_left) { modifySelected { it.copy(rotation = it.rotation - 90f) } }
            tool(R.drawable.ic_rotate_right, R.string.rotate_right) { modifySelected { it.copy(rotation = it.rotation + 90f) } }
            tool(R.drawable.ic_flip_h, R.string.flip_horizontal) { modifySelected { it.copy(flipH = !it.flipH) } }
            tool(R.drawable.ic_flip_v, R.string.flip_vertical) { modifySelected { it.copy(flipV = !it.flipV) } }
            addView(GroupGap(context))
            tool(R.drawable.ic_forward, R.string.forward) { reorderSelected(+1) }
            tool(R.drawable.ic_backward, R.string.backward) { reorderSelected(-1) }
            tool(R.drawable.ic_copy, R.string.duplicate) { duplicateSelected() }
            tool(R.drawable.ic_trash, R.string.delete) { deleteSelected() }
        }
        listOf(boardTools, objectTools).forEach {
            addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_BOARD_ID, board.id)
    }

    override fun onPause() {
        super.onPause()
        if (!discardRequested) keepBoard()
    }

    override fun onDestroy() {
        (application as app.pinimage.PinImageApp).container.updater.workClosed()
        scope.cancel()
        super.onDestroy()
    }

    /** A board that was opened and left untouched is not worth a place in the list. */
    private fun keepBoard() {
        val untouched = originalBoard == null && board.objects.isEmpty() && undoHistory.isEmpty()
        if (!untouched) (application as app.pinimage.PinImageApp).container.boards.upsert(board)
    }

    private fun launchImagePicker() {
        pickImages.launch(
            androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    private fun finishBoard() {
        keepBoard()
        finish()
    }

    private fun askDiscard() {
        val changed = if (originalBoard == null) board.objects.isNotEmpty() else board != originalBoard
        if (changed) askBeforeLosing(R.string.discard_title, R.string.keep_editing, R.string.discard) { discardBoard() } else discardBoard()
    }

    private fun discardBoard() {
        discardRequested = true
        val repository = (application as app.pinimage.PinImageApp).container.boards
        originalBoard?.let(repository::upsert) ?: repository.delete(board.id)
        finish()
    }

    private fun updateToolbarState() {
        undoButton.isEnabled = undoHistory.isNotEmpty()
        objectTools.visibility = if (selectedId == null) View.INVISIBLE else View.VISIBLE
        boardTools.visibility = if (selectedId == null) View.VISIBLE else View.INVISIBLE
        backgroundDots.forEach { (choice, dot) -> dot.choose(choice == board.background) }
    }

    private fun recordUndoState() {
        if (undoHistory.lastOrNull() == board) return
        undoHistory.addLast(board)
        while (undoHistory.size > MAX_UNDO_STEPS) undoHistory.removeFirst()
        updateToolbarState()
    }

    private fun undo() {
        var previous: Board? = null
        while (undoHistory.isNotEmpty() && previous == null) {
            undoHistory.removeLast().takeIf { it != board }?.let { previous = it }
        }
        previous?.let {
            board = it
            if (selectedId != null && board.objects.none { obj -> obj.id == selectedId }) selectedId = null
            boardView.setBoard(board)
        }
        updateToolbarState()
    }

    private fun modifySelected(transform: (BoardObject) -> BoardObject) {
        val id = selectedId ?: return
        recordUndoState()
        board = board.copy(objects = board.objects.map { if (it.id == id) transform(it) else it })
        boardView.setBoard(board)
    }

    private fun duplicateSelected() {
        val obj = board.objects.firstOrNull { it.id == selectedId } ?: return
        recordUndoState()
        val copy = obj.copy(
            id = UUID.randomUUID().toString(),
            x = obj.x + 24f,
            y = obj.y + 24f,
            zIndex = board.objects.size,
        )
        board = board.copy(objects = board.objects + copy)
        boardView.setBoard(board)
    }

    private fun deleteSelected() {
        val id = selectedId ?: return
        recordUndoState()
        board = board.copy(objects = board.objects.filterNot { it.id == id })
        selectedId = null
        boardView.setBoard(board)
        updateToolbarState()
    }

    private fun cropSelected() {
        val obj = board.objects.firstOrNull { it.id == selectedId } ?: return
        editObject.launch(
            Intent(this, app.pinimage.edit.EditActivity::class.java)
                .putExtra(app.pinimage.edit.EditActivity.EXTRA_URI, obj.imageUri)
                .putExtra(app.pinimage.edit.EditActivity.EXTRA_ITEM_ID, obj.id),
        )
    }

    private fun reorderSelected(delta: Int) {
        val list = board.objects.sortedBy { it.zIndex }.toMutableList()
        val idx = list.indexOfFirst { it.id == selectedId }
        if (idx < 0) return
        val swap = (idx + delta).coerceIn(0, list.size - 1)
        if (swap == idx) return
        recordUndoState()
        val a = list[idx]
        val b = list[swap]
        list[idx] = b.copy(zIndex = a.zIndex)
        list[swap] = a.copy(zIndex = b.zIndex)
        board = board.copy(objects = list)
        boardView.setBoard(board)
    }

    private fun setBackground(bg: BoardBackground) {
        if (board.background == bg) return
        recordUndoState()
        board = board.copy(background = bg)
        boardView.setBoard(board)
        updateToolbarState()
    }

    private fun fitCanvasToContent() {
        if (board.objects.isEmpty()) return
        recordUndoState()
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        board.objects.forEach { obj ->
            val rect = RectF(obj.x, obj.y, obj.x + obj.width, obj.y + obj.height)
            if (obj.rotation % 360f != 0f) {
                Matrix().apply {
                    postRotate(obj.rotation, rect.centerX(), rect.centerY())
                    mapRect(rect)
                }
            }
            minX = minOf(minX, rect.left)
            minY = minOf(minY, rect.top)
            maxX = maxOf(maxX, rect.right)
            maxY = maxOf(maxY, rect.bottom)
        }
        val shiftX = -minX; val shiftY = -minY
        board = board.copy(
            canvasWidth = ceil(maxX - minX).toInt().coerceAtLeast(1),
            canvasHeight = ceil(maxY - minY).toInt().coerceAtLeast(1),
            objects = board.objects.map { it.copy(x = it.x + shiftX, y = it.y + shiftY) },
        )
        boardView.setBoard(board)
    }

    private suspend fun renderBoard(): Bitmap {
        // The editor intentionally allows objects outside the original canvas. Include the full
        // visible union when exporting or pinning so those objects are never silently cropped.
        val bounds = board.contentBounds()
        val renderScale = minOf(1f, MAX_RENDER_DIMENSION / max(bounds.width, bounds.height))
        val outputWidth = ceil(bounds.width * renderScale).toInt().coerceAtLeast(1)
        val outputHeight = ceil(bounds.height * renderScale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        when (board.background) {
            BoardBackground.White -> canvas.drawColor(Color.WHITE)
            BoardBackground.Black -> canvas.drawColor(Color.BLACK)
            BoardBackground.Transparent -> canvas.drawColor(Color.TRANSPARENT)
        }
        canvas.scale(renderScale, renderScale)
        canvas.translate(-bounds.left, -bounds.top)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        board.objects.sortedBy { it.zIndex }.forEach { obj ->
            val src = withContext(Dispatchers.IO) { BitmapLoader.load(this@BoardActivity, obj.imageUri) } ?: return@forEach
            val save = canvas.save()
            canvas.translate(obj.x + obj.width / 2f, obj.y + obj.height / 2f)
            canvas.rotate(obj.rotation)
            canvas.scale(if (obj.flipH) -1f else 1f, if (obj.flipV) -1f else 1f)
            val rect = RectF(-obj.width / 2f, -obj.height / 2f, obj.width / 2f, obj.height / 2f)
            canvas.drawBitmap(src, null, rect, paint)
            canvas.restoreToCount(save)
        }
        return bmp
    }

    private fun saveBoard() {
        scope.launch {
            val bmp = renderBoard()
            val saved = saveBitmapToGallery(this@BoardActivity, bmp, "board_${System.currentTimeMillis()}", Bitmap.CompressFormat.PNG) != null
            Toast.makeText(this@BoardActivity, if (saved) R.string.exported else R.string.export_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun pinBoard() {
        scope.launch {
            val bmp = renderBoard()
            val file = app.pinimage.util.PersistentImageStore.createFile(this@BoardActivity, "board")
            withContext(Dispatchers.IO) {
                FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            FloatController.pin(Uri.fromFile(file).toString())
            finish()
        }
    }

    companion object {
        const val EXTRA_BOARD_ID = "extra_board_id"
        private const val MAX_UNDO_STEPS = 50
        private const val MAX_RENDER_DIMENSION = 4096f
    }
}
