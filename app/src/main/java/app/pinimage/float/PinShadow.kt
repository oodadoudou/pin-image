package app.pinimage.float

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import app.pinimage.ui.kit.dp

/**
 * The shadow around a pin, in a window of its own that never takes a touch, so one can draw right up to the pin.
 * It is there even while it is not wanted, hidden, which keeps it under its pin whenever it comes back.
 */
@SuppressLint("ViewConstructor")
class PinShadow(context: Context, private val pin: FloatingItemView) : View(context) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val params = WindowManager.LayoutParams(
        1, 1,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }
    private var attached = false
    private var shape: Box? = null
    private var radius = 0f
    private val outside = Path()
    private val wide = blurred(strength = 1f, radius = 22)
    private val near = blurred(strength = 0.7f, radius = 5)

    init {
        visibility = GONE
    }

    private fun blurred(strength: Float, radius: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(strength, 0f, 0f, 0f)
        maskFilter = BlurMaskFilter(dp(radius).toFloat(), BlurMaskFilter.Blur.NORMAL)
    }

    /** Puts the window on top of all others: its pin has to follow. */
    fun attach() {
        detach()
        attached = runCatching { wm.addView(this, params) }.isSuccess
    }

    fun detach() {
        if (attached) runCatching { wm.removeView(this) }
        attached = false
    }

    fun show(windowAlpha: Float, cornerRadius: Float) {
        if (radius != cornerRadius) {
            radius = cornerRadius
            shape = null
        }
        if (params.alpha != windowAlpha) {
            params.alpha = windowAlpha
            shape = null
        }
        visibility = VISIBLE
        place()
    }

    fun hide() {
        visibility = GONE
    }

    fun place() {
        if (!attached || visibility != VISIBLE) return
        val frame = pin.shownFrame() ?: return
        val screen = pin.screenSize()
        val box = shadowBox(frame, dp(MARGIN_DP), screen.first, screen.second)
        val inside = Box(frame.x - box.x, frame.y - box.y, frame.width, frame.height)
        if (inside == shape && box == Box(params.x, params.y, params.width, params.height)) return
        if (inside != shape) {
            shape = inside
            outside.rewind()
            outside.addRoundRect(
                inside.x + 1f, inside.y + 1f, inside.x + inside.width - 1f, inside.y + inside.height - 1f,
                radius, radius, Path.Direction.CW,
            )
            invalidate()
        }
        params.x = box.x
        params.y = box.y
        params.width = box.width
        params.height = box.height
        runCatching { wm.updateViewLayout(this, params) }
    }

    override fun onDraw(canvas: Canvas) {
        val at = shape ?: return
        canvas.clipOutPath(outside)
        draw(canvas, at, wide, dp(6).toFloat())
        draw(canvas, at, near, dp(1).toFloat())
    }

    private fun draw(canvas: Canvas, at: Box, paint: Paint, down: Float) = canvas.drawRoundRect(
        at.x.toFloat(), at.y + down, (at.x + at.width).toFloat(), at.y + at.height + down, radius, radius, paint,
    )

    companion object {
        const val MARGIN_DP = 32

        /** How much of the drawing underneath the darkest part may hide. */
        const val STRENGTH = 0.4f
    }
}
