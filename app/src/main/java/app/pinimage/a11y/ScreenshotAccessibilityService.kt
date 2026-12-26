package app.pinimage.a11y

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import app.pinimage.R
import app.pinimage.data.AppContainer
import app.pinimage.edit.EditActivity
import app.pinimage.float.FloatController
import app.pinimage.float.FloatService
import app.pinimage.ui.kit.dp
import app.pinimage.util.saveBitmapToGallery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class ScreenshotAccessibilityService : AccessibilityService() {

    private lateinit var wm: WindowManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var container: AppContainer

    private var bubble: View? = null
    private var quickBar: View? = null
    private var menu: View? = null
    private var pendingScreenshotFile: File? = null

    private val downRaw = FloatArray(2)
    private var moved = false
    private var longPressFired = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        container = (applicationContext as app.pinimage.PinImageApp).container
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        showBubbleIfEnabled()
        scope.launch {
            container.settings.snapshot.collect { settings ->
                if (settings.floatingButton) showBubbleIfEnabled() else removeBubble()
            }
        }
    }

    /** After a turn the edge the button was on may lie off the screen. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        closeMenu()
        bubble?.let { snapToEdge(it, it.layoutParams as WindowManager.LayoutParams) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        removeBubble()
        closeMenu()
        removeQuickBar()
        scope.cancel()
        super.onDestroy()
    }

    fun triggerScreenshot() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    scope.launch {
                        val hwBuffer = screenshot.hardwareBuffer
                        val bitmap = hwBuffer.use { buffer ->
                            android.graphics.Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                        }?.copy(Bitmap.Config.ARGB_8888, false)
                        if (bitmap == null) return@launch
                        val file = File(cacheDir, "shot_${System.currentTimeMillis()}.png")
                        withContext(Dispatchers.IO) {
                            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        }
                        pendingScreenshotFile = file
                        val settings = container.settings.snapshot.first()
                        if (settings.autoSaveScreenshot) {
                            withContext(Dispatchers.IO) {
                                saveBitmapToGallery(this@ScreenshotAccessibilityService, bitmap, "PinImage_${System.currentTimeMillis()}")
                            }
                        }
                        if (settings.instantPin) {
                            FloatController.pin(Uri.fromFile(file).toString())
                            removeQuickBar()
                        } else {
                            showQuickBar(Uri.fromFile(file).toString())
                        }
                    }
                }

                override fun onFailure(errorCode: Int) {
                    tell(R.string.screenshot_failed)
                }
            },
        )
    }

    private fun showQuickBar(uri: String) {
        removeQuickBar()
        val row = captureBar(
            this,
            listOf(
                CaptureAction(R.drawable.ic_pin, R.string.pin) {
                    FloatController.pin(uri)
                    removeQuickBar()
                },
                CaptureAction(R.drawable.ic_crop, R.string.edit) {
                    startActivity(
                        Intent(this, EditActivity::class.java)
                            .putExtra(EditActivity.EXTRA_URI, uri)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                    removeQuickBar()
                },
                CaptureAction(R.drawable.ic_save, R.string.save) {
                    saveToGallery(uri)
                    removeQuickBar()
                },
                CaptureAction(R.drawable.ic_close, R.string.close) { removeQuickBar() },
            ),
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 80
        }
        wm.addView(row, params)
        quickBar = row
    }

    private fun removeQuickBar() {
        quickBar?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        quickBar = null
    }

    private val longPressRunnable = Runnable {
        if (!moved) {
            longPressFired = true
            bubble?.let { showBubbleMenu(it.layoutParams as WindowManager.LayoutParams) }
        }
    }

    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    private fun showBubbleIfEnabled() {
        if (bubble != null) return
        val size = dp(48)
        val bubbleView = captureButton(this)
        val params = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.START or Gravity.TOP
            x = 20
            y = 240
        }
        bubbleView.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = params.x
            private var initialY = params.y
            private val touchSlop = (8 * resources.displayMetrics.density).toInt()

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRaw[0] = event.rawX; downRaw[1] = event.rawY
                        initialX = params.x; initialY = params.y
                        moved = false; longPressFired = false
                        v.postDelayed(longPressRunnable, 500)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - downRaw[0]).toInt()
                        val dy = (event.rawY - downRaw[1]).toInt()
                        if (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop) {
                            moved = true
                            v.removeCallbacks(longPressRunnable)
                            params.x = initialX + dx
                            params.y = initialY + dy
                            try { wm.updateViewLayout(bubbleView, params) } catch (_: Exception) {}
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        v.removeCallbacks(longPressRunnable)
                        if (!moved && !longPressFired) triggerScreenshot()
                        if (moved) snapToEdge(bubbleView, params)
                    }
                    MotionEvent.ACTION_CANCEL -> v.removeCallbacks(longPressRunnable)
                }
                return true
            }
        })
        wm.addView(bubbleView, params)
        bubble = bubbleView
    }

    @SuppressLint("RtlHardcoded")
    private fun snapToEdge(view: View, params: WindowManager.LayoutParams) {
        val screenW = resources.displayMetrics.widthPixels
        val centerX = params.x + view.width / 2
        val targetX = if (centerX < screenW / 2) 0 else screenW - view.width
        params.x = targetX
        params.y = params.y.coerceIn(0, (resources.displayMetrics.heightPixels - view.height).coerceAtLeast(0))
        try { wm.updateViewLayout(view, params) } catch (_: Exception) {}
    }

    @SuppressLint("RtlHardcoded")
    private fun showBubbleMenu(bubbleParams: WindowManager.LayoutParams) {
        closeMenu()
        val pins = FloatController.pins.value
        fun action(icon: Int, label: Int, run: () -> Unit) = CaptureAction(icon, label) { closeMenu(); run() }
        val view = captureMenu(
            this,
            listOfNotNull(
                // The menu has to leave the screen before the picture is taken.
                action(R.drawable.ic_capture, R.string.screenshot) { bubble?.postDelayed({ triggerScreenshot() }, MENU_LEAVES_MS) },
                action(R.drawable.ic_board, R.string.open_board) {
                    startActivity(
                        Intent(this, app.pinimage.board.BoardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
                when {
                    pins.shown.isNotEmpty() -> action(R.drawable.ic_eye_off, R.string.hide_pins) { FloatController.hideAll() }
                    pins.hidden.isNotEmpty() -> action(R.drawable.ic_eye, R.string.show_pins) { FloatController.showAll() }
                    else -> null
                },
                action(R.drawable.ic_open_app, R.string.open_app) {
                    packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
            ),
        )
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) closeMenu()
            false
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.START or Gravity.TOP
            x = bubbleParams.x.coerceAtLeast(20)
            y = (bubbleParams.y + 60).coerceAtLeast(80)
        }
        wm.addView(view, params)
        menu = view
    }

    private fun closeMenu() {
        menu?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        menu = null
    }

    private fun saveToGallery(uri: String) = scope.launch {
        val bitmap = withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(uri.removePrefix("file://")) }
        val saved = bitmap != null && saveBitmapToGallery(this@ScreenshotAccessibilityService, bitmap, "PinImage_${System.currentTimeMillis()}") != null
        tell(if (saved) R.string.exported else R.string.export_failed)
    }

    private fun tell(message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun removeBubble() {
        bubble?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        bubble = null
    }

    private companion object {
        const val MENU_LEAVES_MS = 150L
    }
}
