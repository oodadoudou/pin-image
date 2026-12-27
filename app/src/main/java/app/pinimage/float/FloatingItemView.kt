package app.pinimage.float

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.LruCache
import android.os.SystemClock
import android.view.GestureDetector
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import app.pinimage.R
import app.pinimage.util.BitmapLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil

@SuppressLint("ViewConstructor")
class FloatingItemView(
    context: Context,
    initialItem: FloatingItem,
    private val scope: CoroutineScope,
    val callbacks: Callbacks,
    private val restoreContentTransform: Boolean = false,
) : FrameLayout(context) {

    private var item: FloatingItem = initialItem

    interface Callbacks {
        fun onItemUpdated(view: FloatingItemView, newItem: FloatingItem)
        fun onClose(view: FloatingItemView)
        fun onEdit(view: FloatingItemView)
        fun onReplace(view: FloatingItemView)
        fun onDuplicate(view: FloatingItemView)
        fun onHide(view: FloatingItemView)
        fun onSave(view: FloatingItemView)
        fun onBringToFront(view: FloatingItemView)
        fun onSendToBack(view: FloatingItemView)
        fun onRequestEditMode(view: FloatingItemView)
        fun onToolbarShown(view: FloatingItemView)
        fun onExitEditMode()
    }

    enum class EditMode { View, FrameEdit }

    var editMode: EditMode = EditMode.View
        private set

    private var onTapOutside: (() -> Unit)? = null

    fun setOnTapOutsideListener(listener: (() -> Unit)?) {
        onTapOutside = listener
    }

    private val contentMatrix = Matrix()
    private var contentRotation = item.content.rotation

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val pdfPagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val pdfShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x24000000 }
    private val pdfCounterBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val pdfCounterTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12f.dp
        textAlign = Paint.Align.CENTER
    }
    private val bitmapRect = RectF()
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent)
        style = Paint.Style.STROKE
        strokeWidth = 2f.dp
    }
    private val pinBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.accent)
        style = Paint.Style.FILL
    }
    private val handleRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GRAY
        textSize = 14f.dp
        textAlign = Paint.Align.CENTER
    }

    private var bitmap: Bitmap? = null
    private var loaded = false
    private var epubBook: EpubBook? = null
    private var epubWebView: WebView? = null
    private var epubSaveJob: Job? = null
    private var pdfSource: PdfPageSource? = null
    private val pdfPageCache = object : LruCache<String, Bitmap>(PDF_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val pendingPdfPages = mutableSetOf<String>()
    private val pdfRenderJobs = mutableMapOf<String, Job>()
    private val pdfPageRects = mutableListOf<RectF>()
    private var pdfDocumentWidth = 1f
    private var pdfCurrentPage = 1
    private var loadJob: Job? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private val handleRadius = 7f.dp
    private val handleReach = 35f.dp
    private val edgePadding = 10f.dp

    private var downRawX = 0f
    private var downRawY = 0f
    private var downFrameX = 0
    private var downFrameY = 0
    private var downFrameW = 0
    private var downFrameH = 0
    private var downContentMatrixValues = FloatArray(9)

    private var mode = TouchMode.Idle
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var lastSpan = 0f
    private var lastFocusX = 0f
    private var lastFocusY = 0f
    private var resizeEdge = 0

    private var toolbar: FloatingToolbar? = null
    private var handle: PassThroughHandle? = null
    private val shadow = PinShadow(context, this)
    private val cardPath = Path()

    /** How far the white edge reaches into the frame; the picture keeps clear of it. */
    val band: Int get() = bandOf(item.display.borderStyle)

    private fun bandOf(style: PinBorderStyle): Int = if (style == PinBorderStyle.Card) CARD_BAND_DP.dp.toInt() else 0

    private val cornerRadius: Float get() = if (item.display.borderStyle.floats) CORNER_DP.dp else 0f

    /** Set while a colour is being looked for: the finger then points instead of moving the picture. */
    private var picker: ColorPicker? = null
    private var toolbarHideJob: Job? = null
    private var didPanSinceDown = false

    private enum class TouchMode { Idle, FrameMove, Resize, ContentPan, ContentZoom }

    init {
        setWillNotDraw(false)
        setLayerType(LAYER_TYPE_HARDWARE, null)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, cornerRadius)
        }
        clipToOutline = item.display.borderStyle.floats
        alpha = item.display.opacity
        bitmapPaint.colorFilter = if (item.display.grey) GREY else null
        val init = FloatArray(9).also { contentMatrix.getValues(it) }
        init[Matrix.MSCALE_X] = item.content.zoom
        init[Matrix.MSCALE_Y] = item.content.zoom
        init[Matrix.MTRANS_X] = item.content.offsetX
        init[Matrix.MTRANS_Y] = item.content.offsetY
        contentMatrix.setValues(init)
        loadContent(item.imageUri, fitAfterLoad = !restoreContentTransform)
    }

    val currentItem: FloatingItem
        get() = item.copy(
            content = item.content.copy(
                zoom = if (item.mediaKind == MediaKind.Epub) (epubWebView?.settings?.textZoom ?: 100) / 100f else readScale(),
                offsetX = if (item.mediaKind == MediaKind.Epub) (epubWebView?.scrollX ?: 0).toFloat() else readTranslateX(),
                offsetY = if (item.mediaKind == MediaKind.Epub) (epubWebView?.scrollY ?: 0).toFloat() else readTranslateY(),
                rotation = contentRotation,
            ),
        )

    val originalItem: FloatingItem get() = item
    val isPdf: Boolean get() = item.mediaKind == MediaKind.Pdf
    val isEpub: Boolean get() = item.mediaKind == MediaKind.Epub
    val isImage: Boolean get() = item.mediaKind == MediaKind.Image

    fun currentPdfPage(): Int = pdfCurrentPage

    fun pdfPageCount(): Int = pdfSource?.pages?.size ?: 0

    fun jumpToPdfPage(page: Int) {
        if (pdfPageRects.isEmpty()) return
        val index = (page - 1).coerceIn(0, pdfPageRects.lastIndex)
        val target = pdfPageRects[index]
        val values = FloatArray(9).also { contentMatrix.getValues(it) }
        values[Matrix.MTRANS_Y] = band + 8f.dp - target.top * values[Matrix.MSCALE_Y]
        contentMatrix.setValues(values)
        pdfCurrentPage = index + 1
        callbacks.onItemUpdated(this, currentItem)
        invalidate()
    }

    fun epubProgressPercent(): Int {
        val web = epubWebView ?: return 0
        val range = (web.contentHeight * web.scale - web.height).coerceAtLeast(1f)
        return (web.scrollY / range * 100f).toInt().coerceIn(0, 100)
    }

    fun jumpToEpubProgress(percent: Int) {
        val web = epubWebView ?: return
        val range = (web.contentHeight * web.scale - web.height).coerceAtLeast(0f)
        web.scrollTo(0, (range * percent.coerceIn(0, 100) / 100f).toInt())
        persistEpubPosition()
    }

    fun epubTextZoom(): Int = epubWebView?.settings?.textZoom ?: 100

    fun setEpubTextZoom(percent: Int) {
        epubWebView?.settings?.textZoom = percent.coerceIn(70, 200)
        persistEpubPosition()
    }

    fun applyExternalUpdate(newItem: FloatingItem) {
        item = newItem
        contentRotation = newItem.content.rotation
        bitmapPaint.colorFilter = if (newItem.display.grey) GREY else null
        clipToOutline = newItem.display.borderStyle.floats
        invalidateOutline()
        applyTouch()
        refreshToolbarLockIcon()
        invalidate()
    }

    /** How many pins that let touches through lie over one another here, this one included. */
    var throughLayers = 1
        set(value) {
            if (field == value) return
            field = value
            applyTouch()
        }

    /** How many shadows lie over one another here, this one included; none is drawn at 0. */
    var shadowLayers = 1
        set(value) {
            if (field == value) return
            field = value
            syncShadow()
        }

    val castsShadow: Boolean get() = item.display.borderStyle.floats && !item.passThrough && visibility == VISIBLE

    /** Before the pin's own window is added, so that the shadow lies under it. */
    fun attachShadow() = shadow.attach()

    private fun syncShadow() {
        if (!castsShadow || shadowLayers == 0) return shadow.hide()
        shadow.alpha = alpha
        shadow.show(throughOpacity(PinShadow.STRENGTH, touchLimit(), shadowLayers), cornerRadius)
    }

    /** Android asks the window how clear it is, not the view: see [throughOpacity]. */
    fun applyTouch() {
        val through = item.passThrough
        alpha = if (through) 1f else item.display.opacity
        val lp = layoutParams as? android.view.WindowManager.LayoutParams ?: return
        val untouchable = android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val flags = if (through) lp.flags or untouchable else lp.flags and untouchable.inv()
        val windowAlpha = if (through) throughOpacity(item.display.opacity, touchLimit(), throughLayers) else 1f
        if (flags != lp.flags || windowAlpha != lp.alpha) {
            lp.flags = flags
            lp.alpha = windowAlpha
            updateWindowLayout(lp)
        }
        syncHandle()
    }

    private fun touchLimit(): Float =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) 1f
        else context.getSystemService(android.hardware.input.InputManager::class.java).maximumObscuringOpacityForTouch

    fun setPassThrough(on: Boolean) {
        if (on && editMode == EditMode.FrameEdit) setEditMode(EditMode.View)
        hideToolbar()
        callbacks.onItemUpdated(this, currentItem.copy(passThrough = on))
        if (!on) showToolbar()
    }

    private fun syncHandle() {
        if (item.passThrough && visibility == VISIBLE && layoutParams is android.view.WindowManager.LayoutParams) {
            (handle ?: PassThroughHandle(context, this).also { handle = it }).show()
        } else handle?.hide()
        syncShadow()
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        syncHandle()
    }

    private fun changeDisplay(change: (DisplayProps) -> DisplayProps) =
        callbacks.onItemUpdated(this, currentItem.let { it.copy(display = change(it.display)) })

    fun toggleMirror(): Boolean = (!item.display.mirrored).also { on -> changeDisplay { it.copy(mirrored = on) } }

    fun toggleGrey(): Boolean = (!item.display.grey).also { on -> changeDisplay { it.copy(grey = on) } }

    fun startPicking(onColor: (Int) -> Unit) {
        picker = ColorPicker(this, onColor) { x, y -> pictureColor(x, y) }.also { it.point(width / 2f, height / 2f) }
        keepToolbar()
    }

    fun stopPicking() {
        if (picker == null) return
        picker = null
        invalidate()
        if (toolbar?.isOpen == true) keepToolbar()
    }

    private fun pictureColor(x: Float, y: Float): Int? {
        val inverse = Matrix().also { if (!contentMatrix.invert(it)) return null }
        val at = inContent(x, y).let { floatArrayOf(it.first, it.second) }.also(inverse::mapPoints)
        return bitmap?.let { colorNear(it, at[0].toInt(), at[1].toInt()) }
    }

    fun previewOpacity(value: Float) {
        alpha = value
        shadow.alpha = value
    }

    fun setOpacity(value: Float) {
        alpha = value
        callbacks.onItemUpdated(this, item.copy(display = item.display.copy(opacity = value)))
    }

    fun currentOpacity(): Float = alpha

    /** A white edge goes around the picture, not over it: the window grows by it and the picture stays where it is. */
    fun setBorderStyle(style: PinBorderStyle) {
        val grow = bandOf(style) - band
        val lp = layoutParams as? android.view.WindowManager.LayoutParams
        if (grow != 0 && lp != null) {
            lp.x -= grow
            lp.y -= grow
            lp.width += 2 * grow
            lp.height += 2 * grow
            if (!isEpub) contentMatrix.postTranslate(grow.toFloat(), grow.toFloat())
        }
        val frame = lp?.let { FrameTransform(it.x, it.y, it.width, it.height) } ?: item.frame
        val updated = currentItem.let { it.copy(frame = frame, display = it.display.copy(borderStyle = style)) }
        callbacks.onItemUpdated(this, updated)
        epubWebView?.let { web -> web.layoutParams = pageLayout() }
        if (grow != 0 && lp != null) updateWindowLayout(lp)
    }

    private fun pageLayout() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
        val edge = band.coerceAtLeast(1)
        setMargins(edge, edge, edge, edge)
    }

    fun rotateContentClockwise() {
        if (isEpub) return
        // Seen in the mirror, a turn goes the other way round.
        contentRotation = (contentRotation + if (item.display.mirrored) 270f else 90f) % 360f
        val updated = currentItem.copy(content = currentItem.content.copy(rotation = contentRotation))
        applyExternalUpdate(updated)
        callbacks.onItemUpdated(this, updated)
        invalidate()
    }

    /** Restores a contain-fit without changing the floating window itself. */
    fun fitContentToFrameAndPersist() {
        fitContentToFrame()
        callbacks.onItemUpdated(this, currentItem)
    }

    /** While its frame is being moved, a book must not scroll under the finger. */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = editMode == EditMode.FrameEdit

    fun setEditMode(mode: EditMode, keepToolbar: Boolean = false) {
        this.editMode = mode
        epubWebView?.isEnabled = mode == EditMode.View
        if (mode == EditMode.View) {
            if (!keepToolbar) hideToolbar()
            callbacks.onExitEditMode()
        }
        val lp = layoutParams as? android.view.WindowManager.LayoutParams
        if (lp != null) {
            if (mode == EditMode.FrameEdit) {
                lp.flags = lp.flags or android.view.WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            } else {
                lp.flags = lp.flags and android.view.WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()
            }
            runCatching {
                val wm = context.getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager
                wm.updateViewLayout(this, lp)
            }
        }
        invalidate()
    }

    fun showToolbar() {
        val bar = toolbar ?: FloatingToolbar(context, this).also { toolbar = it }
        callbacks.onToolbarShown(this)
        updateOutsideTouchFlag(true)
        bar.show()
        keepToolbar()
    }

    /** Restarts the countdown after which an unused toolbar goes away. */
    fun keepToolbar() {
        toolbarHideJob?.cancel()
        if (picker != null) return
        toolbarHideJob = scope.launch {
            delay(TOOLBAR_AUTO_HIDE_MS)
            hideToolbar()
        }
    }

    /** After the screen was turned. */
    fun placeControls() {
        toolbar?.takeIf { it.isOpen }?.place()
        handle?.place()
        shadow.place()
    }

    /** Where the window really is: Android pushes a window that hangs over the edge back onto the screen. */
    fun shownFrame(): Box? {
        val lp = layoutParams as? android.view.WindowManager.LayoutParams ?: return null
        val (screenWidth, screenHeight) = screenSize()
        return Box(lp.x, lp.y, lp.width, lp.height).inside(screenWidth, screenHeight)
    }

    fun screenSize(): Pair<Int, Int> =
        android.graphics.Rect().also(::getWindowVisibleDisplayFrame).let { it.width() to it.height() }

    fun raiseToolbar() {
        handle?.raise()
        toolbar?.raise()
    }

    fun hideToolbar() {
        toolbarHideJob?.cancel()
        toolbar?.hide()
        if (editMode == EditMode.View) updateOutsideTouchFlag(false)
    }

    private fun updateOutsideTouchFlag(enabled: Boolean) {
        val lp = layoutParams as? android.view.WindowManager.LayoutParams ?: return
        val newFlags = if (enabled) {
            lp.flags or android.view.WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        } else {
            lp.flags and android.view.WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()
        }
        if (newFlags == lp.flags) return
        lp.flags = newFlags
        updateWindowLayout(lp)
    }

    fun refreshToolbarLockIcon() {
        toolbar?.bindLock(item.state)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (oldw == 0) post(shadow::place)
        if ((bitmap != null || pdfSource != null || epubWebView != null) && oldw == 0 && oldh == 0 && !restoreContentTransform) {
            fitContentToFrame()
            callbacks.onItemUpdated(this, currentItem)
        }
    }

    private fun loadContent(uri: String, fitAfterLoad: Boolean) {
        loadJob?.cancel()
        loaded = false
        loadJob = scope.launch(Dispatchers.Main) {
            pdfSource?.close()
            pdfSource = null
            epubWebView?.let { removeView(it); it.destroy() }
            epubWebView = null
            epubBook = null
            pdfPageCache.evictAll()
            pendingPdfPages.clear()
            pdfRenderJobs.values.forEach { it.cancel() }
            pdfRenderJobs.clear()
            if (item.mediaKind == MediaKind.Pdf) {
                pdfSource = withContext(Dispatchers.IO) { PdfPageSource.open(context, uri) }
                buildPdfLayout()
                bitmap = null
            } else if (item.mediaKind == MediaKind.Epub) {
                epubBook = withContext(Dispatchers.IO) { EpubBookSource.prepare(context, uri) }
                bitmap = null
                epubBook?.let { setupEpubView(it, fitAfterLoad) }
            } else {
                bitmap = withContext(Dispatchers.IO) { BitmapLoader.load(context, uri) }
            }
            loaded = true
            if ((bitmap != null || pdfSource != null) && width > 0 && height > 0 && fitAfterLoad) {
                fitContentToFrame()
                callbacks.onItemUpdated(this@FloatingItemView, currentItem)
            }
            invalidate()
        }
    }

    fun replaceImage(uri: String) {
        BitmapLoader.evict(item.imageUri)
        // A document may have become a picture, which has other controls.
        hideToolbar()
        toolbar = null
        val updated = item.copy(imageUri = uri, mediaKind = MediaKind.Image, content = ContentTransform())
        callbacks.onItemUpdated(this, updated)
        loadContent(uri, fitAfterLoad = true)
    }

    private fun buildPdfLayout() {
        pdfPageRects.clear()
        val pages = pdfSource?.pages.orEmpty()
        pdfDocumentWidth = pages.maxOfOrNull { it.width }?.toFloat()?.coerceAtLeast(1f) ?: 1f
        var top = PDF_PAGE_GAP
        pages.forEach { page ->
            val left = (pdfDocumentWidth - page.width) / 2f
            pdfPageRects += RectF(left, top, left + page.width, top + page.height)
            top += page.height + PDF_PAGE_GAP
        }
    }

    private fun fitContentToFrame() {
        if (item.mediaKind == MediaKind.Epub) {
            epubWebView?.settings?.textZoom = 100
            epubWebView?.scrollTo(0, 0)
            invalidate()
            return
        }
        if (item.mediaKind == MediaKind.Pdf && pdfSource != null) {
            val scale = ((width - 2 * band - 16f.dp) / pdfDocumentWidth).coerceAtLeast(0.01f)
            contentMatrix.reset()
            contentMatrix.postScale(scale, scale)
            contentMatrix.postTranslate((width - pdfDocumentWidth * scale) / 2f, band.toFloat())
            invalidate()
            return
        }
        val bmp = bitmap ?: return
        if (width == 0 || height == 0) return
        val normalizedRotation = ((contentRotation % 360f) + 360f) % 360f
        val isQuarterTurn = normalizedRotation in 45f..134.999f || normalizedRotation in 225f..314.999f
        val visualWidth = if (isQuarterTurn) bmp.height.toFloat() else bmp.width.toFloat()
        val visualHeight = if (isQuarterTurn) bmp.width.toFloat() else bmp.height.toFloat()
        val scale = minOf((width - 2 * band) / visualWidth, (height - 2 * band) / visualHeight)
        val w = bmp.width * scale
        val h = bmp.height * scale
        contentMatrix.reset()
        contentMatrix.postScale(scale, scale)
        contentMatrix.postTranslate((width - w) / 2f, (height - h) / 2f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (epubWebView != null) return
        if (item.mediaKind == MediaKind.Pdf && pdfSource != null) {
            drawPdf(canvas)
            drawPinBorder(canvas)
            if (editMode == EditMode.FrameEdit) drawEditFrame(canvas)
            return
        }
        val bmp = bitmap
        if (bmp != null) {
            val save = canvas.save()
            if (item.display.mirrored) canvas.scale(-1f, 1f, width / 2f, height / 2f)
            canvas.rotate(contentRotation, width / 2f, height / 2f)
            canvas.concat(contentMatrix)
            bitmapRect.set(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat())
            canvas.drawBitmap(bmp, null, bitmapRect, bitmapPaint)
            canvas.restoreToCount(save)
        } else {
            canvas.drawColor(context.getColor(R.color.surface))
            canvas.drawText(context.getString(if (loaded) R.string.cannot_open else R.string.loading), width / 2f, height / 2f, textPaint)
        }

        drawPinBorder(canvas)

        if (editMode == EditMode.FrameEdit) drawEditFrame(canvas)
        picker?.draw(canvas)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (item.mediaKind == MediaKind.Epub) {
            drawPinBorder(canvas)
            if (editMode == EditMode.FrameEdit) drawEditFrame(canvas)
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun setupEpubView(book: EpubBook, fitAfterLoad: Boolean) {
        val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent): Boolean = true
            override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
                showToolbar()
                return false
            }
            override fun onLongPress(event: MotionEvent) {
                if (item.state == LockState.Unlocked) {
                    callbacks.onRequestEditMode(this@FloatingItemView)
                    showToolbar()
                }
            }
        })
        val web = WebView(context).apply {
            setBackgroundColor(Color.WHITE)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            settings.javaScriptEnabled = false
            settings.allowContentAccess = false
            settings.allowFileAccess = true
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.blockNetworkLoads = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.setSupportZoom(true)
            settings.textZoom = if (fitAfterLoad) 100 else (item.content.zoom * 100).toInt().coerceIn(70, 200)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
                    request?.url?.scheme !in setOf("file", "data", "about")

                override fun onPageFinished(view: WebView, url: String?) {
                    val targetY = if (fitAfterLoad) 0 else item.content.offsetY.toInt().coerceAtLeast(0)
                    view.post { view.scrollTo(0, targetY); persistEpubPosition() }
                }
            }
            setOnTouchListener { _, event -> gesture.onTouchEvent(event); false }
            setOnScrollChangeListener { _, _, _, _, _ ->
                epubSaveJob?.cancel()
                epubSaveJob = scope.launch { delay(250); persistEpubPosition() }
            }
        }
        epubWebView = web
        addView(web, 0, pageLayout())
        web.loadUrl(book.readingFile.toURI().toString())
    }

    private fun persistEpubPosition() {
        if (item.mediaKind == MediaKind.Epub) callbacks.onItemUpdated(this, currentItem)
    }

    private fun drawEditFrame(canvas: Canvas) {
        canvas.drawRect(edgePadding, edgePadding, width - edgePadding, height - edgePadding, borderPaint)
        drawHandle(canvas, edgePadding, edgePadding)
        drawHandle(canvas, width - edgePadding, edgePadding)
        drawHandle(canvas, edgePadding, height - edgePadding)
        drawHandle(canvas, width - edgePadding, height - edgePadding)
    }

    private fun drawPdf(canvas: Canvas) {
        val source = pdfSource ?: return
        // A sheet with a shadow around it must not be seen through beside its pages.
        if (item.display.borderStyle.floats) canvas.drawColor(Color.WHITE)
        val save = canvas.save()
        canvas.rotate(contentRotation, width / 2f, height / 2f)
        canvas.concat(contentMatrix)
        val screenRect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val mapped = RectF()
        val renderWidth = pdfRenderWidth()
        var currentPage = -1
        val visibleKeys = mutableSetOf<String>()
        val visiblePages = mutableListOf<Int>()
        pdfPageRects.forEachIndexed { index, pageRect ->
            mapped.set(pageRect)
            contentMatrix.mapRect(mapped)
            if (!RectF.intersects(mapped, screenRect)) return@forEachIndexed
            if (currentPage < 0) currentPage = index
            visiblePages += index
            canvas.drawRect(pageRect.left - 3f, pageRect.top + 3f, pageRect.right + 3f, pageRect.bottom + 6f, pdfShadowPaint)
            canvas.drawRect(pageRect, pdfPagePaint)
            val key = "$index:$renderWidth"
            visibleKeys += key
            val pageBitmap = pdfPageCache.get(key)
            if (pageBitmap != null) {
                canvas.drawBitmap(pageBitmap, null, pageRect, bitmapPaint)
            } else {
                requestPdfPage(source, index, renderWidth, key)
            }
        }
        pdfRenderJobs.filterKeys { it !in visibleKeys }.values.forEach { it.cancel() }
        canvas.restoreToCount(save)
        if (currentPage >= 0) {
            pdfCurrentPage = currentPage + 1
            drawPdfPageCounter(canvas, pdfCurrentPage, source.pages.size)
            // A single adjacent page makes normal scrolling feel immediate without building a
            // long render queue when the user quickly jumps through the document.
            val prefetchIndex = (visiblePages.maxOrNull() ?: currentPage) + 1
            if (prefetchIndex < source.pages.size) {
                val prefetchKey = "$prefetchIndex:$renderWidth"
                if (pdfPageCache.get(prefetchKey) == null) requestPdfPage(source, prefetchIndex, renderWidth, prefetchKey)
            }
        }
    }

    private fun drawPdfPageCounter(canvas: Canvas, page: Int, total: Int) {
        val label = "$page / $total"
        val boxWidth = maxOf(56f.dp, pdfCounterTextPaint.measureText(label) + 20f.dp)
        val boxHeight = 28f.dp
        val rect = RectF(width - boxWidth - 10f.dp, height - boxHeight - 10f.dp, width - 10f.dp, height - 10f.dp)
        canvas.drawRoundRect(rect, boxHeight / 4f, boxHeight / 4f, pdfCounterBackgroundPaint)
        val baseline = rect.centerY() - (pdfCounterTextPaint.ascent() + pdfCounterTextPaint.descent()) / 2f
        canvas.drawText(label, rect.centerX(), baseline, pdfCounterTextPaint)
    }

    private fun pdfRenderWidth(): Int {
        val visibleWidth = ceil(pdfDocumentWidth * readScale()).toInt().coerceAtLeast(width)
        return (ceil(visibleWidth / 512f).toInt() * 512).coerceIn(512, 2048)
    }

    private fun requestPdfPage(source: PdfPageSource, index: Int, width: Int, key: String) {
        if (!pendingPdfPages.add(key)) return
        pdfRenderJobs[key] = scope.launch {
            val rendered = runCatching { withContext(Dispatchers.IO) { source.render(index, width) } }.getOrNull()
            pendingPdfPages.remove(key)
            pdfRenderJobs.remove(key)
            if (rendered != null && pdfSource === source) {
                pdfPageCache.put(key, rendered)
                invalidate()
            } else if (rendered != null) {
                rendered.recycle()
            }
        }
    }

    /** Frees what the pin holds. Not tied to leaving the window: changing the order takes a pin off and puts it back. */
    fun release() {
        handle?.hide()
        shadow.detach()
        toolbarHideJob?.cancel()
        toolbar?.hide()
        loadJob?.cancel()
        epubSaveJob?.cancel()
        epubWebView?.destroy()
        epubWebView = null
        pdfRenderJobs.values.forEach { it.cancel() }
        pdfRenderJobs.clear()
        pdfSource?.close()
        pdfSource = null
        pdfPageCache.evictAll()
    }

    private fun drawPinBorder(canvas: Canvas) {
        when (item.display.borderStyle) {
            PinBorderStyle.None -> Unit
            PinBorderStyle.Hairline -> {
                pinBorderPaint.color = 0x66000000
                pinBorderPaint.strokeWidth = 1f
                canvas.drawRect(0.5f, 0.5f, width - 0.5f, height - 0.5f, pinBorderPaint)
            }
            PinBorderStyle.Outline -> {
                pinBorderPaint.color = 0xCCFFFFFF.toInt()
                pinBorderPaint.strokeWidth = 3f.dp
                val outer = 1.5f.dp
                canvas.drawRect(outer, outer, width - outer, height - outer, pinBorderPaint)
                pinBorderPaint.color = 0x66000000
                pinBorderPaint.strokeWidth = 1f.dp
                val inner = 3f.dp
                canvas.drawRect(inner, inner, width - inner, height - inner, pinBorderPaint)
            }
            PinBorderStyle.SoftShadow -> Unit
            PinBorderStyle.Card -> {
                val edge = band.toFloat()
                val inner = cornerRadius - edge / 2f
                cardPath.rewind()
                cardPath.fillType = Path.FillType.EVEN_ODD
                cardPath.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
                cardPath.addRoundRect(edge, edge, width - edge, height - edge, inner, inner, Path.Direction.CW)
                canvas.drawPath(cardPath, pdfPagePaint)
            }
        }
    }

    private fun drawHandle(canvas: Canvas, cx: Float, cy: Float) {
        canvas.drawCircle(cx, cy, handleRadius + 2f.dp, handleRingPaint)
        canvas.drawCircle(cx, cy, handleRadius, handlePaint)
    }

    private fun readScale(): Float {
        val v = FloatArray(9)
        contentMatrix.getValues(v)
        return v[Matrix.MSCALE_X]
    }

    private fun readTranslateX(): Float {
        val v = FloatArray(9)
        contentMatrix.getValues(v)
        return v[Matrix.MTRANS_X]
    }

    private fun readTranslateY(): Float {
        val v = FloatArray(9)
        contentMatrix.getValues(v)
        return v[Matrix.MTRANS_Y]
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            if (toolbar?.contains(event.rawX, event.rawY) == true) return false
            hideToolbar()
            onTapOutside?.invoke()
            if (editMode == EditMode.FrameEdit) {
                setEditMode(EditMode.View)
            }
            return false
        }
        picker?.let {
            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) it.point(event.x, event.y)
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> handleDown(event)
            MotionEvent.ACTION_POINTER_DOWN -> handlePointerDown(event)
            MotionEvent.ACTION_MOVE -> handleMove(event)
            MotionEvent.ACTION_POINTER_UP -> handlePointerUp(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handleUp(event)
        }
        return true
    }

    companion object {
        const val EDGE_LEFT = 1
        const val EDGE_RIGHT = 2
        const val EDGE_TOP = 4
        const val EDGE_BOTTOM = 8
        private const val TOOLBAR_AUTO_HIDE_MS = 5_000L
        private const val PDF_CACHE_BYTES = 64 * 1024 * 1024
        private const val PDF_PAGE_GAP = 18f
        private const val CARD_BAND_DP = 5f
        private const val CORNER_DP = 8f
        private val GREY = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    }

    private fun handleDown(ev: MotionEvent) {
        downRawX = ev.rawX
        downRawY = ev.rawY
        activePointerId = ev.getPointerId(0)
        didPanSinceDown = false
        mode = TouchMode.Idle

        if (editMode == EditMode.FrameEdit) {
            resizeEdge = hitTestHandle(ev.x, ev.y)
            captureFrameStart()
            mode = if (resizeEdge != 0) TouchMode.Resize else TouchMode.FrameMove
            return
        }

        beginContentGesture(ev)
        if (item.state == LockState.Unlocked) postLongPressCheck()
    }

    private fun beginContentGesture(ev: MotionEvent) {
        mode = TouchMode.ContentPan
        downContentMatrixValues = FloatArray(9).also { contentMatrix.getValues(it) }
    }

    private fun postLongPressCheck() {
        removeCallbacks(longPressRunnable)
        postDelayed(longPressRunnable, longPressTimeout)
    }

    private val longPressRunnable = Runnable {
        if (mode != TouchMode.ContentPan) return@Runnable
        if (didPanSinceDown) return@Runnable
        if (item.state != LockState.Unlocked) return@Runnable
        mode = TouchMode.Idle
        callbacks.onRequestEditMode(this)
        showToolbar()
    }

    private fun captureFrameStart() {
        val lp = layoutParams as? android.view.WindowManager.LayoutParams ?: return
        downFrameX = lp.x
        downFrameY = lp.y
        downFrameW = lp.width
        downFrameH = lp.height
    }

    private fun hitTestHandle(x: Float, y: Float): Int {
        val left = edgePadding
        val top = edgePadding
        val right = width - edgePadding
        val bottom = height - edgePadding
        var edge = 0
        val cornerRange = handleReach
        if (abs(x - left) <= cornerRange) edge = edge or EDGE_LEFT
        if (abs(x - right) <= cornerRange) edge = edge or EDGE_RIGHT
        if (abs(y - top) <= cornerRange) edge = edge or EDGE_TOP
        if (abs(y - bottom) <= cornerRange) edge = edge or EDGE_BOTTOM
        if (edge != 0) return edge
        val edgeRange = 28f.dp
        if (abs(x - left) <= edgeRange) edge = edge or EDGE_LEFT
        if (abs(x - right) <= edgeRange) edge = edge or EDGE_RIGHT
        if (abs(y - top) <= edgeRange) edge = edge or EDGE_TOP
        if (abs(y - bottom) <= edgeRange) edge = edge or EDGE_BOTTOM
        return edge
    }

    private fun handlePointerDown(ev: MotionEvent) {
        removeCallbacks(longPressRunnable)
        if (item.state == LockState.FullyLocked) return
        if (editMode == EditMode.FrameEdit) return
        if (ev.pointerCount == 2) {
            mode = TouchMode.ContentZoom
            lastSpan = span(ev)
            val f = focus(ev)
            lastFocusX = f.first
            lastFocusY = f.second
            downContentMatrixValues = FloatArray(9).also { contentMatrix.getValues(it) }
        }
    }

    private fun handleMove(ev: MotionEvent) {
        when (mode) {
            TouchMode.ContentPan -> {
                val totalDx = ev.rawX - downRawX
                val totalDy = ev.rawY - downRawY
                if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                    didPanSinceDown = true
                    removeCallbacks(longPressRunnable)
                }
                if (item.state == LockState.FullyLocked) return
                val values = downContentMatrixValues.copyOf()
                val (dx, dy) = unrotate(if (item.display.mirrored) -totalDx else totalDx, totalDy, contentRotation)
                values[Matrix.MTRANS_X] += dx
                values[Matrix.MTRANS_Y] += dy
                contentMatrix.setValues(values)
                invalidate()
            }
            TouchMode.ContentZoom -> {
                val span = span(ev)
                if (lastSpan == 0f) return
                val factor = span / lastSpan
                val focus = focus(ev)
                val values = downContentMatrixValues.copyOf()
                val baseScale = values[Matrix.MSCALE_X]
                val newScale = (baseScale * factor).coerceIn(0.05f, 50f)
                val effectiveFactor = if (baseScale == 0f) 1f else newScale / baseScale
                values[Matrix.MSCALE_X] = newScale
                values[Matrix.MSCALE_Y] = newScale
                values[Matrix.MTRANS_X] = focus.first - (lastFocusX - values[Matrix.MTRANS_X]) * effectiveFactor
                values[Matrix.MTRANS_Y] = focus.second - (lastFocusY - values[Matrix.MTRANS_Y]) * effectiveFactor
                contentMatrix.setValues(values)
                invalidate()
            }
            TouchMode.FrameMove -> {
                val totalDx = (ev.rawX - downRawX).toInt()
                val totalDy = (ev.rawY - downRawY).toInt()
                callbacks.let { _ ->
                    (layoutParams as? android.view.WindowManager.LayoutParams)?.let { lp ->
                        lp.x = downFrameX + totalDx
                        lp.y = downFrameY + totalDy
                        callbacks.onItemUpdated(this, currentItem.copy(frame = item.frame.copy(x = lp.x, y = lp.y)))
                        updateWindowLayout(lp)
                    }
                }
            }
            TouchMode.Resize -> {
                val totalDx = (ev.rawX - downRawX)
                val totalDy = (ev.rawY - downRawY)
                (layoutParams as? android.view.WindowManager.LayoutParams)?.let { lp ->
                    val origX = lp.x
                    val origY = lp.y
                    val origW = lp.width
                    val origH = lp.height
                    var newW = origW
                    var newH = origH
                    var newX = origX
                    var newY = origY
                    if (resizeEdge and EDGE_RIGHT != 0) newW = (downFrameW + totalDx).toInt().coerceAtLeast(MIN_FRAME)
                    if (resizeEdge and EDGE_BOTTOM != 0) newH = (downFrameH + totalDy).toInt().coerceAtLeast(MIN_FRAME)
                    if (resizeEdge and EDGE_LEFT != 0) {
                        newW = (downFrameW - totalDx).toInt().coerceAtLeast(MIN_FRAME)
                        newX = downFrameX + (downFrameW - newW)
                    }
                    if (resizeEdge and EDGE_TOP != 0) {
                        newH = (downFrameH - totalDy).toInt().coerceAtLeast(MIN_FRAME)
                        newY = downFrameY + (downFrameH - newH)
                    }
                    lp.x = newX; lp.y = newY; lp.width = newW; lp.height = newH
                    callbacks.onItemUpdated(
                        this,
                        currentItem.copy(frame = item.frame.copy(x = newX, y = newY, width = newW, height = newH)),
                    )
                    updateWindowLayout(lp)
                }
            }
            TouchMode.Idle -> Unit
        }
    }

    private fun handlePointerUp(ev: MotionEvent) {
        if (ev.pointerCount == 2) {
            mode = TouchMode.Idle
        }
    }

    private fun handleUp(ev: MotionEvent) {
        removeCallbacks(longPressRunnable)
        val wasIdleTap = mode == TouchMode.ContentPan && !didPanSinceDown && editMode == EditMode.View
        val wasFrameTap = mode == TouchMode.FrameMove &&
            abs(ev.rawX - downRawX) <= touchSlop && abs(ev.rawY - downRawY) <= touchSlop
        if (wasIdleTap || wasFrameTap) {
            showToolbar()
        }
        if (mode == TouchMode.ContentPan || mode == TouchMode.ContentZoom) {
            callbacks.onItemUpdated(this, currentItem)
        }
        if (mode == TouchMode.FrameMove || mode == TouchMode.Resize) {
            callbacks.onItemUpdated(this, currentItem)
        }
        mode = TouchMode.Idle
        activePointerId = MotionEvent.INVALID_POINTER_ID
    }

    private fun updateWindowLayout(params: android.view.WindowManager.LayoutParams) {
        runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
            wm.updateViewLayout(this, params)
        }
        placeControls()
    }

    private fun span(ev: MotionEvent): Float {
        if (ev.pointerCount < 2) return 0f
        val dx = ev.getX(0) - ev.getX(1)
        val dy = ev.getY(0) - ev.getY(1)
        return kotlin.math.hypot(dx, dy)
    }

    private fun focus(ev: MotionEvent): Pair<Float, Float> {
        val x = if (ev.pointerCount < 2) ev.x else (ev.getX(0) + ev.getX(1)) / 2f
        val y = if (ev.pointerCount < 2) ev.y else (ev.getY(0) + ev.getY(1)) / 2f
        return inContent(x, y)
    }

    /** The content is drawn mirrored and turned around the middle of the frame, so a point is taken back the same way. */
    private fun inContent(x: Float, y: Float): Pair<Float, Float> {
        val across = x - width / 2f
        val (dx, dy) = unrotate(if (item.display.mirrored) -across else across, y - height / 2f, contentRotation)
        return (dx + width / 2f) to (dy + height / 2f)
    }
}
