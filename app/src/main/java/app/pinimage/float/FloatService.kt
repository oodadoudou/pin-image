package app.pinimage.float

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import app.pinimage.MainActivity
import app.pinimage.PinImageApp
import app.pinimage.R
import app.pinimage.util.BitmapLoader
import app.pinimage.util.saveBitmapToGallery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.abs

class FloatService : Service() {

    private lateinit var wm: WindowManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val views = mutableMapOf<String, FloatingItemView>()
    private var nextZ = 0
    private var editModeViewId: String? = null
    private var allVisible = true
    private var restoreJob: Job? = null

    /** Without it no window can be put on the screen, and Android ends an app that tries. */
    private val allowed: Boolean get() = Settings.canDrawOverlays(this)

    private lateinit var container: app.pinimage.data.AppContainer
    private lateinit var pdfReadingProgress: app.pinimage.data.PdfReadingProgressStore

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        container = (application as PinImageApp).container
        pdfReadingProgress = app.pinimage.data.PdfReadingProgressStore(this)
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        FloatingDp.init(this)
        startForeground(NOTIF_ID, buildNotification())
        restoreJob = restoreFromRepository()
        scope.launch { FloatController.covered.collect(::setCovered) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!allowed) return keepWithoutShowing(intent, startId)
        when (intent?.action) {
            ACTION_PIN_URI -> pinUri(intent.getStringExtra(EXTRA_URI) ?: return START_STICKY)
            ACTION_PIN_ALL -> pinAll(intent.getStringArrayListExtra(EXTRA_URI).orEmpty())
            ACTION_CLOSE_ALL -> closeAll()
            ACTION_HIDE_ALL -> setAllVisible(false)
            ACTION_SHOW_ALL -> setAllVisible(true)
            ACTION_TOGGLE_URI -> toggleUri(intent.getStringExtra(EXTRA_URI) ?: return START_STICKY)
        }
        return START_STICKY
    }

    /** The file still goes into the library; the pins wait for the permission. */
    private fun keepWithoutShowing(intent: Intent?, startId: Int): Int {
        closeWindows()
        val uri = intent?.getStringExtra(EXTRA_URI)
        if (uri != null) android.widget.Toast.makeText(this, R.string.overlay_needed, android.widget.Toast.LENGTH_LONG).show()
        scope.launch {
            if (uri != null && intent.action == ACTION_PIN_URI) container.library.add(uri)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun closeWindows() {
        views.forEach { (id, view) ->
            view.release()
            runCatching { wm.removeView(view) }
            ViewRegistry.unregister(id)
        }
        views.clear()
        publish()
    }

    override fun onDestroy() {
        closeWindows()
        scope.cancel()
        super.onDestroy()
    }

    private fun restoreFromRepository(): Job = scope.launch {
            if (!allowed) return@launch
            val settings = container.settings.snapshot.first()
            val items = container.floatingItems.items.first().sortedBy { it.display.zIndex }.map { item ->
                val stableUri = app.pinimage.util.PersistentImageStore.ensurePersistent(this@FloatService, item.imageUri, arranged = true)
                val detectedKind = if (app.pinimage.util.PersistentImageStore.isPdf(this@FloatService, android.net.Uri.parse(stableUri))) {
                    MediaKind.Pdf
                } else if (app.pinimage.util.PersistentImageStore.isEpub(this@FloatService, android.net.Uri.parse(stableUri))) {
                    MediaKind.Epub
                } else {
                    item.mediaKind
                }
                item.copy(imageUri = stableUri, mediaKind = detectedKind)
            }
            container.floatingItems.replaceAll(items)
            items.forEachIndexed { index, item ->
                val restored = if (settings.rememberPosition) item else item.copy(
                    frame = item.frame.copy(x = 40 + index * 24, y = 200 + index * 24),
                )
                addWindowFor(restored, restoreContentTransform = true)
            }
    }

    /** From the library: puts a file on the screen, shows it again if it was hidden, or takes it away. */
    private fun toggleUri(uri: String) {
        // Asked while the pins of last time are still coming back: this one was not on the screen yet.
        val returning = restoreJob?.isActive == true
        scope.launch {
            restoreJob?.join()
            val pinned = views.filterValues { it.originalItem.imageUri == uri }
            when {
                pinned.isEmpty() -> pinUri(uri)
                returning -> Unit
                pinned.values.any { it.visibility == View.GONE } -> {
                    pinned.values.forEach { it.visibility = View.VISIBLE }
                    publish()
                }
                else -> pinned.keys.toList().forEach(::removeItem)
            }
        }
    }

    private fun publish() {
        balanceLayers()
        FloatController.publish(
            Pins(
                shown = views.values.filter { it.visibility != View.GONE }.map { it.originalItem.imageUri }.toSet(),
                hidden = views.values.filter { it.visibility == View.GONE }.map { it.originalItem.imageUri }.toSet(),
            ),
        )
    }

    /** Android stops a pen under windows that together hide too much, so those lying over each other share what is allowed. */
    private fun balanceLayers() {
        val through = views.values.filter { it.originalItem.passThrough && it.visibility == View.VISIBLE }.associateWith { it.shownFrame() }
        through.forEach { (view, frame) ->
            view.throughLayers = through.values.count { frame != null && it != null && frame.overlaps(it) }
        }
        val screen = wm.maximumWindowMetrics.bounds
        val margin = (PinShadow.MARGIN_DP * resources.displayMetrics.density).toInt()
        val shadows = views.values.filter { it.castsShadow }
            .mapNotNull { view -> view.shownFrame()?.let { view to shadowBox(it, margin, screen.width(), screen.height()) } }
        shadows.forEach { (view, box) ->
            view.shadowLayers = shadowLayers(box, shadows.map { it.second }, through.values.filterNotNull())
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        views.values.forEach { it.post(it::placeControls) }
        views.values.firstOrNull()?.post(::balanceLayers)
    }

    private fun cannotRead() = android.widget.Toast.makeText(this, R.string.cannot_open, android.widget.Toast.LENGTH_SHORT).show()

    private fun pinUri(uri: String) {
        scope.launch {
            restoreJob?.join()
            showPin(uri)
        }
    }

    /** Side by side. Those that are pinned already are only shown. */
    private fun pinAll(uris: List<String>) {
        scope.launch {
            restoreJob?.join()
            val (there, new) = uris.partition { uri -> views.values.any { it.originalItem.imageUri == uri } }
            views.values.filter { it.originalItem.imageUri in there }.forEach { it.visibility = View.VISIBLE }
            publish()
            val sizes = new.map { uri -> computeDefaultFrameSize(uri, container.libraryMetadata.mediaKind(uri) ?: MediaKind.Image) }
            val screen = wm.maximumWindowMetrics.bounds
            val frames = spread(sizes, screen.width(), screen.height(), FIRST_TOP, PIN_GAP)
            new.zip(frames).forEach { (uri, frame) -> showPin(uri, frame) }
        }
    }

    private suspend fun showPin(uri: String, place: Box? = null) {
        val (stableUri, mediaKind) = container.library.add(uri) ?: return cannotRead()
        val frame = place ?: computeDefaultFrameSize(stableUri, mediaKind).let { (w, h) ->
            // On the right, clear of the navigation beside the library.
            Box((wm.maximumWindowMetrics.bounds.width() - w - PIN_GAP - views.size * 24).coerceAtLeast(0), FIRST_TOP + views.size * 24, w, h)
        }
        val item = FloatingItem(
            id = UUID.randomUUID().toString(),
            imageUri = stableUri,
            frame = FrameTransform(x = frame.x, y = frame.y, width = frame.width, height = frame.height),
            mediaKind = mediaKind,
            content = pdfReadingProgress.get(stableUri).takeIf { mediaKind != MediaKind.Image } ?: ContentTransform(),
            display = DisplayProps(
                opacity = container.settings.snapshot.first().defaultOpacity,
                borderStyle = PinBorderStyle.SoftShadow,
            ),
        )
        addWindowFor(
            item,
            restoreContentTransform = mediaKind != MediaKind.Image && pdfReadingProgress.get(stableUri) != null,
            // Someone who asks for a picture wants to see it, even while the others are hidden.
            visible = true,
        )
        container.floatingItems.update { it + item }
    }

    private suspend fun computeDefaultFrameSize(uri: String, mediaKind: MediaKind): Pair<Int, Int> {
        val bounds = wm.maximumWindowMetrics.bounds
        val settings = container.settings.snapshot.first()
        val remembered = settings.rememberSize && settings.lastFrameWidth > 0 && settings.lastFrameHeight > 0
        if (remembered && mediaKind != MediaKind.Image) return settings.lastFrameWidth to settings.lastFrameHeight
        val ratio = when (mediaKind) {
            MediaKind.Pdf -> withContext(Dispatchers.IO) {
                PdfPageSource.open(this@FloatService, uri)?.use { source ->
                    source.pages.firstOrNull()?.let { it.width.toFloat() / it.height }
                }
            } ?: 0.75f
            MediaKind.Epub -> 0.72f
            MediaKind.Image -> withContext(Dispatchers.IO) { BitmapLoader.load(this@FloatService, uri) }
                ?.let { it.width.toFloat() / it.height } ?: 1f
        }
        val area = if (remembered) settings.lastFrameWidth.toFloat() * settings.lastFrameHeight else bounds.width() * bounds.height() * DEFAULT_AREA
        return frameFor(ratio, area, (bounds.width() * MAX_SHARE).toInt(), (bounds.height() * MAX_SHARE).toInt())
    }

    private fun addWindowFor(item: FloatingItem, restoreContentTransform: Boolean, visible: Boolean = allVisible) {
        val view = FloatingItemView(this, item, scope, callbacks, restoreContentTransform)
        val params = WindowManager.LayoutParams(
            item.frame.width,
            item.frame.height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = item.frame.x
            y = item.frame.y
        }
        try {
            view.attachShadow()
            wm.addView(view, params)
        } catch (error: RuntimeException) {
            // The permission can be taken back at any moment.
            android.util.Log.w("PinImage", "Cannot show a pin", error)
            view.release()
            return
        }
        view.visibility = if (visible) View.VISIBLE else View.GONE
        view.applyTouch()
        views[item.id] = view
        ViewRegistry.register(item.id, view)
        raiseControls()
        publish()
    }

    private fun updateItem(view: FloatingItemView, newItem: FloatingItem) {
        val changed = view.originalItem.imageUri != newItem.imageUri || view.originalItem.passThrough != newItem.passThrough
        val moved = view.originalItem.frame != newItem.frame || view.originalItem.display.borderStyle != newItem.display.borderStyle
        view.applyExternalUpdate(newItem)
        if (changed) publish() else if (moved) balanceLayers()
        if (newItem.mediaKind == MediaKind.Pdf || newItem.mediaKind == MediaKind.Epub) {
            pdfReadingProgress.put(newItem.imageUri, newItem.content)
        }
        container.floatingItems.update { list ->
            list.map { if (it.id == newItem.id) newItem else it }
        }
    }

    private fun removeItem(id: String) {
        val view = views[id] ?: return
        view.release()
        try { wm.removeView(view) } catch (_: Exception) {}
        views.remove(id)
        ViewRegistry.unregister(id)
        container.floatingItems.update { list -> list.filterNot { it.id == id } }
        if (editModeViewId == id) editModeViewId = null
        publish()
    }

    private fun closeAll() {
        views.keys.toList().forEach { removeItem(it) }
    }

    /** Out of the way without counting as hidden, so nothing changes for the user afterwards. */
    private fun setCovered(covered: Boolean) = views.values.filter { it.visibility != View.GONE }.forEach { view ->
        if (covered) view.hideToolbar()
        view.visibility = if (covered) View.INVISIBLE else View.VISIBLE
    }

    private fun setAllVisible(visible: Boolean) {
        allVisible = visible
        views.values.forEach { view ->
            if (!visible) view.hideToolbar()
            view.visibility = if (visible) View.VISIBLE else View.GONE
        }
        publish()
    }

    private fun bringToFront(view: FloatingItemView) {
        val id = view.originalItem.id
        putOnTop(view)
        views.remove(id); views[id] = view
        raiseControls()
        persistOrder()
    }

    private fun putOnTop(view: FloatingItemView) {
        try {
            wm.removeView(view)
            view.attachShadow()
            wm.addView(view, view.layoutParams)
        } catch (error: RuntimeException) {
            android.util.Log.w("PinImage", "Cannot change the order of a pin", error)
        }
    }

    private fun raiseControls() = views.values.forEach { it.raiseToolbar() }

    private fun sendToBack(view: FloatingItemView) {
        val id = view.originalItem.id
        views.filter { it.key != id }.forEach { (otherId, other) ->
            putOnTop(other)
            views.remove(otherId); views[otherId] = other
        }
        raiseControls()
        persistOrder()
    }

    private fun persistOrder() {
        val orderedIds = views.keys.toList()
        container.floatingItems.update { items ->
            val byId = items.associateBy { it.id }
            orderedIds.mapIndexedNotNull { index, id ->
                byId[id]?.copy(display = byId[id]!!.display.copy(zIndex = index))
            }
        }
    }

    private fun duplicate(view: FloatingItemView) {
        val src = view.currentItem
        scope.launch {
            val copy = src.copy(
                id = UUID.randomUUID().toString(),
                frame = src.frame.copy(x = src.frame.x + 24, y = src.frame.y + 24),
            )
            addWindowFor(copy, restoreContentTransform = true)
            container.floatingItems.update { it + copy }
            container.recent.push(copy.imageUri)
        }
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(act: String, label: String): NotificationCompat.Action {
            val pi = PendingIntent.getService(
                this, act.hashCode(),
                Intent(this, FloatService::class.java).setAction(act),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Action.Builder(0, label, pi).build()
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pin)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification_running))
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(action(ACTION_HIDE_ALL, getString(R.string.hide)))
            .addAction(action(ACTION_SHOW_ALL, getString(R.string.show)))
            .addAction(action(ACTION_CLOSE_ALL, getString(R.string.close_all)))
            .build()
    }

    private val callbacks = object : FloatingItemView.Callbacks {
        override fun onItemUpdated(view: FloatingItemView, newItem: FloatingItem) {
            updateItem(view, newItem)
        }

        override fun onClose(view: FloatingItemView) = removeItem(view.originalItem.id)

        override fun onEdit(view: FloatingItemView) {
            if (!view.isImage) return
            // Launch the basic editor activity when it exists.
            val intent = Intent(this@FloatService, app.pinimage.edit.EditActivity::class.java).apply {
                putExtra(app.pinimage.edit.EditActivity.EXTRA_URI, view.originalItem.imageUri)
                putExtra(app.pinimage.edit.EditActivity.EXTRA_ITEM_ID, view.originalItem.id)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }

        override fun onReplace(view: FloatingItemView) {
            val intent = Intent(this@FloatService, app.pinimage.MainActivity::class.java).apply {
                action = ACTION_PICK_REPLACE
                putExtra(EXTRA_TARGET_ITEM_ID, view.originalItem.id)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }

        override fun onDuplicate(view: FloatingItemView) = duplicate(view)
        override fun onHide(view: FloatingItemView) {
            view.visibility = View.GONE
            publish()
        }
        override fun onSave(view: FloatingItemView) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { BitmapLoader.load(this@FloatService, view.originalItem.imageUri) }
                val saved = bmp != null && saveBitmapToGallery(this@FloatService, bmp, "PinImage") != null
                android.widget.Toast.makeText(this@FloatService, if (saved) R.string.exported else R.string.export_failed, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        override fun onBringToFront(view: FloatingItemView) = bringToFront(view)
        override fun onSendToBack(view: FloatingItemView) = sendToBack(view)

        override fun onRequestEditMode(view: FloatingItemView) {
            // Exit any prior edit mode first.
            views[editModeViewId]?.setEditMode(FloatingItemView.EditMode.View)
            editModeViewId = view.originalItem.id
            view.setEditMode(FloatingItemView.EditMode.FrameEdit)
        }

        override fun onToolbarShown(view: FloatingItemView) {
            views.values.filter { it !== view }.forEach { other ->
                if (other.editMode == FloatingItemView.EditMode.FrameEdit) {
                    other.setEditMode(FloatingItemView.EditMode.View)
                } else {
                    other.hideToolbar()
                }
            }
        }

        override fun onExitEditMode() {
            val id = editModeViewId ?: return
            editModeViewId = null
            // Persist last frame size as the preferred size for future pins.
            val v = views[id] ?: return
            val lp = v.layoutParams as? WindowManager.LayoutParams ?: return
            scope.launch {
                container.settings.setLastFrameSize(lp.width - 2 * v.band, lp.height - 2 * v.band)
                if (container.settings.snapshot.first().snapToEdge) {
                    val bounds = wm.maximumWindowMetrics.bounds
                    val snapThreshold = (24 * resources.displayMetrics.density).toInt()
                    var nx = lp.x; var ny = lp.y
                    if (abs(lp.x) < snapThreshold) nx = 0
                    if (abs(lp.x + lp.width - bounds.width()) < snapThreshold) nx = bounds.width() - lp.width
                    if (abs(lp.y) < snapThreshold) ny = 0
                    if (abs(lp.y + lp.height - bounds.height()) < snapThreshold) ny = bounds.height() - lp.height
                    if (nx != lp.x || ny != lp.y) {
                        lp.x = nx; lp.y = ny
                        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                        updateItem(v, v.currentItem.copy(frame = v.currentItem.frame.copy(x = nx, y = ny)))
                    }
                }
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "pin_image_floating"
        const val NOTIF_ID = 1001
        const val ACTION_PIN_URI = "app.pinimage.action.PIN_URI"
        const val ACTION_PIN_ALL = "app.pinimage.action.PIN_ALL"
        const val EXTRA_URI = "extra_uri"
        const val ACTION_PICK_REPLACE = "app.pinimage.action.PICK_REPLACE"
        const val EXTRA_TARGET_ITEM_ID = "extra_target_item_id"
        const val ACTION_CLOSE_ALL = "app.pinimage.action.CLOSE_ALL"
        const val ACTION_HIDE_ALL = "app.pinimage.action.HIDE_ALL"
        const val ACTION_SHOW_ALL = "app.pinimage.action.SHOW_ALL"
        const val ACTION_TOGGLE_URI = "app.pinimage.action.TOGGLE_URI"
        private const val FIRST_TOP = 200
        private const val PIN_GAP = 40
        private const val DEFAULT_AREA = 0.12f
        private const val MAX_SHARE = 0.6f

        fun start(context: Context) {
            val intent = Intent(context, FloatService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun pinUri(context: Context, uri: String) = sendUri(context, ACTION_PIN_URI, uri)

        fun pinAll(context: Context, uris: List<String>) {
            context.startForegroundService(
                Intent(context, FloatService::class.java).setAction(ACTION_PIN_ALL).putStringArrayListExtra(EXTRA_URI, ArrayList(uris)),
            )
        }

        fun toggleUri(context: Context, uri: String) = sendUri(context, ACTION_TOGGLE_URI, uri)

        private fun sendUri(context: Context, uriAction: String, uri: String) {
            val intent = Intent(context, FloatService::class.java).apply {
                action = uriAction
                putExtra(EXTRA_URI, uri)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun send(context: Context, action: String) {
            val intent = Intent(context, FloatService::class.java).apply { this.action = action }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }
    }
}
