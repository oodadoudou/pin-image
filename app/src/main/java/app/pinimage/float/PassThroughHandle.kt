package app.pinimage.float

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import app.pinimage.R
import app.pinimage.ui.kit.IconControl
import app.pinimage.ui.kit.TOUCH_DP
import app.pinimage.ui.kit.asPanel
import app.pinimage.ui.kit.dp

/** The only part of a pin that still answers while touches go through it: takes the pin back under the finger. */
@SuppressLint("ViewConstructor")
class PassThroughHandle(context: Context, private val pin: FloatingItemView) : FrameLayout(context) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val params = WindowManager.LayoutParams(
        dp(TOUCH_DP), dp(TOUCH_DP),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }
    private var shown = false

    init {
        // Drawn smaller than it can be touched, to leave the drawing free.
        addView(FrameLayout(context).apply { asPanel(8) }, LayoutParams(dp(30), dp(30), Gravity.CENTER))
        addView(IconControl(context, R.drawable.ic_through, R.string.stop_through, tint = R.color.accent) { pin.setPassThrough(false) }.apply {
            background = null
            scaleX = 0.8f
            scaleY = 0.8f
            elevation = dp(6).toFloat()
        })
    }

    fun show() {
        place()
        if (shown) return
        shown = runCatching { wm.addView(this, params) }.isSuccess
    }

    fun hide() {
        if (shown) runCatching { wm.removeView(this) }
        shown = false
    }

    fun raise() {
        if (!shown) return
        hide()
        show()
    }

    fun place() {
        val frame = pin.shownFrame() ?: return
        params.x = (frame.x + frame.width - params.width).coerceAtLeast(0)
        params.y = frame.y
        if (shown) runCatching { wm.updateViewLayout(this, params) }
    }
}
